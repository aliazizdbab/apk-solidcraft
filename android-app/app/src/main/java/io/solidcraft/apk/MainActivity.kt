package io.solidcraft.apk

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.View
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var webView: SolidCraftWebView
    private lateinit var hudToolsScroll: HorizontalScrollView
    private lateinit var btnHudToggle: Button
    private lateinit var numpadPanel: LinearLayout
    private lateinit var pcKeyboard: PcKeyboardHandle
    private lateinit var btnCtrl: Button
    private lateinit var btnShift: Button
    private lateinit var btnAlt: Button
    private lateinit var btnNumpad: Button
    private lateinit var btnPcKeyboard: Button
    private lateinit var btnTouchMode: Button
    private lateinit var btnPenMode: Button
    private lateinit var updater: GitHubUpdater

    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var pendingExportFile: File? = null
    private var isImmersive = true
    private var isLandscapeLocked = false
    private var lastBackPressMs = 0L

    private var ctrlActive = false
    private var shiftActive = false
    private var altActive = false
    private var touchMode = "select"
    private var palmRejectionEnabled = true

    private val openFileLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = fileUploadCallback
        fileUploadCallback = null
        if (callback == null) return@registerForActivityResult

        if (result.resultCode != Activity.RESULT_OK || result.data == null) {
            callback.onReceiveValue(null)
            return@registerForActivityResult
        }

        val data = result.data!!
        val uris = mutableListOf<Uri>()
        val clipData = data.clipData
        if (clipData != null) {
            for (i in 0 until clipData.itemCount) {
                clipData.getItemAt(i).uri?.let { uris.add(it) }
            }
        } else {
            data.data?.let { uris.add(it) }
        }
        callback.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    private val createDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val srcFile = pendingExportFile
        pendingExportFile = null
        if (srcFile == null || !srcFile.exists()) return@registerForActivityResult

        if (result.resultCode == Activity.RESULT_OK) {
            val destUri = result.data?.data
            if (destUri != null) {
                try {
                    contentResolver.openOutputStream(destUri)?.use { out ->
                        srcFile.inputStream().use { input -> input.copyTo(out) }
                    }
                    Toast.makeText(this, "تم الحفظ: ${srcFile.name}", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "فشل الحفظ: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
        srcFile.delete()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        rootContainer = findViewById(R.id.rootContainer)
        webView = findViewById(R.id.webView)
        hudToolsScroll = findViewById(R.id.hudToolsScroll)
        btnHudToggle = findViewById(R.id.btnHudToggle)
        numpadPanel = findViewById(R.id.numpadPanel)
        btnCtrl = findViewById(R.id.btnCtrl)
        btnShift = findViewById(R.id.btnShift)
        btnAlt = findViewById(R.id.btnAlt)
        btnNumpad = findViewById(R.id.btnNumpad)
        btnPcKeyboard = findViewById(R.id.btnPcKeyboard)
        btnTouchMode = findViewById(R.id.btnTouchMode)
        btnPenMode = findViewById(R.id.btnPenMode)

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { v, insets ->
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(0, 0, 0, imeInsets.bottom)
            insets
        }

        updater = GitHubUpdater(this)

        applySystemBars()
        setupPcKeyboard()
        setupHudControls()
        setupNumpadControls()
        setupWebView()
        setupBackNavigation()

        rootContainer.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                rootContainer.post {
                    FloatingPanelHelper.clampToParent(numpadPanel, rootContainer)
                    FloatingPanelHelper.clampToParent(pcKeyboard.panel, rootContainer)
                }
            }
        }

        if (savedInstanceState == null) {
            webView.loadUrl(APP_ENTRY_URL)
            updater.checkForUpdates(silent = true)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val assetLoader = WebViewAssetLoader.Builder()
            .setDomain(APP_DOMAIN)
            .addPathHandler("/assets/", MimeAwareAssetsPathHandler(this))
            .build()

        webView.setBackgroundColor(Color.parseColor("#343840"))
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.isLongClickable = false
        webView.setOnLongClickListener { true }
        webView.isHapticFeedbackEnabled = false
        webView.palmRejectionEnabled = palmRejectionEnabled
        webView.onPenBarrelChanged = { held ->
            webView.post {
                webView.evaluateJavascript(
                    "window.__apkSetPenBarrel && window.__apkSetPenBarrel($held);",
                    null
                )
            }
        }

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            // Disable WebView page zoom so multi-touch pinch/pan goes straight to the 3D CAD canvas
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url
                if (url.host == APP_DOMAIN) {
                    return assetLoader.shouldInterceptRequest(url)
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url
                if (url.host == APP_DOMAIN) {
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, url))
                    true
                } catch (_: Exception) {
                    false
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                // android-input-bridge.js is loaded before WASM; only sync current HUD state here.
                webView.evaluateJavascript(
                    "window.__apkSyncState && window.__apkSyncState($ctrlActive, $shiftActive, $altActive, ${JSONObject.quote(touchMode)}, $palmRejectionEnabled);",
                    null
                )
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = filePathCallback

                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    if (fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }
                return try {
                    openFileLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    fileUploadCallback = null
                    false
                }
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                return super.onConsoleMessage(consoleMessage)
            }
        }
    }

    private fun setupHudControls() {
        btnHudToggle.setOnClickListener {
            hudToolsScroll.visibility =
                if (hudToolsScroll.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        btnCtrl.setOnClickListener { toggleModifier("ctrl") }
        btnShift.setOnClickListener { toggleModifier("shift") }
        btnAlt.setOnClickListener { toggleModifier("alt") }

        btnNumpad.setOnClickListener {
            val show = numpadPanel.visibility != View.VISIBLE
            numpadPanel.visibility = if (show) View.VISIBLE else View.GONE
            if (show) {
                numpadPanel.bringToFront()
                rootContainer.post { FloatingPanelHelper.clampToParent(numpadPanel, rootContainer) }
            }
            btnNumpad.setBackgroundColor(if (show) COLOR_ACTIVE_AMBER else Color.TRANSPARENT)
            updateHudToggleBadge()
        }

        btnPcKeyboard.setOnClickListener {
            val show = pcKeyboard.panel.visibility != View.VISIBLE
            pcKeyboard.panel.visibility = if (show) View.VISIBLE else View.GONE
            if (show) {
                pcKeyboard.panel.bringToFront()
                rootContainer.post { FloatingPanelHelper.clampToParent(pcKeyboard.panel, rootContainer) }
            }
            btnPcKeyboard.setBackgroundColor(if (show) COLOR_ACTIVE_AMBER else Color.TRANSPARENT)
            updateHudToggleBadge()
        }

        findViewById<Button>(R.id.btnTab).setOnClickListener {
            dispatchWebKey("Tab", "Tab", 9, false)
        }
        findViewById<Button>(R.id.btnEnter).setOnClickListener {
            dispatchWebKey("Enter", "Enter", 13, false)
        }
        findViewById<Button>(R.id.btnEsc).setOnClickListener {
            dispatchWebKey("Escape", "Escape", 27, false)
            if (touchMode == "orbit" || touchMode == "pan" || touchMode == "zoom") {
                setTouchMode("select", notifyJs = true)
            }
        }
        findViewById<Button>(R.id.btnText).setOnClickListener {
            showNativeTextInputDialog()
        }

        btnTouchMode.setOnClickListener {
            val next = when (touchMode) {
                "select" -> "orbit"
                "orbit" -> "pan"
                "pan" -> "zoom"
                "zoom" -> "right"
                else -> "select"
            }
            setTouchMode(next, notifyJs = true)
        }

        btnPenMode.setOnClickListener {
            palmRejectionEnabled = !palmRejectionEnabled
            webView.palmRejectionEnabled = palmRejectionEnabled
            btnPenMode.text = if (palmRejectionEnabled) "قلم: ذكي" else "قلم: عادي"
            btnPenMode.setBackgroundColor(if (palmRejectionEnabled) COLOR_ACTIVE_MOD else Color.TRANSPARENT)
            webView.evaluateJavascript(
                "window.__apkSetPalmRejection && window.__apkSetPalmRejection($palmRejectionEnabled);",
                null
            )
            Toast.makeText(
                this,
                if (palmRejectionEnabled) "حماية راحة اليد للقلم: مفعّلة" else "حماية راحة اليد للقلم: متوقفة",
                Toast.LENGTH_SHORT
            ).show()
        }

        findViewById<Button>(R.id.btnUndo).setOnClickListener {
            dispatchWebKey("z", "KeyZ", 90, true)
        }
        findViewById<Button>(R.id.btnRedo).setOnClickListener {
            dispatchWebKey("y", "KeyY", 89, true)
        }
        findViewById<Button>(R.id.btnDel).setOnClickListener {
            dispatchWebKey("Delete", "Delete", 46, false)
        }
        findViewById<Button>(R.id.btnZoomIn).setOnClickListener {
            dispatchWebKey("=", "Equal", 187, true)
        }
        findViewById<Button>(R.id.btnZoomOut).setOnClickListener {
            dispatchWebKey("-", "Minus", 189, true)
        }
        findViewById<Button>(R.id.btnRotate).setOnClickListener {
            isLandscapeLocked = !isLandscapeLocked
            requestedOrientation = if (isLandscapeLocked) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            Toast.makeText(
                this,
                if (isLandscapeLocked) "قفل الوضع الأفقي" else "تدوير تلقائي",
                Toast.LENGTH_SHORT
            ).show()
        }
        findViewById<Button>(R.id.btnFullscreen).setOnClickListener {
            isImmersive = !isImmersive
            applySystemBars()
        }
        findViewById<Button>(R.id.btnUpdate).setOnClickListener {
            Toast.makeText(this, "جاري التحقق من التحديثات...", Toast.LENGTH_SHORT).show()
            updater.checkForUpdates(silent = false)
        }

        updateHudToggleBadge()
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun setupPcKeyboard() {
        pcKeyboard = PcKeyboardBuilder.build(
            context = this,
            onPrintableKey = { base, shifted, code, keyCode ->
                val effective = if (shiftActive) shifted else base
                webView.evaluateJavascript(
                    "window.__apkPressPcKey && window.__apkPressPcKey(${JSONObject.quote(effective)}, ${JSONObject.quote(code)}, $keyCode, true);",
                    null
                )
            },
            onSpecialKey = { key, code, keyCode ->
                webView.evaluateJavascript(
                    "window.__apkPressPcKey && window.__apkPressPcKey(${JSONObject.quote(key)}, ${JSONObject.quote(code)}, $keyCode, false);",
                    null
                )
                if (key == "Escape" && (touchMode == "orbit" || touchMode == "pan" || touchMode == "zoom")) {
                    setTouchMode("select", notifyJs = true)
                }
            },
            onToggleModifier = { modName ->
                toggleModifier(modName)
            }
        )
        rootContainer.addView(pcKeyboard.panel)

        val minW = dpToPx(300)
        val maxW = dpToPx(760)
        val minH = dpToPx(175)
        val maxH = dpToPx(380)

        FloatingPanelHelper.attachDragHandle(pcKeyboard.panel, pcKeyboard.dragHeader, rootContainer)
        FloatingPanelHelper.attachResizeHandle(pcKeyboard.panel, pcKeyboard.resizeGrip, rootContainer, minW, maxW, minH, maxH)

        pcKeyboard.btnSmaller.setOnClickListener {
            FloatingPanelHelper.stepResize(pcKeyboard.panel, rootContainer, -dpToPx(44), -dpToPx(22), minW, maxW, minH, maxH)
        }
        pcKeyboard.btnLarger.setOnClickListener {
            FloatingPanelHelper.stepResize(pcKeyboard.panel, rootContainer, dpToPx(44), dpToPx(22), minW, maxW, minH, maxH)
        }
        pcKeyboard.btnClose.setOnClickListener {
            pcKeyboard.panel.visibility = View.GONE
            btnPcKeyboard.setBackgroundColor(Color.TRANSPARENT)
            updateHudToggleBadge()
        }
        pcKeyboard.updateModifierHighlights(ctrlActive, shiftActive, altActive)
    }

    private fun setupNumpadControls() {
        val minW = dpToPx(200)
        val maxW = dpToPx(420)
        val minH = dpToPx(200)
        val maxH = dpToPx(420)

        val dragHeader = findViewById<View>(R.id.numpadDragHeader)
        val resizeGrip = findViewById<TextView>(R.id.numpadResizeGrip)
        FloatingPanelHelper.attachDragHandle(numpadPanel, dragHeader, rootContainer)
        FloatingPanelHelper.attachResizeHandle(numpadPanel, resizeGrip, rootContainer, minW, maxW, minH, maxH)

        findViewById<Button>(R.id.numBtnSmaller).setOnClickListener {
            FloatingPanelHelper.stepResize(numpadPanel, rootContainer, -dpToPx(28), -dpToPx(28), minW, maxW, minH, maxH)
        }
        findViewById<Button>(R.id.numBtnLarger).setOnClickListener {
            FloatingPanelHelper.stepResize(numpadPanel, rootContainer, dpToPx(28), dpToPx(28), minW, maxW, minH, maxH)
        }

        val charButtons = listOf(
            R.id.numBtn0 to "0",
            R.id.numBtn1 to "1",
            R.id.numBtn2 to "2",
            R.id.numBtn3 to "3",
            R.id.numBtn4 to "4",
            R.id.numBtn5 to "5",
            R.id.numBtn6 to "6",
            R.id.numBtn7 to "7",
            R.id.numBtn8 to "8",
            R.id.numBtn9 to "9",
            R.id.numBtnDot to ".",
            R.id.numBtnMinus to "-",
            R.id.numBtnPlus to "+",
            R.id.numBtnMul to "*",
            R.id.numBtnDiv to "/",
            R.id.numBtnLParen to "(",
            R.id.numBtnRParen to ")"
        )
        for ((id, text) in charButtons) {
            findViewById<Button>(id).setOnClickListener {
                typeWebText(text)
            }
        }

        findViewById<Button>(R.id.numBtnBack).setOnClickListener {
            dispatchWebKey("Backspace", "Backspace", 8, false)
        }
        findViewById<Button>(R.id.numBtnTab).setOnClickListener {
            dispatchWebKey("Tab", "Tab", 9, false)
        }
        findViewById<Button>(R.id.numBtnEnter).setOnClickListener {
            dispatchWebKey("Enter", "Enter", 13, false)
        }
        findViewById<Button>(R.id.numBtnClear).setOnClickListener {
            dispatchWebKey("a", "KeyA", 65, true)
            webView.postDelayed({
                dispatchWebKey("Backspace", "Backspace", 8, false)
            }, 35L)
        }
        findViewById<Button>(R.id.numBtnClose).setOnClickListener {
            numpadPanel.visibility = View.GONE
            btnNumpad.setBackgroundColor(Color.TRANSPARENT)
            updateHudToggleBadge()
        }
    }

    private fun toggleModifier(name: String) {
        val active = when (name) {
            "ctrl" -> {
                ctrlActive = !ctrlActive
                btnCtrl.setBackgroundColor(if (ctrlActive) COLOR_ACTIVE_MOD else Color.TRANSPARENT)
                ctrlActive
            }
            "shift" -> {
                shiftActive = !shiftActive
                btnShift.setBackgroundColor(if (shiftActive) COLOR_ACTIVE_MOD else Color.TRANSPARENT)
                shiftActive
            }
            "alt" -> {
                altActive = !altActive
                btnAlt.setBackgroundColor(if (altActive) COLOR_ACTIVE_MOD else Color.TRANSPARENT)
                altActive
            }
            else -> return
        }
        webView.evaluateJavascript(
            "window.__apkSetModifier && window.__apkSetModifier(${JSONObject.quote(name)}, $active);",
            null
        )
        pcKeyboard.updateModifierHighlights(ctrlActive, shiftActive, altActive)
        updateHudToggleBadge()
    }

    private fun setTouchMode(mode: String, notifyJs: Boolean) {
        touchMode = mode
        val label = when (mode) {
            "orbit" -> "لمس: دوران"
            "pan" -> "لمس: تحريك"
            "zoom" -> "لمس: تكبير"
            "right" -> "لمس: يمين"
            else -> "لمس: تحديد"
        }
        btnTouchMode.text = label
        btnTouchMode.setBackgroundColor(if (mode == "select") Color.TRANSPARENT else COLOR_ACTIVE_TEAL)
        if (notifyJs) {
            webView.evaluateJavascript(
                "window.__apkSetTouchMode && window.__apkSetTouchMode(${JSONObject.quote(mode)});",
                null
            )
        }
        updateHudToggleBadge()
    }

    private fun updateHudToggleBadge() {
        val hasActive = ctrlActive || shiftActive || altActive ||
            touchMode != "select" ||
            numpadPanel.visibility == View.VISIBLE ||
            pcKeyboard.panel.visibility == View.VISIBLE
        btnHudToggle.text = if (hasActive) "أدوات*" else "أدوات"
    }

    private fun showNativeTextInputDialog() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val input = EditText(this).apply {
            hint = "اكتب الرقم أو المعادلة أو الاسم..."
            isSingleLine = true
        }
        container.addView(input)

        val dialog = AlertDialog.Builder(this)
            .setTitle("إدخال نص أو قيمة")
            .setView(container)
            .setPositiveButton("إرسال + Enter") { _, _ ->
                val text = input.text?.toString().orEmpty()
                if (text.isNotEmpty()) {
                    typeWebText(text)
                    val delayMs = (text.length * 22L + 40L).coerceAtMost(450L)
                    webView.postDelayed({
                        dispatchWebKey("Enter", "Enter", 13, false)
                    }, delayMs)
                }
            }
            .setNeutralButton("إرسال") { _, _ ->
                val text = input.text?.toString().orEmpty()
                if (text.isNotEmpty()) {
                    typeWebText(text)
                }
            }
            .setNegativeButton("إلغاء", null)
            .create()

        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    private fun dispatchWebKey(
        key: String,
        code: String,
        keyCode: Int,
        ctrl: Boolean,
        alt: Boolean = false,
        shift: Boolean = false
    ) {
        webView.evaluateJavascript(
            "window.__apkDispatchKey && window.__apkDispatchKey(${JSONObject.quote(key)}, ${JSONObject.quote(code)}, $keyCode, $ctrl, $alt, $shift);",
            null
        )
    }

    private fun typeWebText(text: String) {
        webView.evaluateJavascript(
            "window.__apkTypeText && window.__apkTypeText(${JSONObject.quote(text)});",
            null
        )
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (pcKeyboard.panel.visibility == View.VISIBLE) {
                    pcKeyboard.panel.visibility = View.GONE
                    btnPcKeyboard.setBackgroundColor(Color.TRANSPARENT)
                    updateHudToggleBadge()
                    return
                }
                if (numpadPanel.visibility == View.VISIBLE) {
                    numpadPanel.visibility = View.GONE
                    btnNumpad.setBackgroundColor(Color.TRANSPARENT)
                    updateHudToggleBadge()
                    return
                }
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs < 2000L) {
                    finish()
                } else {
                    lastBackPressMs = now
                    dispatchWebKey("Escape", "Escape", 27, false)
                    if (touchMode == "orbit" || touchMode == "pan" || touchMode == "zoom") {
                        setTouchMode("select", notifyJs = true)
                    }
                    Toast.makeText(
                        this@MainActivity,
                        "تم إرسال Esc - اضغط رجوع مرة أخرى للخروج",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        })
    }

    private fun applySystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isImmersive) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && isImmersive) {
            applySystemBars()
        }
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun exportFile(filename: String, mimeType: String, base64Data: String) {
            runOnUiThread {
                try {
                    val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                    val safeName = filename.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val exportDir = File(cacheDir, "exports").apply { mkdirs() }
                    val tempFile = File(exportDir, safeName)
                    FileOutputStream(tempFile).use { it.write(bytes) }
                    pendingExportFile = tempFile

                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = if (mimeType.isBlank()) "application/octet-stream" else mimeType
                        putExtra(Intent.EXTRA_TITLE, safeName)
                    }
                    createDocumentLauncher.launch(intent)
                } catch (e: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "خطأ في التصدير: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        @JavascriptInterface
        fun onTouchModeChanged(mode: String) {
            runOnUiThread {
                setTouchMode(mode, notifyJs = false)
            }
        }
    }

    private class MimeAwareAssetsPathHandler(activity: Activity) :
        WebViewAssetLoader.PathHandler {
        private val delegate = WebViewAssetLoader.AssetsPathHandler(activity)

        override fun handle(path: String): WebResourceResponse? {
            val response = delegate.handle(path) ?: return null
            val lower = path.lowercase()
            val mime = when {
                lower.endsWith(".wasm") -> "application/wasm"
                lower.endsWith(".js") || lower.endsWith(".mjs") -> "application/javascript"
                lower.endsWith(".css") -> "text/css"
                lower.endsWith(".html") -> "text/html"
                lower.endsWith(".json") || lower.endsWith(".webmanifest") -> "application/json"
                lower.endsWith(".svg") -> "image/svg+xml"
                lower.endsWith(".png") -> "image/png"
                lower.endsWith(".ttf") -> "font/ttf"
                lower.endsWith(".otf") -> "font/otf"
                lower.endsWith(".woff2") -> "font/woff2"
                lower.endsWith(".txt") -> "text/plain"
                else -> response.mimeType ?: "application/octet-stream"
            }
            response.mimeType = mime
            val headers = HashMap(response.responseHeaders ?: emptyMap())
            headers["Cross-Origin-Resource-Policy"] = "same-origin"
            headers["Cache-Control"] = "no-cache"
            response.responseHeaders = headers
            return response
        }
    }

    companion object {
        private const val APP_DOMAIN = "appassets.androidplatform.net"
        private const val APP_ENTRY_URL = "https://$APP_DOMAIN/assets/web/index.html"
        private val COLOR_ACTIVE_MOD = Color.parseColor("#1976D2")
        private val COLOR_ACTIVE_TEAL = Color.parseColor("#00796B")
        private val COLOR_ACTIVE_AMBER = Color.parseColor("#F57C00")
    }
}

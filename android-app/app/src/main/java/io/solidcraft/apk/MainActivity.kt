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
import android.view.inputmethod.InputMethodManager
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
import android.widget.HorizontalScrollView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var hudToolsScroll: HorizontalScrollView
    private lateinit var btnHudToggle: Button
    private lateinit var updater: GitHubUpdater

    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var pendingExportFile: File? = null
    private var isImmersive = true
    private var isLandscapeLocked = false
    private var lastBackPressMs = 0L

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
                    Toast.makeText(this, "Saved: ${srcFile.name}", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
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

        webView = findViewById(R.id.webView)
        hudToolsScroll = findViewById(R.id.hudToolsScroll)
        btnHudToggle = findViewById(R.id.btnHudToggle)

        val root = findViewById<View>(R.id.rootContainer)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(0, 0, 0, imeInsets.bottom)
            insets
        }

        updater = GitHubUpdater(this)

        applySystemBars()
        setupHudControls()
        setupWebView()
        setupBackNavigation()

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

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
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
                // Open external documentation/links in system browser
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, url))
                    true
                } catch (_: Exception) {
                    false
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                injectAndroidEnhancements()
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

    private fun injectAndroidEnhancements() {
        val js = """
            (function() {
                if (window.__apkSolidcraftInjected) return;
                window.__apkSolidcraftInjected = true;

                // 1) Intercept blob/data <a download> exports and route them to Android Storage Access Framework
                const origClick = HTMLAnchorElement.prototype.click;
                HTMLAnchorElement.prototype.click = function() {
                    try {
                        const href = this.getAttribute('href') || '';
                        const download = this.getAttribute('download');
                        if (download !== null && (href.startsWith('blob:') || href.startsWith('data:'))) {
                            const filename = download || 'solidcraft-export.bin';
                            fetch(href)
                                .then(r => r.blob())
                                .then(blob => {
                                    const reader = new FileReader();
                                    reader.onloadend = () => {
                                        const res = String(reader.result || '');
                                        const idx = res.indexOf(',');
                                        const b64 = idx >= 0 ? res.slice(idx + 1) : res;
                                        window.AndroidBridge.exportFile(filename, blob.type || 'application/octet-stream', b64);
                                    };
                                    reader.readAsDataURL(blob);
                                })
                                .catch(() => origClick.apply(this, arguments));
                            return;
                        }
                    } catch (e) {}
                    return origClick.apply(this, arguments);
                };

                // 2) Helper to dispatch keyboard shortcuts from the floating Android touch HUD
                window.__apkDispatchKey = function(key, code, keyCode, ctrl) {
                    const target = document.querySelector('canvas') || document.activeElement || window;
                    const opts = {
                        key: key,
                        code: code,
                        keyCode: keyCode,
                        which: keyCode,
                        ctrlKey: !!ctrl,
                        bubbles: true,
                        cancelable: true
                    };
                    target.dispatchEvent(new KeyboardEvent('keydown', opts));
                    target.dispatchEvent(new KeyboardEvent('keyup', opts));
                };
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun setupHudControls() {
        btnHudToggle.setOnClickListener {
            hudToolsScroll.visibility =
                if (hudToolsScroll.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        findViewById<Button>(R.id.btnUndo).setOnClickListener {
            dispatchWebKey("z", "KeyZ", 90, true)
        }
        findViewById<Button>(R.id.btnRedo).setOnClickListener {
            dispatchWebKey("y", "KeyY", 89, true)
        }
        findViewById<Button>(R.id.btnEsc).setOnClickListener {
            dispatchWebKey("Escape", "Escape", 27, false)
        }
        findViewById<Button>(R.id.btnDel).setOnClickListener {
            dispatchWebKey("Delete", "Delete", 46, false)
        }
        findViewById<Button>(R.id.btnKeyboard).setOnClickListener {
            webView.requestFocus()
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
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
                if (isLandscapeLocked) "Landscape locked" else "Auto-rotate enabled",
                Toast.LENGTH_SHORT
            ).show()
        }
        findViewById<Button>(R.id.btnFullscreen).setOnClickListener {
            isImmersive = !isImmersive
            applySystemBars()
        }
        findViewById<Button>(R.id.btnUpdate).setOnClickListener {
            Toast.makeText(this, "Checking GitHub for updates...", Toast.LENGTH_SHORT).show()
            updater.checkForUpdates(silent = false)
        }
    }

    private fun dispatchWebKey(key: String, code: String, keyCode: Int, ctrl: Boolean) {
        webView.evaluateJavascript(
            "window.__apkDispatchKey && window.__apkDispatchKey('$key','$code',$keyCode,$ctrl);",
            null
        )
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // First send Escape to CAD canvas; double-press within 2s exits safely
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs < 2000L) {
                    finish()
                } else {
                    lastBackPressMs = now
                    dispatchWebKey("Escape", "Escape", 27, false)
                    Toast.makeText(
                        this@MainActivity,
                        "Esc sent — press Back again to exit",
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
                        "Export error: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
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
    }
}

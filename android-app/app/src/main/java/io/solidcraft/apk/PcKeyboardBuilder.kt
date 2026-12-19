package io.solidcraft.apk

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class PcKeyboardHandle(
    val panel: LinearLayout,
    val dragHeader: View,
    val resizeGrip: View,
    val btnSmaller: Button,
    val btnLarger: Button,
    val btnClose: Button,
    private val ctrlBtn: Button,
    private val shiftBtn: Button,
    private val altBtn: Button
) {
    private val activeColor = Color.parseColor("#1976D2")
    private val inactiveModColor = Color.parseColor("#37474F")

    fun updateModifierHighlights(ctrl: Boolean, shift: Boolean, alt: Boolean) {
        ctrlBtn.setBackgroundColor(if (ctrl) activeColor else inactiveModColor)
        shiftBtn.setBackgroundColor(if (shift) activeColor else inactiveModColor)
        altBtn.setBackgroundColor(if (alt) activeColor else inactiveModColor)
    }
}

object PcKeyboardBuilder {

    private sealed class KeySpec(val label: String, val weight: Float = 1f) {
        class Printable(
            label: String,
            val base: String,
            val shifted: String,
            val code: String,
            val keyCode: Int,
            weight: Float = 1f
        ) : KeySpec(label, weight)

        class Special(
            label: String,
            val key: String,
            val code: String,
            val keyCode: Int,
            val bgColor: Int = Color.parseColor("#263238"),
            val textColor: Int = Color.parseColor("#ECEFF1"),
            weight: Float = 1f
        ) : KeySpec(label, weight)

        class Modifier(
            label: String,
            val modName: String,
            weight: Float = 1.25f
        ) : KeySpec(label, weight)
    }

    fun build(
        context: Context,
        onPrintableKey: (base: String, shifted: String, code: String, keyCode: Int) -> Unit,
        onSpecialKey: (key: String, code: String, keyCode: Int) -> Unit,
        onToggleModifier: (modName: String) -> Unit
    ): PcKeyboardHandle {
        val dm = context.resources.displayMetrics
        fun dp(v: Int): Int = (v * dm.density).toInt()

        val initW = (dm.widthPixels - dp(24)).coerceIn(dp(320), dp(540))
        val initH = dp(228)

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EB1C2129"))
            elevation = dp(9).toFloat()
            isClickable = true
            isFocusable = true
            setPadding(dp(6), dp(4), dp(6), dp(2))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(initW, initH).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(58)
            }
        }

        // Draggable Header Bar
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(30)).apply {
                bottomMargin = dp(3)
            }
        }

        val title = TextView(context).apply {
            text = "⠿ لوحة الكمبيوتر (للاختصارات)"
            setTextColor(Color.parseColor("#E0E6EE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(4), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(title)

        fun makeHeaderBtn(text: String, bg: String, fg: String, widthDp: Int = 30): Button {
            return Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                this.text = text
                isAllCaps = false
                setTextColor(Color.parseColor(fg))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setBackgroundColor(Color.parseColor(bg))
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 0
                setPadding(0, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(26)).apply {
                    marginStart = dp(4)
                }
            }
        }

        val btnSmaller = makeHeaderBtn("-", "#2E3540", "#CFD8DC")
        val btnLarger = makeHeaderBtn("+", "#2E3540", "#CFD8DC")
        val btnClose = makeHeaderBtn("✕", "#3E2723", "#FFAB91")
        header.addView(btnSmaller)
        header.addView(btnLarger)
        header.addView(btnClose)
        panel.addView(header)

        // 5-Row PC Keyboard Layout
        val keyRows: List<List<KeySpec>> = listOf(
            listOf(
                KeySpec.Special("Esc", "Escape", "Escape", 27, Color.parseColor("#4E342E"), Color.parseColor("#FFB74D"), 1.2f),
                KeySpec.Printable("1", "1", "!", "Digit1", 49),
                KeySpec.Printable("2", "2", "@", "Digit2", 50),
                KeySpec.Printable("3", "3", "#", "Digit3", 51),
                KeySpec.Printable("4", "4", "$", "Digit4", 52),
                KeySpec.Printable("5", "5", "%", "Digit5", 53),
                KeySpec.Printable("6", "6", "^", "Digit6", 54),
                KeySpec.Printable("7", "7", "&", "Digit7", 55),
                KeySpec.Printable("8", "8", "*", "Digit8", 56),
                KeySpec.Printable("9", "9", "(", "Digit9", 57),
                KeySpec.Printable("0", "0", ")", "Digit0", 48),
                KeySpec.Printable("-", "-", "_", "Minus", 189),
                KeySpec.Printable("=", "=", "+", "Equal", 187),
                KeySpec.Special("⌫", "Backspace", "Backspace", 8, Color.parseColor("#4E342E"), Color.parseColor("#FFAB91"), 1.3f)
            ),
            listOf(
                KeySpec.Special("Tab", "Tab", "Tab", 9, Color.parseColor("#283593"), Color.parseColor("#C5CAE9"), 1.3f),
                KeySpec.Printable("Q", "q", "Q", "KeyQ", 81),
                KeySpec.Printable("W", "w", "W", "KeyW", 87),
                KeySpec.Printable("E", "e", "E", "KeyE", 69),
                KeySpec.Printable("R", "r", "R", "KeyR", 82),
                KeySpec.Printable("T", "t", "T", "KeyT", 84),
                KeySpec.Printable("Y", "y", "Y", "KeyY", 89),
                KeySpec.Printable("U", "u", "U", "KeyU", 85),
                KeySpec.Printable("I", "i", "I", "KeyI", 73),
                KeySpec.Printable("O", "o", "O", "KeyO", 79),
                KeySpec.Printable("P", "p", "P", "KeyP", 80),
                KeySpec.Printable("[", "[", "{", "BracketLeft", 219),
                KeySpec.Printable("]", "]", "}", "BracketRight", 221),
                KeySpec.Special("Del", "Delete", "Delete", 46, Color.parseColor("#4A141C"), Color.parseColor("#EF9A9A"), 1.2f)
            ),
            listOf(
                KeySpec.Modifier("Shift", "shift", 1.5f),
                KeySpec.Printable("A", "a", "A", "KeyA", 65),
                KeySpec.Printable("S", "s", "S", "KeyS", 83),
                KeySpec.Printable("D", "d", "D", "KeyD", 68),
                KeySpec.Printable("F", "f", "F", "KeyF", 70),
                KeySpec.Printable("G", "g", "G", "KeyG", 71),
                KeySpec.Printable("H", "h", "H", "KeyH", 72),
                KeySpec.Printable("J", "j", "J", "KeyJ", 74),
                KeySpec.Printable("K", "k", "K", "KeyK", 75),
                KeySpec.Printable("L", "l", "L", "KeyL", 76),
                KeySpec.Printable(";", ";", ":", "Semicolon", 186),
                KeySpec.Printable("'", "'", "\"", "Quote", 222),
                KeySpec.Special("Enter", "Enter", "Enter", 13, Color.parseColor("#1B5E20"), Color.parseColor("#C8E6C9"), 1.7f)
            ),
            listOf(
                KeySpec.Printable("Z", "z", "Z", "KeyZ", 90),
                KeySpec.Printable("X", "x", "X", "KeyX", 88),
                KeySpec.Printable("C", "c", "C", "KeyC", 67),
                KeySpec.Printable("V", "v", "V", "KeyV", 86),
                KeySpec.Printable("B", "b", "B", "KeyB", 66),
                KeySpec.Printable("N", "n", "N", "KeyN", 78),
                KeySpec.Printable("M", "m", "M", "KeyM", 77),
                KeySpec.Printable(",", ",", "<", "Comma", 188),
                KeySpec.Printable(".", ".", ">", "Period", 190),
                KeySpec.Printable("/", "/", "?", "Slash", 191),
                KeySpec.Special("↑", "ArrowUp", "ArrowUp", 38, Color.parseColor("#263238"), Color.parseColor("#90CAF9"), 1.1f)
            ),
            listOf(
                KeySpec.Modifier("Ctrl", "ctrl", 1.4f),
                KeySpec.Modifier("Alt", "alt", 1.2f),
                KeySpec.Special("Space", " ", "Space", 32, Color.parseColor("#2E3540"), Color.parseColor("#ECEFF1"), 4.2f),
                KeySpec.Special("←", "ArrowLeft", "ArrowLeft", 37, Color.parseColor("#263238"), Color.parseColor("#90CAF9"), 1.0f),
                KeySpec.Special("↓", "ArrowDown", "ArrowDown", 40, Color.parseColor("#263238"), Color.parseColor("#90CAF9"), 1.0f),
                KeySpec.Special("→", "ArrowRight", "ArrowRight", 39, Color.parseColor("#263238"), Color.parseColor("#90CAF9"), 1.0f)
            )
        )

        lateinit var ctrlBtn: Button
        lateinit var shiftBtn: Button
        lateinit var altBtn: Button

        for (row in keyRows) {
            val rowLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply {
                    topMargin = dp(2)
                }
            }
            for ((idx, spec) in row.withIndex()) {
                val btn = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                    text = spec.label
                    isAllCaps = false
                    minWidth = 0
                    minimumWidth = 0
                    minHeight = 0
                    minimumHeight = 0
                    setPadding(0, 0, 0, 0)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (spec.label.length > 2) 10.5f else 12f)
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        spec.weight
                    ).apply {
                        if (idx > 0) marginStart = dp(2)
                    }
                }
                when (spec) {
                    is KeySpec.Printable -> {
                        btn.setBackgroundColor(Color.parseColor("#2E3540"))
                        btn.setTextColor(Color.WHITE)
                        btn.setOnClickListener {
                            onPrintableKey(spec.base, spec.shifted, spec.code, spec.keyCode)
                        }
                    }
                    is KeySpec.Special -> {
                        btn.setBackgroundColor(spec.bgColor)
                        btn.setTextColor(spec.textColor)
                        btn.setOnClickListener {
                            onSpecialKey(spec.key, spec.code, spec.keyCode)
                        }
                    }
                    is KeySpec.Modifier -> {
                        btn.setBackgroundColor(Color.parseColor("#37474F"))
                        btn.setTextColor(Color.WHITE)
                        when (spec.modName) {
                            "ctrl" -> ctrlBtn = btn
                            "shift" -> shiftBtn = btn
                            "alt" -> altBtn = btn
                        }
                        btn.setOnClickListener {
                            onToggleModifier(spec.modName)
                        }
                    }
                }
                rowLayout.addView(btn)
            }
            panel.addView(rowLayout)
        }

        // Bottom resize grip row
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(18))
        }
        val resizeHint = TextView(context).apply {
            text = "اسحب الزاوية لتغيير الحجم"
            setTextColor(Color.parseColor("#78909C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            setPadding(0, 0, dp(4), 0)
        }
        val resizeGrip = TextView(context).apply {
            text = "◢"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#90CAF9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.MATCH_PARENT)
        }
        footer.addView(resizeHint)
        footer.addView(resizeGrip)
        panel.addView(footer)

        return PcKeyboardHandle(
            panel = panel,
            dragHeader = header,
            resizeGrip = resizeGrip,
            btnSmaller = btnSmaller,
            btnLarger = btnLarger,
            btnClose = btnClose,
            ctrlBtn = ctrlBtn,
            shiftBtn = shiftBtn,
            altBtn = altBtn
        )
    }
}

package io.solidcraft.apk

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.webkit.WebView

class SolidCraftWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : WebView(context, attrs, defStyleAttr) {

    var palmRejectionEnabled: Boolean = true
    var onPenBarrelChanged: ((Boolean) -> Unit)? = null

    private var lastStylusTimeMs: Long = 0L
    private var stylusDown: Boolean = false
    private var lastBarrelState: Boolean = false

    private fun isStylusTool(toolType: Int): Boolean {
        return toolType == MotionEvent.TOOL_TYPE_STYLUS ||
            toolType == MotionEvent.TOOL_TYPE_ERASER
    }

    private fun hasStylusPointer(event: MotionEvent): Boolean {
        for (i in 0 until event.pointerCount) {
            if (isStylusTool(event.getToolType(i))) return true
        }
        return false
    }

    private fun isBarrelPressed(event: MotionEvent): Boolean {
        val mask = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY
        return (event.buttonState and mask) != 0
    }

    private fun updateBarrel(pressed: Boolean) {
        if (pressed != lastBarrelState) {
            lastBarrelState = pressed
            onPenBarrelChanged?.invoke(pressed)
        }
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (event.pointerCount > 0 && isStylusTool(event.getToolType(0))) {
            lastStylusTimeMs = SystemClock.uptimeMillis()
            if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
                updateBarrel(false)
            } else {
                updateBarrel(isBarrelPressed(event))
            }
        }
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (hasStylusPointer(event)) {
            lastStylusTimeMs = SystemClock.uptimeMillis()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_POINTER_DOWN -> {
                    stylusDown = true
                    updateBarrel(isBarrelPressed(event))
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    stylusDown = false
                    updateBarrel(false)
                }
            }
            return super.onTouchEvent(event)
        }

        // Finger or palm touch
        if (palmRejectionEnabled) {
            if (stylusDown) {
                return true
            }
            if (event.pointerCount == 1 && (SystemClock.uptimeMillis() - lastStylusTimeMs) < 450L) {
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

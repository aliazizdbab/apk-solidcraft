package io.solidcraft.apk

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View

object FloatingPanelHelper {

    @SuppressLint("ClickableViewAccessibility")
    fun attachDragHandle(panel: View, handle: View, parent: View) {
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0f
        var startY = 0f

        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    panel.bringToFront()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = panel.x
                    startY = panel.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxX = (parent.width - panel.width).coerceAtLeast(0).toFloat()
                    val maxY = (parent.height - panel.height).coerceAtLeast(0).toFloat()
                    panel.x = (startX + (event.rawX - downRawX)).coerceIn(0f, maxX)
                    panel.y = (startY + (event.rawY - downRawY)).coerceIn(0f, maxY)
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachResizeHandle(
        panel: View,
        handle: View,
        parent: View,
        minW: Int,
        maxW: Int,
        minH: Int,
        maxH: Int
    ) {
        var downRawX = 0f
        var downRawY = 0f
        var startW = 0
        var startH = 0

        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    panel.bringToFront()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startW = if (panel.width > 0) panel.width else panel.layoutParams.width
                    startH = if (panel.height > 0) panel.height else panel.layoutParams.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val effMaxW = if (parent.width > 0) minOf(maxW, parent.width) else maxW
                    val effMaxH = if (parent.height > 0) minOf(maxH, parent.height) else maxH
                    val effMinW = minOf(minW, effMaxW)
                    val effMinH = minOf(minH, effMaxH)

                    val newW = (startW + (event.rawX - downRawX).toInt()).coerceIn(effMinW, effMaxW)
                    val newH = (startH + (event.rawY - downRawY).toInt()).coerceIn(effMinH, effMaxH)

                    val lp = panel.layoutParams
                    if (lp.width != newW || lp.height != newH) {
                        lp.width = newW
                        lp.height = newH
                        panel.layoutParams = lp
                        if (parent.width > 0) {
                            panel.x = panel.x.coerceIn(0f, (parent.width - newW).coerceAtLeast(0).toFloat())
                        }
                        if (parent.height > 0) {
                            panel.y = panel.y.coerceIn(0f, (parent.height - newH).coerceAtLeast(0).toFloat())
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    fun stepResize(
        panel: View,
        parent: View,
        deltaW: Int,
        deltaH: Int,
        minW: Int,
        maxW: Int,
        minH: Int,
        maxH: Int
    ) {
        val effMaxW = if (parent.width > 0) minOf(maxW, parent.width) else maxW
        val effMaxH = if (parent.height > 0) minOf(maxH, parent.height) else maxH
        val effMinW = minOf(minW, effMaxW)
        val effMinH = minOf(minH, effMaxH)

        val curW = if (panel.width > 0) panel.width else panel.layoutParams.width
        val curH = if (panel.height > 0) panel.height else panel.layoutParams.height

        val newW = (curW + deltaW).coerceIn(effMinW, effMaxW)
        val newH = (curH + deltaH).coerceIn(effMinH, effMaxH)

        val lp = panel.layoutParams
        lp.width = newW
        lp.height = newH
        panel.layoutParams = lp

        if (parent.width > 0) {
            panel.x = panel.x.coerceIn(0f, (parent.width - newW).coerceAtLeast(0).toFloat())
        }
        if (parent.height > 0) {
            panel.y = panel.y.coerceIn(0f, (parent.height - newH).coerceAtLeast(0).toFloat())
        }
    }

    fun clampToParent(panel: View, parent: View) {
        if (parent.width <= 0 || parent.height <= 0) return
        val lp = panel.layoutParams
        val w = if (panel.width > 0) panel.width else lp.width
        val h = if (panel.height > 0) panel.height else lp.height
        var resized = false
        if (w > parent.width) {
            lp.width = parent.width
            resized = true
        }
        if (h > parent.height) {
            lp.height = parent.height
            resized = true
        }
        if (resized) {
            panel.layoutParams = lp
        }
        val finalW = if (resized) lp.width else w
        val finalH = if (resized) lp.height else h
        val maxX = (parent.width - finalW).coerceAtLeast(0).toFloat()
        val maxY = (parent.height - finalH).coerceAtLeast(0).toFloat()
        panel.x = panel.x.coerceIn(0f, maxX)
        panel.y = panel.y.coerceIn(0f, maxY)
    }
}

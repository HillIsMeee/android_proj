package com.example.myapplication

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.annotation.ColorInt
import kotlin.math.abs
import kotlin.math.roundToInt

internal class FastScrollbar(
    private val view: View,
    private val metrics: () -> Metrics,
    private val onDrag: (Metrics, Float) -> Unit,
    private val onPress: () -> Unit = {},
    private val onActiveChanged: () -> Unit = {}
) {
    private val density = view.resources.displayMetrics.density
    private val pressSlop = ViewConfiguration.get(view.context).scaledTouchSlop * 2
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var gesture: Gesture? = null
    private var animator: ValueAnimator? = null
    private var thumbColor = 0
    private var outlineColor = 0
    private var gripColor = 0
    var emphasis = 0f
        private set
    val isDragging get() = gesture?.drag != null

    private val startDrag = Runnable {
        val press = gesture ?: return@Runnable
        val thumb = thumb() ?: return@Runnable
        press.drag = Drag(thumb.metrics, thumb.fraction, press.latestY)
        animateTo(1f)
        onActiveChanged()
    }

    fun setColors(@ColorInt thumb: Int, @ColorInt outline: Int, @ColorInt grip: Int) {
        if (thumbColor == thumb && outlineColor == outline && gripColor == grip) return
        thumbColor = thumb
        outlineColor = outline
        gripColor = grip
        view.invalidate()
    }

    fun thumb(): Thumb? {
        val metrics = metrics()
        val inset = (3f * density).roundToInt()
        val trackHeight = view.height - 2 * inset
        if (trackHeight <= 0 || metrics.extent <= 0 || metrics.scrollable <= 0) return null
        val minLength = minOf((24f * density).roundToInt(), trackHeight)
        val length = (trackHeight.toFloat() * metrics.extent / metrics.range).roundToInt().coerceIn(minLength, trackHeight)
        val fraction = (metrics.offset.toFloat() / metrics.scrollable).coerceIn(0f, 1f)
        val top = inset + ((trackHeight - length) * fraction).roundToInt()
        return Thumb(top, length, fraction, metrics)
    }

    fun draw(canvas: Canvas) {
        val thumb = thumb() ?: return
        val centerX = view.scrollX + view.width - 8f * density
        val top = view.scrollY + thumb.top.toFloat()
        val bottom = top + thumb.length
        val radius = (2f + 3f * emphasis) * density
        if (emphasis > 0f) {
            val border = 2f * emphasis * density
            paint.color = outlineColor
            canvas.drawRoundRect(centerX - radius - border, top - border, centerX + radius + border,
                bottom + border, radius + border, radius + border, paint)
        }
        paint.color = thumbColor
        paint.alpha = (210 + 45 * emphasis).roundToInt()
        canvas.drawRoundRect(centerX - radius, top, centerX + radius, bottom, radius, radius, paint)
        if (emphasis > 0f) {
            paint.color = gripColor
            paint.alpha = (255 * emphasis).roundToInt()
            val centerY = (top + bottom) / 2
            for (line in -1..1 step 2) {
                val y = centerY + line * 1.5f * density
                canvas.drawRoundRect(centerX - 2f * density, y - 0.5f * density, centerX + 2f * density,
                    y + 0.5f * density, density, density, paint)
            }
        }
    }

    fun handleTouch(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            finish()
            if (event.x >= view.width - view.paddingRight && thumb() != null) {
                gesture = Gesture(event.getPointerId(0), event.x, event.y)
                view.parent?.requestDisallowInterceptTouchEvent(true)
                onPress()
                view.postDelayed(
                    startDrag,
                    minOf(ViewConfiguration.getLongPressTimeout().toLong(), DRAG_ACTIVATION_TIMEOUT_MS)
                )
            }
        }
        val press = gesture ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val pointer = event.findPointerIndex(press.pointerId)
                if (pointer < 0) {
                    stopDrag(press)
                } else {
                    val y = event.getY(pointer)
                    val drag = press.drag
                    if (drag != null) {
                        dragTo(drag, y)
                    } else if (abs(event.getX(pointer) - press.x) > pressSlop || abs(y - press.y) > pressSlop) {
                        view.removeCallbacks(startDrag)
                    } else {
                        press.latestY = y
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == press.pointerId) stopDrag(press)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finish()
        }
        return true
    }

    fun detach() {
        finish()
        animator?.cancel()
        emphasis = 0f
    }

    private fun dragTo(drag: Drag, y: Float) {
        val delta = y - drag.startY
        // Keep the content in place when the press starts away from the thumb.
        val fraction = if (delta < 0f) {
            drag.fraction * (1f + delta / drag.startY.coerceAtLeast(1f))
        } else {
            val remaining = (view.height - 1f - drag.startY).coerceAtLeast(1f)
            drag.fraction + (1f - drag.fraction) * (delta / remaining)
        }
        onDrag(drag.metrics, fraction.coerceIn(0f, 1f))
    }

    private fun stopDrag(press: Gesture) {
        view.removeCallbacks(startDrag)
        if (press.drag != null) {
            press.drag = null
            animateTo(0f)
            onActiveChanged()
        }
    }

    private fun finish() {
        val press = gesture ?: return
        stopDrag(press)
        gesture = null
        view.parent?.requestDisallowInterceptTouchEvent(false)
    }

    private fun animateTo(target: Float) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(emphasis, target).apply {
            duration = 150L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                emphasis = it.animatedValue as Float
                view.invalidate()
            }
            start()
        }
    }

    data class Metrics(val extent: Int, val range: Int, val offset: Int) {
        val scrollable get() = range - extent
    }

    data class Thumb(val top: Int, val length: Int, val fraction: Float, val metrics: Metrics)

    private class Gesture(val pointerId: Int, val x: Float, val y: Float) {
        var latestY = y
        var drag: Drag? = null
    }

    private data class Drag(val metrics: Metrics, val fraction: Float, val startY: Float)

    private companion object {
        // Shorter than the system long-press timeout so the scrollbar starts dragging sooner.
        const val DRAG_ACTIVATION_TIMEOUT_MS = 200L
    }
}

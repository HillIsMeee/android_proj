package com.example.myapplication

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt

private const val MAX_FLING_DP_PER_SECOND = 2800

internal class DeviceRecyclerView(context: Context, attrs: AttributeSet?) : RecyclerView(context, attrs) {
    private val flingLimit = (MAX_FLING_DP_PER_SECOND * resources.displayMetrics.density).roundToInt()
    private val edgeSlop = ViewConfiguration.get(context).scaledTouchSlop * 2
    private val scrollbarExclusion = Rect()
    var onFastScrollChanged: (() -> Unit)? = null
    val scrollbar = FastScrollbar(
        this,
        metrics = { FastScrollbar.Metrics(computeVerticalScrollExtent(), computeVerticalScrollRange(), computeVerticalScrollOffset()) },
        onDrag = ::dragScrollbar,
        onPress = ::stopScroll,
        onActiveChanged = {
            updateScrollbarExclusion()
            onFastScrollChanged?.invoke()
        }
    )
    val isFastScrolling get() = scrollbar.isDragging

    override fun fling(velocityX: Int, velocityY: Int): Boolean =
        super.fling(velocityX, velocityY.coerceIn(-flingLimit, flingLimit))

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        scrollbar.handleTouch(event) || super.dispatchTouchEvent(event)

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        scrollbar.draw(canvas)
    }

    override fun onDetachedFromWindow() {
        scrollbar.detach()
        super.onDetachedFromWindow()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateScrollbarExclusion()
    }

    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        updateScrollbarExclusion()
    }

    override fun onScrollStateChanged(state: Int) {
        super.onScrollStateChanged(state)
        updateScrollbarExclusion()
    }

    private fun updateScrollbarExclusion() {
        if (Build.VERSION.SDK_INT < 29 || isFastScrolling || scrollState != SCROLL_STATE_IDLE) return
        val thumb = scrollbar.thumb()
        if (thumb == null) {
            if (!scrollbarExclusion.isEmpty) {
                scrollbarExclusion.setEmpty()
                systemGestureExclusionRects = emptyList()
            }
            return
        }
        val left = width - paddingRight
        val top = (thumb.top - edgeSlop).coerceAtLeast(0)
        val bottom = (thumb.top + thumb.length + edgeSlop).coerceAtMost(height)
        if (scrollbarExclusion.left != left || scrollbarExclusion.top != top ||
            scrollbarExclusion.right != width || scrollbarExclusion.bottom != bottom
        ) {
            scrollbarExclusion.set(left, top, width, bottom)
            systemGestureExclusionRects = listOf(Rect(scrollbarExclusion))
        }
    }

    private fun dragScrollbar(metrics: FastScrollbar.Metrics, fraction: Float) {
        val manager = layoutManager as? LinearLayoutManager ?: return
        val count = manager.itemCount
        if (count == 0) return
        // Jump to an adapter position so a long drag does not lay out the intervening rows.
        val estimatedRowHeight = metrics.range.toFloat() / count
        val distance = fraction * metrics.scrollable
        if (fraction == 1f) {
            manager.scrollToPositionWithOffset(count - 1, 0)
        } else {
            val position = (distance / estimatedRowHeight).toInt().coerceIn(0, count - 1)
            val offset = (distance - position * estimatedRowHeight).roundToInt()
            manager.scrollToPositionWithOffset(position, -offset)
        }
    }
}

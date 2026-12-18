package com.example.myapplication

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt

internal class PinnedAdvertisingDetails(
    context: Context,
    private val colors: ColorScheme,
    onShowRaw: () -> Unit
) : ScrollView(context) {
    private val density = resources.displayMetrics.density
    private val divider = GradientDrawable().also { it.setColor(colors.outlineVariant.toArgb()) }
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(4), 0, dp(8))
    }
    private val raw = text().apply {
        typeface = Typeface.MONOSPACE
        textSize = 12f
        contentDescription = resources.getString(R.string.raw_data)
        background = RippleDrawable(
            ColorStateList.valueOf(colors.primary.copy(alpha = 0.15f).toArgb()),
            roundedBackground(colors.surfaceVariant, 8), null
        )
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setOnClickListener { onShowRaw() }
    }
    private val scrollbar = FastScrollbar(
        this,
        metrics = { FastScrollbar.Metrics(height, content.height, scrollY) },
        onDrag = { metrics, fraction -> scrollTo(0, (metrics.scrollable * fraction).roundToInt()) },
        onPress = { fling(0) },
        onActiveChanged = ::applyPendingDetails
    )
    private var pendingDetails: Pair<Advertisement, Map<Int, String>>? = null
    var heightLimit = dp(156)
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    init {
        id = R.id.pinned_advertising_details
        isVerticalScrollBarEnabled = false
        setPadding(0, 0, dp(16), 0)
        setBackgroundColor(lerp(colors.surface, colors.surfaceVariant, 0.45f).toArgb())
        scrollbar.setColors(colors.primary.toArgb(), colors.primaryContainer.toArgb(), colors.onPrimary.toArgb())
        addView(content, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun bind(device: Advertisement, companies: Map<Int, String>, resetScroll: Boolean) {
        if (scrollbar.isDragging && !resetScroll) {
            pendingDetails = device to companies
            return
        }
        pendingDetails = null
        render(device, companies)
        if (resetScroll) scrollTo(0, 0)
    }

    private fun applyPendingDetails() {
        if (scrollbar.isDragging) return
        val (device, companies) = pendingDetails ?: return
        pendingDetails = null
        render(device, companies)
    }

    private fun render(device: Advertisement, companies: Map<Int, String>) {
        content.removeAllViews()
        val (overview, decoded) = device.advertisingDetails(resources, companies).partition {
            it.isMetadata || it.field?.type == 0xFF
        }
        overview.forEach { addSection(detailRow(it, companies)) }
        device.raw?.takeIf { it.isNotEmpty() }?.let {
            raw.text = it.previewHex()
            addSection(raw, verticalMargin = dp(7))
        }
        decoded.forEach { addSection(detailRow(it, companies)) }
    }

    private fun addSection(view: View, verticalMargin: Int = 0) {
        if (content.childCount > 0) {
            content.addView(View(context).apply { setBackgroundColor(colors.outlineVariant.toArgb()) }, MATCH_PARENT, dp(1))
        }
        content.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = verticalMargin
            bottomMargin = verticalMargin
        })
    }

    private fun detailRow(detail: AdvertisingDetail, companies: Map<Int, String>): View {
        val block = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(7), 0, dp(7))
        }
        val entry = detail.field?.takeUnless { it.truncated }
        val manufacturerId = entry?.takeIf { it.type == 0xFF && it.value.size >= 2 }?.value?.readAdUInt16(0)
        val flags = entry?.takeIf { it.type == 0x01 }?.value?.firstOrNull()?.toInt()?.and(0xFF)
        val label = detail.label
        if (label == null) {
            block.addView(text(detail.value))
            return block
        }

        val shortValue = detail.value.takeIf { detail.isMetadata || entry?.type == 0x0A }
        val badge = manufacturerId?.adHex(4) ?: flags?.adHex()
        val heading = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(label, colors.primary), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        block.addView(heading, MATCH_PARENT, WRAP_CONTENT)
        when {
            badge != null -> heading.addView(text(badge, colors.onPrimaryContainer).apply {
                textSize = 12f
                typeface = Typeface.MONOSPACE
                background = roundedBackground(colors.primaryContainer, 6)
                setPadding(dp(7), dp(2), dp(7), dp(2))
            })
            shortValue != null -> heading.addView(text(shortValue).apply {
                gravity = Gravity.END
                maxWidth = (this@PinnedAdvertisingDetails.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) / 2
                setPadding(dp(8), 0, 0, 0)
            })
        }

        val body = when {
            manufacturerId != null && entry != null -> {
                val payload = entry.value.copyOfRange(2, entry.value.size).previewHex()
                listOfNotNull(companies[manufacturerId], payload.takeIf { it.isNotEmpty() }).joinToString("\n")
            }
            flags != null -> resources.adFlagLabels(flags).joinToString("\n") { "•  $it" }
            shortValue == null -> detail.value
            else -> ""
        }
        if (body.isNotEmpty()) block.addView(text(body).apply { setPadding(0, dp(3), 0, 0) })
        return block
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) heightLimit
            else minOf(MeasureSpec.getSize(heightMeasureSpec), heightLimit)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST))
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        divider.setBounds(scrollX, scrollY, scrollX + width, scrollY + dp(1))
        divider.draw(canvas)
        scrollbar.draw(canvas)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        scrollbar.handleTouch(event) || super.dispatchTouchEvent(event)

    override fun onDetachedFromWindow() {
        pendingDetails = null
        scrollbar.detach()
        super.onDetachedFromWindow()
    }

    private fun text(value: String = "", color: Color = colors.onSurface) = TextView(context).apply {
        text = value
        textSize = 14f
        setTextColor(color.toArgb())
    }

    private fun roundedBackground(color: Color, radius: Int) = GradientDrawable().apply {
        setColor(color.toArgb())
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int) = (value * density).roundToInt()
}

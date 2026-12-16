package com.example.myapplication

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

@Composable
internal fun DeviceList(
    results: ScanResults,
    query: String,
    connections: Map<String, Connection>,
    ready: Boolean,
    onConnect: (Advertisement) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    AndroidView(
        // AndroidView does not clip partially visible RecyclerView rows to its Compose bounds.
        modifier = modifier.clipToBounds(),
        factory = { context ->
            RecyclerView(context).apply {
                id = R.id.device_list
                layoutManager = LinearLayoutManager(context)
                val deviceAdapter = DeviceAdapter(colors)
                adapter = deviceAdapter
                itemAnimator = null
                setHasFixedSize(true)
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(view: RecyclerView, newState: Int) {
                        if (newState != RecyclerView.SCROLL_STATE_IDLE) deviceAdapter.cancelPrewarm(view)
                        results.setScrolling(newState != RecyclerView.SCROLL_STATE_IDLE)
                    }
                })
            }
        },
        onRelease = { view ->
            (view.adapter as DeviceAdapter).cancelPrewarm(view)
            results.setScrolling(false)
        },
        update = { view ->
            // Observe scan batches here, outside the Compose header and search field.
            val rows = results.rows
            val devices = if (query.isEmpty()) rows else rows.filter { it.report.matches(query) }
            val adapter = view.adapter as DeviceAdapter
            adapter.ready = ready
            adapter.onConnect = onConnect
            adapter.active = connections.filterValues { it.state != LinkState.Disconnected }.keys
            adapter.submit(view, devices)
        }
    )
}

private class DeviceAdapter(private val colors: ColorScheme) : RecyclerView.Adapter<DeviceHolder>() {
    private var rows = emptyList<ScanRow>()
    private val expanded = mutableSetOf<String>()
    private var prewarm: Runnable? = null
    var ready = false
    var active: Set<String> = emptySet()
    var onConnect: (Advertisement) -> Unit = {}

    fun submit(view: RecyclerView, devices: List<ScanRow>) {
        if (devices !== rows && devices != rows) {
            val previous = rows
            rows = devices
            val appended = devices.size > previous.size && devices.subList(0, previous.size) == previous
            if (appended) {
                notifyItemRangeInserted(previous.size, devices.size - previous.size)
            } else {
                // A new scan or a different search can replace the entire filtered set.
                notifyDataSetChanged()
            }
            if (previous.isEmpty() && devices.isNotEmpty()) prewarmRows(view)
        }
        for (index in 0 until view.childCount) {
            val holder = view.getChildViewHolder(view.getChildAt(index)) as DeviceHolder
            val position = holder.bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) bind(holder, position)
        }
    }

    override fun getItemCount() = rows.size

    // Prepare a few spare rows between frames before the first fling needs them.
    private fun prewarmRows(view: RecyclerView) {
        cancelPrewarm(view)
        val rowType = getItemViewType(0)
        val pool = view.recycledViewPool
        val task = object : Runnable {
            override fun run() {
                val target = (itemCount - view.childCount).coerceIn(0, 4)
                if (!view.isAttachedToWindow || view.scrollState != RecyclerView.SCROLL_STATE_IDLE ||
                    pool.getRecycledViewCount(rowType) >= target
                ) {
                    prewarm = null
                    return
                }
                pool.putRecycledView(createViewHolder(view, rowType))
                view.postOnAnimationDelayed(this, 24L)
            }
        }
        prewarm = task
        view.postOnAnimationDelayed(task, 24L)
    }

    fun cancelPrewarm(view: RecyclerView) {
        prewarm?.let(view::removeCallbacks)
        prewarm = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.scan_device, parent, false)
        val holder = DeviceHolder(view, colors)
        view.setOnClickListener {
            val position = holder.bindingAdapterPosition
            val address = rows.getOrNull(position)?.address ?: return@setOnClickListener
            if (!expanded.add(address)) expanded.remove(address)
            bind(holder, position)
        }
        holder.connect.setOnClickListener {
            rows.getOrNull(holder.bindingAdapterPosition)?.let { onConnect(it.report) }
        }
        return holder
    }

    override fun onBindViewHolder(holder: DeviceHolder, position: Int) = bind(holder, position)

    // RecyclerView may reattach a cached row without rebinding it.
    override fun onViewAttachedToWindow(holder: DeviceHolder) {
        val position = holder.bindingAdapterPosition
        if (position != RecyclerView.NO_POSITION) bind(holder, position)
    }

    private fun bind(holder: DeviceHolder, position: Int) {
        val row = rows[position]
        holder.bind(row.report, row.address in expanded, row.address in active, ready)
    }
}

private class DeviceHolder(view: View, colors: ColorScheme) : RecyclerView.ViewHolder(view) {
    val connect: Button = view.findViewById(R.id.device_connect)
    private val name: TextView = view.findViewById(R.id.device_name)
    private val address: TextView = view.findViewById(R.id.device_address)
    private val signal: ImageView = view.findViewById(R.id.signal)
    private val rssi: TextView = view.findViewById(R.id.device_rssi)
    private val status: TextView = view.findViewById(R.id.connectability)
    private val count: TextView = view.findViewById(R.id.packet_count)
    private val expand: ImageView = view.findViewById(R.id.expand)
    private val detailsStub: ViewStub = view.findViewById(R.id.advertising_data_stub)
    private var details: TextView? = null
    private var previous: Advertisement? = null
    private var wasActive = false
    private val resources = view.resources

    init {
        val density = resources.displayMetrics.density
        fun background(color: Color, radius: Int, endColor: Color? = null): RippleDrawable {
            val shape = GradientDrawable().apply {
                if (endColor == null) {
                    setColor(color.toArgb())
                } else {
                    orientation = GradientDrawable.Orientation.TL_BR
                    setColors(intArrayOf(color.toArgb(), endColor.toArgb()))
                }
                cornerRadius = radius * density
            }
            return RippleDrawable(ColorStateList.valueOf(colors.primary.copy(alpha = 0.15f).toArgb()), shape, null)
        }
        view.background = background(colors.surface, 16)
        connect.background = background(colors.secondaryContainer, 24, colors.primaryContainer)
        connect.setTextColor(colors.onPrimaryContainer.toArgb())
        connect.typeface = Typeface.DEFAULT
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        name.setTextColor(colors.onSurface.toArgb())
        listOf(address, rssi, status, count).forEach {
            it.typeface = Typeface.DEFAULT
            it.setTextColor(colors.onSurfaceVariant.toArgb())
        }
        expand.setColorFilter(colors.onSurfaceVariant.toArgb())
        val dim = view.context.getDrawable(R.drawable.ic_signal)!!.mutate().apply {
            setTint(colors.primary.copy(alpha = 0.2f).toArgb())
        }
        val bright = view.context.getDrawable(R.drawable.ic_signal)!!.mutate().apply {
            setTint(colors.primary.toArgb())
        }
        signal.setImageDrawable(LayerDrawable(arrayOf(dim, ClipDrawable(bright, Gravity.LEFT, ClipDrawable.HORIZONTAL))))
    }

    fun bind(device: Advertisement, expanded: Boolean, active: Boolean, ready: Boolean) {
        val old = previous
        if (old == null || old.name != device.name) {
            name.text = device.name ?: resources.getString(R.string.unknown_device)
        }
        if (old?.address != device.address) address.text = device.address
        if (old == null || old.connectable != device.connectable) {
            status.setText(when (device.connectable) {
                true -> R.string.connectable
                false -> R.string.not_connectable
                null -> R.string.unknown_connectability
            })
        }
        if (old == null || wasActive != active) {
            connect.setText(if (active) R.string.view_services else R.string.connect)
            wasActive = active
        }
        val enabled = active || (ready && device.connectable != false)
        if (connect.isEnabled != enabled) {
            connect.isEnabled = enabled
            connect.alpha = if (enabled) 1f else 0.42f
        }
        if (old?.rssi != device.rssi) {
            signal.setImageLevel(((device.rssi + 100) / 10).coerceIn(1, 4) * 2500)
            rssi.text = resources.getString(R.string.rssi, device.rssi)
        }
        if (old?.count != device.count) {
            count.text = resources.getQuantityString(R.plurals.packets, device.count, device.count)
        }
        if (expanded) {
            val detailsView = details ?: (detailsStub.inflate() as TextView).also {
                it.typeface = Typeface.DEFAULT
                it.setTextColor(address.currentTextColor)
                details = it
            }
            if (!detailsView.isVisible || old !== device) detailsView.text = buildString {
                if (device.serviceUuids.isNotEmpty()) {
                    appendLine(resources.getString(R.string.advertised_services))
                    device.serviceUuids.forEach { appendLine(it) }
                }
                appendLine(resources.getString(R.string.raw_data))
                append(device.raw?.hexDump().orEmpty().ifEmpty { resources.getString(R.string.no_data) })
            }
            if (!detailsView.isVisible) {
                detailsView.isVisible = true
                expand.rotation = 180f
            }
        } else {
            details?.takeIf { it.isVisible }?.let {
                it.text = null
                it.isVisible = false
                expand.rotation = 0f
            }
        }
        previous = device
    }
}

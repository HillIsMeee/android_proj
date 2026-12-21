package com.example.myapplication

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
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
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.FontRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.myapplication.ui.theme.ConnectedDeviceGreen
import kotlin.math.roundToInt

@Composable
internal fun DeviceList(
    results: ScanResults,
    filteredRows: State<List<ScanRow>>,
    connections: Map<String, Connection>,
    ready: Boolean,
    onConnect: (Advertisement) -> Unit,
    companies: Map<Int, String>,
    onShowRaw: (Advertisement) -> Unit,
    sortOrder: ScanSort,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val showRaw by rememberUpdatedState(onShowRaw)
    AndroidView(
        // AndroidView does not clip partially visible RecyclerView rows to its Compose bounds.
        modifier = modifier.clipToBounds(),
        factory = { context ->
            (LayoutInflater.from(context).inflate(R.layout.scan_device_list, null) as DeviceRecyclerView).apply {
                id = R.id.device_list
                layoutManager = LinearLayoutManager(context)
                val deviceAdapter = DeviceAdapter(context, colors, onShowRaw = { showRaw(it) })
                adapter = deviceAdapter
                itemAnimator = null
                setHasFixedSize(true)
                // Keep recently unbound rows ready so flings do not inflate and lay out every frame.
                setItemViewCacheSize(8)
                recycledViewPool.setMaxRecycledViews(0, 10)
                fun updateScrollState() {
                    val scrolling = isFastScrolling || scrollState != RecyclerView.SCROLL_STATE_IDLE
                    if (scrolling) deviceAdapter.cancelPrewarm(this)
                    results.setScrolling(scrolling)
                }
                onFastScrollChanged = ::updateScrollState
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(view: RecyclerView, newState: Int) {
                        updateScrollState()
                    }
                })
            }
        },
        onRelease = { view ->
            (view.adapter as DeviceAdapter).cancelPrewarm(view)
            results.setScrolling(false)
        },
        update = { view ->
            val adapter = view.adapter as DeviceAdapter
            adapter.ready = ready
            adapter.onConnect = onConnect
            adapter.companies = companies
            adapter.connections = connections
            view.scrollbar.setColors(colors.primary.toArgb(), colors.primaryContainer.toArgb(), colors.onPrimary.toArgb())
            adapter.submit(view, filteredRows.value, sortOrder)
        }
    )
}

@Composable
internal fun PinnedDeviceCard(
    device: Advertisement,
    companies: Map<Int, String>,
    onViewServices: (Advertisement) -> Unit,
    onShowRaw: (Advertisement) -> Unit,
    detailsHeightLimit: Dp,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val currentDevice by rememberUpdatedState(device)
    val viewServices by rememberUpdatedState(onViewServices)
    val showRaw by rememberUpdatedState(onShowRaw)
    val detailsHeight = with(LocalDensity.current) { detailsHeightLimit.roundToPx() }
    var expanded by remember(device.address) { mutableStateOf(false) }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            LayoutInflater.from(context).inflate(R.layout.scan_device, null).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                val holder = DeviceHolder(
                    this, colors,
                    context.loadDeviceTypeface(R.font.katibeh_regular),
                    context.loadDeviceTypeface(R.font.maple_mono_medium),
                    onShowRaw = { showRaw(it) }, pinned = true
                )
                tag = holder
                findViewById<View>(R.id.device_header).setOnClickListener { expanded = !expanded }
                holder.connect.setOnClickListener { viewServices(currentDevice) }
            }
        },
        update = { view ->
            (view.tag as DeviceHolder).bind(device, expanded, ready = true, companies, detailsHeight = detailsHeight)
        }
    )
}

private object ScanRowDiff : DiffUtil.ItemCallback<ScanRow>() {
    override fun areItemsTheSame(old: ScanRow, new: ScanRow) = old.address == new.address

    // A scan row also carries a live report. Visible holders receive those updates separately.
    override fun areContentsTheSame(old: ScanRow, new: ScanRow) = old === new
}

private class DeviceAdapter(
    context: Context,
    private val colors: ColorScheme,
    private val onShowRaw: (Advertisement) -> Unit
) : ListAdapter<ScanRow, DeviceHolder>(ScanRowDiff) {
    private val nameTypeface = context.loadDeviceTypeface(R.font.katibeh_regular)
    private val connectTypeface = context.loadDeviceTypeface(R.font.maple_mono_medium)
    private val inflater = LayoutInflater.from(context)
    private var submittedRows = emptyList<ScanRow>()
    private var submittedSort = ScanSort.Discovery
    private var scrollToTop = false
    private val expanded = mutableSetOf<String>()
    private var prewarm: Runnable? = null
    var ready = false
    var connections: Map<String, Connection> = emptyMap()
    var companies: Map<Int, String> = emptyMap()
    var onConnect: (Advertisement) -> Unit = {}

    fun submit(view: RecyclerView, devices: List<ScanRow>, sortOrder: ScanSort) {
        if (submittedSort != sortOrder) {
            submittedSort = sortOrder
            scrollToTop = true
            if (currentList == devices) scrollToStart(view)
        }
        if (devices != submittedRows) {
            submittedRows = devices
            val wasEmpty = currentList.isEmpty()
            submitList(devices) {
                if (scrollToTop) scrollToStart(view)
                if (wasEmpty && currentList.isNotEmpty()) prewarmRows(view)
            }
        }
        for (index in 0 until view.childCount) {
            val holder = view.getChildViewHolder(view.getChildAt(index)) as DeviceHolder
            val position = holder.bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) bind(holder, position)
        }
    }

    private fun scrollToStart(view: RecyclerView) {
        scrollToTop = false
        if (itemCount > 0) view.scrollToPosition(0)
    }

    // Prepare a few spare rows between frames before the first fling needs them.
    private fun prewarmRows(view: RecyclerView) {
        cancelPrewarm(view)
        val rowType = getItemViewType(0)
        val pool = view.recycledViewPool
        val task = object : Runnable {
            override fun run() {
                val target = (itemCount - view.childCount).coerceIn(0, 8)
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
        val view = inflater.inflate(R.layout.scan_device, parent, false)
        val holder = DeviceHolder(view, colors, nameTypeface, connectTypeface, onShowRaw)
        view.setOnClickListener {
            val position = holder.bindingAdapterPosition
            val address = currentList.getOrNull(position)?.address ?: return@setOnClickListener
            if (!expanded.add(address)) expanded.remove(address)
            bind(holder, position)
        }
        holder.connect.setOnClickListener {
            currentList.getOrNull(holder.bindingAdapterPosition)?.let { onConnect(it.report) }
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
        val row = getItem(position)
        holder.bind(row.report, row.address in expanded, ready, companies, connection = connections[row.address])
    }
}

private class DeviceHolder(
    view: View,
    private val colors: ColorScheme,
    private val nameTypeface: Typeface?,
    private val connectTypeface: Typeface?,
    private val onShowRaw: (Advertisement) -> Unit,
    private val pinned: Boolean = false
) : RecyclerView.ViewHolder(view) {
    val connect: Button = view.findViewById(R.id.device_connect)
    private val defaultConnectTransformation = connect.transformationMethod
    private val name: TextView = view.findViewById(R.id.device_name)
    private val address: TextView = view.findViewById(R.id.device_address)
    private val signal: ImageView = view.findViewById(R.id.signal)
    private val rssi: TextView = view.findViewById(R.id.device_rssi)
    private val status: TextView = view.findViewById(R.id.connectability)
    private val count: TextView = view.findViewById(R.id.packet_count)
    private val expand: ImageView = view.findViewById(R.id.expand)
    private val detailsStub: ViewStub = view.findViewById(R.id.advertising_data_stub)
    private var details: View? = null
    private var pinnedDetails: PinnedAdvertisingDetails? = null
    private var displayedCompanies: Map<Int, String>? = null
    private var previous: Advertisement? = null
    private var previousConnection: Connection? = null
    private var previousExpanded = false
    private var previousReady = false
    private var previousDetailsHeight = 0
    private var buttonLabel = 0
    private var buttonPending = false
    private var connectionError: BleError? = null
    private var errorLabel: TextView? = null
    private val resources = view.resources

    private fun buttonBackground(pending: Boolean): RippleDrawable {
        val density = resources.displayMetrics.density
        val shape = GradientDrawable().apply {
            if (pending) {
                orientation = GradientDrawable.Orientation.TL_BR
                setColors(intArrayOf(this@DeviceHolder.colors.primary.toArgb(), this@DeviceHolder.colors.primary.copy(alpha = 0.78f).toArgb()))
            } else {
                orientation = GradientDrawable.Orientation.TL_BR
                setColors(intArrayOf(this@DeviceHolder.colors.secondaryContainer.toArgb(), this@DeviceHolder.colors.primaryContainer.toArgb()))
            }
            cornerRadius = 24 * density
        }
        return RippleDrawable(ColorStateList.valueOf(colors.primary.copy(alpha = 0.15f).toArgb()), shape, null)
    }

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
        val cardRadius = 16
        view.background = background(colors.surface, cardRadius)
        connect.background = buttonBackground(pending = false)
        connect.setTextColor(colors.onPrimaryContainer.toArgb())
        name.setTextColor(colors.onSurface.toArgb())
        if (pinned) {
            view.clipToOutline = true
            view.isFocusable = false
            val borderColor = colors.primary.copy(alpha = 0.55f).compositeOver(colors.surface)
            // The foreground keeps the border visible over the details pane's background.
            view.foreground = GradientDrawable().apply {
                setColor(Color.Transparent.toArgb())
                cornerRadius = cardRadius * density
                setStroke(density.roundToInt().coerceAtLeast(1), borderColor.toArgb())
            }
            val size = (6 * density).roundToInt()
            val indicator = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ConnectedDeviceGreen.toArgb())
                setBounds(0, 0, size, size)
            }
            name.compoundDrawablePadding = (6 * density).roundToInt()
            name.setCompoundDrawablesRelative(null, null, indicator, null)
        }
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

    fun bind(
        device: Advertisement,
        expanded: Boolean,
        ready: Boolean,
        companies: Map<Int, String>,
        connection: Connection? = null,
        detailsHeight: Int = 0
    ) {
        val old = previous
        // Skip rows whose inputs did not change. Scan publications rebind every visible row,
        // but usually only a subset of them received packets.
        if (old === device && previousConnection === connection && previousExpanded == expanded &&
            previousReady == ready && previousDetailsHeight == detailsHeight &&
            (!expanded || displayedCompanies === companies)
        ) return
        if (old == null || old.name != device.name) {
            val reportedName = device.name
            val typeface = if (reportedName != null) nameTypeface else null
            name.typeface = typeface ?: Typeface.DEFAULT_BOLD
            name.textSize = if (typeface != null) 26f else 16f
            name.text = reportedName ?: resources.getString(R.string.unknown_device)
        }
        if (old?.address != device.address) address.text = device.address
        if (old == null || old.connectable != device.connectable) {
            status.setText(when (device.connectable) {
                true -> R.string.connectable
                false -> R.string.not_connectable
                null -> R.string.unknown_connectability
            })
        }
        val pendingConnection = connection != null && connection.state != LinkState.Disconnected
        val label = when {
            pinned -> R.string.view_services
            pendingConnection -> R.string.connecting
            else -> R.string.connect
        }
        if (label != buttonLabel) {
            val typeface = connectTypeface.takeIf {
                label == R.string.connect || label == R.string.connecting || label == R.string.view_services
            }
            connect.typeface = typeface ?: Typeface.DEFAULT
            connect.transformationMethod = defaultConnectTransformation.takeIf { pinned }
            connect.textSize = when {
                label == R.string.view_services -> 14f
                typeface != null -> 16f
                else -> 14f
            }
            connect.setText(label)
            buttonLabel = label
        }
        if (buttonPending != pendingConnection) {
            connect.background = buttonBackground(pendingConnection)
            connect.setTextColor(if (pendingConnection) colors.onPrimary.toArgb() else colors.onPrimaryContainer.toArgb())
            buttonPending = pendingConnection
        }
        val enabled = pinned || (ready && !pendingConnection && device.connectable != false)
        if (connect.isEnabled != enabled) {
            connect.isEnabled = enabled
            connect.alpha = if (enabled) 1f else 0.42f
        }
        bindConnectionError(connection?.error)
        if (old?.rssi != device.rssi) {
            signal.setImageLevel(((device.rssi + 100) / 10).coerceIn(1, 4) * 2500)
            rssi.text = resources.getString(R.string.rssi, device.rssi)
        }
        if (old?.count != device.count) {
            count.text = resources.getQuantityString(R.plurals.packets, device.count, device.count)
        }
        if (expanded) {
            if (pinned) {
                val pane = pinnedDetails ?: PinnedAdvertisingDetails(itemView.context, colors) {
                    previous?.let(onShowRaw)
                }.also {
                    it.isVisible = false
                    (itemView as LinearLayout).addView(it, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    pinnedDetails = it
                }
                pane.heightLimit = detailsHeight
                if (detailsChanged(pane, device, old, companies)) {
                    pane.bind(device, companies, resetScroll = !pane.isVisible || old?.address != device.address)
                }
                pane.isVisible = true
                expand.rotation = 180f
            } else {
                showDetails(device, old, companies)
            }
        } else {
            pinnedDetails?.isVisible = false
            details?.takeIf { it.isVisible }?.let {
                it.isVisible = false
                it.findViewById<TextView>(R.id.advertising_summary).text = null
            }
            expand.rotation = 0f
        }
        previous = device
        previousConnection = connection
        previousExpanded = expanded
        previousReady = ready
        previousDetailsHeight = detailsHeight
    }

    private fun bindConnectionError(error: BleError?) {
        if (connectionError == error) return
        connectionError = error
        if (error == null) {
            errorLabel?.isVisible = false
            return
        }
        val label = errorLabel ?: TextView(itemView.context).apply {
            textSize = 12f
            setTextColor(colors.error.toArgb())
            setPadding(0, (6 * resources.displayMetrics.density).roundToInt(), 0, 0)
            itemView.findViewById<LinearLayout>(R.id.device_header).addView(this)
            errorLabel = this
        }
        label.text = error.code?.let { resources.getString(error.message, it) } ?: resources.getString(error.message)
        label.isVisible = true
    }

    private fun showDetails(device: Advertisement, old: Advertisement?, companies: Map<Int, String>) {
        val detailsView = details ?: detailsStub.inflate().also { inflated ->
            inflated.findViewById<TextView>(R.id.advertising_summary).setTextColor(colors.onSurface.toArgb())
            inflated.findViewById<Button>(R.id.advertising_raw).apply {
                setTextColor(colors.primary.toArgb())
                setOnClickListener { previous?.let(onShowRaw) }
            }
            details = inflated
        }
        if (detailsChanged(detailsView, device, old, companies)) {
            detailsView.findViewById<TextView>(R.id.advertising_summary).text =
                device.advertisingSummary(resources, companies, colors.primary.toArgb())
            detailsView.findViewById<Button>(R.id.advertising_raw).isVisible = device.raw?.isNotEmpty() == true
        }
        if (!detailsView.isVisible) {
            detailsView.isVisible = true
            expand.rotation = 180f
        }
    }

    // RSSI and packet counts can change without changing the contents of an advertisement.
    private fun detailsChanged(view: View, device: Advertisement, old: Advertisement?, companies: Map<Int, String>): Boolean {
        val changed = !view.isVisible || old == null || displayedCompanies !== companies ||
            old.legacy != device.legacy || old.truncated != device.truncated || old.deviceType != device.deviceType ||
            old.serviceUuids != device.serviceUuids || !old.raw.contentEquals(device.raw)
        displayedCompanies = companies
        return changed
    }
}

private fun Context.loadDeviceTypeface(@FontRes font: Int): Typeface? = try {
    ResourcesCompat.getFont(this, font)
} catch (_: Resources.NotFoundException) {
    null
}

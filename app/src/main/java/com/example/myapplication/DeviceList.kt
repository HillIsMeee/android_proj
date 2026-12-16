package com.example.myapplication

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.FontRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val MAX_FLING_DP_PER_SECOND = 2800

@Composable
internal fun DeviceList(
    results: ScanResults,
    filteredRows: State<List<ScanRow>>,
    connections: Map<String, Connection>,
    ready: Boolean,
    onConnect: (Advertisement) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val appContext = LocalContext.current.applicationContext
    val companies by produceState(emptyMap<Int, String>(), appContext) {
        value = withContext(Dispatchers.IO) { appContext.loadBluetoothCompanies() }
    }
    var rawAdvertisement by remember { mutableStateOf<Advertisement?>(null) }
    AndroidView(
        // AndroidView does not clip partially visible RecyclerView rows to its Compose bounds.
        modifier = modifier.clipToBounds(),
        factory = { context ->
            (LayoutInflater.from(context).inflate(R.layout.scan_device_list, null) as DeviceRecyclerView).apply {
                id = R.id.device_list
                layoutManager = LinearLayoutManager(context)
                val deviceAdapter = DeviceAdapter(context, colors, onShowRaw = { rawAdvertisement = it })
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
            val adapter = view.adapter as DeviceAdapter
            adapter.ready = ready
            adapter.onConnect = onConnect
            adapter.companies = companies
            adapter.active = connections.filterValues { it.state != LinkState.Disconnected }.keys
            adapter.submit(view, filteredRows.value)
        }
    )
    rawAdvertisement?.let { advertisement ->
        RawAdvertisingDialog(advertisement, onDismiss = { rawAdvertisement = null })
    }
}

internal class DeviceRecyclerView(context: Context, attrs: AttributeSet?) : RecyclerView(context, attrs) {
    private val flingLimit = (MAX_FLING_DP_PER_SECOND * resources.displayMetrics.density).roundToInt()

    init {
        verticalScrollbarPosition = View.SCROLLBAR_POSITION_RIGHT
    }

    override fun fling(velocityX: Int, velocityY: Int): Boolean =
        super.fling(velocityX, velocityY.coerceIn(-flingLimit, flingLimit))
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
    private var submittedRows = emptyList<ScanRow>()
    private val expanded = mutableSetOf<String>()
    private var prewarm: Runnable? = null
    var ready = false
    var active: Set<String> = emptySet()
    var companies: Map<Int, String> = emptyMap()
    var onConnect: (Advertisement) -> Unit = {}

    fun submit(view: RecyclerView, devices: List<ScanRow>) {
        if (devices != submittedRows) {
            submittedRows = devices
            val wasEmpty = currentList.isEmpty()
            submitList(devices) {
                if (wasEmpty && currentList.isNotEmpty()) prewarmRows(view)
            }
        }
        for (index in 0 until view.childCount) {
            val holder = view.getChildViewHolder(view.getChildAt(index)) as DeviceHolder
            val position = holder.bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) bind(holder, position)
        }
    }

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
        holder.bind(row.report, row.address in expanded, row.address in active, ready, companies)
    }
}

private class DeviceHolder(
    view: View,
    private val colors: ColorScheme,
    private val nameTypeface: Typeface?,
    private val connectTypeface: Typeface?,
    private val onShowRaw: (Advertisement) -> Unit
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
    private var displayedCompanies: Map<Int, String>? = null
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

    fun bind(device: Advertisement, expanded: Boolean, active: Boolean, ready: Boolean, companies: Map<Int, String>) {
        val old = previous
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
        if (old == null || wasActive != active) {
            val typeface = if (active) null else connectTypeface
            connect.typeface = typeface ?: Typeface.DEFAULT
            connect.transformationMethod = if (active) defaultConnectTransformation else null
            connect.textSize = if (typeface != null) 16f else 14f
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
            showDetails(device, old, companies)
        } else {
            details?.takeIf { it.isVisible }?.let {
                it.isVisible = false
                it.findViewById<TextView>(R.id.advertising_summary).text = null
                expand.rotation = 0f
            }
        }
        previous = device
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
        // RSSI and packet counts can change without changing the contents of an advertisement.
        if (!detailsView.isVisible || old == null || displayedCompanies !== companies ||
            old.legacy != device.legacy || old.truncated != device.truncated || old.deviceType != device.deviceType ||
            old.serviceUuids != device.serviceUuids || !old.raw.contentEquals(device.raw)
        ) {
            detailsView.findViewById<TextView>(R.id.advertising_summary).text =
                device.advertisingSummary(resources, companies, colors.primary.toArgb())
            detailsView.findViewById<Button>(R.id.advertising_raw).isVisible = device.raw?.isNotEmpty() == true
            displayedCompanies = companies
        }
        if (!detailsView.isVisible) {
            detailsView.isVisible = true
            expand.rotation = 180f
        }
    }
}

private fun Context.loadDeviceTypeface(@FontRes font: Int): Typeface? = try {
    ResourcesCompat.getFont(this, font)
} catch (_: Resources.NotFoundException) {
    null
}

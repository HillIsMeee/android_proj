package com.example.myapplication

import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.content.ClipboardManager
import android.view.View
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click as touchClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.recyclerview.widget.RecyclerView
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isEnabled
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withSubstring
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.hamcrest.Matchers.not
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class BleScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val watch = Advertisement("D6:51:26:C0:10:12", "Hill Watch", -51, true, raw = byteArrayOf(2, 1, 6))
    private val beacon = Advertisement("C1:F4:D2:34:01:50", null, -76, false)

    @Test
    fun filterHistory_keepsFiveEntriesAndAppliesSelectedFilter() {
        val preferences = compose.activity.getSharedPreferences("filter-history-test", 0)
        val history = FilterHistory(preferences)
        listOf("oldest", "sensor", "band", "beacon", "hill", "watch").forEach(history::record)
        history.record(" HILL ")
        history.record(" ")
        val saved = FilterHistory(preferences)
        assertEquals(listOf("HILL", "watch", "beacon", "band", "sensor"), saved.entries)
        val results = ScanResults().apply {
            repeat(240) { index ->
                val name = if (index % 20 == 0) "Band $index" else "Device $index"
                record(watch.copy(address = "test-device-$index", name = name))
            }
            publish()
        }

        compose.setContent {
            var query by remember { mutableStateOf("") }
            MyApplicationTheme(dynamicColor = false) {
                ScannerScreen(
                    Requirement.Ready, true, results, emptyMap(), null, query,
                    onQueryChange = { query = it }, onScan = {}, onSettings = {}, onConnect = {},
                    filterHistory = saved.entries, onFilterCommitted = saved::record
                )
            }
        }
        val field = compose.onNodeWithText(compose.activity.getString(R.string.search_hint))
        field.performTouchInput { touchClick() }
        compose.onNodeWithText(compose.activity.getString(R.string.filter_history)).assertIsDisplayed()
        compose.onNodeWithText("oldest").assertDoesNotExist()
        compose.onNodeWithText("band").performClick()
        compose.onNodeWithText("band").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.filter_history)).assertDoesNotExist()
        scanCount(12, 240).assertIsDisplayed()
        waitForListedDevices(12)
        compose.onNodeWithText("band").performTextReplacement("band2")
        compose.onNodeWithText("band2").performImeAction()
        val recent = listOf("band2", "band", "HILL", "watch", "beacon")
        assertEquals(recent, FilterHistory(preferences).entries)
        val clearButton = compose.onNodeWithContentDescription(compose.activity.getString(R.string.clear_filter))
        clearButton.performTouchInput { touchClick() }
        field.assertIsDisplayed()
        clearButton.assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.filter_history)).assertDoesNotExist()
        waitForListedDevices(240)
        assertEquals(recent, FilterHistory(preferences).entries)
    }

    @Test
    fun scanner_expandedAdvertisementShowsDecodedFieldsAndRawValues() {
        val example = "0201020A094732365F495445434809FF00076DFD8E7350A003030088"
        val results = ScanResults().apply {
            record(watch.copy(name = "G26_ITECH", raw = example.hexToByteArray(), legacy = true))
            publish()
        }
        compose.setContent {
            MyApplicationTheme(dynamicColor = false) {
                ScannerScreen(
                    Requirement.Ready, true, results, emptyMap(), null, "",
                    onQueryChange = {}, onScan = {}, onSettings = {}, onConnect = {}
                )
            }
        }

        onView(withText("G26_ITECH")).perform(click())
        compose.waitUntil {
            compose.runOnUiThread {
                compose.activity.findViewById<TextView>(R.id.advertising_summary)
                    ?.text?.contains("TraqFreq LLC <0x0700>") == true
            }
        }
        onView(withSubstring("0x8800")).check(matches(isDisplayed()))
        onView(withId(R.id.advertising_raw)).perform(click())
        compose.onNodeWithText("0x$example").assertIsDisplayed()
        compose.onNodeWithText("0xFF").assertIsDisplayed()
        compose.onNodeWithText("0x00076DFD8E7350A0").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.ad_copy)).performClick()
        compose.runOnIdle {
            val clipboard = compose.activity.getSystemService(ClipboardManager::class.java)
            assertEquals("0x$example", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        }
    }

    @Test
    fun scanner_filtersDevicesAndKeepsQueryThroughRescan() {
        var selected: Advertisement? = null
        val results = ScanResults().apply {
            record(watch)
            record(beacon)
            publish()
        }
        compose.setContent {
            var query by remember { mutableStateOf("") }
            MyApplicationTheme(dynamicColor = false) {
                ScannerScreen(
                    Requirement.Ready, false, results, emptyMap(), null, query,
                    onQueryChange = { query = it }, onScan = { results.reset(emptySet()) }, onSettings = {},
                    onConnect = { selected = it }
                )
            }
        }
        onView(withText(compose.activity.getString(R.string.unknown_device))).check(matches(isDisplayed()))
        onView(org.hamcrest.Matchers.allOf(withText(compose.activity.getString(R.string.connect)), not(isEnabled()))).check(matches(isDisplayed()))
        onView(withText("Hill Watch")).perform(click())
        onView(withSubstring("0x06")).check(matches(isDisplayed()))
        onView(withId(R.id.advertising_raw)).perform(click())
        compose.onNodeWithText("0x020106").assertIsDisplayed()
        compose.onNodeWithText("0x01").assertIsDisplayed()
        compose.onNodeWithText("0x06").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(android.R.string.ok)).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.search_hint)).performTextInput("hill")
        scanCount(1, 2).assertIsDisplayed()
        waitForListedDevices(1)
        onView(withText(compose.activity.getString(R.string.unknown_device))).check(doesNotExist())
        onView(withId(R.id.device_connect)).perform(click())
        compose.runOnIdle { assertEquals(watch, selected) }
        compose.onNodeWithText(compose.activity.getString(R.string.start_scan)).performClick()
        compose.onNodeWithText("hill").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.empty_title)).assertIsDisplayed()
        scanCount(0, 0).assertIsDisplayed()
        compose.runOnIdle {
            results.record(beacon)
            results.record(watch)
            results.record(beacon.copy(address = "C1:F4:D2:34:01:51"))
            results.publish()
        }
        scanCount(1, 3).assertIsDisplayed()
        waitForListedDevices(1)
        onView(withText(compose.activity.getString(R.string.unknown_device))).check(doesNotExist())
        onView(withText("Hill Watch")).check(matches(isDisplayed()))
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.clear_filter)).performClick()
        scanCount(3, 3).assertIsDisplayed()
        waitForListedDevices(3)
    }

    private fun waitForListedDevices(count: Int) {
        compose.waitUntil {
            compose.runOnUiThread {
                compose.activity.findViewById<RecyclerView>(R.id.device_list)?.adapter?.itemCount == count
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun partiallyScrolledRow_doesNotDrawOverSearchOrHeading() {
        val results = ScanResults().apply {
            record(watch)
            repeat(20) { record(beacon.copy(address = "beacon-$it")) }
            publish()
        }
        compose.setContent {
            MyApplicationTheme(dynamicColor = false) {
                ScannerScreen(
                    Requirement.Ready, true, results, emptyMap(), null, "",
                    onQueryChange = {}, onScan = {}, onSettings = {}, onConnect = {}
                )
            }
        }
        val search = compose.onNodeWithText(compose.activity.getString(R.string.search_hint))
        val count = results.rows.size
        val heading = scanCount(count, count)
        val searchBefore = search.captureToImage().toPixelMap()
        val headingBefore = heading.captureToImage().toPixelMap()
        compose.runOnIdle {
            val list = compose.activity.findViewById<RecyclerView>(R.id.device_list)
            val first = list.getChildAt(0)
            assertTrue(list.isVerticalScrollBarEnabled)
            assertEquals(View.SCROLLBAR_POSITION_RIGHT, list.verticalScrollbarPosition)
            val velocities = mutableListOf<Int>()
            list.onFlingListener = object : RecyclerView.OnFlingListener() {
                override fun onFling(velocityX: Int, velocityY: Int): Boolean {
                    velocities += velocityY
                    return true
                }
            }
            assertTrue(list.fling(0, Int.MAX_VALUE))
            assertTrue(list.fling(0, Int.MIN_VALUE))
            list.onFlingListener = null
            val limit = (2800 * list.resources.displayMetrics.density).roundToInt()
            assertEquals(listOf(limit, -limit), velocities)
            list.scrollBy(0, first.height * 4 / 5)
            assertTrue(first.top < 0 && first.bottom > 0)
        }
        fun assertUnobscured(node: SemanticsNodeInteraction, before: PixelMap) {
            val after = node.captureToImage().toPixelMap()
            assertEquals(before.width, after.width)
            assertEquals(before.height, after.height)
            // Allow minor differences in text antialiasing between frames.
            for (y in 0 until before.height step 3) {
                for (x in 0 until before.width step 3) {
                    assertTrue(abs(before[x, y].red - after[x, y].red) < 0.05f)
                }
            }
        }
        assertUnobscured(search, searchBefore)
        assertUnobscured(heading, headingBefore)
    }

    private fun scanCount(count: Int, total: Int): SemanticsNodeInteraction {
        val resources = compose.activity.resources
        return compose.onNodeWithText(
            resources.getString(
                R.string.scan_count_summary,
                resources.getQuantityString(R.plurals.scan_count, count, count),
                total
            )
        )
    }

    @Test
    fun scrollingAwayAndBack_refreshesSignalAndKeepsExpansionWithDevice() {
        val results = ScanResults().apply {
            record(watch)
            repeat(50) { record(beacon.copy(address = "beacon-$it")) }
            publish()
        }
        compose.setContent {
            MyApplicationTheme(dynamicColor = false) {
                ScannerScreen(
                    Requirement.Ready, true, results, emptyMap(), null, "",
                    onQueryChange = {}, onScan = {}, onSettings = {}, onConnect = {}
                )
            }
        }
        onView(withText("Hill Watch")).perform(click())
        compose.runOnIdle {
            results.record(watch.copy(rssi = -56))
            results.publish()
        }
        onView(withText("-56 dBm")).check(matches(isDisplayed()))
        compose.runOnIdle {
            compose.activity.findViewById<RecyclerView>(R.id.device_list).scrollToPosition(50)
        }
        onView(withText("beacon-49")).check(matches(isDisplayed()))
        onView(withSubstring("0x06")).check(doesNotExist())
        compose.runOnIdle {
            results.record(watch.copy(rssi = -62))
            results.publish()
            compose.activity.findViewById<RecyclerView>(R.id.device_list).scrollToPosition(0)
        }
        onView(withText("-62 dBm")).check(matches(isDisplayed()))
        onView(withSubstring("0x06")).check(matches(isDisplayed()))
    }

    @Test
    fun device_showsServiceAndCharacteristicAndClearsThemOnDisconnect() {
        val service = BluetoothGattService(
            UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb"),
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        ).apply {
            addCharacteristic(
                BluetoothGattCharacteristic(
                    UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb"),
                    BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                    0
                ).apply { addDescriptor(BluetoothGattDescriptor(clientConfigurationUuid, 0)) }
            )
        }.toGattService()
        val id = service.idOf(service.characteristics.single())
        var write: Triple<GattCharacteristicId, GattWriteMode, String>? = null
        compose.setContent {
            var connection by remember { mutableStateOf(Connection(LinkState.Connected, listOf(service))) }
            MyApplicationTheme(dynamicColor = false) {
                DeviceScreen(
                    watch, connection, onBack = {},
                    onDisconnect = { connection = Connection(LinkState.Disconnected) },
                    onReconnect = { connection = Connection(LinkState.Connecting) },
                    onRead = {},
                    onReceive = { target, enabled ->
                        val transfer = GattTransfer(receiving = enabled).apply { recordReceived("收到".encodeToByteArray()) }
                        connection = connection.copy(transfers = mapOf(target to transfer))
                    },
                    onWrite = { target, mode, bytes -> write = Triple(target, mode, bytes.hexDump()) }
                )
            }
        }
        compose.onNodeWithText("0x180D").assertIsDisplayed()
        compose.onNodeWithText("0x2A37").assertIsDisplayed()
        compose.onNodeWithText("0x2902", substring = true).assertIsDisplayed()
        compose.onNodeWithText("NOTIFY", substring = true).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.gatt_receive)).performClick()
        compose.onNodeWithText("收到").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.gatt_stop_receiving)).performClick()
        val send = compose.activity.getString(R.string.gatt_send)
        compose.onNodeWithText(send).performClick()
        val field = compose.onNodeWithText(compose.activity.getString(R.string.gatt_payload))
        val confirm = compose.onNode(hasText(send) and hasAnyAncestor(isDialog()))
        field.performTextInput("0")
        confirm.assertIsNotEnabled()
        field.performTextReplacement("00 FE")
        confirm.performClick()
        compose.runOnIdle { assertEquals(Triple(id, GattWriteMode.WithoutResponse, "00 FE"), write) }
        compose.onNodeWithText("Heart Rate").performClick()
        compose.onNodeWithText("Heart Rate Measurement").assertDoesNotExist()
        compose.onNodeWithText("Heart Rate").performClick()
        compose.onNodeWithText("Heart Rate Measurement").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.disconnect)).performClick()
        compose.onNodeWithText("Heart Rate").assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.reconnect)).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.connecting)).assertIsDisplayed()
    }

    @Test
    fun receiveHistory_appendsUtf8PacketsAndKeepsThemWhenReopened() {
        val characteristic = GattCharacteristic(
            UUID.fromString("00005501-0000-1000-8000-00805f9b34fb"),
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            descriptors = listOf(clientConfigurationUuid)
        )
        val service = GattService(UUID.fromString("00005500-0000-1000-8000-00805f9b34fb"), true, listOf(characteristic))
        val transfer = GattTransfer()
        var connection by mutableStateOf(Connection(LinkState.Connected, listOf(service)))
        compose.setContent {
            MyApplicationTheme(dynamicColor = false) {
                DeviceScreen(
                    watch, connection, onBack = {}, onDisconnect = {}, onReconnect = {}, onRead = {}, onWrite = { _, _, _ -> },
                    onReceive = { id, enabled ->
                        connection = connection.copy(transfers = mapOf(id to transfer.copy(receiving = enabled)))
                    }
                )
            }
        }
        val expand = compose.onNodeWithContentDescription(compose.activity.getString(R.string.gatt_expand_received))
        expand.assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.gatt_receive)).performClick()
        val previewTitle = compose.onNodeWithText(compose.activity.getString(R.string.gatt_receive_history))
        val iconBounds = expand.fetchSemanticsNode().boundsInRoot
        val titleBounds = previewTitle.fetchSemanticsNode().boundsInRoot
        assertTrue(iconBounds.right > titleBounds.right && iconBounds.bottom > titleBounds.bottom)
        expand.performClick()
        val waiting = compose.activity.getString(R.string.gatt_waiting_for_data)
        compose.onNode(hasAnyAncestor(isDialog()) and hasText(waiting)).assertIsDisplayed()

        compose.runOnIdle { transfer.recordReceived("1".encodeToByteArray()) }
        compose.runOnIdle { transfer.recordReceived("2".encodeToByteArray()) }
        val dialog = hasAnyAncestor(isDialog())
        val first = compose.onNode(dialog and hasText("1"))
        val second = compose.onNode(dialog and hasText("2"))
        first.assertIsDisplayed()
        second.assertIsDisplayed()
        assertTrue(first.fetchSemanticsNode().boundsInRoot.top < second.fetchSemanticsNode().boundsInRoot.top)

        compose.runOnIdle {
            transfer.recordReceived("2".encodeToByteArray())
            transfer.recordReceived("中文".encodeToByteArray())
        }
        compose.onAllNodes(dialog and hasText("2")).assertCountEquals(2)
        val close = compose.onNodeWithContentDescription(compose.activity.getString(R.string.gatt_close_received))
        close.performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.gatt_stop_receiving)).performClick()
        expand.performClick()
        first.assertIsDisplayed()
        compose.onNode(dialog and hasText("中文")).assertIsDisplayed()
    }
}

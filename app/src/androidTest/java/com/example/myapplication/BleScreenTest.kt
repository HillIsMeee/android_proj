package com.example.myapplication

import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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

@RunWith(AndroidJUnit4::class)
class BleScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val watch = Advertisement("D6:51:26:C0:10:12", "Hill Watch", -51, true, raw = byteArrayOf(2, 1, 6))
    private val beacon = Advertisement("C1:F4:D2:34:01:50", null, -76, false)

    @Test
    fun scanner_keepsBeaconsAndConnectsOnlySelectedWatch() {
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
                    onQueryChange = { query = it }, onScan = {}, onSettings = {},
                    onConnect = { selected = it }
                )
            }
        }
        onView(withText(compose.activity.getString(R.string.unknown_device))).check(matches(isDisplayed()))
        onView(org.hamcrest.Matchers.allOf(withText(compose.activity.getString(R.string.connect)), not(isEnabled()))).check(matches(isDisplayed()))
        onView(withText("Hill Watch")).perform(click())
        onView(withSubstring("02 01 06")).check(matches(isDisplayed()))
        compose.onNodeWithText(compose.activity.getString(R.string.search_hint)).performTextInput("hill")
        onView(withText(compose.activity.getString(R.string.unknown_device))).check(doesNotExist())
        onView(withId(R.id.device_connect)).perform(click())
        compose.runOnIdle { assertEquals(watch, selected) }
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
        val heading = compose.onNodeWithText(
            compose.activity.resources.getQuantityString(R.plurals.scan_count, count, count)
        )
        val searchBefore = search.captureToImage().toPixelMap()
        val headingBefore = heading.captureToImage().toPixelMap()
        compose.runOnIdle {
            val list = compose.activity.findViewById<RecyclerView>(R.id.device_list)
            val first = list.getChildAt(0)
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
        onView(withSubstring("02 01 06")).check(doesNotExist())
        compose.runOnIdle {
            results.record(watch.copy(rssi = -62))
            results.publish()
            compose.activity.findViewById<RecyclerView>(R.id.device_list).scrollToPosition(0)
        }
        onView(withText("-62 dBm")).check(matches(isDisplayed()))
        onView(withSubstring("02 01 06")).check(matches(isDisplayed()))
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
                    BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                    0
                )
            )
        }.toGattService()
        compose.setContent {
            var connection by remember { mutableStateOf(Connection(LinkState.Connected, listOf(service))) }
            MyApplicationTheme(dynamicColor = false) {
                DeviceScreen(
                    watch, connection, onBack = {},
                    onDisconnect = { connection = Connection(LinkState.Disconnected) },
                    onReconnect = { connection = Connection(LinkState.Connecting) }
                )
            }
        }
        compose.onNodeWithText(service.uuid.toString()).assertIsDisplayed()
        compose.onNodeWithText(service.characteristics.single().uuid.toString()).assertIsDisplayed()
        compose.onNodeWithText("NOTIFY").assertIsDisplayed()
        compose.onNodeWithText("Heart Rate").performClick()
        compose.onNodeWithText("Heart Rate Measurement").assertDoesNotExist()
        compose.onNodeWithText("Heart Rate").performClick()
        compose.onNodeWithText("Heart Rate Measurement").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.disconnect)).performClick()
        compose.onNodeWithText("Heart Rate").assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.reconnect)).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.connecting)).assertIsDisplayed()
    }
}

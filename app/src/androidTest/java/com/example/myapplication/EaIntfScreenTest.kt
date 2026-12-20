package com.example.myapplication

import android.bluetooth.BluetoothGattCharacteristic
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class EaIntfScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val watch = Advertisement("C0:AB:00:11:22:33", "Watch", -50, true)

    @Test
    fun eaIntf_memoryRead_sendsPb8801Id35Request() {
        val characteristic = GattCharacteristic(
            eaIntfCharacteristicUuid,
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            descriptors = listOf(clientConfigurationUuid)
        )
        val service = GattService(eaIntfServiceUuid, true, listOf(characteristic))
        val serviceId = service.idOf(characteristic)
        var sent: Pair<GattCharacteristicId, EaDebugRequest>? = null
        val connection = Connection(LinkState.Connected, listOf(service))
        compose.setContent {
            var current by remember { mutableStateOf(connection) }
            MyApplicationTheme(dynamicColor = false) {
                DeviceScreen(
                    watch, current, onBack = {}, onDisconnect = {}, onReconnect = {}, onRead = {},
                    onReceive = { id, enabled ->
                        current = current.copy(transfers = mapOf(id to GattTransfer(receiving = enabled)))
                    },
                    onWrite = { _, _, _ -> },
                    onEaSend = { id, request -> sent = id to request }
                )
            }
        }

        compose.onNodeWithText(compose.activity.getString(R.string.ea_intf)).performClick()
        compose.onNodeWithText("id35").assertIsDisplayed().performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.ea_address))
            .performTextInput("0x20000000")
        compose.onNodeWithText(compose.activity.getString(R.string.ea_length)).performTextReplacement("16")
        compose.onNodeWithText(compose.activity.getString(R.string.ea_confirm)).performClick()

        compose.runOnIdle {
            assertEquals(serviceId, sent?.first)
            assertEquals(EaDebugRequest(EaDebugOp.MemoryLog, 0x20000000L, 16L), sent?.second)
        }
    }
}

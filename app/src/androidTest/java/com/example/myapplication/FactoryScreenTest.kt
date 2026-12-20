package com.example.myapplication

import android.bluetooth.BluetoothGattCharacteristic
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.myapplication.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FactoryScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val watch = Advertisement("45:41:EB:FF:5F:79", "AVRON", -50, true)

    private fun factoryService(): GattService {
        val characteristic = GattCharacteristic(
            factoryCharacteristicUuid,
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            descriptors = listOf(clientConfigurationUuid)
        )
        return GattService(factoryServiceUuid, true, listOf(characteristic))
    }

    @Test
    fun factoryEntry_on5501_opensScreenAndStartsFirstItem() {
        val service = factoryService()
        val connection = Connection(LinkState.Connected, listOf(service))
        var started: Int? = null
        compose.setContent {
            var current by remember { mutableStateOf(connection) }
            MyApplicationTheme(dynamicColor = false) {
                DeviceScreen(
                    watch, current, onBack = {}, onDisconnect = {}, onReconnect = {}, onRead = {},
                    onReceive = { id, enabled ->
                        current = current.copy(transfers = mapOf(id to GattTransfer(receiving = enabled)))
                    },
                    onWrite = { _, _, _ -> },
                    onFactoryStart = { started = it }
                )
            }
        }

        compose.onNodeWithText(compose.activity.getString(R.string.ea_fac)).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.factory_title)).assertIsDisplayed()
        compose.onAllNodesWithText(compose.activity.getString(R.string.factory_start))[0].performClick()
        compose.runOnIdle { assertEquals(0, started) }
    }

    @Test
    fun manualItem_showsJudgeButtonsAndSubmitsResult() {
        val service = factoryService()
        val serviceId = service.idOf(service.characteristics.single())
        var submitted: Boolean? = null
        compose.setContent {
            MyApplicationTheme(dynamicColor = false) {
                FactoryScreen(
                    device = watch,
                    connection = Connection(LinkState.Connected, listOf(service)),
                    characteristicId = serviceId,
                    states = mapOf(1 to FactoryItemState.AwaitingManual),
                    details = mapOf(1 to compose.activity.getString(R.string.factory_detail_waiting_manual)),
                    logs = emptyList(),
                    running = true,
                    activeId = 1,
                    actions = FactoryActions(submitManual = { submitted = it }),
                    onBack = {},
                    onEnableReceive = {}
                )
            }
        }

        // activeId auto-expands the running item, revealing the manual judgment buttons.
        compose.onNodeWithText(compose.activity.getString(R.string.factory_item_motor)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.factory_state_pass)).performClick()
        compose.runOnIdle { assertEquals(true, submitted) }
    }
}

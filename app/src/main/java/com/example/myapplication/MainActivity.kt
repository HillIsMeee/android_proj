package com.example.myapplication

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.myapplication.ui.theme.MyApplicationTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val ble by viewModels<BleViewModel>()
    private lateinit var appLanguage: AppLanguage
    private var scanOnFirstResume = false

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        ble.refresh()
        if (ble.requirement != Requirement.Permissions) requestScan()
    }

    private val enableBluetooth = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        ble.refresh()
        if (ble.requirement == Requirement.Ready || ble.requirement == Requirement.Location) {
            requestScan()
        }
    }

    private val scanSettings = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        ble.refresh()
        if (ble.requirement == Requirement.Ready) ble.startScan()
    }

    override fun attachBaseContext(newBase: Context) {
        appLanguage = AppLanguage.load(newBase)
        val overrides = Configuration().apply {
            appLanguage.applyTo(this)
            AppTheme.load(newBase)?.let { uiMode = it.nightMode }
        }
        super.attachBaseContext(newBase.createConfigurationContext(overrides))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scanOnFirstResume = savedInstanceState == null
        enableEdgeToEdge()
        setContent {
            val darkTheme = isSystemInDarkTheme()
            val activeTheme = if (darkTheme) AppTheme.Dark else AppTheme.Light
            MyApplicationTheme(darkTheme = darkTheme, dynamicColor = false) {
                var query by rememberSaveable { mutableStateOf("") }
                var sortOrder by rememberSaveable { mutableStateOf(ScanSort.Discovery) }
                val filterHistory = remember { FilterHistory(getSharedPreferences("settings", Context.MODE_PRIVATE)) }
                LifecycleEventEffect(Lifecycle.Event.ON_STOP) { filterHistory.record(query) }
                val drawer = rememberDrawerState(DrawerValue.Closed)
                val scope = rememberCoroutineScope()
                val openMenu: () -> Unit = { scope.launch { drawer.open() } }
                BackHandler(enabled = ble.selected != null && drawer.isClosed) { ble.showScanner() }
                SettingsDrawer(
                    state = drawer,
                    language = appLanguage,
                    onLanguageSelected = { language ->
                        scope.launch {
                            drawer.close()
                            if (language != appLanguage) {
                                language.save(this@MainActivity)
                                recreate()
                            }
                        }
                    },
                    theme = activeTheme,
                    onThemeSelected = { theme ->
                        theme.save(this@MainActivity)
                        scope.launch {
                            drawer.close()
                            if (theme != activeTheme) recreate()
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                ) {
                    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
                        val device = ble.selected
                        if (device == null) {
                            ScannerScreen(
                                requirement = ble.requirement,
                                scanning = ble.scanning,
                                results = ble.results,
                                connections = ble.connections,
                                error = ble.scanError,
                                query = query,
                                onQueryChange = { query = it },
                                onScan = {
                                    filterHistory.record(query)
                                    if (ble.scanning) ble.stopScan() else requestScan()
                                },
                                onRescan = {
                                    filterHistory.record(query)
                                    ble.restartScan()
                                },
                                onSettings = {
                                    scanSettings.launch(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                            .setData(Uri.fromParts("package", packageName, null))
                                    )
                                },
                                onConnect = { device ->
                                    filterHistory.record(query)
                                    ble.connect(device)
                                },
                                onViewServices = { device ->
                                    filterHistory.record(query)
                                    ble.viewServices(device)
                                },
                                modifier = Modifier.padding(padding),
                                onOpenMenu = openMenu,
                                filterHistory = filterHistory.entries,
                                onFilterCommitted = filterHistory::record,
                                sortOrder = sortOrder,
                                onSortSelected = { sortOrder = it }
                            )
                        } else {
                            DeviceScreen(
                                device = device,
                                connection = ble.connections.getValue(device.address),
                                onBack = ble::showScanner,
                                onDisconnect = { ble.disconnect(device.address) },
                                onReconnect = { ble.connect(device) },
                                onRead = { ble.readCharacteristic(device.address, it) },
                                onReceive = { id, enabled -> ble.setReceiving(device.address, id, enabled) },
                                onWrite = { id, mode, bytes -> ble.writeCharacteristic(device.address, id, mode, bytes) },
                                modifier = Modifier.padding(padding),
                                onOpenMenu = openMenu,
                                eaResponses = ble.eaResponses,
                                eaRespond = ble.eaRespond,
                                onOpenEaIntf = { ble.openEaIntf(device.address) },
                                onEaSend = { id, request -> ble.sendEaDebug(device.address, id, request) },
                                onEaSyncTime = { id, request -> ble.sendEaSyncTime(device.address, id, request) },
                                onEaClear = ble::clearEaIntf,
                                factoryStates = ble.factoryStates,
                                factoryDetails = ble.factoryDetails,
                                factoryLogs = ble.factoryLogs,
                                factoryRunning = ble.factoryRunning,
                                factoryActiveId = ble.factoryActiveId,
                                onOpenFactory = { id -> ble.openFactory(device.address, id) },
                                onFactoryStart = ble::startFactoryItem,
                                onFactoryStop = ble::stopFactory,
                                onFactoryRegister = ble::factoryRegister,
                                onFactorySummary = ble::factorySummary,
                                onFactoryExit = ble::factoryExit,
                                onFactorySubmitManual = ble::submitFactoryManual,
                                onFactoryReset = ble::resetFactory,
                                onFactoryClearLog = ble::clearFactoryLog
                            )
                        }
                    }
                }
            }
        }
    }

    private fun requestScan() {
        ble.refresh()
        when (ble.requirement) {
            Requirement.Unsupported -> Unit
            Requirement.Permissions -> permissions.launch(blePermissions)
            Requirement.Bluetooth -> enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            Requirement.Location -> scanSettings.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            Requirement.Ready -> ble.startScan()
        }
    }

    override fun onResume() {
        super.onResume()
        if (scanOnFirstResume) {
            scanOnFirstResume = false
            requestScan()
        } else {
            ble.refresh()
        }
    }
}

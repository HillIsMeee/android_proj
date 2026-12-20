# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

HillBleTool: a single-module (`:app`) Android BLE scanner/debugger (package `com.example.myapplication`) built with Jetpack Compose, Material 3, and a RecyclerView/View-based device list. `AGENTS.md` in this repo still describes an older counter app and should not be trusted for architecture or dependencies; the commands below are correct.

## Build, Test, and Lint

Environment: Android SDK Platform 37 is required; the Gradle daemon runs on JDK 25 (see `gradle/gradle-daemon-jvm.properties`). `local.properties` holds the SDK path and is ignored. Run wrapper commands from the project root (`.\gradlew.bat` in PowerShell, `./gradlew` in Git Bash). Gradle configuration cache and build cache are enabled in `gradle.properties`.

| Command | Purpose |
| --- | --- |
| `.\gradlew.bat :app:assembleDebug` | Build the debug APK. |
| `.\gradlew.bat :app:installDebug` | Install debug APK on a connected device/emulator. |
| `.\gradlew.bat :app:testDebugUnitTest` | Run JVM unit tests (`app/src/test`). |
| `.\gradlew.bat :app:testDebugUnitTest --tests "com.example.myapplication.ScanResultsTest"` | Run one test class (add `.methodName` for a single test). |
| `.\gradlew.bat :app:connectedDebugAndroidTest` | Run instrumented tests on a device/emulator (API 24+). |
| `.\gradlew.bat :app:lintDebug` | Run Android Lint. |
| `.\gradlew.bat :app:assemblePerformance` | Build the minified `performance` variant (signed with the debug key; same optimizations as release, used to test scrolling performance on device without touching the release key). |

Dependency versions and aliases belong in `gradle/libs.versions.toml`.

## Architecture

### Scan session and process lifetime

- `HillBleApplication` (in `BleScanSession.kt`) owns the single `BleScanSession` instance; `MainActivity` is recreated for language/theme changes and `BleScanService` runs in the same process, so both share this session.
- `BleScanSession` owns scan state (`results`, `scanning`, `error`), the 5-minute scan deadline (`SCAN_DURATION_MINUTES`), and the `BleScanRadio` abstraction that wraps `BluetoothLeScanner`. Scanning is started via a foreground service (`BleScanService`, started with `requestStart`), which calls back `startFrom(owner)`; scans auto-stop at the deadline and show an error if empty. `BleScanRadio` and the clock lambda are constructor-injected so tests can substitute fakes.
- `BleViewModel` (`AndroidViewModel`) is the UI-facing state holder. It handles `Requirement` checks (`scanRequirement()`: unsupported → permissions → Bluetooth → location → ready), permissions, Bluetooth/location broadcasts, GATT connections (`BluetoothGatt` per address), and exposes `results`, `scanning`, `connections`, `selected`. It re-checks permissions before each operation because they can be revoked mid-session.
- GATT operations are serialized: at most one pending operation per connection (`Connection.pending`); a new operation while busy records a "busy" error on that characteristic. All callbacks are posted to the main thread and guard against stale `BluetoothGatt` instances after disconnect/reconnect. Timeouts (15 s for connect/operation/discovery, 3 s for MTU negotiation) disconnect the address. MTU is requested at 517 on connect before service discovery; `onServiceChanged` rediscovery is deferred while an operation is pending.
- `MainActivity` owns permission/Bluetooth/location settings `ActivityResultContracts`, triggers the initial scan on first resume, and uses `attachBaseContext` to apply `AppLanguage` and `AppTheme` (persisted in `"settings"` SharedPreferences; changing either calls `recreate()`). The settings drawer (`SettingsDrawer`) slides from the right (implemented by mirroring `LocalLayoutDirection` to Rtl).

### Scan results and UI list

- `ScanResults` stores rows in insertion order keyed by address and batches publication (every 500 ms and on scan stop) into a Compose `mutableStateOf` list with `neverEqualPolicy`, so each packet callback does not invalidate the UI. While the list is scrolling (`setScrolling(true)`), publication is deferred to avoid jank. `ScanRow.latest` is the mutable record; `ScanRow.report` is the published snapshot.
- `ScannerScreen` computes filtered/sorted/pinned rows with `derivedStateOf`, using `ScanSort` comparators. Devices in `Connected`/`Discovering` state are pinned above the list (single card via `PinnedDeviceCard`, multiple via `ConnectedDevicesGroup`).
- The device list itself is a View-based `DeviceRecyclerView` (RecyclerView subclass with custom `FastScrollbar` and fling limit, inflated from `res/layout/scan_device*.xml`) embedded via `AndroidView` in `DeviceList.kt`. Adapter updates use `ListAdapter`/`DiffUtil` and the list layout/row views use XML layouts, not Compose. `ScanResults.setScrolling` is driven from the RecyclerView scroll state.
- `DeviceScreen` shows connection state, services/characteristics, and per-characteristic Read/Receive(toggle notifications/indications)/Send. Received data goes to `GattTransfer.received` (a `SnapshotStateList<String>`); writes respect the negotiated MTU via `GattWriteMode.valueLimit(mtu)`. Dialogs: `GattWriteDialog`, `GattReceiveDialog`, `RawAdvertisingDialog`.
- The EA S8800 characteristic (`0x8800` service / `0x8801` characteristic, detected via `GattCharacteristicId.isEaIntf`) opens a dedicated `EaIntfScreen` instead of the generic characteristic card. Its send path (`BleViewModel.sendEaDebug`) wraps a protobuf-encoded `EaDebugRequest` (PB8801 id 35) in an `EA … EF` frame (`eaIntfFrame`, written WithoutResponse); notifications are reassembled per address by `EaIntfStream` in `receiveValue` (bypassing `GattTransfer`) and decoded responses are prepended to `eaResponses` (capped at 50, cleared when switching device). `EaIntfInputStore` persists last-used op/address/length per device address in the `"settings"` SharedPreferences.

### Data and domain helpers

- `BleModels.kt`: immutable domain models (`Advertisement`, `Connection`, `GattService`, `GattCharacteristic`, `GattCharacteristicId`, `GattOperation`, `GattTransfer`, `BleError` holding a `@StringRes` message plus optional code, `GattWriteMode`), UUID display names, hex helpers. `GattTransfer` selects `Jw01LogDecoder` for the JW01 log characteristic (`0x6600/0x6601`).
- `Jw01LogDecoder.kt`: stateful stream decoder for PB6601 upload chunks (200-byte chunks; parses HR/SpO₂/Stress frames or falls back to text/hex). Covered by `Jw01LogDecoderTest`.
- `EaIntf.kt`: EA S8800 debug protocol helpers — `EA…EF` frame encode/decode with proto3-style varint fields (`EaDebugRequest.encodeProto`, `EaIntfFrame.toDebugResponse`), chunk reassembly (`EaIntfStream`), `EaDebugOp` enum, `parseUInt32` (decimal or `0x` hex), and per-device input persistence. Covered by `EaIntfTest`.
- `AdvertisingData.kt`: parses raw advertising AD structures into fields/details and formats them (uses company ID names from `assets/bluetooth-company-ids.json` loaded via `loadBluetoothCompanies()`).
- `ScanSort.kt`, `FilterHistory.kt` (persisted recent filter queries), `AppLanguage.kt`, `AppTheme.kt`.
- Theme in `ui/theme/` (`MyApplicationTheme` disables dynamic color). The app uses bundled fonts in `res/font/` and assets licenses in `assets/licenses/`.

### Resources and localization

- Default resources in `res/values/` are Simplified Chinese; English translations are in `res/values-en/`. Every user-visible string should exist in both (including `advertising_strings.xml` and `gatt_strings.xml`). `app_name` is non-translatable `HillBleTool`.

## Testing notes

- Local JVM tests (`app/src/test`) cover pure logic: `AdvertisingDataTest`, `BleModelsTest`, `EaIntfTest`, `Jw01LogDecoderTest`, `ScanResultsTest`, `ScanSortTest`.
- Instrumented tests (`app/src/androidTest`) use Compose UI tests and raw View interaction. `BleScreenTest` is the main end-to-end UI suite (serves fake data through `ScanResults`, drives `DeviceRecyclerView` rows, touch input, clipboard, etc.); `BleScanServiceTest` swaps `HillBleApplication.scan` with a `BleScanSession` using a fake `BleScanRadio` and fake clock; `SettingsDrawerTest` mounts the drawer directly with `ComponentActivity`; `EaIntfScreenTest` covers the EA debug screen. Note that `BleScanServiceTest` mutates the process-wide `application.scan` and restores it in `finally`.
- Test methods are named as snake_case behavior descriptions, e.g. `scrolling_batchesNewDevicesAndAllPacketsUntilIdle`.

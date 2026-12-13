package com.kobodeck.btkeyboard.hid

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.kobodeck.btkeyboard.settings.AppSettingsStore
import com.kobodeck.btkeyboard.settings.BleTiming
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Android BLE HOGP (`0x1812`) GATT Server engine.
 *
 * Delegates per-host session state to [BleHostSessionStore], advertising to
 * [BleAdvertiserController], and keystroke report transmission to [BleReportDispatcher].
 * Uses a single unified [teardownServer] routine for stop, power-off, manual disconnect,
 * and Bluetooth-off paths.
 */
class BleGattServerEngine(
    private val context: Context,
    private val bluetoothManager: BluetoothManager?,
    private val adapter: BluetoothAdapter?,
    private val settings: AppSettingsStore,
    private val nameController: BluetoothNameController,
    private val hasPermissions: () -> Boolean,
    private val onStateChanged: () -> Unit,
    private val onTxDiagnosticsChanged: (BleTxDiagnostics) -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceQueueLock = Any()
    private val serviceQueue = GattServiceRegistrationQueue<BluetoothGattService> { it.uuid }
    private val registrationGeneration = AtomicInteger(0)

    private val sessionStore = BleHostSessionStore()
    private val connectedDevices = ConcurrentHashMap<String, BluetoothDevice>()
    private val switchingPreviousAddresses = ConcurrentHashMap.newKeySet<String>()

    private val advertiser = BleAdvertiserController(
        adapter = adapter,
        mainHandler = mainHandler,
        hasPermissions = hasPermissions,
        canAdvertiseNow = ::canAdvertiseNow,
        resolveAdapterName = nameController::getActiveAdapterName,
        onNotice = { lastNotice = it },
        onUnsupported = { unsupportedReason = it },
        onStateChanged = onStateChanged
    )

    private val reportDispatcher = BleReportDispatcher(
        hasPermissions = hasPermissions,
        resolveDispatchContext = ::buildReportDispatchContext,
        onDiagnosticsChanged = onTxDiagnosticsChanged
    )

    @Volatile
    private var gattServer: BluetoothGattServer? = null

    @Volatile
    private var liveInputReportChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var liveBootInputReportChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var servicesReady: Boolean = false

    @Volatile
    private var startingServer: Boolean = false

    @Volatile
    private var desiredAdvertising: Boolean = true

    @Volatile
    private var manuallyDisconnected: Boolean = false

    @Volatile
    private var poweredOff: Boolean = false

    @Volatile
    private var powerOnReconnectMode: BlePowerOnReconnectMode = settings.powerOnReconnectMode

    @Volatile
    private var powerOnTimestampMs: Long? = null

    @Volatile
    private var lastReconnectDurationMsValue: Long? = null

    @Volatile
    private var pendingConnectAddress: String? = null

    @Volatile
    private var hostLedMask: Int = 0

    @Volatile
    private var connectingAddress: String? = null

    @Volatile
    private var switchingTargetAddress: String? = null

    @Volatile
    private var switchingTargetName: String? = null

    @Volatile
    private var btOnStartupRetryCount: Int = 0

    @Volatile
    private var lastNotice: String = ""

    @Volatile
    private var unsupportedReason: String? = null

    @Volatile
    private var isSyncingBroadcastName: Boolean = false

    private var nameSyncStartedAtMs: Long = 0L
    private var nameSyncPollCount: Int = 0
    private var advertiseAfterStopSettleAtMs: Long = 0L

    private var connectTimeoutRunnable: Runnable? = null
    private var hostSwitchFallbackRunnable: Runnable? = null
    private var btOnRetryRunnable: Runnable? = null
    private var nameSyncRunnable: Runnable? = null
    private var delayedSyncedAdvertiseRunnable: Runnable? = null

    val isPoweredOn: Boolean get() = !poweredOff
    val currentPowerOnReconnectMode: BlePowerOnReconnectMode get() = powerOnReconnectMode
    val lastReconnectDurationMs: Long? get() = lastReconnectDurationMsValue
    val isActiveAdvertising: Boolean get() = advertiser.isAdvertising
    val activeAdvertisedName: String? get() = advertiser.lastAdvertisedName
    val currentHostLedMask: Int get() = hostLedMask
    val connectedHostCount: Int get() = sessionStore.connectedHostCount
    val subscribedHostCount: Int get() = sessionStore.subscribedHostCount
    val hasReportMapBeenRead: Boolean get() = sessionStore.hasAnyReportMapRead
    val reportMapTotalBytes: Int get() = HidKeyboardDescriptor.BLE_KEYBOARD_REPORT_DESCRIPTOR.size
    val reportMapBytesRead: Int get() = sessionStore.reportMapBytesReadForPrimary()
    val activeProtocolMode: Byte? get() = sessionStore.activeProtocolModeForPrimary()
    val isReportCharSubscribed: Boolean get() = sessionStore.isReportSubscribedForPrimary()
    val isBootReportCharSubscribed: Boolean get() = sessionStore.isBootSubscribedForPrimary()
    val currentSwitchingHostName: String? get() = switchingTargetName
    val currentTxDiagnostics: BleTxDiagnostics get() = reportDispatcher.currentDiagnostics()

    fun primaryConnectedDevice(): BluetoothDevice? {
        val primaryAddr = sessionStore.primaryAddress() ?: return null
        return connectedDevices[primaryAddr]
    }

    fun isDeviceConnected(address: String): Boolean = sessionStore.isConnected(address)

    fun currentState(): Pair<BleHidState, String> {
        val btAdapter = adapter
        if (btAdapter == null) return BleHidState.UNSUPPORTED to "此裝置不支援藍牙"
        if (!hasPermissions()) return BleHidState.PERMISSION_REQUIRED to "需要授予藍牙權限才能啟動 BLE HID 鍵盤"
        if (!btAdapter.isEnabled) return BleHidState.BLUETOOTH_OFF to "請先開啟手機藍牙"

        unsupportedReason?.let { return BleHidState.UNSUPPORTED to it }

        if (poweredOff) {
            return BleHidState.POWERED_OFF to lastNotice.ifEmpty {
                "已模擬鍵盤關機：BLE GATT 服務（0x1812）與廣播已完全關閉，已配對主機與 CCCD 訂閱紀錄維持保留"
            }
        }
        if (manuallyDisconnected) {
            return BleHidState.READY to lastNotice.ifEmpty {
                "已中斷 BLE HID 連線並暫停廣播，開啟下方「BLE HID 廣播」即可重新連線"
            }
        }
        if (!servicesReady) {
            return BleHidState.INITIALIZING to lastNotice.ifEmpty {
                "正在依序註冊 BLE HID GATT 服務 (0x180A → 0x180F → 0x1812)..."
            }
        }

        switchingTargetName?.let { targetName ->
            return BleHidState.CONNECTING to "正在切換至 $targetName..."
        }

        val primary = primaryConnectedDevice()
        if (primary != null) {
            val hostName = primary.safeDisplayName()
            val count = connectedHostCount
            val prefix = if (count > 1) "已透過 BLE 連線 $count 台裝置（$hostName 等）" else "已透過 BLE 連線：$hostName"
            val modeTag = if (sessionStore.protocolModeOrDefault(primary.address) == BleHidGattProfile.PROTOCOL_MODE_BOOT) {
                "Boot 0x00"
            } else {
                "Report 0x01"
            }
            val readBytes = sessionStore.sessionFor(primary.address)?.reportMapBytesRead ?: 0
            val detail = when {
                subscribedHostCount > 0 -> "$prefix · $modeTag · HID 通知已訂閱（可開始打字）"
                readBytes > 0 -> "$prefix · Report Map 已讀 $readBytes/$reportMapTotalBytes bytes，等待訂閱 HID 通知..."
                else -> "$prefix · 等待主機配對加密與讀取 Report Map..."
            }
            return BleHidState.CONNECTED to detail
        }

        connectingAddress?.let { addr ->
            return BleHidState.CONNECTING to lastNotice.ifEmpty { "正在建立 BLE GATT 連線至 $addr ..." }
        }

        val readyMsg = when {
            lastNotice.isNotEmpty() -> lastNotice
            isActiveAdvertising -> "BLE HID 廣播中（UUID 0x1812），電腦或 Kobo 可直接掃描配對"
            else -> "BLE HID 服務已就緒（目前未廣播，請打開下方 BLE 廣播開關）"
        }
        return BleHidState.READY to readyMsg
    }

    fun onBluetoothTurnedOn() {
        cancelBtOnRetry()
        btOnStartupRetryCount = 0
        unsupportedReason = null
    }

    @SuppressLint("MissingPermission")
    fun start() {
        cancelBtOnRetry()
        val btAdapter = adapter ?: return
        if (!hasPermissions() || !btAdapter.isEnabled) return

        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            unsupportedReason = "此裝置硬體不支援 BLE 低功耗藍牙"
            onStateChanged()
            return
        }
        if (!advertiser.isPeripheralSupported()) {
            if (scheduleBtOnStartupRetry("藍牙剛開啟，等待 BLE 廣播器就緒...")) {
                return
            }
            unsupportedReason = "此裝置不支援 BLE 週邊廣播（Peripheral Mode）"
            onStateChanged()
            return
        }
        unsupportedReason = null

        if (poweredOff || manuallyDisconnected) {
            onStateChanged()
            return
        }

        reportDispatcher.ensureActive()

        if (gattServer != null && servicesReady) {
            if (desiredAdvertising && switchingTargetAddress == null) {
                val activeName = nameController.getActiveAdapterName()
                val targetName = nameController.getCustomDeviceName()
                val advertisedNameStale = advertiser.isAdvertising &&
                    activeName != null &&
                    advertiser.lastAdvertisedName != activeName
                val needsNameSync = activeName != targetName && nameController.lastRenameError == null
                if (!isActiveAdvertising && !isSyncingBroadcastName) {
                    startAdvertisingSynced()
                } else if (advertisedNameStale || (needsNameSync && !isSyncingBroadcastName)) {
                    startAdvertisingSynced(forceStopExisting = true)
                }
            }
            onStateChanged()
            return
        }
        if (startingServer) {
            onStateChanged()
            return
        }

        startingServer = true
        val gen = registrationGeneration.incrementAndGet()
        lastNotice = "正在依序註冊 BLE GATT 服務（0x180A → 0x180F → 0x1812）..."
        onStateChanged()

        val server = try {
            bluetoothManager?.openGattServer(context, gattServerCallback)
        } catch (e: Throwable) {
            startingServer = false
            if (scheduleBtOnStartupRetry("正在重新初始化 BLE GATT Server...")) {
                return
            }
            unsupportedReason = "無法開啟 BLE GATT Server：${e.message ?: "未知錯誤"}"
            onStateChanged()
            return
        }
        if (server == null) {
            startingServer = false
            if (scheduleBtOnStartupRetry("藍牙剛開啟，等待 GATT Server 就緒...")) {
                return
            }
            unsupportedReason = "系統無法建立 BluetoothGattServer（請確認藍牙已開啟）"
            onStateChanged()
            return
        }

        btOnStartupRetryCount = 0
        gattServer = server
        clearLiveCharacteristics()
        val bundle = BleHidGattProfile.buildServices()
        val firstService = synchronized(serviceQueueLock) {
            serviceQueue.resetAndPollFirst(bundle.orderedServices())
        }
        if (firstService != null) {
            dispatchAddService(server, firstService, gen)
        }
    }

    fun stop() {
        teardownServer(
            releaseKeysBeforeClose = true,
            cancelConnectionsAndClearServices = true,
            stopAdvertising = true,
            clearAdvertiserRef = true,
            shutdownReportExecutor = true,
            resetTxCounters = true
        )
        desiredAdvertising = true
        manuallyDisconnected = false
    }

    fun onBluetoothTurnedOff() {
        teardownServer(
            releaseKeysBeforeClose = false,
            cancelConnectionsAndClearServices = false,
            stopAdvertising = true,
            clearAdvertiserRef = true,
            shutdownReportExecutor = false,
            resetTxCounters = true
        )
        unsupportedReason = null
        btOnStartupRetryCount = 0
        manuallyDisconnected = false
        onStateChanged()
    }

    fun setPowerOnReconnectMode(mode: BlePowerOnReconnectMode) {
        if (powerOnReconnectMode == mode) return
        powerOnReconnectMode = mode
        settings.powerOnReconnectMode = mode
        onStateChanged()
    }

    fun setKeyboardPower(enabled: Boolean) {
        if (!enabled) {
            powerOffKeyboard()
            return
        }
        val btAdapter = adapter
        if (btAdapter == null || !hasPermissions() || !btAdapter.isEnabled) {
            poweredOff = false
            onStateChanged()
            return
        }
        poweredOff = false
        manuallyDisconnected = false
        desiredAdvertising = true
        advertiser.resetNameFallback()
        lastReconnectDurationMsValue = null
        powerOnTimestampMs = SystemClock.elapsedRealtime()

        val targetMac = if (powerOnReconnectMode == BlePowerOnReconnectMode.ADVERTISE_AND_CONNECT_LAST_HOST) {
            resolveLastBondedHostAddress()
        } else {
            null
        }
        pendingConnectAddress = targetMac
        lastNotice = if (targetMac != null) {
            "鍵盤模擬開機中：重新註冊 BLE HID 服務後將廣播並主動重連上次主機..."
        } else {
            "鍵盤模擬開機中：重新註冊 BLE HID 服務並啟動廣播等待主機重連..."
        }
        start()
    }

    private fun powerOffKeyboard() {
        poweredOff = true
        manuallyDisconnected = false
        desiredAdvertising = false
        powerOnTimestampMs = null
        lastReconnectDurationMsValue = null

        teardownServer(
            releaseKeysBeforeClose = true,
            cancelConnectionsAndClearServices = true,
            stopAdvertising = true,
            clearAdvertiserRef = false,
            shutdownReportExecutor = false,
            resetTxCounters = true
        )
        lastNotice = "已模擬鍵盤關機：BLE GATT 服務（0x1812）與廣播已完全關閉，已配對主機與 CCCD 訂閱紀錄已保留；再次開啟電源即可測試重連"
        onStateChanged()
    }

    fun setAdvertisingEnabled(enable: Boolean) {
        if (poweredOff) {
            onStateChanged()
            return
        }
        desiredAdvertising = enable
        advertiser.resetNameFallback()
        cancelDelayedSyncedAdvertise()
        if (!enable) {
            cancelNameSync()
            advertiser.stop()
            lastNotice = "已關閉 BLE HID 廣播"
            onStateChanged()
            return
        }
        manuallyDisconnected = false
        lastNotice = ""
        if (!servicesReady) {
            start()
            return
        }
        startAdvertisingSynced()
        onStateChanged()
    }

    fun restartAdvertisingForNameChange(initialApplyResult: NameApplyResult? = null) {
        cancelNameSync()
        cancelDelayedSyncedAdvertise()
        advertiser.resetNameFallback()
        if (!canAdvertiseNow()) return
        startAdvertisingSynced(forceStopExisting = true, initialApplyResult = initialApplyResult)
    }

    fun onLocalNameChanged(observedName: String?) {
        val effective = nameController.onLocalNameObserved(observedName)
        if (isSyncingBroadcastName) {
            if (nameController.isCustomNameActive() || effective == nameController.getCustomDeviceName()) {
                finishNameSyncAndAdvertise()
                return
            }
        } else if (canAdvertiseNow()) {
            if (!advertiser.isAdvertising) {
                startAdvertisingSynced()
                return
            }
            if (effective != null && advertiser.lastAdvertisedName != effective) {
                advertiser.resetNameFallback()
                advertiser.start(waitForStopSettle = true)
                return
            }
        }
        onStateChanged()
    }

    fun onBondStateChanged(device: BluetoothDevice?, bondState: Int) {
        if (device == null || !hasPermissions()) return
        when (bondState) {
            BluetoothDevice.BOND_BONDED -> {
                settings.lastHostMac = device.address
                if (sessionStore.isConnected(device.address)) {
                    lastNotice = "已與 ${device.safeDisplayName()} 完成 BLE 配對加密"
                }
                onStateChanged()
            }
            BluetoothDevice.BOND_NONE -> {
                settings.clearHostSubscriptions(device.address)
                sessionStore.onUnbonded(device.address)
                onStateChanged()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectTo(address: String) {
        if (poweredOff) {
            onStateChanged()
            return
        }
        val btAdapter = adapter ?: return
        if (!hasPermissions() || !btAdapter.isEnabled) return

        val wasManuallyDisconnected = manuallyDisconnected
        manuallyDisconnected = false
        if (wasManuallyDisconnected) {
            desiredAdvertising = true
        }

        val server = gattServer
        if (server == null || !servicesReady) {
            pendingConnectAddress = address
            connectingAddress = address
            lastNotice = "正在重新啟動 BLE HID 服務並連線..."
            start()
            return
        }

        // Single-active-host guard: ignore duplicate tap on already-connected host
        if (sessionStore.isConnected(address) && switchingTargetAddress == null) {
            val hostName = connectedDevices[address]?.safeDisplayName() ?: address
            lastNotice = "目前已連線至 $hostName"
            onStateChanged()
            return
        }

        // Guard against duplicate clicks while already switching or connecting to the same host
        if (switchingTargetAddress == address || (connectingAddress == address && switchingTargetAddress == null)) {
            return
        }

        val targetDevice = try {
            btAdapter.getRemoteDevice(address)
        } catch (e: Throwable) {
            lastNotice = "無效的藍牙裝置位址：${e.message ?: address}"
            onStateChanged()
            return
        }
        val targetName = targetDevice.safeDisplayName()

        // Single-active-host switch (disconnect current first -> wait STATE_DISCONNECTED or 400ms -> connect new)
        val activeOtherDevices = connectedDevices.values.filter { it.address != address }
        if (activeOtherDevices.isNotEmpty()) {
            cancelConnectTimeout()
            cancelHostSwitchFallback()

            switchingTargetAddress = address
            switchingTargetName = targetName
            connectingAddress = address
            lastNotice = "正在切換至 $targetName..."

            // Flush key queue, unlock isNotifying, reset modifier/pressed state & TX counters
            reportDispatcher.resetState(shutdownExecutor = false, resetTxCounters = true)
            hostLedMask = 0

            switchingPreviousAddresses.clear()
            for (prev in activeOtherDevices) {
                switchingPreviousAddresses.add(prev.address)
                try {
                    server.cancelConnection(prev)
                } catch (_: Throwable) {
                }
            }

            val fallbackTask = Runnable {
                if (switchingTargetAddress != address || poweredOff || manuallyDisconnected) return@Runnable
                for (prevAddr in switchingPreviousAddresses.toList()) {
                    connectedDevices.remove(prevAddr)
                    sessionStore.onDisconnected(prevAddr)
                }
                switchingPreviousAddresses.clear()
                initiateSingleHostConnect(address)
            }
            hostSwitchFallbackRunnable = fallbackTask
            mainHandler.postDelayed(fallbackTask, BleTiming.HOST_SWITCH_DISCONNECT_FALLBACK_DELAY_MS)
            onStateChanged()
            return
        }

        // If another pending connection attempt is in flight, cancel it cleanly before connecting to new target
        val prevConnecting = connectingAddress
        if (prevConnecting != null && prevConnecting != address) {
            cancelConnectTimeout()
            try {
                server.cancelConnection(btAdapter.getRemoteDevice(prevConnecting))
            } catch (_: Throwable) {
            }
            switchingTargetAddress = null
            switchingTargetName = null
            switchingPreviousAddresses.clear()
        }

        initiateSingleHostConnect(address)
    }

    @SuppressLint("MissingPermission")
    private fun initiateSingleHostConnect(address: String) {
        cancelHostSwitchFallback()
        cancelConnectTimeout()

        val btAdapter = adapter ?: return
        val server = gattServer
        if (server == null || !servicesReady || poweredOff || manuallyDisconnected || !hasPermissions() || !btAdapter.isEnabled) {
            connectingAddress = null
            switchingTargetAddress = null
            switchingTargetName = null
            switchingPreviousAddresses.clear()
            onStateChanged()
            return
        }

        try {
            val device = btAdapter.getRemoteDevice(address)
            val hostName = device.safeDisplayName()
            connectingAddress = address
            lastNotice = if (switchingTargetAddress == address) {
                "正在切換至 $hostName..."
            } else {
                "正在透過 BLE 連線至 $hostName ..."
            }
            onStateChanged()

            if (!server.connect(device, false)) {
                connectingAddress = null
                switchingTargetAddress = null
                switchingTargetName = null
                lastNotice = "無法主動建立 BLE 連線，請改由電腦 / Kobo 端點選此鍵盤連線"
                scheduleAdvertiseRestartIfEligible()
                onStateChanged()
                return
            }

            val timeoutTask = Runnable {
                if (connectingAddress != address || sessionStore.isConnected(address)) return@Runnable
                try {
                    gattServer?.cancelConnection(device)
                } catch (_: Throwable) {
                }
                connectingAddress = null
                switchingTargetAddress = null
                switchingTargetName = null
                switchingPreviousAddresses.clear()
                lastNotice = "連線逾時：$hostName 未回應，已恢復 BLE 廣播（可從主機端點選重連）"
                scheduleAdvertiseRestartIfEligible()
                onStateChanged()
            }
            connectTimeoutRunnable = timeoutTask
            mainHandler.postDelayed(timeoutTask, BleTiming.CONNECT_TIMEOUT_MS)
        } catch (e: Throwable) {
            connectingAddress = null
            switchingTargetAddress = null
            switchingTargetName = null
            switchingPreviousAddresses.clear()
            lastNotice = "BLE 連線失敗：${e.message ?: "未知錯誤"}"
            scheduleAdvertiseRestartIfEligible()
            onStateChanged()
        }
    }

    fun disconnectCurrent() {
        if (!hasPermissions()) return
        desiredAdvertising = false
        manuallyDisconnected = true

        teardownServer(
            releaseKeysBeforeClose = true,
            cancelConnectionsAndClearServices = true,
            stopAdvertising = true,
            clearAdvertiserRef = false,
            shutdownReportExecutor = false,
            resetTxCounters = true
        )
        lastNotice = "已中斷 BLE HID 服務並暫停廣播（若主機系統仍維持底層藍牙連線，請在主機端斷開；欲重連請開啟下方 BLE 廣播）"
        onStateChanged()
    }

    fun sendKeyStroke(stroke: HidKeyStroke) {
        if (stroke.hidUsage == HidUsage.NONE) return
        if (!hasPermissions()) {
            reportDispatcher.recordBlocked("權限不足")
            return
        }
        if (poweredOff) {
            reportDispatcher.recordBlocked("電源關閉")
            return
        }
        if (adapter?.isEnabled != true) {
            reportDispatcher.recordBlocked("藍牙未開啟")
            return
        }
        if (!servicesReady || gattServer == null) {
            reportDispatcher.recordBlocked("服務未就緒")
            return
        }
        if (switchingTargetAddress != null) {
            reportDispatcher.recordBlocked("切換主機中")
            return
        }
        if (connectedDevices.isEmpty()) {
            reportDispatcher.recordBlocked("未連線")
            return
        }
        reportDispatcher.sendKeyStroke(stroke)
    }

    fun releaseAllKeys() {
        if (!servicesReady || connectedDevices.isEmpty()) return
        reportDispatcher.releaseAllKeysAsync()
    }

    /**
     * Unified GATT server teardown used by stop, power-off, manual disconnect, and BT-off.
     */
    @SuppressLint("MissingPermission")
    private fun teardownServer(
        releaseKeysBeforeClose: Boolean,
        cancelConnectionsAndClearServices: Boolean,
        stopAdvertising: Boolean,
        clearAdvertiserRef: Boolean,
        shutdownReportExecutor: Boolean,
        resetTxCounters: Boolean = true
    ) {
        registrationGeneration.incrementAndGet()
        cancelBtOnRetry()
        cancelConnectTimeout()
        cancelHostSwitchFallback()
        cancelNameSync()
        cancelDelayedSyncedAdvertise()
        advertiseAfterStopSettleAtMs = 0L

        if (releaseKeysBeforeClose && servicesReady && connectedDevices.isNotEmpty()) {
            reportDispatcher.releaseAllKeysSync()
        }
        if (stopAdvertising) {
            advertiser.stop(clearAdvertiserRef = clearAdvertiserRef)
        } else {
            advertiser.cancelPendingRestart()
        }

        val server = gattServer
        if (server != null) {
            if (cancelConnectionsAndClearServices && hasPermissions()) {
                for (dev in connectedDevices.values.toList()) {
                    try {
                        server.cancelConnection(dev)
                    } catch (_: Throwable) {
                    }
                }
                try {
                    server.clearServices()
                } catch (_: Throwable) {
                }
            }
            try {
                server.close()
            } catch (_: Throwable) {
            }
        }

        synchronized(serviceQueueLock) {
            serviceQueue.clear()
        }
        reportDispatcher.resetState(
            shutdownExecutor = shutdownReportExecutor,
            resetTxCounters = resetTxCounters
        )

        gattServer = null
        clearLiveCharacteristics()
        servicesReady = false
        startingServer = false
        pendingConnectAddress = null
        connectingAddress = null
        switchingTargetAddress = null
        switchingTargetName = null
        switchingPreviousAddresses.clear()
        connectedDevices.clear()
        sessionStore.clearAll()
        hostLedMask = 0
    }

    @SuppressLint("MissingPermission")
    private fun buildReportDispatchContext(): BleReportDispatcher.DispatchResolution {
        if (poweredOff) return BleReportDispatcher.DispatchResolution.Blocked("電源關閉")
        if (adapter?.isEnabled != true) return BleReportDispatcher.DispatchResolution.Blocked("藍牙未開啟")
        val server = gattServer ?: return BleReportDispatcher.DispatchResolution.Blocked("服務未就緒")
        if (!servicesReady) return BleReportDispatcher.DispatchResolution.Blocked("服務未就緒")
        if (switchingTargetAddress != null) return BleReportDispatcher.DispatchResolution.Blocked("切換主機中")
        if (connectedDevices.isEmpty()) return BleReportDispatcher.DispatchResolution.Blocked("未連線")

        val hidService = server.getService(BleHidGattProfile.UUID_HID_SERVICE)
        val inputChar = liveInputReportChar ?: hidService?.characteristics?.firstOrNull {
            BleHidGattProfile.classifyCharacteristic(it) == BleHidCharacteristicRole.INPUT_REPORT
        }
        val bootInputChar = liveBootInputReportChar ?: hidService?.getCharacteristic(
            BleHidGattProfile.UUID_BOOT_KEYBOARD_INPUT_REPORT
        )
        if (inputChar == null && bootInputChar == null) {
            return BleReportDispatcher.DispatchResolution.Blocked("缺少HID特徵")
        }

        val resolvedTargets = sessionStore.resolveDispatchTargets(
            isBonded = { addr -> isDeviceBonded(connectedDevices[addr]) },
            isPersistedReportSubscribed = { addr -> settings.isReportSubscribed(addr) },
            isPersistedBootSubscribed = { addr -> settings.isBootReportSubscribed(addr) }
        )

        val targets = resolvedTargets.mapNotNull { target ->
            val device = connectedDevices[target.address] ?: return@mapNotNull null
            val chars = if (target.isBestEffortWithoutCccd) {
                // Best-Effort: send once to the default characteristic for active Protocol Mode
                val preferred = if (target.protocolMode == BleHidGattProfile.PROTOCOL_MODE_BOOT) {
                    bootInputChar ?: inputChar
                } else {
                    inputChar ?: bootInputChar
                }
                listOfNotNull(preferred)
            } else {
                val roles = BleHidGattProfile.resolveNotificationRoles(
                    protocolMode = target.protocolMode,
                    subscribedReport = target.reportSubscribed,
                    subscribedBoot = target.bootReportSubscribed
                )
                roles.mapNotNull { role ->
                    when (role) {
                        BleHidCharacteristicRole.BOOT_INPUT_REPORT -> bootInputChar
                        BleHidCharacteristicRole.INPUT_REPORT -> inputChar
                        else -> null
                    }
                }.ifEmpty { listOfNotNull(inputChar ?: bootInputChar) }
            }
            if (chars.isEmpty()) {
                null
            } else {
                BleReportDispatcher.DispatchTarget(
                    device = device,
                    characteristics = chars,
                    isBestEffortWithoutCccd = target.isBestEffortWithoutCccd
                )
            }
        }
        if (targets.isEmpty()) {
            return BleReportDispatcher.DispatchResolution.Blocked("未連線")
        }
        return BleReportDispatcher.DispatchResolution.Ready(
            BleReportDispatcher.DispatchContext(server, targets)
        )
    }

    private fun scheduleBtOnStartupRetry(notice: String): Boolean {
        if (adapter?.isEnabled != true || poweredOff || manuallyDisconnected) return false
        if (btOnStartupRetryCount >= BleTiming.BT_ON_MAX_STARTUP_RETRIES) return false
        btOnStartupRetryCount++
        lastNotice = notice
        onStateChanged()
        val retry = Runnable {
            btOnRetryRunnable = null
            if (adapter.isEnabled && !poweredOff && !manuallyDisconnected) {
                start()
            }
        }
        btOnRetryRunnable = retry
        mainHandler.postDelayed(retry, BleTiming.BT_ON_STARTUP_RETRY_DELAY_MS)
        return true
    }

    private fun cancelBtOnRetry() {
        btOnRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        btOnRetryRunnable = null
    }

    private fun cancelConnectTimeout() {
        connectTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        connectTimeoutRunnable = null
    }

    private fun cancelHostSwitchFallback() {
        hostSwitchFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        hostSwitchFallbackRunnable = null
    }

    private fun canAdvertiseNow(): Boolean =
        servicesReady &&
            desiredAdvertising &&
            !manuallyDisconnected &&
            !poweredOff &&
            switchingTargetAddress == null &&
            adapter?.isEnabled == true

    private fun startAdvertisingSynced(
        forceStopExisting: Boolean = false,
        initialApplyResult: NameApplyResult? = null
    ) {
        cancelNameSync()
        cancelDelayedSyncedAdvertise()
        if (!canAdvertiseNow()) return

        if (forceStopExisting && advertiser.isAdvertising) {
            advertiser.stop()
            advertiseAfterStopSettleAtMs = SystemClock.elapsedRealtime() + BleTiming.ADVERTISE_STOP_SETTLE_DELAY_MS
        }
        advertiser.resetNameFallback()

        val result = initialApplyResult ?: nameController.applyCustomNameIfNeeded()
        when (result) {
            NameApplyResult.ALREADY_APPLIED,
            NameApplyResult.REJECTED_SECURITY -> {
                isSyncingBroadcastName = false
                launchAdvertiserRespectingSettle()
            }
            NameApplyResult.PENDING_SYNC,
            NameApplyResult.REJECTED_TEMPORARY -> {
                if (advertiser.isAdvertising) {
                    advertiser.stop()
                    advertiseAfterStopSettleAtMs =
                        SystemClock.elapsedRealtime() + BleTiming.ADVERTISE_STOP_SETTLE_DELAY_MS
                }
                isSyncingBroadcastName = true
                nameSyncStartedAtMs = SystemClock.elapsedRealtime()
                nameSyncPollCount = 0
                lastNotice = "正在同步藍牙廣播名稱「${nameController.getCustomDeviceName()}」..."
                onStateChanged()
                scheduleNextNameSyncPoll()
            }
            NameApplyResult.UNAVAILABLE -> Unit
        }
    }

    private fun scheduleNextNameSyncPoll() {
        nameSyncRunnable?.let { mainHandler.removeCallbacks(it) }
        val task = Runnable {
            nameSyncRunnable = null
            if (!isSyncingBroadcastName || !canAdvertiseNow()) {
                cancelNameSync()
                return@Runnable
            }
            if (nameController.isCustomNameActive()) {
                finishNameSyncAndAdvertise()
                return@Runnable
            }
            val elapsed = SystemClock.elapsedRealtime() - nameSyncStartedAtMs
            if (elapsed >= BleTiming.NAME_SYNC_MAX_WAIT_MS) {
                nameController.markSyncTimedOut()
                finishNameSyncAndAdvertise()
                return@Runnable
            }
            nameSyncPollCount++
            if (nameSyncPollCount % BleTiming.NAME_SYNC_RETRY_SET_NAME_EVERY_POLLS == 0) {
                val retryResult = nameController.applyCustomNameIfNeeded()
                if (retryResult == NameApplyResult.ALREADY_APPLIED ||
                    retryResult == NameApplyResult.REJECTED_SECURITY
                ) {
                    finishNameSyncAndAdvertise()
                    return@Runnable
                }
            }
            scheduleNextNameSyncPoll()
        }
        nameSyncRunnable = task
        mainHandler.postDelayed(task, BleTiming.NAME_SYNC_POLL_INTERVAL_MS)
    }

    private fun finishNameSyncAndAdvertise() {
        cancelNameSync()
        lastNotice = ""
        advertiser.resetNameFallback()
        launchAdvertiserRespectingSettle()
        onStateChanged()
    }

    private fun launchAdvertiserRespectingSettle() {
        if (!canAdvertiseNow()) return
        val remainingSettleMs = (advertiseAfterStopSettleAtMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        if (remainingSettleMs > 0L) {
            advertiser.scheduleRestart(remainingSettleMs)
        } else {
            advertiser.start(waitForStopSettle = advertiser.isAdvertising)
        }
    }

    private fun cancelNameSync() {
        nameSyncRunnable?.let { mainHandler.removeCallbacks(it) }
        nameSyncRunnable = null
        isSyncingBroadcastName = false
    }

    private fun cancelDelayedSyncedAdvertise() {
        delayedSyncedAdvertiseRunnable?.let { mainHandler.removeCallbacks(it) }
        delayedSyncedAdvertiseRunnable = null
    }

    private fun scheduleAdvertiseRestartIfEligible() {
        if (desiredAdvertising && servicesReady && adapter?.isEnabled == true && !poweredOff && !manuallyDisconnected) {
            cancelDelayedSyncedAdvertise()
            val task = Runnable {
                delayedSyncedAdvertiseRunnable = null
                if (canAdvertiseNow()) {
                    startAdvertisingSynced()
                }
            }
            delayedSyncedAdvertiseRunnable = task
            mainHandler.postDelayed(task, BleTiming.DISCONNECT_ADVERTISE_RESTART_DELAY_MS)
        }
    }

    @SuppressLint("MissingPermission")
    private fun dispatchAddService(
        server: BluetoothGattServer,
        service: BluetoothGattService,
        expectedGen: Int
    ) {
        if (registrationGeneration.get() != expectedGen || gattServer !== server) return
        val queued = try {
            server.addService(service)
        } catch (_: Throwable) {
            false
        }
        if (!queued) {
            synchronized(serviceQueueLock) {
                serviceQueue.markDispatchFailed(service.uuid)
            }
            startingServer = false
            unsupportedReason = "無法註冊 BLE GATT 服務 (${service.uuid})，請重新開啟藍牙後再試"
            onStateChanged()
        }
    }

    private fun captureLiveCharacteristics(server: BluetoothGattServer, addedService: BluetoothGattService) {
        val liveService = server.getService(addedService.uuid) ?: addedService
        if (liveService.uuid == BleHidGattProfile.UUID_HID_SERVICE) {
            val reportChars = liveService.characteristics.filter { it.uuid == BleHidGattProfile.UUID_REPORT }
            liveInputReportChar = reportChars.firstOrNull {
                BleHidGattProfile.classifyCharacteristic(it) == BleHidCharacteristicRole.INPUT_REPORT
            } ?: reportChars.firstOrNull()
            liveBootInputReportChar = liveService.getCharacteristic(
                BleHidGattProfile.UUID_BOOT_KEYBOARD_INPUT_REPORT
            )
        }
    }

    private fun clearLiveCharacteristics() {
        liveInputReportChar = null
        liveBootInputReportChar = null
    }

    @SuppressLint("MissingPermission")
    private fun resolveLastBondedHostAddress(): String? {
        if (!hasPermissions()) return null
        val btAdapter = adapter ?: return null
        val lastMac = settings.lastHostMac ?: return null
        val bonded = try {
            btAdapter.bondedDevices.orEmpty()
        } catch (_: Throwable) {
            emptySet()
        }
        return if (bonded.any { it.address == lastMac }) lastMac else null
    }

    @SuppressLint("MissingPermission")
    private fun isDeviceBonded(device: BluetoothDevice?): Boolean {
        if (device == null) return false
        return try {
            device.bondState == BluetoothDevice.BOND_BONDED
        } catch (_: Throwable) {
            false
        }
    }

    private fun readBatteryLevelPercent(): Int = try {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        (bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100).coerceIn(1, 100)
    } catch (_: Throwable) {
        100
    }

    private val gattServerCallback = object : BluetoothGattServerCallback() {

        override fun onServiceAdded(status: Int, service: BluetoothGattService?) {
            val server = gattServer ?: return
            val gen = registrationGeneration.get()
            val success = status == BluetoothGatt.GATT_SUCCESS && service != null
            if (success && service != null) {
                captureLiveCharacteristics(server, service)
            }

            val nextService: BluetoothGattService?
            val isComplete: Boolean
            val hasFailed: Boolean
            synchronized(serviceQueueLock) {
                nextService = serviceQueue.onServiceAdded(success, status, service?.uuid)
                isComplete = serviceQueue.isComplete
                hasFailed = serviceQueue.hasFailed
            }

            when {
                hasFailed -> {
                    startingServer = false
                    servicesReady = false
                    unsupportedReason = "註冊 BLE GATT 服務失敗 (${service?.uuid ?: "unknown"}, status=$status)"
                    onStateChanged()
                }
                nextService != null -> {
                    mainHandler.post { dispatchAddService(server, nextService, gen) }
                }
                isComplete -> {
                    val hasHid = synchronized(serviceQueueLock) {
                        serviceQueue.completedUuids.contains(BleHidGattProfile.UUID_HID_SERVICE)
                    }
                    startingServer = false
                    if (hasHid && liveInputReportChar != null) {
                        servicesReady = true
                        lastNotice = ""
                        if (desiredAdvertising && !manuallyDisconnected && !poweredOff) {
                            mainHandler.post {
                                if (registrationGeneration.get() == gen && servicesReady && desiredAdvertising && !manuallyDisconnected && !poweredOff) {
                                    startAdvertisingSynced()
                                }
                            }
                        }
                        val pendingAddr = pendingConnectAddress
                        pendingConnectAddress = null
                        if (pendingAddr != null && !manuallyDisconnected && !poweredOff) {
                            mainHandler.post {
                                if (registrationGeneration.get() == gen && servicesReady && !manuallyDisconnected && !poweredOff) {
                                    connectTo(pendingAddr)
                                }
                            }
                        }
                    } else {
                        servicesReady = false
                        pendingConnectAddress = null
                        unsupportedReason = "BLE HID 服務 (0x1812) 註冊不完整，請重新開啟藍牙後再試"
                    }
                    onStateChanged()
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(device: BluetoothDevice?, status: Int, newState: Int) {
            val server = gattServer ?: return
            if (device == null || manuallyDisconnected || poweredOff) return
            val addr = device.address
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        if (connectingAddress == addr || switchingTargetAddress == addr) {
                            cancelConnectTimeout()
                            cancelHostSwitchFallback()
                            connectingAddress = null
                            switchingTargetAddress = null
                            switchingTargetName = null
                            switchingPreviousAddresses.clear()
                            lastNotice = "BLE 連線失敗 (status=$status)，已恢復廣播"
                            scheduleAdvertiseRestartIfEligible()
                            onStateChanged()
                        }
                        return
                    }

                    cancelConnectTimeout()
                    cancelHostSwitchFallback()

                    // Clean up any stale non-matching sessions if we just switched hosts
                    val otherConnected = connectedDevices.entries.filter { it.key != addr }
                    if (switchingTargetAddress == addr && otherConnected.isNotEmpty()) {
                        for ((otherAddr, otherDev) in otherConnected) {
                            connectedDevices.remove(otherAddr)
                            sessionStore.onDisconnected(otherAddr)
                            try {
                                server.cancelConnection(otherDev)
                            } catch (_: Throwable) {
                            }
                        }
                    }

                    // Always store the freshest BluetoothDevice instance from this callback
                    connectedDevices[addr] = device
                    connectingAddress = null
                    switchingTargetAddress = null
                    switchingTargetName = null
                    switchingPreviousAddresses.clear()
                    settings.lastHostMac = addr

                    // Reset flow-control queue, isNotifying lock, residual keys, and TX counters on fresh connection
                    reportDispatcher.resetState(shutdownExecutor = false, resetTxCounters = true)

                    powerOnTimestampMs?.let { startedAt ->
                        lastReconnectDurationMsValue = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
                        powerOnTimestampMs = null
                    }
                    val bonded = isDeviceBonded(device)
                    sessionStore.onConnected(
                        address = addr,
                        restoreReportSubscribed = bonded && settings.isReportSubscribed(addr),
                        restoreBootSubscribed = bonded && settings.isBootReportSubscribed(addr),
                        restoreProtocolMode = if (bonded) settings.getProtocolMode(addr) else null
                    )
                    lastNotice = ""
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connectedDevices.remove(addr)
                    sessionStore.onDisconnected(addr)
                    switchingPreviousAddresses.remove(addr)

                    // Always flush queue, unlock isNotifying, clear modifier/key state & reset TX counters
                    reportDispatcher.resetState(shutdownExecutor = false, resetTxCounters = true)

                    val switchTarget = switchingTargetAddress
                    if (switchTarget != null && switchTarget != addr) {
                        if (switchingPreviousAddresses.isEmpty()) {
                            cancelHostSwitchFallback()
                            mainHandler.post {
                                if (switchingTargetAddress == switchTarget && !poweredOff && !manuallyDisconnected) {
                                    initiateSingleHostConnect(switchTarget)
                                }
                            }
                        }
                        onStateChanged()
                        return
                    }

                    if (connectingAddress == addr) {
                        cancelConnectTimeout()
                        connectingAddress = null
                    }
                    if (switchingTargetAddress == addr) {
                        cancelHostSwitchFallback()
                        switchingTargetAddress = null
                        switchingTargetName = null
                    }

                    if (connectedDevices.isEmpty()) {
                        hostLedMask = 0
                        lastNotice = if (desiredAdvertising && adapter?.isEnabled == true) {
                            "BLE 主機已斷線，自動恢復廣播等待重新連線"
                        } else {
                            "BLE 主機已斷線"
                        }
                    }
                    scheduleAdvertiseRestartIfEligible()
                }
            }
            onStateChanged()
        }

        override fun onMtuChanged(device: BluetoothDevice?, mtu: Int) {
            if (device == null) return
            connectedDevices[device.address] = device
            sessionStore.onMtuChanged(device.address, mtu)
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicReadRequest(
            device: BluetoothDevice?,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic?
        ) {
            val server = gattServer ?: return
            if (device == null || characteristic == null || !hasPermissions()) return
            connectedDevices[device.address] = device
            sessionStore.ensureSession(device.address)

            val role = BleHidGattProfile.classifyCharacteristic(characteristic)
            var reportMapReadNow = false
            val rawValue: ByteArray? = when {
                characteristic.uuid == BleHidGattProfile.UUID_MANUFACTURER_NAME ->
                    BleHidGattProfile.MANUFACTURER_NAME_BYTES
                characteristic.uuid == BleHidGattProfile.UUID_MODEL_NUMBER ->
                    BleHidGattProfile.MODEL_NUMBER_BYTES
                characteristic.uuid == BleHidGattProfile.UUID_SERIAL_NUMBER ->
                    BleHidGattProfile.SERIAL_NUMBER_BYTES
                characteristic.uuid == BleHidGattProfile.UUID_PNP_ID ->
                    BleHidGattProfile.PNP_ID_BYTES
                role == BleHidCharacteristicRole.BATTERY_LEVEL ->
                    byteArrayOf(readBatteryLevelPercent().toByte())
                characteristic.uuid == BleHidGattProfile.UUID_HID_INFO ->
                    BleHidGattProfile.HID_INFO_BYTES
                characteristic.uuid == BleHidGattProfile.UUID_REPORT_MAP -> {
                    val reportMap = HidKeyboardDescriptor.BLE_KEYBOARD_REPORT_DESCRIPTOR
                    reportMapReadNow = sessionStore.onReportMapRead(device.address, offset, reportMap.size)
                    reportMap
                }
                characteristic.uuid == BleHidGattProfile.UUID_PROTOCOL_MODE ->
                    byteArrayOf(sessionStore.protocolModeOrDefault(device.address))
                role == BleHidCharacteristicRole.INPUT_REPORT ||
                    role == BleHidCharacteristicRole.BOOT_INPUT_REPORT ->
                    reportDispatcher.lastInputReport
                role == BleHidCharacteristicRole.OUTPUT_REPORT ||
                    role == BleHidCharacteristicRole.BOOT_OUTPUT_REPORT ->
                    byteArrayOf(hostLedMask.toByte())
                else -> null
            }

            if (rawValue == null) {
                server.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                return
            }
            val sliced = BleHidGattProfile.sliceForOffset(rawValue, offset)
            if (sliced == null) {
                server.sendResponse(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
            } else {
                server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, sliced)
            }
            if (reportMapReadNow) {
                onStateChanged()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice?,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic?,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            val server = gattServer ?: return
            if (device == null || characteristic == null || !hasPermissions()) return
            connectedDevices[device.address] = device
            sessionStore.ensureSession(device.address)

            val data = value ?: ByteArray(0)
            val role = BleHidGattProfile.classifyCharacteristic(characteristic)
            var stateUpdated = false
            when {
                characteristic.uuid == BleHidGattProfile.UUID_PROTOCOL_MODE -> {
                    if (data.isNotEmpty()) {
                        val mode = data[0]
                        if (sessionStore.onProtocolModeWritten(device.address, mode)) {
                            settings.setProtocolMode(device.address, mode)
                            stateUpdated = true
                        }
                    }
                }
                characteristic.uuid == BleHidGattProfile.UUID_HID_CONTROL_POINT -> Unit
                role == BleHidCharacteristicRole.OUTPUT_REPORT ||
                    role == BleHidCharacteristicRole.BOOT_OUTPUT_REPORT -> {
                    if (data.isNotEmpty()) {
                        hostLedMask = data[0].toInt() and 0xFF
                        stateUpdated = true
                    }
                }
                role == BleHidCharacteristicRole.INPUT_REPORT ||
                    role == BleHidCharacteristicRole.BOOT_INPUT_REPORT -> Unit
            }

            if (responseNeeded) {
                server.sendResponse(
                    device,
                    requestId,
                    BluetoothGatt.GATT_SUCCESS,
                    offset,
                    if (preparedWrite) value else null
                )
            }
            if (stateUpdated) {
                onStateChanged()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorReadRequest(
            device: BluetoothDevice?,
            requestId: Int,
            offset: Int,
            descriptor: BluetoothGattDescriptor?
        ) {
            val server = gattServer ?: return
            if (device == null || descriptor == null || !hasPermissions()) return
            connectedDevices[device.address] = device
            sessionStore.ensureSession(device.address)

            val parentRole = descriptor.characteristic
                ?.let { BleHidGattProfile.classifyCharacteristic(it) }
                ?: BleHidCharacteristicRole.OTHER
            val rawValue: ByteArray? = when (descriptor.uuid) {
                BleHidGattProfile.UUID_REPORT_REFERENCE -> {
                    if (parentRole == BleHidCharacteristicRole.OUTPUT_REPORT) {
                        BleHidGattProfile.REPORT_REF_OUTPUT_BYTES
                    } else {
                        BleHidGattProfile.REPORT_REF_INPUT_BYTES
                    }
                }
                BleHidGattProfile.UUID_CCCD -> {
                    val enabled = sessionStore.isCccdEnabled(device.address, parentRole)
                    if (enabled) BleHidGattProfile.CCCD_NOTIFY_ENABLED else BleHidGattProfile.CCCD_DISABLED
                }
                else -> null
            }

            if (rawValue == null) {
                server.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                return
            }
            val sliced = BleHidGattProfile.sliceForOffset(rawValue, offset)
            if (sliced == null) {
                server.sendResponse(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
            } else {
                server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, sliced)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice?,
            requestId: Int,
            descriptor: BluetoothGattDescriptor?,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            val server = gattServer ?: return
            if (device == null || descriptor == null || !hasPermissions()) return
            connectedDevices[device.address] = device
            sessionStore.ensureSession(device.address)

            var stateUpdated = false
            if (descriptor.uuid == BleHidGattProfile.UUID_CCCD) {
                val notifyEnabled = BleHidGattProfile.isCccdSubscriptionEnabled(value)
                val parentRole = descriptor.characteristic
                    ?.let { BleHidGattProfile.classifyCharacteristic(it) }
                    ?: BleHidCharacteristicRole.OTHER
                stateUpdated = sessionStore.onCccdWritten(device.address, parentRole, notifyEnabled)
                when (parentRole) {
                    BleHidCharacteristicRole.INPUT_REPORT ->
                        settings.setReportSubscribed(device.address, notifyEnabled)
                    BleHidCharacteristicRole.BOOT_INPUT_REPORT ->
                        settings.setBootReportSubscribed(device.address, notifyEnabled)
                    else -> Unit
                }
            }

            if (responseNeeded) {
                server.sendResponse(
                    device,
                    requestId,
                    BluetoothGatt.GATT_SUCCESS,
                    offset,
                    if (preparedWrite) value else null
                )
            }
            if (stateUpdated) {
                onStateChanged()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onExecuteWrite(device: BluetoothDevice?, requestId: Int, execute: Boolean) {
            val server = gattServer ?: return
            if (device == null || !hasPermissions()) return
            server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
        }

        override fun onNotificationSent(device: BluetoothDevice?, status: Int) {
            reportDispatcher.onNotificationSent(status)
        }
    }
}

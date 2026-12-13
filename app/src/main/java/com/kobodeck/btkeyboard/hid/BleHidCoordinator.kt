package com.kobodeck.btkeyboard.hid

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.kobodeck.btkeyboard.settings.AppSettingsStore

/**
 * High-level coordinator for the pure BLE HID (HOGP `0x1812`) keyboard stack.
 *
 * Bridges Android Bluetooth permissions, bonded host discovery, local broadcast name
 * overrides ([BluetoothNameController]), and the GATT engine ([BleGattServerEngine]),
 * emitting immutable [BleHidSnapshot] updates on the main thread.
 */
class BleHidCoordinator(
    private val context: Context,
    private val settings: AppSettingsStore,
    private val onStateChanged: (BleHidSnapshot) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val nameController = BluetoothNameController(
        adapter = adapter,
        settings = settings,
        hasPermissions = ::hasRequiredPermissions
    )

    @Volatile
    private var lastEmittedSnapshot: BleHidSnapshot? = null

    private val gattEngine = BleGattServerEngine(
        context = context,
        bluetoothManager = bluetoothManager,
        adapter = adapter,
        settings = settings,
        nameController = nameController,
        hasPermissions = ::hasRequiredPermissions,
        onStateChanged = ::refreshState,
        onTxDiagnosticsChanged = ::emitTxDiagnosticsUpdate
    )

    fun hasRequiredPermissions(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return requiredPermissions().all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
        } else {
            emptyArray()
        }

    fun getCustomDeviceName(): String = nameController.getCustomDeviceName()

    fun setCustomDeviceName(rawName: String?) {
        val result = nameController.setCustomDeviceName(rawName)
        gattEngine.restartAdvertisingForNameChange(result)
        refreshState()
    }

    fun resetCustomDeviceName() {
        val result = nameController.resetCustomDeviceName()
        gattEngine.restartAdvertisingForNameChange(result)
        refreshState()
    }

    fun setBleAdvertisingEnabled(enable: Boolean) {
        gattEngine.setAdvertisingEnabled(enable)
    }

    fun setKeyboardPower(enabled: Boolean) {
        if (enabled) {
            nameController.applyCustomNameIfNeeded()
        }
        gattEngine.setKeyboardPower(enabled)
    }

    fun setPowerOnReconnectMode(mode: BlePowerOnReconnectMode) {
        gattEngine.setPowerOnReconnectMode(mode)
    }

    fun onBluetoothTurnedOn() {
        gattEngine.onBluetoothTurnedOn()
        start()
    }

    fun onBluetoothTurnedOff() {
        gattEngine.onBluetoothTurnedOff()
    }

    fun onLocalNameChanged(localName: String?) {
        gattEngine.onLocalNameChanged(localName)
    }

    fun onBondStateChanged(device: BluetoothDevice?, bondState: Int) {
        gattEngine.onBondStateChanged(device, bondState)
    }

    fun start() {
        val btAdapter = adapter
        if (btAdapter == null) {
            emitSnapshot(BleHidState.UNSUPPORTED, "此裝置不支援藍牙")
            return
        }
        if (!hasRequiredPermissions()) {
            emitSnapshot(BleHidState.PERMISSION_REQUIRED, "需要授予藍牙權限才能模擬藍牙鍵盤")
            return
        }
        if (!btAdapter.isEnabled) {
            emitSnapshot(BleHidState.BLUETOOTH_OFF, "請先開啟手機藍牙")
            return
        }

        nameController.applyCustomNameIfNeeded()
        gattEngine.start()
        refreshState()
    }

    fun stop() {
        gattEngine.stop()
        nameController.restoreOriginalNameIfNeeded()
    }

    fun refreshState() {
        val (state, msg) = gattEngine.currentState()
        emitSnapshot(state, msg)
    }

    fun connectTo(address: String) {
        if (!hasRequiredPermissions()) {
            emitSnapshot(BleHidState.PERMISSION_REQUIRED, "需要授予藍牙權限")
            return
        }
        gattEngine.connectTo(address)
    }

    fun disconnectCurrent() {
        gattEngine.disconnectCurrent()
    }

    fun sendKeyStroke(stroke: HidKeyStroke) {
        gattEngine.sendKeyStroke(stroke)
    }

    fun releaseAllKeys() {
        gattEngine.releaseAllKeys()
    }

    @SuppressLint("MissingPermission")
    private fun queryBondedHosts(): List<BondedHostInfo> {
        if (!hasPermissions()) return emptyList()
        val btAdapter = adapter ?: return emptyList()
        val lastMac = settings.lastHostMac
        val bonded = try {
            btAdapter.bondedDevices.orEmpty()
        } catch (_: Throwable) {
            emptySet()
        }

        val byAddress = LinkedHashMap<String, BondedHostInfo>()
        for (dev in bonded) {
            byAddress[dev.address] = BondedHostInfo(
                name = dev.safeDisplayName(),
                address = dev.address,
                isConnected = gattEngine.isDeviceConnected(dev.address),
                isLastUsed = dev.address == lastMac
            )
        }

        // Surface an active BLE central even before Android commits it to bondedDevices
        val primary = gattEngine.primaryConnectedDevice()
        if (primary != null && !byAddress.containsKey(primary.address)) {
            byAddress[primary.address] = BondedHostInfo(
                name = primary.safeDisplayName(),
                address = primary.address,
                isConnected = true,
                isLastUsed = primary.address == lastMac
            )
        }

        return byAddress.values.sortedWith(
            compareByDescending<BondedHostInfo> { it.isConnected }
                .thenByDescending { it.isLastUsed }
                .thenBy { it.name.lowercase() }
        )
    }

    private fun hasPermissions(): Boolean = hasRequiredPermissions()

    private fun emitSnapshot(state: BleHidState, message: String) {
        val primaryHost = gattEngine.primaryConnectedDevice()
        val activeName = gattEngine.activeAdvertisedName ?: nameController.getActiveAdapterName()
        val bondedHosts = queryBondedHosts()
        val lastHostMac = settings.lastHostMac
        val lastBondedHost = lastHostMac?.let { mac -> bondedHosts.firstOrNull { it.address == mac } }

        val snapshot = BleHidSnapshot(
            state = state,
            statusMessage = message,
            isKeyboardPoweredOn = gattEngine.isPoweredOn,
            powerOnReconnectMode = gattEngine.currentPowerOnReconnectMode,
            lastHostName = lastBondedHost?.name,
            lastHostAddress = lastBondedHost?.address,
            lastReconnectDurationMs = gattEngine.lastReconnectDurationMs,
            connectedHostName = primaryHost?.safeDisplayName(),
            connectedHostAddress = primaryHost?.address,
            connectedHostCount = gattEngine.connectedHostCount,
            switchingHostName = gattEngine.currentSwitchingHostName,
            bondedHosts = bondedHosts,
            customDeviceName = nameController.getCustomDeviceName(),
            activeBroadcastName = activeName,
            originalAdapterName = nameController.getOriginalAdapterName(),
            renameError = nameController.lastRenameError,
            isBleAdvertising = gattEngine.isActiveAdvertising,
            bleHidSubscribedCount = gattEngine.subscribedHostCount,
            bleReportMapRead = gattEngine.hasReportMapBeenRead,
            bleReportMapBytesRead = gattEngine.reportMapBytesRead,
            bleReportMapTotalBytes = gattEngine.reportMapTotalBytes,
            bleProtocolMode = gattEngine.activeProtocolMode,
            bleReportSubscribed = gattEngine.isReportCharSubscribed,
            bleBootReportSubscribed = gattEngine.isBootReportCharSubscribed,
            hostLedMask = gattEngine.currentHostLedMask,
            txDiagnostics = gattEngine.currentTxDiagnostics
        )
        lastEmittedSnapshot = snapshot
        mainHandler.post { onStateChanged(snapshot) }
    }

    private fun emitTxDiagnosticsUpdate(tx: BleTxDiagnostics) {
        mainHandler.post {
            val prev = lastEmittedSnapshot
            if (prev != null) {
                val updated = prev.copy(txDiagnostics = tx)
                lastEmittedSnapshot = updated
                onStateChanged(updated)
            } else {
                refreshState()
            }
        }
    }
}

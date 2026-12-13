package com.kobodeck.btkeyboard.hid

enum class BlePowerOnReconnectMode {
    ADVERTISE_ONLY,
    ADVERTISE_AND_CONNECT_LAST_HOST;

    companion object {
        fun fromStorageKey(raw: String?): BlePowerOnReconnectMode =
            entries.firstOrNull { it.name == raw } ?: ADVERTISE_ONLY
    }
}

enum class BleHidState {
    UNSUPPORTED,
    PERMISSION_REQUIRED,
    BLUETOOTH_OFF,
    POWERED_OFF,
    INITIALIZING,
    READY,
    CONNECTING,
    CONNECTED
}

enum class BleTxStatusKind {
    IDLE,
    OK,
    BEST_EFFORT_OK,
    BLOCKED,
    FAILED
}

data class BleTxDiagnostics(
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val lastStatusText: String = "待命",
    val lastStatusKind: BleTxStatusKind = BleTxStatusKind.IDLE
)

data class BondedHostInfo(
    val name: String,
    val address: String,
    val isConnected: Boolean,
    val isLastUsed: Boolean
)

/**
 * Immutable BLE HID keyboard status snapshot emitted by [BleHidCoordinator].
 */
data class BleHidSnapshot(
    val state: BleHidState,
    val statusMessage: String,
    val isKeyboardPoweredOn: Boolean = true,
    val powerOnReconnectMode: BlePowerOnReconnectMode = BlePowerOnReconnectMode.ADVERTISE_ONLY,
    val lastHostName: String? = null,
    val lastHostAddress: String? = null,
    val lastReconnectDurationMs: Long? = null,
    val connectedHostName: String? = null,
    val connectedHostAddress: String? = null,
    val connectedHostCount: Int = 0,
    val switchingHostName: String? = null,
    val bondedHosts: List<BondedHostInfo> = emptyList(),
    val customDeviceName: String? = null,
    val activeBroadcastName: String? = null,
    val originalAdapterName: String? = null,
    val renameError: String? = null,
    val isBleAdvertising: Boolean = false,
    val bleHidSubscribedCount: Int = 0,
    val bleReportMapRead: Boolean = false,
    val bleReportMapBytesRead: Int = 0,
    val bleReportMapTotalBytes: Int = HidKeyboardDescriptor.BLE_KEYBOARD_REPORT_DESCRIPTOR.size,
    val bleProtocolMode: Byte? = null,
    val bleReportSubscribed: Boolean = false,
    val bleBootReportSubscribed: Boolean = false,
    val hostLedMask: Int = 0,
    val txDiagnostics: BleTxDiagnostics = BleTxDiagnostics()
)

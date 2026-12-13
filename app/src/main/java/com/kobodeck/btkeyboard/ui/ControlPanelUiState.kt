package com.kobodeck.btkeyboard.ui

import com.kobodeck.btkeyboard.hid.BlePowerOnReconnectMode
import com.kobodeck.btkeyboard.keyboard.KeyboardLayoutType

/**
 * Semantic tone shared across pills, hints, borders, and action buttons.
 */
enum class UiTone {
    NEUTRAL,
    ACTIVE,
    WARN,
    DANGER
}

enum class StatusDotTone {
    CONNECTED,
    STANDBY,
    OFFLINE
}

enum class StatusActionBanner {
    NONE,
    REQUEST_PERMISSIONS,
    ENABLE_BLUETOOTH
}

enum class ScrollAreaGateKind {
    NONE,
    BLUETOOTH_OFF,
    PERMISSION_REQUIRED,
    UNSUPPORTED
}

data class ScrollAreaGateUiState(
    val kind: ScrollAreaGateKind = ScrollAreaGateKind.NONE,
    val title: String = "",
    val message: String = "",
    val actionLabel: String = ""
) {
    val isLocked: Boolean
        get() = kind != ScrollAreaGateKind.NONE
}

data class PillUiState(
    val label: String,
    val tone: UiTone,
    val description: String = ""
)

data class ReportMapProgressUiState(
    val valueText: String,
    val ratio: Float,
    val tone: UiTone,
    val description: String = ""
)

data class TxStatusUiState(
    val text: String,
    val tone: UiTone,
    val description: String = ""
)

data class KeyboardTopBarUiState(
    val connectionLabel: String,
    val connectionTone: UiTone,
    val txText: String,
    val txTone: UiTone
) {
    val combinedLine: String
        get() = "$connectionLabel｜$txText"
}

data class BleDiagnosticsUiState(
    val visible: Boolean,
    val advertisingPill: PillUiState,
    val protocolModePill: PillUiState,
    val reportSubPill: PillUiState,
    val bootSubPill: PillUiState,
    val reportMapProgress: ReportMapProgressUiState,
    val txStatus: TxStatusUiState,
    val telemetryText: String?
)

data class KeyboardLauncherUiState(
    val modeBadgeText: String,
    val modeBadgeTone: UiTone,
    val selectedLayout: KeyboardLayoutType
)

data class StatusSectionUiState(
    val dotTone: StatusDotTone,
    val title: String,
    val detail: String,
    val diagnostics: BleDiagnosticsUiState,
    val actionBanner: StatusActionBanner,
    val actionBannerText: String
)

data class PowerSectionUiState(
    val switchEnabled: Boolean,
    val switchChecked: Boolean,
    val cardBorderTone: UiTone,
    val powerHint: String,
    val powerHintTone: UiTone,
    val reconnectMode: BlePowerOnReconnectMode,
    val reconnectModeHint: String
)

data class DeviceNameSectionUiState(
    val displayName: String,
    val renameError: String? = null
)

data class AdvertisingSectionUiState(
    val switchEnabled: Boolean,
    val switchChecked: Boolean,
    val cardActive: Boolean,
    val hintText: String,
    val hintTone: UiTone,
    val showDisconnectButton: Boolean
)

data class HostRowUiState(
    val name: String,
    val address: String,
    val subtitle: String,
    val actionLabel: String,
    val isConnected: Boolean,
    val isInteractive: Boolean
)

data class HostListSectionUiState(
    val rows: List<HostRowUiState>,
    val emptyMessage: String
)

/**
 * Complete immutable render model for the Jetpack Compose control panel and its card sections.
 */
data class ControlPanelUiState(
    val keyboardLauncher: KeyboardLauncherUiState,
    val status: StatusSectionUiState,
    val power: PowerSectionUiState,
    val deviceName: DeviceNameSectionUiState,
    val advertising: AdvertisingSectionUiState,
    val hostList: HostListSectionUiState,
    val keyboardTopBar: KeyboardTopBarUiState,
    val scrollAreaGate: ScrollAreaGateUiState = ScrollAreaGateUiState()
)

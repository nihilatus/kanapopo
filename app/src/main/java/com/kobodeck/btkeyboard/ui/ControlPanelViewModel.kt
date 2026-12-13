package com.kobodeck.btkeyboard.ui

import android.app.Application
import android.bluetooth.BluetoothDevice
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kobodeck.btkeyboard.hid.BleHidCoordinator
import com.kobodeck.btkeyboard.hid.BleHidSnapshot
import com.kobodeck.btkeyboard.hid.BleHidState
import com.kobodeck.btkeyboard.hid.BlePowerOnReconnectMode
import com.kobodeck.btkeyboard.hid.BluetoothNamePolicy
import com.kobodeck.btkeyboard.hid.HidKeyStroke
import com.kobodeck.btkeyboard.keyboard.KeyboardBtLedState
import com.kobodeck.btkeyboard.keyboard.KeyboardLayoutType
import com.kobodeck.btkeyboard.settings.AppSettingsStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Top-level immutable UI state observed by the Jetpack Compose control panel and fullscreen keyboard host.
 */
data class MainScreenUiState(
    val controlPanel: ControlPanelUiState,
    val layoutType: KeyboardLayoutType,
    val inKeyboardMode: Boolean = false,
    val btLedState: KeyboardBtLedState = KeyboardBtLedState.OFFLINE,
    val permissionPermanentlyDenied: Boolean = false,
    val showPermissionRationaleDialog: Boolean = false,
    val showEditDeviceNameDialog: Boolean = false,
    val currentCustomDeviceName: String? = null,
    val showPrivacyDialog: Boolean = false
)

/**
 * Lifecycle-aware ViewModel owning [BleHidCoordinator], keyboard layout settings,
 * permission guidance state, and dialog visibility across configuration changes.
 */
class ControlPanelViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = AppSettingsStore(application)
    private var currentLayout: KeyboardLayoutType = settings.keyboardLayout
    private var lastSnapshot: BleHidSnapshot = BleHidSnapshot(
        state = BleHidState.INITIALIZING,
        statusMessage = "",
        customDeviceName = settings.customDeviceName ?: BluetoothNamePolicy.DEFAULT_KEYBOARD_NAME
    )
    private var hasAttemptedPermissionRequest: Boolean = false
    private var deferredExitRefreshJob: Job? = null

    private val hidCoordinator: BleHidCoordinator = BleHidCoordinator(
        context = application,
        settings = settings,
        onStateChanged = ::onHidStateChanged
    )

    private val _uiState = MutableStateFlow(
        MainScreenUiState(
            controlPanel = ControlPanelPresenter.map(lastSnapshot, currentLayout),
            layoutType = currentLayout,
            currentCustomDeviceName = hidCoordinator.getCustomDeviceName()
        )
    )
    val uiState: StateFlow<MainScreenUiState> = _uiState.asStateFlow()

    init {
        if (hidCoordinator.hasRequiredPermissions()) {
            hidCoordinator.start()
        } else {
            hidCoordinator.refreshState()
        }
    }

    fun hasRequiredPermissions(): Boolean = hidCoordinator.hasRequiredPermissions()

    fun requiredPermissions(): Array<String> = hidCoordinator.requiredPermissions()

    fun onHostResumed() {
        if (hidCoordinator.hasRequiredPermissions()) {
            _uiState.update {
                it.copy(
                    permissionPermanentlyDenied = false,
                    showPermissionRationaleDialog = false
                )
            }
            hidCoordinator.start()
        } else {
            hidCoordinator.refreshState()
        }
    }

    fun onHostPaused() {
        hidCoordinator.releaseAllKeys()
    }

    fun onPermissionRequestCompleted(allGranted: Boolean, shouldShowRationale: Boolean) {
        hasAttemptedPermissionRequest = true
        if (allGranted) {
            _uiState.update {
                it.copy(
                    permissionPermanentlyDenied = false,
                    showPermissionRationaleDialog = false
                )
            }
            hidCoordinator.start()
        } else {
            _uiState.update {
                it.copy(
                    permissionPermanentlyDenied = !shouldShowRationale,
                    showPermissionRationaleDialog = false
                )
            }
            hidCoordinator.refreshState()
        }
    }

    /**
     * Initiates Play-compliant permission disclosure before triggering the system permission prompt,
     * or returns `true` when the caller should launch system permissions immediately.
     */
    fun openPermissionRationaleOrRequest(): Boolean {
        if (hidCoordinator.hasRequiredPermissions()) {
            hidCoordinator.start()
            return false
        }
        if (_uiState.value.permissionPermanentlyDenied) {
            return false
        }
        if (!hasAttemptedPermissionRequest) {
            _uiState.update { it.copy(showPermissionRationaleDialog = true) }
            return false
        }
        return true
    }

    fun dismissPermissionRationale() {
        _uiState.update { it.copy(showPermissionRationaleDialog = false) }
    }

    fun confirmPermissionRationale() {
        hasAttemptedPermissionRequest = true
        _uiState.update { it.copy(showPermissionRationaleDialog = false) }
    }

    fun onBluetoothEnableResult() {
        hidCoordinator.start()
    }

    fun onBluetoothTurnedOn() {
        hidCoordinator.onBluetoothTurnedOn()
    }

    fun onBluetoothTurnedOff() {
        hidCoordinator.onBluetoothTurnedOff()
    }

    fun onLocalNameChanged(localName: String?) {
        hidCoordinator.onLocalNameChanged(localName)
    }

    fun onBondStateChanged(device: BluetoothDevice?, bondState: Int) {
        hidCoordinator.onBondStateChanged(device, bondState)
    }

    fun selectKeyboardLayout(layout: KeyboardLayoutType) {
        if (currentLayout == layout) return
        currentLayout = layout
        settings.keyboardLayout = layout
        _uiState.update {
            it.copy(
                layoutType = layout,
                controlPanel = ControlPanelPresenter.map(lastSnapshot, currentLayout)
            )
        }
    }

    fun openKeyboardWithLayout(layout: KeyboardLayoutType) {
        deferredExitRefreshJob?.cancel()
        deferredExitRefreshJob = null
        val layoutChanged = currentLayout != layout
        if (layoutChanged) {
            currentLayout = layout
            settings.keyboardLayout = layout
        }
        _uiState.update { state ->
            state.copy(
                layoutType = layout,
                inKeyboardMode = true,
                controlPanel = if (layoutChanged) {
                    ControlPanelPresenter.map(lastSnapshot, currentLayout)
                } else {
                    state.controlPanel
                }
            )
        }
    }

    fun setKeyboardMode(enabled: Boolean) {
        deferredExitRefreshJob?.cancel()
        deferredExitRefreshJob = null
        _uiState.update { it.copy(inKeyboardMode = enabled) }
        if (!enabled) {
            hidCoordinator.releaseAllKeys()
            deferredExitRefreshJob = viewModelScope.launch {
                delay(180L)
                if (!_uiState.value.inKeyboardMode) {
                    hidCoordinator.refreshState()
                }
            }
        }
    }

    fun setKeyboardPower(enabled: Boolean): Boolean {
        if (enabled && !hidCoordinator.hasRequiredPermissions()) {
            hidCoordinator.refreshState()
            return false
        }
        hidCoordinator.setKeyboardPower(enabled)
        return true
    }

    fun setPowerOnReconnectMode(mode: BlePowerOnReconnectMode) {
        hidCoordinator.setPowerOnReconnectMode(mode)
    }

    fun setBleAdvertisingEnabled(enable: Boolean): Boolean {
        if (!hidCoordinator.hasRequiredPermissions()) {
            hidCoordinator.refreshState()
            return false
        }
        hidCoordinator.setBleAdvertisingEnabled(enable)
        return true
    }

    fun connectToHost(macAddress: String) {
        hidCoordinator.connectTo(macAddress)
    }

    fun disconnectCurrentHost() {
        hidCoordinator.disconnectCurrent()
    }

    fun refreshHosts() {
        hidCoordinator.refreshState()
    }

    fun openEditDeviceNameDialog() {
        _uiState.update {
            it.copy(
                showEditDeviceNameDialog = true,
                currentCustomDeviceName = hidCoordinator.getCustomDeviceName()
            )
        }
    }

    fun dismissEditDeviceNameDialog() {
        _uiState.update { it.copy(showEditDeviceNameDialog = false) }
    }

    fun applyCustomDeviceName(rawName: String?) {
        hidCoordinator.setCustomDeviceName(rawName)
        _uiState.update {
            it.copy(
                showEditDeviceNameDialog = false,
                currentCustomDeviceName = hidCoordinator.getCustomDeviceName()
            )
        }
    }

    fun resetCustomDeviceName() {
        hidCoordinator.resetCustomDeviceName()
        _uiState.update {
            it.copy(
                showEditDeviceNameDialog = false,
                currentCustomDeviceName = hidCoordinator.getCustomDeviceName()
            )
        }
    }

    fun openPrivacyDialog() {
        _uiState.update { it.copy(showPrivacyDialog = true) }
    }

    fun dismissPrivacyDialog() {
        _uiState.update { it.copy(showPrivacyDialog = false) }
    }

    fun sendKeyStroke(stroke: HidKeyStroke) {
        hidCoordinator.sendKeyStroke(stroke)
    }

    fun releaseAllKeys() {
        hidCoordinator.releaseAllKeys()
    }

    private fun onHidStateChanged(snapshot: BleHidSnapshot) {
        lastSnapshot = snapshot
        val ledState = when {
            snapshot.state == BleHidState.CONNECTED -> KeyboardBtLedState.CONNECTED
            snapshot.state == BleHidState.CONNECTING || snapshot.isBleAdvertising -> KeyboardBtLedState.STANDBY
            else -> KeyboardBtLedState.OFFLINE
        }
        _uiState.update {
            it.copy(
                controlPanel = ControlPanelPresenter.map(snapshot, currentLayout),
                btLedState = ledState,
                currentCustomDeviceName = snapshot.customDeviceName
            )
        }
    }

    override fun onCleared() {
        hidCoordinator.stop()
        super.onCleared()
    }
}

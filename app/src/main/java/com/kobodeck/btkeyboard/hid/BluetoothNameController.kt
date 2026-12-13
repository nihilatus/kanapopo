package com.kobodeck.btkeyboard.hid

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import com.kobodeck.btkeyboard.settings.AppSettingsStore

/**
 * Shared safe device name resolver avoiding repeated try/catch blocks across BLE classes.
 */
@SuppressLint("MissingPermission")
fun BluetoothDevice.safeDisplayName(): String {
    val raw = try {
        name
    } catch (_: Throwable) {
        null
    }
    return raw?.takeIf { it.isNotBlank() } ?: address
}

/**
 * Outcome of attempting to align Android's local [BluetoothAdapter] name with the user's
 * configured keyboard name.
 */
enum class NameApplyResult {
    UNAVAILABLE,
    ALREADY_APPLIED,
    PENDING_SYNC,
    REJECTED_TEMPORARY,
    REJECTED_SECURITY
}

/**
 * Manages temporarily overriding the local Bluetooth adapter name while the keyboard app
 * is active, and restoring the phone's original Bluetooth name on exit or reset.
 */
class BluetoothNameController(
    private val adapter: BluetoothAdapter?,
    private val settings: AppSettingsStore,
    private val hasPermissions: () -> Boolean
) {
    @Volatile
    var lastRenameError: String? = null
        private set

    fun getCustomDeviceName(): String =
        settings.customDeviceName ?: BluetoothNamePolicy.DEFAULT_KEYBOARD_NAME

    fun getOriginalAdapterName(): String? = settings.originalAdapterName

    @SuppressLint("MissingPermission")
    fun getActiveAdapterName(): String? {
        val btAdapter = adapter ?: return null
        if (!hasPermissions()) return null
        val active = try {
            btAdapter.name?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
        val custom = getCustomDeviceName()
        if (active == custom) {
            lastRenameError = null
        }
        return active
    }

    fun isCustomNameActive(): Boolean = getActiveAdapterName() == getCustomDeviceName()

    fun onLocalNameObserved(observedName: String?): String? {
        val effective = observedName?.takeIf { it.isNotBlank() } ?: getActiveAdapterName()
        if (effective == getCustomDeviceName()) {
            lastRenameError = null
        }
        return effective
    }

    fun setCustomDeviceName(rawName: String?): NameApplyResult {
        val sanitized = BluetoothNamePolicy.sanitize(rawName)
        if (sanitized == null || sanitized == BluetoothNamePolicy.DEFAULT_KEYBOARD_NAME) {
            return resetCustomDeviceName()
        }
        settings.customDeviceName = sanitized
        lastRenameError = null
        return applyCustomNameIfNeeded()
    }

    fun resetCustomDeviceName(): NameApplyResult {
        settings.customDeviceName = null
        lastRenameError = null
        return applyCustomNameIfNeeded()
    }

    @SuppressLint("MissingPermission")
    fun applyCustomNameIfNeeded(): NameApplyResult {
        val customName = getCustomDeviceName()
        val btAdapter = adapter ?: return NameApplyResult.UNAVAILABLE
        if (!hasPermissions() || !btAdapter.isEnabled) return NameApplyResult.UNAVAILABLE

        val currentName = getActiveAdapterName()
        val savedOriginal = settings.originalAdapterName
        if (BluetoothNamePolicy.shouldRecordOriginalName(savedOriginal, currentName, customName)) {
            settings.originalAdapterName = currentName
        }
        if (currentName == customName) {
            lastRenameError = null
            return NameApplyResult.ALREADY_APPLIED
        }
        return try {
            val accepted = btAdapter.setName(customName)
            if (accepted) {
                lastRenameError = null
                if (getActiveAdapterName() == customName) {
                    NameApplyResult.ALREADY_APPLIED
                } else {
                    NameApplyResult.PENDING_SYNC
                }
            } else {
                lastRenameError = "系統未接受變更藍牙名稱，請確認藍牙已開啟或至手機「設定 → 藍牙」修改裝置名稱"
                NameApplyResult.REJECTED_TEMPORARY
            }
        } catch (_: Throwable) {
            lastRenameError = "系統禁止修改藍牙名稱，請至手機「設定 → 藍牙」手動修改裝置名稱"
            NameApplyResult.REJECTED_SECURITY
        }
    }

    fun markSyncTimedOut() {
        val target = getCustomDeviceName()
        val current = getActiveAdapterName()
        if (current == target) {
            lastRenameError = null
            return
        }
        if (lastRenameError == null) {
            lastRenameError = if (current != null) {
                "系統未能將藍牙名稱改為「$target」（目前仍為「$current」）；部分手機需至「設定 → 藍牙」手動修改裝置名稱"
            } else {
                "系統未接受變更藍牙名稱，請確認藍牙已開啟或至手機「設定 → 藍牙」修改裝置名稱"
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun restoreOriginalNameIfNeeded() {
        val originalName = settings.originalAdapterName ?: return
        val btAdapter = adapter ?: return
        if (!hasPermissions() || !btAdapter.isEnabled) return

        val currentName = getActiveAdapterName()
        if (currentName == originalName) {
            settings.originalAdapterName = null
            return
        }
        try {
            if (btAdapter.setName(originalName)) {
                settings.originalAdapterName = null
            }
        } catch (_: Throwable) {
        }
    }
}

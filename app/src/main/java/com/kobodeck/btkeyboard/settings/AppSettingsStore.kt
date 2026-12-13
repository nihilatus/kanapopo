package com.kobodeck.btkeyboard.settings

import android.content.Context
import android.content.SharedPreferences
import com.kobodeck.btkeyboard.hid.BlePowerOnReconnectMode
import com.kobodeck.btkeyboard.hid.BluetoothNamePolicy
import com.kobodeck.btkeyboard.keyboard.KeyboardLayoutType

/**
 * Single typed facade for all persisted application preferences.
 *
 * Preserves existing SharedPreferences file and key names so existing installations
 * retain their keyboard layout, custom Bluetooth name, reconnect policy, and bonded
 * CCCD subscription records seamlessly across upgrades.
 */
class AppSettingsStore(context: Context) {

    private object PrefFiles {
        const val KEYBOARD = "kobodeck_keyboard_prefs"
        const val BLUETOOTH = "kobodeck_bt_kb_prefs"
    }

    private object Keys {
        const val KEYBOARD_LAYOUT = "keyboard_layout"
        const val LAST_HOST_MAC = "last_host_mac"
        const val CUSTOM_DEVICE_NAME = "custom_device_name"
        const val ORIGINAL_ADAPTER_NAME = "original_adapter_name"
        const val POWER_ON_RECONNECT_MODE = "ble_power_on_reconnect_mode"
        const val BLE_SUBSCRIBED_MACS = "ble_subscribed_host_macs"
        const val BLE_BOOT_SUBSCRIBED_MACS = "ble_boot_subscribed_host_macs"
        const val BLE_PROTOCOL_MODE_PREFIX = "ble_protocol_mode_"
    }

    private val keyboardPrefs: SharedPreferences =
        context.getSharedPreferences(PrefFiles.KEYBOARD, Context.MODE_PRIVATE)
    private val btPrefs: SharedPreferences =
        context.getSharedPreferences(PrefFiles.BLUETOOTH, Context.MODE_PRIVATE)

    var keyboardLayout: KeyboardLayoutType
        get() = KeyboardLayoutType.fromStorageKey(keyboardPrefs.getString(Keys.KEYBOARD_LAYOUT, null))
        set(value) {
            keyboardPrefs.edit().putString(Keys.KEYBOARD_LAYOUT, value.storageKey).apply()
        }

    var powerOnReconnectMode: BlePowerOnReconnectMode
        get() = BlePowerOnReconnectMode.fromStorageKey(btPrefs.getString(Keys.POWER_ON_RECONNECT_MODE, null))
        set(value) {
            btPrefs.edit().putString(Keys.POWER_ON_RECONNECT_MODE, value.name).apply()
        }

    var lastHostMac: String?
        get() = btPrefs.getString(Keys.LAST_HOST_MAC, null)?.takeIf { it.isNotBlank() }
        set(value) {
            if (value.isNullOrBlank()) {
                btPrefs.edit().remove(Keys.LAST_HOST_MAC).apply()
            } else {
                btPrefs.edit().putString(Keys.LAST_HOST_MAC, value).apply()
            }
        }

    var customDeviceName: String?
        get() = BluetoothNamePolicy.sanitize(btPrefs.getString(Keys.CUSTOM_DEVICE_NAME, null))
        set(value) {
            val sanitized = BluetoothNamePolicy.sanitize(value)
            if (sanitized == null) {
                btPrefs.edit().remove(Keys.CUSTOM_DEVICE_NAME).apply()
            } else {
                btPrefs.edit().putString(Keys.CUSTOM_DEVICE_NAME, sanitized).apply()
            }
        }

    var originalAdapterName: String?
        get() = btPrefs.getString(Keys.ORIGINAL_ADAPTER_NAME, null)?.takeIf { it.isNotBlank() }
        set(value) {
            if (value.isNullOrBlank()) {
                btPrefs.edit().remove(Keys.ORIGINAL_ADAPTER_NAME).apply()
            } else {
                btPrefs.edit().putString(Keys.ORIGINAL_ADAPTER_NAME, value).apply()
            }
        }

    fun isReportSubscribed(address: String): Boolean =
        containsInSet(Keys.BLE_SUBSCRIBED_MACS, address)

    fun setReportSubscribed(address: String, subscribed: Boolean) {
        updateMacSet(Keys.BLE_SUBSCRIBED_MACS, address, subscribed)
    }

    fun isBootReportSubscribed(address: String): Boolean =
        containsInSet(Keys.BLE_BOOT_SUBSCRIBED_MACS, address)

    fun setBootReportSubscribed(address: String, subscribed: Boolean) {
        updateMacSet(Keys.BLE_BOOT_SUBSCRIBED_MACS, address, subscribed)
    }

    fun getProtocolMode(address: String): Byte? {
        val raw = btPrefs.getInt(Keys.BLE_PROTOCOL_MODE_PREFIX + address, -1)
        return if (raw == 0 || raw == 1) raw.toByte() else null
    }

    fun setProtocolMode(address: String, mode: Byte?) {
        val key = Keys.BLE_PROTOCOL_MODE_PREFIX + address
        if (mode == null) {
            btPrefs.edit().remove(key).apply()
        } else {
            val value = mode.toInt() and 0xFF
            if (value == 0 || value == 1) {
                btPrefs.edit().putInt(key, value).apply()
            }
        }
    }

    fun clearHostSubscriptions(address: String) {
        setReportSubscribed(address, false)
        setBootReportSubscribed(address, false)
        setProtocolMode(address, null)
    }

    private fun containsInSet(key: String, address: String): Boolean {
        val set = btPrefs.getStringSet(key, null) ?: return false
        return set.contains(address)
    }

    private fun updateMacSet(key: String, address: String, present: Boolean) {
        val existing = btPrefs.getStringSet(key, null)
        if (present) {
            if (existing != null && existing.contains(address)) return
            val next = HashSet(existing.orEmpty())
            next.add(address)
            btPrefs.edit().putStringSet(key, next).apply()
        } else {
            if (existing == null || !existing.contains(address)) return
            val next = HashSet(existing)
            next.remove(address)
            btPrefs.edit().putStringSet(key, next).apply()
        }
    }
}

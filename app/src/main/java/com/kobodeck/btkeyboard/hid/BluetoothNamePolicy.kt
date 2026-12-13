package com.kobodeck.btkeyboard.hid

import java.nio.charset.StandardCharsets

/**
 * Determines where the Bluetooth local device name should be placed in legacy 31-byte BLE packets.
 *
 * Primary ADV (`ADV_IND`) carries:
 * - Flags AD structure: 3 bytes (added automatically when connectable = true)
 * - 16-bit HID Service UUID (`0x1812`): 4 bytes
 * - Remaining budget: 24 bytes -> 22 UTF-8 bytes of Complete Local Name (`0x09`) + 2-byte header.
 *
 * Scan Response (`SCAN_RSP`) has no Flags structure:
 * - Remaining budget: 31 bytes -> 29 UTF-8 bytes of Complete Local Name (`0x09`) + 2-byte header.
 */
enum class BleAdvertiseNamePlacement {
    PRIMARY_AND_SCAN_RESPONSE,
    SCAN_RESPONSE_ONLY,
    NONE
}

/**
 * Normalizes and validates user-configured Bluetooth keyboard broadcast names.
 *
 * Short ASCII names fit cleanly inside BLE Advertising and Scan Response packets so both passive
 * and active scanners (including Kobo) display the keyboard name instead of raw MAC addresses.
 */
object BluetoothNamePolicy {
    const val DEFAULT_KEYBOARD_NAME = "KanaPoPo"
    const val MAX_NAME_LENGTH = 32
    const val MAX_PRIMARY_ADV_NAME_UTF8_BYTES = 22
    const val MAX_SCAN_RESPONSE_NAME_UTF8_BYTES = 29

    /**
     * Trims whitespace, strips control characters (including newlines/tabs), collapses
     * consecutive spaces, and caps length to [MAX_NAME_LENGTH].
     * Returns `null` if the resulting string is blank.
     */
    fun sanitize(raw: String?): String? {
        if (raw == null) return null
        val cleaned = buildString(raw.length) {
            var lastWasSpace = false
            for (ch in raw) {
                if (ch.isISOControl()) continue
                if (ch.isWhitespace()) {
                    if (!lastWasSpace && isNotEmpty()) {
                        append(' ')
                        lastWasSpace = true
                    }
                } else {
                    append(ch)
                    lastWasSpace = false
                }
            }
        }.trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length <= MAX_NAME_LENGTH) {
            cleaned
        } else {
            cleaned.substring(0, MAX_NAME_LENGTH).trimEnd().ifEmpty { null }
        }
    }

    /**
     * Returns the UTF-8 byte length of [name], or 0 when null/blank.
     */
    fun utf8ByteLength(name: String?): Int {
        val trimmed = name?.takeIf { it.isNotBlank() } ?: return 0
        return trimmed.toByteArray(StandardCharsets.UTF_8).size
    }

    /**
     * Chooses the highest-visibility BLE packet placement for [name] within legacy 31-byte limits.
     */
    fun resolveAdvertiseNamePlacement(name: String?): BleAdvertiseNamePlacement {
        val bytes = utf8ByteLength(name)
        return when {
            bytes in 1..MAX_PRIMARY_ADV_NAME_UTF8_BYTES -> BleAdvertiseNamePlacement.PRIMARY_AND_SCAN_RESPONSE
            bytes in (MAX_PRIMARY_ADV_NAME_UTF8_BYTES + 1)..MAX_SCAN_RESPONSE_NAME_UTF8_BYTES ->
                BleAdvertiseNamePlacement.SCAN_RESPONSE_ONLY
            else -> BleAdvertiseNamePlacement.NONE
        }
    }

    /**
     * Steps down one placement tier if a Bluetooth controller rejects the packet with
     * `ADVERTISE_FAILED_DATA_TOO_LARGE`.
     */
    fun fallbackPlacement(current: BleAdvertiseNamePlacement): BleAdvertiseNamePlacement = when (current) {
        BleAdvertiseNamePlacement.PRIMARY_AND_SCAN_RESPONSE -> BleAdvertiseNamePlacement.SCAN_RESPONSE_ONLY
        BleAdvertiseNamePlacement.SCAN_RESPONSE_ONLY -> BleAdvertiseNamePlacement.NONE
        BleAdvertiseNamePlacement.NONE -> BleAdvertiseNamePlacement.NONE
    }

    /**
     * Determines whether we should snapshot [currentAdapterName] as the phone's original
     * Bluetooth name before overwriting it with [targetCustomName].
     */
    fun shouldRecordOriginalName(
        savedOriginalName: String?,
        currentAdapterName: String?,
        targetCustomName: String
    ): Boolean {
        if (!savedOriginalName.isNullOrBlank()) return false
        val current = currentAdapterName?.trim()
        if (current.isNullOrEmpty()) return false
        return current != targetCustomName
    }
}

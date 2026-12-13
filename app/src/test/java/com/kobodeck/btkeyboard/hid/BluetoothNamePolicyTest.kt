package com.kobodeck.btkeyboard.hid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothNamePolicyTest {

    @Test
    fun sanitizeTrimsStripsControlCharsAndCollapsesSpaces() {
        assertEquals("Kobo KB", BluetoothNamePolicy.sanitize("  Kobo\t  KB\n "))
        assertEquals("MyKeyboard", BluetoothNamePolicy.sanitize("\u0000My\r\nKeyboard\u0007"))
        assertNull(BluetoothNamePolicy.sanitize("   \n\t  "))
        assertNull(BluetoothNamePolicy.sanitize(null))
    }

    @Test
    fun sanitizeEnforcesMaxLength() {
        val longName = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789EXTRA"
        val sanitized = BluetoothNamePolicy.sanitize(longName)
        assertEquals(BluetoothNamePolicy.MAX_NAME_LENGTH, sanitized?.length)
        assertEquals("ABCDEFGHIJKLMNOPQRSTUVWXYZ012345", sanitized)
    }

    @Test
    fun shouldRecordOriginalNameAvoidsOverwritingSavedOrMatchingName() {
        assertTrue(
            BluetoothNamePolicy.shouldRecordOriginalName(
                savedOriginalName = null,
                currentAdapterName = "Pixel 8",
                targetCustomName = "KoboDeck JIS KB"
            )
        )
        assertFalse(
            BluetoothNamePolicy.shouldRecordOriginalName(
                savedOriginalName = "Pixel 8",
                currentAdapterName = "Other",
                targetCustomName = "KoboDeck JIS KB"
            )
        )
        assertFalse(
            BluetoothNamePolicy.shouldRecordOriginalName(
                savedOriginalName = null,
                currentAdapterName = "KoboDeck JIS KB",
                targetCustomName = "KoboDeck JIS KB"
            )
        )
        assertFalse(
            BluetoothNamePolicy.shouldRecordOriginalName(
                savedOriginalName = null,
                currentAdapterName = "   ",
                targetCustomName = "KoboDeck JIS KB"
            )
        )
    }

    @Test
    fun resolveAdvertiseNamePlacementRespectsLegacyBleByteBudgets() {
        // Default name "KanaPoPo" (8 UTF-8 bytes) fits in primary ADV + scan response
        assertEquals(8, BluetoothNamePolicy.utf8ByteLength("KanaPoPo"))
        assertEquals(
            BleAdvertiseNamePlacement.PRIMARY_AND_SCAN_RESPONSE,
            BluetoothNamePolicy.resolveAdvertiseNamePlacement("KanaPoPo")
        )
        // Exact 22-byte boundary still fits in primary ADV
        assertEquals(
            BleAdvertiseNamePlacement.PRIMARY_AND_SCAN_RESPONSE,
            BluetoothNamePolicy.resolveAdvertiseNamePlacement("A".repeat(22))
        )
        // 23..29 UTF-8 bytes fall back to scan response only
        assertEquals(
            BleAdvertiseNamePlacement.SCAN_RESPONSE_ONLY,
            BluetoothNamePolicy.resolveAdvertiseNamePlacement("A".repeat(23))
        )
        assertEquals(
            BleAdvertiseNamePlacement.SCAN_RESPONSE_ONLY,
            BluetoothNamePolicy.resolveAdvertiseNamePlacement("A".repeat(29))
        )
        // Multi-byte CJK: 7 chars = 21 bytes (Primary), 8 chars = 24 bytes (Scan Response), 10 chars = 30 bytes (None)
        assertEquals(
            BleAdvertiseNamePlacement.PRIMARY_AND_SCAN_RESPONSE,
            BluetoothNamePolicy.resolveAdvertiseNamePlacement("日文藍牙鍵盤組")
        )
        assertEquals(
            BleAdvertiseNamePlacement.SCAN_RESPONSE_ONLY,
            BluetoothNamePolicy.resolveAdvertiseNamePlacement("日文藍牙鍵盤測試")
        )
        assertEquals(
            BleAdvertiseNamePlacement.NONE,
            BluetoothNamePolicy.resolveAdvertiseNamePlacement("我的超長藍牙鍵盤名稱")
        )
        // Blank / null omits name
        assertEquals(
            BleAdvertiseNamePlacement.NONE,
            BluetoothNamePolicy.resolveAdvertiseNamePlacement("   ")
        )
        assertEquals(
            BleAdvertiseNamePlacement.NONE,
            BluetoothNamePolicy.resolveAdvertiseNamePlacement(null)
        )
    }

    @Test
    fun fallbackPlacementStepsDownCleanly() {
        assertEquals(
            BleAdvertiseNamePlacement.SCAN_RESPONSE_ONLY,
            BluetoothNamePolicy.fallbackPlacement(BleAdvertiseNamePlacement.PRIMARY_AND_SCAN_RESPONSE)
        )
        assertEquals(
            BleAdvertiseNamePlacement.NONE,
            BluetoothNamePolicy.fallbackPlacement(BleAdvertiseNamePlacement.SCAN_RESPONSE_ONLY)
        )
        assertEquals(
            BleAdvertiseNamePlacement.NONE,
            BluetoothNamePolicy.fallbackPlacement(BleAdvertiseNamePlacement.NONE)
        )
    }
}

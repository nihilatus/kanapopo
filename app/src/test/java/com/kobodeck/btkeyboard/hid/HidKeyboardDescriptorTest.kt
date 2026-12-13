package com.kobodeck.btkeyboard.hid

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HidKeyboardDescriptorTest {

    @Test
    fun bleDescriptorOmitsReportIdCovers0xE7AndAlignsTo8BitBoundaries() {
        val desc = HidKeyboardDescriptor.BLE_KEYBOARD_REPORT_DESCRIPTOR
        assertEquals(65, desc.size)

        // Must begin with Generic Desktop (0x01) -> Keyboard (0x06) -> Collection Application (0x01)
        assertArrayEquals(
            byteArrayOf(0x05, 0x01, 0x09, 0x06, 0xA1.toByte(), 0x01),
            desc.copyOfRange(0, 6)
        )
        // Must terminate with End Collection (0xC0)
        assertEquals(0xC0.toByte(), desc.last())

        val parsed = parseDescriptor(desc)
        assertFalse("BLE Report Map must omit 0x85 Report ID", parsed.hasReportId)
        assertEquals("Input report must be exactly 64 bits (8 bytes)", 64, parsed.totalInputBits)
        assertEquals("Output report must be exactly 8 bits (1 byte)", 8, parsed.totalOutputBits)
        assertTrue("BLE Report Map must declare Logical Maximum (0xE7)", parsed.hasLogicalMaxE7)
        assertTrue("BLE Report Map must declare Usage Maximum (0xE7)", parsed.hasUsageMaxE7)
        assertEquals("Descriptor stream must end cleanly on an item boundary", desc.size, parsed.bytesConsumed)
        assertEquals("Collections must be balanced", 0, parsed.collectionDepth)
        assertEquals("Must contain zero unknown main item tag 0x0 entries", 0, parsed.unknownMainTagZeroCount)
    }

    @Test
    fun keyReportEncodesFixed8BytesWithoutReportIdPrefix() {
        val stroke = HidKeyStroke(
            hidUsage = HidUsage.A,
            shift = true,
            ctrl = true,
            alt = false
        )
        val report = stroke.toDownReport()
        assertEquals(8, report.size)
        assertArrayEquals(
            byteArrayOf(
                (HidModifiers.LEFT_CTRL or HidModifiers.LEFT_SHIFT).toByte(),
                0x00,
                HidUsage.A.toByte(),
                0x00,
                0x00,
                0x00,
                0x00,
                0x00
            ),
            report
        )
        assertEquals(8, HidKeyboardDescriptor.EMPTY_INPUT_REPORT.size)
    }

    @Test
    fun jisDedicatedUsagesFallWithin0xE7AndEncodeUnsigned() {
        val jisUsages = listOf(
            HidUsage.RO,
            HidUsage.KATAKANA_HIRAGANA,
            HidUsage.YEN,
            HidUsage.HENKAN,
            HidUsage.MUHENKAN,
            HidUsage.KANA,
            HidUsage.EISU,
            HidUsage.ZENKAKU_HANKAKU
        )
        for (usage in jisUsages) {
            assertTrue("JIS usage 0x${usage.toString(16)} must be <= 0xE7", usage <= 0xE7)
            val report = HidKeyStroke(hidUsage = usage).toDownReport()
            assertEquals(8, report.size)
            assertEquals(usage, report[2].toInt() and 0xFF)
        }
    }

    private data class ParsedDescriptorSummary(
        val hasReportId: Boolean,
        val totalInputBits: Int,
        val totalOutputBits: Int,
        val hasLogicalMaxE7: Boolean,
        val hasUsageMaxE7: Boolean,
        val bytesConsumed: Int,
        val collectionDepth: Int,
        val unknownMainTagZeroCount: Int
    )

    private fun parseDescriptor(desc: ByteArray): ParsedDescriptorSummary {
        var i = 0
        var reportSize = 0
        var reportCount = 0
        var inputBits = 0
        var outputBits = 0
        var hasReportId = false
        var hasLogicalMaxE7 = false
        var hasUsageMaxE7 = false
        var collectionDepth = 0
        var unknownMainTagZeroCount = 0

        while (i < desc.size) {
            val prefix = desc[i].toInt() and 0xFF
            val sizeCode = prefix and 0x03
            val dataLen = if (sizeCode == 3) 4 else sizeCode
            assertTrue(
                "Item at offset $i declares $dataLen data bytes past descriptor end (${desc.size})",
                i + 1 + dataLen <= desc.size
            )
            val itemType = (prefix ushr 2) and 0x03
            val itemTag = (prefix ushr 4) and 0x0F
            if (itemType == 0 && itemTag == 0) {
                unknownMainTagZeroCount++
            }
            val tagAndType = prefix and 0xFC
            val value = when (dataLen) {
                0 -> 0
                1 -> desc[i + 1].toInt() and 0xFF
                2 -> (desc[i + 1].toInt() and 0xFF) or ((desc[i + 2].toInt() and 0xFF) shl 8)
                else -> 0
            }

            when (tagAndType) {
                0xA0 -> collectionDepth++
                0xC0 -> collectionDepth--
                0x84 -> hasReportId = true
                0x74 -> reportSize = value
                0x94 -> reportCount = value
                0x24 -> if (value == 0xE7) hasLogicalMaxE7 = true
                0x28 -> if (value == 0xE7 && dataLen == 2) hasUsageMaxE7 = true
                0x80 -> inputBits += reportSize * reportCount
                0x90 -> outputBits += reportSize * reportCount
            }
            i += 1 + dataLen
        }

        return ParsedDescriptorSummary(
            hasReportId = hasReportId,
            totalInputBits = inputBits,
            totalOutputBits = outputBits,
            hasLogicalMaxE7 = hasLogicalMaxE7,
            hasUsageMaxE7 = hasUsageMaxE7,
            bytesConsumed = i,
            collectionDepth = collectionDepth,
            unknownMainTagZeroCount = unknownMainTagZeroCount
        )
    }
}

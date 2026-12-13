package com.kobodeck.btkeyboard.hid

import android.bluetooth.BluetoothGattCharacteristic
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.UUID

class BleHidGattProfileTest {

    @Test
    fun hogpStandardUuidsMatchBluetoothSigAssignedNumbers() {
        assertEquals(UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_DEVICE_INFO_SERVICE)
        assertEquals(UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_BATTERY_SERVICE)
        assertEquals(UUID.fromString("00001812-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_HID_SERVICE)

        assertEquals(UUID.fromString("00002a4a-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_HID_INFO)
        assertEquals(UUID.fromString("00002a4b-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_REPORT_MAP)
        assertEquals(UUID.fromString("00002a4c-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_HID_CONTROL_POINT)
        assertEquals(UUID.fromString("00002a4d-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_REPORT)
        assertEquals(UUID.fromString("00002a4e-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_PROTOCOL_MODE)
        assertEquals(UUID.fromString("00002a22-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_BOOT_KEYBOARD_INPUT_REPORT)
        assertEquals(UUID.fromString("00002a32-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_BOOT_KEYBOARD_OUTPUT_REPORT)
        assertEquals(UUID.fromString("00002a50-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_PNP_ID)

        assertEquals(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_CCCD)
        assertEquals(UUID.fromString("00002908-0000-1000-8000-00805f9b34fb"), BleHidGattProfile.UUID_REPORT_REFERENCE)
    }

    @Test
    fun hidInfoPnpIdAndReportReferencesHaveValidLengthsAndValues() {
        assertEquals(4, BleHidGattProfile.HID_INFO_BYTES.size)
        assertArrayEquals(byteArrayOf(0x11, 0x01, 0x00, 0x02), BleHidGattProfile.HID_INFO_BYTES)

        assertEquals(7, BleHidGattProfile.PNP_ID_BYTES.size)
        assertEquals(0x02.toByte(), BleHidGattProfile.PNP_ID_BYTES[0]) // USB Implementers Forum

        // BLE Report Map omits Report ID (0x85), so 0x2908 uses Report ID 0x00
        assertArrayEquals(
            byteArrayOf(0x00, 0x01),
            BleHidGattProfile.REPORT_REF_INPUT_BYTES
        )
        assertArrayEquals(
            byteArrayOf(0x00, 0x02),
            BleHidGattProfile.REPORT_REF_OUTPUT_BYTES
        )
    }

    @Test
    fun sliceForOffsetReassemblesFullBleReportMapAndClampsAtOrBeyondLength() {
        val desc = HidKeyboardDescriptor.BLE_KEYBOARD_REPORT_DESCRIPTOR
        for (maxAttChunk in listOf(20, 22)) {
            val reassembled = ByteArrayOutputStream()
            var offset = 0

            while (offset < desc.size) {
                val sliced = BleHidGattProfile.sliceForOffset(desc, offset)!!
                assertEquals(desc.size - offset, sliced.size)
                val packetLen = minOf(sliced.size, maxAttChunk)
                reassembled.write(sliced, 0, packetLen)
                offset += packetLen
            }

            assertArrayEquals(desc, reassembled.toByteArray())
        }

        // Clamps cleanly at or beyond length to ByteArray(0) without zero-padding
        assertArrayEquals(ByteArray(0), BleHidGattProfile.sliceForOffset(desc, desc.size))
        assertArrayEquals(ByteArray(0), BleHidGattProfile.sliceForOffset(desc, desc.size + 1))
        assertArrayEquals(ByteArray(0), BleHidGattProfile.sliceForOffset(desc, desc.size + 22))

        // Negative offsets remain invalid
        assertNull(BleHidGattProfile.sliceForOffset(desc, -1))
    }

    @Test
    fun computeReportMapBytesReadTracksBlobProgressMonotonically() {
        val total = HidKeyboardDescriptor.BLE_KEYBOARD_REPORT_DESCRIPTOR.size // 65 bytes
        // Default ATT MTU 23 -> 22 bytes per read
        val r1 = BleHidGattProfile.computeReportMapBytesRead(0, 0, total, mtu = 23)
        assertEquals(22, r1)
        val r2 = BleHidGattProfile.computeReportMapBytesRead(r1, 22, total, mtu = 23)
        assertEquals(44, r2)
        val r3 = BleHidGattProfile.computeReportMapBytesRead(r2, 44, total, mtu = 23)
        assertEquals(total, r3)

        // Probing EOF (offset == total) also locks progress at total
        assertEquals(total, BleHidGattProfile.computeReportMapBytesRead(44, total, total, mtu = 23))

        // Large negotiated MTU completes in a single read
        assertEquals(total, BleHidGattProfile.computeReportMapBytesRead(0, 0, total, mtu = 185))
    }

    @Test
    fun resolveNotificationRolesRoutesBootFallbackAndDualSubscriptionQueue() {
        // Boot Protocol Mode (0x00) always routes to Boot Keyboard Input Report (0x2A22)
        assertEquals(
            listOf(BleHidCharacteristicRole.BOOT_INPUT_REPORT),
            BleHidGattProfile.resolveNotificationRoles(
                protocolMode = BleHidGattProfile.PROTOCOL_MODE_BOOT,
                subscribedReport = true,
                subscribedBoot = true
            )
        )

        // Only 0x2A22 subscribed routes to 0x2A22 even if 0x2A4E stayed default 0x01
        assertEquals(
            listOf(BleHidCharacteristicRole.BOOT_INPUT_REPORT),
            BleHidGattProfile.resolveNotificationRoles(
                protocolMode = BleHidGattProfile.PROTOCOL_MODE_REPORT,
                subscribedReport = false,
                subscribedBoot = true
            )
        )

        // Only 0x2A4D subscribed routes to 0x2A4D
        assertEquals(
            listOf(BleHidCharacteristicRole.INPUT_REPORT),
            BleHidGattProfile.resolveNotificationRoles(
                protocolMode = BleHidGattProfile.PROTOCOL_MODE_REPORT,
                subscribedReport = true,
                subscribedBoot = false
            )
        )

        // Both 0x2A4D and 0x2A22 subscribed in Report Mode queues 0x2A4D then 0x2A22 sequentially
        assertEquals(
            listOf(BleHidCharacteristicRole.INPUT_REPORT, BleHidCharacteristicRole.BOOT_INPUT_REPORT),
            BleHidGattProfile.resolveNotificationRoles(
                protocolMode = BleHidGattProfile.PROTOCOL_MODE_REPORT,
                subscribedReport = true,
                subscribedBoot = true
            )
        )
    }

    @Test
    fun classifyCharacteristicDistinguishesInputAndOutputReportsSharing0x2A4D() {
        val inputProps = BluetoothGattCharacteristic.PROPERTY_READ or
            BluetoothGattCharacteristic.PROPERTY_NOTIFY or
            BluetoothGattCharacteristic.PROPERTY_WRITE
        val outputProps = BluetoothGattCharacteristic.PROPERTY_READ or
            BluetoothGattCharacteristic.PROPERTY_WRITE or
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE

        assertEquals(
            BleHidCharacteristicRole.INPUT_REPORT,
            BleHidGattProfile.classifyCharacteristic(BleHidGattProfile.UUID_REPORT, inputProps)
        )
        assertEquals(
            BleHidCharacteristicRole.OUTPUT_REPORT,
            BleHidGattProfile.classifyCharacteristic(BleHidGattProfile.UUID_REPORT, outputProps)
        )
        assertEquals(
            BleHidCharacteristicRole.BOOT_INPUT_REPORT,
            BleHidGattProfile.classifyCharacteristic(
                BleHidGattProfile.UUID_BOOT_KEYBOARD_INPUT_REPORT,
                BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY
            )
        )
        assertEquals(
            BleHidCharacteristicRole.BOOT_OUTPUT_REPORT,
            BleHidGattProfile.classifyCharacteristic(
                BleHidGattProfile.UUID_BOOT_KEYBOARD_OUTPUT_REPORT,
                outputProps
            )
        )
        assertEquals(
            BleHidCharacteristicRole.BATTERY_LEVEL,
            BleHidGattProfile.classifyCharacteristic(
                BleHidGattProfile.UUID_BATTERY_LEVEL,
                BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY
            )
        )
    }

    @Test
    fun cccdSubscriptionHelperParsesNotifyIndicateAndDisable() {
        assertTrue(BleHidGattProfile.isCccdSubscriptionEnabled(byteArrayOf(0x01, 0x00)))
        assertTrue(BleHidGattProfile.isCccdSubscriptionEnabled(byteArrayOf(0x02, 0x00)))
        assertTrue(BleHidGattProfile.isCccdSubscriptionEnabled(byteArrayOf(0x03, 0x00)))
        assertFalse(BleHidGattProfile.isCccdSubscriptionEnabled(byteArrayOf(0x00, 0x00)))
        assertFalse(BleHidGattProfile.isCccdSubscriptionEnabled(ByteArray(0)))
        assertFalse(BleHidGattProfile.isCccdSubscriptionEnabled(null))
    }

    @Test
    fun serviceRegistrationQueueStrictlyWaitsForOnServiceAddedBeforeNext() {
        val queue = GattServiceRegistrationQueue<UUID> { it }
        val ordered = listOf(
            BleHidGattProfile.UUID_DEVICE_INFO_SERVICE,
            BleHidGattProfile.UUID_BATTERY_SERVICE,
            BleHidGattProfile.UUID_HID_SERVICE
        )

        val first = queue.resetAndPollFirst(ordered)
        assertEquals(BleHidGattProfile.UUID_DEVICE_INFO_SERVICE, first)
        assertTrue(queue.isInFlight)
        assertFalse(queue.isComplete)

        // Attempting to poll another service before onServiceAdded must return null
        assertNull(queue.pollNextIfIdle())

        // Wrong UUID callback must be ignored
        assertNull(queue.onServiceAdded(true, 0, BleHidGattProfile.UUID_HID_SERVICE))
        assertEquals(BleHidGattProfile.UUID_DEVICE_INFO_SERVICE, queue.currentInFlightUuid)

        // Completing 0x180A yields 0x180F
        val second = queue.onServiceAdded(true, 0, BleHidGattProfile.UUID_DEVICE_INFO_SERVICE)
        assertEquals(BleHidGattProfile.UUID_BATTERY_SERVICE, second)
        assertFalse(queue.isComplete)

        // Completing 0x180F yields 0x1812
        val third = queue.onServiceAdded(true, 0, BleHidGattProfile.UUID_BATTERY_SERVICE)
        assertEquals(BleHidGattProfile.UUID_HID_SERVICE, third)
        assertFalse(queue.isComplete)

        // Completing 0x1812 finishes registration with all 3 UUIDs recorded
        assertNull(queue.onServiceAdded(true, 0, BleHidGattProfile.UUID_HID_SERVICE))
        assertTrue(queue.isComplete)
        assertEquals(ordered.toSet(), queue.completedUuids)
    }

    @Test
    fun serviceRegistrationQueueStopsImmediatelyOnFailure() {
        val queue = GattServiceRegistrationQueue<UUID> { it }
        val first = queue.resetAndPollFirst(
            listOf(
                BleHidGattProfile.UUID_DEVICE_INFO_SERVICE,
                BleHidGattProfile.UUID_HID_SERVICE
            )
        )
        assertEquals(BleHidGattProfile.UUID_DEVICE_INFO_SERVICE, first)

        assertNull(queue.onServiceAdded(false, 133, BleHidGattProfile.UUID_DEVICE_INFO_SERVICE))
        assertTrue(queue.hasFailed)
        assertFalse(queue.isComplete)
        assertNull(queue.pollNextIfIdle())
    }
}

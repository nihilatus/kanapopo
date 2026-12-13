package com.kobodeck.btkeyboard.hid

import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque
import java.util.UUID

/**
 * Logical role of a characteristic inside our HOGP GATT database.
 * Distinguishes Input Report vs Output Report even though both share UUID 0x2A4D,
 * without relying on pre-registration object identity or `instanceId == 0`.
 */
enum class BleHidCharacteristicRole {
    INPUT_REPORT,
    OUTPUT_REPORT,
    BOOT_INPUT_REPORT,
    BOOT_OUTPUT_REPORT,
    BATTERY_LEVEL,
    OTHER
}

/**
 * Strictly sequential state machine for registering `BluetoothGattService` items on Android.
 *
 * Android's `BluetoothGattServer.addService()` is asynchronous and only allows a single pending
 * service at a time; calling `addService()` back-to-back before receiving `onServiceAdded`
 * silently drops later services (especially HID Service `0x1812`).
 */
class GattServiceRegistrationQueue<T>(
    private val uuidExtractor: (T) -> UUID
) {
    private val queue = ArrayDeque<T>()
    private var inFlight: T? = null
    private val registeredUuids = LinkedHashSet<UUID>()
    private var failedStatus: Int? = null
    private var failedUuid: UUID? = null

    val isInFlight: Boolean
        get() = inFlight != null

    val currentInFlightUuid: UUID?
        get() = inFlight?.let(uuidExtractor)

    val completedUuids: Set<UUID>
        get() = registeredUuids.toSet()

    val isComplete: Boolean
        get() = failedStatus == null && inFlight == null && queue.isEmpty() && registeredUuids.isNotEmpty()

    val hasFailed: Boolean
        get() = failedStatus != null

    /**
     * Resets the queue with [services] and returns the first service to pass to `addService()`.
     */
    fun resetAndPollFirst(services: List<T>): T? {
        queue.clear()
        registeredUuids.clear()
        inFlight = null
        failedStatus = null
        failedUuid = null
        queue.addAll(services)
        return pollNextIfIdle()
    }

    /**
     * Returns the next service ONLY when no service is currently in flight.
     */
    fun pollNextIfIdle(): T? {
        if (failedStatus != null || inFlight != null) return null
        val next = queue.pollFirst() ?: return null
        inFlight = next
        return next
    }

    /**
     * Records an `onServiceAdded` completion and returns the next service to register,
     * or `null` when all services have been added (or if [success] is false).
     */
    fun onServiceAdded(success: Boolean, status: Int, serviceUuid: UUID?): T? {
        val expectedUuid = inFlight?.let(uuidExtractor)
        // Ignore unexpected duplicate callbacks if nothing was in flight
        if (expectedUuid == null) return null
        if (serviceUuid != null && serviceUuid != expectedUuid) {
            return null
        }
        inFlight = null
        if (!success) {
            failedStatus = status
            failedUuid = serviceUuid ?: expectedUuid
            queue.clear()
            return null
        }
        registeredUuids.add(expectedUuid)
        return pollNextIfIdle()
    }

    fun markDispatchFailed(serviceUuid: UUID) {
        inFlight = null
        failedStatus = -1
        failedUuid = serviceUuid
        queue.clear()
    }

    fun clear() {
        queue.clear()
        registeredUuids.clear()
        inFlight = null
        failedStatus = null
        failedUuid = null
    }
}

/**
 * Bluetooth SIG HID over GATT Profile (HOGP) v1.0 service, characteristic, and descriptor
 * definitions for emulating a JIS 109A BLE keyboard.
 */
object BleHidGattProfile {

    private fun uuid16(assignedNumber: Int): UUID {
        val hex = assignedNumber.toString(16).padStart(4, '0')
        return UUID.fromString("0000$hex-0000-1000-8000-00805f9b34fb")
    }

    // Standard Primary Services
    val UUID_DEVICE_INFO_SERVICE: UUID = uuid16(0x180A)
    val UUID_BATTERY_SERVICE: UUID = uuid16(0x180F)
    val UUID_HID_SERVICE: UUID = uuid16(0x1812)

    // Device Information Service Characteristics
    val UUID_MANUFACTURER_NAME: UUID = uuid16(0x2A29)
    val UUID_MODEL_NUMBER: UUID = uuid16(0x2A24)
    val UUID_SERIAL_NUMBER: UUID = uuid16(0x2A25)
    val UUID_PNP_ID: UUID = uuid16(0x2A50)

    // Battery Service Characteristic
    val UUID_BATTERY_LEVEL: UUID = uuid16(0x2A19)

    // HID Service Characteristics
    val UUID_HID_INFO: UUID = uuid16(0x2A4A)
    val UUID_REPORT_MAP: UUID = uuid16(0x2A4B)
    val UUID_HID_CONTROL_POINT: UUID = uuid16(0x2A4C)
    val UUID_REPORT: UUID = uuid16(0x2A4D)
    val UUID_PROTOCOL_MODE: UUID = uuid16(0x2A4E)
    val UUID_BOOT_KEYBOARD_INPUT_REPORT: UUID = uuid16(0x2A22)
    val UUID_BOOT_KEYBOARD_OUTPUT_REPORT: UUID = uuid16(0x2A32)

    // Standard GATT Descriptors
    val UUID_CCCD: UUID = uuid16(0x2902)
    val UUID_REPORT_REFERENCE: UUID = uuid16(0x2908)

    // Protocol Mode constants
    const val PROTOCOL_MODE_BOOT: Byte = 0x00
    const val PROTOCOL_MODE_REPORT: Byte = 0x01

    // HID Control Point commands
    const val CONTROL_POINT_SUSPEND: Byte = 0x00
    const val CONTROL_POINT_EXIT_SUSPEND: Byte = 0x01

    // Static characteristic values
    val MANUFACTURER_NAME_BYTES: ByteArray = "KoboDeck".toByteArray(StandardCharsets.UTF_8)
    val MODEL_NUMBER_BYTES: ByteArray = "JIS 109A BLE KB".toByteArray(StandardCharsets.UTF_8)
    val SERIAL_NUMBER_BYTES: ByteArray = "KD-BLE-109A".toByteArray(StandardCharsets.UTF_8)

    /**
     * PnP ID (0x2A50):
     * - Byte 0: Vendor ID Source = 0x02 (USB Implementers Forum)
     * - Bytes 1..2: Vendor ID (LE) = 0x1D6B (Linux Foundation)
     * - Bytes 3..4: Product ID (LE) = 0x0101
     * - Bytes 5..6: Product Version (LE) = 0x0100 (1.0.0)
     * BlueZ hog.c and Windows HidBthLE read this to populate HID device metadata.
     */
    val PNP_ID_BYTES: ByteArray = byteArrayOf(
        0x02,
        0x6B, 0x1D,
        0x01, 0x01,
        0x00, 0x01
    )

    /**
     * HID Information (0x2A4A):
     * - Bytes 0..1: bcdHID = 0x0111 (USB HID Spec v1.11, little-endian)
     * - Byte 2: bCountryCode = 0x00 (Not Localized; full JIS mapping comes from Report Map)
     * - Byte 3: Flags = 0x02 (Bit 1: NormallyConnectable = 1)
     */
    val HID_INFO_BYTES: ByteArray = byteArrayOf(
        0x11, 0x01,
        0x00,
        0x02
    )

    /**
     * Report Reference (0x2908) for Report ID 0 (omitted in BLE Report Map), Type 1 (Input Report).
     */
    val REPORT_REF_INPUT_BYTES: ByteArray = byteArrayOf(
        HidKeyboardDescriptor.BLE_REPORT_ID_NONE.toByte(),
        0x01
    )

    /**
     * Report Reference (0x2908) for Report ID 0 (omitted in BLE Report Map), Type 2 (Output Report / LEDs).
     */
    val REPORT_REF_OUTPUT_BYTES: ByteArray = byteArrayOf(
        HidKeyboardDescriptor.BLE_REPORT_ID_NONE.toByte(),
        0x02
    )

    val CCCD_DISABLED: ByteArray = byteArrayOf(0x00, 0x00)
    val CCCD_NOTIFY_ENABLED: ByteArray = byteArrayOf(0x01, 0x00)

    /**
     * Classifies a GATT characteristic by its UUID and properties so Input Report (`0x2A4D` with
     * `PROPERTY_NOTIFY`) and Output Report (`0x2A4D` without `PROPERTY_NOTIFY`) are ALWAYS
     * distinguished reliably — even across Binder-parceled instances from `BluetoothGattServer`.
     */
    fun classifyCharacteristic(uuid: UUID, properties: Int): BleHidCharacteristicRole = when (uuid) {
        UUID_REPORT -> if ((properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
            BleHidCharacteristicRole.INPUT_REPORT
        } else {
            BleHidCharacteristicRole.OUTPUT_REPORT
        }
        UUID_BOOT_KEYBOARD_INPUT_REPORT -> BleHidCharacteristicRole.BOOT_INPUT_REPORT
        UUID_BOOT_KEYBOARD_OUTPUT_REPORT -> BleHidCharacteristicRole.BOOT_OUTPUT_REPORT
        UUID_BATTERY_LEVEL -> BleHidCharacteristicRole.BATTERY_LEVEL
        else -> BleHidCharacteristicRole.OTHER
    }

    fun classifyCharacteristic(characteristic: BluetoothGattCharacteristic): BleHidCharacteristicRole =
        classifyCharacteristic(characteristic.uuid, characteristic.properties)

    /**
     * Returns true when a CCCD (`0x2902`) write enables Notification (bit 0) or Indication (bit 1).
     */
    fun isCccdSubscriptionEnabled(value: ByteArray?): Boolean =
        value != null && value.isNotEmpty() && (value[0].toInt() and 0x03) != 0

    /**
     * Slices [data] starting from [offset] for GATT Read / Read Blob requests (e.g. Report Map).
     * - When `offset < 0`: returns `null` so the GATT server replies with
     *   `BluetoothGatt.GATT_INVALID_OFFSET`.
     * - When `offset >= data.size`: returns `ByteArray(0)` (empty slice, never zero-padded) so
     *   `onCharacteristicReadRequest` / `onDescriptorReadRequest` terminate Read Blob cleanly.
     * - When `0 <= offset < data.size`: returns `data.copyOfRange(offset, data.size)`.
     */
    fun sliceForOffset(data: ByteArray, offset: Int): ByteArray? {
        if (offset < 0) return null
        if (offset >= data.size) return ByteArray(0)
        return data.copyOfRange(offset, data.size)
    }

    /**
     * Computes monotonic Report Map (`0x2A4B`) read progress in bytes based on the incoming
     * GATT Read / Read Blob [offset] and active connection [mtu] (default ATT MTU = 23 -> 22-byte chunk).
     */
    fun computeReportMapBytesRead(
        previousBytesRead: Int,
        offset: Int,
        totalBytes: Int,
        mtu: Int = 23
    ): Int {
        if (totalBytes <= 0) return 0
        if (offset < 0) return previousBytesRead.coerceIn(0, totalBytes)
        if (offset >= totalBytes) return totalBytes
        val maxAttPayload = (mtu - 1).coerceAtLeast(1)
        val servedEnd = (offset + maxAttPayload).coerceAtMost(totalBytes)
        return maxOf(previousBytesRead, servedEnd).coerceIn(0, totalBytes)
    }

    /**
     * Determines the ordered notification target characteristic roles for a keystroke report:
     * - Boot Protocol Mode (`0x00`), or only `0x2A22` subscribed -> `[BOOT_INPUT_REPORT]`
     * - Both `0x2A4D` and `0x2A22` subscribed in Report Mode (`0x01`) -> `[INPUT_REPORT, BOOT_INPUT_REPORT]`
     *   (delivered sequentially via `onNotificationSent` queue to avoid Android packet drops)
     * - Otherwise -> `[INPUT_REPORT]`
     */
    fun resolveNotificationRoles(
        protocolMode: Byte,
        subscribedReport: Boolean,
        subscribedBoot: Boolean
    ): List<BleHidCharacteristicRole> = when {
        protocolMode == PROTOCOL_MODE_BOOT -> listOf(BleHidCharacteristicRole.BOOT_INPUT_REPORT)
        subscribedReport && subscribedBoot -> listOf(
            BleHidCharacteristicRole.INPUT_REPORT,
            BleHidCharacteristicRole.BOOT_INPUT_REPORT
        )
        subscribedBoot && !subscribedReport -> listOf(BleHidCharacteristicRole.BOOT_INPUT_REPORT)
        else -> listOf(BleHidCharacteristicRole.INPUT_REPORT)
    }

    /**
     * Builds the complete set of HOGP GATT services (Device Information, Battery, HID)
     * ready to be added strictly sequentially via `onServiceAdded` to a `BluetoothGattServer`.
     */
    fun buildServices(): BleHidServiceBundle {
        // 1. Device Information Service (0x180A)
        val deviceInfoService = BluetoothGattService(
            UUID_DEVICE_INFO_SERVICE,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )
        val manufacturerChar = BluetoothGattCharacteristic(
            UUID_MANUFACTURER_NAME,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        val modelChar = BluetoothGattCharacteristic(
            UUID_MODEL_NUMBER,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        val serialChar = BluetoothGattCharacteristic(
            UUID_SERIAL_NUMBER,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        val pnpIdChar = BluetoothGattCharacteristic(
            UUID_PNP_ID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        deviceInfoService.addCharacteristic(manufacturerChar)
        deviceInfoService.addCharacteristic(modelChar)
        deviceInfoService.addCharacteristic(serialChar)
        deviceInfoService.addCharacteristic(pnpIdChar)

        // 2. Battery Service (0x180F)
        val batteryService = BluetoothGattService(
            UUID_BATTERY_SERVICE,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )
        val batteryLevelChar = BluetoothGattCharacteristic(
            UUID_BATTERY_LEVEL,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        val batteryCccd = BluetoothGattDescriptor(
            UUID_CCCD,
            BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
        )
        batteryLevelChar.addDescriptor(batteryCccd)
        batteryService.addCharacteristic(batteryLevelChar)

        // 3. Human Interface Device Service (0x1812)
        // HOGP v1.0 mandates LE Security Mode 1 Level 2 (encrypted link without MITM),
        // which prompts the connecting host (Windows/macOS/Linux/Kobo) to pair & encrypt cleanly.
        val hidService = BluetoothGattService(
            UUID_HID_SERVICE,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )

        val hidInfoChar = BluetoothGattCharacteristic(
            UUID_HID_INFO,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
        )

        val reportMapChar = BluetoothGattCharacteristic(
            UUID_REPORT_MAP,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
        )

        val protocolModeChar = BluetoothGattCharacteristic(
            UUID_PROTOCOL_MODE,
            BluetoothGattCharacteristic.PROPERTY_READ or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE or
                BluetoothGattCharacteristic.PROPERTY_WRITE,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED or
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        )

        val controlPointChar = BluetoothGattCharacteristic(
            UUID_HID_CONTROL_POINT,
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE or
                BluetoothGattCharacteristic.PROPERTY_WRITE,
            BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        )

        // Input Report (0x2A4D, Report Reference [0x00, 0x01] = Input, no Report ID in payload)
        val inputReportChar = BluetoothGattCharacteristic(
            UUID_REPORT,
            BluetoothGattCharacteristic.PROPERTY_READ or
                BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                BluetoothGattCharacteristic.PROPERTY_WRITE,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED or
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        )
        val inputReportCccd = BluetoothGattDescriptor(
            UUID_CCCD,
            BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or
                BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED
        )
        val inputReportRef = BluetoothGattDescriptor(
            UUID_REPORT_REFERENCE,
            BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED
        )
        inputReportChar.addDescriptor(inputReportCccd)
        inputReportChar.addDescriptor(inputReportRef)

        // Output Report (0x2A4D, Report Reference [0x00, 0x02] = Output / Keyboard LEDs)
        val outputReportChar = BluetoothGattCharacteristic(
            UUID_REPORT,
            BluetoothGattCharacteristic.PROPERTY_READ or
                BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED or
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        )
        val outputReportRef = BluetoothGattDescriptor(
            UUID_REPORT_REFERENCE,
            BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED
        )
        outputReportChar.addDescriptor(outputReportRef)

        // Boot Keyboard Input Report (0x2A22) — fallback for embedded stacks (e.g. Kobo MTK Bluedroid)
        val bootInputReportChar = BluetoothGattCharacteristic(
            UUID_BOOT_KEYBOARD_INPUT_REPORT,
            BluetoothGattCharacteristic.PROPERTY_READ or
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
        )
        val bootInputReportCccd = BluetoothGattDescriptor(
            UUID_CCCD,
            BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or
                BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED
        )
        bootInputReportChar.addDescriptor(bootInputReportCccd)

        // Boot Keyboard Output Report (0x2A32)
        val bootOutputReportChar = BluetoothGattCharacteristic(
            UUID_BOOT_KEYBOARD_OUTPUT_REPORT,
            BluetoothGattCharacteristic.PROPERTY_READ or
                BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED or
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        )

        hidService.addCharacteristic(hidInfoChar)
        hidService.addCharacteristic(reportMapChar)
        hidService.addCharacteristic(protocolModeChar)
        hidService.addCharacteristic(controlPointChar)
        hidService.addCharacteristic(inputReportChar)
        hidService.addCharacteristic(outputReportChar)
        hidService.addCharacteristic(bootInputReportChar)
        hidService.addCharacteristic(bootOutputReportChar)

        return BleHidServiceBundle(
            deviceInfoService = deviceInfoService,
            batteryService = batteryService,
            hidService = hidService
        )
    }
}

data class BleHidServiceBundle(
    val deviceInfoService: BluetoothGattService,
    val batteryService: BluetoothGattService,
    val hidService: BluetoothGattService
) {
    fun orderedServices(): List<BluetoothGattService> = listOf(
        deviceInfoService,
        batteryService,
        hidService
    )
}

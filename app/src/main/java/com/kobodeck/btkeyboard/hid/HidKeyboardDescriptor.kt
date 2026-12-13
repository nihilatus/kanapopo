package com.kobodeck.btkeyboard.hid

/**
 * USB HID Keyboard Report Descriptor for BLE HOGP (`0x2A4B`) covering `0x00..0xE7`.
 *
 * Omits `0x85` (Report ID) for maximum compatibility with BLE HOGP hosts (including
 * Kobo Linux `uhid` / MTK Bluedroid), paired with `0x2908` Report Reference `[0x00, 0x01]`
 * (Input) and `[0x00, 0x02]` (Output).
 *
 * Aligns strictly to 8-bit boundaries (Input = 64 bits / 8 bytes; Output = 5 LED bits +
 * 3 padding bits = 8 bits) and declares 16-bit unsigned `Logical Maximum (0xE7)` and
 * `Usage Maximum (0xE7)` so standard A-Z and JIS dedicated keys (`0x87..0x94`) pass
 * cleanly through Linux `hid-input`.
 */
object HidKeyboardDescriptor {
    const val BLE_REPORT_ID_NONE: Int = 0
    const val INPUT_REPORT_LENGTH: Int = 8

    /**
     * BLE HOGP Report Map (`0x2A4B`) without `0x85` (Report ID).
     * Total length: 65 bytes. Input: 64 bits (8 bytes). Output: 8 bits (1 byte).
     */
    val BLE_KEYBOARD_REPORT_DESCRIPTOR: ByteArray = byteArrayOf(
        0x05.toByte(), 0x01.toByte(),       // Usage Page (Generic Desktop Ctrls)
        0x09.toByte(), 0x06.toByte(),       // Usage (Keyboard)
        0xA1.toByte(), 0x01.toByte(),       // Collection (Application)

        // Modifier byte (8 bits: LCtrl, LShift, LAlt, LGui, RCtrl, RShift, RAlt, RGui)
        0x05.toByte(), 0x07.toByte(),       //   Usage Page (Kbrd/Keypad)
        0x19.toByte(), 0xE0.toByte(),       //   Usage Minimum (0xE0)
        0x29.toByte(), 0xE7.toByte(),       //   Usage Maximum (0xE7)
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x25.toByte(), 0x01.toByte(),       //   Logical Maximum (1)
        0x75.toByte(), 0x01.toByte(),       //   Report Size (1)
        0x95.toByte(), 0x08.toByte(),       //   Report Count (8)
        0x81.toByte(), 0x02.toByte(),       //   Input (Data,Var,Abs)

        // Reserved OEM byte (8 bits Constant Padding)
        0x95.toByte(), 0x01.toByte(),       //   Report Count (1)
        0x75.toByte(), 0x08.toByte(),       //   Report Size (8)
        0x81.toByte(), 0x03.toByte(),       //   Input (Const,Var,Abs)

        // LED output report (5 LED bits + 3 Constant Padding bits = 8 bits)
        0x95.toByte(), 0x05.toByte(),       //   Report Count (5)
        0x75.toByte(), 0x01.toByte(),       //   Report Size (1)
        0x05.toByte(), 0x08.toByte(),       //   Usage Page (LEDs)
        0x19.toByte(), 0x01.toByte(),       //   Usage Minimum (Num Lock)
        0x29.toByte(), 0x05.toByte(),       //   Usage Maximum (Kana)
        0x91.toByte(), 0x02.toByte(),       //   Output (Data,Var,Abs)
        0x95.toByte(), 0x01.toByte(),       //   Report Count (1)
        0x75.toByte(), 0x03.toByte(),       //   Report Size (3)
        0x91.toByte(), 0x03.toByte(),       //   Output (Const,Var,Abs)

        // 6-key rollover array (48 bits) covering 0x00..0xE7 (incl. A-Z & JIS 0x87..0x94)
        0x95.toByte(), 0x06.toByte(),       //   Report Count (6)
        0x75.toByte(), 0x08.toByte(),       //   Report Size (8)
        0x15.toByte(), 0x00.toByte(),       //   Logical Minimum (0)
        0x26.toByte(), 0xE7.toByte(), 0x00.toByte(), // Logical Maximum (0xE7 / 231)
        0x05.toByte(), 0x07.toByte(),       //   Usage Page (Kbrd/Keypad)
        0x19.toByte(), 0x00.toByte(),       //   Usage Minimum (0x00)
        0x2A.toByte(), 0xE7.toByte(), 0x00.toByte(), // Usage Maximum (0xE7 / 231)
        0x81.toByte(), 0x00.toByte(),       //   Input (Data,Array,Abs)

        0xC0.toByte()                       // End Collection
    )

    val EMPTY_INPUT_REPORT: ByteArray = ByteArray(INPUT_REPORT_LENGTH)

    fun buildKeyReport(
        hidUsage: Int,
        shift: Boolean = false,
        ctrl: Boolean = false,
        alt: Boolean = false,
        gui: Boolean = false,
        rightCtrl: Boolean = false
    ): ByteArray {
        var mods = 0
        if (ctrl) mods = mods or HidModifiers.LEFT_CTRL
        if (shift) mods = mods or HidModifiers.LEFT_SHIFT
        if (alt) mods = mods or HidModifiers.LEFT_ALT
        if (gui) mods = mods or HidModifiers.LEFT_GUI
        if (rightCtrl) mods = mods or HidModifiers.RIGHT_CTRL
        return byteArrayOf(
            mods.toByte(),
            0x00,
            (hidUsage and 0xFF).toByte(),
            0x00,
            0x00,
            0x00,
            0x00,
            0x00
        )
    }
}

object HidModifiers {
    const val LEFT_CTRL = 0x01
    const val LEFT_SHIFT = 0x02
    const val LEFT_ALT = 0x04
    const val LEFT_GUI = 0x08
    const val RIGHT_CTRL = 0x10
    const val RIGHT_SHIFT = 0x20
    const val RIGHT_ALT = 0x40
    const val RIGHT_GUI = 0x80
}

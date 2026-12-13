package com.kobodeck.btkeyboard.hid

/**
 * USB HID Usage Page 0x07 (Keyboard/Keypad) usage IDs mapped for Japanese JIS 109A
 * keyboards and verified 1:1 against Linux `hid-input.c` and KoboDeck `input.rs`.
 */
object HidUsage {
    const val NONE = 0x00

    // Letters A..Z
    const val A = 0x04
    const val B = 0x05
    const val C = 0x06
    const val D = 0x07
    const val E = 0x08
    const val F = 0x09
    const val G = 0x0A
    const val H = 0x0B
    const val I = 0x0C
    const val J = 0x0D
    const val K = 0x0E
    const val L = 0x0F
    const val M = 0x10
    const val N = 0x11
    const val O = 0x12
    const val P = 0x13
    const val Q = 0x14
    const val R = 0x15
    const val S = 0x16
    const val T = 0x17
    const val U = 0x18
    const val V = 0x19
    const val W = 0x1A
    const val X = 0x1B
    const val Y = 0x1C
    const val Z = 0x1D

    // Number row 1..0
    const val NUM_1 = 0x1E
    const val NUM_2 = 0x1F
    const val NUM_3 = 0x20
    const val NUM_4 = 0x21
    const val NUM_5 = 0x22
    const val NUM_6 = 0x23
    const val NUM_7 = 0x24
    const val NUM_8 = 0x25
    const val NUM_9 = 0x26
    const val NUM_0 = 0x27

    // Control & whitespace
    const val ENTER = 0x28
    const val ESCAPE = 0x29
    const val BACKSPACE = 0x2A
    const val TAB = 0x2B
    const val SPACE = 0x2C

    // JIS punctuation keys (physical positions)
    const val MINUS = 0x2D          // JIS: - =  | US: - _ (Linux KEY_MINUS=12)
    const val CARET = 0x2E          // JIS: ^ ~  | US: = + (Linux KEY_EQUAL=13)
    const val AT = 0x2F             // JIS: @ `  | US: [ { (Linux KEY_LEFTBRACE=26)
    const val LEFT_BRACKET = 0x30   // JIS: [ {  | US: ] } (Linux KEY_RIGHTBRACE=27)
    const val BACKSLASH = 0x31      // US ANSI: \ | (Linux KEY_BACKSLASH=43)
    const val RIGHT_BRACKET = 0x32  // JIS: ] }  (Non-US # ~, Linux KEY_BACKSLASH=43)
    const val SEMICOLON = 0x33      // JIS: ; +  | US: ; : (Linux KEY_SEMICOLON=39)
    const val COLON = 0x34          // JIS: : *  | US: ' " (Linux KEY_APOSTROPHE=40)
    const val GRAVE_ACCENT = 0x35   // US ANSI: ` ~ (Linux KEY_GRAVE=41)
    const val COMMA = 0x36          // JIS/US: , < (Linux KEY_COMMA=51)
    const val PERIOD = 0x37         // JIS/US: . > (Linux KEY_DOT=52)
    const val SLASH = 0x38          // JIS/US: / ? (Linux KEY_SLASH=53)

    // Semantic US ANSI aliases for clarity
    const val EQUAL = CARET
    const val US_LEFT_BRACKET = AT
    const val US_RIGHT_BRACKET = LEFT_BRACKET
    const val APOSTROPHE = COLON

    // Function row F6..F10
    const val F6 = 0x3F
    const val F7 = 0x40
    const val F8 = 0x41
    const val F9 = 0x42
    const val F10 = 0x43

    // Navigation & editing
    const val HOME = 0x4A
    const val PAGE_UP = 0x4B
    const val FORWARD_DELETE = 0x4C
    const val END = 0x4D
    const val PAGE_DOWN = 0x4E
    const val ARROW_RIGHT = 0x4F
    const val ARROW_LEFT = 0x50
    const val ARROW_DOWN = 0x51
    const val ARROW_UP = 0x52

    // Japanese JIS dedicated International & LANG usages
    const val RO = 0x87               // International1: \ _ (ろ) (Linux KEY_RO=89)
    const val KATAKANA_HIRAGANA = 0x88 // International2 (Linux KEY_KATAKANAHIRAGANA=93)
    const val YEN = 0x89              // International3: ¥ | (Linux KEY_YEN=124)
    const val HENKAN = 0x8A           // International4: 変換 (Linux KEY_HENKAN=92)
    const val MUHENKAN = 0x8B         // International5: 無変換 (Linux KEY_MUHENKAN=94)
    const val KANA = 0x90             // LANG1: かな (Linux KEY_HANGEUL=122)
    const val EISU = 0x91             // LANG2: 英数 (Linux KEY_HANJA=123)
    const val ZENKAKU_HANKAKU = 0x94  // LANG5: 半/全 (Linux KEY_ZENKAKUHANKAKU=85)
}

/**
 * Represents a single logical keyboard stroke emitted by the virtual JIS keyboard
 * and transmitted as a Bluetooth HID input report.
 */
data class HidKeyStroke(
    val hidUsage: Int,
    val shift: Boolean = false,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val rightCtrl: Boolean = false
) {
    fun toDownReport(): ByteArray =
        HidKeyboardDescriptor.buildKeyReport(
            hidUsage = hidUsage,
            shift = shift,
            ctrl = ctrl,
            alt = alt,
            rightCtrl = rightCtrl
        )
}

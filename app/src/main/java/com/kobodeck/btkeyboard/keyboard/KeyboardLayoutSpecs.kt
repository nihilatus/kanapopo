package com.kobodeck.btkeyboard.keyboard

import com.kobodeck.btkeyboard.hid.HidUsage

/**
 * Supported virtual keyboard layouts selectable from the main control panel.
 */
enum class KeyboardLayoutType(val storageKey: String) {
    JIS("JIS"),
    ZH_US("ZH_US");

    companion object {
        fun fromStorageKey(key: String?): KeyboardLayoutType =
            entries.firstOrNull { it.storageKey == key } ?: JIS
    }
}

/**
 * Declarative key specifications for the supported 6-row 15.0u virtual keyboard layouts:
 * - [JIS_KEY_SPECS]: Japanese JIS (OADG 109A compact 15u) with stepped L-shaped Enter.
 * - [ZH_US_KEY_SPECS]: Traditional Chinese (US ANSI + Taiwan standard Bopomofo) with
 *   empty top utility center, horizontal 2.25u Enter, Ctrl beside A, and stretched bottom Space.
 */
object KeyboardLayoutSpecs {

    const val ENTER_ID = "ENTER"
    const val EXIT_ID = "EXIT"
    const val ESC_ID = "ESC"
    const val SPACE_ID = "SPACE"

    const val JIS_ENTER_ROW2_START_U = 13.35f
    const val JIS_ENTER_ROW2_WIDTH_U = 1.65f
    const val JIS_ENTER_ROW3_START_U = 13.65f
    const val JIS_ENTER_ROW3_WIDTH_U = 1.35f

    fun specsFor(layoutType: KeyboardLayoutType): List<KeySpec> = when (layoutType) {
        KeyboardLayoutType.JIS -> JIS_KEY_SPECS
        KeyboardLayoutType.ZH_US -> ZH_US_KEY_SPECS
    }

    val JIS_KEY_SPECS: List<KeySpec> = buildList {
        var u = 0f
        fun addKey(
            id: String,
            role: KeyRole,
            row: Int,
            w: Float,
            hidUsage: Int = HidUsage.NONE,
            main: String = "",
            shift: String = "",
            sub: String = "",
            jpHint: String = "",
            repeatable: Boolean = false
        ) {
            add(
                KeySpec(
                    id = id,
                    role = role,
                    row = row,
                    startUnit = u,
                    widthUnits = w,
                    hidUsage = hidUsage,
                    mainLabel = main,
                    shiftLabel = shift,
                    staticSubLabel = sub,
                    jpModeHint = jpHint,
                    repeatable = repeatable
                )
            )
            u += w
        }

        // --- Row 0: Slim Function & Utility Row (15.0u) ---
        addKey(ESC_ID, KeyRole.FUNCTION, row = 0, w = 1.4f, hidUsage = HidUsage.ESCAPE, main = "Esc")
        addKey("ZEN_HAN", KeyRole.FUNCTION, row = 0, w = 1.1f, hidUsage = HidUsage.ZENKAKU_HANKAKU, main = "半/全")
        addKey("F6", KeyRole.FUNCTION, row = 0, w = 1.1f, hidUsage = HidUsage.F6, main = "F6", sub = "ひら")
        addKey("F7", KeyRole.FUNCTION, row = 0, w = 1.1f, hidUsage = HidUsage.F7, main = "F7", sub = "カタ")
        addKey("F8", KeyRole.FUNCTION, row = 0, w = 1.1f, hidUsage = HidUsage.F8, main = "F8", sub = "半ｶﾅ")
        addKey("F9", KeyRole.FUNCTION, row = 0, w = 1.1f, hidUsage = HidUsage.F9, main = "F9", sub = "全英")
        addKey("F10", KeyRole.FUNCTION, row = 0, w = 1.1f, hidUsage = HidUsage.F10, main = "F10", sub = "半英")
        addKey("HOME", KeyRole.FUNCTION, row = 0, w = 1.05f, hidUsage = HidUsage.HOME, main = "Home")
        addKey("END", KeyRole.FUNCTION, row = 0, w = 1.05f, hidUsage = HidUsage.END, main = "End")
        addKey("PGUP", KeyRole.FUNCTION, row = 0, w = 1.05f, hidUsage = HidUsage.PAGE_UP, main = "PgUp")
        addKey("PGDN", KeyRole.FUNCTION, row = 0, w = 1.05f, hidUsage = HidUsage.PAGE_DOWN, main = "PgDn")
        addKey("DEL", KeyRole.FUNCTION, row = 0, w = 1.2f, hidUsage = HidUsage.FORWARD_DELETE, main = "Del", repeatable = true)
        addKey(EXIT_ID, KeyRole.EXIT_BUTTON, row = 0, w = 1.6f, main = "✕ 戻る")

        // --- Row 1: Number & JIS Top Symbol Row (15.0u) ---
        u = 0f
        addKey("K_1", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_1, main = "1", shift = "!", jpHint = "！")
        addKey("K_2", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_2, main = "2", shift = "\"")
        addKey("K_3", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_3, main = "3", shift = "#")
        addKey("K_4", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_4, main = "4", shift = "$")
        addKey("K_5", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_5, main = "5", shift = "%")
        addKey("K_6", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_6, main = "6", shift = "&")
        addKey("K_7", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_7, main = "7", shift = "'")
        addKey("K_8", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_8, main = "8", shift = "(", jpHint = "（")
        addKey("K_9", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_9, main = "9", shift = ")", jpHint = "）")
        addKey("K_0", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_0, main = "0")
        addKey("K_MINUS", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.MINUS, main = "-", shift = "=", jpHint = "ー")
        addKey("K_CARET", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.CARET, main = "^", shift = "~", jpHint = "〜")
        addKey("K_YEN", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.YEN, main = "¥", shift = "|", jpHint = "｜")
        addKey("BS", KeyRole.FUNCTION, row = 1, w = 2.0f, hidUsage = HidUsage.BACKSPACE, main = "⌫ BS", repeatable = true)

        // --- Row 2: QWERTY + @ [ + Upper L-Enter (15.0u) ---
        u = 0f
        addKey("TAB", KeyRole.FUNCTION, row = 2, w = 1.35f, hidUsage = HidUsage.TAB, main = "Tab")
        val row2Letters = listOf(
            "Q" to HidUsage.Q, "W" to HidUsage.W, "E" to HidUsage.E, "R" to HidUsage.R, "T" to HidUsage.T,
            "Y" to HidUsage.Y, "U" to HidUsage.U, "I" to HidUsage.I, "O" to HidUsage.O, "P" to HidUsage.P
        )
        for ((ch, usage) in row2Letters) {
            addKey("K_$ch", KeyRole.NORMAL, row = 2, w = 1.0f, hidUsage = usage, main = ch)
        }
        addKey("K_AT", KeyRole.NORMAL, row = 2, w = 1.0f, hidUsage = HidUsage.AT, main = "@", shift = "`")
        addKey("K_LBRACKET", KeyRole.NORMAL, row = 2, w = 1.0f, hidUsage = HidUsage.LEFT_BRACKET, main = "[", shift = "{", jpHint = "「『")
        addKey(ENTER_ID, KeyRole.ENTER, row = 2, w = JIS_ENTER_ROW2_WIDTH_U, hidUsage = HidUsage.ENTER, main = "Enter", sub = "⏎")

        // --- Row 3: Ctrl + ASDF + ; : ] + (Lower L-Enter occupies 13.65u..15.0u) ---
        u = 0f
        addKey("CTRL_HOME", KeyRole.MOD_CTRL, row = 3, w = 1.65f, main = "Ctrl")
        val row3Letters = listOf(
            "A" to HidUsage.A, "S" to HidUsage.S, "D" to HidUsage.D, "F" to HidUsage.F, "G" to HidUsage.G,
            "H" to HidUsage.H, "J" to HidUsage.J, "K" to HidUsage.K, "L" to HidUsage.L
        )
        for ((ch, usage) in row3Letters) {
            addKey("K_$ch", KeyRole.NORMAL, row = 3, w = 1.0f, hidUsage = usage, main = ch)
        }
        addKey("K_SEMICOLON", KeyRole.NORMAL, row = 3, w = 1.0f, hidUsage = HidUsage.SEMICOLON, main = ";", shift = "+", jpHint = "；")
        addKey("K_COLON", KeyRole.NORMAL, row = 3, w = 1.0f, hidUsage = HidUsage.COLON, main = ":", shift = "*", jpHint = "：")
        addKey("K_RBRACKET", KeyRole.NORMAL, row = 3, w = 1.0f, hidUsage = HidUsage.RIGHT_BRACKET, main = "]", shift = "}", jpHint = "」』")

        // --- Row 4: Shift + ZXCV + , . / \_(ろ) + ↑ + Shift (15.0u) ---
        u = 0f
        addKey("SHIFT_L", KeyRole.MOD_SHIFT, row = 4, w = 2.0f, main = "Shift")
        val row4Letters = listOf(
            "Z" to HidUsage.Z, "X" to HidUsage.X, "C" to HidUsage.C, "V" to HidUsage.V,
            "B" to HidUsage.B, "N" to HidUsage.N, "M" to HidUsage.M
        )
        for ((ch, usage) in row4Letters) {
            addKey("K_$ch", KeyRole.NORMAL, row = 4, w = 1.0f, hidUsage = usage, main = ch)
        }
        addKey("K_COMMA", KeyRole.NORMAL, row = 4, w = 1.0f, hidUsage = HidUsage.COMMA, main = ",", shift = "<", jpHint = "、")
        addKey("K_PERIOD", KeyRole.NORMAL, row = 4, w = 1.0f, hidUsage = HidUsage.PERIOD, main = ".", shift = ">", jpHint = "。")
        addKey("K_SLASH", KeyRole.NORMAL, row = 4, w = 1.0f, hidUsage = HidUsage.SLASH, main = "/", shift = "?", jpHint = "・")
        addKey("K_RO", KeyRole.NORMAL, row = 4, w = 1.0f, hidUsage = HidUsage.RO, main = "\\", shift = "_")
        addKey("UP", KeyRole.FUNCTION, row = 4, w = 1.0f, hidUsage = HidUsage.ARROW_UP, main = "↑", repeatable = true)
        addKey("SHIFT_R", KeyRole.MOD_SHIFT, row = 4, w = 1.0f, main = "Shift")

        // --- Row 5: JIS Bottom IME Bar + Right Ctrl + ← ↓ → Inverted-T Cluster (15.0u) ---
        u = 0f
        addKey("ALT_BOT", KeyRole.MOD_ALT, row = 5, w = 1.1f, main = "Alt")
        addKey("EISU", KeyRole.MODE_EISU, row = 5, w = 1.3f, hidUsage = HidUsage.EISU, main = "英数")
        addKey("MUHENKAN", KeyRole.FUNCTION, row = 5, w = 1.3f, hidUsage = HidUsage.MUHENKAN, main = "無変換")
        addKey(SPACE_ID, KeyRole.FUNCTION, row = 5, w = 4.3f, hidUsage = HidUsage.SPACE, main = "Space")
        addKey("HENKAN", KeyRole.FUNCTION, row = 5, w = 1.4f, hidUsage = HidUsage.HENKAN, main = "変換")
        addKey("KANA", KeyRole.MODE_KANA, row = 5, w = 1.4f, hidUsage = HidUsage.KANA, main = "かな")
        addKey("CTRL_R", KeyRole.MOD_RCTRL, row = 5, w = 1.2f, main = "Ctrl")
        addKey("LEFT", KeyRole.FUNCTION, row = 5, w = 1.0f, hidUsage = HidUsage.ARROW_LEFT, main = "←", repeatable = true)
        addKey("DOWN", KeyRole.FUNCTION, row = 5, w = 1.0f, hidUsage = HidUsage.ARROW_DOWN, main = "↓", repeatable = true)
        addKey("RIGHT", KeyRole.FUNCTION, row = 5, w = 1.0f, hidUsage = HidUsage.ARROW_RIGHT, main = "→", repeatable = true)
    }

    val ZH_US_KEY_SPECS: List<KeySpec> = buildList {
        var u = 0f
        fun addKey(
            id: String,
            role: KeyRole,
            row: Int,
            w: Float,
            hidUsage: Int = HidUsage.NONE,
            main: String = "",
            shift: String = "",
            sub: String = "",
            repeatable: Boolean = false
        ) {
            add(
                KeySpec(
                    id = id,
                    role = role,
                    row = row,
                    startUnit = u,
                    widthUnits = w,
                    hidUsage = hidUsage,
                    mainLabel = main,
                    shiftLabel = shift,
                    staticSubLabel = sub,
                    repeatable = repeatable
                )
            )
            u += w
        }

        // --- Row 0: Esc (left) + Empty Center (1.4u..8.0u) + Navigation & Exit (right) ---
        addKey(ESC_ID, KeyRole.FUNCTION, row = 0, w = 1.4f, hidUsage = HidUsage.ESCAPE, main = "Esc")
        u = 8.0f
        addKey("HOME", KeyRole.FUNCTION, row = 0, w = 1.05f, hidUsage = HidUsage.HOME, main = "Home")
        addKey("END", KeyRole.FUNCTION, row = 0, w = 1.05f, hidUsage = HidUsage.END, main = "End")
        addKey("PGUP", KeyRole.FUNCTION, row = 0, w = 1.05f, hidUsage = HidUsage.PAGE_UP, main = "PgUp")
        addKey("PGDN", KeyRole.FUNCTION, row = 0, w = 1.05f, hidUsage = HidUsage.PAGE_DOWN, main = "PgDn")
        addKey("DEL", KeyRole.FUNCTION, row = 0, w = 1.2f, hidUsage = HidUsage.FORWARD_DELETE, main = "Del", repeatable = true)
        addKey(EXIT_ID, KeyRole.EXIT_BUTTON, row = 0, w = 1.6f, main = "✕ 返回")

        // --- Row 1: US ANSI Number & Symbol Row + Taiwan Bopomofo (15.0u) ---
        u = 0f
        addKey("K_GRAVE", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.GRAVE_ACCENT, main = "`", shift = "~")
        addKey("K_1", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_1, main = "1", shift = "!", sub = "ㄅ")
        addKey("K_2", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_2, main = "2", shift = "@", sub = "ㄉ")
        addKey("K_3", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_3, main = "3", shift = "#", sub = "ˇ")
        addKey("K_4", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_4, main = "4", shift = "$", sub = "ˋ")
        addKey("K_5", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_5, main = "5", shift = "%", sub = "ㄓ")
        addKey("K_6", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_6, main = "6", shift = "^", sub = "ˊ")
        addKey("K_7", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_7, main = "7", shift = "&", sub = "˙")
        addKey("K_8", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_8, main = "8", shift = "*", sub = "ㄚ")
        addKey("K_9", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_9, main = "9", shift = "(", sub = "ㄞ")
        addKey("K_0", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.NUM_0, main = "0", shift = ")", sub = "ㄢ")
        addKey("K_MINUS", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.MINUS, main = "-", shift = "_", sub = "ㄦ")
        addKey("K_EQUAL", KeyRole.NORMAL, row = 1, w = 1.0f, hidUsage = HidUsage.EQUAL, main = "=", shift = "+")
        addKey("BS", KeyRole.FUNCTION, row = 1, w = 2.0f, hidUsage = HidUsage.BACKSPACE, main = "⌫ BS", repeatable = true)

        // --- Row 2: Tab (1.5u) + QWERTY (Bopomofo) + [ ] \ (15.0u) ---
        u = 0f
        addKey("TAB", KeyRole.FUNCTION, row = 2, w = 1.5f, hidUsage = HidUsage.TAB, main = "Tab")
        val row2Keys = listOf(
            Triple("Q", HidUsage.Q, "ㄆ"), Triple("W", HidUsage.W, "ㄊ"), Triple("E", HidUsage.E, "ㄍ"),
            Triple("R", HidUsage.R, "ㄐ"), Triple("T", HidUsage.T, "ㄔ"), Triple("Y", HidUsage.Y, "ㄗ"),
            Triple("U", HidUsage.U, "ㄧ"), Triple("I", HidUsage.I, "ㄛ"), Triple("O", HidUsage.O, "ㄟ"),
            Triple("P", HidUsage.P, "ㄣ")
        )
        for ((ch, usage, bopomofo) in row2Keys) {
            addKey("K_$ch", KeyRole.NORMAL, row = 2, w = 1.0f, hidUsage = usage, main = ch, sub = bopomofo)
        }
        addKey("K_LBRACKET", KeyRole.NORMAL, row = 2, w = 1.0f, hidUsage = HidUsage.US_LEFT_BRACKET, main = "[", shift = "{")
        addKey("K_RBRACKET", KeyRole.NORMAL, row = 2, w = 1.0f, hidUsage = HidUsage.US_RIGHT_BRACKET, main = "]", shift = "}")
        addKey("K_BACKSLASH", KeyRole.NORMAL, row = 2, w = 1.5f, hidUsage = HidUsage.BACKSLASH, main = "\\", shift = "|")

        // --- Row 3: Ctrl (1.75u) + ASDF (Bopomofo) + ; ' + Horizontal Enter (2.25u) (15.0u) ---
        u = 0f
        addKey("CTRL_HOME", KeyRole.MOD_CTRL, row = 3, w = 1.75f, main = "Ctrl")
        val row3Keys = listOf(
            Triple("A", HidUsage.A, "ㄇ"), Triple("S", HidUsage.S, "ㄋ"), Triple("D", HidUsage.D, "ㄎ"),
            Triple("F", HidUsage.F, "ㄑ"), Triple("G", HidUsage.G, "ㄕ"), Triple("H", HidUsage.H, "ㄘ"),
            Triple("J", HidUsage.J, "ㄨ"), Triple("K", HidUsage.K, "ㄜ"), Triple("L", HidUsage.L, "ㄠ")
        )
        for ((ch, usage, bopomofo) in row3Keys) {
            addKey("K_$ch", KeyRole.NORMAL, row = 3, w = 1.0f, hidUsage = usage, main = ch, sub = bopomofo)
        }
        addKey("K_SEMICOLON", KeyRole.NORMAL, row = 3, w = 1.0f, hidUsage = HidUsage.SEMICOLON, main = ";", shift = ":", sub = "ㄤ")
        addKey("K_APOSTROPHE", KeyRole.NORMAL, row = 3, w = 1.0f, hidUsage = HidUsage.APOSTROPHE, main = "'", shift = "\"")
        addKey(ENTER_ID, KeyRole.ENTER, row = 3, w = 2.25f, hidUsage = HidUsage.ENTER, main = "Enter", sub = "⏎")

        // --- Row 4: Shift (2.25u) + ZXCV (Bopomofo) + , . / + ↑ (1.375u) + Shift (1.375u) (15.0u) ---
        u = 0f
        addKey("SHIFT_L", KeyRole.MOD_SHIFT, row = 4, w = 2.25f, main = "Shift")
        val row4Keys = listOf(
            Triple("Z", HidUsage.Z, "ㄈ"), Triple("X", HidUsage.X, "ㄌ"), Triple("C", HidUsage.C, "ㄏ"),
            Triple("V", HidUsage.V, "ㄒ"), Triple("B", HidUsage.B, "ㄖ"), Triple("N", HidUsage.N, "ㄙ"),
            Triple("M", HidUsage.M, "ㄩ")
        )
        for ((ch, usage, bopomofo) in row4Keys) {
            addKey("K_$ch", KeyRole.NORMAL, row = 4, w = 1.0f, hidUsage = usage, main = ch, sub = bopomofo)
        }
        addKey("K_COMMA", KeyRole.NORMAL, row = 4, w = 1.0f, hidUsage = HidUsage.COMMA, main = ",", shift = "<", sub = "ㄝ")
        addKey("K_PERIOD", KeyRole.NORMAL, row = 4, w = 1.0f, hidUsage = HidUsage.PERIOD, main = ".", shift = ">", sub = "ㄡ")
        addKey("K_SLASH", KeyRole.NORMAL, row = 4, w = 1.0f, hidUsage = HidUsage.SLASH, main = "/", shift = "?", sub = "ㄥ")
        addKey("UP", KeyRole.FUNCTION, row = 4, w = 1.375f, hidUsage = HidUsage.ARROW_UP, main = "↑", repeatable = true)
        addKey("SHIFT_R", KeyRole.MOD_SHIFT, row = 4, w = 1.375f, main = "Shift")

        // --- Row 5: Alt, Stretched Space, Right Ctrl + Symmetrical Inverted-T Arrows (15.0u) ---
        u = 0f
        addKey("ALT_BOT", KeyRole.MOD_ALT, row = 5, w = 1.5f, main = "Alt")
        addKey(SPACE_ID, KeyRole.FUNCTION, row = 5, w = 7.75f, hidUsage = HidUsage.SPACE, main = "Space")
        addKey("CTRL_R", KeyRole.MOD_RCTRL, row = 5, w = 1.625f, main = "Ctrl")
        addKey("LEFT", KeyRole.FUNCTION, row = 5, w = 1.375f, hidUsage = HidUsage.ARROW_LEFT, main = "←", repeatable = true)
        addKey("DOWN", KeyRole.FUNCTION, row = 5, w = 1.375f, hidUsage = HidUsage.ARROW_DOWN, main = "↓", repeatable = true)
        addKey("RIGHT", KeyRole.FUNCTION, row = 5, w = 1.375f, hidUsage = HidUsage.ARROW_RIGHT, main = "→", repeatable = true)
    }
}

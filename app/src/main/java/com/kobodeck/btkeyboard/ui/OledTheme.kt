package com.kobodeck.btkeyboard.ui

import android.graphics.Color

/**
 * Shared Pomera-inspired OLED low-glare dark color tokens used by the Canvas virtual keyboard
 * renderer ([com.kobodeck.btkeyboard.keyboard.VirtualKeyboardRenderer]).
 */
object OledColors {
    val BACKGROUND = Color.BLACK
    val CARD = Color.rgb(20, 22, 26)
    val CARD_BORDER = Color.rgb(46, 50, 58)
    val SUB_SURFACE = Color.rgb(26, 28, 34)
    val PROGRESS_TRACK = Color.rgb(38, 42, 50)

    // Jade accent (active / connected / Japanese mode LED)
    val ACCENT = Color.rgb(46, 138, 102)
    val ACCENT_BRIGHT = Color.rgb(76, 192, 126)
    val ACCENT_DARK = Color.rgb(25, 50, 42)
    val ACCENT_TEXT = Color.rgb(176, 242, 212)

    // Warm amber (standby / warning / active modifiers)
    val WARN_FILL = Color.rgb(66, 48, 22)
    val WARN_BORDER = Color.rgb(212, 152, 52)
    val WARN_TEXT = Color.rgb(255, 226, 164)

    // Crimson (disconnect / exit armed)
    val DANGER_FILL = Color.rgb(58, 26, 28)
    val DANGER_BORDER = Color.rgb(176, 76, 80)
    val DANGER_TEXT = Color.rgb(255, 212, 212)

    // Neutral text & switch
    val TEXT_PRIMARY = Color.rgb(236, 238, 242)
    val TEXT_SECONDARY = Color.rgb(154, 160, 170)
    val SWITCH_TRACK_OFF = Color.rgb(52, 56, 66)
    val DOT_OFFLINE = Color.rgb(120, 126, 136)

    // Virtual keyboard keycap palette
    val KEY_NORMAL_FILL = Color.rgb(34, 37, 41)
    val KEY_NORMAL_BORDER = Color.rgb(58, 63, 70)
    val KEY_FUNC_FILL = Color.rgb(24, 26, 30)
    val KEY_FUNC_BORDER = Color.rgb(46, 50, 56)
    val KEY_PRESSED_FILL = Color.rgb(66, 72, 82)
    val KEY_PRESSED_BORDER = Color.rgb(122, 132, 146)
    val KEY_MOD_ACTIVE_FILL = Color.rgb(58, 45, 22)
    val KEY_MOD_ACTIVE_BORDER = Color.rgb(220, 158, 56)
    val KEY_MOD_LOCKED_FILL = Color.rgb(78, 58, 22)
    val KEY_MOD_LOCKED_BORDER = Color.rgb(245, 182, 66)
    val KEY_EXIT_FILL = Color.rgb(30, 23, 25)
    val KEY_EXIT_BORDER = Color.rgb(76, 50, 56)
    val KEY_EXIT_TEXT = Color.rgb(206, 172, 178)
    val KEY_EXIT_ARMED_FILL = Color.rgb(82, 34, 36)
    val KEY_EXIT_ARMED_BORDER = Color.rgb(226, 106, 108)
    val KEY_EXIT_ARMED_TEXT = Color.rgb(255, 220, 220)
    val KEY_TEXT_PRIMARY = Color.rgb(232, 235, 240)
    val KEY_TEXT_DIM = Color.rgb(138, 145, 156)
    val KEY_TEXT_FUNC = Color.rgb(188, 194, 204)
    val KEY_TEXT_HINT = Color.rgb(124, 198, 166)
    val KEY_HOMING_BAR = Color.rgb(104, 112, 124)
    val BT_LED_ONLINE_GLOW = Color.argb(68, 76, 192, 126)
    val BT_LED_STANDBY_GLOW = Color.argb(56, 220, 158, 56)
    val BT_LED_OFFLINE = Color.rgb(92, 98, 108)
    val BT_LED_OFFLINE_RING = Color.rgb(54, 59, 68)
}

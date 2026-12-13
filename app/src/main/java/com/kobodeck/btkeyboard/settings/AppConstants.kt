package com.kobodeck.btkeyboard.settings

/**
 * Centralized timing constants for BLE HID operations.
 */
object BleTiming {
    const val KEY_PRESS_DURATION_MS = 20L
    const val NOTIFICATION_WAIT_TIMEOUT_MS = 650L
    const val NOTIFICATION_RETRY_DELAY_MS = 18L
    const val NAME_CHANGE_RESTART_DELAY_MS = 280L
    const val NAME_SYNC_POLL_INTERVAL_MS = 120L
    const val NAME_SYNC_MAX_WAIT_MS = 1_600L
    const val NAME_SYNC_RETRY_SET_NAME_EVERY_POLLS = 4
    const val ADVERTISE_STOP_SETTLE_DELAY_MS = 150L
    const val ADVERTISE_ALREADY_STARTED_RETRY_DELAY_MS = 300L
    const val DISCONNECT_ADVERTISE_RESTART_DELAY_MS = 400L
    const val HOST_SWITCH_DISCONNECT_FALLBACK_DELAY_MS = 400L
    const val CONNECT_TIMEOUT_MS = 10_000L
    const val BT_ON_STARTUP_RETRY_DELAY_MS = 300L
    const val BT_ON_MAX_STARTUP_RETRIES = 3
}

/**
 * Centralized interaction timing and geometry constants for the virtual keyboard.
 */
object KeyboardTiming {
    const val DOUBLE_TAP_SHIFT_WINDOW_MS = 450L
    const val EXIT_LONG_PRESS_MS = 400L
    const val EXIT_CONFIRM_WINDOW_MS = 2000L
    const val EXIT_DISARM_REFRESH_BUFFER_MS = 40L
    const val INITIAL_REPEAT_DELAY_MS = 380L
    const val REPEAT_INTERVAL_MS = 65L
}

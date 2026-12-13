package com.kobodeck.btkeyboard.keyboard

import com.kobodeck.btkeyboard.hid.HidKeyStroke
import com.kobodeck.btkeyboard.hid.HidUsage
import com.kobodeck.btkeyboard.settings.KeyboardTiming

enum class KeyRole {
    NORMAL,
    FUNCTION,
    MOD_SHIFT,
    MOD_CTRL,
    MOD_RCTRL,
    MOD_ALT,
    MODE_EISU,
    MODE_KANA,
    ENTER,
    EXIT_BUTTON
}

enum class ModifierLatchState {
    OFF,
    ONE_SHOT,
    LOCKED
}

data class KeyBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun contains(x: Float, y: Float): Boolean =
        x >= left && x <= right && y >= top && y <= bottom
}

data class KeySpec(
    val id: String,
    val role: KeyRole,
    val row: Int,
    val startUnit: Float,
    val widthUnits: Float,
    val hidUsage: Int = HidUsage.NONE,
    val mainLabel: String = "",
    val shiftLabel: String = "",
    val staticSubLabel: String = "",
    val jpModeHint: String = "",
    val repeatable: Boolean = false
) {
    fun visibleSubLegend(japaneseMode: Boolean): String = when {
        japaneseMode && jpModeHint.isNotEmpty() -> jpModeHint
        staticSubLabel.isNotEmpty() -> staticSubLabel
        else -> ""
    }
}

data class PlacedKey(
    val spec: KeySpec,
    val primaryBox: KeyBox,
    val secondaryBox: KeyBox? = null
) {
    fun contains(x: Float, y: Float): Boolean =
        primaryBox.contains(x, y) || (secondaryBox?.contains(x, y) == true)
}

data class VirtualKeyboardLayout(
    val widthPx: Float,
    val heightPx: Float,
    val keys: List<PlacedKey>,
    val layoutType: KeyboardLayoutType = KeyboardLayoutType.JIS
) {
    fun hitTest(x: Float, y: Float): PlacedKey? =
        keys.firstOrNull { it.contains(x, y) }
}

sealed class VirtualKeyboardAction {
    data object None : VirtualKeyboardAction()
    data class KeyTriggered(
        val keyId: String,
        val stroke: HidKeyStroke,
        val repeatable: Boolean
    ) : VirtualKeyboardAction()
    data object ModifierChanged : VirtualKeyboardAction()
    data object ExitArmed : VirtualKeyboardAction()
    data object RequestExit : VirtualKeyboardAction()
}

/**
 * Pure-JVM 6-row 15u geometry & layout builder supporting all [KeyboardLayoutType] entries.
 */
object VirtualKeyboardLayoutBuilder {
    const val TOTAL_UNITS = 15.0f
    private val ROW_WEIGHTS = floatArrayOf(0.74f, 1.0f, 1.0f, 1.0f, 1.0f, 1.05f)

    fun keySpecsFor(layoutType: KeyboardLayoutType): List<KeySpec> =
        KeyboardLayoutSpecs.specsFor(layoutType)

    fun computeLayout(
        widthPx: Float,
        heightPx: Float,
        padLeftPx: Float = 0f,
        padTopPx: Float = 0f,
        padRightPx: Float = 0f,
        padBottomPx: Float = 0f,
        gapPx: Float = 4f,
        layoutType: KeyboardLayoutType = KeyboardLayoutType.JIS
    ): VirtualKeyboardLayout {
        val availW = (widthPx - padLeftPx - padRightPx).coerceAtLeast(150f)
        val availH = (heightPx - padTopPx - padBottomPx).coerceAtLeast(120f)
        val unitW = availW / TOTAL_UNITS
        val halfGap = gapPx * 0.5f

        val weightSum = ROW_WEIGHTS.sum()
        val rowTops = FloatArray(ROW_WEIGHTS.size)
        val rowBottoms = FloatArray(ROW_WEIGHTS.size)
        var curY = padTopPx
        for (r in ROW_WEIGHTS.indices) {
            rowTops[r] = curY
            val rh = availH * (ROW_WEIGHTS[r] / weightSum)
            curY += rh
            rowBottoms[r] = curY
        }

        val specs = keySpecsFor(layoutType)
        val placed = ArrayList<PlacedKey>(specs.size)
        for (spec in specs) {
            if (layoutType == KeyboardLayoutType.JIS && spec.role == KeyRole.ENTER) {
                val stepY = rowBottoms[2] - halfGap
                val topBox = KeyBox(
                    left = padLeftPx + KeyboardLayoutSpecs.JIS_ENTER_ROW2_START_U * unitW + halfGap,
                    top = rowTops[2] + halfGap,
                    right = padLeftPx + (KeyboardLayoutSpecs.JIS_ENTER_ROW2_START_U + KeyboardLayoutSpecs.JIS_ENTER_ROW2_WIDTH_U) * unitW - halfGap,
                    bottom = stepY
                )
                val botBox = KeyBox(
                    left = padLeftPx + KeyboardLayoutSpecs.JIS_ENTER_ROW3_START_U * unitW + halfGap,
                    top = stepY,
                    right = padLeftPx + (KeyboardLayoutSpecs.JIS_ENTER_ROW3_START_U + KeyboardLayoutSpecs.JIS_ENTER_ROW3_WIDTH_U) * unitW - halfGap,
                    bottom = rowBottoms[3] - halfGap
                )
                placed.add(PlacedKey(spec = spec, primaryBox = topBox, secondaryBox = botBox))
            } else {
                val box = KeyBox(
                    left = padLeftPx + spec.startUnit * unitW + halfGap,
                    top = rowTops[spec.row] + halfGap,
                    right = padLeftPx + (spec.startUnit + spec.widthUnits) * unitW - halfGap,
                    bottom = rowBottoms[spec.row] - halfGap
                )
                placed.add(PlacedKey(spec = spec, primaryBox = box))
            }
        }
        return VirtualKeyboardLayout(
            widthPx = widthPx,
            heightPx = heightPx,
            keys = placed,
            layoutType = layoutType
        )
    }
}

/**
 * Pure-JVM multi-touch + sticky modifier + exit-guard interaction state machine.
 */
class VirtualKeyboardController(
    initialLayout: KeyboardLayoutType = KeyboardLayoutType.JIS
) {
    private data class ActivePointer(
        val keySpec: KeySpec,
        val downTimeMs: Long,
        var usedInChord: Boolean = false,
        var exitHandledOnHold: Boolean = false
    )

    private val activePointers = HashMap<Int, ActivePointer>(8)

    var layoutType: KeyboardLayoutType = initialLayout
        private set

    private var specById: Map<String, KeySpec> =
        VirtualKeyboardLayoutBuilder.keySpecsFor(initialLayout).associateBy { it.id }

    var shiftLatch: ModifierLatchState = ModifierLatchState.OFF
        private set
    var ctrlLatch: ModifierLatchState = ModifierLatchState.OFF
        private set
    var rightCtrlLatch: ModifierLatchState = ModifierLatchState.OFF
        private set
    var altLatch: ModifierLatchState = ModifierLatchState.OFF
        private set

    private var lastShiftTapUpMs: Long = -10_000L
    private var exitArmedUntilMs: Long = 0L

    val isShiftHeld: Boolean get() = activePointers.values.any { it.keySpec.role == KeyRole.MOD_SHIFT }
    val isCtrlHeld: Boolean get() = activePointers.values.any { it.keySpec.role == KeyRole.MOD_CTRL }
    val isRightCtrlHeld: Boolean get() = activePointers.values.any { it.keySpec.role == KeyRole.MOD_RCTRL }
    val isAltHeld: Boolean get() = activePointers.values.any { it.keySpec.role == KeyRole.MOD_ALT }

    val isShiftActive: Boolean get() = isShiftHeld || shiftLatch != ModifierLatchState.OFF
    val isShiftLocked: Boolean get() = shiftLatch == ModifierLatchState.LOCKED
    val isCtrlActive: Boolean get() = isCtrlHeld || ctrlLatch != ModifierLatchState.OFF
    val isRightCtrlActive: Boolean get() = isRightCtrlHeld || rightCtrlLatch != ModifierLatchState.OFF
    val isAltActive: Boolean get() = isAltHeld || altLatch != ModifierLatchState.OFF

    fun setLayout(next: KeyboardLayoutType) {
        if (layoutType != next) {
            layoutType = next
            specById = VirtualKeyboardLayoutBuilder.keySpecsFor(next).associateBy { it.id }
            reset()
        }
    }

    fun isExitArmed(nowMs: Long): Boolean = nowMs in 1..exitArmedUntilMs

    fun isKeyPressed(keyId: String): Boolean =
        activePointers.values.any { it.keySpec.id == keyId }

    fun reset() {
        activePointers.clear()
        shiftLatch = ModifierLatchState.OFF
        ctrlLatch = ModifierLatchState.OFF
        rightCtrlLatch = ModifierLatchState.OFF
        altLatch = ModifierLatchState.OFF
        lastShiftTapUpMs = -10_000L
        exitArmedUntilMs = 0L
    }

    fun onPointerDown(pointerId: Int, keySpec: KeySpec, nowMs: Long): VirtualKeyboardAction {
        activePointers[pointerId] = ActivePointer(keySpec = keySpec, downTimeMs = nowMs)

        return when (keySpec.role) {
            KeyRole.EXIT_BUTTON -> {
                if (isExitArmed(nowMs)) {
                    exitArmedUntilMs = 0L
                    activePointers[pointerId]?.exitHandledOnHold = true
                    VirtualKeyboardAction.RequestExit
                } else {
                    VirtualKeyboardAction.None
                }
            }

            KeyRole.MOD_SHIFT, KeyRole.MOD_CTRL, KeyRole.MOD_RCTRL, KeyRole.MOD_ALT -> {
                VirtualKeyboardAction.ModifierChanged
            }

            KeyRole.NORMAL,
            KeyRole.FUNCTION,
            KeyRole.ENTER,
            KeyRole.MODE_EISU,
            KeyRole.MODE_KANA -> {
                exitArmedUntilMs = 0L
                val effectiveShift = isShiftActive
                val effectiveCtrl = isCtrlActive
                val effectiveRightCtrl = isRightCtrlActive
                val effectiveAlt = isAltActive

                for (ptr in activePointers.values) {
                    if (isModifierRole(ptr.keySpec.role)) {
                        ptr.usedInChord = true
                    }
                }

                if (!isShiftHeld && shiftLatch == ModifierLatchState.ONE_SHOT) shiftLatch = ModifierLatchState.OFF
                if (!isCtrlHeld && ctrlLatch == ModifierLatchState.ONE_SHOT) ctrlLatch = ModifierLatchState.OFF
                if (!isRightCtrlHeld && rightCtrlLatch == ModifierLatchState.ONE_SHOT) rightCtrlLatch = ModifierLatchState.OFF
                if (!isAltHeld && altLatch == ModifierLatchState.ONE_SHOT) altLatch = ModifierLatchState.OFF

                val stroke = HidKeyStroke(
                    hidUsage = keySpec.hidUsage,
                    shift = effectiveShift,
                    ctrl = effectiveCtrl,
                    alt = effectiveAlt,
                    rightCtrl = effectiveRightCtrl
                )
                VirtualKeyboardAction.KeyTriggered(
                    keyId = keySpec.id,
                    stroke = stroke,
                    repeatable = keySpec.repeatable
                )
            }
        }
    }

    fun onCheckExitLongPress(pointerId: Int, nowMs: Long): VirtualKeyboardAction {
        val ptr = activePointers[pointerId] ?: return VirtualKeyboardAction.None
        if (ptr.keySpec.role != KeyRole.EXIT_BUTTON || ptr.exitHandledOnHold) {
            return VirtualKeyboardAction.None
        }
        if (nowMs - ptr.downTimeMs >= KeyboardTiming.EXIT_LONG_PRESS_MS) {
            ptr.exitHandledOnHold = true
            exitArmedUntilMs = 0L
            return VirtualKeyboardAction.RequestExit
        }
        return VirtualKeyboardAction.None
    }

    fun onRepeatTick(pointerId: Int): VirtualKeyboardAction {
        val ptr = activePointers[pointerId] ?: return VirtualKeyboardAction.None
        if (!ptr.keySpec.repeatable) return VirtualKeyboardAction.None
        val stroke = HidKeyStroke(
            hidUsage = ptr.keySpec.hidUsage,
            shift = isShiftActive,
            ctrl = isCtrlActive,
            alt = isAltActive,
            rightCtrl = isRightCtrlActive
        )
        return VirtualKeyboardAction.KeyTriggered(
            keyId = ptr.keySpec.id,
            stroke = stroke,
            repeatable = true
        )
    }

    fun onPointerUp(pointerId: Int, nowMs: Long): VirtualKeyboardAction {
        val ptr = activePointers.remove(pointerId) ?: return VirtualKeyboardAction.None

        return when (ptr.keySpec.role) {
            KeyRole.MOD_SHIFT -> {
                if (!ptr.usedInChord) {
                    shiftLatch = when (shiftLatch) {
                        ModifierLatchState.OFF -> {
                            lastShiftTapUpMs = nowMs
                            ModifierLatchState.ONE_SHOT
                        }
                        ModifierLatchState.ONE_SHOT -> {
                            if (nowMs - lastShiftTapUpMs <= KeyboardTiming.DOUBLE_TAP_SHIFT_WINDOW_MS) {
                                ModifierLatchState.LOCKED
                            } else {
                                ModifierLatchState.OFF
                            }
                        }
                        ModifierLatchState.LOCKED -> ModifierLatchState.OFF
                    }
                }
                VirtualKeyboardAction.ModifierChanged
            }

            KeyRole.MOD_CTRL -> {
                if (!ptr.usedInChord) {
                    ctrlLatch = toggleOneShot(ctrlLatch)
                }
                VirtualKeyboardAction.ModifierChanged
            }

            KeyRole.MOD_RCTRL -> {
                if (!ptr.usedInChord) {
                    rightCtrlLatch = toggleOneShot(rightCtrlLatch)
                }
                VirtualKeyboardAction.ModifierChanged
            }

            KeyRole.MOD_ALT -> {
                if (!ptr.usedInChord) {
                    altLatch = toggleOneShot(altLatch)
                }
                VirtualKeyboardAction.ModifierChanged
            }

            KeyRole.EXIT_BUTTON -> {
                if (ptr.exitHandledOnHold) {
                    VirtualKeyboardAction.None
                } else if (nowMs - ptr.downTimeMs >= KeyboardTiming.EXIT_LONG_PRESS_MS) {
                    exitArmedUntilMs = 0L
                    VirtualKeyboardAction.RequestExit
                } else {
                    exitArmedUntilMs = nowMs + KeyboardTiming.EXIT_CONFIRM_WINDOW_MS
                    VirtualKeyboardAction.ExitArmed
                }
            }

            else -> VirtualKeyboardAction.None
        }
    }

    fun onAllPointersCancelled() {
        activePointers.clear()
    }

    fun specForId(keyId: String): KeySpec? = specById[keyId]

    private fun toggleOneShot(current: ModifierLatchState): ModifierLatchState =
        if (current == ModifierLatchState.OFF) ModifierLatchState.ONE_SHOT else ModifierLatchState.OFF

    private fun isModifierRole(role: KeyRole): Boolean =
        role == KeyRole.MOD_SHIFT ||
            role == KeyRole.MOD_CTRL ||
            role == KeyRole.MOD_RCTRL ||
            role == KeyRole.MOD_ALT
}

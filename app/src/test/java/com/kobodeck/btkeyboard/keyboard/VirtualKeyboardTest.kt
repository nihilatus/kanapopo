package com.kobodeck.btkeyboard.keyboard

import com.kobodeck.btkeyboard.hid.HidModifiers
import com.kobodeck.btkeyboard.hid.HidUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualKeyboardTest {

    @Test
    fun allSixJisRowsSumTo15UnitsAndHaveNoOverlaps() {
        val jisSpecs = VirtualKeyboardLayoutBuilder.keySpecsFor(KeyboardLayoutType.JIS)
        val layout = VirtualKeyboardLayoutBuilder.computeLayout(widthPx = 1500f, heightPx = 700f, gapPx = 4f)
        assertEquals(jisSpecs.size, layout.keys.size)

        for (row in 0..5) {
            val sum = jisSpecs
                .filter { it.row == row }
                .sumOf { it.widthUnits.toDouble() }
            val expected = if (row == 3) 13.65 else 15.0
            assertEquals("Row $row width sum", expected, sum, 0.001)
        }

        assertTrue("Separate STATUS key should be merged into ESC", layout.keys.none { it.spec.id == "STATUS" })
        val esc = layout.keys.first { it.spec.id == KeyboardLayoutSpecs.ESC_ID }
        assertEquals(0, esc.spec.row)
        assertEquals(0f, esc.spec.startUnit, 0.001f)
        assertEquals(HidUsage.ESCAPE, esc.spec.hidUsage)

        for (placed in layout.keys) {
            assertTrue("Positive width for ${placed.spec.id}", placed.primaryBox.width > 0f)
            assertTrue("Positive height for ${placed.spec.id}", placed.primaryBox.height > 0f)
        }

        val enter = layout.keys.first { it.spec.id == KeyboardLayoutSpecs.ENTER_ID }
        assertNotNull("Stepped Enter must have secondaryBox", enter.secondaryBox)
        assertEquals(enter, layout.hitTest(enter.primaryBox.centerX, enter.primaryBox.centerY))
        assertEquals(enter, layout.hitTest(enter.secondaryBox!!.centerX, enter.secondaryBox!!.centerY))
    }

    @Test
    fun jisKeysEmitExpectedHidUsages() {
        val controller = VirtualKeyboardController()

        val checks = listOf(
            "K_YEN" to HidUsage.YEN,
            "K_RO" to HidUsage.RO,
            "KANA" to HidUsage.KANA,
            "EISU" to HidUsage.EISU,
            "HENKAN" to HidUsage.HENKAN,
            "MUHENKAN" to HidUsage.MUHENKAN,
            "ZEN_HAN" to HidUsage.ZENKAKU_HANKAKU
        )
        checks.forEachIndexed { idx, (keyId, expectedUsage) ->
            val spec = controller.specForId(keyId)!!
            val action = controller.onPointerDown(idx, spec, 100L + idx * 10L) as VirtualKeyboardAction.KeyTriggered
            assertEquals(expectedUsage, action.stroke.hidUsage)
            assertFalse(action.stroke.shift)
        }
    }

    @Test
    fun multiTouchShiftChordDoesNotLeaveStickyLatch() {
        val controller = VirtualKeyboardController()
        val shiftL = controller.specForId("SHIFT_L")!!
        val key8 = controller.specForId("K_8")!!

        controller.onPointerDown(0, shiftL, 100L)
        val triggered = controller.onPointerDown(1, key8, 120L) as VirtualKeyboardAction.KeyTriggered
        assertTrue(triggered.stroke.shift)
        assertEquals(HidUsage.NUM_8, triggered.stroke.hidUsage)

        controller.onPointerUp(1, 140L)
        controller.onPointerUp(0, 160L)
        assertFalse("Shift must not stay latched after chord", controller.isShiftActive)
    }

    @Test
    fun singleTapShiftIsOneShotAndDoubleTapLocks() {
        val controller = VirtualKeyboardController()
        val shiftL = controller.specForId("SHIFT_L")!!
        val keyA = controller.specForId("K_A")!!

        controller.onPointerDown(0, shiftL, 100L)
        controller.onPointerUp(0, 150L)
        assertEquals(ModifierLatchState.ONE_SHOT, controller.shiftLatch)

        val firstA = controller.onPointerDown(1, keyA, 200L) as VirtualKeyboardAction.KeyTriggered
        assertTrue(firstA.stroke.shift)
        assertEquals(ModifierLatchState.OFF, controller.shiftLatch)
        controller.onPointerUp(1, 240L)

        controller.onPointerDown(0, shiftL, 500L)
        controller.onPointerUp(0, 540L)
        controller.onPointerDown(0, shiftL, 620L)
        controller.onPointerUp(0, 660L)
        assertEquals(ModifierLatchState.LOCKED, controller.shiftLatch)
        assertTrue(controller.isShiftLocked)

        val secondA = controller.onPointerDown(1, keyA, 700L) as VirtualKeyboardAction.KeyTriggered
        assertTrue(secondA.stroke.shift)
        assertTrue("LOCKED stays active after typing", controller.isShiftLocked)
    }

    @Test
    fun exitButtonRequiresDoubleTapOrLongPress() {
        val controller = VirtualKeyboardController()
        val exit = controller.specForId(KeyboardLayoutSpecs.EXIT_ID)!!

        assertEquals(VirtualKeyboardAction.None, controller.onPointerDown(0, exit, 1000L))
        assertEquals(VirtualKeyboardAction.ExitArmed, controller.onPointerUp(0, 1100L))
        assertTrue(controller.isExitArmed(1500L))
        assertEquals(VirtualKeyboardAction.RequestExit, controller.onPointerDown(0, exit, 1600L))
    }

    @Test
    fun zhUsLayoutGeometryHasEmptyTopCenterHorizontalEnterAndExact15uRows() {
        val specs = VirtualKeyboardLayoutBuilder.keySpecsFor(KeyboardLayoutType.ZH_US)
        val layout = VirtualKeyboardLayoutBuilder.computeLayout(
            widthPx = 1500f,
            heightPx = 700f,
            gapPx = 4f,
            layoutType = KeyboardLayoutType.ZH_US
        )
        assertEquals(KeyboardLayoutType.ZH_US, layout.layoutType)
        assertEquals(specs.size, layout.keys.size)

        for (row in 1..5) {
            val rowSpecs = specs.filter { it.row == row }
            val sum = rowSpecs.sumOf { it.widthUnits.toDouble() }
            assertEquals("ZH_US Row $row width sum", 15.0, sum, 0.001)

            var expectedStart = 0f
            for (spec in rowSpecs) {
                assertEquals("ZH_US Row $row contiguous start for ${spec.id}", expectedStart, spec.startUnit, 0.001f)
                expectedStart += spec.widthUnits
            }
        }

        val row0 = specs.filter { it.row == 0 }
        assertEquals(KeyboardLayoutSpecs.ESC_ID, row0.first().id)
        assertEquals(0f, row0.first().startUnit, 0.001f)
        assertEquals("HOME", row0[1].id)
        assertEquals(8.0f, row0[1].startUnit, 0.001f)
        assertEquals(15.0f, row0.last().startUnit + row0.last().widthUnits, 0.001f)

        val escPlaced = layout.keys.first { it.spec.id == KeyboardLayoutSpecs.ESC_ID }
        val topRowCenterY = escPlaced.primaryBox.centerY
        assertEquals(null, layout.hitTest(450f, topRowCenterY))
        assertEquals(null, layout.hitTest(700f, topRowCenterY))

        val removedIds = setOf("ZEN_HAN", "F6", "F7", "F8", "F9", "F10", "K_YEN", "K_RO", "EISU", "MUHENKAN", "HENKAN", "KANA")
        for (id in removedIds) {
            assertTrue("Japanese key $id must not exist in ZH_US", specs.none { it.id == id })
        }

        val enter = layout.keys.first { it.spec.id == KeyboardLayoutSpecs.ENTER_ID }
        assertEquals(3, enter.spec.row)
        assertEquals(2.25f, enter.spec.widthUnits, 0.001f)
        assertEquals(null, enter.secondaryBox)
        assertEquals(enter, layout.hitTest(enter.primaryBox.centerX, enter.primaryBox.centerY))

        val ctrlHome = specs.first { it.id == "CTRL_HOME" }
        assertEquals(3, ctrlHome.row)
        assertEquals(KeyRole.MOD_CTRL, ctrlHome.role)

        val up = layout.keys.first { it.spec.id == "UP" }
        val down = layout.keys.first { it.spec.id == "DOWN" }
        assertEquals(up.primaryBox.left, down.primaryBox.left, 0.01f)
        assertEquals(up.primaryBox.right, down.primaryBox.right, 0.01f)

        val space = specs.first { it.id == KeyboardLayoutSpecs.SPACE_ID }
        assertTrue("ZH_US Spacebar should be wider than JIS Spacebar", space.widthUnits > 7.0f)
    }

    @Test
    fun zhUsKeysEmitStandardUsHidUsagesAndComplete41BopomofoLegends() {
        val controller = VirtualKeyboardController(KeyboardLayoutType.ZH_US)

        val expectedUsUsages = mapOf(
            "K_GRAVE" to HidUsage.GRAVE_ACCENT,
            "K_MINUS" to HidUsage.MINUS,
            "K_EQUAL" to HidUsage.EQUAL,
            "K_LBRACKET" to HidUsage.US_LEFT_BRACKET,
            "K_RBRACKET" to HidUsage.US_RIGHT_BRACKET,
            "K_BACKSLASH" to HidUsage.BACKSLASH,
            "K_SEMICOLON" to HidUsage.SEMICOLON,
            "K_APOSTROPHE" to HidUsage.APOSTROPHE,
            "K_COMMA" to HidUsage.COMMA,
            "K_PERIOD" to HidUsage.PERIOD,
            "K_SLASH" to HidUsage.SLASH,
            KeyboardLayoutSpecs.ENTER_ID to HidUsage.ENTER
        )
        for ((keyId, usage) in expectedUsUsages) {
            val spec = controller.specForId(keyId)
            assertNotNull("Missing ZH_US key $keyId", spec)
            val action = controller.onPointerDown(0, spec!!, 100L) as VirtualKeyboardAction.KeyTriggered
            assertEquals("HID usage mismatch for $keyId", usage, action.stroke.hidUsage)
            controller.onPointerUp(0, 120L)
        }

        val expectedBopomofo = setOf(
            "ㄅ", "ㄆ", "ㄇ", "ㄈ",
            "ㄉ", "ㄊ", "ㄋ", "ㄌ",
            "ㄍ", "ㄎ", "ㄏ",
            "ㄐ", "ㄑ", "ㄒ",
            "ㄓ", "ㄔ", "ㄕ", "ㄖ",
            "ㄗ", "ㄘ", "ㄙ",
            "ㄧ", "ㄨ", "ㄩ",
            "ㄚ", "ㄛ", "ㄜ", "ㄝ",
            "ㄞ", "ㄟ", "ㄠ", "ㄡ",
            "ㄢ", "ㄣ", "ㄤ", "ㄥ",
            "ㄦ",
            "ˊ", "ˇ", "ˋ", "˙"
        )
        val actualBopomofo = VirtualKeyboardLayoutBuilder
            .keySpecsFor(KeyboardLayoutType.ZH_US)
            .filter { it.role == KeyRole.NORMAL && it.staticSubLabel.isNotEmpty() }
            .map { it.staticSubLabel }
            .toSet()

        assertEquals(41, actualBopomofo.size)
        assertEquals(expectedBopomofo, actualBopomofo)
    }

    @Test
    fun switchingLayoutResetsModifiersAndResolvesStorageKeys() {
        assertEquals(KeyboardLayoutType.JIS, KeyboardLayoutType.fromStorageKey(null))
        assertEquals(KeyboardLayoutType.JIS, KeyboardLayoutType.fromStorageKey("UNKNOWN"))
        assertEquals(KeyboardLayoutType.JIS, KeyboardLayoutType.fromStorageKey("JIS"))
        assertEquals(KeyboardLayoutType.ZH_US, KeyboardLayoutType.fromStorageKey("ZH_US"))

        val controller = VirtualKeyboardController(KeyboardLayoutType.JIS)
        val shiftL = controller.specForId("SHIFT_L")!!
        controller.onPointerDown(0, shiftL, 100L)
        controller.onPointerUp(0, 140L)
        assertTrue(controller.isShiftActive)

        controller.setLayout(KeyboardLayoutType.ZH_US)
        assertEquals(KeyboardLayoutType.ZH_US, controller.layoutType)
        assertFalse("Modifiers must reset when switching layout", controller.isShiftActive)
        assertNotNull(controller.specForId("K_GRAVE"))
        assertEquals(null, controller.specForId("K_RO"))
    }

    @Test
    fun rightCtrlIsPlacedLeftOfLeftArrowOnBothLayoutsAndEmitsDistinctHidModifierBits() {
        for (layoutType in KeyboardLayoutType.entries) {
            val row5 = VirtualKeyboardLayoutBuilder.keySpecsFor(layoutType).filter { it.row == 5 }
            assertEquals("Row 5 should start with ALT_BOT in $layoutType", "ALT_BOT", row5.first().id)
            assertTrue("Old CTRL_BOT must be removed in $layoutType", row5.none { it.id == "CTRL_BOT" })

            val leftIdx = row5.indexOfFirst { it.id == "LEFT" }
            assertTrue("LEFT arrow must exist in $layoutType", leftIdx > 0)
            val rightCtrl = row5[leftIdx - 1]
            assertEquals("CTRL_R must be immediately left of LEFT in $layoutType", "CTRL_R", rightCtrl.id)
            assertEquals(KeyRole.MOD_RCTRL, rightCtrl.role)

            val controller = VirtualKeyboardController(layoutType)
            val leftCtrlSpec = controller.specForId("CTRL_HOME")!!
            val rightCtrlSpec = controller.specForId("CTRL_R")!!
            val keyA = controller.specForId("K_A")!!

            controller.onPointerDown(0, leftCtrlSpec, 100L)
            assertTrue(controller.isCtrlActive)
            assertFalse(controller.isRightCtrlActive)
            val leftChord = controller.onPointerDown(1, keyA, 120L) as VirtualKeyboardAction.KeyTriggered
            assertTrue(leftChord.stroke.ctrl)
            assertFalse(leftChord.stroke.rightCtrl)
            assertEquals(HidModifiers.LEFT_CTRL.toByte(), leftChord.stroke.toDownReport()[0])
            controller.onPointerUp(1, 140L)
            controller.onPointerUp(0, 160L)
            assertFalse(controller.isCtrlActive)

            controller.onPointerDown(0, rightCtrlSpec, 200L)
            controller.onPointerUp(0, 240L)
            assertTrue(controller.isRightCtrlActive)
            assertFalse(controller.isCtrlActive)
            val rightStroke = controller.onPointerDown(1, keyA, 280L) as VirtualKeyboardAction.KeyTriggered
            assertFalse(rightStroke.stroke.ctrl)
            assertTrue(rightStroke.stroke.rightCtrl)
            assertEquals(HidModifiers.RIGHT_CTRL.toByte(), rightStroke.stroke.toDownReport()[0])
            controller.onPointerUp(1, 300L)
            assertFalse("Right Ctrl one-shot should clear after key", controller.isRightCtrlActive)
        }
    }
}

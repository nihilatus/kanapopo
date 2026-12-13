package com.kobodeck.btkeyboard.keyboard

import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.kobodeck.btkeyboard.ui.OledColors
import kotlin.math.min

enum class KeyboardBtLedState {
    OFFLINE,
    STANDBY,
    CONNECTED
}

/**
 * Snapshot of visual state consumed by [VirtualKeyboardRenderer] during `onDraw`.
 */
data class KeyboardRenderState(
    val layoutType: KeyboardLayoutType,
    val btLedState: KeyboardBtLedState,
    val shiftOn: Boolean,
    val shiftLocked: Boolean,
    val ctrlOn: Boolean,
    val rightCtrlOn: Boolean,
    val altOn: Boolean,
    val exitArmed: Boolean,
    val isKeyPressed: (String) -> Boolean
)

/**
 * Dedicated Canvas renderer for the OLED low-glare virtual keyboard.
 * Decouples keycap painting and shared [OledColors] styling from touch handling and timers.
 */
class VirtualKeyboardRenderer(private val density: Float) {

    private fun dp(v: Float): Float = v * density

    private val tmpRect = RectF()
    private val enterPath = Path()
    private val cornerRadius = dp(6f)
    private val enterCornerEffect = CornerPathEffect(cornerRadius)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.1f)
    }
    private val enterFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        pathEffect = enterCornerEffect
    }
    private val enterBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.1f)
        pathEffect = enterCornerEffect
    }
    private val mainTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        textAlign = Paint.Align.LEFT
    }

    fun draw(canvas: Canvas, layout: VirtualKeyboardLayout?, state: KeyboardRenderState) {
        canvas.drawColor(OledColors.BACKGROUND)
        if (layout == null) return

        for (placed in layout.keys) {
            val spec = placed.spec
            val pressed = state.isKeyPressed(spec.id)

            when {
                spec.role == KeyRole.ENTER -> {
                    if (placed.secondaryBox != null) {
                        drawSteppedEnterKey(canvas, placed, pressed)
                    } else {
                        drawHorizontalEnterKey(canvas, placed.primaryBox, pressed)
                    }
                }
                spec.role == KeyRole.EXIT_BUTTON ->
                    drawExitKey(canvas, placed.primaryBox, pressed, state.exitArmed, state.layoutType)
                spec.id == KeyboardLayoutSpecs.ESC_ID ->
                    drawEscKeyWithBtLed(canvas, placed.primaryBox, pressed, state.btLedState)
                else ->
                    drawStandardKey(canvas, placed.primaryBox, spec, pressed, state)
            }
        }
    }

    private fun drawEscKeyWithBtLed(
        canvas: Canvas,
        box: KeyBox,
        pressed: Boolean,
        btLedState: KeyboardBtLedState
    ) {
        drawKeyBox(
            canvas = canvas,
            box = box,
            fill = if (pressed) OledColors.KEY_PRESSED_FILL else OledColors.KEY_FUNC_FILL,
            border = if (pressed) OledColors.KEY_PRESSED_BORDER else OledColors.KEY_FUNC_BORDER
        )

        mainTextPaint.textSize = (box.height * 0.36f).coerceIn(dp(9.5f), dp(14.5f))
        val label = "Esc"
        val textW = mainTextPaint.measureText(label)
        val ledRadius = min(box.height * 0.13f, dp(3.8f))
        val gap = dp(5.5f)
        val totalW = ledRadius * 2f + gap + textW
        val ledX = box.centerX - totalW * 0.5f + ledRadius
        val ledY = box.centerY

        when (btLedState) {
            KeyboardBtLedState.CONNECTED -> {
                fillPaint.color = OledColors.BT_LED_ONLINE_GLOW
                canvas.drawCircle(ledX, ledY, ledRadius * 1.75f, fillPaint)
                fillPaint.color = OledColors.ACCENT_BRIGHT
                canvas.drawCircle(ledX, ledY, ledRadius, fillPaint)
            }
            KeyboardBtLedState.STANDBY -> {
                fillPaint.color = OledColors.BT_LED_STANDBY_GLOW
                canvas.drawCircle(ledX, ledY, ledRadius * 1.75f, fillPaint)
                fillPaint.color = OledColors.KEY_MOD_ACTIVE_BORDER
                canvas.drawCircle(ledX, ledY, ledRadius, fillPaint)
            }
            KeyboardBtLedState.OFFLINE -> {
                fillPaint.color = OledColors.BT_LED_OFFLINE
                canvas.drawCircle(ledX, ledY, ledRadius, fillPaint)
                borderPaint.color = OledColors.BT_LED_OFFLINE_RING
                canvas.drawCircle(ledX, ledY, ledRadius + dp(0.6f), borderPaint)
            }
        }

        mainTextPaint.textAlign = Paint.Align.LEFT
        mainTextPaint.color = if (pressed) OledColors.KEY_TEXT_PRIMARY else OledColors.KEY_TEXT_FUNC
        val textY = box.centerY - (mainTextPaint.descent() + mainTextPaint.ascent()) * 0.5f
        canvas.drawText(label, ledX + ledRadius + gap, textY, mainTextPaint)
        mainTextPaint.textAlign = Paint.Align.CENTER
    }

    private fun drawExitKey(
        canvas: Canvas,
        box: KeyBox,
        pressed: Boolean,
        armed: Boolean,
        layoutType: KeyboardLayoutType
    ) {
        val fill = when {
            pressed -> OledColors.KEY_PRESSED_FILL
            armed -> OledColors.KEY_EXIT_ARMED_FILL
            else -> OledColors.KEY_EXIT_FILL
        }
        val border = when {
            pressed -> OledColors.KEY_PRESSED_BORDER
            armed -> OledColors.KEY_EXIT_ARMED_BORDER
            else -> OledColors.KEY_EXIT_BORDER
        }
        drawKeyBox(canvas, box, fill, border)

        mainTextPaint.color = if (armed) OledColors.KEY_EXIT_ARMED_TEXT else OledColors.KEY_EXIT_TEXT
        if (armed) {
            val armedTopText = if (layoutType == KeyboardLayoutType.ZH_US) "再按一次" else "もう一度"
            val armedBotText = if (layoutType == KeyboardLayoutType.ZH_US) "點擊返回" else "タップで戻る"
            mainTextPaint.textSize = (box.height * 0.32f).coerceIn(dp(8.5f), dp(12f))
            val y1 = box.top + box.height * 0.42f - (mainTextPaint.descent() + mainTextPaint.ascent()) * 0.5f
            canvas.drawText(armedTopText, box.centerX, y1, mainTextPaint)

            subTextPaint.textAlign = Paint.Align.CENTER
            subTextPaint.color = OledColors.KEY_EXIT_ARMED_TEXT
            subTextPaint.textSize = (box.height * 0.25f).coerceIn(dp(7.5f), dp(10f))
            val y2 = box.top + box.height * 0.76f - (subTextPaint.descent() + subTextPaint.ascent()) * 0.5f
            canvas.drawText(armedBotText, box.centerX, y2, subTextPaint)
        } else {
            val idleText = if (layoutType == KeyboardLayoutType.ZH_US) "✕ 返回" else "✕ 戻る"
            mainTextPaint.textSize = (box.height * 0.36f).coerceIn(dp(9.5f), dp(13.5f))
            val textY = box.centerY - (mainTextPaint.descent() + mainTextPaint.ascent()) * 0.5f
            canvas.drawText(idleText, box.centerX, textY, mainTextPaint)
        }
    }

    private fun drawHorizontalEnterKey(canvas: Canvas, box: KeyBox, pressed: Boolean) {
        drawKeyBox(
            canvas = canvas,
            box = box,
            fill = if (pressed) OledColors.KEY_PRESSED_FILL else OledColors.KEY_FUNC_FILL,
            border = if (pressed) OledColors.KEY_PRESSED_BORDER else OledColors.KEY_FUNC_BORDER
        )

        mainTextPaint.textSize = (box.height * 0.30f).coerceIn(dp(10.5f), dp(15f))
        subTextPaint.textSize = (box.height * 0.32f).coerceIn(dp(10.5f), dp(15.5f))

        val enterWord = "Enter"
        val glyph = "⏎"
        val wordW = mainTextPaint.measureText(enterWord)
        val glyphW = subTextPaint.measureText(glyph)
        val gap = dp(5f)
        val startX = box.centerX - (wordW + gap + glyphW) * 0.5f

        mainTextPaint.textAlign = Paint.Align.LEFT
        mainTextPaint.color = OledColors.KEY_TEXT_PRIMARY
        val wordY = box.centerY - (mainTextPaint.descent() + mainTextPaint.ascent()) * 0.5f
        canvas.drawText(enterWord, startX, wordY, mainTextPaint)
        mainTextPaint.textAlign = Paint.Align.CENTER

        subTextPaint.textAlign = Paint.Align.LEFT
        subTextPaint.color = OledColors.KEY_TEXT_DIM
        val glyphY = box.centerY - (subTextPaint.descent() + subTextPaint.ascent()) * 0.5f
        canvas.drawText(glyph, startX + wordW + gap, glyphY, subTextPaint)
    }

    private fun drawSteppedEnterKey(canvas: Canvas, placed: PlacedKey, pressed: Boolean) {
        val top = placed.primaryBox
        val bot = placed.secondaryBox ?: top

        enterPath.reset()
        enterPath.moveTo(top.left, top.top)
        enterPath.lineTo(top.right, top.top)
        enterPath.lineTo(bot.right, bot.bottom)
        enterPath.lineTo(bot.left, bot.bottom)
        enterPath.lineTo(bot.left, top.bottom)
        enterPath.lineTo(top.left, top.bottom)
        enterPath.close()

        enterFillPaint.color = if (pressed) OledColors.KEY_PRESSED_FILL else OledColors.KEY_FUNC_FILL
        enterBorderPaint.color = if (pressed) OledColors.KEY_PRESSED_BORDER else OledColors.KEY_FUNC_BORDER
        canvas.drawPath(enterPath, enterFillPaint)
        canvas.drawPath(enterPath, enterBorderPaint)

        val stemCenterX = (bot.left + top.right) * 0.5f
        val fullCenterY = (top.top + bot.bottom) * 0.5f

        mainTextPaint.color = OledColors.KEY_TEXT_PRIMARY
        mainTextPaint.textSize = (top.height * 0.32f).coerceIn(dp(11f), dp(15f))
        canvas.drawText("Enter", stemCenterX, fullCenterY - dp(4f), mainTextPaint)

        subTextPaint.textAlign = Paint.Align.CENTER
        subTextPaint.color = OledColors.KEY_TEXT_DIM
        subTextPaint.textSize = (top.height * 0.34f).coerceIn(dp(11f), dp(16f))
        canvas.drawText("⏎", stemCenterX, fullCenterY + dp(14f), subTextPaint)
    }

    private fun drawStandardKey(
        canvas: Canvas,
        box: KeyBox,
        spec: KeySpec,
        pressed: Boolean,
        state: KeyboardRenderState
    ) {
        val isShiftKey = spec.role == KeyRole.MOD_SHIFT
        val isModLit = (isShiftKey && state.shiftOn) ||
            (spec.role == KeyRole.MOD_CTRL && state.ctrlOn) ||
            (spec.role == KeyRole.MOD_RCTRL && state.rightCtrlOn) ||
            (spec.role == KeyRole.MOD_ALT && state.altOn)

        val (bgFill, bgBorder) = when {
            pressed -> OledColors.KEY_PRESSED_FILL to OledColors.KEY_PRESSED_BORDER
            isShiftKey && state.shiftLocked -> OledColors.KEY_MOD_LOCKED_FILL to OledColors.KEY_MOD_LOCKED_BORDER
            isModLit -> OledColors.KEY_MOD_ACTIVE_FILL to OledColors.KEY_MOD_ACTIVE_BORDER
            spec.role == KeyRole.NORMAL -> OledColors.KEY_NORMAL_FILL to OledColors.KEY_NORMAL_BORDER
            else -> OledColors.KEY_FUNC_FILL to OledColors.KEY_FUNC_BORDER
        }
        drawKeyBox(canvas, box, bgFill, bgBorder)

        if (isModLit) {
            fillPaint.color = OledColors.KEY_MOD_LOCKED_BORDER
            canvas.drawCircle(box.right - dp(7f), box.top + dp(7f), dp(2.4f), fillPaint)
        }

        val hasShiftLegend = spec.shiftLabel.isNotEmpty()
        val subLegend = spec.visibleSubLegend(state.layoutType == KeyboardLayoutType.JIS)

        if (spec.role == KeyRole.NORMAL && hasShiftLegend) {
            drawDualLegendKeyText(canvas, box, spec, subLegend, state.shiftOn, state.layoutType)
            return
        }

        if (spec.role == KeyRole.NORMAL && !hasShiftLegend && subLegend.isNotEmpty()) {
            drawLetterWithSubLegendText(canvas, box, spec, subLegend)
            return
        }

        if (spec.row == 0 && subLegend.isNotEmpty()) {
            drawFunctionKeyWithHint(canvas, box, spec, subLegend)
            return
        }

        val displayLabel = when {
            isShiftKey && state.shiftLocked -> "⇧ LOCK"
            spec.id == KeyboardLayoutSpecs.SPACE_ID -> {
                if (state.layoutType == KeyboardLayoutType.JIS) "空白 / 変換" else "Space"
            }
            else -> spec.mainLabel
        }

        mainTextPaint.color = when {
            isModLit -> OledColors.WARN_TEXT
            spec.id == KeyboardLayoutSpecs.SPACE_ID -> OledColors.KEY_TEXT_DIM
            spec.role == KeyRole.NORMAL -> OledColors.KEY_TEXT_PRIMARY
            else -> OledColors.KEY_TEXT_FUNC
        }

        val sizeRatio = when {
            spec.row == 0 -> 0.36f
            spec.role == KeyRole.NORMAL && displayLabel.length == 1 -> 0.38f
            displayLabel.length >= 4 -> 0.26f
            else -> 0.30f
        }
        mainTextPaint.textSize = (box.height * sizeRatio).coerceIn(dp(9.5f), dp(18f))
        val centerTextY = box.centerY - (mainTextPaint.descent() + mainTextPaint.ascent()) * 0.5f
        canvas.drawText(displayLabel, box.centerX, centerTextY, mainTextPaint)

        if (spec.id == "K_F" || spec.id == "K_J") {
            drawHomingBar(canvas, box, bottomInsetDp = 6.5f)
        }
    }

    private fun drawDualLegendKeyText(
        canvas: Canvas,
        box: KeyBox,
        spec: KeySpec,
        subLegend: String,
        shiftOn: Boolean,
        layoutType: KeyboardLayoutType
    ) {
        subTextPaint.textAlign = Paint.Align.LEFT
        subTextPaint.textSize = (box.height * 0.27f).coerceIn(dp(9.5f), dp(13.5f))
        subTextPaint.color = if (shiftOn) OledColors.WARN_TEXT else OledColors.KEY_TEXT_DIM
        val topY = box.top + dp(4f) - subTextPaint.ascent()
        canvas.drawText(spec.shiftLabel, box.left + dp(6.5f), topY, subTextPaint)

        mainTextPaint.textAlign = Paint.Align.LEFT
        mainTextPaint.textSize = (box.height * 0.34f).coerceIn(dp(11.5f), dp(16.5f))
        mainTextPaint.color = if (shiftOn) OledColors.KEY_TEXT_DIM else OledColors.KEY_TEXT_PRIMARY
        val botY = box.bottom - dp(5.5f) - mainTextPaint.descent()
        canvas.drawText(spec.mainLabel, box.left + dp(7f), botY, mainTextPaint)
        mainTextPaint.textAlign = Paint.Align.CENTER

        if (subLegend.isNotEmpty()) {
            val isBopomofoTone = subLegend == "ˊ" || subLegend == "ˇ" || subLegend == "ˋ" || subLegend == "˙"
            subTextPaint.textAlign = Paint.Align.RIGHT
            subTextPaint.textSize = when {
                isBopomofoTone -> (box.height * 0.30f).coerceIn(dp(10.5f), dp(15f))
                layoutType == KeyboardLayoutType.ZH_US -> (box.height * 0.26f).coerceIn(dp(9.5f), dp(13f))
                else -> (box.height * 0.23f).coerceIn(dp(8.5f), dp(11.5f))
            }
            subTextPaint.color = OledColors.KEY_TEXT_HINT
            val hintY = box.bottom - dp(5.5f) - subTextPaint.descent()
            canvas.drawText(subLegend, box.right - dp(5.5f), hintY, subTextPaint)
        }
    }

    private fun drawLetterWithSubLegendText(
        canvas: Canvas,
        box: KeyBox,
        spec: KeySpec,
        subLegend: String
    ) {
        mainTextPaint.textAlign = Paint.Align.LEFT
        mainTextPaint.textSize = (box.height * 0.34f).coerceIn(dp(11.5f), dp(16.5f))
        mainTextPaint.color = OledColors.KEY_TEXT_PRIMARY
        val topY = box.top + dp(4.5f) - mainTextPaint.ascent()
        canvas.drawText(spec.mainLabel, box.left + dp(7f), topY, mainTextPaint)
        mainTextPaint.textAlign = Paint.Align.CENTER

        subTextPaint.textAlign = Paint.Align.RIGHT
        subTextPaint.textSize = (box.height * 0.28f).coerceIn(dp(10f), dp(14f))
        subTextPaint.color = OledColors.KEY_TEXT_HINT
        val botY = box.bottom - dp(6f) - subTextPaint.descent()
        canvas.drawText(subLegend, box.right - dp(6f), botY, subTextPaint)

        if (spec.id == "K_F" || spec.id == "K_J") {
            drawHomingBar(canvas, box, bottomInsetDp = 4.2f)
        }
    }

    private fun drawFunctionKeyWithHint(
        canvas: Canvas,
        box: KeyBox,
        spec: KeySpec,
        subLegend: String
    ) {
        mainTextPaint.color = OledColors.KEY_TEXT_FUNC
        mainTextPaint.textSize = (box.height * 0.31f).coerceIn(dp(8.5f), dp(11.5f))
        val y1 = box.top + box.height * 0.38f - (mainTextPaint.descent() + mainTextPaint.ascent()) * 0.5f
        canvas.drawText(spec.mainLabel, box.centerX, y1, mainTextPaint)

        subTextPaint.textAlign = Paint.Align.CENTER
        subTextPaint.color = OledColors.KEY_TEXT_HINT
        subTextPaint.textSize = (box.height * 0.26f).coerceIn(dp(7.5f), dp(10f))
        val y2 = box.top + box.height * 0.75f - (subTextPaint.descent() + subTextPaint.ascent()) * 0.5f
        canvas.drawText(subLegend, box.centerX, y2, subTextPaint)
    }

    private fun drawKeyBox(canvas: Canvas, box: KeyBox, fill: Int, border: Int) {
        tmpRect.set(box.left, box.top, box.right, box.bottom)
        fillPaint.color = fill
        borderPaint.color = border
        canvas.drawRoundRect(tmpRect, cornerRadius, cornerRadius, fillPaint)
        canvas.drawRoundRect(tmpRect, cornerRadius, cornerRadius, borderPaint)
    }

    private fun drawHomingBar(canvas: Canvas, box: KeyBox, bottomInsetDp: Float) {
        fillPaint.color = OledColors.KEY_HOMING_BAR
        val barW = min(box.width * 0.26f, dp(13f))
        val barH = dp(2f)
        val barTop = box.bottom - dp(bottomInsetDp)
        tmpRect.set(box.centerX - barW * 0.5f, barTop, box.centerX + barW * 0.5f, barTop + barH)
        canvas.drawRoundRect(tmpRect, barH * 0.5f, barH * 0.5f, fillPaint)
    }
}

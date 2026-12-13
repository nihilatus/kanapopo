package com.kobodeck.btkeyboard.keyboard

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.kobodeck.btkeyboard.hid.HidKeyStroke
import com.kobodeck.btkeyboard.settings.KeyboardTiming
import com.kobodeck.btkeyboard.ui.OledColors

/**
 * Fullscreen OLED low-glare virtual touch keyboard view supporting JIS 109A and
 * Traditional Chinese (US ANSI + Bopomofo) layouts.
 *
 * Delegates geometry and multi-touch state to [VirtualKeyboardController],
 * and Canvas painting to [VirtualKeyboardRenderer].
 */
class VirtualKeyboardView(
    context: Context,
    private val onKeyStroke: (HidKeyStroke) -> Unit,
    private val onRequestExit: () -> Unit
) : View(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val controller = VirtualKeyboardController()
    private val renderer = VirtualKeyboardRenderer(density)
    private var cachedLayout: VirtualKeyboardLayout? = null

    private var safeInsetLeft = 0f
    private var safeInsetTop = 0f
    private var safeInsetRight = 0f
    private var safeInsetBottom = 0f

    var layoutType: KeyboardLayoutType = KeyboardLayoutType.JIS
        set(value) {
            if (field != value) {
                field = value
                cancelAllTimers()
                controller.setLayout(value)
                rebuildLayout()
                invalidate()
            }
        }

    var btLedState: KeyboardBtLedState = KeyboardBtLedState.OFFLINE
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val repeatTasks = HashMap<Int, Runnable>(4)
    private val exitHoldTasks = HashMap<Int, Runnable>(2)
    private val exitDisarmRefreshRunnable = Runnable { invalidate() }

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isHapticFeedbackEnabled = true
        setBackgroundColor(OledColors.BACKGROUND)

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val nextL = cutout.left.toFloat()
            val nextT = cutout.top.toFloat()
            val nextR = cutout.right.toFloat()
            val nextB = cutout.bottom.toFloat()
            if (nextL != safeInsetLeft || nextT != safeInsetTop || nextR != safeInsetRight || nextB != safeInsetBottom) {
                safeInsetLeft = nextL
                safeInsetTop = nextT
                safeInsetRight = nextR
                safeInsetBottom = nextB
                rebuildLayout()
                invalidate()
            }
            insets
        }
    }

    fun resetState() {
        cancelAllTimers()
        controller.reset()
        invalidate()
    }

    fun armExitWarningFromBackGesture() {
        val now = SystemClock.uptimeMillis()
        val exitSpec = controller.specForId(KeyboardLayoutSpecs.EXIT_ID) ?: return
        controller.onPointerDown(pointerId = -99, keySpec = exitSpec, nowMs = now)
        controller.onPointerUp(pointerId = -99, nowMs = now + 10L)
        scheduleExitDisarmRefresh()
        invalidate()
    }

    fun isExitCurrentlyArmed(): Boolean =
        controller.isExitArmed(SystemClock.uptimeMillis())

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildLayout()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
    }

    override fun onDetachedFromWindow() {
        cancelAllTimers()
        super.onDetachedFromWindow()
    }

    private fun rebuildLayout() {
        if (width <= 0 || height <= 0) return
        val basePadH = dp(6f)
        val basePadV = dp(5f)
        cachedLayout = VirtualKeyboardLayoutBuilder.computeLayout(
            widthPx = width.toFloat(),
            heightPx = height.toFloat(),
            padLeftPx = safeInsetLeft + basePadH,
            padTopPx = safeInsetTop + basePadV,
            padRightPx = safeInsetRight + basePadH,
            padBottomPx = safeInsetBottom + basePadV,
            gapPx = dp(4f),
            layoutType = layoutType
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val renderState = KeyboardRenderState(
            layoutType = layoutType,
            btLedState = btLedState,
            shiftOn = controller.isShiftActive,
            shiftLocked = controller.isShiftLocked,
            ctrlOn = controller.isCtrlActive,
            rightCtrlOn = controller.isRightCtrlActive,
            altOn = controller.isAltActive,
            exitArmed = controller.isExitArmed(SystemClock.uptimeMillis()),
            isKeyPressed = controller::isKeyPressed
        )
        renderer.draw(canvas, cachedLayout, renderState)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val layout = cachedLayout ?: return true
        val nowMs = SystemClock.uptimeMillis()

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                val hit = layout.hitTest(event.getX(idx), event.getY(idx))
                if (hit != null) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    val action = controller.onPointerDown(pointerId, hit.spec, nowMs)
                    handleControllerAction(pointerId, hit.spec, action, isDown = true)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pointerId = event.getPointerId(idx)
                cancelPointerTimers(pointerId)
                val action = controller.onPointerUp(pointerId, nowMs)
                handleControllerAction(pointerId, null, action, isDown = false)
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    performClick()
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelAllTimers()
                controller.onAllPointersCancelled()
                invalidate()
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun handleControllerAction(
        pointerId: Int,
        downSpec: KeySpec?,
        action: VirtualKeyboardAction,
        isDown: Boolean
    ) {
        when (action) {
            VirtualKeyboardAction.None -> {
                if (isDown && downSpec?.role == KeyRole.EXIT_BUTTON) {
                    scheduleExitLongPress(pointerId)
                }
            }
            VirtualKeyboardAction.ModifierChanged -> Unit
            is VirtualKeyboardAction.KeyTriggered -> {
                onKeyStroke(action.stroke)
                if (isDown && action.repeatable) {
                    scheduleKeyRepeat(pointerId)
                }
            }
            VirtualKeyboardAction.ExitArmed -> scheduleExitDisarmRefresh()
            VirtualKeyboardAction.RequestExit -> {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                cancelAllTimers()
                controller.reset()
                onRequestExit()
            }
        }
    }

    private fun scheduleExitDisarmRefresh() {
        removeCallbacks(exitDisarmRefreshRunnable)
        postDelayed(
            exitDisarmRefreshRunnable,
            KeyboardTiming.EXIT_CONFIRM_WINDOW_MS + KeyboardTiming.EXIT_DISARM_REFRESH_BUFFER_MS
        )
    }

    private fun scheduleKeyRepeat(pointerId: Int) {
        cancelRepeatTimer(pointerId)
        val task = object : Runnable {
            override fun run() {
                val tick = controller.onRepeatTick(pointerId)
                if (tick is VirtualKeyboardAction.KeyTriggered) {
                    onKeyStroke(tick.stroke)
                    postDelayed(this, KeyboardTiming.REPEAT_INTERVAL_MS)
                } else {
                    repeatTasks.remove(pointerId)
                }
            }
        }
        repeatTasks[pointerId] = task
        postDelayed(task, KeyboardTiming.INITIAL_REPEAT_DELAY_MS)
    }

    private fun scheduleExitLongPress(pointerId: Int) {
        cancelExitHoldTimer(pointerId)
        val task = Runnable {
            exitHoldTasks.remove(pointerId)
            val res = controller.onCheckExitLongPress(pointerId, SystemClock.uptimeMillis())
            if (res == VirtualKeyboardAction.RequestExit) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                cancelAllTimers()
                controller.reset()
                invalidate()
                onRequestExit()
            }
        }
        exitHoldTasks[pointerId] = task
        postDelayed(task, KeyboardTiming.EXIT_LONG_PRESS_MS)
    }

    private fun cancelRepeatTimer(pointerId: Int) {
        repeatTasks.remove(pointerId)?.let { removeCallbacks(it) }
    }

    private fun cancelExitHoldTimer(pointerId: Int) {
        exitHoldTasks.remove(pointerId)?.let { removeCallbacks(it) }
    }

    private fun cancelPointerTimers(pointerId: Int) {
        cancelRepeatTimer(pointerId)
        cancelExitHoldTimer(pointerId)
    }

    private fun cancelAllTimers() {
        for (r in repeatTasks.values) removeCallbacks(r)
        repeatTasks.clear()
        for (r in exitHoldTasks.values) removeCallbacks(r)
        exitHoldTasks.clear()
        removeCallbacks(exitDisarmRefreshRunnable)
    }
}

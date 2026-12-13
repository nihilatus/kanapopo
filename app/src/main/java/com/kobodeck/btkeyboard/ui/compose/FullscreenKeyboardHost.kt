package com.kobodeck.btkeyboard.ui.compose

import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.kobodeck.btkeyboard.hid.HidKeyStroke
import com.kobodeck.btkeyboard.keyboard.KeyboardBtLedState
import com.kobodeck.btkeyboard.keyboard.KeyboardLayoutType
import com.kobodeck.btkeyboard.keyboard.VirtualKeyboardView
import com.kobodeck.btkeyboard.ui.KeyboardTopBarUiState
import com.kobodeck.btkeyboard.ui.UiTone
import com.kobodeck.btkeyboard.ui.theme.JetBrainsMonoFontFamily
import com.kobodeck.btkeyboard.ui.theme.KoboDeckThemeTokens

/**
 * Fullscreen Compose host embedding the low-latency multi-touch Canvas [VirtualKeyboardView]
 * with a slim OLED single-line live BLE + TX diagnostic strip along the top edge.
 *
 * Uses a conditional [BackHandler] so Android 14/15 Predictive Back works natively while on
 * the control panel, while protecting users from accidental back-gesture exits during typing.
 */
@Composable
fun FullscreenKeyboardHost(
    isVisible: Boolean = true,
    layoutType: KeyboardLayoutType,
    btLedState: KeyboardBtLedState,
    topBarState: KeyboardTopBarUiState,
    onKeyStroke: (HidKeyStroke) -> Unit,
    onRequestExit: () -> Unit
) {
    val latestOnKeyStroke by rememberUpdatedState(onKeyStroke)
    val latestOnRequestExit by rememberUpdatedState(onRequestExit)
    var keyboardViewRef by remember { mutableStateOf<VirtualKeyboardView?>(null) }

    BackHandler(enabled = isVisible) {
        val view = keyboardViewRef
        if (view != null && !view.isExitCurrentlyArmed()) {
            view.armExitWarningFromBackGesture()
        } else {
            latestOnRequestExit()
        }
    }

    LaunchedEffect(isVisible) {
        if (!isVisible) {
            keyboardViewRef?.resetState()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            keyboardViewRef?.resetState()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("fullscreen_keyboard_host")
    ) {
        KeyboardTxDiagnosticBar(state = topBarState)

        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            factory = { ctx ->
                VirtualKeyboardView(
                    context = ctx,
                    onKeyStroke = { stroke -> latestOnKeyStroke(stroke) },
                    onRequestExit = { latestOnRequestExit() }
                ).also { created ->
                    created.layoutType = layoutType
                    created.btLedState = btLedState
                    created.visibility = if (isVisible) View.VISIBLE else View.GONE
                    keyboardViewRef = created
                }
            },
            update = { view ->
                view.layoutType = layoutType
                view.btLedState = btLedState
                val targetVisibility = if (isVisible) View.VISIBLE else View.GONE
                if (view.visibility != targetVisibility) {
                    view.visibility = targetVisibility
                }
            }
        )
    }
}

@Composable
private fun KeyboardTxDiagnosticBar(state: KeyboardTopBarUiState) {
    val ext = KoboDeckThemeTokens.colors
    val dotColor = when (state.connectionTone) {
        UiTone.ACTIVE -> ext.activeBright
        UiTone.WARN -> ext.warnBorder
        UiTone.DANGER -> ext.dangerBorder
        UiTone.NEUTRAL -> ext.statusOffline
    }
    val textColor = when (state.txTone) {
        UiTone.ACTIVE -> ext.activeContent
        UiTone.WARN -> ext.warnContent
        UiTone.DANGER -> ext.dangerContent
        UiTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ext.surfaceCard)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .testTag("keyboard_tx_status_bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = state.combinedLine,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    lineHeight = 14.sp
                ),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = ext.cardBorder)
    }
}

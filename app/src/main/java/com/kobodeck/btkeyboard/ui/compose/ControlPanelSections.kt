package com.kobodeck.btkeyboard.ui.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kobodeck.btkeyboard.R
import com.kobodeck.btkeyboard.hid.BlePowerOnReconnectMode
import com.kobodeck.btkeyboard.keyboard.KeyboardLayoutType
import com.kobodeck.btkeyboard.ui.AdvertisingSectionUiState
import com.kobodeck.btkeyboard.ui.HostListSectionUiState
import com.kobodeck.btkeyboard.ui.HostRowUiState
import com.kobodeck.btkeyboard.ui.KeyboardLauncherUiState
import com.kobodeck.btkeyboard.ui.PillUiState
import com.kobodeck.btkeyboard.ui.PowerSectionUiState
import com.kobodeck.btkeyboard.ui.ReportMapProgressUiState
import com.kobodeck.btkeyboard.ui.StatusActionBanner
import com.kobodeck.btkeyboard.ui.StatusDotTone
import com.kobodeck.btkeyboard.ui.StatusSectionUiState
import com.kobodeck.btkeyboard.ui.TxStatusUiState
import com.kobodeck.btkeyboard.ui.UiTone
import com.kobodeck.btkeyboard.ui.theme.JetBrainsMonoFontFamily
import com.kobodeck.btkeyboard.ui.theme.KoboDeckThemeTokens

@Composable
private fun toneContentColor(tone: UiTone): Color {
    val ext = KoboDeckThemeTokens.colors
    return when (tone) {
        UiTone.ACTIVE -> ext.activeContent
        UiTone.WARN -> ext.warnContent
        UiTone.DANGER -> ext.dangerContent
        UiTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
private fun toneContainerColor(tone: UiTone): Color {
    val ext = KoboDeckThemeTokens.colors
    return when (tone) {
        UiTone.ACTIVE -> ext.activeContainer
        UiTone.WARN -> ext.warnContainer
        UiTone.DANGER -> ext.dangerContainer
        UiTone.NEUTRAL -> ext.surfaceInset
    }
}

@Composable
private fun toneBorderColor(tone: UiTone): Color {
    val ext = KoboDeckThemeTokens.colors
    return when (tone) {
        UiTone.ACTIVE -> ext.activeBright
        UiTone.WARN -> ext.warnBorder
        UiTone.DANGER -> ext.dangerBorder
        UiTone.NEUTRAL -> ext.cardBorder
    }
}

@Composable
fun PinnedKeyboardLauncherHeader(
    state: KeyboardLauncherUiState,
    onLaunchKeyboard: (KeyboardLayoutType) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp)
    ) {
        KeyboardLayoutCard(
            state = state,
            onLaunchKeyboard = onLaunchKeyboard
        )
    }
}

@Composable
fun KeyboardLayoutCard(
    state: KeyboardLauncherUiState,
    onLaunchKeyboard: (KeyboardLayoutType) -> Unit
) {
    val ext = KoboDeckThemeTokens.colors
    val badgeContainer = toneContainerColor(state.modeBadgeTone)
    val badgeBorder = toneBorderColor(state.modeBadgeTone)
    val badgeContent = toneContentColor(state.modeBadgeTone)

    // Direct-launch keyboard layout card
    OutlinedCard(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ext.pinnedCard),
        border = BorderStroke(1.dp, ext.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.section_keyboard_layout),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(badgeContainer)
                        .border(1.dp, badgeBorder, RoundedCornerShape(999.dp))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                        .testTag("keyboard_mode_badge"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(badgeContent)
                    )
                    Text(
                        text = state.modeBadgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val layouts = listOf(
                KeyboardLayoutType.JIS to Triple(
                    stringResource(R.string.layout_jis_label),
                    stringResource(R.string.layout_jis_content_desc),
                    "layout_jis_button"
                ),
                KeyboardLayoutType.ZH_US to Triple(
                    stringResource(R.string.layout_zh_us_label),
                    stringResource(R.string.layout_zh_us_content_desc),
                    "layout_zh_us_button"
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                layouts.forEach { (layoutType, meta) ->
                    val (label, cd, tag) = meta
                    val isLastSelected = state.selectedLayout == layoutType
                    val containerColor = if (isLastSelected) ext.activeContainer else ext.surfaceCard
                    val borderColor = if (isLastSelected) ext.activeBorder else ext.cardBorder
                    val contentColor = if (isLastSelected) ext.activeContent else MaterialTheme.colorScheme.onSurface
                    val iconTint = if (isLastSelected) ext.activeBright else MaterialTheme.colorScheme.onSurfaceVariant

                    Surface(
                        onClick = { onLaunchKeyboard(layoutType) },
                        shape = RoundedCornerShape(12.dp),
                        color = containerColor,
                        border = BorderStroke(if (isLastSelected) 1.2.dp else 1.dp, borderColor),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 54.dp)
                            .testTag(tag)
                            .semantics { contentDescription = cd }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Keyboard,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                                color = contentColor,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StatusDiagnosticsCard(
    state: StatusSectionUiState,
    permissionPermanentlyDenied: Boolean,
    animatePulse: Boolean = true,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onEnableBluetooth: () -> Unit
) {
    val ext = KoboDeckThemeTokens.colors
    val dotColor by animateColorAsState(
        targetValue = when (state.dotTone) {
            StatusDotTone.CONNECTED -> ext.activeBright
            StatusDotTone.STANDBY -> ext.warnBorder
            StatusDotTone.OFFLINE -> ext.statusOffline
        },
        animationSpec = tween(220),
        label = "status_dot_color"
    )

    val pulseAlpha = if (animatePulse && state.dotTone == StatusDotTone.STANDBY) {
        val transition = rememberInfiniteTransition(label = "status_pulse")
        transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850),
                repeatMode = RepeatMode.Reverse
            ),
            label = "status_pulse_alpha"
        ).value
    } else {
        1.0f
    }

    OutlinedCard(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ext.surfaceCard),
        border = BorderStroke(
            width = 1.dp,
            color = if (state.dotTone == StatusDotTone.CONNECTED) ext.activeBorder else ext.cardBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .alpha(pulseAlpha)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (state.detail.isNotEmpty()) {
                Text(
                    text = state.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(
                visible = state.diagnostics.visible,
                enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(180))
            ) {
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DiagnosticSignalRow(pill = state.diagnostics.advertisingPill)
                    DiagnosticSignalRow(pill = state.diagnostics.protocolModePill)
                    DiagnosticSignalRow(pill = state.diagnostics.reportSubPill)
                    DiagnosticSignalRow(pill = state.diagnostics.bootSubPill)
                    ReportMapProgressInset(progress = state.diagnostics.reportMapProgress)
                    TxDiagnosticsInset(txStatus = state.diagnostics.txStatus)

                    state.diagnostics.telemetryText?.let { telemetry ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = ext.activeBright,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = telemetry,
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.activeContent
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = state.actionBanner != StatusActionBanner.NONE) {
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isSettingsRecovery =
                        state.actionBanner == StatusActionBanner.REQUEST_PERMISSIONS && permissionPermanentlyDenied

                    if (isSettingsRecovery) {
                        Text(
                            text = stringResource(R.string.permission_permanently_denied_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.warnContent
                        )
                    }

                    Button(
                        onClick = {
                            when {
                                isSettingsRecovery -> onOpenAppSettings()
                                state.actionBanner == StatusActionBanner.REQUEST_PERMISSIONS -> onRequestPermissions()
                                state.actionBanner == StatusActionBanner.ENABLE_BLUETOOTH -> onEnableBluetooth()
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.warnContainer,
                            contentColor = ext.warnContent
                        ),
                        border = BorderStroke(1.dp, ext.warnBorder),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag(
                                when {
                                    isSettingsRecovery -> "open_app_settings_button"
                                    state.actionBanner == StatusActionBanner.REQUEST_PERMISSIONS -> "request_permissions_button"
                                    else -> "enable_bluetooth_button"
                                }
                            )
                    ) {
                        Icon(
                            imageVector = when {
                                isSettingsRecovery -> Icons.Rounded.Settings
                                state.actionBanner == StatusActionBanner.REQUEST_PERMISSIONS -> Icons.AutoMirrored.Rounded.BluetoothSearching
                                else -> Icons.Rounded.Bluetooth
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isSettingsRecovery) {
                                stringResource(R.string.action_open_app_settings)
                            } else {
                                state.actionBannerText
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticSignalRow(pill: PillUiState, modifier: Modifier = Modifier) {
    val container = toneContainerColor(pill.tone)
    val border = toneBorderColor(pill.tone)
    val content = toneContentColor(pill.tone)
    val dotColor = if (pill.tone == UiTone.NEUTRAL) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        content
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(container)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .then(
                        if (pill.tone == UiTone.NEUTRAL) {
                            Modifier.border(1.4.dp, dotColor, CircleShape)
                        } else {
                            Modifier.background(dotColor)
                        }
                    )
            )
            Text(
                text = pill.label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp
                ),
                color = content
            )
        }
        if (pill.description.isNotEmpty()) {
            Text(
                text = pill.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp)
            )
        }
    }
}

@Composable
private fun ReportMapProgressInset(progress: ReportMapProgressUiState) {
    val ext = KoboDeckThemeTokens.colors
    val animatedRatio by animateFloatAsState(
        targetValue = progress.ratio.coerceIn(0f, 1f),
        animationSpec = tween(250),
        label = "report_map_ratio"
    )
    val container = toneContainerColor(progress.tone)
    val border = toneBorderColor(progress.tone)
    val content = toneContentColor(progress.tone)
    val barColor = when (progress.tone) {
        UiTone.ACTIVE -> ext.activeBright
        UiTone.WARN -> ext.warnBorder
        else -> ext.activeBorder
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(container)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.report_map_progress_label),
                style = MaterialTheme.typography.labelMedium,
                color = content,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = progress.valueText,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = content
            )
        }
        LinearProgressIndicator(
            progress = { animatedRatio },
            color = barColor,
            trackColor = ext.progressTrack,
            strokeCap = StrokeCap.Round,
            drawStopIndicator = {},
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
        if (progress.description.isNotEmpty()) {
            Text(
                text = progress.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TxDiagnosticsInset(txStatus: TxStatusUiState) {
    val container = toneContainerColor(txStatus.tone)
    val border = toneBorderColor(txStatus.tone)
    val content = toneContentColor(txStatus.tone)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(container)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("control_panel_tx_status"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SwapVert,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = txStatus.text,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        if (txStatus.description.isNotEmpty()) {
            Text(
                text = txStatus.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerReconnectCard(
    state: PowerSectionUiState,
    onTogglePower: (Boolean) -> Unit,
    onSelectReconnectMode: (BlePowerOnReconnectMode) -> Unit
) {
    val ext = KoboDeckThemeTokens.colors
    val borderColor by animateColorAsState(
        targetValue = if (state.cardBorderTone == UiTone.WARN) ext.warnBorder else ext.cardBorder,
        animationSpec = tween(220),
        label = "power_card_border"
    )

    OutlinedCard(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ext.surfaceCard),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        enabled = state.switchEnabled,
                        role = Role.Switch
                    ) { onTogglePower(!state.switchChecked) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = null,
                    tint = if (state.switchChecked) ext.activeBright else ext.warnBorder,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.section_keyboard_power),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = state.powerHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = toneContentColor(state.powerHintTone)
                    )
                }
                val switchDesc = stringResource(R.string.switch_keyboard_power_desc)
                Switch(
                    checked = state.switchChecked,
                    onCheckedChange = onTogglePower,
                    enabled = state.switchEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ext.activeContent,
                        checkedTrackColor = ext.activeBorder,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = ext.progressTrack,
                        uncheckedBorderColor = ext.cardBorder
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("keyboard_power_switch")
                        .semantics { contentDescription = switchDesc }
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = ext.cardBorder
            )

            Text(
                text = stringResource(R.string.section_reconnect_policy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))

            val modes = listOf(
                BlePowerOnReconnectMode.ADVERTISE_ONLY to Triple(
                    stringResource(R.string.reconnect_advertise_only),
                    stringResource(R.string.reconnect_advertise_only_desc),
                    "reconnect_advertise_only_button"
                ),
                BlePowerOnReconnectMode.ADVERTISE_AND_CONNECT_LAST_HOST to Triple(
                    stringResource(R.string.reconnect_advertise_and_connect),
                    stringResource(R.string.reconnect_advertise_and_connect_desc),
                    "reconnect_active_button"
                )
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, (mode, meta) ->
                    val (label, cd, tag) = meta
                    val selected = state.reconnectMode == mode
                    SegmentedButton(
                        selected = selected,
                        onClick = { onSelectReconnectMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = ext.activeContainer,
                            activeContentColor = ext.activeContent,
                            activeBorderColor = ext.activeBorder,
                            inactiveContainerColor = ext.surfaceInset,
                            inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            inactiveBorderColor = ext.cardBorder
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(tag)
                            .semantics { contentDescription = cd }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = state.reconnectModeHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun AdvertisingSection(
    state: AdvertisingSectionUiState,
    onToggleAdvertising: (Boolean) -> Unit,
    onDisconnectHost: () -> Unit
) {
    val ext = KoboDeckThemeTokens.colors
    val cardContainer by animateColorAsState(
        targetValue = if (state.cardActive) ext.activeContainer else ext.surfaceCard,
        animationSpec = tween(220),
        label = "adv_card_container"
    )
    val cardBorder by animateColorAsState(
        targetValue = if (state.cardActive) ext.activeBorder else ext.cardBorder,
        animationSpec = tween(220),
        label = "adv_card_border"
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedCard(
            onClick = { if (state.switchEnabled) onToggleAdvertising(!state.switchChecked) },
            enabled = state.switchEnabled,
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.outlinedCardColors(
                containerColor = cardContainer,
                disabledContainerColor = ext.surfaceCard
            ),
            border = BorderStroke(1.dp, cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CellTower,
                    contentDescription = null,
                    tint = if (state.cardActive) ext.activeBright else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.section_ble_advertising),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = state.hintText,
                        style = MaterialTheme.typography.bodySmall,
                        color = toneContentColor(state.hintTone)
                    )
                }
                val switchDesc = stringResource(R.string.switch_ble_advertising_desc)
                Switch(
                    checked = state.switchChecked,
                    onCheckedChange = onToggleAdvertising,
                    enabled = state.switchEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ext.activeContent,
                        checkedTrackColor = ext.activeBorder,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = ext.progressTrack,
                        uncheckedBorderColor = ext.cardBorder
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("ble_advertising_switch")
                        .semantics { contentDescription = switchDesc }
                )
            }
        }

        AnimatedVisibility(
            visible = state.showDisconnectButton,
            enter = fadeIn(tween(180)) + expandVertically(tween(200)),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(180))
        ) {
            Button(
                onClick = onDisconnectHost,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ext.dangerContainer,
                    contentColor = ext.dangerContent
                ),
                border = BorderStroke(1.dp, ext.dangerBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("disconnect_host_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.LinkOff,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_disconnect_host),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
fun HostListSection(
    state: HostListSectionUiState,
    onRefreshHosts: () -> Unit,
    onOpenKeyboard: () -> Unit,
    onConnectHost: (String) -> Unit
) {
    val ext = KoboDeckThemeTokens.colors

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.section_bonded_hosts),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            val refreshDesc = stringResource(R.string.action_refresh_hosts_desc)
            TextButton(
                onClick = onRefreshHosts,
                colors = ButtonDefaults.textButtonColors(contentColor = ext.activeContent),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("refresh_hosts_button")
                    .semantics { contentDescription = refreshDesc }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.action_refresh_hosts),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)
                )
            }
        }

        if (state.rows.isEmpty()) {
            OutlinedCard(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.outlinedCardColors(containerColor = ext.surfaceCard),
                border = BorderStroke(1.dp, ext.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BluetoothDisabled,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = state.emptyMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            state.rows.forEach { host ->
                HostRowCard(
                    host = host,
                    onClick = {
                        if (host.isConnected) onOpenKeyboard() else onConnectHost(host.address)
                    }
                )
            }
        }
    }
}

@Composable
private fun HostRowCard(
    host: HostRowUiState,
    onClick: () -> Unit
) {
    val ext = KoboDeckThemeTokens.colors
    val container = if (host.isConnected) ext.activeContainer else ext.surfaceCard
    val border = if (host.isConnected) ext.activeBorder else ext.cardBorder

    OutlinedCard(
        onClick = onClick,
        enabled = host.isInteractive,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = container,
            disabledContainerColor = ext.surfaceCard.copy(alpha = 0.7f)
        ),
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (host.isInteractive) 1.0f else 0.65f)
            .testTag("host_row_${host.address}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (host.isConnected) Icons.Rounded.BluetoothConnected else Icons.Rounded.Devices,
                contentDescription = null,
                tint = if (host.isConnected) ext.activeBright else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = host.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                    color = if (host.isConnected) ext.activeContent else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = host.subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = host.actionLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                color = when {
                    !host.isInteractive -> MaterialTheme.colorScheme.onSurfaceVariant
                    host.isConnected -> ext.activeContent
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }
}

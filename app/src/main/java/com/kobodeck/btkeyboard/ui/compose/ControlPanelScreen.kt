package com.kobodeck.btkeyboard.ui.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kobodeck.btkeyboard.R
import com.kobodeck.btkeyboard.hid.BlePowerOnReconnectMode
import com.kobodeck.btkeyboard.keyboard.KeyboardLayoutType
import com.kobodeck.btkeyboard.ui.MainScreenUiState
import com.kobodeck.btkeyboard.ui.theme.KoboDeckThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlPanelScreen(
    uiState: MainScreenUiState,
    onRequestPermissions: () -> Unit,
    onConfirmPermissionRationale: () -> Unit,
    onDismissPermissionRationale: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onLaunchKeyboard: (KeyboardLayoutType) -> Unit,
    onToggleKeyboardPower: (Boolean) -> Unit,
    onSelectPowerOnReconnectMode: (BlePowerOnReconnectMode) -> Unit,
    onToggleBleAdvertising: (Boolean) -> Unit,
    onOpenEditDeviceName: () -> Unit,
    onDismissEditDeviceName: () -> Unit,
    onApplyDeviceName: (String?) -> Unit,
    onResetDeviceName: () -> Unit,
    onOpenKeyboard: () -> Unit,
    onConnectHost: (String) -> Unit,
    onDisconnectHost: () -> Unit,
    onRefreshHosts: () -> Unit,
    onOpenPrivacyInfo: () -> Unit,
    onDismissPrivacyInfo: () -> Unit
) {
    val ext = KoboDeckThemeTokens.colors
    val panel = uiState.controlPanel
    val scrollState = rememberScrollState()
    val isGated = panel.scrollAreaGate.isLocked
    var lastLockedGate by remember { mutableStateOf(panel.scrollAreaGate) }
    if (isGated) {
        lastLockedGate = panel.scrollAreaGate
    }
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    val pinnedDividerColor by animateColorAsState(
        targetValue = if (isScrolled && !isGated) MaterialTheme.colorScheme.outline else ext.cardBorder,
        animationSpec = tween(180),
        label = "pinned_section_divider_color"
    )
    val scrollAreaContentAlpha by animateFloatAsState(
        targetValue = if (isGated) 0.45f else 1f,
        animationSpec = tween(200),
        label = "scroll_area_gate_alpha"
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ext.pinnedSurface,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    val renameDesc = stringResource(
                        R.string.action_edit_device_name_desc,
                        panel.deviceName.displayName
                    )
                    Surface(
                        onClick = onOpenEditDeviceName,
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Transparent,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_device_name_button")
                            .semantics { contentDescription = renameDesc }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = panel.deviceName.displayName,
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                actions = {
                    val privacyDesc = stringResource(R.string.privacy_button_content_desc)
                    Surface(
                        onClick = onOpenPrivacyInfo,
                        shape = RoundedCornerShape(20.dp),
                        color = ext.pinnedCard,
                        border = BorderStroke(1.dp, ext.cardBorder),
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("privacy_info_button")
                            .semantics { contentDescription = privacyDesc }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = ext.activeBright,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.privacy_chip_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ext.pinnedSurface),
                contentAlignment = Alignment.TopCenter
            ) {
                PinnedKeyboardLauncherHeader(
                    state = panel.keyboardLauncher,
                    onLaunchKeyboard = onLaunchKeyboard,
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                )
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = pinnedDividerColor
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxSize()
                        .alpha(scrollAreaContentAlpha)
                        .then(
                            if (isGated) Modifier.clearAndSetSemantics {} else Modifier
                        )
                        .verticalScrollbar(
                            scrollState = scrollState,
                            enabled = !isGated,
                            trackColor = ext.scrollbarTrack,
                            thumbColor = ext.scrollbarThumb,
                            activeThumbColor = ext.scrollbarThumbActive
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState, enabled = !isGated)
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StatusDiagnosticsCard(
                            state = panel.status,
                            permissionPermanentlyDenied = uiState.permissionPermanentlyDenied,
                            animatePulse = !uiState.inKeyboardMode,
                            onRequestPermissions = onRequestPermissions,
                            onOpenAppSettings = onOpenAppSettings,
                            onEnableBluetooth = onEnableBluetooth
                        )

                        PowerReconnectCard(
                            state = panel.power,
                            onTogglePower = onToggleKeyboardPower,
                            onSelectReconnectMode = onSelectPowerOnReconnectMode
                        )

                        AdvertisingSection(
                            state = panel.advertising,
                            onToggleAdvertising = onToggleBleAdvertising,
                            onDisconnectHost = onDisconnectHost
                        )

                        HostListSection(
                            state = panel.hostList,
                            onRefreshHosts = onRefreshHosts,
                            onOpenKeyboard = onOpenKeyboard,
                            onConnectHost = onConnectHost
                        )
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = isGated,
                    enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.96f, animationSpec = tween(200)),
                    exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.98f, animationSpec = tween(180)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    BluetoothGateOverlay(
                        state = lastLockedGate,
                        permissionPermanentlyDenied = uiState.permissionPermanentlyDenied,
                        onEnableBluetooth = onEnableBluetooth,
                        onRequestPermissions = onRequestPermissions,
                        onOpenAppSettings = onOpenAppSettings
                    )
                }
            }
        }
    }

    if (uiState.showEditDeviceNameDialog) {
        EditDeviceNameDialog(
            currentCustomName = uiState.currentCustomDeviceName,
            renameError = panel.deviceName.renameError,
            onApply = onApplyDeviceName,
            onReset = onResetDeviceName,
            onDismiss = onDismissEditDeviceName
        )
    }

    if (uiState.showPermissionRationaleDialog) {
        PermissionRationaleDialog(
            onConfirm = onConfirmPermissionRationale,
            onDismiss = onDismissPermissionRationale
        )
    }

    if (uiState.showPrivacyDialog) {
        PrivacyInfoDialog(onDismiss = onDismissPrivacyInfo)
    }
}

private fun Modifier.verticalScrollbar(
    scrollState: ScrollState,
    enabled: Boolean = true,
    trackColor: Color,
    thumbColor: Color,
    activeThumbColor: Color,
    width: Dp = 4.dp,
    endInset: Dp = 4.dp,
    verticalPadding: Dp = 10.dp,
    minThumbHeight: Dp = 36.dp
): Modifier = composed {
    val currentThumbColor by animateColorAsState(
        targetValue = if (scrollState.isScrollInProgress) activeThumbColor else thumbColor,
        animationSpec = tween(durationMillis = 160),
        label = "vertical_scrollbar_thumb_color"
    )

    drawWithContent {
        drawContent()
        if (!enabled) return@drawWithContent

        val maxScroll = scrollState.maxValue
        val viewportHeight = scrollState.viewportSize
        if (maxScroll <= 0 || maxScroll == Int.MAX_VALUE || viewportHeight <= 0) {
            return@drawWithContent
        }

        val vPadPx = verticalPadding.toPx()
        val trackHeight = (size.height - vPadPx * 2f).coerceAtLeast(0f)
        if (trackHeight <= 0f) return@drawWithContent

        val barWidthPx = width.toPx()
        val barLeftPx = size.width - endInset.toPx() - barWidthPx
        val cornerRadius = CornerRadius(barWidthPx / 2f, barWidthPx / 2f)

        val totalContentHeight = (maxScroll + viewportHeight).toFloat()
        val minThumbPx = minThumbHeight.toPx().coerceAtMost(trackHeight)
        val thumbHeightPx = ((viewportHeight / totalContentHeight) * trackHeight)
            .coerceIn(minThumbPx, trackHeight)
        val scrollFraction = (scrollState.value.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f)
        val thumbTopPx = vPadPx + scrollFraction * (trackHeight - thumbHeightPx)

        // Subtle track rail
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(x = barLeftPx, y = vPadPx),
            size = Size(width = barWidthPx, height = trackHeight),
            cornerRadius = cornerRadius
        )

        // Scroll thumb
        drawRoundRect(
            color = currentThumbColor,
            topLeft = Offset(x = barLeftPx, y = thumbTopPx),
            size = Size(width = barWidthPx, height = thumbHeightPx),
            cornerRadius = cornerRadius
        )
    }
}

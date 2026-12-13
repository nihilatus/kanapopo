package com.kobodeck.btkeyboard.ui.compose

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kobodeck.btkeyboard.R
import com.kobodeck.btkeyboard.ui.ScrollAreaGateKind
import com.kobodeck.btkeyboard.ui.ScrollAreaGateUiState
import com.kobodeck.btkeyboard.ui.theme.KoboDeckThemeTokens

/**
 * Semi-transparent scrim and centered guidance card that locks the lower scrollable
 * BLE control area whenever Bluetooth is off, permissions are missing, or BLE HID
 * peripheral mode is unsupported.
 */
@Composable
fun BluetoothGateOverlay(
    state: ScrollAreaGateUiState,
    permissionPermanentlyDenied: Boolean,
    onEnableBluetooth: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = KoboDeckThemeTokens.colors
    val isSettingsRecovery =
        state.kind == ScrollAreaGateKind.PERMISSION_REQUIRED && permissionPermanentlyDenied

    val iconTint = when (state.kind) {
        ScrollAreaGateKind.BLUETOOTH_OFF -> ext.ctaBorder
        ScrollAreaGateKind.PERMISSION_REQUIRED -> ext.warnBorder
        ScrollAreaGateKind.UNSUPPORTED -> ext.dangerBorder
        ScrollAreaGateKind.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val iconBadgeColor = when (state.kind) {
        ScrollAreaGateKind.BLUETOOTH_OFF -> ext.ctaContainerStart.copy(alpha = 0.65f)
        ScrollAreaGateKind.PERMISSION_REQUIRED -> ext.warnContainer
        ScrollAreaGateKind.UNSUPPORTED -> ext.dangerContainer
        ScrollAreaGateKind.NONE -> ext.surfaceInset
    }
    val cardBorderColor = when (state.kind) {
        ScrollAreaGateKind.BLUETOOTH_OFF -> ext.ctaBorder.copy(alpha = 0.7f)
        ScrollAreaGateKind.PERMISSION_REQUIRED -> ext.warnBorder.copy(alpha = 0.8f)
        ScrollAreaGateKind.UNSUPPORTED -> ext.dangerBorder.copy(alpha = 0.8f)
        ScrollAreaGateKind.NONE -> ext.cardBorder
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("bluetooth_gate_overlay"),
        contentAlignment = Alignment.Center
    ) {
        // Full-area translucent scrim consuming all pointer events so underlying cards cannot scroll or be tapped
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ext.gateScrim)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
        )

        OutlinedCard(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = ext.pinnedSurface),
            border = BorderStroke(1.2.dp, cardBorderColor),
            modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .testTag("bluetooth_gate_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(iconBadgeColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            isSettingsRecovery -> Icons.Rounded.Settings
                            state.kind == ScrollAreaGateKind.PERMISSION_REQUIRED ->
                                Icons.AutoMirrored.Rounded.BluetoothSearching
                            else -> Icons.Rounded.BluetoothDisabled
                        },
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (isSettingsRecovery) {
                    Text(
                        text = stringResource(R.string.permission_permanently_denied_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.warnContent,
                        textAlign = TextAlign.Center
                    )
                }

                if (state.kind == ScrollAreaGateKind.BLUETOOTH_OFF ||
                    state.kind == ScrollAreaGateKind.PERMISSION_REQUIRED
                ) {
                    val isBluetoothOff = state.kind == ScrollAreaGateKind.BLUETOOTH_OFF
                    val buttonContainer = if (isBluetoothOff) ext.ctaContainerEnd else ext.warnContainer
                    val buttonContent = if (isBluetoothOff) ext.ctaContent else ext.warnContent
                    val buttonBorder = if (isBluetoothOff) ext.ctaBorder else ext.warnBorder
                    val buttonTag = when {
                        isBluetoothOff -> "gate_enable_bluetooth_button"
                        isSettingsRecovery -> "gate_open_app_settings_button"
                        else -> "gate_request_permissions_button"
                    }
                    val buttonLabel = if (isSettingsRecovery) {
                        stringResource(R.string.action_open_app_settings)
                    } else {
                        state.actionLabel
                    }

                    Button(
                        onClick = {
                            when {
                                isBluetoothOff -> onEnableBluetooth()
                                isSettingsRecovery -> onOpenAppSettings()
                                else -> onRequestPermissions()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = buttonContainer,
                            contentColor = buttonContent
                        ),
                        border = BorderStroke(1.dp, buttonBorder),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag(buttonTag)
                    ) {
                        Icon(
                            imageVector = when {
                                isBluetoothOff -> Icons.Rounded.Bluetooth
                                isSettingsRecovery -> Icons.Rounded.Settings
                                else -> Icons.AutoMirrored.Rounded.BluetoothSearching
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = buttonLabel,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

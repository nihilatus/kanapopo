package com.kobodeck.btkeyboard.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kobodeck.btkeyboard.R
import com.kobodeck.btkeyboard.hid.BluetoothNamePolicy
import com.kobodeck.btkeyboard.ui.theme.JetBrainsMonoFontFamily
import com.kobodeck.btkeyboard.ui.theme.KoboDeckThemeTokens

@Composable
fun EditDeviceNameDialog(
    currentCustomName: String?,
    renameError: String? = null,
    onApply: (String?) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val ext = KoboDeckThemeTokens.colors
    val effectiveName = currentCustomName?.takeIf { it.isNotBlank() }
        ?: BluetoothNamePolicy.DEFAULT_KEYBOARD_NAME
    var draft by rememberSaveable(effectiveName) {
        mutableStateOf(effectiveName)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ext.surfaceCard,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Badge,
                contentDescription = null,
                tint = ext.activeBright
            )
        },
        title = {
            Text(
                text = stringResource(R.string.dialog_device_name_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.dialog_device_name_desc, BluetoothNamePolicy.MAX_NAME_LENGTH),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { incoming ->
                        draft = incoming.replace("\n", "").take(BluetoothNamePolicy.MAX_NAME_LENGTH)
                    },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.dialog_device_name_placeholder),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    supportingText = {
                        Text(
                            text = stringResource(
                                R.string.dialog_device_name_counter,
                                draft.length,
                                BluetoothNamePolicy.MAX_NAME_LENGTH
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ext.activeBright,
                        unfocusedBorderColor = ext.cardBorder,
                        cursorColor = ext.activeBright
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("device_name_input")
                )
                if (!renameError.isNullOrBlank()) {
                    Text(
                        text = renameError,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.warnContent
                    )
                }
                if (effectiveName != BluetoothNamePolicy.DEFAULT_KEYBOARD_NAME) {
                    TextButton(
                        onClick = onReset,
                        modifier = Modifier.testTag("device_name_reset_button")
                    ) {
                        Text(
                            text = stringResource(R.string.action_restore_default_name),
                            color = ext.warnContent
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onApply(draft) },
                modifier = Modifier.testTag("device_name_apply_button")
            ) {
                Text(
                    text = stringResource(R.string.action_apply),
                    color = ext.activeBright
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("device_name_cancel_button")
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun PermissionRationaleDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val ext = KoboDeckThemeTokens.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ext.surfaceCard,
        icon = {
            Icon(
                imageVector = Icons.Rounded.BluetoothConnected,
                contentDescription = null,
                tint = ext.activeBright
            )
        },
        title = {
            Text(
                text = stringResource(R.string.dialog_permission_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Text(
                text = stringResource(R.string.dialog_permission_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("permission_rationale_confirm_button")
            ) {
                Text(
                    text = stringResource(R.string.dialog_permission_confirm),
                    color = ext.activeBright
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("permission_rationale_dismiss_button")
            ) {
                Text(text = stringResource(R.string.dialog_permission_later))
            }
        }
    )
}

@Composable
fun PrivacyInfoDialog(onDismiss: () -> Unit) {
    val ext = KoboDeckThemeTokens.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ext.surfaceCard,
        icon = {
            Icon(
                imageVector = Icons.Rounded.VerifiedUser,
                contentDescription = null,
                tint = ext.activeBright
            )
        },
        title = {
            Text(
                text = stringResource(R.string.dialog_privacy_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Text(
                text = stringResource(R.string.dialog_privacy_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("privacy_dialog_close_button")
            ) {
                Text(
                    text = stringResource(R.string.action_close),
                    color = ext.activeBright
                )
            }
        }
    )
}

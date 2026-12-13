package com.kobodeck.btkeyboard

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kobodeck.btkeyboard.keyboard.KeyboardLayoutType
import com.kobodeck.btkeyboard.ui.ControlPanelViewModel
import com.kobodeck.btkeyboard.ui.compose.ControlPanelScreen
import com.kobodeck.btkeyboard.ui.compose.FullscreenKeyboardHost
import com.kobodeck.btkeyboard.ui.theme.KoboDeckTheme

class MainActivity : ComponentActivity() {

    private val viewModel: ControlPanelViewModel by viewModels()
    private var lastAppliedKeyboardMode: Boolean? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = viewModel.hasRequiredPermissions()
        val deniedPerms = results.filterValues { !it }.keys
        val shouldShowRationale = deniedPerms.any { perm ->
            ActivityCompat.shouldShowRequestPermissionRationale(this, perm)
        }
        viewModel.onPermissionRequestCompleted(
            allGranted = allGranted,
            shouldShowRationale = shouldShowRationale
        )
    }

    private val enableBtLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onBluetoothEnableResult()
    }

    private val btStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_ON -> viewModel.onBluetoothTurnedOn()
                        BluetoothAdapter.STATE_TURNING_OFF,
                        BluetoothAdapter.STATE_OFF -> viewModel.onBluetoothTurnedOff()
                    }
                }
                BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED -> {
                    val localName = intent.getStringExtra(BluetoothAdapter.EXTRA_LOCAL_NAME)
                    viewModel.onLocalNameChanged(localName)
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java
                    )
                    val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                    viewModel.onBondStateChanged(device, bondState)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        // Use fast crossfade rotation instead of Android's slower default screenshot-spin animation
        window.attributes = window.attributes.apply {
            rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_CROSSFADE
        }

        registerBluetoothReceiver()

        setContent {
            KoboDeckTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                var keyboardHostWarmed by remember { mutableStateOf(false) }

                LaunchedEffect(Unit) {
                    keyboardHostWarmed = true
                }

                LaunchedEffect(uiState.inKeyboardMode) {
                    if (uiState.inKeyboardMode) {
                        keyboardHostWarmed = true
                    }
                    applyKeyboardWindowMode(uiState.inKeyboardMode)
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    // Keep ControlPanelScreen composed while hidden so returning from keyboard is instant
                    // and zero measurement/layout occurs on the control panel during Landscape rotation.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .keepComposedWhenHidden(hidden = uiState.inKeyboardMode)
                    ) {
                        ControlPanelScreen(
                            uiState = uiState,
                            onRequestPermissions = ::handlePermissionRequestClick,
                            onConfirmPermissionRationale = {
                                viewModel.confirmPermissionRationale()
                                launchSystemPermissionPrompt()
                            },
                            onDismissPermissionRationale = viewModel::dismissPermissionRationale,
                            onOpenAppSettings = ::openAppSettings,
                            onEnableBluetooth = ::requestEnableBluetooth,
                            onLaunchKeyboard = ::openKeyboardWithLayoutImmediate,
                            onToggleKeyboardPower = { enabled ->
                                if (!viewModel.setKeyboardPower(enabled)) {
                                    handlePermissionRequestClick()
                                }
                            },
                            onSelectPowerOnReconnectMode = viewModel::setPowerOnReconnectMode,
                            onToggleBleAdvertising = { enable ->
                                if (!viewModel.setBleAdvertisingEnabled(enable)) {
                                    handlePermissionRequestClick()
                                }
                            },
                            onOpenEditDeviceName = viewModel::openEditDeviceNameDialog,
                            onDismissEditDeviceName = viewModel::dismissEditDeviceNameDialog,
                            onApplyDeviceName = viewModel::applyCustomDeviceName,
                            onResetDeviceName = viewModel::resetCustomDeviceName,
                            onOpenKeyboard = { setKeyboardModeImmediate(true) },
                            onConnectHost = viewModel::connectToHost,
                            onDisconnectHost = viewModel::disconnectCurrentHost,
                            onRefreshHosts = viewModel::refreshHosts,
                            onOpenPrivacyInfo = viewModel::openPrivacyDialog,
                            onDismissPrivacyInfo = viewModel::dismissPrivacyDialog
                        )
                    }

                    // Pre-warm FullscreenKeyboardHost after the initial frame and keep it mounted
                    // so opening and re-opening the virtual keyboard avoids AndroidView re-inflation.
                    if (keyboardHostWarmed || uiState.inKeyboardMode) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .keepComposedWhenHidden(hidden = !uiState.inKeyboardMode)
                        ) {
                            FullscreenKeyboardHost(
                                isVisible = uiState.inKeyboardMode,
                                layoutType = uiState.layoutType,
                                btLedState = uiState.btLedState,
                                topBarState = uiState.controlPanel.keyboardTopBar,
                                onKeyStroke = viewModel::sendKeyStroke,
                                onRequestExit = { setKeyboardModeImmediate(false) }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onHostResumed()
        applySystemBarsImmersive(viewModel.uiState.value.inKeyboardMode)
    }

    override fun onPause() {
        viewModel.onHostPaused()
        super.onPause()
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(btStateReceiver)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun registerBluetoothReceiver() {
        ContextCompat.registerReceiver(
            this,
            btStateReceiver,
            IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun setKeyboardModeImmediate(enabled: Boolean) {
        applyKeyboardWindowMode(enabled)
        viewModel.setKeyboardMode(enabled)
    }

    private fun openKeyboardWithLayoutImmediate(layout: KeyboardLayoutType) {
        applyKeyboardWindowMode(true)
        viewModel.openKeyboardWithLayout(layout)
    }

    private fun applyKeyboardWindowMode(keyboardMode: Boolean) {
        if (lastAppliedKeyboardMode == keyboardMode) return
        lastAppliedKeyboardMode = keyboardMode

        val isCompactHandheld = resources.configuration.smallestScreenWidthDp < 600 && !isInMultiWindowMode
        if (keyboardMode) {
            if (isCompactHandheld) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        applySystemBarsImmersive(keyboardMode)
    }

    private fun applySystemBarsImmersive(immersive: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (immersive) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun handlePermissionRequestClick() {
        if (viewModel.uiState.value.permissionPermanentlyDenied) {
            openAppSettings()
            return
        }
        if (viewModel.openPermissionRationaleOrRequest()) {
            launchSystemPermissionPrompt()
        }
    }

    private fun launchSystemPermissionPrompt() {
        val perms = viewModel.requiredPermissions()
        if (perms.isNotEmpty()) {
            permissionLauncher.launch(perms)
        } else {
            viewModel.onHostResumed()
        }
    }

    private fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        )
        startActivity(intent)
    }

    @SuppressLint("MissingPermission")
    private fun requestEnableBluetooth() {
        if (!viewModel.hasRequiredPermissions()) {
            handlePermissionRequestClick()
            return
        }
        enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
    }
}

private fun Modifier.keepComposedWhenHidden(hidden: Boolean): Modifier =
    this
        .layout { measurable, constraints ->
            if (hidden) {
                layout(0, 0) {}
            } else {
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            }
        }
        .then(if (hidden) Modifier.clearAndSetSemantics {} else Modifier)

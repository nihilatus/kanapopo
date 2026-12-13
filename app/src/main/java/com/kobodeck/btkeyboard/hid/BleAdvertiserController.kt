package com.kobodeck.btkeyboard.hid

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.os.Handler
import android.os.ParcelUuid
import com.kobodeck.btkeyboard.settings.BleTiming

/**
 * Manages BLE Peripheral advertising for the HID Service UUID (`0x1812`),
 * including primary-ADV + scan-response name placement, tiered fallback when a device name
 * exceeds legacy 31-byte BLE packet limits, generation-guarded callbacks, and clean restarts
 * after disconnects or adapter name changes.
 */
class BleAdvertiserController(
    private val adapter: BluetoothAdapter?,
    private val mainHandler: Handler,
    private val hasPermissions: () -> Boolean,
    private val canAdvertiseNow: () -> Boolean,
    private val resolveAdapterName: () -> String?,
    private val onNotice: (String) -> Unit,
    private val onUnsupported: (String) -> Unit,
    private val onStateChanged: () -> Unit
) {
    @Volatile
    var isAdvertising: Boolean = false
        private set

    /**
     * The exact local Bluetooth adapter name embedded when the active BLE advertising session
     * succeeded, or `null` if not advertising or broadcasting without a local name.
     */
    @Volatile
    var lastAdvertisedName: String? = null
        private set

    @Volatile
    private var placementOverride: BleAdvertiseNamePlacement? = null

    @Volatile
    private var currentAdvertiser: BluetoothLeAdvertiser? = null

    @Volatile
    private var activeCallback: AdvertiseCallback? = null

    @Volatile
    private var activeGeneration: Int = 0

    @Volatile
    private var alreadyStartedRetried: Boolean = false

    private val delayedRestartRunnable = Runnable {
        if (canAdvertiseNow()) {
            start(waitForStopSettle = false)
        }
    }

    fun isPeripheralSupported(): Boolean {
        val advertiser = resolveAdvertiser()
        currentAdvertiser = advertiser
        return advertiser != null
    }

    fun resetNameFallback() {
        placementOverride = null
        alreadyStartedRetried = false
    }

    fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(delayedRestartRunnable)
        mainHandler.postDelayed(delayedRestartRunnable, delayMs)
    }

    fun cancelPendingRestart() {
        mainHandler.removeCallbacks(delayedRestartRunnable)
    }

    @SuppressLint("MissingPermission")
    fun start(waitForStopSettle: Boolean = false) {
        cancelPendingRestart()
        val btAdapter = adapter ?: return
        if (!hasPermissions() || !btAdapter.isEnabled) return

        val advertiser = resolveAdvertiser()
        if (advertiser == null) {
            isAdvertising = false
            lastAdvertisedName = null
            onUnsupported("此裝置不支援 BLE 廣播（Peripheral Mode）")
            onStateChanged()
            return
        }
        currentAdvertiser = advertiser

        val prevCallback = activeCallback
        if (prevCallback != null) {
            activeGeneration++
            activeCallback = null
            isAdvertising = false
            lastAdvertisedName = null
            try {
                advertiser.stopAdvertising(prevCallback)
            } catch (_: Throwable) {
            }
            if (waitForStopSettle) {
                scheduleRestart(BleTiming.ADVERTISE_STOP_SETTLE_DELAY_MS)
                return
            }
        }

        startInternal(advertiser)
    }

    @SuppressLint("MissingPermission")
    private fun startInternal(advertiser: BluetoothLeAdvertiser) {
        val snapshotName = resolveAdapterName()
        val placement = placementOverride ?: BluetoothNamePolicy.resolveAdvertiseNamePlacement(snapshotName)
        if (placement == BleAdvertiseNamePlacement.NONE && !snapshotName.isNullOrBlank()) {
            onNotice("藍牙名稱過長無法放入 BLE 廣播封包，已改用精簡廣播；建議點擊左上角名稱縮短為較短的英文名稱")
        }

        val includeInPrimary = placement == BleAdvertiseNamePlacement.PRIMARY_AND_SCAN_RESPONSE
        val includeInScanResponse = placement == BleAdvertiseNamePlacement.PRIMARY_AND_SCAN_RESPONSE ||
            placement == BleAdvertiseNamePlacement.SCAN_RESPONSE_ONLY

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build()

        // Primary ADV carries 16-bit HID Service UUID (0x1812) and, when <= 22 UTF-8 bytes,
        // the Complete Local Name so passive and active scanners both see the keyboard name immediately.
        val advData = AdvertiseData.Builder()
            .setIncludeDeviceName(includeInPrimary)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(BleHidGattProfile.UUID_HID_SERVICE))
            .build()

        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(includeInScanResponse)
            .setIncludeTxPowerLevel(false)
            .build()

        val generation = ++activeGeneration
        val callback = createAdvertiseCallback(
            advertiser = advertiser,
            generation = generation,
            attemptedName = snapshotName,
            attemptedPlacement = placement
        )
        activeCallback = callback

        try {
            advertiser.startAdvertising(settings, advData, scanResponse, callback)
        } catch (e: Throwable) {
            if (activeGeneration == generation) {
                activeCallback = null
                isAdvertising = false
                lastAdvertisedName = null
                onNotice("啟動 BLE 廣播失敗：${e.message ?: "未知錯誤"}")
                onStateChanged()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stop(clearAdvertiserRef: Boolean = false) {
        activeGeneration++
        cancelPendingRestart()
        val advertiser = currentAdvertiser ?: resolveAdvertiser()
        val callbackToStop = activeCallback
        activeCallback = null
        isAdvertising = false
        lastAdvertisedName = null
        if (advertiser != null && callbackToStop != null && hasPermissions()) {
            try {
                advertiser.stopAdvertising(callbackToStop)
            } catch (_: Throwable) {
            }
        }
        if (clearAdvertiserRef) {
            currentAdvertiser = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun resolveAdvertiser(): BluetoothLeAdvertiser? = try {
        adapter?.bluetoothLeAdvertiser
    } catch (_: Throwable) {
        null
    }

    private fun createAdvertiseCallback(
        advertiser: BluetoothLeAdvertiser,
        generation: Int,
        attemptedName: String?,
        attemptedPlacement: BleAdvertiseNamePlacement
    ): AdvertiseCallback = object : AdvertiseCallback() {

        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            if (generation != activeGeneration) return
            isAdvertising = true
            alreadyStartedRetried = false
            lastAdvertisedName = if (attemptedPlacement == BleAdvertiseNamePlacement.NONE) {
                null
            } else {
                attemptedName
            }
            if (attemptedPlacement != BleAdvertiseNamePlacement.NONE) {
                onNotice("")
            }
            onStateChanged()
        }

        @SuppressLint("MissingPermission")
        override fun onStartFailure(errorCode: Int) {
            if (generation != activeGeneration) return
            activeCallback = null

            if (errorCode == ADVERTISE_FAILED_DATA_TOO_LARGE) {
                val nextPlacement = BluetoothNamePolicy.fallbackPlacement(attemptedPlacement)
                if (nextPlacement != attemptedPlacement) {
                    placementOverride = nextPlacement
                    if (nextPlacement == BleAdvertiseNamePlacement.NONE) {
                        onNotice("藍牙名稱過長無法放入 BLE 廣播封包，已改用精簡廣播；建議點擊左上角名稱縮短為較短的英文名稱")
                    }
                    startInternal(advertiser)
                    onStateChanged()
                    return
                }
            }

            if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) {
                try {
                    advertiser.stopAdvertising(this)
                } catch (_: Throwable) {
                }
                if (!alreadyStartedRetried) {
                    alreadyStartedRetried = true
                    isAdvertising = false
                    lastAdvertisedName = null
                    scheduleRestart(BleTiming.ADVERTISE_ALREADY_STARTED_RETRY_DELAY_MS)
                    return
                }
                isAdvertising = true
                onStateChanged()
                return
            }

            isAdvertising = false
            lastAdvertisedName = null
            val message = when (errorCode) {
                ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "此裝置不支援 BLE 廣播（錯誤碼 FEATURE_UNSUPPORTED）"
                ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "系統 BLE 廣播配額已滿，請稍候重試"
                ADVERTISE_FAILED_INTERNAL_ERROR -> "藍牙堆疊內部錯誤，請嘗試重新開關藍牙"
                else -> "啟動 BLE 廣播失敗（錯誤碼 $errorCode）"
            }
            onNotice(message)
            onStateChanged()
        }
    }
}

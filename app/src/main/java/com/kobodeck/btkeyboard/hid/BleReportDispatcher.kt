package com.kobodeck.btkeyboard.hid

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothStatusCodes
import android.os.Build
import com.kobodeck.btkeyboard.settings.BleTiming
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Result of invoking Android's `BluetoothGattServer.notifyCharacteristicChanged(...)`
 * across API 33+ (`Int` status code) and API < 33 (`Boolean`).
 */
sealed class BleNotifyInvokeResult {
    data object Success : BleNotifyInvokeResult()
    data class Failed(val reasonCode: String) : BleNotifyInvokeResult()
}

/**
 * Pluggable transport wrapper around `BluetoothGattServer.notifyCharacteristicChanged`
 * so flow-control, Watchdog unlock, and TX diagnostics can be verified on the JVM.
 */
fun interface BleNotifyTransport {
    fun notify(
        server: BluetoothGattServer?,
        device: BluetoothDevice?,
        characteristic: BluetoothGattCharacteristic?,
        payload: ByteArray
    ): BleNotifyInvokeResult
}

object AndroidBleNotifyTransport : BleNotifyTransport {
    @SuppressLint("MissingPermission")
    override fun notify(
        server: BluetoothGattServer?,
        device: BluetoothDevice?,
        characteristic: BluetoothGattCharacteristic?,
        payload: ByteArray
    ): BleNotifyInvokeResult {
        if (server == null || device == null || characteristic == null) {
            return BleNotifyInvokeResult.Failed("NULL_TARGET")
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val code = server.notifyCharacteristicChanged(device, characteristic, false, payload)
                if (code == BluetoothStatusCodes.SUCCESS) {
                    BleNotifyInvokeResult.Success
                } else {
                    BleNotifyInvokeResult.Failed(formatStatusCode(code))
                }
            } else {
                @Suppress("DEPRECATION")
                characteristic.value = payload
                @Suppress("DEPRECATION")
                val ok = server.notifyCharacteristicChanged(device, characteristic, false)
                if (ok) BleNotifyInvokeResult.Success else BleNotifyInvokeResult.Failed("FALSE")
            }
        } catch (e: SecurityException) {
            BleNotifyInvokeResult.Failed("權限不足")
        } catch (e: Throwable) {
            BleNotifyInvokeResult.Failed(e.javaClass.simpleName)
        }
    }

    fun formatStatusCode(code: Int): String = when (code) {
        BluetoothStatusCodes.ERROR_BLUETOOTH_NOT_ENABLED -> "BT_OFF($code)"
        BluetoothStatusCodes.ERROR_BLUETOOTH_NOT_ALLOWED -> "NOT_ALLOWED($code)"
        BluetoothStatusCodes.ERROR_DEVICE_NOT_BONDED -> "NOT_BONDED($code)"
        BluetoothStatusCodes.ERROR_GATT_WRITE_NOT_ALLOWED -> "WRITE_DENIED($code)"
        BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY -> "BUSY($code)"
        BluetoothStatusCodes.ERROR_MISSING_BLUETOOTH_CONNECT_PERMISSION -> "NO_PERM($code)"
        BluetoothStatusCodes.ERROR_PROFILE_SERVICE_NOT_BOUND -> "NO_SERVICE($code)"
        BluetoothStatusCodes.ERROR_UNKNOWN -> "UNKNOWN($code)"
        else -> "CODE_$code"
    }
}

/**
 * Flow-controlled sequential keystroke report dispatcher over BLE GATT notifications.
 *
 * Key guarantees:
 * 1. Explicit clearable FIFO queue + generation token: disconnecting, switching hosts,
 *    turning off Bluetooth, or starting a fresh connection immediately flushes stale queued
 *    strokes, resets `isNotifying = false`, and clears pressed/modifier state to all `0x00`.
 * 2. Watchdog timeout protection (650ms default) around `onNotificationSent`: a missing
 *    Android BLE callback forcibly releases `isNotifying = false` and advances the queue.
 * 3. Best-Effort delivery when connected without CCCD, with explicit TX counters and last status.
 */
class BleReportDispatcher(
    private val hasPermissions: () -> Boolean,
    private val resolveDispatchContext: () -> DispatchResolution,
    private val onDiagnosticsChanged: (BleTxDiagnostics) -> Unit = {},
    private val transport: BleNotifyTransport = AndroidBleNotifyTransport,
    private val keyPressDurationMs: Long = BleTiming.KEY_PRESS_DURATION_MS,
    private val notificationTimeoutMs: Long = BleTiming.NOTIFICATION_WAIT_TIMEOUT_MS,
    private val retryDelayMs: Long = BleTiming.NOTIFICATION_RETRY_DELAY_MS
) {
    data class DispatchTarget(
        val device: BluetoothDevice?,
        val characteristics: List<BluetoothGattCharacteristic?>,
        val isBestEffortWithoutCccd: Boolean = false
    )

    data class DispatchContext(
        val server: BluetoothGattServer?,
        val targets: List<DispatchTarget>
    )

    sealed class DispatchResolution {
        data class Ready(val context: DispatchContext) : DispatchResolution()
        data class Blocked(val reason: String) : DispatchResolution()
    }

    private sealed class QueuedWork {
        data class KeyStroke(val downReport: ByteArray, val generation: Long) : QueuedWork()
        data class ReleaseAll(val generation: Long) : QueuedWork()
    }

    private class InFlightNotification(
        val generation: Long,
        val latch: CountDownLatch = CountDownLatch(1),
        @Volatile var callbackStatus: Int = BluetoothGatt.GATT_SUCCESS
    )

    private val queueLock = Any()
    private val pendingQueue = ArrayDeque<QueuedWork>()
    private var drainScheduled = false

    private val notificationLock = Any()
    private var inFlightNotification: InFlightNotification? = null

    private val generation = AtomicLong(0L)
    private val txSuccessCount = AtomicInteger(0)
    private val txFailureCount = AtomicInteger(0)

    @Volatile
    private var lastTxStatusText: String = "待命"

    @Volatile
    private var lastTxStatusKind: BleTxStatusKind = BleTxStatusKind.IDLE

    @Volatile
    private var executor: ExecutorService = newWorkerExecutor()

    @Volatile
    var isNotifying: Boolean = false
        private set

    @Volatile
    var lastInputReport: ByteArray = HidKeyboardDescriptor.EMPTY_INPUT_REPORT
        private set

    @Volatile
    var hasPressedKeys: Boolean = false
        private set

    val pendingQueueSize: Int
        get() = synchronized(queueLock) { pendingQueue.size }

    fun currentDiagnostics(): BleTxDiagnostics = BleTxDiagnostics(
        successCount = txSuccessCount.get(),
        failureCount = txFailureCount.get(),
        lastStatusText = lastTxStatusText,
        lastStatusKind = lastTxStatusKind
    )

    fun ensureActive() {
        synchronized(queueLock) {
            if (executor.isShutdown) {
                executor = newWorkerExecutor()
                drainScheduled = false
            }
        }
    }

    fun onNotificationSent(status: Int = BluetoothGatt.GATT_SUCCESS) {
        synchronized(notificationLock) {
            val active = inFlightNotification
            if (active != null) {
                active.callbackStatus = status
                inFlightNotification = null
                isNotifying = false
                active.latch.countDown()
            } else {
                isNotifying = false
            }
        }
    }

    fun recordBlocked(reason: String) {
        txFailureCount.incrementAndGet()
        lastTxStatusText = reason
        lastTxStatusKind = BleTxStatusKind.BLOCKED
        emitDiagnostics()
    }

    fun resetDiagnostics() {
        txSuccessCount.set(0)
        txFailureCount.set(0)
        lastTxStatusText = "待命"
        lastTxStatusKind = BleTxStatusKind.IDLE
        emitDiagnostics()
    }

    fun sendKeyStroke(stroke: HidKeyStroke) {
        if (stroke.hidUsage == HidUsage.NONE) return
        if (!hasPermissions()) {
            recordBlocked("權限不足")
            return
        }
        val gen = generation.get()
        enqueueWork(QueuedWork.KeyStroke(stroke.toDownReport(), gen))
    }

    fun releaseAllKeysAsync() {
        if (!hasPressedKeys || !hasPermissions()) return
        val gen = generation.get()
        enqueueWork(QueuedWork.ReleaseAll(gen))
    }

    fun releaseAllKeysSync() {
        if (!hasPressedKeys || !hasPermissions()) return
        val gen = generation.get()
        try {
            sendReportToTargets(
                report = HidKeyboardDescriptor.EMPTY_INPUT_REPORT,
                isRelease = true,
                expectedGen = gen,
                recordStats = false
            )
            hasPressedKeys = false
        } catch (_: Throwable) {
            hasPressedKeys = false
        }
    }

    /**
     * Immediately flushes all queued reports, invalidates in-flight tasks via generation bump,
     * forcibly unlocks `isNotifying = false`, and resets modifier/key state to all `0x00`.
     */
    fun resetState(
        shutdownExecutor: Boolean = false,
        resetTxCounters: Boolean = false
    ) {
        generation.incrementAndGet()
        synchronized(queueLock) {
            pendingQueue.clear()
        }
        synchronized(notificationLock) {
            val active = inFlightNotification
            inFlightNotification = null
            isNotifying = false
            active?.latch?.countDown()
        }
        hasPressedKeys = false
        lastInputReport = HidKeyboardDescriptor.EMPTY_INPUT_REPORT

        if (resetTxCounters) {
            txSuccessCount.set(0)
            txFailureCount.set(0)
            lastTxStatusText = "待命"
            lastTxStatusKind = BleTxStatusKind.IDLE
            emitDiagnostics()
        }

        if (shutdownExecutor) {
            synchronized(queueLock) {
                drainScheduled = false
                if (!executor.isShutdown) {
                    executor.shutdownNow()
                }
            }
        }
    }

    private fun enqueueWork(item: QueuedWork) {
        synchronized(queueLock) {
            if (executor.isShutdown) {
                executor = newWorkerExecutor()
                drainScheduled = false
            }
            if (pendingQueue.size >= MAX_QUEUE_SIZE) {
                pendingQueue.pollFirst()
            }
            pendingQueue.addLast(item)
            if (!drainScheduled) {
                drainScheduled = true
                try {
                    executor.execute(::drainLoop)
                } catch (_: Throwable) {
                    drainScheduled = false
                }
            }
        }
    }

    private fun drainLoop() {
        while (true) {
            val next = synchronized(queueLock) {
                val polled = pendingQueue.pollFirst()
                if (polled == null) {
                    drainScheduled = false
                }
                polled
            } ?: return

            when (next) {
                is QueuedWork.KeyStroke -> executeKeyStroke(next)
                is QueuedWork.ReleaseAll -> executeReleaseAll(next)
            }
        }
    }

    private fun executeKeyStroke(task: QueuedWork.KeyStroke) {
        if (generation.get() != task.generation) return
        try {
            hasPressedKeys = true
            val downDispatched = sendReportToTargets(
                report = task.downReport,
                isRelease = false,
                expectedGen = task.generation,
                recordStats = true
            )
            if (!downDispatched || generation.get() != task.generation) {
                hasPressedKeys = false
                lastInputReport = HidKeyboardDescriptor.EMPTY_INPUT_REPORT
                return
            }
            if (keyPressDurationMs > 0L) {
                Thread.sleep(keyPressDurationMs)
            }
            if (generation.get() != task.generation) {
                hasPressedKeys = false
                lastInputReport = HidKeyboardDescriptor.EMPTY_INPUT_REPORT
                return
            }
            sendReportToTargets(
                report = HidKeyboardDescriptor.EMPTY_INPUT_REPORT,
                isRelease = true,
                expectedGen = task.generation,
                recordStats = true
            )
            hasPressedKeys = false
        } catch (_: InterruptedException) {
            hasPressedKeys = false
            lastInputReport = HidKeyboardDescriptor.EMPTY_INPUT_REPORT
            Thread.currentThread().interrupt()
        } catch (_: Throwable) {
            hasPressedKeys = false
            lastInputReport = HidKeyboardDescriptor.EMPTY_INPUT_REPORT
        }
    }

    private fun executeReleaseAll(task: QueuedWork.ReleaseAll) {
        if (generation.get() != task.generation) return
        try {
            sendReportToTargets(
                report = HidKeyboardDescriptor.EMPTY_INPUT_REPORT,
                isRelease = true,
                expectedGen = task.generation,
                recordStats = false
            )
            hasPressedKeys = false
        } catch (_: Throwable) {
            hasPressedKeys = false
        }
    }

    private fun sendReportToTargets(
        report: ByteArray,
        isRelease: Boolean,
        expectedGen: Long,
        recordStats: Boolean
    ): Boolean {
        if (generation.get() != expectedGen) return false
        if (!hasPermissions()) {
            if (recordStats) recordBlocked("權限不足")
            return false
        }
        val resolution = resolveDispatchContext()
        val ctx = when (resolution) {
            is DispatchResolution.Blocked -> {
                if (recordStats) recordBlocked(resolution.reason)
                return false
            }
            is DispatchResolution.Ready -> resolution.context
        }
        if (ctx.targets.isEmpty()) {
            if (recordStats) recordBlocked("未連線")
            return false
        }

        lastInputReport = report
        var anyAcceptedByApi = false

        for (target in ctx.targets) {
            if (generation.get() != expectedGen) return false
            for (characteristic in target.characteristics) {
                if (generation.get() != expectedGen) return false
                var outcome = notifyAndAwait(
                    server = ctx.server,
                    device = target.device,
                    characteristic = characteristic,
                    payload = report,
                    expectedGen = expectedGen,
                    isBestEffortWithoutCccd = target.isBestEffortWithoutCccd
                )
                if (outcome.acceptedByApi) {
                    anyAcceptedByApi = true
                }
                if (!outcome.succeeded && !outcome.cancelled && isRelease && generation.get() == expectedGen) {
                    if (retryDelayMs > 0L) {
                        try {
                            Thread.sleep(retryDelayMs)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return false
                        }
                    }
                    if (generation.get() == expectedGen) {
                        outcome = notifyAndAwait(
                            server = ctx.server,
                            device = target.device,
                            characteristic = characteristic,
                            payload = report,
                            expectedGen = expectedGen,
                            isBestEffortWithoutCccd = target.isBestEffortWithoutCccd
                        )
                        if (outcome.acceptedByApi) {
                            anyAcceptedByApi = true
                        }
                    }
                }
                if (recordStats && !outcome.cancelled && generation.get() == expectedGen) {
                    applyOutcome(outcome)
                }
            }
        }
        return anyAcceptedByApi
    }

    private data class NotifyOutcome(
        val succeeded: Boolean,
        val acceptedByApi: Boolean,
        val cancelled: Boolean,
        val statusText: String,
        val statusKind: BleTxStatusKind
    )

    private fun notifyAndAwait(
        server: BluetoothGattServer?,
        device: BluetoothDevice?,
        characteristic: BluetoothGattCharacteristic?,
        payload: ByteArray,
        expectedGen: Long,
        isBestEffortWithoutCccd: Boolean
    ): NotifyOutcome {
        val pending = InFlightNotification(generation = expectedGen)
        synchronized(notificationLock) {
            if (generation.get() != expectedGen) {
                isNotifying = false
                return NotifyOutcome(false, false, true, "", BleTxStatusKind.IDLE)
            }
            inFlightNotification = pending
            isNotifying = true
        }

        val invokeResult = transport.notify(server, device, characteristic, payload)
        if (invokeResult is BleNotifyInvokeResult.Failed) {
            // Immediately unlock `isNotifying` on API failure so the queue can never stall.
            synchronized(notificationLock) {
                if (inFlightNotification === pending) {
                    inFlightNotification = null
                }
                isNotifying = false
            }
            val label = if (isBestEffortWithoutCccd) {
                "無CCCD訂閱(API拒絕: ${invokeResult.reasonCode})"
            } else {
                "API錯誤(${invokeResult.reasonCode})"
            }
            return NotifyOutcome(
                succeeded = false,
                acceptedByApi = false,
                cancelled = generation.get() != expectedGen,
                statusText = label,
                statusKind = BleTxStatusKind.FAILED
            )
        }

        val callbackArrived = try {
            pending.latch.await(notificationTimeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }

        // Watchdog guarantee: ensure `isNotifying` is ALWAYS released after await returns.
        synchronized(notificationLock) {
            if (inFlightNotification === pending) {
                inFlightNotification = null
                isNotifying = false
            }
        }

        if (generation.get() != expectedGen) {
            return NotifyOutcome(false, true, true, "", BleTxStatusKind.IDLE)
        }

        if (!callbackArrived) {
            return NotifyOutcome(
                succeeded = false,
                acceptedByApi = true,
                cancelled = false,
                statusText = "佇列卡住(逾時解鎖)",
                statusKind = BleTxStatusKind.FAILED
            )
        }

        if (pending.callbackStatus != BluetoothGatt.GATT_SUCCESS) {
            val label = if (isBestEffortWithoutCccd) {
                "無CCCD訂閱(回呼失敗:${pending.callbackStatus})"
            } else {
                "回呼失敗(status=${pending.callbackStatus})"
            }
            return NotifyOutcome(
                succeeded = false,
                acceptedByApi = true,
                cancelled = false,
                statusText = label,
                statusKind = BleTxStatusKind.FAILED
            )
        }

        return if (isBestEffortWithoutCccd) {
            NotifyOutcome(
                succeeded = true,
                acceptedByApi = true,
                cancelled = false,
                statusText = "無CCCD(強制發送OK)",
                statusKind = BleTxStatusKind.BEST_EFFORT_OK
            )
        } else {
            NotifyOutcome(
                succeeded = true,
                acceptedByApi = true,
                cancelled = false,
                statusText = "OK",
                statusKind = BleTxStatusKind.OK
            )
        }
    }

    private fun applyOutcome(outcome: NotifyOutcome) {
        if (outcome.succeeded) {
            txSuccessCount.incrementAndGet()
        } else {
            txFailureCount.incrementAndGet()
        }
        lastTxStatusText = outcome.statusText
        lastTxStatusKind = outcome.statusKind
        emitDiagnostics()
    }

    private fun emitDiagnostics() {
        onDiagnosticsChanged(currentDiagnostics())
    }

    private fun newWorkerExecutor(): ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "BleHidReportTx").apply { isDaemon = true }
    }

    companion object {
        private const val MAX_QUEUE_SIZE = 64
    }
}

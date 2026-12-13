package com.kobodeck.btkeyboard.hid

import android.bluetooth.BluetoothGatt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class BleReportDispatcherTest {

    private val strokeA = HidKeyStroke(hidUsage = HidUsage.A)

    @Test
    fun normalKeystrokeDispatchesDownAndUpAndRecordsOkStats() {
        val payloads = CopyOnWriteArrayList<ByteArray>()
        val done = CountDownLatch(2)
        lateinit var dispatcher: BleReportDispatcher

        dispatcher = BleReportDispatcher(
            hasPermissions = { true },
            resolveDispatchContext = {
                BleReportDispatcher.DispatchResolution.Ready(
                    BleReportDispatcher.DispatchContext(
                        server = null,
                        targets = listOf(
                            BleReportDispatcher.DispatchTarget(
                                device = null,
                                characteristics = listOf(null),
                                isBestEffortWithoutCccd = false
                            )
                        )
                    )
                )
            },
            transport = { _, _, _, payload ->
                payloads.add(payload.copyOf())
                dispatcher.onNotificationSent(BluetoothGatt.GATT_SUCCESS)
                done.countDown()
                BleNotifyInvokeResult.Success
            },
            keyPressDurationMs = 5L,
            notificationTimeoutMs = 150L,
            retryDelayMs = 5L
        )

        dispatcher.sendKeyStroke(strokeA)
        assertTrue("Expected down + up reports to dispatch", done.await(1, TimeUnit.SECONDS))
        Thread.sleep(30L)

        val diag = dispatcher.currentDiagnostics()
        assertEquals(2, payloads.size)
        assertEquals(HidUsage.A.toByte(), payloads[0][2])
        assertArrayEquals(HidKeyboardDescriptor.EMPTY_INPUT_REPORT, payloads[1])
        assertEquals(2, diag.successCount)
        assertEquals(0, diag.failureCount)
        assertEquals("OK", diag.lastStatusText)
        assertEquals(BleTxStatusKind.OK, diag.lastStatusKind)
        assertFalse(dispatcher.isNotifying)
        assertFalse(dispatcher.hasPressedKeys)

        dispatcher.resetState(shutdownExecutor = true)
    }

    @Test
    fun watchdogUnlocksIsNotifyingWhenCallbackNeverArrivesAndAdvancesNextKey() {
        val calls = CopyOnWriteArrayList<ByteArray>()
        val allCompleted = CountDownLatch(4)
        val allowCallback = AtomicBoolean(false)
        lateinit var dispatcher: BleReportDispatcher

        dispatcher = BleReportDispatcher(
            hasPermissions = { true },
            resolveDispatchContext = {
                BleReportDispatcher.DispatchResolution.Ready(
                    BleReportDispatcher.DispatchContext(
                        server = null,
                        targets = listOf(
                            BleReportDispatcher.DispatchTarget(
                                device = null,
                                characteristics = listOf(null)
                            )
                        )
                    )
                )
            },
            transport = { _, _, _, payload ->
                calls.add(payload.copyOf())
                if (allowCallback.get()) {
                    dispatcher.onNotificationSent(BluetoothGatt.GATT_SUCCESS)
                }
                allCompleted.countDown()
                BleNotifyInvokeResult.Success
            },
            keyPressDurationMs = 5L,
            notificationTimeoutMs = 45L,
            retryDelayMs = 5L
        )

        // First stroke: callback never arrives -> Watchdog must unlock without deadlock
        dispatcher.sendKeyStroke(strokeA)
        Thread.sleep(220L)
        assertFalse("Watchdog must unlock isNotifying after timeout", dispatcher.isNotifying)
        val afterTimeout = dispatcher.currentDiagnostics()
        assertTrue(afterTimeout.failureCount >= 1)
        assertEquals("佇列卡住(逾時解鎖)", afterTimeout.lastStatusText)
        assertEquals(BleTxStatusKind.FAILED, afterTimeout.lastStatusKind)

        // Second stroke with normal callback succeeds right away
        allowCallback.set(true)
        val secondDone = CountDownLatch(1)
        dispatcher.sendKeyStroke(strokeA)
        Thread.sleep(100L)
        secondDone.countDown()
        assertTrue(allCompleted.await(1, TimeUnit.SECONDS))
        assertEquals("OK", dispatcher.currentDiagnostics().lastStatusText)
        assertFalse(dispatcher.isNotifying)

        dispatcher.resetState(shutdownExecutor = true)
    }

    @Test
    fun resetStateFlushesQueuedKeystrokesUnlocksAndResetsCounters() {
        val firstEntered = CountDownLatch(1)
        val callCount = CopyOnWriteArrayList<ByteArray>()
        lateinit var dispatcher: BleReportDispatcher

        dispatcher = BleReportDispatcher(
            hasPermissions = { true },
            resolveDispatchContext = {
                BleReportDispatcher.DispatchResolution.Ready(
                    BleReportDispatcher.DispatchContext(
                        server = null,
                        targets = listOf(
                            BleReportDispatcher.DispatchTarget(
                                device = null,
                                characteristics = listOf(null)
                            )
                        )
                    )
                )
            },
            transport = { _, _, _, payload ->
                callCount.add(payload.copyOf())
                firstEntered.countDown()
                BleNotifyInvokeResult.Success
            },
            keyPressDurationMs = 20L,
            notificationTimeoutMs = 500L,
            retryDelayMs = 10L
        )

        // Queue 5 strokes; first enters notifyAndAwait and blocks waiting for callback
        repeat(5) { dispatcher.sendKeyStroke(strokeA) }
        assertTrue(firstEntered.await(1, TimeUnit.SECONDS))
        assertTrue(dispatcher.isNotifying)

        // Simulate disconnect / BT-off / fresh connect reset
        dispatcher.resetState(shutdownExecutor = false, resetTxCounters = true)
        Thread.sleep(80L)

        assertFalse(dispatcher.isNotifying)
        assertEquals(0, dispatcher.pendingQueueSize)
        assertFalse(dispatcher.hasPressedKeys)
        assertArrayEquals(HidKeyboardDescriptor.EMPTY_INPUT_REPORT, dispatcher.lastInputReport)
        assertEquals(1, callCount.size) // Queued strokes 2..5 were flushed and never sent
        val diag = dispatcher.currentDiagnostics()
        assertEquals(0, diag.successCount)
        assertEquals(0, diag.failureCount)
        assertEquals("待命", diag.lastStatusText)
        assertEquals(BleTxStatusKind.IDLE, diag.lastStatusKind)

        dispatcher.resetState(shutdownExecutor = true)
    }

    @Test
    fun bestEffortWithoutCccdReportsDistinctSuccessAndApiRejectionReasons() {
        val reject = AtomicBoolean(false)
        val done = CountDownLatch(3)
        lateinit var dispatcher: BleReportDispatcher

        dispatcher = BleReportDispatcher(
            hasPermissions = { true },
            resolveDispatchContext = {
                BleReportDispatcher.DispatchResolution.Ready(
                    BleReportDispatcher.DispatchContext(
                        server = null,
                        targets = listOf(
                            BleReportDispatcher.DispatchTarget(
                                device = null,
                                characteristics = listOf(null),
                                isBestEffortWithoutCccd = true
                            )
                        )
                    )
                )
            },
            transport = { _, _, _, _ ->
                if (reject.get()) {
                    done.countDown()
                    BleNotifyInvokeResult.Failed("WRITE_DENIED(12)")
                } else {
                    dispatcher.onNotificationSent(BluetoothGatt.GATT_SUCCESS)
                    done.countDown()
                    BleNotifyInvokeResult.Success
                }
            },
            keyPressDurationMs = 5L,
            notificationTimeoutMs = 150L,
            retryDelayMs = 5L
        )

        // Case 1: Best-Effort accepted
        dispatcher.sendKeyStroke(strokeA)
        Thread.sleep(60L)
        val okDiag = dispatcher.currentDiagnostics()
        assertEquals(2, okDiag.successCount)
        assertEquals(0, okDiag.failureCount)
        assertEquals("無CCCD(強制發送OK)", okDiag.lastStatusText)
        assertEquals(BleTxStatusKind.BEST_EFFORT_OK, okDiag.lastStatusKind)

        // Case 2: Best-Effort rejected by API -> unlocks immediately & skips redundant key-up
        reject.set(true)
        dispatcher.sendKeyStroke(strokeA)
        assertTrue(done.await(1, TimeUnit.SECONDS))
        Thread.sleep(60L)

        val failDiag = dispatcher.currentDiagnostics()
        assertEquals(2, failDiag.successCount)
        assertEquals(1, failDiag.failureCount)
        assertEquals("無CCCD訂閱(API拒絕: WRITE_DENIED(12))", failDiag.lastStatusText)
        assertEquals(BleTxStatusKind.FAILED, failDiag.lastStatusKind)
        assertFalse(dispatcher.isNotifying)

        dispatcher.resetState(shutdownExecutor = true)
    }

    @Test
    fun blockedResolutionIncrementsFailureAndRecordsReason() {
        val dispatcher = BleReportDispatcher(
            hasPermissions = { true },
            resolveDispatchContext = { BleReportDispatcher.DispatchResolution.Blocked("未連線") }
        )

        dispatcher.sendKeyStroke(strokeA)
        Thread.sleep(50L)

        val diag = dispatcher.currentDiagnostics()
        assertEquals(0, diag.successCount)
        assertEquals(1, diag.failureCount)
        assertEquals("未連線", diag.lastStatusText)
        assertEquals(BleTxStatusKind.BLOCKED, diag.lastStatusKind)

        dispatcher.resetState(shutdownExecutor = true)
    }
}

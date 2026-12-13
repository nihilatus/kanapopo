package com.kobodeck.btkeyboard.hid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BleHostSessionStoreTest {

    private val macA = "AA:BB:CC:DD:EE:01"
    private val macB = "AA:BB:CC:DD:EE:02"

    @Test
    fun connectRestoresPersistedSubscriptionsAndSelectsSubscribedPrimaryHost() {
        val store = BleHostSessionStore()
        store.onConnected(macA, restoreReportSubscribed = false, restoreBootSubscribed = false)
        store.onConnected(macB, restoreReportSubscribed = true, restoreBootSubscribed = false)

        assertEquals(2, store.connectedHostCount)
        assertEquals(1, store.subscribedHostCount)
        assertEquals(macB, store.primaryAddress())
        assertTrue(store.isReportSubscribedForPrimary())
        assertFalse(store.isBootSubscribedForPrimary())
    }

    @Test
    fun reportMapReadProgressUsesNegotiatedMtuAndTracksMonotonically() {
        val store = BleHostSessionStore()
        val total = HidKeyboardDescriptor.BLE_KEYBOARD_REPORT_DESCRIPTOR.size

        assertTrue(store.onReportMapRead(macA, offset = 0, totalBytes = total))
        assertEquals(22, store.reportMapBytesReadForPrimary())

        // Duplicate read at offset 0 should not regress or emit spurious change
        assertFalse(store.onReportMapRead(macA, offset = 0, totalBytes = total))
        assertEquals(22, store.reportMapBytesReadForPrimary())

        store.onMtuChanged(macA, 185)
        assertTrue(store.onReportMapRead(macA, offset = 22, totalBytes = total))
        assertEquals(total, store.reportMapBytesReadForPrimary())
    }

    @Test
    fun resolveNotificationTargetsRespectsExplicitUnsubscribeAndBondedFallback() {
        val store = BleHostSessionStore()
        store.onConnected(macA, restoreReportSubscribed = false, restoreBootSubscribed = false)

        // Unbonded host with no subscription must NOT receive unsolicited notifications
        assertTrue(
            store.resolveNotificationTargetAddresses(
                isBonded = { false },
                isPersistedReportSubscribed = { true },
                isPersistedBootSubscribed = { false }
            ).isEmpty()
        )

        // Bonded host with persisted CCCD subscription qualifies for fallback
        assertEquals(
            listOf(macA),
            store.resolveNotificationTargetAddresses(
                isBonded = { true },
                isPersistedReportSubscribed = { true },
                isPersistedBootSubscribed = { false }
            )
        )

        // Explicit CCCD disable blocks fallback
        store.onCccdWritten(macA, BleHidCharacteristicRole.INPUT_REPORT, notifyEnabled = false)
        assertTrue(
            store.resolveNotificationTargetAddresses(
                isBonded = { true },
                isPersistedReportSubscribed = { true },
                isPersistedBootSubscribed = { false }
            ).isEmpty()
        )
    }

    @Test
    fun unbondAndDisconnectCleanUpSessionState() {
        val store = BleHostSessionStore()
        store.onConnected(macA, restoreReportSubscribed = true, restoreBootSubscribed = true)
        assertTrue(store.onProtocolModeWritten(macA, BleHidGattProfile.PROTOCOL_MODE_BOOT))
        assertEquals(BleHidGattProfile.PROTOCOL_MODE_BOOT, store.activeProtocolModeForPrimary())

        store.onUnbonded(macA)
        assertEquals(1, store.connectedHostCount)
        assertEquals(0, store.subscribedHostCount)
        assertNull(store.activeProtocolModeForPrimary())

        store.onDisconnected(macA)
        assertEquals(0, store.connectedHostCount)
        assertNull(store.primaryAddress())
    }

    @Test
    fun connectRestoresPersistedProtocolModeAndAllowsLiveOverride() {
        val store = BleHostSessionStore()
        store.onConnected(
            address = macA,
            restoreReportSubscribed = false,
            restoreBootSubscribed = true,
            restoreProtocolMode = BleHidGattProfile.PROTOCOL_MODE_BOOT
        )
        assertEquals(BleHidGattProfile.PROTOCOL_MODE_BOOT, store.activeProtocolModeForPrimary())

        // Live host write overrides persisted mode
        assertTrue(store.onProtocolModeWritten(macA, BleHidGattProfile.PROTOCOL_MODE_REPORT))
        assertEquals(BleHidGattProfile.PROTOCOL_MODE_REPORT, store.activeProtocolModeForPrimary())
    }

    @Test
    fun resolveDispatchTargetsFallsBackToBestEffortWhenNoCccdExists() {
        val store = BleHostSessionStore()
        store.onConnected(
            address = macA,
            restoreReportSubscribed = false,
            restoreBootSubscribed = false,
            restoreProtocolMode = BleHidGattProfile.PROTOCOL_MODE_BOOT
        )

        val targets = store.resolveDispatchTargets(
            isBonded = { true },
            isPersistedReportSubscribed = { false },
            isPersistedBootSubscribed = { false }
        )
        assertEquals(1, targets.size)
        assertEquals(macA, targets.first().address)
        assertTrue(targets.first().isBestEffortWithoutCccd)
        assertEquals(BleHidGattProfile.PROTOCOL_MODE_BOOT, targets.first().protocolMode)
    }
}

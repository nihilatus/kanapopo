package com.kobodeck.btkeyboard.hid

import java.util.concurrent.ConcurrentHashMap

/**
 * Per-host BLE HOGP session state tracked by MAC address.
 */
data class BleHostSession(
    val address: String,
    val mtu: Int = DEFAULT_ATT_MTU,
    val protocolMode: Byte? = null,
    val reportSubscribed: Boolean = false,
    val bootReportSubscribed: Boolean = false,
    val batterySubscribed: Boolean = false,
    val explicitlyUnsubscribed: Boolean = false,
    val reportMapRead: Boolean = false,
    val reportMapBytesRead: Int = 0
) {
    val hasHidSubscription: Boolean
        get() = reportSubscribed || bootReportSubscribed

    companion object {
        const val DEFAULT_ATT_MTU = 23
    }
}

/**
 * Pure-JVM thread-safe store managing active BLE central host sessions.
 *
 * Replaces scattered per-field ConcurrentHashMaps with a single cohesive per-host model
 * so connection, subscription, Report Map progress, and teardown remain consistent.
 */
class BleHostSessionStore {

    private val sessions = ConcurrentHashMap<String, BleHostSession>()

    val connectedHostCount: Int
        get() = sessions.size

    val subscribedHostCount: Int
        get() = sessions.values.count { it.hasHidSubscription }

    val hasAnyReportMapRead: Boolean
        get() = sessions.values.any { it.reportMapRead }

    fun isConnected(address: String): Boolean = sessions.containsKey(address)

    fun connectedAddresses(): List<String> = sessions.keys.toList()

    fun primaryAddress(): String? {
        val subscribed = sessions.values.firstOrNull { it.hasHidSubscription }
        return (subscribed ?: sessions.values.firstOrNull())?.address
    }

    fun sessionFor(address: String): BleHostSession? = sessions[address]

    fun reportMapBytesReadForPrimary(): Int {
        val primary = primaryAddress()
        if (primary != null) {
            return sessions[primary]?.reportMapBytesRead ?: 0
        }
        return sessions.values.maxOfOrNull { it.reportMapBytesRead } ?: 0
    }

    fun activeProtocolModeForPrimary(): Byte? {
        val primary = primaryAddress() ?: return null
        return sessions[primary]?.protocolMode
    }

    fun isReportSubscribedForPrimary(): Boolean {
        val primary = primaryAddress()
        return if (primary != null) {
            sessions[primary]?.reportSubscribed == true
        } else {
            sessions.values.any { it.reportSubscribed }
        }
    }

    fun isBootSubscribedForPrimary(): Boolean {
        val primary = primaryAddress()
        return if (primary != null) {
            sessions[primary]?.bootReportSubscribed == true
        } else {
            sessions.values.any { it.bootReportSubscribed }
        }
    }

    fun protocolModeOrDefault(address: String): Byte =
        sessions[address]?.protocolMode ?: BleHidGattProfile.PROTOCOL_MODE_REPORT

    fun isCccdEnabled(address: String, role: BleHidCharacteristicRole): Boolean {
        val session = sessions[address] ?: return false
        return when (role) {
            BleHidCharacteristicRole.INPUT_REPORT -> session.reportSubscribed
            BleHidCharacteristicRole.BOOT_INPUT_REPORT -> session.bootReportSubscribed
            BleHidCharacteristicRole.BATTERY_LEVEL -> session.batterySubscribed
            else -> false
        }
    }

    fun ensureSession(address: String): BleHostSession =
        sessions.computeIfAbsent(address) { BleHostSession(address = it) }

    fun onConnected(
        address: String,
        restoreReportSubscribed: Boolean,
        restoreBootSubscribed: Boolean,
        restoreProtocolMode: Byte? = null
    ) {
        val validRestoredMode = restoreProtocolMode?.takeIf {
            it == BleHidGattProfile.PROTOCOL_MODE_BOOT || it == BleHidGattProfile.PROTOCOL_MODE_REPORT
        }
        sessions.compute(address) { addr, existing ->
            val base = existing ?: BleHostSession(address = addr)
            base.copy(
                protocolMode = base.protocolMode ?: validRestoredMode,
                reportSubscribed = base.reportSubscribed || restoreReportSubscribed,
                bootReportSubscribed = base.bootReportSubscribed || restoreBootSubscribed,
                explicitlyUnsubscribed = false
            )
        }
    }

    fun onDisconnected(address: String) {
        sessions.remove(address)
    }

    fun onUnbonded(address: String) {
        sessions.computeIfPresent(address) { _, current ->
            current.copy(
                reportSubscribed = false,
                bootReportSubscribed = false,
                reportMapRead = false,
                reportMapBytesRead = 0,
                protocolMode = null
            )
        }
    }

    fun onMtuChanged(address: String, mtu: Int) {
        sessions.compute(address) { addr, existing ->
            (existing ?: BleHostSession(address = addr)).copy(mtu = mtu)
        }
    }

    /**
     * Records a GATT Read / Read Blob request on Report Map (0x2A4B).
     * Returns `true` if either the read flag or byte progress changed.
     */
    fun onReportMapRead(address: String, offset: Int, totalBytes: Int): Boolean {
        var changed = false
        sessions.compute(address) { addr, existing ->
            val base = existing ?: BleHostSession(address = addr)
            val nextBytes = BleHidGattProfile.computeReportMapBytesRead(
                previousBytesRead = base.reportMapBytesRead,
                offset = offset,
                totalBytes = totalBytes,
                mtu = base.mtu
            )
            if (nextBytes != base.reportMapBytesRead || !base.reportMapRead) {
                changed = true
            }
            base.copy(
                reportMapRead = true,
                reportMapBytesRead = nextBytes
            )
        }
        return changed
    }

    /**
     * Records a valid Protocol Mode (0x2A4E) write. Returns `true` if accepted.
     */
    fun onProtocolModeWritten(address: String, mode: Byte): Boolean {
        if (mode != BleHidGattProfile.PROTOCOL_MODE_BOOT &&
            mode != BleHidGattProfile.PROTOCOL_MODE_REPORT
        ) {
            return false
        }
        sessions.compute(address) { addr, existing ->
            (existing ?: BleHostSession(address = addr)).copy(protocolMode = mode)
        }
        return true
    }

    /**
     * Updates CCCD subscription state for a characteristic role.
     * Returns `true` when HID-relevant subscription state changed (Input or Boot Input Report).
     */
    fun onCccdWritten(
        address: String,
        role: BleHidCharacteristicRole,
        notifyEnabled: Boolean
    ): Boolean {
        var hidStateChanged = false
        sessions.compute(address) { addr, existing ->
            val base = existing ?: BleHostSession(address = addr)
            when (role) {
                BleHidCharacteristicRole.INPUT_REPORT -> {
                    hidStateChanged = true
                    base.copy(
                        reportSubscribed = notifyEnabled,
                        explicitlyUnsubscribed = !notifyEnabled
                    )
                }
                BleHidCharacteristicRole.BOOT_INPUT_REPORT -> {
                    hidStateChanged = true
                    base.copy(
                        bootReportSubscribed = notifyEnabled,
                        explicitlyUnsubscribed = if (notifyEnabled) false else base.explicitlyUnsubscribed
                    )
                }
                BleHidCharacteristicRole.BATTERY_LEVEL -> {
                    base.copy(batterySubscribed = notifyEnabled)
                }
                else -> base
            }
        }
        return hidStateChanged
    }

    /**
     * Resolves which connected host addresses should receive keystroke notifications.
     *
     * Prefers actively subscribed hosts; falls back ONLY to bonded hosts that have not
     * explicitly unsubscribed and either have persisted CCCD subscriptions or have already
     * read the Report Map.
     */
    fun resolveNotificationTargetAddresses(
        isBonded: (String) -> Boolean,
        isPersistedReportSubscribed: (String) -> Boolean,
        isPersistedBootSubscribed: (String) -> Boolean
    ): List<String> {
        val activeSessions = sessions.values.toList()
        if (activeSessions.isEmpty()) return emptyList()

        val subscribed = activeSessions.filter { it.hasHidSubscription }
        if (subscribed.isNotEmpty()) {
            return subscribed.map { it.address }
        }

        return activeSessions.filter { session ->
            !session.explicitlyUnsubscribed &&
                isBonded(session.address) &&
                (
                    isPersistedReportSubscribed(session.address) ||
                        isPersistedBootSubscribed(session.address) ||
                        session.reportMapRead
                    )
        }.map { it.address }
    }

    data class ResolvedDispatchTarget(
        val address: String,
        val protocolMode: Byte,
        val reportSubscribed: Boolean,
        val bootReportSubscribed: Boolean,
        val isBestEffortWithoutCccd: Boolean
    )

    /**
     * Resolves notification targets with explicit distinction between subscribed (live or persisted)
     * hosts and Best-Effort hosts connected without any CCCD subscription record.
     */
    fun resolveDispatchTargets(
        isBonded: (String) -> Boolean,
        isPersistedReportSubscribed: (String) -> Boolean,
        isPersistedBootSubscribed: (String) -> Boolean
    ): List<ResolvedDispatchTarget> {
        val activeSessions = sessions.values.toList()
        if (activeSessions.isEmpty()) return emptyList()

        val subscribed = activeSessions.filter { it.hasHidSubscription }
        if (subscribed.isNotEmpty()) {
            return subscribed.map { session ->
                ResolvedDispatchTarget(
                    address = session.address,
                    protocolMode = session.protocolMode ?: BleHidGattProfile.PROTOCOL_MODE_REPORT,
                    reportSubscribed = session.reportSubscribed,
                    bootReportSubscribed = session.bootReportSubscribed,
                    isBestEffortWithoutCccd = false
                )
            }
        }

        val persistedBonded = activeSessions.mapNotNull { session ->
            if (session.explicitlyUnsubscribed || !isBonded(session.address)) return@mapNotNull null
            val persistedReport = isPersistedReportSubscribed(session.address)
            val persistedBoot = isPersistedBootSubscribed(session.address)
            if (!persistedReport && !persistedBoot) return@mapNotNull null
            ResolvedDispatchTarget(
                address = session.address,
                protocolMode = session.protocolMode ?: BleHidGattProfile.PROTOCOL_MODE_REPORT,
                reportSubscribed = persistedReport,
                bootReportSubscribed = persistedBoot,
                isBestEffortWithoutCccd = false
            )
        }
        if (persistedBonded.isNotEmpty()) {
            return persistedBonded
        }

        // Best-Effort fallback: host is connected with neither live nor persisted CCCD subscription.
        // Deliver once to the default characteristic for the active Protocol Mode so embedded hosts
        // that omit CCCD writes after reconnect still receive keys, while reporting clear TX diagnostics.
        return activeSessions.map { session ->
            val mode = session.protocolMode ?: BleHidGattProfile.PROTOCOL_MODE_REPORT
            ResolvedDispatchTarget(
                address = session.address,
                protocolMode = mode,
                reportSubscribed = mode != BleHidGattProfile.PROTOCOL_MODE_BOOT,
                bootReportSubscribed = mode == BleHidGattProfile.PROTOCOL_MODE_BOOT,
                isBestEffortWithoutCccd = true
            )
        }
    }

    fun clearAll() {
        sessions.clear()
    }
}

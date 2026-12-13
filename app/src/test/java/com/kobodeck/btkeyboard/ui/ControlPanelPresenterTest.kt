package com.kobodeck.btkeyboard.ui

import com.kobodeck.btkeyboard.hid.BleHidGattProfile
import com.kobodeck.btkeyboard.hid.BleHidSnapshot
import com.kobodeck.btkeyboard.hid.BleHidState
import com.kobodeck.btkeyboard.hid.BlePowerOnReconnectMode
import com.kobodeck.btkeyboard.hid.BleTxDiagnostics
import com.kobodeck.btkeyboard.hid.BleTxStatusKind
import com.kobodeck.btkeyboard.hid.BondedHostInfo
import com.kobodeck.btkeyboard.keyboard.KeyboardLayoutType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlPanelPresenterTest {

    @Test
    fun connectedSnapshotProducesActiveDiagnosticsTelemetryAndDisconnectButton() {
        val snapshot = BleHidSnapshot(
            state = BleHidState.CONNECTED,
            statusMessage = "已透過 BLE 連線：Kobo Libra",
            isKeyboardPoweredOn = true,
            powerOnReconnectMode = BlePowerOnReconnectMode.ADVERTISE_AND_CONNECT_LAST_HOST,
            lastHostName = "Kobo Libra",
            lastHostAddress = "11:22:33:44:55:66",
            lastReconnectDurationMs = 1450L,
            connectedHostName = "Kobo Libra",
            connectedHostAddress = "11:22:33:44:55:66",
            connectedHostCount = 1,
            bondedHosts = listOf(
                BondedHostInfo("Kobo Libra", "11:22:33:44:55:66", isConnected = true, isLastUsed = true)
            ),
            customDeviceName = "Kobo KB",
            activeBroadcastName = "Kobo KB",
            originalAdapterName = "Pixel",
            isBleAdvertising = true,
            bleReportMapBytesRead = 65,
            bleReportMapTotalBytes = 65,
            bleProtocolMode = BleHidGattProfile.PROTOCOL_MODE_REPORT,
            bleReportSubscribed = true,
            bleBootReportSubscribed = false,
            hostLedMask = 0x02 or 0x10 // CAPS + KANA
        )

        val ui = ControlPanelPresenter.map(snapshot, KeyboardLayoutType.JIS)

        assertEquals(StatusDotTone.CONNECTED, ui.status.dotTone)
        assertTrue(ui.status.title.contains("Kobo Libra"))
        assertTrue(ui.status.diagnostics.visible)
        assertEquals(UiTone.ACTIVE, ui.status.diagnostics.advertisingPill.tone)
        assertTrue(ui.status.diagnostics.advertisingPill.description.isNotBlank())
        assertEquals(UiTone.ACTIVE, ui.status.diagnostics.protocolModePill.tone)
        assertTrue(ui.status.diagnostics.protocolModePill.description.isNotBlank())
        assertEquals(UiTone.ACTIVE, ui.status.diagnostics.reportSubPill.tone)
        assertTrue(ui.status.diagnostics.reportSubPill.description.isNotBlank())
        assertTrue(ui.status.diagnostics.bootSubPill.description.isNotBlank())
        assertEquals(1f, ui.status.diagnostics.reportMapProgress.ratio, 0.001f)
        assertTrue(ui.status.diagnostics.reportMapProgress.description.isNotBlank())
        assertTrue(ui.status.diagnostics.txStatus.description.isNotBlank())
        assertEquals("開機重連耗時：1.5 秒 · 主機鍵盤 LED：CAPS/KANA", ui.status.diagnostics.telemetryText)
        assertTrue(ui.advertising.showDisconnectButton)
        assertEquals("BLE HID 已連線", ui.keyboardLauncher.modeBadgeText)
        assertEquals(UiTone.ACTIVE, ui.keyboardLauncher.modeBadgeTone)
        assertEquals(KeyboardLayoutType.JIS, ui.keyboardLauncher.selectedLayout)
        assertEquals("Kobo KB", ui.deviceName.displayName)
        assertNull(ui.deviceName.renameError)
        assertEquals(1, ui.hostList.rows.size)
        assertEquals("打字 →", ui.hostList.rows.first().actionLabel)
    }

    @Test
    fun poweredOffSnapshotDisablesAdvertisingAndHostInteractions() {
        val snapshot = BleHidSnapshot(
            state = BleHidState.POWERED_OFF,
            statusMessage = "已模擬關機",
            isKeyboardPoweredOn = false,
            bondedHosts = listOf(
                BondedHostInfo("Kobo Clara", "AA:BB:CC:DD:EE:FF", isConnected = false, isLastUsed = true)
            )
        )

        val ui = ControlPanelPresenter.map(snapshot, KeyboardLayoutType.ZH_US)

        assertEquals(StatusDotTone.OFFLINE, ui.status.dotTone)
        assertFalse(ui.status.diagnostics.visible)
        assertTrue(ui.power.switchEnabled)
        assertFalse(ui.power.switchChecked)
        assertEquals(UiTone.WARN, ui.power.cardBorderTone)
        assertFalse(ui.advertising.switchEnabled)
        assertFalse(ui.advertising.switchChecked)
        assertFalse(ui.advertising.showDisconnectButton)
        assertFalse(ui.hostList.rows.first().isInteractive)
        assertEquals("電源關閉", ui.hostList.rows.first().actionLabel)
        assertEquals("電源關閉 · 預覽", ui.keyboardLauncher.modeBadgeText)
        assertEquals(UiTone.WARN, ui.keyboardLauncher.modeBadgeTone)
        assertEquals(KeyboardLayoutType.ZH_US, ui.keyboardLauncher.selectedLayout)
        assertEquals("KanaPoPo", ui.deviceName.displayName)
    }

    @Test
    fun permissionAndBluetoothOffStatesExposeCorrectActionBanners() {
        val permUi = ControlPanelPresenter.map(
            BleHidSnapshot(state = BleHidState.PERMISSION_REQUIRED, statusMessage = "需要權限"),
            KeyboardLayoutType.JIS
        )
        assertEquals(StatusActionBanner.REQUEST_PERMISSIONS, permUi.status.actionBanner)
        assertEquals("授予藍牙權限", permUi.status.actionBannerText)
        assertNull(permUi.status.diagnostics.telemetryText)

        val btOffUi = ControlPanelPresenter.map(
            BleHidSnapshot(state = BleHidState.BLUETOOTH_OFF, statusMessage = "請開啟藍牙"),
            KeyboardLayoutType.JIS
        )
        assertEquals(StatusActionBanner.ENABLE_BLUETOOTH, btOffUi.status.actionBanner)
        assertEquals("開啟藍牙", btOffUi.status.actionBannerText)
        assertFalse(btOffUi.power.switchEnabled)
    }

    @Test
    fun formatHostLedsCombinesActiveBitsInStandardOrder() {
        assertEquals("", ControlPanelPresenter.formatHostLeds(0))
        assertEquals("NUM/CAPS/SCRL/KANA", ControlPanelPresenter.formatHostLeds(0x17))
    }

    @Test
    fun txDiagnosticsAndHostSwitchTitleReflectAcrossControlPanelAndKeyboardTopBar() {
        val okSnapshot = BleHidSnapshot(
            state = BleHidState.CONNECTED,
            statusMessage = "已透過 BLE 連線：Kobo Clara BW",
            txDiagnostics = BleTxDiagnostics(
                successCount = 12,
                failureCount = 0,
                lastStatusText = "OK",
                lastStatusKind = BleTxStatusKind.OK
            )
        )
        val okUi = ControlPanelPresenter.map(okSnapshot, KeyboardLayoutType.JIS)
        assertEquals("TX: 成功 12 / 失敗 0（最後: OK）", okUi.status.diagnostics.txStatus.text)
        assertEquals(UiTone.ACTIVE, okUi.status.diagnostics.txStatus.tone)
        assertEquals("BLE 已連線｜TX: 成功 12 / 失敗 0（最後: OK）", okUi.keyboardTopBar.combinedLine)

        val switchingSnapshot = BleHidSnapshot(
            state = BleHidState.CONNECTING,
            statusMessage = "正在切換至 Windows PC...",
            switchingHostName = "Windows PC",
            txDiagnostics = BleTxDiagnostics(
                successCount = 0,
                failureCount = 1,
                lastStatusText = "無CCCD訂閱(API拒絕: WRITE_DENIED(12))",
                lastStatusKind = BleTxStatusKind.FAILED
            )
        )
        val switchUi = ControlPanelPresenter.map(switchingSnapshot, KeyboardLayoutType.JIS)
        assertEquals("正在切換至 Windows PC...", switchUi.status.title)
        assertEquals(UiTone.DANGER, switchUi.status.diagnostics.txStatus.tone)
        assertTrue(switchUi.keyboardTopBar.combinedLine.contains("正在切換至 Windows PC"))
    }

    @Test
    fun scrollAreaGateLocksOnlyWhenBluetoothUnavailableOrUnauthorized() {
        val btOff = ControlPanelPresenter.map(
            BleHidSnapshot(state = BleHidState.BLUETOOTH_OFF, statusMessage = "請開啟藍牙"),
            KeyboardLayoutType.JIS
        )
        assertTrue(btOff.scrollAreaGate.isLocked)
        assertEquals(ScrollAreaGateKind.BLUETOOTH_OFF, btOff.scrollAreaGate.kind)
        assertEquals("開啟藍牙", btOff.scrollAreaGate.actionLabel)

        val permReq = ControlPanelPresenter.map(
            BleHidSnapshot(state = BleHidState.PERMISSION_REQUIRED, statusMessage = "需要權限"),
            KeyboardLayoutType.JIS
        )
        assertTrue(permReq.scrollAreaGate.isLocked)
        assertEquals(ScrollAreaGateKind.PERMISSION_REQUIRED, permReq.scrollAreaGate.kind)
        assertEquals("授予藍牙權限", permReq.scrollAreaGate.actionLabel)

        val unsupported = ControlPanelPresenter.map(
            BleHidSnapshot(state = BleHidState.UNSUPPORTED, statusMessage = "不支援"),
            KeyboardLayoutType.JIS
        )
        assertTrue(unsupported.scrollAreaGate.isLocked)
        assertEquals(ScrollAreaGateKind.UNSUPPORTED, unsupported.scrollAreaGate.kind)
        assertEquals("", unsupported.scrollAreaGate.actionLabel)

        val unlockedStates = listOf(
            BleHidState.POWERED_OFF,
            BleHidState.INITIALIZING,
            BleHidState.READY,
            BleHidState.CONNECTING,
            BleHidState.CONNECTED
        )
        unlockedStates.forEach { state ->
            val ui = ControlPanelPresenter.map(
                BleHidSnapshot(state = state, statusMessage = ""),
                KeyboardLayoutType.JIS
            )
            assertFalse("State $state should not lock lower scroll area", ui.scrollAreaGate.isLocked)
            assertEquals(ScrollAreaGateKind.NONE, ui.scrollAreaGate.kind)
        }
    }

    @Test
    fun advertisingStatusShowsBroadcastNameAndWarnsOnMismatch() {
        val matched = ControlPanelPresenter.map(
            BleHidSnapshot(
                state = BleHidState.READY,
                statusMessage = "BLE HID 廣播中",
                customDeviceName = "KanaPoPo",
                activeBroadcastName = "KanaPoPo",
                isBleAdvertising = true
            ),
            KeyboardLayoutType.JIS
        )
        assertEquals(UiTone.ACTIVE, matched.status.diagnostics.advertisingPill.tone)
        assertTrue(matched.status.diagnostics.advertisingPill.label.contains("KanaPoPo"))
        assertEquals(UiTone.ACTIVE, matched.advertising.hintTone)
        assertTrue(matched.advertising.hintText.contains("KanaPoPo"))

        val mismatched = ControlPanelPresenter.map(
            BleHidSnapshot(
                state = BleHidState.READY,
                statusMessage = "BLE HID 廣播中",
                customDeviceName = "KanaPoPo",
                activeBroadcastName = "Pixel 8",
                isBleAdvertising = true
            ),
            KeyboardLayoutType.JIS
        )
        assertEquals(UiTone.WARN, mismatched.status.diagnostics.advertisingPill.tone)
        assertTrue(mismatched.status.diagnostics.advertisingPill.label.contains("Pixel 8"))
        assertTrue(mismatched.status.diagnostics.advertisingPill.description.contains("KanaPoPo"))
        assertEquals(UiTone.WARN, mismatched.advertising.hintTone)
        assertTrue(mismatched.advertising.hintText.contains("Pixel 8"))
    }
}

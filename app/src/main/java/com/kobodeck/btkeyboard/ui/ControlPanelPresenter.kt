package com.kobodeck.btkeyboard.ui

import com.kobodeck.btkeyboard.hid.BleHidGattProfile
import com.kobodeck.btkeyboard.hid.BleHidSnapshot
import com.kobodeck.btkeyboard.hid.BleHidState
import com.kobodeck.btkeyboard.hid.BlePowerOnReconnectMode
import com.kobodeck.btkeyboard.hid.BleTxDiagnostics
import com.kobodeck.btkeyboard.hid.BleTxStatusKind
import com.kobodeck.btkeyboard.hid.BluetoothNamePolicy
import com.kobodeck.btkeyboard.keyboard.KeyboardLayoutType
import java.util.Locale

/**
 * Pure-JVM presentation mapper converting [BleHidSnapshot] + [KeyboardLayoutType]
 * into immutable section states ([ControlPanelUiState]).
 *
 * Keeps all status formatting, visibility rules, copy selection, and tone decisions
 * decoupled from Android Views so presentation logic can be verified via JVM unit tests.
 */
object ControlPanelPresenter {

    fun map(snapshot: BleHidSnapshot, layoutType: KeyboardLayoutType): ControlPanelUiState =
        ControlPanelUiState(
            keyboardLauncher = buildKeyboardLauncher(snapshot, layoutType),
            status = buildStatusSection(snapshot),
            power = buildPowerSection(snapshot),
            deviceName = buildDeviceNameSection(snapshot),
            advertising = buildAdvertisingSection(snapshot),
            hostList = buildHostListSection(snapshot),
            keyboardTopBar = buildKeyboardTopBar(snapshot),
            scrollAreaGate = buildScrollAreaGate(snapshot)
        )

    fun formatTxStatus(tx: BleTxDiagnostics): String =
        "TX: 成功 ${tx.successCount} / 失敗 ${tx.failureCount}（最後: ${tx.lastStatusText}）"

    fun formatHostLeds(mask: Int): String {
        if (mask == 0) return ""
        val parts = mutableListOf<String>()
        if ((mask and 0x01) != 0) parts.add("NUM")
        if ((mask and 0x02) != 0) parts.add("CAPS")
        if ((mask and 0x04) != 0) parts.add("SCRL")
        if ((mask and 0x10) != 0) parts.add("KANA")
        return parts.joinToString("/")
    }

    private fun buildKeyboardLauncher(
        snapshot: BleHidSnapshot,
        layoutType: KeyboardLayoutType
    ): KeyboardLauncherUiState {
        val (badgeText, badgeTone) = when (snapshot.state) {
            BleHidState.CONNECTED -> "BLE HID 已連線" to UiTone.ACTIVE
            BleHidState.POWERED_OFF -> "電源關閉 · 預覽" to UiTone.WARN
            else -> "預覽／待命" to UiTone.NEUTRAL
        }
        return KeyboardLauncherUiState(
            modeBadgeText = badgeText,
            modeBadgeTone = badgeTone,
            selectedLayout = layoutType
        )
    }

    private fun buildStatusSection(snapshot: BleHidSnapshot): StatusSectionUiState {
        val dotTone = when (snapshot.state) {
            BleHidState.CONNECTED -> StatusDotTone.CONNECTED
            BleHidState.READY, BleHidState.CONNECTING -> StatusDotTone.STANDBY
            else -> StatusDotTone.OFFLINE
        }
        val title = when (snapshot.state) {
            BleHidState.UNSUPPORTED -> "無法啟動 BLE HID"
            BleHidState.PERMISSION_REQUIRED -> "尚未授予藍牙權限"
            BleHidState.BLUETOOTH_OFF -> "藍牙未開啟"
            BleHidState.POWERED_OFF -> "鍵盤已模擬關機（電源關閉）"
            BleHidState.INITIALIZING -> "正在初始化 BLE HID 服務"
            BleHidState.READY -> "BLE HID 鍵盤待命中"
            BleHidState.CONNECTING -> snapshot.switchingHostName?.let { "正在切換至 $it..." }
                ?: "正在連線 (BLE HID)..."
            BleHidState.CONNECTED -> {
                val hostLabel = snapshot.connectedHostName ?: "主機"
                if (snapshot.connectedHostCount > 1) {
                    "已連線 (BLE HID)：$hostLabel 等 ${snapshot.connectedHostCount} 台"
                } else {
                    "已連線 (BLE HID)：$hostLabel"
                }
            }
        }
        val (banner, bannerText) = when (snapshot.state) {
            BleHidState.PERMISSION_REQUIRED -> StatusActionBanner.REQUEST_PERMISSIONS to "授予藍牙權限"
            BleHidState.BLUETOOTH_OFF -> StatusActionBanner.ENABLE_BLUETOOTH to "開啟藍牙"
            else -> StatusActionBanner.NONE to ""
        }
        return StatusSectionUiState(
            dotTone = dotTone,
            title = title,
            detail = snapshot.statusMessage,
            diagnostics = buildDiagnostics(snapshot),
            actionBanner = banner,
            actionBannerText = bannerText
        )
    }

    private fun buildScrollAreaGate(snapshot: BleHidSnapshot): ScrollAreaGateUiState =
        when (snapshot.state) {
            BleHidState.BLUETOOTH_OFF -> ScrollAreaGateUiState(
                kind = ScrollAreaGateKind.BLUETOOTH_OFF,
                title = "請先開啟藍牙",
                message = "開啟藍牙後即可使用下方的連線診斷、電源與廣播控制，並連線至已配對裝置。",
                actionLabel = "開啟藍牙"
            )
            BleHidState.PERMISSION_REQUIRED -> ScrollAreaGateUiState(
                kind = ScrollAreaGateKind.PERMISSION_REQUIRED,
                title = "請先授予藍牙權限",
                message = "授權「鄰近裝置」權限後，才能啟用 BLE HID 鍵盤廣播與連線管理功能。",
                actionLabel = "授予藍牙權限"
            )
            BleHidState.UNSUPPORTED -> ScrollAreaGateUiState(
                kind = ScrollAreaGateKind.UNSUPPORTED,
                title = "此裝置不支援 BLE HID",
                message = "目前裝置硬體或系統未支援 BLE Peripheral 鍵盤模擬，下方連線控制無法使用；上方仍可預覽鍵盤。",
                actionLabel = ""
            )
            else -> ScrollAreaGateUiState(kind = ScrollAreaGateKind.NONE)
        }

    private fun buildDiagnostics(snapshot: BleHidSnapshot): BleDiagnosticsUiState {
        val visible = snapshot.state == BleHidState.READY ||
            snapshot.state == BleHidState.CONNECTING ||
            snapshot.state == BleHidState.CONNECTED

        val targetName = snapshot.customDeviceName
            ?.takeIf { it.isNotBlank() }
            ?: BluetoothNamePolicy.DEFAULT_KEYBOARD_NAME
        val broadcastName = snapshot.activeBroadcastName?.takeIf { it.isNotBlank() }
        val broadcastNameMismatch = snapshot.isBleAdvertising &&
            broadcastName != null &&
            broadcastName != targetName

        val advPill = when {
            broadcastNameMismatch -> PillUiState(
                label = "廣播 0x1812：開啟（$broadcastName）",
                tone = UiTone.WARN,
                description = "系統目前以「$broadcastName」對外廣播，與左上角「$targetName」不同；請至手機「設定 → 藍牙」確認裝置名稱。"
            )
            snapshot.isBleAdvertising -> {
                val shownName = broadcastName ?: targetName
                PillUiState(
                    label = "廣播 0x1812：開啟（$shownName）",
                    tone = UiTone.ACTIVE,
                    description = "正在以「$shownName」對外廣播 BLE HID 鍵盤服務，Kobo 或電腦可掃描並配對連線。"
                )
            }
            else -> PillUiState(
                label = "廣播 0x1812：暫停",
                tone = UiTone.NEUTRAL,
                description = "已暫停對外廣播，新裝置暫時無法掃描到此鍵盤。"
            )
        }
        val protocolPill = when (snapshot.bleProtocolMode) {
            BleHidGattProfile.PROTOCOL_MODE_BOOT -> PillUiState(
                label = "Mode: Boot (0x00)",
                tone = UiTone.WARN,
                description = "相容開機精簡協定（8-byte 固定格式），僅支援基本美規鍵碼。"
            )
            BleHidGattProfile.PROTOCOL_MODE_REPORT -> PillUiState(
                label = "Mode: Report (0x01)",
                tone = UiTone.ACTIVE,
                description = "標準完整鍵盤協定，支援 JIS 特殊鍵、複合鍵與完整 HID 鍵碼。"
            )
            else -> PillUiState(
                label = "Mode: Report (預設)",
                tone = UiTone.NEUTRAL,
                description = "預設採用標準 Report 完整協定，待主機連線後確認使用模式。"
            )
        }
        val reportSubPill = PillUiState(
            label = if (snapshot.bleReportSubscribed) "0x2A4D：已訂閱" else "0x2A4D：未訂閱",
            tone = if (snapshot.bleReportSubscribed) UiTone.ACTIVE else UiTone.NEUTRAL,
            description = if (snapshot.bleReportSubscribed) {
                "主機已開啟標準按鍵通知通道，打字按鍵可正常送達主機。"
            } else {
                "標準按鍵傳送通道（CCCD）尚未啟用；主機配對連線後會自動訂閱。"
            }
        )
        val bootSubTone = when {
            snapshot.bleBootReportSubscribed &&
                snapshot.bleProtocolMode == BleHidGattProfile.PROTOCOL_MODE_BOOT -> UiTone.WARN
            snapshot.bleBootReportSubscribed -> UiTone.ACTIVE
            else -> UiTone.NEUTRAL
        }
        val bootSubDescription = when {
            snapshot.bleBootReportSubscribed &&
                snapshot.bleProtocolMode == BleHidGattProfile.PROTOCOL_MODE_BOOT ->
                "主機已訂閱 Boot 備援通道，目前按鍵透過相容精簡格式傳送。"
            snapshot.bleBootReportSubscribed ->
                "主機已同時訂閱 Boot 備援通道，但目前優先使用 0x2A4D 標準通道。"
            else ->
                "相容備援按鍵通道；一般主機使用 0x2A4D 標準通道時維持未訂閱屬正常。"
        }
        val bootSubPill = PillUiState(
            label = if (snapshot.bleBootReportSubscribed) "0x2A22 Boot：已訂閱" else "0x2A22 Boot：未訂閱",
            tone = bootSubTone,
            description = bootSubDescription
        )

        val safeTotal = snapshot.bleReportMapTotalBytes.coerceAtLeast(1)
        val clamped = snapshot.bleReportMapBytesRead.coerceIn(0, safeTotal)
        val progress = when {
            clamped >= safeTotal -> ReportMapProgressUiState(
                valueText = "$clamped / $safeTotal bytes ✓",
                ratio = 1f,
                tone = UiTone.ACTIVE,
                description = "主機已讀完 HID 按鍵描述表，成功辨識本機為標準藍牙鍵盤。"
            )
            clamped > 0 -> ReportMapProgressUiState(
                valueText = "$clamped / $safeTotal bytes...",
                ratio = clamped.toFloat() / safeTotal,
                tone = UiTone.WARN,
                description = "主機正在讀取 HID 按鍵描述表，讀完後即可開始接收按鍵。"
            )
            else -> ReportMapProgressUiState(
                valueText = "0 / $safeTotal bytes",
                ratio = 0f,
                tone = UiTone.NEUTRAL,
                description = "HID 鍵盤按鍵定義表（鍵盤規格書），主機初次配對時會自動讀取。"
            )
        }

        val telemetryParts = mutableListOf<String>()
        val reconnectMs = snapshot.lastReconnectDurationMs
        if (snapshot.state == BleHidState.CONNECTED && reconnectMs != null) {
            telemetryParts.add(String.format(Locale.US, "開機重連耗時：%.1f 秒", reconnectMs / 1000.0))
        }
        val leds = formatHostLeds(snapshot.hostLedMask)
        if (leds.isNotEmpty()) {
            telemetryParts.add("主機鍵盤 LED：$leds")
        }

        return BleDiagnosticsUiState(
            visible = visible,
            advertisingPill = advPill,
            protocolModePill = protocolPill,
            reportSubPill = reportSubPill,
            bootSubPill = bootSubPill,
            reportMapProgress = progress,
            txStatus = buildTxStatus(snapshot.txDiagnostics),
            telemetryText = telemetryParts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
        )
    }

    private fun buildTxStatus(tx: BleTxDiagnostics): TxStatusUiState {
        val (tone, description) = when (tx.lastStatusKind) {
            BleTxStatusKind.OK -> UiTone.ACTIVE to "BLE 按鍵封包傳送統計；最近一次按鍵已成功送達主機。"
            BleTxStatusKind.BEST_EFFORT_OK -> UiTone.WARN to "BLE 按鍵封包傳送統計；已以相容方式送出，若漏字可嘗試重連。"
            BleTxStatusKind.BLOCKED, BleTxStatusKind.FAILED -> UiTone.DANGER to "BLE 按鍵封包傳送統計；最近傳送受阻，請確認主機連線與訂閱狀態。"
            BleTxStatusKind.IDLE -> UiTone.NEUTRAL to "BLE 按鍵封包傳送統計，開始打字後會即時累計成功與失敗次數。"
        }
        return TxStatusUiState(
            text = formatTxStatus(tx),
            tone = tone,
            description = description
        )
    }

    private fun buildKeyboardTopBar(snapshot: BleHidSnapshot): KeyboardTopBarUiState {
        val (connLabel, connTone) = when (snapshot.state) {
            BleHidState.CONNECTED -> "BLE 已連線" to UiTone.ACTIVE
            BleHidState.CONNECTING -> {
                val switching = snapshot.switchingHostName
                if (switching != null) "正在切換至 $switching" to UiTone.WARN else "BLE 連線中" to UiTone.WARN
            }
            BleHidState.READY -> {
                if (snapshot.isBleAdvertising) "BLE 廣播待命" to UiTone.WARN else "BLE 未廣播" to UiTone.NEUTRAL
            }
            BleHidState.POWERED_OFF -> "電源關閉" to UiTone.WARN
            BleHidState.BLUETOOTH_OFF -> "藍牙未開啟" to UiTone.DANGER
            BleHidState.PERMISSION_REQUIRED -> "缺少權限" to UiTone.DANGER
            BleHidState.INITIALIZING -> "BLE 初始化中" to UiTone.NEUTRAL
            BleHidState.UNSUPPORTED -> "不支援 BLE" to UiTone.DANGER
        }
        val txUi = buildTxStatus(snapshot.txDiagnostics)
        return KeyboardTopBarUiState(
            connectionLabel = connLabel,
            connectionTone = connTone,
            txText = txUi.text,
            txTone = txUi.tone
        )
    }

    private fun buildPowerSection(snapshot: BleHidSnapshot): PowerSectionUiState {
        val canToggle = snapshot.state != BleHidState.UNSUPPORTED &&
            snapshot.state != BleHidState.BLUETOOTH_OFF
        val (hint, hintTone) = when {
            snapshot.state == BleHidState.UNSUPPORTED ->
                "此裝置不支援 BLE HID 鍵盤模擬" to UiTone.NEUTRAL
            snapshot.state == BleHidState.PERMISSION_REQUIRED ->
                "開啟時會先要求授予藍牙權限" to UiTone.WARN
            snapshot.state == BleHidState.BLUETOOTH_OFF ->
                "請先開啟手機藍牙後再操作鍵盤電源" to UiTone.NEUTRAL
            !snapshot.isKeyboardPoweredOn ->
                "目前為模擬關機（GATT 與廣播均已關閉）；打開開關即可測試重連" to UiTone.WARN
            else ->
                "電源開啟中；關閉開關可模擬實體鍵盤斷電（保留配對與訂閱紀錄）" to UiTone.ACTIVE
        }
        val isAdvertiseOnly = snapshot.powerOnReconnectMode == BlePowerOnReconnectMode.ADVERTISE_ONLY
        val reconnectHint = if (isAdvertiseOnly) {
            "開機後僅啟動 0x1812 廣播，等待 Kobo 主動掃描並重連（保留配對與 CCCD 訂閱紀錄）"
        } else {
            val targetLabel = snapshot.lastHostName ?: snapshot.lastHostAddress
            if (targetLabel != null) {
                "開機後啟動廣播，並主動連回上次主機「$targetLabel」（保留配對與 CCCD 訂閱紀錄）"
            } else {
                "開機後啟動廣播並嘗試主動連回上次主機（目前尚無已配對的上次主機紀錄）"
            }
        }
        return PowerSectionUiState(
            switchEnabled = canToggle,
            switchChecked = snapshot.isKeyboardPoweredOn,
            cardBorderTone = if (!snapshot.isKeyboardPoweredOn && canToggle) UiTone.WARN else UiTone.NEUTRAL,
            powerHint = hint,
            powerHintTone = hintTone,
            reconnectMode = snapshot.powerOnReconnectMode,
            reconnectModeHint = reconnectHint
        )
    }

    private fun buildDeviceNameSection(snapshot: BleHidSnapshot): DeviceNameSectionUiState {
        val displayName = snapshot.customDeviceName
            ?.takeIf { it.isNotBlank() }
            ?: BluetoothNamePolicy.DEFAULT_KEYBOARD_NAME
        return DeviceNameSectionUiState(
            displayName = displayName,
            renameError = snapshot.renameError
        )
    }

    private fun buildAdvertisingSection(snapshot: BleHidSnapshot): AdvertisingSectionUiState {
        val canToggle = snapshot.isKeyboardPoweredOn &&
            snapshot.state != BleHidState.UNSUPPORTED &&
            snapshot.state != BleHidState.BLUETOOTH_OFF
        val isOn = snapshot.isKeyboardPoweredOn && snapshot.isBleAdvertising
        val targetName = snapshot.customDeviceName
            ?.takeIf { it.isNotBlank() }
            ?: BluetoothNamePolicy.DEFAULT_KEYBOARD_NAME
        val broadcastName = snapshot.activeBroadcastName?.takeIf { it.isNotBlank() }
        val broadcastNameMismatch = snapshot.isBleAdvertising &&
            broadcastName != null &&
            broadcastName != targetName
        val (hint, tone) = when {
            snapshot.state == BleHidState.UNSUPPORTED ->
                "此裝置不支援 BLE Peripheral 廣播模式" to UiTone.NEUTRAL
            snapshot.state == BleHidState.PERMISSION_REQUIRED ->
                "開啟時會先要求授予藍牙權限" to UiTone.WARN
            snapshot.state == BleHidState.BLUETOOTH_OFF ->
                "請先開啟手機藍牙後再啟動 BLE 廣播" to UiTone.NEUTRAL
            !snapshot.isKeyboardPoweredOn ->
                "鍵盤模擬電源已關閉，請先開啟上方模擬電源開關" to UiTone.WARN
            broadcastNameMismatch ->
                "目前系統廣播名稱為「$broadcastName」（非「$targetName」），部分手機需至系統藍牙設定修改" to UiTone.WARN
            snapshot.isBleAdvertising -> {
                val shownName = broadcastName ?: targetName
                "正以「$shownName」持續廣播中（無需系統逾時確認），Kobo 可直接掃描連線" to UiTone.ACTIVE
            }
            else ->
                "目前未廣播，打開開關即可讓 Kobo 掃描到此 BLE 鍵盤" to UiTone.NEUTRAL
        }
        return AdvertisingSectionUiState(
            switchEnabled = canToggle,
            switchChecked = isOn,
            cardActive = isOn,
            hintText = hint,
            hintTone = tone,
            showDisconnectButton = snapshot.state == BleHidState.CONNECTED
        )
    }

    private fun buildHostListSection(snapshot: BleHidSnapshot): HostListSectionUiState {
        val poweredOn = snapshot.isKeyboardPoweredOn
        val rows = snapshot.bondedHosts.map { host ->
            val subtitle = when {
                !poweredOn && host.isLastUsed -> "上次使用 · ${host.address}（請先開啟電源）"
                !poweredOn -> "${host.address}（請先開啟電源）"
                host.isConnected -> "BLE 連線中"
                host.isLastUsed -> "上次使用 · ${host.address}"
                else -> host.address
            }
            val actionLabel = when {
                !poweredOn -> "電源關閉"
                host.isConnected -> "打字 →"
                else -> "連線"
            }
            HostRowUiState(
                name = host.name,
                address = host.address,
                subtitle = subtitle,
                actionLabel = actionLabel,
                isConnected = host.isConnected && poweredOn,
                isInteractive = poweredOn
            )
        }
        return HostListSectionUiState(
            rows = rows,
            emptyMessage = "尚無已配對裝置。請確認 BLE HID 廣播已開啟，並直接從 Kobo 端掃描配對。"
        )
    }
}

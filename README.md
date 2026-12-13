# KoboDeck BT Keyboard (BLE HOGP JIS 109A / 中文注音)

將 Android 手機（Android 9+ / API 28+）透過原生 BLE GATT Server 模擬為 **標準 BLE HID（HOGP `0x1812`）鍵盤**，支援 **日規 JIS 109A** 與 **中文美規 US ANSI + 台灣注音** 雙版面，並提供 Pomera 風格 OLED 低眩光全螢幕橫向鍵盤。

## 功能特色

- **純 BLE HID over GATT Profile (HOGP v1.0)**：循序註冊 `0x180A`（Device Info）→ `0x180F`（Battery）→ `0x1812`（HID）服務，免觸發系統可被搜尋視窗，直接相容 KoboDeck、Linux、Windows、macOS 與平板。
- **完整 JIS 109A 與雙版面切換**：65-byte BLE Report Map 宣告 `0x00..0xE7`（無 Report ID），支援 `半/全`、`かな`、`英数`、`変換`、`無変換`、`¥|`、`\_`（ろ）、L 型 JIS Enter，並可一鍵切換為中文 US ANSI + 41 個注音符號版面。
- **專為長文與除錯設計的控制工具**：模擬實體鍵盤斷電／開機重連策略、即時 HOGP 握手診斷（廣播／Protocol Mode／`0x2A4D` & `0x2A22` 訂閱／Report Map 讀取進度／主機 LED）、自訂藍牙廣播名稱與退出自動還原。
- **長文打字手感**：多點觸控 Shift / Left Ctrl / Right Ctrl / Alt 組合鍵、單擊黏滯與雙擊 Shift Lock、方向鍵與刪除鍵自動連發、右上角返回鍵雙擊或 0.4 秒長按防誤觸退出。

---

## 系統架構說明

專案採「**畫面與邏輯分離、純 JVM 核心可測、單一職責模組化**」分層設計：

```text
MainActivity（生命週期 / 系統廣播 / 權限 / 全螢幕切換）
 ├── ui/（畫面與邏輯分離）
 │    ├── ControlPanelPresenter       [純 JVM] BleHidSnapshot + 版面 → ControlPanelUiState
 │    ├── ControlPanelUiState         [純 JVM] 各功能區塊不可變 UI 狀態與 Callbacks
 │    ├── ControlPanelView            容器 ScrollView，組合 7 個獨立功能卡片
 │    ├── OledTheme                   共用 OLED 低眩光色票、尺寸與輕量 View 工廠
 │    └── sections/                   HeroAndLayout / StatusDiagnostics / PowerReconnect /
 │                                    DeviceName / Advertising / HostList / PairingGuide
 ├── keyboard/（雙版面虛擬鍵盤）
 │    ├── KeyboardLayoutSpecs         [純 JVM] 宣告式 6 列 15u 鍵盤規格（JIS / ZH_US）
 │    ├── VirtualKeyboardModel        [純 JVM] 幾何排版計算器 + 多點觸控／修飾鍵狀態機
 │    ├── VirtualKeyboardRenderer     獨立 Canvas 繪製器（共用 OledColors）
 │    └── VirtualKeyboardView         觸控派發、觸覺回饋與連發／長按計時器
 ├── hid/（純 BLE HID 平台與協定層）
 │    ├── BleHidCoordinator           對外協調入口：權限檢查、已配對主機清單、快照輸出
 │    ├── BleGattServerEngine         GATT Server 生命週期、統一 teardown、讀寫回呼
 │    ├── BleHostSessionStore         [純 JVM] 單一多主機工作階段表與通知目標路由
 │    ├── BleAdvertiserController     0x1812 低延遲廣播、名稱過長降級與延遲重啟
 │    ├── BleReportDispatcher         單執行緒按鍵序列派發、notify 同步與放開重試
 │    ├── BluetoothNameController     系統藍牙名稱覆寫與退出還原（搭配 BluetoothNamePolicy）
 │    └── 協定定義                    BleHidGattProfile / HidKeyboardDescriptor / HidUsage / BleHidModels
 └── settings/（設定與常數集中層）
      ├── AppSettingsStore            統一封裝所有 SharedPreferences 讀寫與訂閱 MAC 持久化
      └── AppConstants                集中管理 BLE 與鍵盤互動時間常數
```

### 常見擴充方式

- **新增第三種鍵盤版面**：在 `KeyboardLayoutSpecs.kt` 的 `KeyboardLayoutType` 新增列舉與對應的 15u 規格清單，並於 `ControlPanelPresenter` 與 `HeroAndLayoutSectionView` 補上切換項目。
- **調整控制面板文案或診斷條件**：直接修改純 JVM 的 `ControlPanelPresenter.kt`，並於 `ControlPanelPresenterTest` 補上單元測試，無需改動 Android View 排版。
- **新增控制面板功能卡片**：在 `ControlPanelUiState.kt` 增加該區塊狀態資料類別，於 `ui/sections/` 建立新卡片 View，最後掛入 `ControlPanelView` 即可。

---

## 本機建置與測試

```bash
./gradlew testDebugUnitTest assembleRelease
```

簽署版 APK 產出路徑：`app/build/outputs/apk/release/app-release.apk`。

## 與 KoboDeck 配對使用

1. 開啟 App 並授予藍牙權限，確認 **「BLE HID 廣播 (UUID 0x1812)」** 已開啟。
2. 在 Kobo 端開啟 **`[ ☰ 設定 ] → [ 接続 ]`**，掃描並配對此手機（若先前配對過無法連線，請兩端先「忘記裝置」）。
3. 依所選配置，在 Kobo / 主機端選擇 **`JIS 配列`** 或標準 **美規 US／注音** 輸入法。
4. 點擊上方主按鈕進入全螢幕橫向鍵盤；點擊右上角 **`✕ 戻る`／`✕ 返回`**（雙擊或長按 0.4 秒）可回到控制面板。

pub mod agent;
pub mod mtk;

use crate::ui::BtDeviceRow;
use std::sync::{mpsc, Arc, Mutex};
use std::thread;
use std::time::{Duration, Instant};

/// How often the worker re-reads discovered devices while a scan is running.
const SCAN_POLL_INTERVAL: Duration = Duration::from_secs(2);
/// Discovery is stopped automatically after this long to save battery.
const SCAN_MAX_DURATION: Duration = Duration::from_secs(60);

#[derive(Debug, Clone)]
pub struct BtStatusSnapshot {
    pub powered: bool,
    pub scanning: bool,
    pub status_text: String,
    pub passkey_hint: Option<String>,
    pub devices: Vec<BtDeviceRow>,
    pub was_activated: bool,
}

impl Default for BtStatusSnapshot {
    fn default() -> Self {
        Self {
            powered: false,
            scanning: false,
            status_text: "Bluetooth 待機中".to_string(),
            passkey_hint: None,
            devices: Vec::new(),
            was_activated: false,
        }
    }
}

/// Thread-safe handle the pairing agent (running on the D-Bus executor thread) uses to push
/// passkey / confirmation prompts to the E-Ink UI while the BT worker is blocked in `Pair`.
#[derive(Clone)]
pub struct PairingSink {
    tx: Arc<Mutex<mpsc::Sender<Option<String>>>>,
}

impl PairingSink {
    pub fn show(&self, text: String) {
        if let Ok(tx) = self.tx.lock() {
            let _ = tx.send(Some(text));
        }
    }

    pub fn clear(&self) {
        if let Ok(tx) = self.tx.lock() {
            let _ = tx.send(None);
        }
    }
}

/// Platform-agnostic Bluetooth controller trait so non-MTK Kobo models (e.g. i.MX6 BlueZ)
/// can be added later without changing UI or main loop logic.
pub trait BluetoothBackend: Send {
    fn refresh_status(&mut self) -> BtStatusSnapshot;
    fn set_powered(&mut self, enabled: bool) -> Result<(), String>;
    fn set_scanning(&mut self, enabled: bool) -> Result<(), String>;
    fn connect_device(&mut self, mac: &str) -> Result<Option<String>, String>;
    fn disconnect_device(&mut self, mac: &str) -> Result<(), String>;
    fn remove_device(&mut self, _mac: &str) -> Result<(), String> {
        Err("未対応".to_string())
    }
    fn was_activated(&self) -> bool;
    /// Receives the UI prompt channel used by the pairing agent. Default: unused.
    fn attach_pairing_sink(&mut self, _sink: PairingSink) {}
}

#[derive(Debug, Clone)]
pub enum BtCommand {
    Refresh,
    SetPowered(bool),
    ToggleScan,
    Connect(String),
    Disconnect(String),
    Remove(String),
    AutoReconnect(String),
        Shutdown,
}

#[derive(Debug, Clone)]
pub enum BtEvent {
    StatusUpdated(BtStatusSnapshot),
    DeviceConnected { mac: String, name: String },
    Notice(String),
}

/// Non-blocking background worker owning the `BluetoothBackend` so slow D-Bus calls (1-3s)
/// never stall keyboard typing or E-Ink touch responsiveness.
pub struct BluetoothService {
    cmd_tx: mpsc::Sender<BtCommand>,
    evt_rx: mpsc::Receiver<BtEvent>,
    hint_rx: mpsc::Receiver<Option<String>>,
    passkey_hint: Option<String>,
    latest: BtStatusSnapshot,
}

impl BluetoothService {
    pub fn spawn(mut backend: Box<dyn BluetoothBackend>) -> Self {
        let (cmd_tx, cmd_rx) = mpsc::channel::<BtCommand>();
        let (evt_tx, evt_rx) = mpsc::channel::<BtEvent>();
        let (hint_tx, hint_rx) = mpsc::channel::<Option<String>>();
        backend.attach_pairing_sink(PairingSink {
            tx: Arc::new(Mutex::new(hint_tx)),
        });

        thread::spawn(move || {
            let mut scanning = false;
            let mut scan_started: Option<Instant> = None;
            let mut last_devices: Vec<BtDeviceRow> = Vec::new();
            let publish = |snap: BtStatusSnapshot,
                           scanning: &mut bool,
                           scan_started: &mut Option<Instant>,
                           last_devices: &mut Vec<BtDeviceRow>| {
                *scanning = snap.scanning;
                if !*scanning {
                    *scan_started = None;
                }
                *last_devices = snap.devices.clone();
                let _ = evt_tx.send(BtEvent::StatusUpdated(snap));
            };
            loop {
                // While discovery is active, wake up periodically to pull newly found devices
                // (Android HID phones, keyboards in pairing mode, ...) into the list.
                let cmd = if scanning {
                    match cmd_rx.recv_timeout(SCAN_POLL_INTERVAL) {
                        Ok(cmd) => cmd,
                        Err(mpsc::RecvTimeoutError::Timeout) => {
                            let expired = scan_started
                                .map(|t| t.elapsed() >= SCAN_MAX_DURATION)
                                .unwrap_or(false);
                            if expired {
                                let _ = backend.set_scanning(false);
                            }
                            let snap = backend.refresh_status();
                            scanning = snap.scanning;
                            if !scanning {
                                scan_started = None;
                            }
                            if expired || snap.devices != last_devices {
                                last_devices = snap.devices.clone();
                                let _ = evt_tx.send(BtEvent::StatusUpdated(snap));
                            }
                            continue;
                        }
                        Err(mpsc::RecvTimeoutError::Disconnected) => break,
                    }
                } else {
                    match cmd_rx.recv() {
                        Ok(cmd) => cmd,
                        Err(_) => break,
                    }
                };
                match cmd {
                    BtCommand::Shutdown => break,
                    BtCommand::Refresh => {
                        let snap = backend.refresh_status();
                        publish(snap, &mut scanning, &mut scan_started, &mut last_devices);
                    }
                    BtCommand::SetPowered(on) => {
                        let _ = evt_tx.send(BtEvent::Notice(if on {
                            "Bluetooth を起動中...".to_string()
                        } else {
                            "Bluetooth を停止中...".to_string()
                        }));
                        if let Err(e) = backend.set_powered(on) {
                            let _ = evt_tx.send(BtEvent::Notice(format!("BT エラー: {}", e)));
                        }
                        let snap = backend.refresh_status();
                        publish(snap, &mut scanning, &mut scan_started, &mut last_devices);
                    }
                    BtCommand::ToggleScan => {
                        let target = !scanning;
                        if target {
                            scan_started = Some(Instant::now());
                        } else {
                            scan_started = None;
                        }
                        if let Err(e) = backend.set_scanning(target) {
                            let _ = evt_tx.send(BtEvent::Notice(format!("スキャン失敗: {}", e)));
                        }
                        let snap = backend.refresh_status();
                        publish(snap, &mut scanning, &mut scan_started, &mut last_devices);
                    }
                    BtCommand::Connect(mac) => {
                        let _ = evt_tx.send(BtEvent::Notice(format!("接続中 ({})...", mac)));
                        // Show the "pairing" state in the menu immediately (the Pair call blocks).
                        let mut pre = backend.refresh_status();
                        pre.status_text = format!("ペアリング/接続中 ({})...", mac);
                        let _ = evt_tx.send(BtEvent::StatusUpdated(pre));
                        match backend.connect_device(&mac) {
                            Ok(name_opt) => {
                                let name = name_opt.unwrap_or_else(|| mac.clone());
                                let _ = evt_tx.send(BtEvent::DeviceConnected {
                                    mac: mac.clone(),
                                    name: name.clone(),
                                });
                                let _ = evt_tx.send(BtEvent::Notice(format!("接続完了: {}", name)));
                            }
                            Err(e) => {
                                let _ = evt_tx.send(BtEvent::Notice(format!("接続失敗: {}", e)));
                            }
                        }
                        let snap = backend.refresh_status();
                        publish(snap, &mut scanning, &mut scan_started, &mut last_devices);
                    }
                    BtCommand::Disconnect(mac) => {
                        let _ = backend.disconnect_device(&mac);
                        let snap = backend.refresh_status();
                        publish(snap, &mut scanning, &mut scan_started, &mut last_devices);
                    }
                    
                    BtCommand::Remove(mac) => {
                        let _ = evt_tx.send(BtEvent::Notice(format!("ペア解除中 ({})...", mac)));
                        match backend.remove_device(&mac) {
                            Ok(()) => {
                                let _ = evt_tx.send(BtEvent::Notice("ペア解除しました".to_string()));
                            }
                            Err(e) => {
                                let _ = evt_tx.send(BtEvent::Notice(format!("解除失敗: {}", e)));
                            }
                        }
                        let snap = backend.refresh_status();
                        publish(snap, &mut scanning, &mut scan_started, &mut last_devices);
                    }


                    BtCommand::AutoReconnect(mac) => {
                        if backend.set_powered(true).is_ok() {
                            if let Ok(name_opt) = backend.connect_device(&mac) {
                                let name = name_opt.unwrap_or_else(|| mac.clone());
                                let _ = evt_tx.send(BtEvent::DeviceConnected { mac, name });
                            }
                        }
                        let snap = backend.refresh_status();
                        publish(snap, &mut scanning, &mut scan_started, &mut last_devices);
                    }
                }
            }
        });

        Self {
            cmd_tx,
            evt_rx,
            hint_rx,
            passkey_hint: None,
            latest: BtStatusSnapshot::default(),
        }
    }

    pub fn send(&self, cmd: BtCommand) {
        let _ = self.cmd_tx.send(cmd);
    }

    pub fn poll_events(&mut self) -> Vec<BtEvent> {
        let mut out = Vec::new();

        // Pairing prompts from the D-Bus agent thread (passkey / confirmation code).
        let mut hint_changed = false;
        while let Ok(hint) = self.hint_rx.try_recv() {
            if let Some(ref text) = hint {
                out.push(BtEvent::Notice(text.clone()));
            }
            self.passkey_hint = hint;
            hint_changed = true;
        }

        while let Ok(ev) = self.evt_rx.try_recv() {
            match ev {
                BtEvent::StatusUpdated(mut snap) => {
                    snap.passkey_hint = self.passkey_hint.clone();
                    self.latest = snap.clone();
                    out.push(BtEvent::StatusUpdated(snap));
                }
                BtEvent::DeviceConnected { .. } => {
                    // Pairing finished: drop the passkey banner.
                    self.passkey_hint = None;
                    self.latest.passkey_hint = None;
                    out.push(ev);
                }
                other => out.push(other),
            }
        }

        if hint_changed {
            self.latest.passkey_hint = self.passkey_hint.clone();
            out.push(BtEvent::StatusUpdated(self.latest.clone()));
        }
        out
    }

    pub fn latest(&self) -> &BtStatusSnapshot {
        &self.latest
    }

    pub fn was_activated(&self) -> bool {
        self.latest.was_activated
    }
}

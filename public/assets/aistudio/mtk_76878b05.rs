use crate::bluetooth::agent::PairingAgent;
use crate::bluetooth::{BluetoothBackend, BtStatusSnapshot, PairingSink};
use crate::ui::BtDeviceRow;
use std::fs;
use std::path::Path;
use std::process::{Command, Stdio};
use std::thread;
use std::time::Duration;

const MTK_DBUS_DEST: &str = "com.kobo.mtk.bluedroid";
const ADAPTER_PATH: &str = "/org/bluez/hci0";

/// `Pair` waits for the user to compare / type the passkey, so it needs a long reply timeout
/// (dbus-send defaults to 25s).
const PAIR_TIMEOUT_MS: u32 = 60_000;
const CONNECT_TIMEOUT_MS: u32 = 30_000;

const PROFILE_TIMEOUT_MS: u32 = 12_000;
const UUID_CLASSIC_HID: &str = "00001124-0000-1000-8000-00805f9b34fb";
const UUID_BLE_HOGP: &str = "00001812-0000-1000-8000-00805f9b34fb";

fn sysfs_key_cap_has_keyboard(cap: &str) -> bool {
    let Some(last) = cap.split_whitespace().last() else {
        return false;
    };
    let Ok(low) = u64::from_str_radix(last, 16) else {
        return false;
    };
    // KEY_Q (16), KEY_ENTER (28), KEY_A (30): 皆 < 32，相容 32/64-bit 核心
    const MASK: u64 = (1 << 16) | (1 << 28) | (1 << 30);
    (low & MASK) == MASK
}

fn has_evdev_keyboard() -> bool {
    for idx in 0..24 {
        let cap_path = format!("/sys/class/input/event{}/device/capabilities/key", idx);
        if let Ok(cap) = fs::read_to_string(&cap_path) {
            if sysfs_key_cap_has_keyboard(&cap) {
                return true;
            }
        }
    }
    false
}

fn wait_evdev_keyboard(total: Duration) -> bool {
    let step = Duration::from_millis(300);
    let mut waited = Duration::ZERO;
    loop {
        if has_evdev_keyboard() {
            return true;
        }
        if waited >= total {
            return false;
        }
        thread::sleep(step);
        waited += step;
    }
}

fn log_input_devices(tag: &str) {
    let mut items = Vec::new();
    for idx in 0..24 {
        let base = format!("/sys/class/input/event{}", idx);
        if !Path::new(&base).exists() {
            continue;
        }
        let name = fs::read_to_string(format!("{}/device/name", base))
            .map(|s| s.trim().to_string())
            .unwrap_or_else(|_| "?".to_string());
        let uhid = fs::read_link(&base)
            .map(|p| p.to_string_lossy().contains("uhid"))
            .unwrap_or(false);
        let key_cap = fs::read_to_string(format!("{}/device/capabilities/key", base))
            .unwrap_or_default();
        let is_kbd = sysfs_key_cap_has_keyboard(&key_cap);
        items.push(format!(
            "event{}({},uhid={},kbd={})",
            idx, name, uhid as u8, is_kbd as u8
        ));
    }
    eprintln!("[bt-mtk] {} inputs: [{}]", tag, items.join(", "));
}


/// MediaTek Kobo Bluetooth backend (`com.kobo.mtk.bluedroid` D-Bus wrapper)
/// targeting Kobo Clara BW / Clara Colour / Libra Colour / Elipsa 2E.
pub struct MtkBluedroidBackend {
    powered: bool,
    scanning: bool,
    status_text: String,
    devices: Vec<BtDeviceRow>,
    was_activated: bool,
    sink: Option<PairingSink>,
    agent: Option<PairingAgent>,
    agent_registered: bool,
    agent_error: Option<String>,
    introspected: bool,
}

impl MtkBluedroidBackend {
    pub fn new() -> Self {
        Self {
            powered: false,
            scanning: false,
            status_text: "Bluetooth 待機中".to_string(),
            devices: Vec::new(),
            was_activated: false,
            sink: None,
            agent: None,
            agent_registered: false,
            agent_error: None,
            introspected: false,
        }
    }

    fn is_wmt_ready() -> bool {
        Path::new("/dev/stpbt").exists()
    }

    /// Cold-boot WMT chipset initialization matching Nickel's `MTK.cpp` sequence
    /// when neither Wi-Fi nor Bluetooth has been powered on since boot.
    fn ensure_wmt_loaded(&mut self) -> Result<(), String> {
        if Self::is_wmt_ready() {
            return Ok(());
        }
        eprintln!("[bt-mtk] /dev/stpbt missing; initializing MTK WMT radio stack...");
        self.status_text = "MTK 無線チップを初期化中...".to_string();

        // Find wmt_drv.ko under /drivers/*/mt66xx/wmt_drv.ko
        if let Ok(entries) = fs::read_dir("/drivers") {
            for entry in entries.flatten() {
                let ko = entry.path().join("mt66xx/wmt_drv.ko");
                if ko.exists() {
                    let _ = Command::new("insmod").arg(&ko).status();
                    break;
                }
            }
        }
        let _ = Command::new("/usr/bin/wmt_loader").status();
        let _ = Command::new("/usr/bin/wmt_launcher")
            .args(["-p", "/lib/firmware"])
            .current_dir("/")
            .stdin(Stdio::null())
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .spawn();

        for _ in 0..20 {
            if Self::is_wmt_ready() {
                break;
            }
            thread::sleep(Duration::from_millis(250));
        }

        // WMT power-on handshake (briefly wakes connsys, then Wi-Fi function is turned off)
        let _ = fs::write("/proc/driver/wmt_dbg", "0xDB9DB9\n");
        let _ = fs::write("/proc/driver/wmt_dbg", "7 9 0\n");
        thread::sleep(Duration::from_millis(800));
        let _ = fs::write("/proc/driver/wmt_dbg", "0xDB9DB9\n");
        let _ = fs::write("/proc/driver/wmt_dbg", "7 9 1\n");
        let _ = fs::write("/dev/wmtWifi", "1\n");
        thread::sleep(Duration::from_millis(400));

        if Self::is_wmt_ready() {
            Ok(())
        } else {
            Err("WMT ドライバ (/dev/stpbt) を起動できません".to_string())
        }
    }

    fn dbus_call(&self, object_path: &str, method: &str, extra_args: &[&str]) -> Result<String, String> {
        self.dbus_call_timeout(object_path, method, extra_args, None)
    }

    fn dbus_call_timeout(
        &self,
        object_path: &str,
        method: &str,
        extra_args: &[&str],
        timeout_ms: Option<u32>,
    ) -> Result<String, String> {
        let mut cmd = Command::new("dbus-send");
        cmd.arg("--system").arg("--print-reply");
        if let Some(ms) = timeout_ms {
            cmd.arg(format!("--reply-timeout={}", ms));
        }
        cmd.arg(format!("--dest={}", MTK_DBUS_DEST))
            .arg(object_path)
            .arg(method);
        cmd.args(extra_args);
        let output = cmd
            .output()
            .map_err(|e| format!("dbus-send 実行失敗: {}", e))?;
        if output.status.success() {
            Ok(String::from_utf8_lossy(&output.stdout).into_owned())
        } else {
            let err = String::from_utf8_lossy(&output.stderr).trim().to_string();
            Err(if err.is_empty() {
                format!("D-Bus error ({:?})", output.status.code())
            } else {
                err
            })
        }
    }

    fn get_device_bool(&self, dev_path: &str, prop: &str) -> bool {
        let prop_arg = format!("string:{}", prop);
        self.dbus_call(
            dev_path,
            "org.freedesktop.DBus.Properties.Get",
            &["string:org.bluez.Device1", &prop_arg],
        )
        .map(|o| o.contains("boolean true"))
        .unwrap_or(false)
    }

    fn wait_device_bool(&self, dev_path: &str, prop: &str, total: Duration) -> bool {
        let step = Duration::from_millis(500);
        let mut waited = Duration::ZERO;
        loop {
            if self.get_device_bool(dev_path, prop) {
                return true;
            }
            if waited >= total {
                return false;
            }
            thread::sleep(step);
            waited += step;
        }
    }

    /// Exports + registers our `org.bluez.Agent1` as default agent on the MTK stack.
    /// Nickel's own agent is frozen (SIGSTOP) while KoboDeck runs, so without this every
    /// SSP confirmation is rejected and the peer reports "key mismatch".
    fn ensure_agent(&mut self) {
        if self.agent_registered {
            return;
        }
        if self.agent.is_none() {
            let Some(sink) = self.sink.clone() else {
                return;
            };
            match PairingAgent::start(sink) {
                Ok(a) => self.agent = Some(a),
                Err(e) => {
                    eprintln!("[bt-mtk] Pairing agent start failed: {}", e);
                    self.agent_error = Some(e);
                    return;
                }
            }
        }
        if let Some(agent) = self.agent.as_ref() {
            match agent.register(MTK_DBUS_DEST) {
                Ok(_) => {
                    self.agent_registered = true;
                    self.agent_error = None;
                }
                Err(e) => {
                    eprintln!("[bt-mtk] Pairing agent registration failed: {}", e);
                    self.agent_error = Some(e);
                }
            }
        }
    }

    /// One-shot diagnostic dump of the interfaces the MTK daemon exposes (goes to kobodeck.log).
    fn log_introspection_once(&mut self) {
        if self.introspected {
            return;
        }
        self.introspected = true;
        for path in ["/", "/org/bluez", ADAPTER_PATH] {
            match self.dbus_call(path, "org.freedesktop.DBus.Introspectable.Introspect", &[]) {
                Ok(xml) => {
                    let ifaces: Vec<&str> = xml
                        .lines()
                        .map(|l| l.trim())
                        .filter(|l| l.starts_with("<interface name=") || l.starts_with("<node name="))
                        .collect();
                    eprintln!("[bt-mtk] Introspect {} -> {}", path, ifaces.join(" "));
                }
                Err(e) => eprintln!("[bt-mtk] Introspect {} failed: {}", path, e),
            }
        }
    }

    fn query_powered(&self) -> bool {
        if !Self::is_wmt_ready() {
            return false;
        }
        self.dbus_call(
            ADAPTER_PATH,
            "org.freedesktop.DBus.Properties.Get",
            &["string:org.bluez.Adapter1", "string:Powered"],
        )
        .map(|out| out.contains("boolean true"))
        .unwrap_or(false)
    }

    fn query_discovering(&self) -> bool {
        self.dbus_call(
            ADAPTER_PATH,
            "org.freedesktop.DBus.Properties.Get",
            &["string:org.bluez.Adapter1", "string:Discovering"],
        )
        .map(|out| out.contains("boolean true"))
        .unwrap_or(true)
    }

    fn set_adapter_bool(&self, prop: &str, val: bool) {
        let prop_arg = format!("string:{}", prop);
        let val_arg = format!("variant:boolean:{}", if val { "true" } else { "false" });
        let _ = self.dbus_call(
            ADAPTER_PATH,
            "org.freedesktop.DBus.Properties.Set",
            &["string:org.bluez.Adapter1", &prop_arg, &val_arg],
        );
    }

    fn log_device_props(&self, tag: &str, dev_path: &str) -> String {
        match self.dbus_call(
            dev_path,
            "org.freedesktop.DBus.Properties.GetAll",
            &["string:org.bluez.Device1"],
        ) {
            Ok(out) => {
                let compact: Vec<&str> = out
                    .lines()
                    .map(|l| l.trim())
                    .filter(|l| {
                        l.contains("\"Name\"")
                            || l.contains("\"Address\"")
                            || l.contains("\"Paired\"")
                            || l.contains("\"Trusted\"")
                            || l.contains("\"Connected\"")
                            || l.contains("\"UUIDs\"")
                            || l.contains("\"00001124")
                            || l.contains("\"00001812")
                            || l.contains("boolean ")
                    })
                    .collect();
                eprintln!("[bt-mtk] {} {} -> {}", tag, dev_path, compact.join(" | "));
                out
            }
            Err(e) => {
                eprintln!("[bt-mtk] {} {} GetAll failed: {}", tag, dev_path, e);
                String::new()
            }
        }
    }

    fn query_devices(&self) -> Vec<BtDeviceRow> {
        if !self.powered {
            return Vec::new();
        }
        match self.dbus_call("/", "org.freedesktop.DBus.ObjectManager.GetManagedObjects", &[]) {
            Ok(out) => parse_managed_objects(&out)
                .into_iter()
                .filter(|d| d.paired || d.connected || !is_mac_like_name(&d.name, &d.mac))
                .collect(),
            Err(_) => Vec::new(),
        }
    }


    fn clear_pairing_prompt(&self) {
        if let Some(s) = self.sink.as_ref() {
            s.clear();
        }
    }
}

impl BluetoothBackend for MtkBluedroidBackend {
    fn attach_pairing_sink(&mut self, sink: PairingSink) {
        self.sink = Some(sink);
    }

    fn refresh_status(&mut self) -> BtStatusSnapshot {
        self.powered = self.query_powered();
        if !self.powered {
            self.scanning = false;
            self.devices.clear();
            self.agent_registered = false;
        } else {
            self.was_activated = true;
            if self.scanning && !self.query_discovering() {
                // Bluedroid inquiry ends by itself after ~10-12s; keep it alive while scanning.
                let _ = self.dbus_call(ADAPTER_PATH, "org.bluez.Adapter1.StartDiscovery", &[]);
            }
            self.devices = self.query_devices();
        }
        BtStatusSnapshot {
            powered: self.powered,
            scanning: self.scanning,
            status_text: self.status_text.clone(),
            passkey_hint: None,
            devices: self.devices.clone(),
            was_activated: self.was_activated,
        }
    }

    fn set_powered(&mut self, enabled: bool) -> Result<(), String> {
        if enabled {
            self.ensure_wmt_loaded()?;
            self.was_activated = true;
            let _ = self.dbus_call("/", "com.kobo.bluetooth.BluedroidManager1.On", &[]);
            self.dbus_call(
                ADAPTER_PATH,
                "org.freedesktop.DBus.Properties.Set",
                &[
                    "string:org.bluez.Adapter1",
                    "string:Powered",
                    "variant:boolean:true",
                ],
            )?;
            self.set_adapter_bool("Pairable", true);
            // Ensure Wi-Fi function stays off for maximum battery life
            let _ = fs::write("/dev/wmtWifi", "0\n");
            self.powered = true;
            self.log_introspection_once();
            self.ensure_agent();
            self.status_text = if self.agent_registered {
                "Bluetooth ON（Wi-Fi 省電力オフ）".to_string()
            } else {
                format!(
                    "Bluetooth ON（ペアリング用エージェント未登録: {}）",
                    self.agent_error.as_deref().unwrap_or("不明")
                )
            };
        } else {
            self.scanning = false;
            self.set_adapter_bool("Discoverable", false);
            let _ = self.dbus_call(ADAPTER_PATH, "org.bluez.Adapter1.StopDiscovery", &[]);
            if self.agent_registered {
                if let Some(agent) = self.agent.as_ref() {
                    agent.unregister(MTK_DBUS_DEST);
                }
            }
            self.agent_registered = false;
            let _ = self.dbus_call(
                ADAPTER_PATH,
                "org.freedesktop.DBus.Properties.Set",
                &[
                    "string:org.bluez.Adapter1",
                    "string:Powered",
                    "variant:boolean:false",
                ],
            );
            let _ = self.dbus_call("/", "com.kobo.bluetooth.BluedroidManager1.Off", &[]);
            self.powered = false;
            self.status_text = "Bluetooth OFF".to_string();
        }
        Ok(())
    }

    fn set_scanning(&mut self, enabled: bool) -> Result<(), String> {
        if enabled {
            if !self.powered {
                self.set_powered(true)?;
            }
            self.ensure_agent();
            self.set_adapter_bool("Pairable", true);
            self.set_adapter_bool("Discoverable", true);
            self.dbus_call(ADAPTER_PATH, "org.bluez.Adapter1.StartDiscovery", &[])?;
            self.scanning = true;
            self.status_text = "周辺キーボードを検索中（検出可能）...".to_string();
        } else {
            let _ = self.dbus_call(ADAPTER_PATH, "org.bluez.Adapter1.StopDiscovery", &[]);
            self.set_adapter_bool("Discoverable", false);
            self.scanning = false;
            self.status_text = "スキャン停止".to_string();
        }
        Ok(())
    }

    fn connect_device(&mut self, mac: &str) -> Result<Option<String>, String> {
        if !self.powered {
            self.set_powered(true)?;
        }
        if self.scanning {
            let _ = self.dbus_call(ADAPTER_PATH, "org.bluez.Adapter1.StopDiscovery", &[]);
            self.scanning = false;
        }
        self.set_adapter_bool("Pairable", true);
        self.ensure_agent();
        let dev_path = format!("{}/dev_{}", ADAPTER_PATH, mac.replace(':', "_"));
        let _ = self.log_device_props("pre-connect", &dev_path);

        // Kobo MTK Bluedroid requires Trusted=true BEFORE calling Pair().
        if let Err(e) = self.dbus_call(
            &dev_path,
            "org.freedesktop.DBus.Properties.Set",
            &[
                "string:org.bluez.Device1",
                "string:Trusted",
                "variant:boolean:true",
            ],
        ) {
            eprintln!("[bt-mtk] Pre-pair Set Trusted({}) failed: {}", mac, e);
        } else {
            let _ = self.wait_device_bool(&dev_path, "Trusted", Duration::from_secs(2));
        }

        // 1) Pair (with agent answering passkey / confirmation) if not yet bonded.
        if !self.get_device_bool(&dev_path, "Paired") {
            self.status_text = format!("ペアリング中 ({})...", mac);
            eprintln!(
                "[bt-mtk] Pair({}) start (agent_registered={})",
                mac, self.agent_registered
            );
            let pair_res = self.dbus_call_timeout(
                &dev_path,
                "org.bluez.Device1.Pair",
                &[],
                Some(PAIR_TIMEOUT_MS),
            );
            let pair_err = match pair_res {
                Ok(_) => None,
                Err(e) if e.contains("AlreadyExists") => None,
                Err(e) => {
                    eprintln!("[bt-mtk] Pair({}) returned: {}", mac, e);
                    Some(e)
                }
            };
            let paired = self.wait_device_bool(&dev_path, "Paired", Duration::from_secs(5));
            self.clear_pairing_prompt();
            if !paired {
                let reason = pair_err.unwrap_or_else(|| "Paired=false".to_string());
                let hint = if !self.agent_registered {
                    format!(
                        "（エージェント未登録: {}）",
                        self.agent_error.as_deref().unwrap_or("不明")
                    )
                } else if reason.contains("AuthenticationFailed")
                    || reason.contains("AuthenticationRejected")
                {
                    "（一度「解除」して相手側からも削除後に再試行）".to_string()
                } else {
                    String::new()
                };
                self.status_text = format!("ペアリング失敗 ({})", mac);
                return Err(format!("ペアリング失敗{}: {}", hint, short_err(&reason)));
            }
            eprintln!("[bt-mtk] Pair({}) OK", mac);
        }

        let _ = self.dbus_call(
            &dev_path,
            "org.freedesktop.DBus.Properties.Set",
            &[
                "string:org.bluez.Device1",
                "string:Trusted",
                "variant:boolean:true",
            ],
        );

        // 2) Connect general profiles first.
        self.status_text = format!("接続中 ({})...", mac);
        let mut connect_err: Option<String> = None;
        match self.dbus_call_timeout(
            &dev_path,
            "org.bluez.Device1.Connect",
            &[],
            Some(CONNECT_TIMEOUT_MS),
        ) {
            Ok(_) => {}
            Err(e) if e.contains("AlreadyConnected") => {
                let _ = self.dbus_call(ADAPTER_PATH, "org.bluez.Adapter1.StartDiscovery", &[]);
                thread::sleep(Duration::from_secs(2));
                let _ = self.dbus_call(ADAPTER_PATH, "org.bluez.Adapter1.StopDiscovery", &[]);
                if let Err(e2) = self.dbus_call_timeout(
                    &dev_path,
                    "org.bluez.Device1.Connect",
                    &[],
                    Some(CONNECT_TIMEOUT_MS),
                ) {
                    connect_err = Some(e2);
                }
            }
            Err(e) => connect_err = Some(e),
        }
        self.clear_pairing_prompt();

        // 3) Verify Bluetooth ACL connection.
        let connected = self.wait_device_bool(&dev_path, "Connected", Duration::from_secs(8));
        if !connected {
            let reason = connect_err.unwrap_or_else(|| "Connected=false".to_string());
            eprintln!("[bt-mtk] Connect({}) not established: {}", mac, reason);
            self.status_text = format!("接続できません ({})", mac);
            return Err(format!("接続できません: {}", short_err(&reason)));
        }

        let props = self.log_device_props("post-connect", &dev_path);

        // 4) Explicitly bring up HID / HOGP profile if kernel evdev keyboard did not appear.
        if !wait_evdev_keyboard(Duration::from_millis(1500)) {
            let mut uuids: Vec<&str> = Vec::new();
            if props.contains(UUID_CLASSIC_HID) {
                uuids.push(UUID_CLASSIC_HID);
            }
            if props.contains(UUID_BLE_HOGP) {
                uuids.push(UUID_BLE_HOGP);
            }
            if uuids.is_empty() {
                uuids.push(UUID_CLASSIC_HID);
                uuids.push(UUID_BLE_HOGP);
            }
            for uuid in uuids {
                eprintln!("[bt-mtk] Trying ConnectProfile({}, {})...", mac, uuid);
                let arg = format!("string:{}", uuid);
                match self.dbus_call_timeout(
                    &dev_path,
                    "org.bluez.Device1.ConnectProfile",
                    &[&arg],
                    Some(PROFILE_TIMEOUT_MS),
                ) {
                    Ok(_) => eprintln!("[bt-mtk] ConnectProfile({}, {}) OK", mac, uuid),
                    Err(e) => eprintln!("[bt-mtk] ConnectProfile({}, {}) -> {}", mac, uuid, e),
                }
                if wait_evdev_keyboard(Duration::from_millis(2000)) {
                    break;
                }
            }
        }

        log_input_devices("post-connect");

        let devices = self.query_devices();
        let name = devices
            .iter()
            .find(|d| d.mac.eq_ignore_ascii_case(mac))
            .map(|d| d.name.clone());
        let display = name.as_deref().unwrap_or(mac);

        if has_evdev_keyboard() {
            self.status_text = format!("接続済（入力可能）: {}", display);
            Ok(name)
        } else {
            eprintln!(
                "[bt-mtk] WARNING: {} connected on D-Bus, but no HID keyboard evdev appeared",
                mac
            );
            self.status_text = format!("BT接続済・HID未確立: {}（解除→再ペア推奨）", display);
            Err("HID未確立（一度「解除」してスマホ側からも削除後に再ペア）".to_string())
        }
    }

    fn disconnect_device(&mut self, mac: &str) -> Result<(), String> {
        let dev_path = format!("{}/dev_{}", ADAPTER_PATH, mac.replace(':', "_"));
        self.dbus_call(&dev_path, "org.bluez.Device1.Disconnect", &[])?;
        self.status_text = format!("切断済 ({})", mac);
        Ok(())
    }

    fn remove_device(&mut self, mac: &str) -> Result<(), String> {
        if !self.powered {
            self.set_powered(true)?;
        }
        let dev_path = format!("{}/dev_{}", ADAPTER_PATH, mac.replace(':', "_"));
        let _ = self.dbus_call(&dev_path, "org.bluez.Device1.Disconnect", &[]);
        let obj_arg = format!("objpath:{}", dev_path);
        self.dbus_call(ADAPTER_PATH, "org.bluez.Adapter1.RemoveDevice", &[&obj_arg])?;
        eprintln!("[bt-mtk] RemoveDevice({}) OK", mac);
        self.status_text = format!("ペア解除済 ({})", mac);
        Ok(())
    }

    fn was_activated(&self) -> bool {
        self.was_activated
    }
}

/// Trims long dbus-send error output (`Error org.bluez.Error.Failed: ...`) for the status bar.
fn short_err(e: &str) -> String {
    let first = e.lines().next().unwrap_or(e).trim();
    let first = first.strip_prefix("Error ").unwrap_or(first);
    let first = first.strip_prefix("org.bluez.Error.").unwrap_or(first);
    first.chars().take(60).collect()
}

fn is_mac_like_name(name: &str, mac: &str) -> bool {
    let norm_name = name.trim().replace('-', ":");
    let norm_mac = mac.trim().replace('-', ":");
    norm_name.eq_ignore_ascii_case(&norm_mac)
}

/// Parses `dbus-send --system --print-reply ... GetManagedObjects` output into `BtDeviceRow`s.
pub fn parse_managed_objects(dbus_output: &str) -> Vec<BtDeviceRow> {
    let mut devices = Vec::new();
    let mut cur_mac: Option<String> = None;
    let mut cur_name: Option<String> = None;
    let mut cur_paired = false;
    let mut cur_connected = false;
    let mut in_device1 = false;
    let mut expecting_prop: Option<&str> = None;

    let flush = |devices: &mut Vec<BtDeviceRow>,
                 mac: &mut Option<String>,
                 name: &mut Option<String>,
                 paired: &mut bool,
                 connected: &mut bool| {
        if let Some(m) = mac.take() {
            let display_name = name.take().unwrap_or_else(|| m.clone());
            devices.push(BtDeviceRow {
                mac: m,
                name: display_name,
                paired: *paired,
                connected: *connected,
            });
            *paired = false;
            *connected = false;
        }
    };

    for raw_line in dbus_output.lines() {
        let line = raw_line.trim();
        if line.starts_with("object path \"") {
            flush(
                &mut devices,
                &mut cur_mac,
                &mut cur_name,
                &mut cur_paired,
                &mut cur_connected,
            );
            in_device1 = false;
            expecting_prop = None;

            // Only accept top-level device objects: `/org/bluez/hci0/dev_XX_XX_XX_XX_XX_XX`
            // (skip adapter `/org/bluez/hci0` and GATT child paths `.../service0001`).
            if let Some(rest) = line.strip_prefix("object path \"/org/bluez/hci0/dev_") {
                if let Some(mac_under) = rest.strip_suffix('"') {
                    if !mac_under.is_empty() && !mac_under.contains('/') {
                        cur_mac = Some(mac_under.replace('_', ":"));
                    }
                }
            }
            continue;
        }
        if cur_mac.is_none() {
            continue;
        }

        // Track interface boundaries so properties on other interfaces (e.g. MediaControl1)
        // never overwrite org.bluez.Device1 fields.
        if line.starts_with("string \"org.") || line.starts_with("string \"com.") {
            if line == "string \"org.bluez.Device1\"" {
                in_device1 = true;
            } else if expecting_prop.is_none() {
                in_device1 = false;
            }
            expecting_prop = None;
            continue;
        }

        if !in_device1 {
            continue;
        }

        if let Some(prop) = expecting_prop.take() {
            match prop {
                "Name" | "Alias" => {
                    if let Some(val) = extract_quoted_string(line) {
                        if !val.is_empty() && (prop == "Name" || cur_name.is_none()) {
                            cur_name = Some(val);
                        }
                    }
                }
                "Address" => {
                    if let Some(val) = extract_quoted_string(line) {
                        if !val.is_empty() {
                            cur_mac = Some(val);
                        }
                    }
                }
                "Paired" => {
                    cur_paired = line.contains("boolean true");
                }
                "Connected" => {
                    cur_connected = line.contains("boolean true");
                }
                _ => {}
            }
            continue;
        }

        match line {
            "string \"Name\"" => expecting_prop = Some("Name"),
            "string \"Alias\"" => expecting_prop = Some("Alias"),
            "string \"Address\"" => expecting_prop = Some("Address"),
            "string \"Paired\"" => expecting_prop = Some("Paired"),
            "string \"Connected\"" => expecting_prop = Some("Connected"),
            _ => {}
        }
    }
    flush(
        &mut devices,
        &mut cur_mac,
        &mut cur_name,
        &mut cur_paired,
        &mut cur_connected,
    );

    // Sort: connected first, then paired, then named devices (so unnamed MAC-only BLE
    // beacons starting with '0'-'9' don't bury named keyboards), then alphabetical.
    devices.sort_by(|a, b| {
        let a_named = !is_mac_like_name(&a.name, &a.mac);
        let b_named = !is_mac_like_name(&b.name, &b.mac);
        b.connected
            .cmp(&a.connected)
            .then_with(|| b.paired.cmp(&a.paired))
            .then_with(|| b_named.cmp(&a_named))
            .then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase()))
    });
    devices
}

fn extract_quoted_string(line: &str) -> Option<String> {
    let first = line.find('"')?;
    let last = line.rfind('"')?;
    if last > first {
        Some(line[first + 1..last].to_string())
    } else {
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn short_err_strips_dbus_prefixes() {
        assert_eq!(
            short_err("Error org.bluez.Error.AuthenticationFailed: Authentication Failed\nmore"),
            "AuthenticationFailed: Authentication Failed"
        );
    }

    #[test]
    fn parses_mtk_bluedroid_managed_objects() {
        let sample = r#"
      dict entry(
         object path "/org/bluez/hci0/dev_E4_17_D8_EC_04_1E"
         array [
            dict entry(
               string "org.bluez.Device1"
               array [
                  dict entry(
                     string "Address"
                     variant                         string "E4:17:D8:EC:04:1E"
                  )
                  dict entry(
                     string "Name"
                     variant                         string "HHKB-Hybrid_1"
                  )
                  dict entry(
                     string "Paired"
                     variant                         boolean true
                  )
                  dict entry(
                     string "Connected"
                     variant                         boolean true
                  )
               ]
            )
         ]
      )
      dict entry(
         object path "/org/bluez/hci0/dev_AA_BB_CC_DD_EE_FF"
         array [
            dict entry(
               string "org.bluez.Device1"
               array [
                  dict entry(
                     string "Alias"
                     variant                         string "Keychron K3"
                  )
                  dict entry(
                     string "Paired"
                     variant                         boolean false
                  )
                  dict entry(
                     string "Connected"
                     variant                         boolean false
                  )
               ]
            )
         ]
      )
"#;
        let devs = parse_managed_objects(sample);
        assert_eq!(devs.len(), 2);
        assert_eq!(devs[0].name, "HHKB-Hybrid_1");
        assert_eq!(devs[0].mac, "E4:17:D8:EC:04:1E");
        assert!(devs[0].connected);
        assert!(devs[0].paired);
        assert_eq!(devs[1].name, "Keychron K3");
        assert!(!devs[1].connected);
    }

    #[test]
    fn ignores_adapter_and_gatt_children_and_prioritizes_named_devices() {
        let sample = r#"
      dict entry(
         object path "/org/bluez/hci0/dev_11_22_33_44_55_66"
         array [
            dict entry(
               string "org.bluez.Device1"
               array [
                  dict entry(
                     string "Address"
                     variant                         string "11:22:33:44:55:66"
                  )
                  dict entry(
                     string "Alias"
                     variant                         string "11-22-33-44-55-66"
                  )
                  dict entry(
                     string "Paired"
                     variant                         boolean false
                  )
               ]
            )
         ]
      )
      dict entry(
         object path "/org/bluez/hci0/dev_11_22_33_44_55_66/service0001"
         array [
            dict entry(
               string "org.bluez.GattService1"
               array [
                  dict entry(
                     string "UUID"
                     variant                         string "00001812-0000-1000-8000-00805f9b34fb"
                  )
               ]
            )
         ]
      )
      dict entry(
         object path "/org/bluez/hci0/dev_AA_BB_CC_DD_EE_FF"
         array [
            dict entry(
               string "org.bluez.Device1"
               array [
                  dict entry(
                     string "Name"
                     variant                         string "MyAndroidKeyboard"
                  )
                  dict entry(
                     string "Paired"
                     variant                         boolean false
                  )
               ]
            )
         ]
      )
      dict entry(
         object path "/org/bluez/hci0"
         array [
            dict entry(
               string "org.bluez.Adapter1"
               array [
                  dict entry(
                     string "Address"
                     variant                         string "00:00:00:00:00:01"
                  )
                  dict entry(
                     string "Name"
                     variant                         string "KoboClaraBW"
                  )
               ]
            )
         ]
      )
"#;
        let devs = parse_managed_objects(sample);
        assert_eq!(devs.len(), 2);
        // Named Android keyboard must sort before unnamed MAC-only device and not be overwritten by hci0
        assert_eq!(devs[0].name, "MyAndroidKeyboard");
        assert_eq!(devs[0].mac, "AA:BB:CC:DD:EE:FF");
        assert_eq!(devs[1].mac, "11:22:33:44:55:66");
    }
}

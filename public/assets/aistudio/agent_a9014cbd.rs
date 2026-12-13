//! BlueZ-compatible `org.bluez.Agent1` pairing agent for the MTK `com.kobo.mtk.bluedroid` stack.
//!
//! Why this exists:
//! `Device1.Pair` needs a registered pairing agent to answer SSP questions
//! (numeric comparison / passkey display / PIN). Without one, or while Nickel's own agent is
//! frozen by `killall -STOP nickel`, the MTK stack rejects the confirmation and the remote
//! side reports "pairing failed / key mismatch".
//!
//! This agent:
//! * registers itself as the default agent with capability `KeyboardDisplay`;
//! * auto-accepts numeric comparison (Android HID keyboard emulator) while showing the 6-digit
//!   code on the E-Ink screen so the user can compare it with the phone;
//! * shows the passkey/PIN a real keyboard must type (then press Enter) on the E-Ink screen;
//! * auto-authorizes the HID service.

use crate::bluetooth::PairingSink;
use std::fs::File;
use std::io::Read;
use std::time::{SystemTime, UNIX_EPOCH};
use zbus::blocking::{connection, Connection};
use zbus::interface;
use zbus::zvariant::{ObjectPath, OwnedObjectPath};

pub const AGENT_PATH: &str = "/com/kobodeck/agent";
const AGENT_CAPABILITIES: &[&str] = &["DisplayYesNo", "NoInputNoOutput", "DisplayOnly"];


struct KobodeckAgent {
    sink: PairingSink,
}

fn short_dev(device: &OwnedObjectPath) -> String {
    let s = device.as_str();
    s.rsplit('/')
        .next()
        .map(|tail| tail.trim_start_matches("dev_").replace('_', ":"))
        .unwrap_or_else(|| s.to_string())
}

fn random_six_digits() -> u32 {
    let mut buf = [0u8; 4];
    let from_urandom = File::open("/dev/urandom")
        .and_then(|mut f| f.read_exact(&mut buf))
        .is_ok();
    let n = if from_urandom {
        u32::from_le_bytes(buf)
    } else {
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.subsec_nanos() ^ (d.as_secs() as u32))
            .unwrap_or(123_456)
    };
    n % 1_000_000
}

#[interface(name = "org.bluez.Agent1")]
impl KobodeckAgent {
    fn release(&self) {
        eprintln!("[bt-agent] Release()");
        self.sink.clear();
    }

    /// Legacy (pre-SSP) keyboards: Kobo picks a PIN, user types it on the keyboard + Enter.
    fn request_pin_code(&self, device: OwnedObjectPath) -> String {
        let pin = format!("{:06}", random_six_digits());
        eprintln!("[bt-agent] RequestPinCode({}) -> {}", device.as_str(), pin);
        self.sink.show(format!("キーボードで {} を入力して Enter", pin));
        pin
    }

    fn display_pin_code(&self, device: OwnedObjectPath, pincode: String) {
        eprintln!("[bt-agent] DisplayPinCode({}, {})", device.as_str(), pincode);
        self.sink
            .show(format!("キーボードで {} を入力して Enter", pincode));
    }

    fn request_passkey(&self, device: OwnedObjectPath) -> u32 {
        let pk = random_six_digits();
        eprintln!("[bt-agent] RequestPasskey({}) -> {:06}", device.as_str(), pk);
        self.sink
            .show(format!("キーボードで {:06} を入力して Enter", pk));
        pk
    }

    /// SSP passkey entry: Kobo displays, the keyboard types.
    fn display_passkey(&self, device: OwnedObjectPath, passkey: u32, entered: u16) {
        eprintln!(
            "[bt-agent] DisplayPasskey({}, {:06}, entered={})",
            device.as_str(),
            passkey,
            entered
        );
        self.sink.show(format!(
            "キーボードで {:06} を入力して Enter（{}桁入力済）",
            passkey, entered
        ));
    }

    /// SSP numeric comparison (e.g. Android HID keyboard emulator). Auto-accepted on the Kobo
    /// side; the user confirms on the phone after checking the number matches.
    fn request_confirmation(&self, device: OwnedObjectPath, passkey: u32) {
        eprintln!(
            "[bt-agent] RequestConfirmation({}, {:06}) -> accept",
            device.as_str(),
            passkey
        );
        self.sink.show(format!(
            "確認コード {:06}：スマホ側で同じ番号なら「ペア設定」をタップ",
            passkey
        ));
    }

    fn request_authorization(&self, device: OwnedObjectPath) {
        eprintln!("[bt-agent] RequestAuthorization({}) -> accept", device.as_str());
        self.sink
            .show(format!("ペアリング承認中 ({})...", short_dev(&device)));
    }

    fn authorize_service(&self, device: OwnedObjectPath, uuid: String) {
        eprintln!(
            "[bt-agent] AuthorizeService({}, {}) -> accept",
            device.as_str(),
            uuid
        );
    }

    fn cancel(&self) {
        eprintln!("[bt-agent] Cancel()");
        self.sink.clear();
    }
}

/// Keeps the private D-Bus connection (and therefore the exported agent object) alive.
pub struct PairingAgent {
    conn: Connection,
}

impl PairingAgent {
    /// Opens a dedicated system-bus connection and exports the Agent1 object.
    pub fn start(sink: PairingSink) -> Result<Self, String> {
        let conn = connection::Builder::system()
            .map_err(|e| format!("system bus: {}", e))?
            .serve_at(AGENT_PATH, KobodeckAgent { sink })
            .map_err(|e| format!("serve_at: {}", e))?
            .build()
            .map_err(|e| format!("D-Bus connect: {}", e))?;
        eprintln!(
            "[bt-agent] Exported {} on {}",
            AGENT_PATH,
            conn.unique_name()
                .map(|n| n.to_string())
                .unwrap_or_else(|| "?".to_string())
        );
        Ok(Self { conn })
    }

    /// Registers with the MTK stack as default agent. Safe to call repeatedly
    /// (`AlreadyExists` is treated as success). Must be called after the stack is powered.
    pub fn register(&self, dest: &str) -> Result<&'static str, String> {
        let path = ObjectPath::try_from(AGENT_PATH).map_err(|e| e.to_string())?;
        let mut last_err = String::new();
        for &cap in AGENT_CAPABILITIES {
            let reg = self.conn.call_method(
                Some(dest),
                "/org/bluez",
                Some("org.bluez.AgentManager1"),
                "RegisterAgent",
                &(path.clone(), cap),
            );
            let reg_ok = match reg {
                Ok(_) => true,
                Err(e) => {
                    let msg = e.to_string();
                    if msg.contains("AlreadyExists") {
                        true
                    } else {
                        eprintln!(
                            "[bt-agent] RegisterAgent ({}) on /org/bluez failed: {}",
                            cap, msg
                        );
                        last_err = msg;
                        false
                    }
                }
            };
            if !reg_ok {
                continue;
            }
            if let Err(e) = self.conn.call_method(
                Some(dest),
                "/org/bluez",
                Some("org.bluez.AgentManager1"),
                "RequestDefaultAgent",
                &path,
            ) {
                eprintln!("[bt-agent] RequestDefaultAgent failed: {}", e);
            }
            eprintln!(
                "[bt-agent] Registered {} (capability=\"{}\") via {}/org/bluez",
                AGENT_PATH, cap, dest
            );
            return Ok(cap);
        }
        Err(last_err)
    }


    pub fn unregister(&self, dest: &str) {
        if let Ok(path) = ObjectPath::try_from(AGENT_PATH) {
            let _ = self.conn.call_method(
                Some(dest),
                "/org/bluez",
                Some("org.bluez.AgentManager1"),
                "UnregisterAgent",
                &path,
            );
        }
    }
}

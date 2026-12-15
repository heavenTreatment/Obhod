use std::io::Read;
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::{mpsc, Arc};
use std::thread;
use std::time::{Duration, Instant};

pub const USER_AGENT: &str =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36";

#[derive(Debug, Clone, Copy)]
pub struct ProbeSettings {
    pub requests: u32,
    pub timeout: Duration,
    pub min_bytes: u64,
    pub max_bytes: u64,
}

#[derive(Debug, Clone, Copy)]
pub struct SiteProbeResult {
    pub passed: bool,
}

impl SiteProbeResult {
    fn pass() -> Self {
        Self { passed: true }
    }

    fn fail() -> Self {
        Self { passed: false }
    }
}

pub fn build_agent(proxy_port: Option<u16>, timeout: Duration) -> Result<ureq::Agent, String> {
    let proxy = match proxy_port {
        Some(port) => Some(
            ureq::Proxy::new(&format!("socks5h://127.0.0.1:{port}"))
                .map_err(|error| format!("SOCKS5 proxy: {error}"))?,
        ),
        None => None,
    };
    let config = ureq::Agent::config_builder()
        .proxy(proxy)
        .http_status_as_error(false)
        .max_redirects(5)
        .timeout_global(Some(timeout))
        .timeout_connect(Some(timeout))
        .timeout_recv_response(Some(timeout))
        .timeout_recv_body(Some(timeout))
        .build();
    Ok(ureq::Agent::new_with_config(config))
}

pub fn probe_site(
    agent: &ureq::Agent,
    url: &str,
    settings: &ProbeSettings,
    cancelled: &AtomicBool,
) -> SiteProbeResult {
    let attempts = settings.requests.clamp(1, 4);
    for attempt in 1..=attempts {
        if cancelled.load(Ordering::Relaxed) {
            return SiteProbeResult::fail();
        }
        if probe_once(agent, url, settings).is_ok() {
            return SiteProbeResult::pass();
        }
        if attempt < attempts {
            thread::sleep(Duration::from_millis(60));
        }
    }
    SiteProbeResult::fail()
}

fn probe_once(
    agent: &ureq::Agent,
    url: &str,
    settings: &ProbeSettings,
) -> Result<(), String> {
    let mut response = agent
        .get(url)
        .header("User-Agent", USER_AGENT)
        .header("Accept-Encoding", "identity")
        .header("Connection", "close")
        .call()
        .map_err(|error| error.to_string())?;

    let status = response.status().as_u16();
    if status == 204 || status == 205 {
        return Ok(());
    }
    if !(200..300).contains(&status) {
        return Err(format!("HTTP {status}"));
    }

    let content_length = response
        .headers()
        .get("content-length")
        .and_then(|value| value.to_str().ok())
        .and_then(|value| value.trim().parse::<u64>().ok());
    if let Some(length) = content_length {
        if length < settings.min_bytes {
            return Err(format!("body {length} B"));
        }
    }

    let mut reader = response
        .body_mut()
        .with_config()
        .limit(settings.max_bytes)
        .reader();
    let mut buffer = [0_u8; 8192];
    let mut total = 0_u64;
    loop {
        match reader.read(&mut buffer) {
            Ok(0) => break,
            Ok(read) => {
                total += read as u64;
                if total >= settings.min_bytes {
                    return Ok(());
                }
            }
            Err(error) => return Err(error.to_string()),
        }
    }
    Err(format!("body {total} B"))
}

pub fn probe_sites<F>(
    sites: &[String],
    concurrency: usize,
    agent: Arc<ureq::Agent>,
    settings: ProbeSettings,
    cancelled: &AtomicBool,
    mut on_result: F,
) where
    F: FnMut(usize, SiteProbeResult),
{
    if sites.is_empty() {
        return;
    }
    let workers = concurrency.clamp(1, 8).min(sites.len());
    let next = AtomicUsize::new(0);
    let (sender, receiver) = mpsc::channel();
    thread::scope(|scope| {
        for _ in 0..workers {
            let sender = sender.clone();
            let agent = Arc::clone(&agent);
            let next = &next;
            scope.spawn(move || loop {
                if cancelled.load(Ordering::Relaxed) {
                    break;
                }
                let index = next.fetch_add(1, Ordering::Relaxed);
                if index >= sites.len() {
                    break;
                }
                let result = probe_site(&agent, &sites[index], &settings, cancelled);
                if sender.send((index, result)).is_err() {
                    break;
                }
            });
        }
        drop(sender);

        let mut received = 0;
        while received < sites.len() {
            if cancelled.load(Ordering::Relaxed) {
                break;
            }
            match receiver.recv_timeout(Duration::from_millis(50)) {
                Ok((index, result)) => {
                    on_result(index, result);
                    received += 1;
                }
                Err(mpsc::RecvTimeoutError::Timeout) => continue,
                Err(mpsc::RecvTimeoutError::Disconnected) => break,
            }
        }
    });
}

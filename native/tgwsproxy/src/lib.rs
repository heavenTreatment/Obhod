pub mod balancer;
pub mod cfproxy;
pub mod config;
pub mod crypto;
pub mod faketls;
pub mod proxy;
pub mod ws;

use config::*;
use once_cell::sync::OnceCell;
use parking_lot::Mutex;
use proxy::{parse_cidr_pool, run_proxy, ProxyPools};
use std::collections::HashMap;
use std::ffi::CStr;
use std::os::raw::{c_char, c_int};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use tokio::runtime::Runtime;
use tokio_util::sync::CancellationToken;

static RUNTIME: OnceCell<Runtime> = OnceCell::new();

struct ProxyState {
    pools: Arc<ProxyPools>,
    handle: tokio::task::JoinHandle<()>,
    cancel_tasks: CancellationToken,
}

static STATE: OnceCell<Mutex<Option<ProxyState>>> = OnceCell::new();
static STOPPING: AtomicBool = AtomicBool::new(false);

fn state_cell() -> &'static Mutex<Option<ProxyState>> {
    STATE.get_or_init(|| Mutex::new(None))
}

fn validate_start_args(host: &str, port: c_int, secret: &str) -> Result<u16, c_int> {
    if host.is_empty() {
        return Err(-2);
    }
    if !(1..=65535).contains(&port) {
        return Err(-2);
    }
    if secret.len() != 32 || !secret.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(-2);
    }
    Ok(port as u16)
}

fn write_c_string(out: *mut c_char, out_len: usize, value: &str) -> c_int {
    if out.is_null() || out_len == 0 {
        return -1;
    }
    let bytes: Vec<u8> = value
        .as_bytes()
        .iter()
        .map(|&b| if b == 0 { b' ' } else { b })
        .collect();
    if bytes.len() + 1 > out_len {
        return -1;
    }
    unsafe {
        std::ptr::copy_nonoverlapping(bytes.as_ptr(), out as *mut u8, bytes.len());
        *out.add(bytes.len()) = 0;
    }
    0
}

fn runtime() -> &'static Runtime {
    RUNTIME.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(4)
            .thread_name("tgwsproxy-rt")
            .enable_all()
            .build()
            .expect("failed to build global tokio runtime")
    })
}

fn cstr_to_string(p: *const c_char) -> String {
    if p.is_null() {
        return String::new();
    }
    // SAFETY: p is non-null and the caller guarantees it points to a NUL-terminated C string.
    unsafe { CStr::from_ptr(p).to_string_lossy().into_owned() }
}

/// # Safety
/// The string pointers must be null or valid NUL-terminated C strings.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn StartProxy(
    c_host: *const c_char,
    port: c_int,
    c_dc_ips: *const c_char,
    c_secret: *const c_char,
    verbose: c_int,
) -> c_int {
    let host = cstr_to_string(c_host);
    let dc_ips_str = cstr_to_string(c_dc_ips);
    let secret_str = cstr_to_string(c_secret);
    let go_port = match validate_start_args(&host, port, &secret_str) {
        Ok(p) => p,
        Err(code) => return code,
    };
    let is_verbose = verbose != 0;

    let cell = state_cell();
    let mut guard = cell.lock();

    if guard.is_some() || STOPPING.load(Ordering::Acquire) {
        return -1;
    }

    init_logging(is_verbose);
    cfproxy::clear_cfproxy_429_cooldowns();

    *PROXY_SECRET.write() = secret_str;

    cfproxy::init_cfproxy_domains();

    let dc_opt_map: HashMap<i32, String> = parse_cidr_pool(&dc_ips_str);

    let rt = runtime();
    let cancel_tasks = CancellationToken::new();
    let pools = Arc::new(ProxyPools::new(cancel_tasks.clone()));
    let (tx, rx) = std::sync::mpsc::channel::<Result<(), String>>();

    let pools_task = pools.clone();
    let host_task = host.clone();
    let map_task = dc_opt_map.clone();
    let cancel_root = cancel_tasks.clone();

    let handle = rt.spawn(async move {
        let addr = format!("{}:{}", host_task, go_port);
        match tokio::net::TcpListener::bind(&addr).await {
            Ok(listener) => {
                let _ = tx.send(Ok(()));
                if let Err(e) = run_proxy(
                    pools_task,
                    host_task,
                    go_port,
                    map_task,
                    cancel_root,
                    listener,
                )
                .await
                {
                    lerror!("listen on {}: {}", addr, e);
                }
            }
            Err(e) => {
                let _ = tx.send(Err(format!("listen on {}: {}", addr, e)));
            }
        }
    });

    match rx.recv() {
        Ok(Ok(())) => {}
        Ok(Err(_)) => {
            handle.abort();
            return -3;
        }
        Err(_) => {
            handle.abort();
            return -3;
        }
    }

    *guard = Some(ProxyState {
        pools,
        handle,
        cancel_tasks,
    });

    0
}

#[unsafe(no_mangle)]
pub extern "C" fn StopProxy() -> c_int {
    let cell = state_cell();
    let state = {
        let mut guard = cell.lock();
        if STOPPING.swap(true, Ordering::AcqRel) {
            return -1;
        }
        match guard.take() {
            Some(s) => s,
            None => {
                STOPPING.store(false, Ordering::Release);
                return -1;
            }
        }
    };

    linfo!("StopProxy: cancelling all tasks");
    state.cancel_tasks.cancel();

    let rt = runtime();
    let pools = state.pools.clone();
    let handle = state.handle;
    rt.block_on(async move {
        linfo!("StopProxy: waiting for proxy tasks to finish (max 2s)");
        let _ = tokio::time::timeout(std::time::Duration::from_secs(2), handle).await;
        linfo!("StopProxy: closing pool connections");
        pools.close_all().await;
        pools.reset().await;
        linfo!("StopProxy: done");
    });

    STATS.reset();
    WS_BLACKLIST.write().clear();
    DC_FAIL_UNTIL.write().clear();
    IP_FAIL_UNTIL.write().clear();
    cfproxy::clear_cfproxy_429_cooldowns();
    proxy::set_ws_pool_fronting_first(true);

    linfo!("StopProxy: exit");
    STOPPING.store(false, Ordering::Release);
    0
}

#[unsafe(no_mangle)]
pub extern "C" fn SetPoolSize(size: c_int) {
    POOL_SIZE.store(size.clamp(0, 16), Ordering::Relaxed);
}

#[unsafe(no_mangle)]
pub extern "C" fn SetBufferSizeKb(kb: c_int) {
    let n = kb.clamp(4, 4096) * 1024;
    BUFFER_SIZE.store(n, Ordering::Relaxed);
    RECV_BUF.store(n, Ordering::Relaxed);
    SEND_BUF.store(n, Ordering::Relaxed);
}

/// # Safety
/// `c_cache_dir` must be null or a valid NUL-terminated C string.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn SetCfProxyCacheDir(c_cache_dir: *const c_char) {
    let dir = cstr_to_string(c_cache_dir);
    CFPROXY.write().cache_dir = dir.trim().to_string();
}

/// # Safety
/// `c_user_domain` must be null or a valid NUL-terminated C string.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn SetCfProxyConfig(
    enabled: c_int,
    _priority: c_int,
    c_user_domain: *const c_char,
) {
    CFPROXY_ENABLED.store(enabled != 0, Ordering::Relaxed);
    let user_domain = cstr_to_string(c_user_domain);
    let list = coerce_domain_list_str(&user_domain);
    let mut cfg = CFPROXY.write();
    cfg.user_domain = user_domain.trim().to_string();
    if !list.is_empty() {
        cfg.domains = list.clone();
        cfg.active = list[0].clone();
        crate::balancer::BALANCER
            .write()
            .update_domains_list(&cfg.domains);
    }
}

/// # Safety
/// `c_domains` must be null or a valid NUL-terminated C string.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn SetCfWorkerDomains(c_domains: *const c_char) {
    let raw = cstr_to_string(c_domains);
    *CF_WORKER_DOMAINS.write() = coerce_domain_list_str(&raw);
}

/// # Safety
/// `c_domain` must be null or a valid NUL-terminated C string.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn SetFakeTlsDomain(c_domain: *const c_char) {
    let d = cstr_to_string(c_domain);
    *FAKE_TLS_DOMAIN.write() = d.trim().to_string();
}

#[unsafe(no_mangle)]
pub extern "C" fn SetDisableSecure(v: c_int) {
    DISABLE_SECURE.store(v != 0, Ordering::Relaxed);
}

#[unsafe(no_mangle)]
pub extern "C" fn SetForceTestDc(v: c_int) {
    FORCE_TEST_DC.store(v != 0, Ordering::Relaxed);
}

#[unsafe(no_mangle)]
pub extern "C" fn SetProxyProtocol(v: c_int) {
    PROXY_PROTOCOL.store(v != 0, Ordering::Relaxed);
}

/// # Safety
/// `c_secret` must be null or a valid NUL-terminated C string.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn SetSecret(c_secret: *const c_char) {
    let s = cstr_to_string(c_secret);
    if s.len() != 32 || hex::decode(&s).is_err() {
        return;
    }
    *PROXY_SECRET.write() = s;
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn GetStats(out: *mut c_char, out_len: usize) -> c_int {
    let s = STATS.summary();
    write_c_string(out, out_len, &s)
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn GetSecretWithPrefix(out: *mut c_char, out_len: usize) -> c_int {
    let sec = PROXY_SECRET.read().clone();
    let ftls = FAKE_TLS_DOMAIN.read().clone();
    let full = if ftls.is_empty() {
        format!("dd{}", sec)
    } else {
        format!(
            "ee{}{}",
            sec,
            ftls.as_bytes()
                .iter()
                .map(|b| format!("{:02x}", b))
                .collect::<String>()
        )
    };
    write_c_string(out, out_len, &full)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::Mutex;

    static FFI_LOCK: Mutex<()> = Mutex::new(());

    fn c(s: &str) -> std::ffi::CString {
        std::ffi::CString::new(s).unwrap()
    }

    #[test]
    fn rejects_invalid_start_arguments() {
        let valid_secret = "0123456789abcdef0123456789abcdef";
        assert_eq!(validate_start_args("", 1444, valid_secret), Err(-2));
        assert_eq!(validate_start_args("127.0.0.1", 0, valid_secret), Err(-2));
        assert_eq!(validate_start_args("127.0.0.1", 65536, valid_secret), Err(-2));
        assert_eq!(validate_start_args("127.0.0.1", -1, valid_secret), Err(-2));
        assert_eq!(validate_start_args("127.0.0.1", 1444, ""), Err(-2));
        assert_eq!(validate_start_args("127.0.0.1", 1444, "short"), Err(-2));
        assert_eq!(
            validate_start_args("127.0.0.1", 1444, "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz"),
            Err(-2)
        );
        assert_eq!(validate_start_args("127.0.0.1", 1444, valid_secret), Ok(1444));
        assert_eq!(validate_start_args("127.0.0.1", 65535, valid_secret), Ok(65535));
    }

    #[test]
    fn writes_bounded_c_string() {
        let mut buf = [0i8; 16];
        assert_eq!(write_c_string(buf.as_mut_ptr(), buf.len(), "hello"), 0);
        let text = unsafe { CStr::from_ptr(buf.as_ptr()) }.to_str().unwrap();
        assert_eq!(text, "hello");
        assert_eq!(write_c_string(buf.as_mut_ptr(), 4, "hello"), -1);
        assert_eq!(write_c_string(std::ptr::null_mut(), 16, "hello"), -1);
    }

    #[test]
    fn ffi_rejects_invalid_inputs_and_idle_stop() {
        let _guard = FFI_LOCK.lock().unwrap();
        let host = c("127.0.0.1");
        let ips = c("");
        let secret = c("0123456789abcdef0123456789abcdef");
        assert_eq!(StopProxy(), -1);
        assert_eq!(
            unsafe { StartProxy(host.as_ptr(), 0, ips.as_ptr(), secret.as_ptr(), 0) },
            -2
        );
        assert_eq!(
            unsafe { StartProxy(host.as_ptr(), 70000, ips.as_ptr(), secret.as_ptr(), 0) },
            -2
        );
        let bad_secret = c("not-a-secret");
        assert_eq!(
            unsafe { StartProxy(host.as_ptr(), 1444, ips.as_ptr(), bad_secret.as_ptr(), 0) },
            -2
        );
        assert_eq!(StopProxy(), -1);
    }

    #[test]
    fn start_and_stop_proxy_roundtrip() {
        let _guard = FFI_LOCK.lock().unwrap();
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        drop(listener);
        let host = c("127.0.0.1");
        let ips = c("");
        let secret = c("0123456789abcdef0123456789abcdef");
        let started = unsafe { StartProxy(host.as_ptr(), port as c_int, ips.as_ptr(), secret.as_ptr(), 0) };
        assert_eq!(started, 0);
        assert_eq!(
            unsafe { StartProxy(host.as_ptr(), port as c_int, ips.as_ptr(), secret.as_ptr(), 0) },
            -1
        );
        assert_eq!(StopProxy(), 0);
        assert_eq!(StopProxy(), -1);
    }
}

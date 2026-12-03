//! Zygisk Root Companion bidirectional socket relay connecting target processes to `causentryd`.
//!
//! Rather than relying on `SCM_RIGHTS` FD passing (which is blocked or stripped by some
//! Zygisk implementations / SELinux policies), the companion bridges Zygisk's already-authorized
//! `connectCompanion()` Unix stream socket directly to `/data/adb/causentry/internal.sock`
//! inside a detached zero-CPU `poll()` thread.

#![cfg(target_os = "android")]

use crate::dex_loader::set_policy_channel_fd;
use crate::log;
use crate::{collect_magisk_unmount_targets, parse_isolate_uids};
use crate::zygisk_abi::ApiTable;
use causentry_proto::{CLOAK_FALLBACK_PATH, CompanionHandshake, INTERNAL_SOCK_PATH, TargetProcess};
use std::ffi::{CString, c_int};
use std::fs;
use std::mem::{size_of, zeroed};
use std::os::unix::fs::MetadataExt;
use std::ptr;
use std::sync::atomic::{AtomicI32, Ordering};
use std::sync::{Mutex, OnceLock};
use std::thread;
use std::time::Duration;

struct IsolateUidCache {
    mtime: i64,
    mtime_nsec: i64,
    len: u64,
    uids: Vec<i32>,
}

impl IsolateUidCache {
    fn new() -> Self {
        Self {
            mtime: i64::MIN,
            mtime_nsec: i64::MIN,
            len: u64::MAX,
            uids: Vec::new(),
        }
    }
}

static G_ISOLATE_CACHE: OnceLock<Mutex<IsolateUidCache>> = OnceLock::new();
static G_POST_UNMOUNT_FD: AtomicI32 = AtomicI32::new(-1);

fn run_post_unmount_in_child_ns(child_pid: i32) -> (usize, usize) {
    if child_pid <= 1 {
        return (0, 0);
    }
    let Ok(init_ns) = fs::read_link("/proc/1/ns/mnt") else {
        return (0, 0);
    };
    let Ok(child_ns) = fs::read_link(format!("/proc/{child_pid}/ns/mnt")) else {
        return (0, 0);
    };
    if init_ns == child_ns {
        return (0, 0);
    }
    let Ok(mounts) = fs::read_to_string(format!("/proc/{child_pid}/mounts")) else {
        return (0, 0);
    };
    let targets = collect_magisk_unmount_targets(&mounts);
    if targets.is_empty() {
        return (0, 0);
    }
    let c_targets: Vec<CString> = targets
        .into_iter()
        .filter_map(|p| CString::new(p).ok())
        .collect();
    let total = c_targets.len();
    if total == 0 {
        return (0, 0);
    }
    let Ok(ns_path) = CString::new(format!("/proc/{child_pid}/ns/mnt")) else {
        return (0, total);
    };
    let ns_fd = unsafe { libc::open(ns_path.as_ptr(), libc::O_RDONLY | libc::O_CLOEXEC) };
    if ns_fd < 0 {
        return (0, total);
    }

    let fork_pid = unsafe { libc::fork() };
    if fork_pid == 0 {
        if unsafe { libc::setns(ns_fd, libc::CLONE_NEWNS) } != 0 {
            unsafe { libc::_exit(255) };
        }
        let mut ok: u8 = 0;
        for target in &c_targets {
            if unsafe { libc::umount2(target.as_ptr(), libc::MNT_DETACH) } == 0 {
                ok = ok.saturating_add(1).min(125);
            }
        }
        unsafe { libc::_exit(i32::from(ok)) };
    }

    unsafe { libc::close(ns_fd) };
    if fork_pid < 0 {
        return (0, total);
    }

    let mut status: c_int = 0;
    loop {
        let rc = unsafe { libc::waitpid(fork_pid, &raw mut status, 0) };
        if rc < 0 {
            let err = std::io::Error::last_os_error().raw_os_error().unwrap_or(0);
            if err == libc::EINTR {
                continue;
            }
            return (0, total);
        }
        break;
    }

    let ok = if libc::WIFEXITED(status) {
        let code = libc::WEXITSTATUS(status);
        if code == 255 {
            0
        } else {
            code as usize
        }
    } else {
        0
    };
    log::info(&format!(
        "unmount_magisk_post pid={child_pid} ok={ok}/{total}"
    ));
    (ok, total)
}

fn is_isolated_app_id(app_id: i32) -> bool {
    let cache = G_ISOLATE_CACHE.get_or_init(|| Mutex::new(IsolateUidCache::new()));
    let Ok(mut guard) = cache.lock() else {
        return false;
    };
    if let Ok(meta) = fs::metadata(CLOAK_FALLBACK_PATH) {
        let mtime = meta.mtime();
        let mtime_nsec = meta.mtime_nsec();
        let len = meta.len();
        if guard.mtime != mtime || guard.mtime_nsec != mtime_nsec || guard.len != len {
            if let Ok(contents) = fs::read_to_string(CLOAK_FALLBACK_PATH) {
                guard.uids = parse_isolate_uids(&contents);
            }
            guard.mtime = mtime;
            guard.mtime_nsec = mtime_nsec;
            guard.len = len;
        }
    }
    guard.uids.contains(&app_id)
}

fn set_socket_timeout(fd: c_int, secs: libc::time_t) {
    let tv = libc::timeval {
        tv_sec: secs,
        tv_usec: 0,
    };
    unsafe {
        libc::setsockopt(
            fd,
            libc::SOL_SOCKET,
            libc::SO_RCVTIMEO,
            (&raw const tv).cast(),
            size_of::<libc::timeval>() as libc::socklen_t,
        );
        libc::setsockopt(
            fd,
            libc::SOL_SOCKET,
            libc::SO_SNDTIMEO,
            (&raw const tv).cast(),
            size_of::<libc::timeval>() as libc::socklen_t,
        );
    }
}

fn connect_to_daemon_internal_socket() -> c_int {
    let path_bytes = INTERNAL_SOCK_PATH.as_bytes();
    let mut addr: libc::sockaddr_un = unsafe { zeroed() };
    if path_bytes.len() >= addr.sun_path.len() {
        return -1;
    }
    addr.sun_family = libc::AF_UNIX as libc::sa_family_t;
    unsafe {
        ptr::copy_nonoverlapping(
            path_bytes.as_ptr(),
            addr.sun_path.as_mut_ptr().cast::<u8>(),
            path_bytes.len(),
        );
    }

    for _ in 0..20 {
        let fd = unsafe { libc::socket(libc::AF_UNIX, libc::SOCK_STREAM | libc::SOCK_CLOEXEC, 0) };
        if fd < 0 {
            return -1;
        }
        let rc = unsafe {
            libc::connect(
                fd,
                (&raw const addr).cast::<libc::sockaddr>(),
                size_of::<libc::sockaddr_un>() as libc::socklen_t,
            )
        };
        if rc == 0 {
            return fd;
        }
        unsafe { libc::close(fd) };
        thread::sleep(Duration::from_millis(25));
    }
    -1
}

fn write_all_fd(fd: c_int, mut buf: &[u8]) -> bool {
    while !buf.is_empty() {
        let n = unsafe { libc::send(fd, buf.as_ptr().cast(), buf.len(), libc::MSG_NOSIGNAL) };
        if n < 0 {
            let err = std::io::Error::last_os_error().raw_os_error().unwrap_or(0);
            if err == libc::EINTR {
                continue;
            }
            return false;
        }
        if n == 0 {
            return false;
        }
        buf = &buf[n as usize..];
    }
    true
}

fn forward_once(src: c_int, dst: c_int, buf: &mut [u8]) -> bool {
    loop {
        let n = unsafe { libc::recv(src, buf.as_mut_ptr().cast(), buf.len(), 0) };
        if n < 0 {
            let err = std::io::Error::last_os_error().raw_os_error().unwrap_or(0);
            if err == libc::EINTR {
                continue;
            }
            return false;
        }
        if n == 0 {
            return false;
        }
        return write_all_fd(dst, &buf[..n as usize]);
    }
}

fn relay_bidirectional(client_fd: c_int, daemon_fd: c_int, target: i32, pid: i32) {
    let mut buf = vec![0u8; 16 * 1024];
    let mut fds = [
        libc::pollfd {
            fd: client_fd,
            events: libc::POLLIN,
            revents: 0,
        },
        libc::pollfd {
            fd: daemon_fd,
            events: libc::POLLIN,
            revents: 0,
        },
    ];

    loop {
        fds[0].revents = 0;
        fds[1].revents = 0;
        let rc = unsafe { libc::poll(fds.as_mut_ptr(), 2, -1) };
        if rc < 0 {
            let err = std::io::Error::last_os_error().raw_os_error().unwrap_or(0);
            if err == libc::EINTR {
                continue;
            }
            break;
        }
        if (fds[0].revents & libc::POLLIN) != 0 && !forward_once(client_fd, daemon_fd, &mut buf) {
            break;
        }
        if (fds[1].revents & libc::POLLIN) != 0 && !forward_once(daemon_fd, client_fd, &mut buf) {
            break;
        }
        if ((fds[0].revents | fds[1].revents) & (libc::POLLERR | libc::POLLHUP | libc::POLLNVAL))
            != 0
        {
            break;
        }
    }

    unsafe {
        libc::close(client_fd);
        libc::close(daemon_fd);
    }
    log::info(&format!(
        "companion relay closed target={target} pid={pid}"
    ));
}

pub fn handle_companion_request(client: c_int) {
    set_socket_timeout(client, 2);
    let mut req = CompanionHandshake { target: -1, pid: 0 };
    let n = unsafe {
        libc::recv(
            client,
            (&raw mut req).cast(),
            size_of::<CompanionHandshake>(),
            libc::MSG_WAITALL,
        )
    };
    if n == size_of::<CompanionHandshake>() as isize {
        if req.target == TargetProcess::CheckUnmount as i32 {
            let app_id = req.pid % 100_000;
            let ans: u8 = u8::from(app_id >= 10_000 && is_isolated_app_id(app_id));
            if ans == 1 {
                let post_fd = unsafe { libc::dup(client) };
                if post_fd >= 0 {
                    set_socket_timeout(post_fd, 3);
                    if write_all_fd(client, &[ans]) {
                        if thread::Builder::new()
                            .name("cs-unmount".to_string())
                            .spawn(move || {
                                let mut pid_buf = [0u8; 4];
                                let got = unsafe {
                                    libc::recv(
                                        post_fd,
                                        pid_buf.as_mut_ptr().cast(),
                                        pid_buf.len(),
                                        libc::MSG_WAITALL,
                                    )
                                };
                                if got == 4 {
                                    let child_pid = i32::from_le_bytes(pid_buf);
                                    let _ = run_post_unmount_in_child_ns(child_pid);
                                    let _ = write_all_fd(post_fd, &[1u8]);
                                }
                                unsafe { libc::close(post_fd) };
                            })
                            .is_ok()
                        {
                            return;
                        }
                    }
                    unsafe { libc::close(post_fd) };
                }
            }
            let _ = write_all_fd(client, &[0u8]);
            return;
        }
        let daemon_fd = connect_to_daemon_internal_socket();
        if daemon_fd >= 0 {
            let relay_fd = unsafe { libc::dup(client) };
            if relay_fd >= 0 {
                // Clear timeouts before acking so the long-lived push stream stays open.
                set_socket_timeout(relay_fd, 0);
                let ok_ack: u8 = 1;
                if write_all_fd(relay_fd, &[ok_ack]) {
                    let target = req.target;
                    let pid = req.pid;
                    if thread::Builder::new()
                        .name(format!("cs-relay-{target}"))
                        .spawn(move || relay_bidirectional(relay_fd, daemon_fd, target, pid))
                        .is_ok()
                    {
                        log::info(&format!(
                            "companion relay started target={target} pid={pid}"
                        ));
                        return;
                    }
                }
                unsafe { libc::close(relay_fd) };
            }
            unsafe { libc::close(daemon_fd) };
        } else {
            log::warn(&format!(
                "companion could not connect to causentryd internal.sock for target={}",
                req.target
            ));
        }
    }
    let fail: u8 = 0;
    let _ = write_all_fd(client, &[fail]);
}

pub fn acquire_policy_socket_fd(api: *mut ApiTable, target: TargetProcess, _is_app: bool) {
    if api.is_null() {
        return;
    }
    let client = unsafe { (*api).connect_companion() };
    if client < 0 {
        log::warn("connectCompanion failed");
        return;
    }
    set_socket_timeout(client, 2);
    let req = CompanionHandshake {
        target: target as i32,
        pid: unsafe { libc::getpid() },
    };
    let sent = unsafe {
        libc::send(
            client,
            (&raw const req).cast(),
            size_of::<CompanionHandshake>(),
            libc::MSG_NOSIGNAL,
        )
    };
    if sent == size_of::<CompanionHandshake>() as isize {
        let mut ack: u8 = 0;
        let got = unsafe { libc::recv(client, (&raw mut ack).cast(), 1, libc::MSG_WAITALL) };
        if got == 1 && ack == 1 {
            set_socket_timeout(client, 0);
            unsafe {
                (*api).exempt_fd(client);
            }
            set_policy_channel_fd(client);
            log::info(&format!(
                "acquired bridged policy channel fd={client} for target={}",
                target as i32
            ));
            return;
        }
        log::warn(&format!(
            "companion handshake rejected got={got} ack={ack} target={}",
            target as i32
        ));
    } else {
        log::warn(&format!(
            "companion handshake send failed sent={sent} target={}",
            target as i32
        ));
    }
    unsafe { libc::close(client) };
}

/// Asks the root companion whether `uid` belongs to an `isolate=true` target app.
/// When `true`, keeps the companion socket open across `on_post_app_specialize` so the
/// companion can run Magisk mount cleanup after `just_umount` / `MountEmulatedStorage`.
pub fn should_force_unmount(api: *mut ApiTable, uid: i32) -> bool {
    if api.is_null() || uid < 10_000 {
        return false;
    }
    let client = unsafe { (*api).connect_companion() };
    if client < 0 {
        return false;
    }
    set_socket_timeout(client, 1);
    let req = CompanionHandshake {
        target: TargetProcess::CheckUnmount as i32,
        pid: uid,
    };
    let sent = unsafe {
        libc::send(
            client,
            (&raw const req).cast(),
            size_of::<CompanionHandshake>(),
            libc::MSG_NOSIGNAL,
        )
    };
    let mut ans: u8 = 0;
    let should = if sent == size_of::<CompanionHandshake>() as isize {
        let got = unsafe { libc::recv(client, (&raw mut ans).cast(), 1, libc::MSG_WAITALL) };
        got == 1 && ans == 1
    } else {
        false
    };
    if should {
        unsafe {
            (*api).exempt_fd(client);
        }
        let prev = G_POST_UNMOUNT_FD.swap(client, Ordering::AcqRel);
        if prev >= 0 {
            unsafe { libc::close(prev) };
        }
        true
    } else {
        unsafe { libc::close(client) };
        false
    }
}

/// Signals the root companion to run post-specialize Magisk fallback unmounting for the current app.
pub fn trigger_post_unmount() {
    let fd = G_POST_UNMOUNT_FD.swap(-1, Ordering::AcqRel);
    if fd < 0 {
        return;
    }
    let pid_bytes = unsafe { libc::getpid() }.to_le_bytes();
    if write_all_fd(fd, &pid_bytes) {
        let mut ack: u8 = 0;
        let _ = unsafe { libc::recv(fd, (&raw mut ack).cast(), 1, libc::MSG_WAITALL) };
    }
    unsafe { libc::close(fd) };
}

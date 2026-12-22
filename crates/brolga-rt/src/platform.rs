//! Operating-system calls whose contracts differ between Linux and macOS.

/// The highest soft limit for open files to ask for under a hard limit of `hard`.
#[cfg(all(target_os = "linux", not(miri)))]
pub(crate) fn open_file_ceiling(hard: libc::rlim_t) -> libc::rlim_t {
    hard
}

/// Apple's setrlimit(2) asks for `min(OPEN_MAX, hard)` ("COMPATIBILITY"). `libc` does not bind
/// `OPEN_MAX` of `sys/syslimits.h`.
#[cfg(all(target_os = "macos", not(miri)))]
pub(crate) fn open_file_ceiling(hard: libc::rlim_t) -> libc::rlim_t {
    const OPEN_MAX: libc::rlim_t = 10240;
    hard.min(OPEN_MAX)
}

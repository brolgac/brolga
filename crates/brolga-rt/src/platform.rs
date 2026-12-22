//! Operating-system calls whose contracts differ between Linux and macOS.

use std::ffi::c_void;

#[cfg(target_os = "linux")]
pub(crate) unsafe fn errno_location() -> *mut libc::c_int {
    // SAFETY: libc supplies this thread's errno slot.
    unsafe { libc::__errno_location() }
}

#[cfg(target_os = "macos")]
pub(crate) unsafe fn errno_location() -> *mut libc::c_int {
    // SAFETY: libc supplies this thread's errno slot.
    unsafe { libc::__error() }
}

#[cfg(target_os = "linux")]
pub(crate) unsafe fn random_bytes(buf: *mut c_void, len: usize) -> isize {
    // SAFETY: The caller supplies `len` writable bytes.
    unsafe { libc::getrandom(buf, len, 0) }
}

#[cfg(target_os = "macos")]
pub(crate) unsafe fn random_bytes(buf: *mut c_void, len: usize) -> isize {
    // `getentropy` accepts no more than 256 bytes per call.
    let part = len.min(256);
    // SAFETY: The caller supplies `len` writable bytes, including `part`.
    if unsafe { libc::getentropy(buf, part) } == 0 {
        part as isize
    } else {
        -1
    }
}

#[cfg(target_os = "linux")]
pub(crate) fn is_main_thread() -> bool {
    // SAFETY: Neither call has preconditions.
    unsafe { libc::gettid() == libc::getpid() }
}

#[cfg(target_os = "macos")]
pub(crate) fn is_main_thread() -> bool {
    // SAFETY: This call has no preconditions.
    unsafe { libc::pthread_main_np() != 0 }
}

#[cfg(target_os = "macos")]
pub(crate) fn thread_stack_low(_main_thread: bool) -> usize {
    // SAFETY: The two calls query the current thread's stack mapping.
    unsafe {
        let thread = libc::pthread_self();
        let high = libc::pthread_get_stackaddr_np(thread).addr();
        let size = libc::pthread_get_stacksize_np(thread);
        assert!(high >= size, "the thread stack has a valid address range");
        high - size
    }
}

#[cfg(target_os = "linux")]
pub(crate) fn is_privileged() -> bool {
    // SAFETY: getauxval reads the kernel-provided auxiliary vector.
    unsafe { libc::getauxval(libc::AT_SECURE) != 0 }
}

#[cfg(target_os = "macos")]
pub(crate) fn is_privileged() -> bool {
    // execve clears the issetugid flag even when the new program keeps a raised effective id.
    // SAFETY: These calls inspect the current process and have no preconditions.
    let (flag, real_user, effective_user, real_group, effective_group) = unsafe {
        (
            libc::issetugid() != 0,
            libc::getuid(),
            libc::geteuid(),
            libc::getgid(),
            libc::getegid(),
        )
    };
    privileged_credentials(flag, real_user, effective_user, real_group, effective_group)
}

#[cfg(any(target_os = "macos", test))]
fn privileged_credentials(
    flag: bool,
    real_user: libc::uid_t,
    effective_user: libc::uid_t,
    real_group: libc::gid_t,
    effective_group: libc::gid_t,
) -> bool {
    flag || real_user != effective_user || real_group != effective_group
}

#[cfg(target_os = "linux")]
pub(crate) fn available_processors() -> u64 {
    // SAFETY: A zeroed cpu_set_t is valid; sched_getaffinity fills it on success.
    let mut set: libc::cpu_set_t = unsafe { std::mem::zeroed() };
    // SAFETY: set is writable for its entire size.
    let read = unsafe { libc::sched_getaffinity(0, size_of::<libc::cpu_set_t>(), &mut set) };
    let count = if read == 0 {
        // SAFETY: The call above filled set.
        i64::from(unsafe { libc::CPU_COUNT(&set) })
    } else {
        // The mask does not fit in a cpu_set_t on a machine with more than 1024 processors.
        // SAFETY: sysconf has no pointer argument.
        unsafe { libc::sysconf(libc::_SC_NPROCESSORS_ONLN) }
    };
    u64::try_from(count).unwrap_or(1)
}

#[cfg(target_os = "macos")]
pub(crate) fn available_processors() -> u64 {
    // SAFETY: sysconf has no pointer argument.
    let count = unsafe { libc::sysconf(libc::_SC_NPROCESSORS_ONLN) };
    u64::try_from(count).expect("macOS reports a positive online processor count")
}

#[cfg(target_os = "linux")]
pub(crate) const TASK_MAP_FLAGS: libc::c_int = libc::MAP_NORESERVE | libc::MAP_STACK;
#[cfg(target_os = "macos")]
pub(crate) const TASK_MAP_FLAGS: libc::c_int = libc::MAP_NORESERVE;

#[cfg(target_os = "linux")]
pub(crate) const EMPTY_PATH: libc::c_int = libc::AT_EMPTY_PATH;
#[cfg(target_os = "macos")]
pub(crate) const EMPTY_PATH: libc::c_int = 0;

#[cfg(target_os = "linux")]
pub(crate) const OPEN_PATH_FLAGS: libc::c_int = libc::O_PATH | libc::O_NOFOLLOW | libc::O_CLOEXEC;
#[cfg(target_os = "macos")]
pub(crate) const OPEN_PATH_FLAGS: libc::c_int =
    libc::O_SYMLINK | libc::O_CLOEXEC | libc::O_NONBLOCK | libc::O_NOCTTY;

#[cfg(target_os = "linux")]
pub(crate) const OPEN_FOLDER_FLAGS: libc::c_int =
    libc::O_PATH | libc::O_DIRECTORY | libc::O_CLOEXEC;
#[cfg(target_os = "macos")]
pub(crate) const OPEN_FOLDER_FLAGS: libc::c_int = libc::O_SEARCH | libc::O_CLOEXEC;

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

#[cfg(test)]
mod tests {
    use super::privileged_credentials;

    #[test]
    fn flag_or_unequal_effective_ids_marks_a_process_privileged() {
        assert!(privileged_credentials(true, 501, 501, 20, 20));
        assert!(privileged_credentials(false, 501, 0, 20, 20));
        assert!(privileged_credentials(false, 501, 501, 20, 0));
        assert!(!privileged_credentials(false, 501, 501, 20, 20));
    }
}

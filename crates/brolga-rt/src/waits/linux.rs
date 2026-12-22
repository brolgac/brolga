//! `ppoll`, `pwritev2` and a POSIX timer for each signal.

pub(crate) type TimerSpec = libc::itimerspec;

pub(crate) type TimerId = libc::timer_t;

pub(crate) fn is_timer_code(code: libc::c_int) -> bool {
    code == libc::SI_TIMER
}

#[inline(always)]
pub(crate) fn require_timer_support() {}

pub(crate) unsafe fn ppoll(
    fds: *mut libc::pollfd,
    count: libc::nfds_t,
    time: *const libc::timespec,
    mask: *const libc::sigset_t,
) -> libc::c_int {
    // SAFETY: The caller supplies valid buffers and pointers.
    unsafe { libc::ppoll(fds, count, time, mask) }
}

pub(crate) unsafe fn pwritev2(
    fd: libc::c_int,
    iov: *const libc::iovec,
    count: libc::c_int,
    offset: i64,
    flags: libc::c_int,
) -> isize {
    // SAFETY: The caller supplies a readable iovec array.
    unsafe { libc::pwritev2(fd, iov, count, offset, flags) }
}

pub(crate) const NOWAIT: libc::c_int = libc::RWF_NOWAIT;

pub(crate) unsafe fn timer_settime(
    id: TimerId,
    flags: libc::c_int,
    spec: *const TimerSpec,
    old: *mut TimerSpec,
) -> libc::c_int {
    // SAFETY: The caller supplies valid timer state and pointers.
    unsafe { libc::timer_settime(id, flags, spec, old) }
}

pub(crate) unsafe fn timer_gettime(id: TimerId, left: *mut TimerSpec) -> libc::c_int {
    // SAFETY: The caller supplies a valid timer and output pointer.
    unsafe { libc::timer_gettime(id, left) }
}

pub(crate) unsafe fn timer_create(
    clock: libc::clockid_t,
    event: *mut libc::sigevent,
    id: *mut TimerId,
) -> libc::c_int {
    // SAFETY: The caller supplies initialized event and output storage.
    unsafe { libc::timer_create(clock, event, id) }
}

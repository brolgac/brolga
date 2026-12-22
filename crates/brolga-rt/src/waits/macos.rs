//! The same names on macOS. What Linux does through a call macOS lacks panics by name.

#[repr(C)]
pub(crate) struct TimerSpec {
    pub(crate) it_interval: libc::timespec,
    pub(crate) it_value: libc::timespec,
}

pub(crate) type TimerId = *mut libc::c_void;

pub(crate) fn is_timer_code(_code: libc::c_int) -> bool {
    // The ticking handler is not installed on macOS: require_timer_support panics first.
    panic!("macOS signal timer handling is not implemented")
}

pub(crate) fn require_timer_support() {
    panic!("macOS per-signal timer is not implemented")
}

pub(crate) unsafe fn ppoll(
    _fds: *mut libc::pollfd,
    _count: libc::nfds_t,
    _time: *const libc::timespec,
    _mask: *const libc::sigset_t,
) -> libc::c_int {
    panic!("macOS atomic signal wait is not implemented")
}

pub(crate) unsafe fn pwritev2(
    _fd: libc::c_int,
    _iov: *const libc::iovec,
    _count: libc::c_int,
    _offset: i64,
    _flags: libc::c_int,
) -> isize {
    panic!("macOS non-blocking write is not implemented")
}

pub(crate) const NOWAIT: libc::c_int = 0;

pub(crate) unsafe fn timer_settime(
    _id: TimerId,
    _flags: libc::c_int,
    _spec: *const TimerSpec,
    _old: *mut TimerSpec,
) -> libc::c_int {
    panic!("macOS per-signal timer is not implemented")
}

pub(crate) unsafe fn timer_gettime(_id: TimerId, _left: *mut TimerSpec) -> libc::c_int {
    panic!("macOS per-signal timer is not implemented")
}

pub(crate) unsafe fn timer_create(
    _clock: libc::clockid_t,
    _event: *mut libc::sigevent,
    _id: *mut TimerId,
) -> libc::c_int {
    panic!("macOS per-signal timer is not implemented")
}

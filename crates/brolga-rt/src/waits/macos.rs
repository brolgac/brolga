//! The same names on macOS. What Linux does through a call macOS lacks panics by name.

use std::sync::atomic::Ordering;

use libc::c_int;

use super::Source;
use crate::shutdown::JRT_PENDING_SIGNAL;

/// Reads the clock that sleeps and `System.nanoTime` count by into `now`, and returns what
/// `clock_gettime` does.
#[inline(always)]
pub(crate) fn clock(now: &mut libc::timespec) -> c_int {
    // SAFETY: `now` is a valid out-pointer.
    unsafe { libc::clock_gettime(libc::CLOCK_MONOTONIC, now) }
}

pub(crate) fn wait_masked(
    _sources: &mut [Source],
    _limit: Option<&libc::timespec>,
    _mask: Option<&libc::sigset_t>,
) -> libc::c_int {
    panic!("macOS atomic signal wait is not implemented")
}

/// # Safety
/// `part` must describe readable bytes.
pub(crate) unsafe fn write_nowait(_fd: i32, _part: &libc::iovec) -> isize {
    panic!("macOS non-blocking write is not implemented")
}

/// The writes of a program with a shutdown runner, of which macOS runs none.
///
/// # Safety
/// As for [`crate::shutdown::write`].
pub(crate) unsafe fn write_hooked(_fd: i32, _data: *const u8, _len: usize) -> isize {
    panic!("macOS non-blocking write is not implemented")
}

/// What ends a call in flight for one stop signal. macOS has none, so no tick is on its way.
pub(crate) struct Interrupt;

static INTERRUPTS: [Interrupt; 3] = [Interrupt, Interrupt, Interrupt];

pub(crate) fn interrupts() -> &'static [Interrupt; 3] {
    &INTERRUPTS
}

pub(crate) fn interrupt_of(_signal: c_int) -> &'static Interrupt {
    &INTERRUPTS[0]
}

impl Interrupt {
    pub(crate) fn prepare(&self, _signal: c_int) {
        panic!("macOS per-signal timer is not implemented")
    }

    pub(crate) fn may_tick(&self) -> bool {
        false
    }

    /// # Safety
    /// `info` must be null or the live `siginfo_t` of a delivery of `signal`.
    pub(crate) unsafe fn take_tick(&self, _signal: c_int, info: *mut libc::siginfo_t) -> bool {
        // The handler that asks is not installed on macOS: `install` panics first.
        assert!(
            info.is_null(),
            "macOS signal timer handling is not implemented"
        );
        false
    }

    pub(crate) fn ask(&self, _signal: c_int) {
        panic!("macOS per-signal timer is not implemented")
    }
}

pub(crate) fn install() {
    panic!("macOS per-signal timer is not implemented")
}

/// A deletion-only program enters calls too. No tick ends one here, so only the pending signal
/// is looked at.
pub(crate) fn enter() -> bool {
    JRT_PENDING_SIGNAL.load(Ordering::SeqCst) == 0
}

pub(crate) fn leave() {}

/// No run leaves a tick behind.
pub(crate) fn stop_ticks() {}

/// For the tests of `--run`, which arm a timer.
pub(crate) fn leave_an_open_armed() -> bool {
    panic!("macOS per-signal timer is not implemented")
}

/// For the tests of `--run`, which arm a timer.
pub(crate) fn leave_a_stale_tick(_millis: u32) -> bool {
    panic!("macOS per-signal timer is not implemented")
}

/// No timer exists and no call is marked as under way.
pub(crate) fn open_tick_state() -> Option<(usize, bool)> {
    Some((0, false))
}

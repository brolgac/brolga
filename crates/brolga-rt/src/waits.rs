//! The system calls behind waits, ticks and writes, which differ between Linux and macOS.
//! Both sides export the same names.

/// A descriptor and the events it is waited for, in the form `poll` takes, which both have.
pub(crate) type Source = libc::pollfd;

// The macOS side's alarm. It names no system, so its tests run on Linux too.
#[cfg(any(target_os = "macos", test))]
mod alarm;

#[cfg(target_os = "linux")]
mod linux;
#[cfg(target_os = "linux")]
pub(crate) use linux::*;

#[cfg(target_os = "macos")]
mod macos;
#[cfg(target_os = "macos")]
pub(crate) use macos::*;

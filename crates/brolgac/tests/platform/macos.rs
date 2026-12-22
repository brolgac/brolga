//! The macOS forms: libproc, `waitid`, `kill` and extended attributes.
//!
//! The process calls are declared in `<libproc.h>`, their records and flavors in
//! `<sys/proc_info.h>` and `<sys/resource.h>`. `<libproc.h>` says that its interfaces may change in
//! a later release, and Apple offers no other call for another process's memory peak.
//!
//! Supervision here is weaker than on Linux:
//!
//! - No kernel limit bounds a program's memory. The supervisor and the watcher sample its physical
//!   footprint, so a program can pass a limit by what it allocates between two samples.
//! - Only the program's own footprint is sampled, not that of the processes it starts.
//! - The watcher ends a program's process group. A process that leaves the group survives.

use std::{
    ffi::{CString, OsStr},
    io,
    mem::{size_of, zeroed},
    os::{
        fd::{BorrowedFd, OwnedFd},
        unix::{ffi::OsStrExt, process::CommandExt},
    },
    path::{Path, PathBuf},
    process::{Child, Command, ExitStatus},
    ptr,
    sync::{Arc, Mutex, MutexGuard},
    time::{Duration, Instant},
};

/// `<sys/proc_info.h>`, which `libc` does not carry.
const PROC_PIDLISTTHREADS: libc::c_int = 6;

const BYTES_PER_KIB: u64 = 1024;
const NANOS_PER_TICK: u128 = 10_000_000;

/// How often [`ProcessHandle::exited_within`] looks.
const EXIT_POLL: Duration = Duration::from_millis(1);

/// How often a watcher with a memory bound reads the program's footprint.
const WATCH_NANOS: libc::c_long = 20_000_000;

fn last_errno() -> libc::c_int {
    io::Error::last_os_error().raw_os_error().unwrap_or(0)
}

fn native(pid: u32) -> libc::pid_t {
    libc::pid_t::try_from(pid).expect("a pid fits in pid_t")
}

fn failed(call: &str, pid: u32) -> ! {
    let err = io::Error::last_os_error();
    panic!("{call} of process {pid}: {err}")
}

/// Reads one record with `proc_pidinfo`. None when no process has the pid, or no thread has the
/// handle `arg`.
///
/// # Safety
///
/// `T` must be the record of `flavor`, and valid when all zero.
unsafe fn pid_info<T>(pid: u32, flavor: libc::c_int, arg: u64, call: &str) -> Option<T> {
    // SAFETY: The caller says that an all-zero `T` is valid.
    let mut record: T = unsafe { zeroed() };
    let size = libc::c_int::try_from(size_of::<T>()).expect("a record fits in int");
    // SAFETY: `record` has room for `size` bytes.
    let read =
        unsafe { libc::proc_pidinfo(native(pid), flavor, arg, (&raw mut record).cast(), size) };
    if read == size {
        return Some(record);
    }
    if read == 0 && last_errno() == libc::ESRCH {
        return None;
    }
    failed(call, pid)
}

/// The short record of `pid`, which names a zombie too. None when it is gone.
fn short_info(pid: u32) -> Option<libc::proc_bsdshortinfo> {
    // A nonzero argument asks for zombies as well.
    // SAFETY: The record matches the flavor and holds only integers.
    unsafe {
        pid_info(
            pid,
            libc::PROC_PIDT_SHORTBSDINFO,
            1,
            "proc_pidinfo(PROC_PIDT_SHORTBSDINFO)",
        )
    }
}

/// None when no process has the pid.
fn rusage(pid: u32) -> Option<libc::rusage_info_v4> {
    // SAFETY: The record holds only integers.
    let mut usage: libc::rusage_info_v4 = unsafe { zeroed() };
    // SAFETY: The flavor names the record passed. The call takes its address, though the
    // parameter's type is a pointer to a pointer.
    let rc = unsafe {
        libc::proc_pid_rusage(
            native(pid),
            libc::RUSAGE_INFO_V4,
            (&raw mut usage).cast::<libc::rusage_info_t>(),
        )
    };
    if rc == 0 {
        return Some(usage);
    }
    if last_errno() == libc::ESRCH {
        return None;
    }
    failed("proc_pid_rusage", pid)
}

/// The peak physical footprint of `pid` in KiB. macOS keeps no peak of the address space. The
/// kernel also answers for a program that has ended and is not reaped.
pub fn memory_peaks(pid: u32) -> Option<(u64, Option<u64>)> {
    let peak = rusage(pid)?.ri_lifetime_max_phys_footprint;
    assert!(
        peak > 0,
        "proc_pid_rusage gives process {pid} a peak footprint of 0"
    );
    Some((peak.div_ceil(BYTES_PER_KIB), None))
}

/// CPU time the process has used, in units of 10 ms, with that of the children it has waited for.
/// None when the process is gone.
#[expect(
    deprecated,
    reason = "libc has the timebase call, and the crate it points to would be a new one"
)]
pub fn cpu_ticks(pid: u32) -> Option<u64> {
    let usage = rusage(pid)?;
    let mut base = libc::mach_timebase_info { numer: 0, denom: 0 };
    // SAFETY: The call writes one record through a pointer to a local.
    let rc = unsafe { libc::mach_timebase_info(&mut base) };
    assert!(
        rc == 0 && base.denom != 0,
        "mach_timebase_info returned {rc}"
    );
    let units = u128::from(usage.ri_user_time)
        + u128::from(usage.ri_system_time)
        + u128::from(usage.ri_child_user_time)
        + u128::from(usage.ri_child_system_time);
    let nanos = units * u128::from(base.numer) / u128::from(base.denom);
    Some(u64::try_from(nanos / NANOS_PER_TICK).expect("CPU time fits in u64"))
}

/// The handles of the threads of `pid`, or None when it is gone.
fn thread_handles(pid: u32) -> Result<Option<Vec<u64>>, io::Error> {
    let mut handles = vec![0_u64; 64];
    loop {
        let size = libc::c_int::try_from(size_of_val(&handles[..])).expect("a list fits in int");
        // A list with no thread also reads as 0 bytes, and then sets no error.
        // SAFETY: `__error` points at this thread's `errno`.
        unsafe { *libc::__error() = 0 };
        // SAFETY: `handles` has room for `size` bytes.
        let read = unsafe {
            libc::proc_pidinfo(
                native(pid),
                PROC_PIDLISTTHREADS,
                0,
                handles.as_mut_ptr().cast(),
                size,
            )
        };
        if read <= 0 {
            return match last_errno() {
                0 => Ok(Some(Vec::new())),
                libc::ESRCH => Ok(None),
                _ => Err(io::Error::last_os_error()),
            };
        }
        if read < size {
            let count = usize::try_from(read).expect("a positive size") / size_of::<u64>();
            handles.truncate(count);
            return Ok(Some(handles));
        }
        handles.resize(handles.len() * 2, 0);
    }
}

/// The record of the thread of `pid` with `handle`, or None when the thread has ended.
fn thread_info(pid: u32, handle: u64) -> Option<libc::proc_threadinfo> {
    // SAFETY: The record matches the flavor and holds only integers.
    unsafe {
        pid_info(
            pid,
            libc::PROC_PIDTHREADINFO,
            handle,
            "proc_pidinfo(PROC_PIDTHREADINFO)",
        )
    }
}

/// The state of `pid` as Linux letters it, such as `S` for asleep and `Z` for a zombie. None when
/// it is gone.
///
/// A process is asleep only when every one of its threads waits. `X` is a process that has no
/// thread left and is not yet a zombie.
pub fn process_state(pid: u32) -> Option<char> {
    let status = short_info(pid)?.pbsi_status;
    if status == libc::SZOMB {
        return Some('Z');
    }
    if status == libc::SSTOP {
        return Some('T');
    }
    let handles = thread_handles(pid).unwrap_or_else(|err| {
        panic!("proc_pidinfo(PROC_PIDLISTTHREADS) of process {pid}: {err}")
    })?;
    let states: Vec<libc::c_int> = handles
        .into_iter()
        .filter_map(|handle| thread_info(pid, handle))
        .map(|thread| thread.pth_run_state)
        .collect();
    Some(if states.is_empty() {
        'X'
    } else if states.iter().all(|&s| s == libc::TH_STATE_WAITING) {
        'S'
    } else if states.contains(&libc::TH_STATE_UNINTERRUPTIBLE) {
        'D'
    } else {
        'R'
    })
}

/// What each thread of `pid` is doing, for a report that the process makes no progress. macOS
/// does not say what a thread waits for.
pub fn waiting_report(pid: u32) -> String {
    let handles = match thread_handles(pid) {
        Ok(Some(handles)) => handles,
        Ok(None) => return "the process is gone".to_owned(),
        Err(err) => return format!("proc_pidinfo(PROC_PIDLISTTHREADS): {err}"),
    };
    let threads: Vec<String> = handles
        .into_iter()
        .filter_map(|handle| thread_info(pid, handle))
        .map(|thread| {
            let state = match thread.pth_run_state {
                libc::TH_STATE_RUNNING => "running",
                libc::TH_STATE_STOPPED => "stopped",
                libc::TH_STATE_WAITING => "waiting",
                libc::TH_STATE_UNINTERRUPTIBLE => "waiting uninterruptibly",
                libc::TH_STATE_HALTED => "halted",
                _ => "in an unknown state",
            };
            format!("thread {:?} {state}", text(&thread.pth_name))
        })
        .collect();
    threads.join("; ")
}

/// The text of a NUL-padded field.
fn text(field: &[libc::c_char]) -> String {
    let bytes: Vec<u8> = field
        .iter()
        .map(|&c| c.cast_unsigned())
        .take_while(|&c| c != 0)
        .collect();
    String::from_utf8_lossy(&bytes).into_owned()
}

/// Whether [`processes`] has a form here.
pub const LISTS_PROCESSES: bool = true;

/// Every pid from `proc_listallpids`.
fn all_pids() -> Vec<u32> {
    let mut pids: Vec<libc::pid_t> = vec![0; 4096];
    loop {
        let size = libc::c_int::try_from(size_of_val(&pids[..])).expect("a list fits in int");
        // SAFETY: `pids` has room for `size` bytes.
        let count = unsafe { libc::proc_listallpids(pids.as_mut_ptr().cast(), size) };
        // The system always has processes, so none means that the call failed.
        assert!(
            count > 0,
            "proc_listallpids: {}",
            io::Error::last_os_error()
        );
        let count = usize::try_from(count).expect("a positive count");
        if count < pids.len() {
            pids.truncate(count);
            return pids
                .into_iter()
                .filter_map(|pid| u32::try_from(pid).ok())
                .collect();
        }
        pids.resize(pids.len() * 2, 0);
    }
}

/// Every running process with its parent's pid.
///
/// A process that may not be inspected is left out, since it is none that this run started.
pub fn processes() -> Vec<(u32, u32)> {
    let mut found = Vec::new();
    for pid in all_pids().into_iter().filter(|&pid| pid != 0) {
        // SAFETY: The record holds only integers.
        let mut info: libc::proc_bsdshortinfo = unsafe { zeroed() };
        let size = libc::c_int::try_from(size_of::<libc::proc_bsdshortinfo>())
            .expect("a record fits in int");
        // SAFETY: `info` has room for `size` bytes, and matches the flavor.
        let read = unsafe {
            libc::proc_pidinfo(
                native(pid),
                libc::PROC_PIDT_SHORTBSDINFO,
                1,
                (&raw mut info).cast(),
                size,
            )
        };
        if read == size {
            found.push((pid, info.pbsi_ppid));
        } else if !(read == 0 && matches!(last_errno(), libc::ESRCH | libc::EPERM)) {
            failed("proc_pidinfo(PROC_PIDT_SHORTBSDINFO)", pid);
        }
    }
    let own = std::process::id();
    assert!(
        found.iter().any(|&(pid, _)| pid == own),
        "proc_listallpids and proc_pidinfo do not list this process"
    );
    found
}

/// The command name of `pid`, or None when it is gone.
pub fn process_name(pid: u32) -> Option<String> {
    short_info(pid).map(|info| text(&info.pbsi_comm))
}

/// The program file `pid` runs.
pub fn executable(pid: u32) -> io::Result<PathBuf> {
    let size = u32::try_from(libc::PROC_PIDPATHINFO_MAXSIZE).expect("a positive size");
    let mut path = vec![0_u8; usize::try_from(size).expect("a size")];
    // SAFETY: `path` has room for `size` bytes.
    let length = unsafe { libc::proc_pidpath(native(pid), path.as_mut_ptr().cast(), size) };
    if length <= 0 {
        let err = io::Error::last_os_error();
        return Err(io::Error::new(
            err.kind(),
            format!("proc_pidpath of process {pid}: {err}"),
        ));
    }
    path.truncate(usize::try_from(length).expect("a positive length"));
    Ok(PathBuf::from(OsStr::from_bytes(&path)))
}

/// Whether the child `pid` has ended, without reaping it.
fn has_ended(pid: u32) -> io::Result<bool> {
    loop {
        // SAFETY: An all-zero `siginfo_t` is a valid value. The call leaves it that way when no
        // child has ended.
        let mut info: libc::siginfo_t = unsafe { zeroed() };
        let options = libc::WEXITED | libc::WNOHANG | libc::WNOWAIT;
        // SAFETY: `waitid` writes one `siginfo_t` through a pointer to a local.
        if unsafe { libc::waitid(libc::P_PID, pid, &mut info, options) } == 0 {
            return Ok(info.si_pid != 0);
        }
        let err = io::Error::last_os_error();
        if err.kind() != io::ErrorKind::Interrupted {
            return Err(err);
        }
    }
}

/// A child process. Its pid names it until [`reap`](Self::reap) collects it, after which the
/// handle and its clones send nothing to that pid.
pub struct ProcessHandle {
    pid: u32,
    /// Held while the pid is used or freed, so that no signal can follow the reap.
    reaped: Arc<Mutex<bool>>,
}

impl ProcessHandle {
    /// Watches `pid`, a child that has not been reaped.
    pub fn open(pid: u32) -> io::Result<Self> {
        has_ended(pid)?;
        Ok(Self {
            pid,
            reaped: Arc::new(Mutex::new(false)),
        })
    }

    pub fn try_clone(&self) -> io::Result<Self> {
        Ok(Self {
            pid: self.pid,
            reaped: Arc::clone(&self.reaped),
        })
    }

    fn reaped(&self) -> MutexGuard<'_, bool> {
        self.reaped.lock().expect("no holder of the pid panics")
    }

    /// Sends `signal`. A signal to a process that has been reaped is dropped.
    pub fn signal(&self, signal: libc::c_int) {
        let reaped = self.reaped();
        if *reaped {
            return;
        }
        // SAFETY: `kill` takes both arguments by value. The child is not reaped while the lock is
        // held, so the pid is its own.
        let sent = unsafe { libc::kill(native(self.pid), signal) };
        let err = io::Error::last_os_error();
        drop(reaped);
        if sent != 0 {
            assert_eq!(
                err.raw_os_error(),
                Some(libc::ESRCH),
                "signal a test program: {err}"
            );
        }
    }

    /// Waits up to `timeout` for the process to exit, and returns whether it has.
    pub fn exited_within(&self, timeout: Duration) -> bool {
        let deadline = Instant::now() + timeout;
        loop {
            let reaped = self.reaped();
            let ended = *reaped || has_ended(self.pid).expect("waitid on a test program");
            drop(reaped);
            if ended {
                return true;
            }
            if Instant::now() >= deadline {
                return false;
            }
            std::thread::sleep(EXIT_POLL);
        }
    }

    /// Collects the status of `child`, the process this handle watches. It waits under the lock,
    /// so the child must have been killed or have ended.
    pub fn reap(&self, child: &mut Child) -> io::Result<ExitStatus> {
        assert_eq!(child.id(), self.pid, "the handle watches this child");
        let mut reaped = self.reaped();
        let status = child.wait()?;
        *reaped = true;
        Ok(status)
    }
}

/// How long an ended leader may take to show as a zombie.
const ZOMBIE_WAIT: Duration = Duration::from_secs(1);

/// Sends SIGKILL to the group that `leader`, an unreaped child, leads.
///
/// `killpg` passes over zombies here and fails when it finds nothing else, as it does once the
/// program has ended and left nothing running.
pub fn kill_group(leader: &Child) -> io::Result<()> {
    // SAFETY: killpg takes both arguments by value.
    if unsafe { libc::killpg(native(leader.id()), libc::SIGKILL) } == 0 {
        return Ok(());
    }
    let err = io::Error::last_os_error();
    if matches!(err.raw_os_error(), Some(libc::ESRCH | libc::EPERM)) {
        let deadline = Instant::now() + ZOMBIE_WAIT;
        while Instant::now() < deadline {
            if has_ended(leader.id())? {
                return Ok(());
            }
            std::thread::sleep(EXIT_POLL);
        }
    }
    Err(io::Error::new(err.kind(), format!("killpg: {err}")))
}

/// Has the program `cmd` starts end when this process does. The program leads a process group of
/// its own, which a watcher in that group ends.
pub fn end_with_starting_thread(cmd: &mut Command) {
    watch(cmd, None);
}

/// The launcher sets no address-space limit, because macOS refuses one below what a process
/// already maps.
pub fn address_space_limit(_mib: u64) -> Option<u64> {
    None
}

/// Adds the watcher to a launch: it ends the program when this process ends, and when the
/// program's footprint passes `bound_mib`, whether or not this process is running then.
pub fn supervise_launch(cmd: &mut Command, bound_mib: Option<u64>) {
    watch(
        cmd,
        bound_mib.map(|mib| mib * BYTES_PER_KIB * BYTES_PER_KIB),
    );
}

fn watch(cmd: &mut Command, bound: Option<u64>) {
    cmd.process_group(0);
    let test = native(std::process::id());
    // SAFETY: The closure and the processes it forks make system calls only. They allocate no
    // memory and take no lock.
    unsafe { cmd.pre_exec(move || start_watcher(test, bound)) };
}

/// Runs between fork and exec. The watcher is forked twice, so that the program has no child it
/// did not start.
fn start_watcher(test: libc::pid_t, bound: Option<u64>) -> io::Result<()> {
    let errno = || io::Error::from_raw_os_error(last_errno());
    // SAFETY: These calls take no memory.
    let program = unsafe { libc::getpid() };
    // SAFETY: As above.
    if unsafe { libc::getpgrp() } != program {
        report(b"the program does not lead its process group");
        return Err(io::Error::from_raw_os_error(libc::EPERM));
    }
    let mut ready = [0; 2];
    // SAFETY: `ready` has room for the two descriptors.
    if unsafe { libc::pipe(ready.as_mut_ptr()) } != 0 {
        report(b"pipe failed");
        return Err(errno());
    }
    // SAFETY: The child makes system calls only.
    let middle = unsafe { libc::fork() };
    if middle == -1 {
        report(b"fork failed");
        return Err(errno());
    }
    if middle == 0 {
        // SAFETY: As above.
        match unsafe { libc::fork() } {
            0 => watcher(test, program, bound, ready[1]),
            // SAFETY: `_exit` is async-signal-safe.
            -1 => unsafe { libc::_exit(1) },
            // SAFETY: As above.
            _ => unsafe { libc::_exit(0) },
        }
    }
    // SAFETY: The descriptor is this process's own.
    unsafe { libc::close(ready[1]) };
    let mut status = 0;
    // SAFETY: `status` is a live local.
    while unsafe { libc::waitpid(middle, &mut status, 0) } == -1 {
        if last_errno() != libc::EINTR {
            report(b"waitpid for the watcher failed");
            return Err(errno());
        }
    }
    let mut byte = 0_u8;
    let read = loop {
        // SAFETY: `byte` has room for one byte.
        let read = unsafe { libc::read(ready[0], (&raw mut byte).cast(), 1) };
        if read != -1 || last_errno() != libc::EINTR {
            break read;
        }
    };
    // SAFETY: The descriptor is this process's own.
    unsafe { libc::close(ready[0]) };
    if read != 1 {
        report(b"no watcher started");
        return Err(io::Error::from_raw_os_error(libc::ECHILD));
    }
    // A test that ended before the watcher registered may have left its pid to another process.
    // SAFETY: `getppid` takes no memory.
    if unsafe { libc::getppid() } != test {
        // SAFETY: `_exit` is async-signal-safe.
        unsafe { libc::_exit(1) };
    }
    Ok(())
}

/// Writes a line to standard error with `write` alone.
fn report(what: &[u8]) {
    for part in [b"tests/platform watcher: ".as_slice(), what, b"\n"] {
        // SAFETY: `part` is live for its length.
        unsafe { libc::write(libc::STDERR_FILENO, part.as_ptr().cast(), part.len()) };
    }
}

/// Ends every process in this one's group, itself included. The group is the program's, and its id
/// cannot name another group while this process belongs to it.
fn end_group() -> ! {
    // SAFETY: A pid of 0 names the caller's own process group.
    unsafe { libc::kill(0, libc::SIGKILL) };
    // SAFETY: `_exit` is async-signal-safe.
    unsafe { libc::_exit(1) }
}

/// Reports what failed and ends the program, which cannot be left running unwatched.
fn give_up(what: &[u8]) -> ! {
    report(what);
    end_group()
}

/// Closes every descriptor but `keep`. A copy of another test's pipe would keep that test from
/// ever reading to its end. Standard error stays when it is a file, for [`give_up`].
fn close_descriptors(keep: [libc::c_int; 2]) {
    // SAFETY: An all-zero `stat` is a valid value, and `fstat` writes one.
    let mut stat: libc::stat = unsafe { zeroed() };
    // SAFETY: As above.
    let file = unsafe { libc::fstat(libc::STDERR_FILENO, &mut stat) } == 0
        && stat.st_mode & libc::S_IFMT == libc::S_IFREG;
    let keeps = |fd| keep.contains(&fd) || (file && fd == libc::STDERR_FILENO);
    // SAFETY: The record holds only integers.
    let mut open: [libc::proc_fdinfo; 256] = unsafe { zeroed() };
    loop {
        // SAFETY: `open` has room for the size passed.
        let read = unsafe {
            libc::proc_pidinfo(
                libc::getpid(),
                libc::PROC_PIDLISTFDS,
                0,
                open.as_mut_ptr().cast(),
                libc::c_int::try_from(size_of_val(&open)).unwrap_or(0),
            )
        };
        if read <= 0 {
            give_up(b"proc_pidinfo(PROC_PIDLISTFDS) failed");
        }
        let count = usize::try_from(read).unwrap_or(0) / size_of::<libc::proc_fdinfo>();
        let mut closed = false;
        for entry in open.iter().take(count) {
            if !keeps(entry.proc_fd) {
                // SAFETY: Nothing in this process uses the descriptor.
                closed |= unsafe { libc::close(entry.proc_fd) } == 0;
            }
        }
        if !closed {
            return;
        }
    }
}

/// A `kevent` change that reports the `events` of `pid`.
fn events_of(pid: libc::pid_t, events: u32) -> libc::kevent {
    // SAFETY: An all-zero `kevent` is a valid value.
    let mut change: libc::kevent = unsafe { zeroed() };
    change.ident = usize::try_from(pid).unwrap_or(0);
    change.filter = libc::EVFILT_PROC;
    change.flags = libc::EV_ADD;
    change.fflags = events;
    change
}

/// The watcher: waits for the test or the program to end, and reads the program's footprint
/// while it has a bound to hold. The bound starts at the program's exec, since until then the
/// program is a copy of the test process.
fn watcher(test: libc::pid_t, program: libc::pid_t, bound: Option<u64>, ready: libc::c_int) -> ! {
    // Nothing but SIGKILL ends the watcher, so a test that signals the group leaves it running.
    // SAFETY: `sigfillset` initializes the set that `sigprocmask` reads.
    unsafe {
        let mut all: libc::sigset_t = zeroed();
        libc::sigfillset(&mut all);
        libc::sigprocmask(libc::SIG_SETMASK, &all, ptr::null_mut());
    }
    // SAFETY: `kqueue` takes no argument.
    let queue = unsafe { libc::kqueue() };
    if queue == -1 {
        give_up(b"kqueue failed");
    }
    for (pid, events, what) in [
        (
            test,
            libc::NOTE_EXIT,
            b"kevent could not watch the test process".as_slice(),
        ),
        (
            program,
            libc::NOTE_EXIT | libc::NOTE_EXEC,
            b"kevent could not watch the program",
        ),
    ] {
        let change = events_of(pid, events);
        // SAFETY: One change is read and no event is written.
        if unsafe { libc::kevent(queue, &change, 1, ptr::null_mut(), 0, ptr::null()) } == -1 {
            // A test that is already gone is no failure to report.
            if pid == test && last_errno() == libc::ESRCH {
                end_group();
            }
            give_up(what);
        }
    }
    close_descriptors([queue, ready]);
    // SAFETY: One byte is read from a live array, and the descriptor is this process's own.
    unsafe {
        if libc::write(ready, b"+".as_ptr().cast(), 1) != 1 {
            give_up(b"write to the program failed");
        }
        libc::close(ready);
    }
    let pause = libc::timespec {
        tv_sec: 0,
        tv_nsec: WATCH_NANOS,
    };
    let timeout = if bound.is_some() {
        &raw const pause
    } else {
        ptr::null()
    };
    let mut running = false;
    loop {
        // SAFETY: An all-zero `kevent` is a valid value.
        let mut event: libc::kevent = unsafe { zeroed() };
        // SAFETY: There is room for the one event asked for.
        let got = unsafe { libc::kevent(queue, ptr::null(), 0, &mut event, 1, timeout) };
        if got == -1 && last_errno() != libc::EINTR {
            give_up(b"kevent failed");
        }
        if got == 1 {
            let (ident, events) = (event.ident, event.fflags);
            if usize::try_from(test) == Ok(ident) {
                end_group();
            }
            if events & libc::NOTE_EXIT != 0 {
                // SAFETY: `_exit` is async-signal-safe.
                unsafe { libc::_exit(0) };
            }
            running = true;
        }
        let Some(bound) = bound.filter(|_| running) else {
            continue;
        };
        // SAFETY: The record holds only integers.
        let mut usage: libc::rusage_info_v4 = unsafe { zeroed() };
        // SAFETY: The flavor names the record passed.
        let read = unsafe {
            libc::proc_pid_rusage(
                program,
                libc::RUSAGE_INFO_V4,
                (&raw mut usage).cast::<libc::rusage_info_t>(),
            )
        };
        if read != 0 {
            // A program that is gone is reported by the queue on the next turn.
            if last_errno() != libc::ESRCH {
                give_up(b"proc_pid_rusage failed");
            }
        } else if usage.ri_phys_footprint > bound {
            report(b"the program passed its memory bound");
            end_group();
        }
    }
}

/// macOS cannot be asked how much a pipe holds.
pub fn pipe_capacity(_fd: BorrowedFd<'_>) -> usize {
    panic!("tests/platform has no macos form of `pipe_capacity`")
}

/// macOS has no `SOCK_SEQPACKET` in the Unix domain.
pub fn seqpacket_pair() -> (OwnedFd, OwnedFd) {
    panic!("tests/platform has no macos form of `seqpacket_pair`")
}

fn c_string(bytes: &[u8]) -> CString {
    CString::new(bytes).expect("no NUL inside")
}

/// Sets the extended attribute `name` on the file `path` leads to.
pub fn set_attribute(path: &Path, name: &str, value: &[u8]) -> io::Result<()> {
    let path = c_string(path.as_os_str().as_bytes());
    let name = c_string(name.as_bytes());
    // SAFETY: Both strings are NUL-terminated and `value` is live for its length.
    let rc = unsafe {
        libc::setxattr(
            path.as_ptr(),
            name.as_ptr(),
            value.as_ptr().cast(),
            value.len(),
            0,
            0,
        )
    };
    if rc == 0 {
        Ok(())
    } else {
        Err(io::Error::last_os_error())
    }
}

/// Whether `path` itself, a link not followed, has the extended attribute `name`.
pub fn has_attribute(path: &Path, name: &str) -> bool {
    let c_path = c_string(path.as_os_str().as_bytes());
    let c_name = c_string(name.as_bytes());
    // SAFETY: Both strings are NUL-terminated, and a size of 0 writes nothing.
    let size = unsafe {
        libc::getxattr(
            c_path.as_ptr(),
            c_name.as_ptr(),
            ptr::null_mut(),
            0,
            0,
            libc::XATTR_NOFOLLOW,
        )
    };
    if size >= 0 {
        return true;
    }
    let err = io::Error::last_os_error();
    assert_eq!(
        err.raw_os_error(),
        Some(libc::ENOATTR),
        "getxattr of {}: {err}",
        path.display()
    );
    false
}

/// Trimming the heap only saves memory, so there is nothing to port.
pub fn release_unused_heap() {}

#[cfg(test)]
mod tests {
    use std::{
        os::unix::process::ExitStatusExt,
        process::{Command, Stdio},
        time::Duration,
    };

    use super::{ProcessHandle, supervise_launch};

    #[test]
    fn a_program_over_its_bound_is_ended_without_the_supervisor() {
        let mut command = Command::new("dd");
        command
            .args(["if=/dev/zero", "of=/dev/null", "bs=256m", "count=100000"])
            .stderr(Stdio::null());
        supervise_launch(&mut command, Some(64));
        let mut child = command.spawn().expect("start dd under a watcher");
        let handle = ProcessHandle::open(child.id()).expect("watch dd");
        let ended = handle.exited_within(Duration::from_secs(10));
        handle.signal(libc::SIGKILL);
        let status = handle.reap(&mut child).expect("reap dd");
        assert!(
            ended,
            "the watcher left a program of 256 MiB running past a bound of 64 MiB"
        );
        assert_eq!(status.signal(), Some(libc::SIGKILL), "{status}");
    }
}

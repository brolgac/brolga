//! The reads, writes, opens and closes of a program with threads ([`crate::task_entries`]).
//!
//! A read or write is first made so that it cannot wait, where the system allows that, and
//! otherwise only once `poll` calls the descriptor ready. When it would wait, a helper thread
//! makes the blocking call and the task parks. No descriptor's flags change, and none is watched
//! by the poller: a helper's call works on whatever the descriptor is.
//!
//! What `poll` says can be out of date by the time of the plain call that follows it: another
//! process may take the bytes first, or a terminal may have less room than it said. The call
//! then waits on the thread that runs Java, and every task waits with it.
//!
//! In a callback from C, which keeps the thread, and where the system refuses a helper, the call
//! waits as it does in a program with no threads.
//!
//! No program that calls these can register a shutdown hook or delete a file as it ends, so no
//! signal is ever deferred here: one ends the process.

#[cfg(not(windows))]
pub use unix::*;
#[cfg(windows)]
pub use windows::*;

/// No read or write waits on a helper thread here, so each entry is its base under a second name.
/// Compiled code links by that name, which an alias in a `use` does not give.
#[cfg(windows)]
mod windows {
    use crate::{fs, gc::JrtObjectHeader, stdio};

    macro_rules! forward {
        ($($name:ident = $module:ident::$base:ident($($parameter:ident: $type:ty),*);)*) => {
            $(
                /// # Safety
                /// As for the base entry.
                #[unsafe(no_mangle)]
                pub unsafe extern "C" fn $name($($parameter: $type),*) -> i32 {
                    // SAFETY: The caller's.
                    unsafe { $module::$base($($parameter),*) }
                }
            )*
        };
    }

    forward! {
        jrt_fd_read_tasks = stdio::jrt_fd_read(fd: i32, bytes: *mut JrtObjectHeader, off: i32, len: i32);
        jrt_fd_write_tasks = stdio::jrt_fd_write(fd: i32, bytes: *const JrtObjectHeader, off: i32, len: i32);
        jrt_fs_read_tasks = fs::jrt_fs_read(fd: i32, buf: *mut JrtObjectHeader, off: i32, len: i32);
        jrt_fs_write_tasks = fs::jrt_fs_write(fd: i32, buf: *const JrtObjectHeader, off: i32, len: i32);
        jrt_fs_open_tasks = fs::jrt_fs_open(path: *const JrtObjectHeader, flags: i32);
    }

    #[unsafe(no_mangle)]
    pub extern "C" fn jrt_fs_close_tasks(fd: i32) -> i32 {
        fs::jrt_fs_close(fd)
    }

    pub(crate) fn reset() {}
}

#[cfg(not(windows))]
mod unix {
    use std::{
        mem,
        sync::{
            Arc, Mutex,
            atomic::{AtomicU8, Ordering},
        },
    };

    // The throw guard names each write's base entry, and only a build with debug checks looks.
    use crate::{
        fs,
        gc::{self, ARRAY_PAYLOAD_OFFSET, JrtObjectHeader},
        platform::{last_errno, translate_errno},
        poller::{Job, Work, paths},
        shutdown::{self, TransferStep},
        stdio, tasks, waits,
    };
    #[cfg_attr(
        not(debug_assertions),
        allow(unused_imports, reason = "only the throw guard's check reads them")
    )]
    use crate::{fs::jrt_fs_write, stdio::jrt_fd_write};

    /// How a descriptor's reads and writes are kept from waiting.
    #[derive(Clone, Copy, PartialEq, Eq, Debug)]
    #[repr(u8)]
    enum Kind {
        /// A file, a block device or `/dev/null`, which never waits.
        Plain = 1,
        /// A socket, whose calls can each be asked not to wait.
        Socket = 2,
        /// A pipe, to be asked with `RWF_NOWAIT`.
        #[cfg_attr(
            any(not(target_os = "linux"), macos_waits),
            allow(dead_code, reason = "only Linux can ask a pipe")
        )]
        Pipe = 3,
        /// Anything else, such as a FIFO or a terminal, which `poll` is asked about.
        Polled = 4,
    }

    /// What is known of the low descriptor numbers, as a [`Kind`] or 0. A number that C code
    /// points at something else keeps its kind, and then a call on it can wait as it does in a
    /// program with no threads. A higher number is asked about at each call.
    static KINDS: [AtomicU8; 1024] = [const { AtomicU8::new(0) }; 1024];

    /// Forgets the descriptors of a finished program.
    pub(crate) fn reset() {
        for kind in &KINDS {
            kind.store(0, Ordering::Relaxed);
        }
    }

    fn known(fd: i32) -> Option<&'static AtomicU8> {
        usize::try_from(fd).ok().and_then(|fd| KINDS.get(fd))
    }

    fn set_kind(fd: i32, kind: u8) {
        if let Some(slot) = known(fd) {
            slot.store(kind, Ordering::Relaxed);
        }
    }

    fn kind(fd: i32) -> Kind {
        match known(fd).map_or(0, |slot| slot.load(Ordering::Relaxed)) {
            1 => Kind::Plain,
            2 => Kind::Socket,
            3 => Kind::Pipe,
            4 => Kind::Polled,
            _ => look(fd),
        }
    }

    #[cold]
    fn look(fd: i32) -> Kind {
        // SAFETY: A zeroed `stat` is valid, and `fstat` writes only into it.
        let mut stat: libc::stat = unsafe { mem::zeroed() };
        // SAFETY: As above.
        if unsafe { libc::fstat(fd, &mut stat) } != 0 {
            // The plain call reports what is wrong.
            return Kind::Plain;
        }
        let kind = match stat.st_mode & libc::S_IFMT {
            libc::S_IFREG | libc::S_IFBLK | libc::S_IFDIR => Kind::Plain,
            libc::S_IFSOCK => Kind::Socket,
            #[cfg(all(target_os = "linux", not(macos_waits)))]
            libc::S_IFIFO => Kind::Pipe,
            libc::S_IFCHR if is_null_device(stat.st_rdev) => Kind::Plain,
            _ => Kind::Polled,
        };
        set_kind(fd, kind as u8);
        kind
    }

    fn is_null_device(device: libc::dev_t) -> bool {
        // SAFETY: A zeroed `stat` is valid, the path is a C string, and `stat` writes only into
        // the struct.
        unsafe {
            let mut null: libc::stat = mem::zeroed();
            libc::stat(c"/dev/null".as_ptr(), &mut null) == 0 && null.st_rdev == device
        }
    }

    /// A transfer that a close of its descriptor waits for, so that the number is not given to
    /// another open while a task waits on it.
    struct InUse(i32);

    impl InUse {
        fn begin(fd: i32) -> Self {
            tasks::count_transfer(TransferStep::Begin(fd));
            Self(fd)
        }
    }

    impl Drop for InUse {
        fn drop(&mut self) {
            if tasks::count_transfer(TransferStep::End(self.0)) {
                set_kind(self.0, 0);
                shutdown::close_now(self.0);
            }
        }
    }

    /// Whether `events` can be had from `fd` now, or it has an error the call will report.
    fn ready(fd: i32, events: libc::c_short) -> bool {
        shutdown::ready_now(&mut waits::Source {
            fd,
            events,
            revents: 0,
        })
    }

    /// The result of a system call, with its error number.
    fn result(n: isize) -> Result<usize, i32> {
        usize::try_from(n).map_err(|_| last_errno())
    }

    /// `read(2)`, which may wait.
    ///
    /// # Safety
    /// `data` must point to `len` writable bytes.
    unsafe fn read_plain(fd: i32, data: *mut u8, len: usize) -> Result<usize, i32> {
        // SAFETY: The caller's range.
        result(unsafe { libc::read(fd, data.cast(), len) })
    }

    /// Reads without waiting, or gives `None` when there is nothing to read yet.
    ///
    /// # Safety
    /// As for [`read_plain`].
    unsafe fn read_now(fd: i32, data: *mut u8, len: usize) -> Option<Result<usize, i32>> {
        let n = match kind(fd) {
            // SAFETY: The caller's range.
            Kind::Plain => return Some(unsafe { read_plain(fd, data, len) }),
            // SAFETY: The caller's range.
            Kind::Socket => match unsafe { libc::recv(fd, data.cast(), len, libc::MSG_DONTWAIT) } {
                n if n < 0 && no_longer_a_socket(fd) => {
                    // SAFETY: The caller's range.
                    return unsafe { read_now(fd, data, len) };
                }
                n => result(n),
            },
            #[cfg(all(target_os = "linux", not(macos_waits)))]
            Kind::Pipe => {
                let part = libc::iovec {
                    iov_base: data.cast(),
                    iov_len: len,
                };
                // SAFETY: One `iovec` over the caller's range. The offset -1 reads at the
                // current position.
                let n = result(unsafe { libc::preadv2(fd, &part, 1, -1, libc::RWF_NOWAIT) });
                if matches!(
                    n,
                    Err(libc::EOPNOTSUPP | libc::EINVAL | libc::ENOSYS | libc::EPERM)
                ) {
                    // A FIFO with a name refuses the flag, and so may a sandbox.
                    set_kind(fd, Kind::Polled as u8);
                    // SAFETY: The caller's range.
                    return unsafe { read_polled(fd, data, len) };
                }
                n
            }
            // SAFETY: The caller's range.
            _ => return unsafe { read_polled(fd, data, len) },
        };
        (n != Err(libc::EAGAIN)).then_some(n)
    }

    /// [`read_now`] for a descriptor that only `poll` can be asked about.
    ///
    /// # Safety
    /// As for [`read_plain`].
    unsafe fn read_polled(fd: i32, data: *mut u8, len: usize) -> Option<Result<usize, i32>> {
        // SAFETY: The caller's range.
        ready(fd, libc::POLLIN).then(|| unsafe { read_plain(fd, data, len) })
    }

    /// Whether the call that just failed found something else where a socket was, as after a
    /// `dup2` in C code. The number's kind is then asked again.
    fn no_longer_a_socket(fd: i32) -> bool {
        let gone = last_errno() == libc::ENOTSOCK;
        if gone {
            set_kind(fd, 0);
        }
        gone
    }

    /// Makes `call` on a helper thread while the other tasks run, with `root` kept alive. Gives
    /// `None` when no helper can be had, and then `call` has not run.
    fn on_helper<T: Send + 'static>(
        root: *mut JrtObjectHeader,
        call: impl FnOnce() -> T + Send + 'static,
    ) -> Option<T> {
        let slot = Arc::new(Mutex::new(None));
        let answer = Arc::clone(&slot);
        let job = Job::Run(Work(Box::new(move || {
            let value = keeping_job_control(call);
            *answer.lock().expect("a helper does not panic") = Some(value);
        })));
        let handed = gc::with_gc_roots([root], |_| paths::run_on_helper(job));
        handed.ok()?;
        slot.lock().expect("a helper does not panic").take()
    }

    /// Runs `call` on a helper with the two job control signals unblocked. A helper blocks every
    /// signal, and a background process that blocks `SIGTTIN` gets `EIO` from a read of its
    /// terminal (read(2)) where it should stop.
    fn keeping_job_control<T>(call: impl FnOnce() -> T) -> T {
        let mut set = shutdown::empty_set();
        let mut before = shutdown::empty_set();
        // SAFETY: Both sets are live and initialized.
        unsafe {
            libc::sigaddset(&mut set, libc::SIGTTIN);
            libc::sigaddset(&mut set, libc::SIGTTOU);
            libc::pthread_sigmask(libc::SIG_UNBLOCK, &set, &mut before);
        }
        let value = call();
        // SAFETY: `before` is the mask `pthread_sigmask` filled.
        unsafe { libc::pthread_sigmask(libc::SIG_SETMASK, &before, std::ptr::null_mut()) };
        value
    }

    /// Reads up to `len > 0` bytes into the range of `array` at `data`, letting the other tasks
    /// run while there is nothing to read.
    ///
    /// # Safety
    /// `data` must point to `len` writable bytes of `array`.
    unsafe fn read(
        fd: i32,
        array: *mut JrtObjectHeader,
        data: *mut u8,
        len: usize,
    ) -> Result<usize, i32> {
        loop {
            // SAFETY: The caller's range.
            let got = match unsafe { read_now(fd, data, len) } {
                Some(got) => got,
                // The one attempt fails on a descriptor that does not block.
                // SAFETY: The caller's range.
                None if tasks::does_not_block(fd) => unsafe { read_plain(fd, data, len) },
                None => {
                    let _waiting = InUse::begin(fd);
                    // SAFETY: The caller's range.
                    unsafe { read_on_helper(fd, array, data, len) }
                }
            };
            if got != Err(libc::EINTR) {
                return got;
            }
        }
    }

    /// Reads on a helper, into memory of its own, so that the array changes only once the task
    /// runs again.
    ///
    /// # Safety
    /// As for [`read`].
    unsafe fn read_on_helper(
        fd: i32,
        array: *mut JrtObjectHeader,
        data: *mut u8,
        len: usize,
    ) -> Result<usize, i32> {
        let mut buffer: Vec<u8> = Vec::new();
        let got = buffer.try_reserve_exact(len).ok().and_then(|()| {
            on_helper(array, move || {
                loop {
                    // SAFETY: The buffer has room for `len` bytes.
                    match unsafe { read_plain(fd, buffer.as_mut_ptr(), len) } {
                        Ok(n) => {
                            // SAFETY: `read` filled the first `n <= len` bytes.
                            unsafe { buffer.set_len(n) };
                            return Ok(buffer);
                        }
                        Err(libc::EINTR) => {}
                        Err(error) => return Err(error),
                    }
                }
            })
        });
        match got {
            Some(Ok(bytes)) => {
                // SAFETY: `bytes` holds at most `len` bytes, and the array is still alive.
                unsafe { std::ptr::copy_nonoverlapping(bytes.as_ptr(), data, bytes.len()) };
                Ok(bytes.len())
            }
            Some(Err(error)) => Err(error),
            // With no helper the program waits.
            None => {
                // SAFETY: The caller's range.
                unsafe { read_plain(fd, data, len) }
            }
        }
    }

    /// Writes what `write(2)` takes of `bytes`, which may wait.
    fn write_plain(fd: i32, bytes: &[u8]) -> Result<usize, i32> {
        // SAFETY: The call reads only `bytes`.
        result(unsafe { libc::write(fd, bytes.as_ptr().cast(), bytes.len()) })
    }

    /// Writes all of `bytes`, waiting on the thread that asks.
    fn write_all_plain(fd: i32, mut bytes: &[u8]) -> Result<(), i32> {
        while !bytes.is_empty() {
            match write_plain(fd, bytes) {
                Ok(n) => bytes = &bytes[n..],
                Err(libc::EINTR) => {}
                Err(error) => return Err(error),
            }
        }
        Ok(())
    }

    /// Writes some of `bytes` without waiting, or gives `None` when there is no room.
    fn write_now(fd: i32, bytes: &[u8]) -> Option<Result<usize, i32>> {
        let n = match kind(fd) {
            Kind::Plain => return Some(write_plain(fd, bytes)),
            // The whole range is offered, so that a datagram stays in one piece.
            // SAFETY: The call reads only `bytes`.
            Kind::Socket => match unsafe {
                libc::send(fd, bytes.as_ptr().cast(), bytes.len(), libc::MSG_DONTWAIT)
            } {
                n if n < 0 && no_longer_a_socket(fd) => return write_now(fd, bytes),
                n => result(n),
            },
            #[cfg(all(target_os = "linux", not(macos_waits)))]
            Kind::Pipe => {
                let part = libc::iovec {
                    iov_base: bytes.as_ptr().cast_mut().cast(),
                    iov_len: bytes.len(),
                };
                // SAFETY: One `iovec` over `bytes`, which the call only reads.
                let n = result(unsafe { waits::write_nowait(fd, &part) });
                if matches!(
                    n,
                    Err(libc::EOPNOTSUPP | libc::EINVAL | libc::ENOSYS | libc::EPERM)
                ) {
                    set_kind(fd, Kind::Polled as u8);
                    return write_polled(fd, bytes);
                }
                n
            }
            _ => return write_polled(fd, bytes),
        };
        (n != Err(libc::EAGAIN)).then_some(n)
    }

    /// [`write_now`] for a descriptor that only `poll` can be asked about.
    fn write_polled(fd: i32, bytes: &[u8]) -> Option<Result<usize, i32>> {
        // A pipe or terminal that is ready has room for this much, mostly.
        let piece = &bytes[..bytes.len().min(libc::PIPE_BUF)];
        ready(fd, libc::POLLOUT).then(|| write_plain(fd, piece))
    }

    /// Writes all `len` bytes at `data`, letting the other tasks run while there is no room.
    /// What is left when it first has to wait is copied, so another task's change to the array
    /// does not reach it. `OutOfMemoryError` can be pending.
    ///
    /// # Safety
    /// `data` must point to `len` readable bytes.
    unsafe fn write(fd: i32, data: *const u8, len: usize) -> Result<(), i32> {
        // SAFETY: The caller's range, which nothing changes before the first switch.
        let mut rest = unsafe { std::slice::from_raw_parts(data, len) };
        while !rest.is_empty() {
            match write_now(fd, rest) {
                Some(Ok(n)) => rest = &rest[n..],
                Some(Err(libc::EINTR)) => {}
                Some(Err(error)) => return Err(error),
                // The one attempt fails on a descriptor that does not block.
                None if tasks::does_not_block(fd) => return write_all_plain(fd, rest),
                None => return write_on_helper(fd, rest),
            }
        }
        Ok(())
    }

    fn write_on_helper(fd: i32, rest: &[u8]) -> Result<(), i32> {
        let mut copy = Vec::new();
        if copy.try_reserve_exact(rest.len()).is_err() {
            gc::throw_out_of_memory();
            return Err(libc::ENOMEM);
        }
        copy.extend_from_slice(rest);
        let copy = Arc::new(copy);
        let theirs = Arc::clone(&copy);
        let _waiting = InUse::begin(fd);
        let wrote = on_helper(std::ptr::null_mut(), move || write_all_plain(fd, &theirs));
        // With no helper the program waits.
        wrote.unwrap_or_else(|| write_all_plain(fd, &copy))
    }

    /// The address of element `off` of `array`.
    ///
    /// # Safety
    /// `array` must be a live `byte[]` and `off` a non-negative index within it.
    unsafe fn element(array: *const JrtObjectHeader, off: i32) -> *mut u8 {
        let off = usize::try_from(off).expect("the caller checked the range");
        // SAFETY: The caller's.
        unsafe { (array as *mut u8).add(ARRAY_PAYLOAD_OFFSET + off) }
    }

    fn length(len: i32) -> usize {
        usize::try_from(len).expect("the caller checked the range")
    }

    fn count(n: usize) -> i32 {
        i32::try_from(n).expect("no more than was asked for")
    }

    /// [`stdio::jrt_fd_read`] in a program with threads.
    ///
    /// # Safety
    /// As for [`stdio::jrt_fd_read`].
    #[unsafe(no_mangle)]
    pub unsafe extern "C" fn jrt_fd_read_tasks(
        fd: i32,
        bytes: *mut JrtObjectHeader,
        off: i32,
        len: i32,
    ) -> i32 {
        if len == 0 || gc::in_callback() {
            // SAFETY: The caller's.
            return unsafe { stdio::jrt_fd_read(fd, bytes, off, len) };
        }
        // SAFETY: The caller checked the range.
        match unsafe { read(fd, bytes, element(bytes, off), length(len)) } {
            Ok(0) => -1,
            Ok(n) => count(n),
            Err(error) => -1 - translate_errno(error),
        }
    }

    /// [`fs::jrt_fs_read`] in a program with threads.
    ///
    /// # Safety
    /// As for [`fs::jrt_fs_read`].
    #[unsafe(no_mangle)]
    pub unsafe extern "C" fn jrt_fs_read_tasks(
        fd: i32,
        buf: *mut JrtObjectHeader,
        off: i32,
        len: i32,
    ) -> i32 {
        if gc::in_callback() {
            // SAFETY: The caller's.
            return unsafe { fs::jrt_fs_read(fd, buf, off, len) };
        }
        // SAFETY: The caller checked the range.
        match unsafe { read(fd, buf, element(buf, off), length(len)) } {
            Ok(n) => count(n),
            Err(error) => -translate_errno(error),
        }
    }

    /// [`stdio::jrt_fd_write`] in a program with threads.
    ///
    /// # Safety
    /// As for [`stdio::jrt_fd_write`].
    #[unsafe(no_mangle)]
    pub unsafe extern "C" fn jrt_fd_write_tasks(
        fd: i32,
        bytes: *const JrtObjectHeader,
        off: i32,
        len: i32,
    ) -> i32 {
        let _entry = crate::throw_guard::enter_runtime_entry!(jrt_fd_write);
        // SAFETY: The caller checked the range.
        let data = unsafe { element(bytes, off) };
        let wrote = if gc::in_callback() {
            // SAFETY: The caller checked the range.
            write_all_plain(fd, unsafe { std::slice::from_raw_parts(data, length(len)) })
        } else {
            // SAFETY: The caller checked the range.
            unsafe { write(fd, data, length(len)) }
        };
        if wrote.is_ok() { 0 } else { -1 }
    }

    /// [`fs::jrt_fs_write`] in a program with threads.
    ///
    /// # Safety
    /// As for [`fs::jrt_fs_write`].
    #[unsafe(no_mangle)]
    pub unsafe extern "C" fn jrt_fs_write_tasks(
        fd: i32,
        buf: *const JrtObjectHeader,
        off: i32,
        len: i32,
    ) -> i32 {
        let _entry = crate::throw_guard::enter_runtime_entry!(jrt_fs_write);
        // SAFETY: The caller checked the range.
        let data = unsafe { element(buf, off) };
        let wrote = if gc::in_callback() {
            // SAFETY: The caller checked the range.
            write_all_plain(fd, unsafe { std::slice::from_raw_parts(data, length(len)) })
        } else {
            // SAFETY: The caller checked the range.
            unsafe { write(fd, data, length(len)) }
        };
        wrote.map_or_else(|error| -translate_errno(error), |()| 0)
    }

    /// [`fs::jrt_fs_open`] in a program with threads. An open that can wait for good, of a FIFO
    /// or a terminal, is made on a helper.
    ///
    /// # Safety
    /// As for [`fs::jrt_fs_open`].
    #[unsafe(no_mangle)]
    pub unsafe extern "C" fn jrt_fs_open_tasks(path: *const JrtObjectHeader, flags: i32) -> i32 {
        // SAFETY: The caller's.
        let here = || unsafe { fs::jrt_fs_open(path, flags) };
        // SAFETY: The caller guarantees a live NUL-terminated array.
        let name = unsafe { fs::c_path(path) };
        let fd = if gc::in_callback() || !shutdown::open_can_wait(name) {
            here()
        } else {
            let name = name.to_owned();
            let os = fs::open_flags(flags);
            let opened = on_helper(path.cast_mut(), move || {
                loop {
                    // SAFETY: `name` is a C string; the mode applies only when the call creates
                    // the file.
                    let fd = unsafe { libc::open(name.as_ptr(), os, 0o666 as libc::c_uint) };
                    if fd >= 0 {
                        return Ok(fd);
                    }
                    let error = last_errno();
                    if error != libc::EINTR {
                        return Err(error);
                    }
                }
            });
            match opened {
                Some(Ok(fd)) => fs::finish_open(fd, flags),
                Some(Err(error)) => -translate_errno(error),
                None => here(),
            }
        };
        // The number may have been another file's.
        set_kind(fd, 0);
        fd
    }

    /// [`fs::jrt_fs_close`] in a program with threads, which waits for the transfers under way.
    #[unsafe(no_mangle)]
    pub extern "C" fn jrt_fs_close_tasks(fd: i32) -> i32 {
        if tasks::count_transfer(TransferStep::Close(fd)) {
            return 0;
        }
        set_kind(fd, 0);
        fs::jrt_fs_close(fd)
    }
}

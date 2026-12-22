//! `ppoll`, `pwritev2` and a POSIX timer for each signal.

use std::{mem, ptr, sync::atomic::Ordering};

use super::Source;
use crate::shutdown::{
    FILES, Hooks, IN_CALL, JRT_PENDING_SIGNAL, WANT, Wait, Wrote, after, begin_if_signalled,
    end_call, errno, file_bit, hook_awaits_turn, pending_signal, refuse_hooked_copy, returned,
    signals_are_deferred, timer_of, wait, wait_for_room_hooked,
};

pub(crate) type TimerSpec = libc::itimerspec;

pub(crate) type TimerId = libc::timer_t;

pub(crate) fn is_timer_code(code: libc::c_int) -> bool {
    code == libc::SI_TIMER
}

#[inline(always)]
pub(crate) fn require_timer_support() {}

/// Waits until a source is ready or has an error, or `limit` passes, and returns what `ppoll`
/// does. `mask` is the thread's signal mask for as long as the call waits (select(2)), and with
/// none the mask stays as it is.
#[inline(always)]
pub(crate) fn wait_masked(
    sources: &mut [Source],
    limit: Option<&libc::timespec>,
    mask: Option<&libc::sigset_t>,
) -> libc::c_int {
    let count = sources.len() as libc::nfds_t;
    let limit = limit.map_or(ptr::null(), ptr::from_ref);
    let mask = mask.map_or(ptr::null(), ptr::from_ref);
    // SAFETY: `count` entries, and a timeout and a mask that are each null or live.
    unsafe { libc::ppoll(sources.as_mut_ptr(), count, limit, mask) }
}

/// Writes `part` at `fd`'s position if that need not wait for a reader, as `pwritev2` does.
///
/// preadv2(2) documents `RWF_NOWAIT` for reads alone. Linux 7.0 honours it for writes to pipes
/// and sockets, and refuses it for files and terminals with `EOPNOTSUPP`.
///
/// # Safety
/// `part` must describe readable bytes.
#[inline(always)]
pub(crate) unsafe fn write_nowait(fd: i32, part: &libc::iovec) -> isize {
    // SAFETY: One `iovec`, the caller's, which the call only reads. The offset -1 writes at the
    // current position.
    unsafe { libc::pwritev2(fd, part, 1, -1, libc::RWF_NOWAIT) }
}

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

/// What came of a write that asked not to block, keeping apart the one write that was made to
/// wait.
enum Offer {
    /// A call that did not wait, or one on a file, which never waits for a reader.
    Done(Wrote),
    /// The descriptor's type is unknown, so the whole range is written at once, however long
    /// that takes. It stays one offer until a call moves a byte or fails with something other
    /// than `EINTR`. `None` means a pending signal kept the call from being made.
    Waited(Option<Wrote>),
    Full,
    Refused,
}

/// One `write(2)` that may wait, which a signal cannot slip past. A pending signal keeps it from
/// being made, which gives `None`. A signal that arrives later arms a timer, and so does a
/// hook that waits for this task during a signal shutdown. The timer ticks until the call ends.
///
/// Nothing here switches tasks or calls Java. As in [`crate::shutdown::call_interruptibly`], a
/// fence orders the flag's store and the signal's load against the handler's.
fn attempt_write(fd: i32, bytes: &[u8]) -> Option<Wrote> {
    let want = hook_awaits_turn();
    WANT.store(want, Ordering::SeqCst);
    IN_CALL.store(true, Ordering::SeqCst);
    std::sync::atomic::fence(Ordering::SeqCst);
    if JRT_PENDING_SIGNAL.load(Ordering::SeqCst) != 0 {
        end_call();
        return None;
    }
    if want != 0 {
        timer_of(want).arm(want);
    }
    // SAFETY: The call reads only `bytes`.
    let n = unsafe { libc::write(fd, bytes.as_ptr().cast(), bytes.len()) };
    let wrote = usize::try_from(n).map_err(|_| errno());
    end_call();
    Some(wrote)
}

/// One attempt that does not wait. Where the descriptor's type is unknown, it is an
/// [`attempt_write`], which may.
fn write_now_hooked(fd: i32, bytes: &[u8]) -> Offer {
    let part = libc::iovec {
        iov_base: bytes.as_ptr().cast_mut().cast(),
        iov_len: bytes.len(),
    };
    // SAFETY: As in `write_now`.
    let n = unsafe { write_nowait(fd, &part) };
    if let Ok(n) = usize::try_from(n) {
        return Offer::Done(Ok(n));
    }
    let error = errno();
    let full = error == libc::EAGAIN;
    let refused = matches!(
        error,
        libc::EOPNOTSUPP | libc::EINVAL | libc::ENOSYS | libc::EPERM
    );
    if !full && !refused {
        return Offer::Done(Err(error));
    }
    // SAFETY: A zeroed `stat` is valid, and `fstat` writes only into it.
    let kind = unsafe {
        let mut stat: libc::stat = mem::zeroed();
        (libc::fstat(fd, &mut stat) == 0).then_some(stat.st_mode & libc::S_IFMT)
    };
    match kind {
        None => Offer::Waited(attempt_write(fd, bytes)),
        Some(libc::S_IFREG | libc::S_IFBLK) => {
            FILES.fetch_or(file_bit(fd), Ordering::Relaxed);
            // SAFETY: The call reads only `bytes`.
            let n = unsafe { libc::write(fd, bytes.as_ptr().cast(), bytes.len()) };
            Offer::Done(usize::try_from(n).map_err(|_| errno()))
        }
        Some(libc::S_IFIFO | libc::S_IFSOCK) if full => Offer::Full,
        Some(_) => Offer::Refused,
    }
}

/// [`crate::shutdown::write`] for a program with a shutdown runner, whose two write entries
/// ([`crate::hook_entries`]) call this in its place. It copies what it shares with that write,
/// because a second caller changes the bytes of programs that have no hook.
///
/// A write that may wait is an [`attempt_write`]. When one is cut short while a hook
/// waits, the hook gets a turn before the rest is written.
///
/// `OutOfMemoryError` can be pending, as for that write.
///
/// # Safety
/// As for [`crate::shutdown::write`].
pub(crate) unsafe fn write_hooked(fd: i32, data: *const u8, len: usize) -> isize {
    if !signals_are_deferred() || FILES.load(Ordering::Relaxed) & file_bit(fd) != 0 {
        // SAFETY: The caller's range.
        return unsafe { libc::write(fd, data.cast(), len) };
    }
    // SAFETY: The caller's range, which no one changes before the copy is made.
    let bytes = unsafe { std::slice::from_raw_parts(data, len) };
    let mut offer = write_now_hooked(fd, bytes);
    loop {
        match offer {
            Offer::Done(wrote) => return returned(wrote),
            // Only a call that was cut short, with a shutdown to begin or a hook to run, leaves
            // this loop.
            Offer::Waited(Some(wrote)) => {
                let unmoved = wrote == Err(libc::EINTR);
                let cut = unmoved || matches!(wrote, Ok(n) if n < len);
                if cut && (pending_signal().is_some() || hook_awaits_turn() != 0) {
                    break;
                }
                if !unmoved {
                    return returned(wrote);
                }
                // The caller would ask for the descriptor's type again, so the retry is here.
                offer = Offer::Waited(attempt_write(fd, bytes));
            }
            Offer::Waited(None) | Offer::Full | Offer::Refused => break,
        }
    }
    // Made before the first switch, so it holds what the array held when the call began.
    let mut copy = Vec::new();
    if copy.try_reserve_exact(len).is_err() {
        if let Offer::Waited(Some(Ok(n))) = offer {
            return returned(Ok(n));
        }
        refuse_hooked_copy();
        return returned(Err(libc::ENOMEM));
    }
    copy.extend_from_slice(bytes);
    write_copy_hooked(fd, copy, offer)
}

/// Waits for a reader and writes what [`write_hooked`] could not at once, from a copy of the
/// bytes.
fn write_copy_hooked(fd: i32, copy: Vec<u8>, mut offer: Offer) -> isize {
    let mut rest = &copy[..];
    let mut waited = false;
    // Set when the hooks have just had a turn, until the next wait for room.
    let mut turned = false;
    loop {
        let whole = matches!(offer, Offer::Waited(None | Some(Err(libc::EINTR))));
        // What was asked of a call, and what came of it, or `None` if none was made.
        let (offered, wrote) = match offer {
            Offer::Done(wrote) => (rest.len(), Some(wrote)),
            Offer::Waited(wrote) => (rest.len(), wrote),
            Offer::Full if waited => (rest.len(), attempt_write(fd, rest)),
            Offer::Full => {
                wait_for_room_hooked(fd, turned);
                turned = false;
                waited = true;
                offer = write_now_hooked(fd, rest);
                continue;
            }
            Offer::Refused => {
                wait_for_room_hooked(fd, turned);
                let part = &rest[..rest.len().min(libc::PIPE_BUF)];
                (part.len(), attempt_write(fd, part))
            }
        };
        match wrote {
            Some(Ok(n)) => rest = after(rest, n),
            None | Some(Err(libc::EINTR)) => {}
            Some(Err(error)) => return returned(Err(error)),
        }
        let cut = !matches!(wrote, Some(Ok(n)) if n == offered);
        if cut {
            begin_if_signalled();
        }
        if rest.is_empty() {
            return returned(Ok(copy.len()));
        }
        turned = cut && hook_awaits_turn() != 0;
        if turned {
            wait(Wait::Hooks(Hooks::Turn));
        }
        waited = false;
        offer = if whole {
            // Nothing moved, so the whole range is still the offer.
            Offer::Waited(attempt_write(fd, rest))
        } else {
            write_now_hooked(fd, rest)
        };
    }
}

#[cfg(test)]
mod tests {
    use libc::c_int;

    use super::*;
    use crate::{
        gc,
        shutdown::{close, hook_program, memory_file, reset, write},
    };

    /// Runs `f` on a new thread whose `pwritev2` fails with `errno` without reaching the kernel's
    /// own checks, as under a sandbox that refuses the call. A seccomp filter lasts as long as
    /// its thread (seccomp(2)). Panics if `f` does not return.
    fn with_pwritev2_failing<R: Send + 'static>(
        errno: i32,
        f: impl FnOnce() -> R + Send + 'static,
    ) -> R {
        with_calls_failing(&[libc::SYS_pwritev2], errno, f)
    }

    /// [`with_pwritev2_failing`] for each system call in `numbers`.
    fn with_calls_failing<R: Send + 'static>(
        numbers: &'static [libc::c_long],
        errno: i32,
        f: impl FnOnce() -> R + Send + 'static,
    ) -> R {
        let (done, result) = std::sync::mpsc::channel();
        let thread = std::thread::spawn(move || {
            let errno = u32::try_from(errno).expect("an errno");
            let code = |parts: u32| u16::try_from(parts).expect("a BPF code");
            // SAFETY: The helpers only fill in a struct.
            let mut filter = unsafe {
                // The syscall's number is the first field of `seccomp_data`.
                let load = libc::BPF_STMT(code(libc::BPF_LD | libc::BPF_W | libc::BPF_ABS), 0);
                let mut filter = vec![load];
                // Each number jumps over the ones after it to the failure.
                for (index, &number) in numbers.iter().enumerate() {
                    let after = u8::try_from(numbers.len() - 1 - index).expect("a short list");
                    filter.push(libc::BPF_JUMP(
                        code(libc::BPF_JMP | libc::BPF_JEQ | libc::BPF_K),
                        u32::try_from(number).expect("a syscall number"),
                        after,
                        u8::from(after == 0),
                    ));
                }
                filter.push(libc::BPF_STMT(
                    code(libc::BPF_RET | libc::BPF_K),
                    libc::SECCOMP_RET_ERRNO | errno,
                ));
                filter.push(libc::BPF_STMT(
                    code(libc::BPF_RET | libc::BPF_K),
                    libc::SECCOMP_RET_ALLOW,
                ));
                filter
            };
            let program = libc::sock_fprog {
                len: filter.len() as u16,
                filter: filter.as_mut_ptr(),
            };
            // SAFETY: Both calls affect only this thread, and `program` outlives the second,
            // which copies the filter.
            unsafe {
                // `prctl` is variadic, and the kernel reads each argument as an `unsigned long`.
                let [on, off]: [libc::c_ulong; 2] = [1, 0];
                let no_new = libc::prctl(libc::PR_SET_NO_NEW_PRIVS, on, off, off, off);
                assert_eq!(no_new, 0);
                let mode = libc::c_ulong::from(libc::SECCOMP_MODE_FILTER);
                assert_eq!(libc::prctl(libc::PR_SET_SECCOMP, mode, &program), 0);
            }
            done.send(f()).expect("the test is waiting");
        });
        let result = result
            .recv_timeout(std::time::Duration::from_secs(30))
            .expect("the write returns");
        thread.join().expect("the filtered thread panicked");
        result
    }

    /// Writes a byte to `fd` and returns what `write` did, with `errno` if it failed.
    fn try_a_byte(fd: i32) -> Result<isize, i32> {
        // SAFETY: One readable byte.
        let n = unsafe { write(fd, b"x".as_ptr(), 1) };
        if n < 0 {
            Err(std::io::Error::last_os_error()
                .raw_os_error()
                .expect("an errno"))
        } else {
            Ok(n)
        }
    }

    /// A number no descriptor has: it is above any limit on open files.
    const CLOSED: i32 = i32::MAX;

    /// An attempted write leaves neither flag behind that would let a later signal arm a tick,
    /// whether it was made, failed or was not made for a pending signal.
    #[test]
    #[cfg_attr(miri, ignore = "Miri has no timers or signals")]
    fn an_attempted_write_leaves_no_tick_wanted() {
        use std::os::fd::AsRawFd;

        let _guard = gc::TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        reset();
        let _program = hook_program();
        let (_reader, writer) = std::io::pipe().expect("pipe");
        let idle = || (IN_CALL.load(Ordering::SeqCst), WANT.load(Ordering::SeqCst));
        assert_eq!(attempt_write(writer.as_raw_fd(), b"x"), Some(Ok(1)));
        assert_eq!(idle(), (false, 0));
        assert_eq!(attempt_write(CLOSED, b"x"), Some(Err(libc::EBADF)));
        assert_eq!(idle(), (false, 0));
        let term = u8::try_from(libc::SIGTERM).expect("a signal number");
        JRT_PENDING_SIGNAL.store(term, Ordering::SeqCst);
        assert_eq!(attempt_write(writer.as_raw_fd(), b"x"), None);
        assert_eq!(idle(), (false, 0));
        JRT_PENDING_SIGNAL.store(0, Ordering::SeqCst);
    }

    /// Goes on from a whole-range write that moved nothing, with `pwritev2` refused, so that
    /// asking about `fd` again would cut the write to `PIPE_BUF` and wait for room. Gives the
    /// result and `errno`.
    fn write_on_from_nothing(fd: i32, bytes: &[u8], made: Option<Wrote>) -> (isize, c_int) {
        let copy = bytes.to_vec();
        with_pwritev2_failing(libc::EPERM, move || {
            let n = write_copy_hooked(fd, copy, Offer::Waited(made));
            (n, errno())
        })
    }

    /// A cancelled call and an interrupted one.
    const MOVED_NOTHING: [Option<Wrote>; 2] = [None, Some(Err(libc::EINTR))];

    #[test]
    #[cfg_attr(miri, ignore = "Miri has no pwritev2 or seccomp")]
    fn a_datagram_whose_write_moved_nothing_stays_one_message() {
        use std::os::{fd::AsRawFd, unix::net::UnixDatagram};

        let _guard = gc::TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        reset();
        let _program = hook_program();
        let bytes: Vec<u8> = (0..3 * libc::PIPE_BUF).map(|i| (i % 251) as u8).collect();
        for made in MOVED_NOTHING {
            let (reader, writer) = UnixDatagram::pair().expect("socket pair");
            let (n, _) = write_on_from_nothing(writer.as_raw_fd(), &bytes, made);
            assert_eq!(n, bytes.len() as isize, "{made:?}");
            reader.set_nonblocking(true).expect("set nonblocking");
            let mut message = vec![0; 2 * bytes.len()];
            assert_eq!(reader.recv(&mut message).expect("one message"), bytes.len());
            assert_eq!(message[..bytes.len()], bytes);
            assert!(reader.recv(&mut message).is_err(), "only one message");
        }
    }

    #[test]
    #[cfg_attr(miri, ignore = "Miri has no pwritev2 or seccomp")]
    fn a_full_pipe_after_a_write_that_moved_nothing_gives_eagain() {
        use std::os::fd::AsRawFd;

        let _guard = gc::TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        reset();
        let _program = hook_program();
        let bytes = vec![b'.'; 3 * libc::PIPE_BUF];
        for made in MOVED_NOTHING {
            let (_reader, writer) = std::io::pipe().expect("pipe");
            let fd = writer.as_raw_fd();
            // SAFETY: Calls on a descriptor the test owns, which read only `bytes`.
            unsafe {
                assert_eq!(libc::fcntl(fd, libc::F_SETFL, libc::O_NONBLOCK), 0);
                while libc::write(fd, bytes.as_ptr().cast(), libc::PIPE_BUF) > 0 {}
            }
            let got = write_on_from_nothing(fd, &bytes, made);
            assert_eq!(got, (-1, libc::EAGAIN), "{made:?}");
        }
    }

    /// What one write of `len` bytes did: its result, and what the other end then held, one
    /// entry for each message of a datagram socket.
    type Outcome = (Result<isize, i32>, Vec<Vec<u8>>);

    /// Writes to a fresh descriptor of `kind` with the hooked entry's write or the plain one's.
    fn write_to_a_fresh(kind: &str, hooked: bool) -> Outcome {
        use std::{
            io::Read,
            os::fd::AsRawFd,
            os::unix::net::{UnixDatagram, UnixStream},
        };

        // A pipe can hold as little as one page, and nothing drains it during the write.
        let length = match kind {
            "pipe" | "stream" => libc::PIPE_BUF,
            _ => 3 * libc::PIPE_BUF,
        };
        let bytes: Vec<u8> = (0..length).map(|i| (i % 251) as u8).collect();
        let send = |fd: i32| {
            // SAFETY: The range is `bytes`.
            let n = unsafe {
                if hooked {
                    write_hooked(fd, bytes.as_ptr(), bytes.len())
                } else {
                    write(fd, bytes.as_ptr(), bytes.len())
                }
            };
            if n < 0 { Err(errno()) } else { Ok(n) }
        };
        let drain = |mut reader: Box<dyn Read>| {
            let mut all = Vec::new();
            reader.read_to_end(&mut all).expect("read what was written");
            vec![all]
        };
        match kind {
            "pipe" => {
                let (reader, writer) = std::io::pipe().expect("pipe");
                let result = send(writer.as_raw_fd());
                drop(writer);
                (result, drain(Box::new(reader)))
            }
            "stream" => {
                let (reader, writer) = UnixStream::pair().expect("socket pair");
                let result = send(writer.as_raw_fd());
                drop(writer);
                (result, drain(Box::new(reader)))
            }
            "datagram" => {
                let (reader, writer) = UnixDatagram::pair().expect("socket pair");
                let result = send(writer.as_raw_fd());
                reader.set_nonblocking(true).expect("set nonblocking");
                let mut messages = Vec::new();
                let mut message = vec![0; 2 * bytes.len()];
                while let Ok(n) = reader.recv(&mut message) {
                    messages.push(message[..n].to_vec());
                }
                (result, messages)
            }
            "full nonblocking pipe" => {
                let (_reader, writer) = std::io::pipe().expect("pipe");
                let fd = writer.as_raw_fd();
                // SAFETY: Calls on a descriptor the test owns.
                unsafe {
                    assert_eq!(libc::fcntl(fd, libc::F_SETFL, libc::O_NONBLOCK), 0);
                    while libc::write(fd, bytes.as_ptr().cast(), libc::PIPE_BUF) > 0 {}
                }
                (send(fd), Vec::new())
            }
            "file" => {
                // SAFETY: A C string and no flags.
                let fd = unsafe { libc::memfd_create(c"parity".as_ptr(), 0) };
                assert!(fd >= 0);
                let result = send(fd);
                let mut held = vec![0; 2 * bytes.len()];
                // SAFETY: The call fills at most the buffer's length.
                let n = unsafe { libc::pread(fd, held.as_mut_ptr().cast(), held.len(), 0) };
                held.truncate(usize::try_from(n).expect("the file reads"));
                // The runtime's close, which forgets that the number named a file.
                assert_eq!(close(fd), 0);
                (result, vec![held])
            }
            "closed" => (send(CLOSED), Vec::new()),
            other => panic!("no descriptor of kind {other}"),
        }
    }

    /// With no signal and no hook to run, the hooked entry's write gives the bytes, the message
    /// boundaries, the result and the error of the plain one. That holds where the system answers,
    /// where it refuses `pwritev2`, and where it cannot say what the descriptor is either. Only
    /// there does a full nonblocking pipe give `EAGAIN`; elsewhere both writes wait for room.
    #[test]
    #[cfg_attr(miri, ignore = "Miri has no pwritev2 or seccomp")]
    fn the_hooked_write_does_what_the_plain_one_does() {
        const UNKNOWN: &[libc::c_long] =
            &[libc::SYS_pwritev2, libc::SYS_fstat, libc::SYS_newfstatat];
        let _guard = gc::TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        reset();
        let _program = hook_program();
        let compare = |kind: &'static str, refused: &'static [libc::c_long]| {
            let [plain, hooked] = [false, true].map(|hooked| {
                with_calls_failing(refused, libc::EPERM, move || write_to_a_fresh(kind, hooked))
            });
            assert_eq!(hooked, plain, "{kind}, refused {refused:?}");
        };
        for kind in ["pipe", "stream", "datagram", "file", "closed"] {
            assert_eq!(
                write_to_a_fresh(kind, true),
                write_to_a_fresh(kind, false),
                "{kind}"
            );
            compare(kind, &[libc::SYS_pwritev2]);
            compare(kind, UNKNOWN);
        }
        compare("full nonblocking pipe", UNKNOWN);
    }

    #[test]
    #[cfg_attr(miri, ignore = "Miri has no pwritev2 or seccomp")]
    fn a_sandbox_that_refuses_the_call_leaves_a_plain_write() {
        use std::{io::Read, os::fd::AsRawFd};

        let _guard = gc::TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        reset();
        let _program = hook_program();
        assert_eq!(try_a_byte(CLOSED), Err(libc::EBADF));
        for errno in [libc::ENOSYS, libc::EPERM, libc::EINVAL, libc::EOPNOTSUPP] {
            let closed = with_pwritev2_failing(errno, || try_a_byte(CLOSED));
            assert_eq!(closed, Err(libc::EBADF), "closed, refused with {errno}");

            let (mut reader, writer) = std::io::pipe().expect("pipe");
            let piped = with_pwritev2_failing(errno, move || try_a_byte(writer.as_raw_fd()));
            assert_eq!(piped, Ok(1), "pipe, refused with {errno}");
            let mut received = Vec::new();
            reader.read_to_end(&mut received).expect("read");
            assert_eq!(received, b"x");

            let file = memory_file();
            let filed = with_pwritev2_failing(errno, move || try_a_byte(file.as_raw_fd()));
            assert_eq!(filed, Ok(1), "file, refused with {errno}");
        }
        reset();
    }

    /// A socket that `ppoll` calls writable while the write that must not block says `EAGAIN`.
    #[test]
    #[cfg_attr(miri, ignore = "Miri has no pwritev2 or seccomp")]
    fn a_socket_that_reports_room_and_refuses_the_write_is_not_spun_on() {
        use std::os::{fd::AsRawFd, unix::net::UnixDatagram};

        let _guard = gc::TEST_LOCK.lock().unwrap_or_else(|e| e.into_inner());
        reset();
        let _program = hook_program();
        let (reader, writer) = UnixDatagram::pair().expect("socket pair");
        // Longer than `PIPE_BUF`, and still one datagram.
        let sent = vec![b'x'; 3 * libc::PIPE_BUF];
        let bytes = sent.clone();
        let n = with_pwritev2_failing(libc::EAGAIN, move || {
            // SAFETY: `bytes` holds its own length.
            unsafe { write(writer.as_raw_fd(), bytes.as_ptr(), bytes.len()) }
        });
        assert_eq!(n, sent.len() as isize);
        let mut received = vec![0; 2 * sent.len()];
        let length = reader.recv(&mut received).expect("receive");
        assert!(received[..length] == sent, "one datagram");
        reset();
    }
}

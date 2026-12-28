//! What a stop signal does while a program waits for C.
//!
//! A signal that a hook has to answer waits for the thread that runs Java to get back to it,
//! which it cannot while a call to C runs. So a later one, when no poll has reached the runtime
//! since the one before, ends the program if C still runs: it says which call, and leaves with
//! that signal's status and no hooks.
//!
//! A call to C costs nothing for this. Whether one runs is read from the stack as the signal finds
//! it, by going to the first return address that the compiler listed. Linux unwinds, so C code built
//! without unwind tables is not seen. macOS follows the frame pointers, which its calling convention
//! keeps valid in all code. Compiled Java has none either, so in a program that makes stubs the
//! call to C is then read from what such a program records of it. Only a program that calls C and
//! can register a hook links this.

use std::sync::atomic::{AtomicU64, Ordering};

/// One call to C: the address it returns to, and the line that says the program waits there.
#[repr(C)]
pub struct CCallSite {
    pub function: *const u8,
    pub line: *const u8,
    pub line_len: usize,
    pub return_offset: u32,
    /// How long the code of `function` is.
    pub function_len: u32,
}

/// Every call to C of a program.
#[repr(C)]
pub struct CCallSites {
    pub sites: *const CCallSite,
    pub count: usize,
    /// The line for a library that runs its constructors or destructors.
    pub loading: *const u8,
    pub loading_len: usize,
}

/// How many compiled polls have reached the runtime.
static POLLS: AtomicU64 = AtomicU64::new(0);

/// The poll of a program that calls C: the other one, counted. It calls that one, not what that
/// one calls, so the code of the poll that other programs link stays as it is.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_signal_poll_c_calls() {
    // In a callback the call to C has still not returned, however often its Java polls.
    if !crate::gc::in_callback() {
        POLLS.fetch_add(1, Ordering::Relaxed);
    }
    crate::shutdown::jrt_signal_poll();
}

/// Has the stop signals watch for calls to C that do not return. `main` calls this on the thread
/// that runs Java, after it has given the signals the handler of a program with hooks. It does
/// nothing on Windows.
///
/// # Safety
/// `sites` and everything it points at must stay valid while the program runs.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_watch_c_calls(sites: *const CCallSites) {
    #[cfg(any(target_os = "linux", target_os = "macos"))]
    // SAFETY: The caller's.
    unsafe {
        watching::watch(sites)
    };
    #[cfg(not(any(target_os = "linux", target_os = "macos")))]
    let _ = sites;
}

#[cfg(any(target_os = "linux", target_os = "macos"))]
mod watching {
    use std::{
        ffi::{c_int, c_void},
        ptr, slice,
        sync::atomic::{AtomicPtr, AtomicU64, Ordering},
    };

    #[cfg(target_os = "linux")]
    use super::linux as system;
    #[cfg(target_os = "macos")]
    use super::macos as system;
    use super::{CCallSites, POLLS, site_at};
    use crate::{console, native_libraries, shutdown, upcalls};

    static SITES: AtomicPtr<CCallSites> = AtomicPtr::new(ptr::null_mut());
    /// One more than [`POLLS`] was at the last stop signal, or 0 before the first.
    static LAST_SIGNAL: AtomicU64 = AtomicU64::new(0);
    static ALTERNATE_STACK: AtomicPtr<c_void> = AtomicPtr::new(ptr::null_mut());

    /// Room for the handler and the unwinder, apart from the stack C may have filled.
    const ALTERNATE_STACK_SIZE: usize = 1 << 16;

    /// # Safety
    /// As for [`super::jrt_watch_c_calls`].
    pub(super) unsafe fn watch(sites: *const CCallSites) {
        SITES.store(sites.cast_mut(), Ordering::Relaxed);
        LAST_SIGNAL.store(0, Ordering::Relaxed);
        system::prepare();
        use_alternate_stack();
        let ticking = shutdown::handler_ticking();
        // SAFETY: A zeroed `sigaction` is valid, every pointer is to a live local, and
        // `on_signal` calls only what a handler may.
        unsafe {
            let mut action: libc::sigaction = std::mem::zeroed();
            action.sa_sigaction = on_signal
                as extern "C" fn(c_int, *mut libc::siginfo_t, *mut c_void)
                as libc::sighandler_t;
            action.sa_flags = libc::SA_SIGINFO | libc::SA_ONSTACK;
            action.sa_mask = shutdown::empty_set();
            for signal in shutdown::SIGNALS {
                libc::sigaddset(&mut action.sa_mask, signal);
            }
            for signal in shutdown::SIGNALS {
                let mut installed: libc::sigaction = std::mem::zeroed();
                libc::sigaction(signal, ptr::null(), &mut installed);
                // An ignored signal stays ignored.
                if installed.sa_sigaction == ticking {
                    libc::sigaction(signal, &action, ptr::null_mut());
                }
            }
        }
    }

    /// Gives this thread a stack for the handler. Without one, the handler runs below C's frames.
    fn use_alternate_stack() {
        let mut memory = ALTERNATE_STACK.load(Ordering::Relaxed);
        if memory.is_null() {
            // SAFETY: A new mapping of nothing that exists.
            memory = unsafe {
                libc::mmap(
                    ptr::null_mut(),
                    ALTERNATE_STACK_SIZE,
                    libc::PROT_READ | libc::PROT_WRITE,
                    libc::MAP_PRIVATE | libc::MAP_ANONYMOUS,
                    -1,
                    0,
                )
            };
            if memory == libc::MAP_FAILED {
                return;
            }
            ALTERNATE_STACK.store(memory, Ordering::Relaxed);
        }
        let stack = libc::stack_t {
            ss_sp: memory,
            ss_flags: 0,
            ss_size: ALTERNATE_STACK_SIZE,
        };
        // SAFETY: The mapping lives as long as the process.
        unsafe { libc::sigaltstack(&stack, ptr::null_mut()) };
    }

    extern "C" fn on_signal(signal: c_int, info: *mut libc::siginfo_t, context: *mut c_void) {
        // SAFETY: The kernel gives an `SA_SIGINFO` handler a live `siginfo_t`.
        if !unsafe { system::is_tick(info) } {
            let saved = shutdown::errno();
            // A signal on a thread of C's own goes to the thread that can answer it. A child that
            // C forked has no such thread and handles the signal itself.
            let sent_on = system::sent_to_java(signal);
            if !sent_on {
                let now = POLLS.load(Ordering::Relaxed) + 1;
                if LAST_SIGNAL.swap(now, Ordering::Relaxed) == now
                    // SAFETY: The context is the one the kernel gave this handler.
                    && let Some(line) = unsafe { waiting_for_c(context) }
                {
                    end(signal, line);
                }
            }
            // SAFETY: `__errno_location` points at this thread's `errno`.
            unsafe { *crate::platform::errno_location() = saved };
            if sent_on {
                return;
            }
        }
        shutdown::on_signal_ticking(signal, info, context);
    }

    fn end(signal: c_int, line: &[u8]) -> ! {
        console::jrt_console_echo_restore();
        // SAFETY: `line` is readable for its length, and `write` and `_exit` may be called from
        // a handler.
        unsafe {
            libc::write(libc::STDERR_FILENO, line.as_ptr().cast(), line.len());
            libc::_exit(shutdown::status_of(signal as u8))
        }
    }

    /// The call to C the thread is in, as the line that names it.
    ///
    /// # Safety
    /// `context` must be what the kernel gave the running signal handler.
    unsafe fn waiting_for_c(context: *mut c_void) -> Option<&'static [u8]> {
        // SAFETY: `watch` stored a table that lives as long as the program, before it installed
        // this handler. The context is the caller's.
        unsafe {
            let table = &*SITES.load(Ordering::Relaxed);
            if native_libraries::loading() {
                return Some(slice::from_raw_parts(table.loading, table.loading_len));
            }
            let sites = slice::from_raw_parts(table.sites, table.count);
            system::call_on_stack(sites, context)
                // The search can stop at a callback's Java frame, and at the entry to one.
                .or_else(|| upcalls::running_call().and_then(|at| site_at(sites, at)))
                .map(|site| slice::from_raw_parts(site.line, site.line_len))
        }
    }
}

/// The site whose call returns to `return_address`.
#[cfg(any(target_os = "linux", target_os = "macos"))]
fn site_at(sites: &[CCallSite], return_address: usize) -> Option<&CCallSite> {
    sites
        .iter()
        .find(|site| site.function as usize + site.return_offset as usize == return_address)
}

/// What a stop signal asks of Linux.
#[cfg(target_os = "linux")]
mod linux {
    use std::{
        ffi::{c_int, c_void},
        ptr,
        sync::atomic::{AtomicI32, Ordering},
    };

    use super::{CCallSite, site_at};

    /// The thread that runs Java.
    static JAVA_THREAD: AtomicI32 = AtomicI32::new(0);

    /// The most frames a search visits, more than the stack room of C can hold.
    const MOST_FRAMES: u32 = 1 << 20;

    /// `_URC_NO_REASON` and `_URC_END_OF_STACK` of the unwinder's interface.
    const GO_ON: c_int = 0;
    const STOP: c_int = 5;

    // The system's unwinder, which every program links already.
    unsafe extern "C" {
        fn _Unwind_Backtrace(
            visit: extern "C" fn(*mut c_void, *mut c_void) -> c_int,
            argument: *mut c_void,
        ) -> c_int;
        fn _Unwind_GetIPInfo(context: *mut c_void, before_instruction: *mut c_int) -> usize;
    }

    /// Gets ready for a handler, on the thread that runs Java.
    pub(super) fn prepare() {
        // SAFETY: `gettid` has no preconditions.
        JAVA_THREAD.store(unsafe { libc::gettid() }, Ordering::Relaxed);
        // The unwinder sets its tables up on first use, which a handler must not be the one to do.
        // SAFETY: The visitor reads no argument.
        unsafe { _Unwind_Backtrace(stop_at_once, ptr::null_mut()) };
    }

    /// Whether this is a tick of a deadline's timer, and not a signal from outside.
    ///
    /// # Safety
    /// `info` must be live.
    pub(super) unsafe fn is_tick(info: *const libc::siginfo_t) -> bool {
        // SAFETY: The caller's.
        unsafe { (*info).si_code == libc::SI_TIMER }
    }

    /// Sends `signal` on to the thread that runs Java, unless this is that thread.
    pub(super) fn sent_to_java(signal: c_int) -> bool {
        let java = JAVA_THREAD.load(Ordering::Relaxed);
        // SAFETY: `gettid`, `getpid` and `tgkill` take no pointers.
        unsafe {
            libc::gettid() != java
                && libc::syscall(libc::SYS_tgkill, libc::getpid(), java, signal) == 0
        }
    }

    struct Search {
        sites: &'static [CCallSite],
        found: Option<&'static CCallSite>,
        frames: u32,
    }

    /// The innermost call to C on the stack that called the running handler.
    ///
    /// # Safety
    /// None here: the unwinder finds the interrupted code itself.
    pub(super) unsafe fn call_on_stack(
        sites: &'static [CCallSite],
        _context: *const c_void,
    ) -> Option<&'static CCallSite> {
        let mut search = Search {
            sites,
            found: None,
            frames: 0,
        };
        // SAFETY: `visit` gets the `Search` it expects, which outlives the call.
        unsafe { _Unwind_Backtrace(visit, (&raw mut search).cast()) };
        search.found
    }

    extern "C" fn stop_at_once(_context: *mut c_void, _argument: *mut c_void) -> c_int {
        STOP
    }

    extern "C" fn visit(context: *mut c_void, argument: *mut c_void) -> c_int {
        let mut before_instruction = 0;
        // SAFETY: The unwinder gives a live context, and `argument` is the caller's `Search`.
        let (address, search) = unsafe {
            (
                _Unwind_GetIPInfo(context, &mut before_instruction),
                &mut *argument.cast::<Search>(),
            )
        };
        // A frame a signal interrupted stands at an instruction it has not run: at the return
        // address, C has returned.
        if before_instruction == 0 {
            search.found = site_at(search.sites, address);
        }
        search.frames += 1;
        if search.found.is_some() || search.frames == MOST_FRAMES {
            STOP
        } else {
            GO_ON
        }
    }
}

/// What a stop signal asks of macOS.
///
/// Apple's unwinder isn't used. It takes the link register of code without unwind tables for its
/// caller, and Java's still names the last call to C for a while after that has returned.
#[cfg(target_os = "macos")]
mod macos {
    use std::{
        ffi::{c_int, c_void},
        ptr,
        sync::atomic::{AtomicI32, AtomicPtr, Ordering},
    };

    use super::{CCallSite, site_at};
    use crate::gc;

    /// The thread that runs Java, as `pthread_self` gives it, and its process.
    static JAVA_THREAD: AtomicPtr<c_void> = AtomicPtr::new(ptr::null_mut());
    static PROCESS: AtomicI32 = AtomicI32::new(0);

    /// The bits of an address. The system's own code can sign a return address in those above.
    const ADDRESS: usize = (1 << 47) - 1;

    /// Gets ready for a handler, on the thread that runs Java.
    pub(super) fn prepare() {
        // SAFETY: Neither call has preconditions.
        let (thread, process) = unsafe { (libc::pthread_self(), libc::getpid()) };
        JAVA_THREAD.store(ptr::with_exposed_provenance_mut(thread), Ordering::Relaxed);
        PROCESS.store(process, Ordering::Relaxed);
    }

    /// A stop signal is never a tick here: those are `SIGURG`.
    ///
    /// # Safety
    /// None here.
    pub(super) unsafe fn is_tick(_info: *const libc::siginfo_t) -> bool {
        false
    }

    /// Sends `signal` on to the thread that runs Java, unless this is that thread.
    pub(super) fn sent_to_java(signal: c_int) -> bool {
        let java = JAVA_THREAD.load(Ordering::Relaxed).expose_provenance();
        // SAFETY: In this process the thread that runs Java lives until the process ends.
        unsafe {
            libc::pthread_self() != java
                && libc::getpid() == PROCESS.load(Ordering::Relaxed)
                && libc::pthread_kill(java, signal) == 0
        }
    }

    /// Where a signal found a thread.
    pub(super) struct Interrupted {
        pub(super) pc: usize,
        /// The link register.
        pub(super) lr: usize,
        pub(super) fp: usize,
        pub(super) sp: usize,
        /// The frame pointer of the stack's top frame.
        pub(super) top: usize,
    }

    /// The innermost call to C on the stack that a signal interrupted.
    ///
    /// # Safety
    /// `context` must be what the kernel gave the running signal handler.
    pub(super) unsafe fn call_on_stack(
        sites: &'static [CCallSite],
        context: *const c_void,
    ) -> Option<&'static CCallSite> {
        // SAFETY: The kernel's context is a live `ucontext_t` with the thread's registers. The
        // stack is mapped from its pointer to its top frame.
        unsafe {
            let state = &(*(*context.cast::<libc::ucontext_t>()).uc_mcontext).__ss;
            let at = |register: u64| register as usize;
            innermost_call(
                sites,
                &Interrupted {
                    pc: at(state.__pc),
                    lr: at(state.__lr),
                    fp: at(state.__fp),
                    sp: at(state.__sp),
                    top: gc::stack_top(),
                },
            )
        }
    }

    /// # Safety
    /// The words from `at.sp` to the frame record at `at.top` must be readable, if there are any.
    pub(super) unsafe fn innermost_call<'a>(
        sites: &'a [CCallSite],
        at: &Interrupted,
    ) -> Option<&'a CCallSite> {
        // C that has no frame of its own, or not yet, or no longer, returns to the link register.
        // In the Java function that made the call, C has returned.
        if let Some(site) = site_at(sites, at.lr & ADDRESS)
            && !(0..site.function_len as usize)
                .contains(&at.pc.wrapping_sub(site.function as usize))
        {
            return Some(site);
        }
        let (mut fp, mut lowest) = (at.fp, at.sp);
        // The calling convention keeps the frame pointer at a record: the caller's frame pointer
        // and a return address. C that breaks it can lead the search astray, but not off the stack.
        while fp >= lowest && fp <= at.top && fp.is_multiple_of(align_of::<usize>()) {
            // SAFETY: The caller's: the record lies between the stack's pointer and its top.
            let [caller_fp, return_address] =
                unsafe { ptr::with_exposed_provenance::<[usize; 2]>(fp).read() };
            if let Some(site) = site_at(sites, return_address & ADDRESS) {
                return Some(site);
            }
            // Each record lies above the one before it, so the search ends.
            lowest = fp + 1;
            fp = caller_fp;
        }
        None
    }

    #[cfg(test)]
    mod tests {
        use super::{super::CCallSite, Interrupted, innermost_call};

        const JAVA: usize = 0x1_0000_4000;
        const C: usize = 0x2_0000_0000;

        /// Two calls to C of a function that is 0x100 bytes long, which return to 0x40 and 0x80.
        fn sites() -> [CCallSite; 2] {
            [0x40, 0x80].map(|return_offset| CCallSite {
                function: std::ptr::without_provenance(JAVA),
                line: std::ptr::null(),
                line_len: 0,
                return_offset,
                function_len: 0x100,
            })
        }

        fn found_below(top: usize, [pc, lr, fp, sp]: [usize; 4]) -> Option<u32> {
            let sites = sites();
            let at = Interrupted {
                pc,
                lr,
                fp,
                sp,
                top,
            };
            // SAFETY: Every caller gives a live stack, or a top below its pointer.
            unsafe { innermost_call(&sites, &at) }.map(|site| site.return_offset)
        }

        /// What is found without a stack to search.
        fn found(pc: usize, lr: usize) -> Option<u32> {
            found_below(0, [pc, lr, 8, 8])
        }

        #[test]
        fn c_without_a_frame_is_found_until_it_has_returned() {
            assert_eq!(found(C, JAVA + 0x40), Some(0x40));
            assert_eq!(found(C, JAVA + 0x80), Some(0x80));
            // A return address that the system's code has signed.
            assert_eq!(found(C, (0x2a << 56) | (JAVA + 0x40)), Some(0x40));
            assert_eq!(found(C, JAVA + 0x44), None);
            // The link register keeps the address in Java, from the return to the last instruction.
            assert_eq!(found(JAVA + 0x40, JAVA + 0x40), None);
            assert_eq!(found(JAVA + 0xfc, JAVA + 0x40), None);
            // The code next to the function is not it.
            assert_eq!(found(JAVA + 0x100, JAVA + 0x40), Some(0x40));
            assert_eq!(found(JAVA - 4, JAVA + 0x40), Some(0x40));
        }

        #[test]
        fn c_with_frames_is_found_through_them() {
            let mut stack = [[0_usize; 2]; 4];
            let base = stack.as_mut_ptr().expose_provenance();
            let top = base + 48;
            stack[0] = [base + 16, C + 8];
            stack[1] = [base + 32, JAVA + 0x80];
            stack[2] = [top, JAVA + 0x40];
            let from = |fp, sp| found_below(top, [C, C + 4, fp, sp]);
            assert_eq!(from(base, base), Some(0x80), "the innermost");
            assert_eq!(from(base + 32, base), Some(0x40));
            assert_eq!(from(top, base), None, "the last record");
            assert_eq!(from(base, base + 8), None, "below the stack");
            // C that uses the frame pointer for something else.
            assert_eq!(from(base + 3, base), None);
            assert_eq!(from(top + 8, base), None, "above the stack");
            assert_eq!(from(usize::MAX & !7, base), None);
            // The search ends at the top, whatever the record there says.
            stack[3] = [top + (1 << 40), C + 8];
            assert_eq!(from(top, base), None);
            assert_eq!(found_below(base + 16, [C, C + 4, base + 32, base]), None);
            // A chain that turns back.
            stack[1] = [base, C + 8];
            assert_eq!(from(base, base), None);
            assert_eq!(stack[0][0], base + 16);
        }
    }
}

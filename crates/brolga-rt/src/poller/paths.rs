//! How a task of a program with threads waits for I/O: it parks in the scheduler, which waits in
//! the poller when no task is ready.
//!
//! The runtime reaches these functions only through [`JRT_IO_PATHS`], which compiled code alone
//! names, so a program that cannot wait for I/O beside other threads links none of them.

use std::{
    cell::RefCell,
    os::fd::OwnedFd,
    ptr,
    sync::atomic::{AtomicPtr, Ordering},
};

use super::{
    Direction, Errno, IoHooks, Job, Output, Poller, Request, Source,
    calls::{Calls, Failure, Turn},
};
use crate::{
    gc::{self, JrtObjectHeader},
    net,
    sched::{Clock as _, IoWait, Nanos, TaskRef, Timeout},
    shutdown,
    tasks::{self, Monotonic},
};

thread_local! {
    static CALLS: RefCell<Option<Calls<Poller>>> = const { RefCell::new(None) };
}

/// Runs `f` on the calls under way, making the poller when there is none. `f` switches no task.
fn with_calls<R>(f: impl FnOnce(&mut Calls<Poller>) -> R) -> Result<R, Errno> {
    CALLS.with_borrow_mut(|calls| {
        if calls.is_none() {
            *calls = Some(Calls::new(Poller::new()?));
        }
        Ok(f(calls.as_mut().expect("just made")))
    })
}

/// Makes a call on a socket, which gives up after the time in milliseconds when that is not 0.
/// The other tasks run while it waits, and the Java objects the call uses are kept alive.
type CallPath = fn(
    Source,
    Direction,
    Request,
    IoWait,
    u64,
    [*mut JrtObjectHeader; 2],
) -> Result<Output<OwnedFd>, Failure>;

/// What the runtime's sockets call in a program that can wait beside other threads.
pub struct IoPaths {
    hooks: IoHooks,
    pub(crate) call: CallPath,
    /// Ends every call on a socket. The caller closes its descriptor after this.
    pub(crate) close: fn(Source),
    /// Makes a job's call on a helper while the other tasks run. Gives the job back when no
    /// thread can be had for it. With no descriptor left for a poller the job is dropped.
    pub(crate) helper: fn(Job<OwnedFd>) -> Result<(), Job<OwnedFd>>,
}

fn call(
    on: Source,
    direction: Direction,
    request: Request,
    wait: IoWait,
    timeout: u64,
    roots: [*mut JrtObjectHeader; 2],
) -> Result<Output<OwnedFd>, Failure> {
    let deadline = match timeout {
        0 => Timeout::Never,
        millis => Timeout::At(
            Monotonic
                .now()
                .saturating_add(millis.saturating_mul(1_000_000)),
        ),
    };
    tasks::rooted(roots[0], || {
        gc::with_gc_roots([roots[1]], |_| {
            run_call(on, direction, request, wait, deadline)
        })
    })
}

fn run_call(
    on: Source,
    direction: Direction,
    request: Request,
    wait: IoWait,
    deadline: Timeout,
) -> Result<Output<OwnedFd>, Failure> {
    let park = |queued, wait| {
        if gc::in_callback() {
            tasks::hold_for_io(on.fd, direction, queued, wait, deadline)
        } else {
            tasks::park_io(if queued { IoWait::Queued } else { wait }, deadline)
        }
    };
    let mut retrying = false;
    'accept: loop {
        // A call that never has to wait would otherwise keep the only thread.
        if !gc::in_callback() {
            tasks::give_way_if_due();
        }
        // Another task may have closed the socket meanwhile, and its descriptor's number may name
        // something else by now.
        if !net::is_open(on.handle) {
            return Err(Failure::Closed);
        }
        if retrying && accept_deadline_passed(deadline, Monotonic.now()) {
            return Err(Failure::TimedOut);
        }
        let task = tasks::current_task();
        let mut turn =
            with_calls(|calls| calls.begin(task, on, direction, request)).map_err(Failure::Os)?;
        loop {
            let why = match turn {
                Turn::Done(result) => {
                    if retry_accept(request, &result) {
                        retrying = true;
                        continue 'accept;
                    }
                    return result;
                }
                Turn::Queue => park(true, wait),
                Turn::Park => park(false, wait),
                Turn::Drain => tasks::park_io(IoWait::Platform, Timeout::Never),
            };
            turn = with_calls(|calls| {
                calls.resume(task, on.handle, direction, why, &mut tasks::io_ready)
            })
            .expect("the poller of a parked call");
        }
    }
}

/// A discarded peer retries as a new queued attempt, so deadlines and other tasks get a turn.
fn retry_accept(request: Request, result: &Result<Output<OwnedFd>, Failure>) -> bool {
    matches!(
        (request, result),
        (
            Request::Accept,
            Err(Failure::Os(libc::EINTR | libc::ECONNABORTED))
        )
    )
}

fn accept_deadline_passed(deadline: Timeout, now: Nanos) -> bool {
    matches!(deadline, Timeout::At(until) if now >= until)
}

fn close(on: Source) {
    // With no poller there is no call to end.
    CALLS.with_borrow_mut(|calls| {
        if let Some(calls) = calls {
            calls.close(on, &mut tasks::io_ready);
        }
    });
}

fn helper(job: Job<OwnedFd>) -> Result<(), Job<OwnedFd>> {
    // A callback from C keeps the thread, so a helper would let nothing else run.
    if gc::in_callback() {
        super::helper::run(job);
        return Ok(());
    }
    let task = tasks::current_task();
    let op = match with_calls(|calls| calls.submit(task, job)) {
        Ok(Ok(op)) => op,
        Ok(Err(job)) => return Err(job),
        Err(_) => return Ok(()),
    };
    // Nothing but the job's end resumes the task: there is nothing to close, and an interrupt
    // does not end the wait.
    tasks::rooted(ptr::null_mut(), || {
        loop {
            tasks::park_io(IoWait::Platform, Timeout::Never);
            if with_calls(|calls| calls.job_over(op)).expect("the job's poller") {
                return Ok(());
            }
        }
    })
}

fn wait(until: Option<Nanos>, ready: &mut dyn FnMut(TaskRef)) -> Option<i32> {
    with_calls(|calls| calls.wait(until, ready)).unwrap_or_else(|_| {
        // Every call that waits has the poller. With none, as when no descriptor is left to make
        // one, only time is waited for.
        shutdown::idle_until(
            until.expect("only I/O is waited for with no deadline"),
            || Monotonic.now(),
        )
    })
}

fn reset() {
    CALLS.with_borrow_mut(|calls| *calls = None);
    CURRENT.store(ptr::null_mut(), Ordering::Relaxed);
}

#[unsafe(no_mangle)]
pub static JRT_IO_PATHS: IoPaths = IoPaths {
    hooks: IoHooks { wait, reset },
    call,
    close,
    helper,
};

static CURRENT: AtomicPtr<IoPaths> = AtomicPtr::new(ptr::null_mut());

/// The paths, in a program that registered them.
pub(crate) fn registered() -> Option<&'static IoPaths> {
    // SAFETY: Only `jrt_set_io_paths` stores a pointer, and only one to a static.
    unsafe { CURRENT.load(Ordering::Relaxed).as_ref() }
}

pub(crate) fn register(paths: &'static IoPaths) {
    CURRENT.store(ptr::from_ref(paths).cast_mut(), Ordering::Relaxed);
    super::register(&paths.hooks);
}

/// [`helper`] for the reads, writes and opens of a program with threads ([`crate::task_entries`]),
/// which name no socket call, so that no program links those for them.
pub(crate) fn run_on_helper(job: Job<OwnedFd>) -> Result<(), Job<OwnedFd>> {
    static HOOKS: IoHooks = IoHooks { wait, reset };
    if super::hooks().is_none() {
        super::register(&HOOKS);
    }
    helper(job)
}

pub(crate) fn wake_direction(on: Source, direction: Direction) {
    CALLS.with_borrow(|calls| {
        if let Some(calls) = calls {
            calls.wake_direction(on.handle, direction, &mut tasks::io_ready);
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::poller::Buffer;
    use std::ptr::NonNull;

    #[test]
    fn only_discarded_accepts_retry_and_their_deadlines_do_not_restart() {
        let mut bytes = [0u8];
        // SAFETY: This byte remains alive for every request; none of them performs I/O here.
        let buffer = unsafe { Buffer::new(NonNull::from(&mut bytes[..]).cast(), 1) };
        for request in [
            Request::Accept,
            Request::Connect("127.0.0.1:1".parse().unwrap()),
            Request::Read(buffer),
            Request::Write(buffer),
            Request::Urgent(buffer),
        ] {
            assert!(!retry_accept(request, &Ok(Output::Done)));
            for failure in [
                Failure::Closed,
                Failure::TimedOut,
                Failure::Interrupted,
                Failure::Os(libc::EINTR),
                Failure::Os(libc::ECONNABORTED),
                Failure::Os(libc::EAGAIN),
                Failure::Os(libc::EINVAL),
                Failure::Os(libc::ECONNRESET),
            ] {
                let expected = matches!(request, Request::Accept)
                    && matches!(failure, Failure::Os(libc::EINTR | libc::ECONNABORTED));
                assert_eq!(retry_accept(request, &Err(failure)), expected);
            }
        }
        for until in [0, 1, 100, u64::MAX] {
            for now in [0, 1, 99, 100, 101, u64::MAX] {
                assert!(!accept_deadline_passed(Timeout::Never, now));
                assert_eq!(
                    accept_deadline_passed(Timeout::At(until), now),
                    now >= until
                );
            }
        }
    }
}

pub(crate) mod selectors {
    //! The carrier's socket observers. A selector owns a level query, not a transfer.
    //! Edges only decide which levels must be checked again.

    use super::{IoPaths, with_calls};
    use crate::{
        gc::{self, JrtObjectHeader},
        net, platform,
        poller::{
            Direction, Errno, Handle, IoHooks, Key, Poller, Source, Table, ready::Directions,
        },
        sched::{Clock as _, IoWait, Nanos, TaskRef, Timeout},
        tasks::{self, Monotonic},
    };
    use std::{
        cell::RefCell,
        collections::HashMap,
        hash::{BuildHasherDefault, DefaultHasher},
        mem,
    };

    type Index<T> = HashMap<Handle, T, BuildHasherDefault<DefaultHasher>>;

    // SelectionKey operation bits. On pending connects writable means finishConnect.
    const READ: i32 = 1;
    const WRITE: i32 = 4;
    const CONNECT: i32 = 8;
    const ACCEPT: i32 = 16;

    #[derive(Clone, Copy)]
    struct Interest {
        ops: i32,
        pending: bool,
    }

    impl Interest {
        fn masks(self) -> (i32, i32) {
            if self.pending {
                (0, self.ops & CONNECT)
            } else {
                (self.ops & (READ | ACCEPT), self.ops & WRITE)
            }
        }

        fn levels(self, flags: i16) -> i32 {
            if flags & (libc::POLLERR | libc::POLLHUP) != 0 {
                return self.ops;
            }
            let (input, output) = self.masks();
            let mut bits = 0;
            if flags & libc::POLLIN != 0 {
                bits |= input;
            }
            if flags & libc::POLLOUT != 0 {
                bits |= output;
            }
            bits
        }
    }

    struct Member {
        on: Source,
        interest: Interest,
        candidate: Option<usize>,
    }

    #[derive(Default)]
    struct Selection {
        slots: Index<u32>,
        active: Vec<Member>,
        candidates: Vec<usize>,
        polls: Vec<libc::pollfd>,
        waiter: Option<TaskRef>,
        wake: bool,
    }

    impl Selection {
        fn notify(&self, ready: &mut dyn FnMut(TaskRef)) {
            if let Some(task) = self.waiter {
                ready(task);
            }
        }

        fn seed(&mut self, slot: usize) {
            let member = &mut self.active[slot];
            if member.candidate.is_none() {
                member.candidate = Some(self.candidates.len());
                self.candidates.push(slot);
            }
        }

        fn discard(&mut self, index: usize) {
            let slot = self.candidates.swap_remove(index);
            self.active[slot].candidate = None;
            if let Some(&moved) = self.candidates.get(index) {
                self.active[moved].candidate = Some(index);
            }
        }

        fn remove(&mut self, handle: Handle) {
            let Some(position) = self.slots.remove(&handle) else {
                return;
            };
            let slot = position as usize;
            if let Some(index) = self.active[slot].candidate {
                self.discard(index);
            }
            self.active.swap_remove(slot);
            if let Some(moved) = self.active.get(slot) {
                *self
                    .slots
                    .get_mut(&moved.on.handle)
                    .expect("indexed member") = position;
                if let Some(index) = moved.candidate {
                    self.candidates[index] = slot;
                }
            }
            if self.active.is_empty() {
                self.notify(&mut tasks::io_ready);
            }
        }

        fn update(&mut self, on: Source, interest: Interest) {
            let slot = *self.slots.entry(on.handle).or_insert_with(|| {
                self.active.push(Member {
                    on,
                    interest,
                    candidate: None,
                });
                u32::try_from(self.active.len() - 1).expect("one key per handle")
            }) as usize;
            self.active[slot].interest = interest;
            self.seed(slot);
            self.notify(&mut tasks::io_ready);
        }

        fn levels(&mut self, all: bool, output: &mut [i64]) -> Result<i32, Errno> {
            if all {
                for slot in 0..self.active.len() {
                    self.seed(slot);
                }
            }
            if self.candidates.is_empty() {
                return Ok(0);
            }
            self.polls.resize(
                self.candidates.len(),
                libc::pollfd {
                    fd: 0,
                    events: 0,
                    revents: 0,
                },
            );
            for (poll, &slot) in self.polls.iter_mut().zip(&self.candidates) {
                let member = &self.active[slot];
                let (input, writable) = member.interest.masks();
                let mut events = 0;
                if input != 0 {
                    events |= libc::POLLIN;
                }
                if writable != 0 {
                    events |= libc::POLLOUT;
                }
                *poll = libc::pollfd {
                    fd: member.on.fd,
                    events,
                    revents: 0,
                };
            }
            let count = self
                .polls
                .len()
                .try_into()
                .expect("one entry per descriptor");
            // SAFETY: The vector holds count live pollfd entries for the duration of poll.
            if unsafe { libc::poll(self.polls.as_mut_ptr(), count, 0) } < 0 {
                return Err(net::sys::errno());
            }
            let mut used = 0;
            // Reverse order lets discard swap in a candidate already checked.
            for index in (0..self.polls.len()).rev() {
                let member = &self.active[self.candidates[index]];
                let mask = member.interest.levels(self.polls[index].revents);
                if mask == 0 {
                    self.discard(index);
                } else {
                    output[used] = member.on.handle.0.to_bits();
                    output[used + 1] = i64::from(mask);
                    used += 2;
                }
            }
            Ok(i32::try_from(used / 2).expect("bounded by Java array length"))
        }
    }

    struct Listeners {
        on: Source,
        previous: Directions,
        owners: Vec<Key>,
    }

    struct Observers {
        selectors: Table<Selection>,
        sockets: Index<Box<Listeners>>,
    }

    impl Observers {
        const fn new() -> Self {
            Self {
                selectors: Table::new(),
                sockets: HashMap::with_hasher(BuildHasherDefault::new()),
            }
        }

        fn selection(&mut self, key: Key) -> &mut Selection {
            self.selectors.get_mut(key).expect("a live selector")
        }

        fn edge(&mut self, handle: Handle, ready: &mut dyn FnMut(TaskRef)) {
            if let Some(list) = self.sockets.get(&handle) {
                for &owner in &list.owners {
                    let selection = self
                        .selectors
                        .get_mut(owner)
                        .expect("an active registration");
                    let slot = *selection.slots.get(&handle).expect("indexed member");
                    selection.seed(slot as usize);
                    selection.notify(ready);
                }
            }
        }

        fn detach(&mut self, owner: Key, handle: Handle, poller: &mut Poller) {
            if let Some(list) = self.sockets.get_mut(&handle) {
                list.owners.retain(|&key| key != owner);
                if list.owners.is_empty() {
                    poller.disarm(list.on, list.previous);
                    self.sockets.remove(&handle);
                }
            }
        }

        fn change(
            &mut self,
            owner: Key,
            handle: Handle,
            interest: Interest,
            poller: &mut Poller,
        ) -> Result<(), Errno> {
            if interest.ops == 0 {
                self.detach(owner, handle, poller);
                self.selection(owner).remove(handle);
            } else if let Ok((on, _)) = net::find(handle.0.to_bits()) {
                let list = match self.sockets.entry(handle) {
                    std::collections::hash_map::Entry::Occupied(entry) => entry.into_mut(),
                    std::collections::hash_map::Entry::Vacant(entry) => {
                        entry.insert(Box::new(Listeners {
                            on,
                            previous: poller.arm(on)?,
                            owners: Vec::new(),
                        }))
                    }
                };
                if !list.owners.contains(&owner) {
                    list.owners.extend_from_slice(&[owner]);
                }
                self.selection(owner).update(on, interest);
            }
            Ok(())
        }

        fn collect(
            &mut self,
            until: Option<Nanos>,
            ready: &mut dyn FnMut(TaskRef),
        ) -> (Option<i32>, bool) {
            with_calls(|calls| {
                calls.events.clear();
                let full = calls
                    .backend
                    .observe(until, &mut calls.events, |handle, _| {
                        self.edge(handle, ready)
                    });
                (calls.dispatch(ready), full)
            })
            .expect("opening a selector created the poller")
        }
    }

    thread_local! {
        static STATE: RefCell<Observers> = const { RefCell::new(Observers::new()) };
    }

    fn wait(until: Option<Nanos>, ready: &mut dyn FnMut(TaskRef)) -> Option<i32> {
        STATE.with_borrow_mut(|state| state.collect(until, ready).0)
    }

    fn reset() {
        STATE.with_borrow_mut(|state| *state = Observers::new());
        super::reset();
    }

    fn close(on: Source) {
        STATE.with_borrow_mut(|state| {
            if let Some(list) = state.sockets.remove(&on.handle) {
                for &owner in &list.owners {
                    state.selection(owner).remove(on.handle);
                }
            }
        });
        super::close(on);
    }

    static PATHS: IoPaths = IoPaths {
        hooks: IoHooks { wait, reset },
        call: super::call,
        close,
        helper: super::helper,
    };

    #[unsafe(no_mangle)]
    pub extern "C" fn jrt_selector_create() -> i64 {
        if !gc::in_callback() {
            tasks::give_way_if_due();
        }
        if let Err(error) = with_calls(|_| ()) {
            return -i64::from(platform::translate_errno(error));
        }
        super::register(&PATHS);
        STATE.with_borrow_mut(|state| state.selectors.insert(Selection::default()).to_bits())
    }

    #[unsafe(no_mangle)]
    pub extern "C" fn jrt_selector_release(token: i64) {
        STATE.with_borrow_mut(|state| {
            let key = Key::from_bits(token);
            if let Some(selection) = state.selectors.remove(key) {
                with_calls(|calls| {
                    for member in selection.active {
                        state.detach(key, member.on.handle, &mut calls.backend);
                    }
                })
                .expect("a live selector has a poller");
            }
        });
    }

    #[unsafe(no_mangle)]
    pub extern "C" fn jrt_selector_interest(token: i64, socket: i64, mask: i32) -> i32 {
        STATE.with_borrow_mut(|state| {
            with_calls(|calls| {
                state.change(
                    Key::from_bits(token),
                    Handle(Key::from_bits(socket)),
                    Interest {
                        ops: mask.abs(),
                        pending: mask < 0,
                    },
                    &mut calls.backend,
                )
            })
            .expect("a live selector has a poller")
            .map_or_else(|error| -platform::translate_errno(error), |()| 0)
        })
    }

    #[unsafe(no_mangle)]
    pub extern "C" fn jrt_selector_wakeup(token: i64) {
        STATE.with_borrow_mut(|state| {
            if let Some(selection) = state.selectors.get_mut(Key::from_bits(token)) {
                selection.wake = true;
                selection.notify(&mut tasks::io_ready);
            }
        });
    }

    enum Query {
        Retry,
        Return(i32),
        Park { empty: bool },
    }

    /// A negative timeout queries once. A zero timeout without a source asks Java to
    /// wait on its private gate, so the scheduler can detect a lack of progress.
    ///
    /// # Safety
    /// `array` must be a live long[] with room for two longs per active key.
    #[unsafe(no_mangle)]
    pub unsafe extern "C" fn jrt_selector_query(
        token: i64,
        array: *mut JrtObjectHeader,
        millis: i64,
    ) -> i32 {
        let owner = Key::from_bits(token);
        let deadline = if millis == 0 {
            Timeout::Never
        } else {
            let span = u64::try_from(millis)
                .unwrap_or_default()
                .saturating_mul(1_000_000);
            Timeout::At(Monotonic.now().saturating_add(span))
        };
        tasks::rooted(array, || {
            if !gc::in_callback() {
                tasks::give_way_if_due();
            }
            loop {
                let result = STATE.with_borrow_mut(|state| {
                    let full = state.collect(Some(0), &mut tasks::io_ready).1;
                    let selection = state.selection(owner);
                    // SAFETY: The rooted array is private to this query. No switch during levels.
                    let output = unsafe {
                        let (data, length) = net::payload(array);
                        std::slice::from_raw_parts_mut(data.cast::<i64>().as_ptr(), length)
                    };
                    let count = match selection.levels(full, output) {
                        Ok(count) => count,
                        Err(libc::EINTR) => return Query::Retry,
                        Err(error) => return Query::Return(-platform::translate_errno(error)),
                    };
                    let expired = matches!(deadline, Timeout::At(t) if Monotonic.now() >= t);
                    if mem::take(&mut selection.wake) || count > 0 || expired {
                        return Query::Return(count);
                    }
                    let empty = selection.active.is_empty();
                    if empty && deadline == Timeout::Never {
                        return Query::Return(net::TIMED_OUT);
                    }
                    selection.waiter = Some(tasks::current_task());
                    Query::Park { empty }
                });
                let empty = match result {
                    Query::Retry => continue,
                    Query::Return(result) => return result,
                    Query::Park { empty } => empty,
                };
                if gc::in_callback() {
                    let fd = with_calls(|calls| calls.backend.descriptor()).expect("a live poller");
                    tasks::hold_for_io(fd, Direction::In, empty, IoWait::Platform, deadline);
                } else {
                    tasks::park_io(IoWait::Platform, deadline);
                }
                STATE.with_borrow_mut(|state| state.selection(owner).waiter = None);
            }
        })
    }

    /// A single key under the scheduler model. Only the watcher and level are scripted.
    #[cfg(test)]
    pub(crate) struct Model {
        state: Observers,
        owner: Key,
    }

    #[cfg(test)]
    impl Model {
        pub(crate) fn armed(on: Source) -> Self {
            let mut state = Observers::new();
            let owner = state.selectors.insert(Selection::default());
            state.sockets.insert(
                on.handle,
                Box::new(Listeners {
                    on,
                    previous: Directions::default(),
                    owners: vec![owner],
                }),
            );
            state.selection(owner).update(
                on,
                Interest {
                    ops: READ,
                    pending: false,
                },
            );
            Self { state, owner }
        }

        pub(crate) fn check(&mut self, readable: bool) -> bool {
            let selection = self.state.selection(self.owner);
            if selection.candidates.is_empty() {
                return false;
            }
            if !readable {
                selection.discard(0);
            }
            readable
        }

        pub(crate) fn waiter(&mut self, task: Option<TaskRef>) {
            self.state.selection(self.owner).waiter = task;
        }

        pub(crate) fn deliver(&mut self, edges: Vec<Handle>, mut ready: impl FnMut(TaskRef)) {
            for edge in edges {
                self.state.edge(edge, &mut ready);
            }
        }
    }

    #[cfg(all(test, not(miri)))]
    mod tests {
        use super::*;
        use std::{
            io::{Read as _, Write as _},
            os::{fd::AsRawFd, unix::net::UnixStream},
        };

        #[test]
        fn selector_retains_unread_levels_only_for_their_owners() {
            let (mut socket, mut peer) = UnixStream::pair().unwrap();
            let on = Source {
                handle: Handle(Key::from_bits(1)),
                fd: socket.as_raw_fd(),
            };
            let mut observers = Observers::new();
            let owners = [0, 1].map(|_| observers.selectors.insert(Selection::default()));
            observers.sockets.insert(
                on.handle,
                Box::new(Listeners {
                    on,
                    previous: Directions::default(),
                    owners: owners.to_vec(),
                }),
            );
            let mut out = [0; 2];
            for owner in owners {
                let selection = observers.selection(owner);
                selection.update(
                    on,
                    Interest {
                        ops: READ,
                        pending: false,
                    },
                );
                assert_eq!(selection.levels(false, &mut out), Ok(0));
                assert!(selection.candidates.is_empty());
            }
            peer.write_all(&[7]).unwrap();
            observers.edge(on.handle, &mut |_| panic!("no waiter"));
            for owner in owners {
                let selection = observers.selection(owner);
                for _ in 0..2 {
                    assert_eq!(selection.levels(false, &mut out), Ok(1));
                    assert_eq!(out, [1, i64::from(READ)]);
                }
            }
            socket.read_exact(&mut [0]).unwrap();
            for owner in owners {
                assert_eq!(observers.selection(owner).levels(false, &mut out), Ok(0));
            }
        }

        #[test]
        fn selector_full_batches_cover_two_owners_then_unread_sockets_go_quiet() {
            let _lock = crate::gc::TEST_LOCK
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner);
            let mut poller = Poller::new().unwrap();
            let mut observers = Observers::new();
            let owners = [0, 1].map(|_| observers.selectors.insert(Selection::default()));
            let mut sockets = Vec::new();
            let mut events = Vec::new();
            let mut out = [0; 290];
            for i in 0..145 {
                let (socket, peer) = UnixStream::pair().unwrap();
                let on = Source {
                    handle: Handle(Key::from_bits(i)),
                    fd: socket.as_raw_fd(),
                };
                observers.sockets.insert(
                    on.handle,
                    Box::new(Listeners {
                        on,
                        previous: poller.arm(on).unwrap(),
                        owners: owners.to_vec(),
                    }),
                );
                for owner in owners {
                    observers.selection(owner).update(
                        on,
                        Interest {
                            ops: READ,
                            pending: false,
                        },
                    );
                }
                sockets.push((socket, peer));
            }
            // Drain initial writable edges. Neither owner has a readable candidate.
            while poller.observe(Some(0), &mut events, |_, _| {}) {}
            for owner in owners {
                assert_eq!(observers.selection(owner).levels(false, &mut out), Ok(0));
            }
            for (_, peer) in &mut sockets {
                peer.write_all(&[1]).unwrap();
            }
            for owner in owners {
                let mut delivered = 0;
                let full = poller.observe(Some(0), &mut events, |handle, _| {
                    delivered += 1;
                    observers.edge(handle, &mut |_| panic!("no waiter"));
                });
                assert!(full);
                let count = observers.selection(owner).levels(full, &mut out).unwrap();
                assert_eq!(count, 145);
                println!("watcher {delivered}, levels {count}");
            }
            // The first owner keeps selecting. The second retains the whole batch.
            while poller.observe(Some(0), &mut events, |_, _| {}) {}
            for (socket, _) in sockets.iter_mut().skip(1) {
                socket.read_exact(&mut [0]).unwrap();
            }
            let first = observers.selection(owners[0]);
            assert_eq!(first.levels(false, &mut out), Ok(1));
            for _ in 0..100 {
                poller.observe(Some(0), &mut events, |_, _| {
                    panic!("persistent level generated a new edge")
                });
                assert_eq!(first.levels(false, &mut out), Ok(1));
                assert_eq!(first.polls.len(), 1);
            }
        }
    }
}

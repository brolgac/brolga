//! The alarm that ends the one call in the system that a stop signal has to end. A helper thread
//! sends a tick every 20 ms for as long as that call has to end. Nothing here names a system,
//! and a [`Bell`] makes the calls.
//!
//! The thread that runs Java enters and leaves a call, the stop handler asks for it to end, and
//! the helper ticks. The stored state says what is wanted, and the byte in the wake pipe only
//! makes the helper look at it.

use std::sync::atomic::{AtomicBool, AtomicU8, Ordering::SeqCst, fence};

/// No call is in the system.
const IDLE: u8 = 0;
/// A call may be in the system.
const IN: u8 = 1;
/// That call has to end, and the helper ticks until it is left.
const TICK: u8 = 2;

/// What a side is about to do to something another side sees. A test holds the side there, to
/// try every order.
#[derive(Clone, Copy)]
#[cfg_attr(test, derive(Debug, PartialEq, Eq, Hash))]
pub(crate) enum Step {
    Enter,
    Look,
    EnterTicked,
    Leave,
    Stop,
    Sent,
    Take,
    Ask,
    Ring,
    Raise,
    Read,
    Tick,
    Lower,
}

/// The system calls the alarm makes.
pub(crate) trait Bell {
    /// Writes a byte to the wake pipe. The stop handler calls this.
    fn ring(&self);
    /// Sleeps until the wake pipe has a byte, and takes what is there.
    fn listen(&self);
    /// Sleeps for the time between ticks.
    fn rest(&self);
    /// Sends a tick to the thread that runs Java.
    fn tick(&self);
    /// Lets another thread run.
    fn give_way(&self);
    /// Unblocks the tick on the thread that runs Java, so that one on its way is delivered
    /// before this returns.
    fn take_tick(&self);
    /// Comes before each step. Only a test does anything here.
    #[inline(always)]
    fn before(&self, _step: Step) {}
}

/// The state of the one alarm. Every access is `SeqCst`.
pub(crate) struct Alarm {
    call: AtomicU8,
    /// Set while the helper is between its look at `call` and the end of its tick.
    sending: AtomicBool,
}

impl Alarm {
    pub(crate) const fn new() -> Self {
        Alarm {
            call: AtomicU8::new(IDLE),
            sending: AtomicBool::new(false),
        }
    }

    /// Marks a call as under way, so that a signal from here on ends it. Returns false, with the
    /// call not entered, if a signal is already pending.
    pub(crate) fn enter(&self, bell: &impl Bell, pending: &AtomicU8) -> bool {
        bell.before(Step::Enter);
        self.call.store(IN, SeqCst);
        // Pairs with the fence in the stop handler, whose signal is stored with `Relaxed`.
        fence(SeqCst);
        bell.before(Step::Look);
        if pending.load(SeqCst) != 0 {
            self.leave(bell);
            return false;
        }
        true
    }

    /// Marks a call as under way that has to end whatever comes, and starts the ticks.
    pub(crate) fn enter_ticked(&self, bell: &impl Bell) {
        bell.before(Step::EnterTicked);
        self.call.store(TICK, SeqCst);
        bell.before(Step::Ring);
        bell.ring();
    }

    /// Ends the span of [`Alarm::enter`] or [`Alarm::enter_ticked`]. No tick reaches the thread
    /// once this returns. A call that was never ticked makes no system call here.
    pub(crate) fn leave(&self, bell: &impl Bell) {
        bell.before(Step::Leave);
        if self.call.swap(IDLE, SeqCst) == TICK {
            self.settle(bell);
        }
    }

    /// Takes back whatever a call that no one will leave has started.
    pub(crate) fn stop(&self, bell: &impl Bell) {
        bell.before(Step::Stop);
        self.call.store(IDLE, SeqCst);
        self.settle(bell);
    }

    /// Waits out a tick that the helper is sending, and takes it.
    fn settle(&self, bell: &impl Bell) {
        loop {
            bell.before(Step::Sent);
            if !self.sending.load(SeqCst) {
                break;
            }
            bell.give_way();
        }
        bell.before(Step::Take);
        bell.take_tick();
    }

    /// The stop handler's request that the call under way end. The handler has stored its signal
    /// and fenced. Only atomics and [`Bell::ring`] run here.
    pub(crate) fn ask(&self, bell: &impl Bell) {
        bell.before(Step::Ask);
        if self.call.compare_exchange(IN, TICK, SeqCst, SeqCst).is_ok() {
            bell.before(Step::Ring);
            bell.ring();
        }
    }

    /// Whether a call is marked as under way.
    pub(crate) fn busy(&self) -> bool {
        self.call.load(SeqCst) != IDLE
    }

    /// The helper thread's whole life.
    ///
    /// The helper reads the pipe, sleeps and sends the tick. It never runs Java, touches the
    /// heap or runs a handler, because the runtime lets one thread do those: the collector's
    /// state is that thread's own, and the words for allocation and the pending exception are
    /// the process's, with no lock.
    pub(crate) fn help(&self, bell: &impl Bell) -> ! {
        loop {
            bell.listen();
            loop {
                bell.rest();
                bell.before(Step::Raise);
                self.sending.store(true, SeqCst);
                bell.before(Step::Read);
                let wanted = self.call.load(SeqCst) == TICK;
                if wanted {
                    bell.before(Step::Tick);
                    bell.tick();
                }
                bell.before(Step::Lower);
                self.sending.store(false, SeqCst);
                if !wanted {
                    break;
                }
            }
        }
    }
}

/// Runs the alarm's own methods on three threads that take turns, with a fake pipe, clock and
/// signal. The test decides whose turn it is, and tries every order.
#[cfg(test)]
mod tests {
    use std::{
        collections::HashSet,
        panic,
        sync::{Arc, Condvar, Mutex, MutexGuard},
        thread::{self, JoinHandle},
        time::Duration,
    };

    use super::*;

    #[derive(Clone, Copy, Debug, PartialEq)]
    enum Actor {
        /// The thread that runs Java.
        Java,
        /// The stop handler, once for each signal that comes.
        Signal,
        Helper,
    }

    const ACTORS: [Actor; 3] = [Actor::Java, Actor::Signal, Actor::Helper];

    /// How long a turn can take before the test fails, so that a broken run does not hang.
    const TURN_LIMIT: Duration = Duration::from_secs(20);

    /// Where an actor waits for its turn.
    #[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
    enum At {
        Step(Step),
        /// Java is about to make its system call.
        Call,
        /// Java sleeps in that call until a tick or a signal ends it.
        Kernel,
        /// Java's `leave` waits for the helper to finish its tick.
        Drain,
        Arrive,
        /// The handler is about to store its signal.
        Store,
        Listen,
        Done,
    }

    #[derive(Clone, Copy, Debug, PartialEq)]
    enum Turn {
        Run(Actor),
        /// The tick that is on its way reaches Java.
        Deliver,
    }

    /// A turn an actor took: where it waited, and what the step there read.
    type Seen = (At, u8);

    #[derive(Default)]
    struct Table {
        /// The point each actor waits at, or none while it runs.
        at: [Option<At>; 3],
        /// The turns each actor took in its call of the alarm, or since its last sleep for the
        /// helper. With the shared state they say what it holds in its own variables, in whatever
        /// order the alarm takes its steps.
        trail: [Vec<Seen>; 3],
        go: Option<Actor>,
        over: bool,
        pipe: bool,
        /// A tick is on its way to Java.
        tick: bool,
        handling: bool,
        interrupted: bool,
        /// Java's call has to end even if no signal comes.
        ticked: bool,
        /// How many of Java's calls are behind it.
        behind: u8,
        signals: u8,
        fault: Option<&'static str>,
    }

    struct World {
        alarm: Alarm,
        pending: AtomicU8,
        table: Mutex<Table>,
        /// Wakes the actor whose turn it is.
        turns: [Condvar; 3],
        /// Wakes the test when an actor has finished its turn.
        waiting: Condvar,
        /// Whether the stop handler runs on Java's own thread, which it then holds up.
        own_thread: bool,
    }

    impl World {
        fn table(&self) -> MutexGuard<'_, Table> {
            self.table.lock().unwrap()
        }

        /// What the step that follows `at` reads, which is all an actor learns in a turn.
        fn read_at(&self, at: At) -> u8 {
            match at {
                At::Step(Step::Look) => self.pending.load(SeqCst),
                At::Step(Step::Read | Step::Leave | Step::Ask) => self.alarm.call.load(SeqCst),
                At::Step(Step::Sent) => u8::from(self.alarm.sending.load(SeqCst)),
                _ => 0,
            }
        }

        /// Waits for `actor`'s turn at `at`. Unwinds the actor once the run is over.
        fn wait(&self, actor: Actor, at: At) {
            let mut table = self.table();
            let index = actor as usize;
            table.at[index] = Some(at);
            self.waiting.notify_one();
            while table.go != Some(actor) && !table.over {
                table = self.turns[index].wait(table).unwrap();
            }
            if table.over {
                drop(table);
                panic::resume_unwind(Box::new(()));
            }
            table.trail[index].push((at, self.read_at(at)));
            table.go = None;
            table.at[index] = None;
        }
    }

    struct Side {
        world: Arc<World>,
        actor: Actor,
    }

    impl Side {
        fn wait(&self, at: At) {
            self.world.wait(self.actor, at);
        }

        /// Drops the turns of a call or a sleep that is over. Nothing in the alarm outlives
        /// either, so they no longer tell states apart.
        fn start_over(&self) {
            self.world.table().trail[self.actor as usize].clear();
        }
    }

    impl Bell for Side {
        fn ring(&self) {
            self.world.table().pipe = true;
        }

        fn listen(&self) {
            self.start_over();
            self.wait(At::Listen);
            self.world.table().pipe = false;
        }

        /// Nothing is shared while the helper sleeps, so the step after it stands for the sleep.
        fn rest(&self) {
            self.start_over();
        }

        fn tick(&self) {
            let mut table = self.world.table();
            if table.at[Actor::Java as usize] == Some(At::Done) {
                table.fault = Some("a tick was sent after the alarm was removed");
            }
            table.tick = true;
        }

        fn give_way(&self) {
            self.wait(At::Drain);
        }

        fn take_tick(&self) {
            self.world.table().tick = false;
        }

        fn before(&self, step: Step) {
            self.wait(At::Step(step));
        }
    }

    /// Java's side: two calls that a signal may end, one that has to end, and the removal. A
    /// call that finds a signal is made again as one that has to end, as a write is.
    fn java(side: &Side) {
        let world = Arc::clone(&side.world);
        for (behind, has_to_end) in [false, false, true].into_iter().enumerate() {
            {
                let mut table = world.table();
                table.ticked = false;
                table.behind = u8::try_from(behind).unwrap();
            }
            side.start_over();
            if has_to_end || !world.alarm.enter(side, &world.pending) {
                world.table().ticked = true;
                side.start_over();
                world.alarm.enter_ticked(side);
            }
            side.start_over();
            side.wait(At::Call);
            side.wait(At::Kernel);
            world.table().interrupted = false;
            side.start_over();
            world.alarm.leave(side);
        }
        {
            let mut table = world.table();
            table.ticked = false;
            table.behind = 3;
        }
        side.start_over();
        world.alarm.stop(side);
        let mut table = world.table();
        table.at[Actor::Java as usize] = Some(At::Done);
        world.waiting.notify_one();
    }

    fn stop_handler(side: &Side) {
        let world = Arc::clone(&side.world);
        loop {
            side.start_over();
            side.wait(At::Arrive);
            {
                let mut table = world.table();
                table.signals -= 1;
                table.handling = true;
            }
            side.wait(At::Store);
            world.pending.store(1, SeqCst);
            fence(SeqCst);
            world.alarm.ask(side);
            let mut table = world.table();
            table.handling = false;
            // A handler on Java's own thread ends the call that thread sleeps in.
            if world.own_thread && table.at[Actor::Java as usize] == Some(At::Kernel) {
                table.interrupted = true;
            }
        }
    }

    type Key = (
        u8,
        bool,
        u8,
        [Option<At>; 3],
        [Vec<Seen>; 3],
        [bool; 5],
        [u8; 2],
    );

    struct Run {
        world: Arc<World>,
        threads: Vec<JoinHandle<()>>,
    }

    impl Run {
        fn start(own_thread: bool) -> Self {
            let world = Arc::new(World {
                alarm: Alarm::new(),
                pending: AtomicU8::new(0),
                table: Mutex::new(Table {
                    signals: 2,
                    ..Table::default()
                }),
                turns: Default::default(),
                waiting: Condvar::new(),
                own_thread,
            });
            let threads = ACTORS
                .map(|actor| {
                    let side = Side {
                        world: Arc::clone(&world),
                        actor,
                    };
                    thread::spawn(move || match actor {
                        Actor::Java => java(&side),
                        Actor::Signal => stop_handler(&side),
                        Actor::Helper => side.world.alarm.help(&side),
                    })
                })
                .into();
            let run = Run { world, threads };
            drop(run.settled());
            run
        }

        /// The table once every actor waits.
        fn settled(&self) -> MutexGuard<'_, Table> {
            let running =
                |table: &mut Table| table.go.is_some() || table.at.iter().any(Option::is_none);
            let (table, waited) = self
                .world
                .waiting
                .wait_timeout_while(self.world.table(), TURN_LIMIT, running)
                .unwrap();
            if waited.timed_out() {
                // A panic that holds the lock would poison it for the drop.
                drop(table);
                panic!("an actor did not come back from its turn");
            }
            table
        }

        fn at(&self, actor: Actor) -> At {
            self.settled().at[actor as usize].expect("the actor waits")
        }

        fn turns(&self) -> Vec<Turn> {
            let table = self.settled();
            let held = self.world.own_thread && table.handling;
            let java = table.at[Actor::Java as usize];
            let mut turns: Vec<Turn> = ACTORS
                .into_iter()
                .filter(|&actor| match table.at[actor as usize] {
                    Some(At::Done) => false,
                    _ if actor == Actor::Java && held => false,
                    Some(At::Kernel) => table.interrupted,
                    Some(At::Drain) => !self.world.alarm.sending.load(SeqCst),
                    Some(At::Arrive) => table.signals > 0 && java != Some(At::Done),
                    Some(At::Listen) => table.pipe,
                    _ => true,
                })
                .map(Turn::Run)
                .collect();
            if table.tick && !held {
                turns.push(Turn::Deliver);
            }
            turns
        }

        fn take(&self, turn: Turn) {
            let mut table = self.settled();
            match turn {
                Turn::Run(actor) => {
                    table.go = Some(actor);
                    self.world.turns[actor as usize].notify_one();
                }
                Turn::Deliver => {
                    table.tick = false;
                    match table.at[Actor::Java as usize] {
                        // Java is in no call before it has entered one.
                        Some(At::Step(Step::Enter | Step::EnterTicked | Step::Stop) | At::Done) => {
                            table.fault = Some("a tick reached Java outside a call");
                        }
                        Some(At::Kernel) => table.interrupted = true,
                        _ => {}
                    }
                }
            }
            drop(table);
            drop(self.settled());
        }

        /// Gives `actor` turns until it waits at `at`. Fails if it has to wait for another actor
        /// first.
        fn run_to(&self, actor: Actor, at: At) {
            for _ in 0..40 {
                assert!(self.can(Turn::Run(actor)), "{actor:?} cannot get to {at:?}");
                self.take(Turn::Run(actor));
                if self.at(actor) == at {
                    return;
                }
            }
            panic!("{actor:?} did not reach {at:?}");
        }

        fn can(&self, turn: Turn) -> bool {
            self.turns().contains(&turn)
        }

        /// What is wrong with the state the run is in.
        fn fault(&self) -> Option<&'static str> {
            let turns = self.turns();
            // A further signal is not something to count on.
            let stuck = turns.iter().all(|&turn| {
                turn == Turn::Run(Actor::Signal) && self.at(Actor::Signal) == At::Arrive
            });
            let table = self.settled();
            let java = table.at[Actor::Java as usize];
            if table.fault.is_some() || !stuck || java == Some(At::Done) {
                return table.fault;
            }
            if java != Some(At::Kernel) {
                return Some("Java waits for good outside a system call");
            }
            let wanted = table.ticked || self.world.pending.load(SeqCst) != 0;
            wanted.then_some("a call that has to end sleeps for good")
        }

        fn key(&self) -> Key {
            let table = self.settled();
            (
                self.world.alarm.call.load(SeqCst),
                self.world.alarm.sending.load(SeqCst),
                self.world.pending.load(SeqCst),
                table.at,
                table.trail.clone(),
                [
                    table.pipe,
                    table.tick,
                    table.handling,
                    table.interrupted,
                    table.ticked,
                ],
                [table.signals, table.behind],
            )
        }
    }

    impl Drop for Run {
        fn drop(&mut self) {
            self.world.table().over = true;
            self.world.turns.iter().for_each(Condvar::notify_one);
            // A failed run can leave a thread that never comes back.
            if thread::panicking() {
                return;
            }
            for thread in self.threads.drain(..) {
                let _ = thread.join();
            }
        }
    }

    /// Searches every order of turns, once from each state.
    fn every_order(own_thread: bool) {
        let mut seen = HashSet::new();
        let mut todo = vec![Vec::new()];
        let mut ends = 0;
        while let Some(mut path) = todo.pop() {
            let run = Run::start(own_thread);
            for &turn in &path {
                run.take(turn);
            }
            loop {
                let fault = run.fault();
                assert_eq!(fault, None, "after {path:?}");
                if !seen.insert(run.key()) {
                    break;
                }
                ends += usize::from(run.at(Actor::Java) == At::Done);
                let turns = run.turns();
                let Some((&next, others)) = turns.split_first() else {
                    break;
                };
                for &other in others {
                    let mut branch = path.clone();
                    branch.push(other);
                    todo.push(branch);
                }
                run.take(next);
                path.push(next);
            }
        }
        assert!(ends > 0, "some order runs to the end");
        println!("{} states", seen.len());
    }

    #[test]
    #[cfg_attr(miri, ignore = "starts threads for thousands of orders")]
    fn every_order_ends_the_call_and_lets_no_tick_out_with_the_handler_on_javas_thread() {
        every_order(true);
    }

    #[test]
    #[cfg_attr(miri, ignore = "starts threads for thousands of orders")]
    fn every_order_ends_the_call_and_lets_no_tick_out_with_the_handler_on_another_thread() {
        every_order(false);
    }

    #[test]
    fn a_tick_spent_before_the_call_is_followed_by_one_that_ends_it() {
        let run = Run::start(false);
        run.run_to(Actor::Java, At::Call);
        run.run_to(Actor::Signal, At::Arrive);
        run.run_to(Actor::Helper, At::Step(Step::Lower));
        run.take(Turn::Deliver);
        run.take(Turn::Run(Actor::Java));
        assert_eq!(run.at(Actor::Java), At::Kernel);
        assert!(!run.can(Turn::Run(Actor::Java)));
        run.run_to(Actor::Helper, At::Step(Step::Lower));
        run.take(Turn::Deliver);
        assert!(run.can(Turn::Run(Actor::Java)));
        assert_eq!(run.fault(), None);
    }

    #[test]
    fn leave_lets_no_tick_out_whether_the_helper_has_sent_it_or_is_about_to() {
        for helper_at in [Step::Tick, Step::Lower] {
            let run = Run::start(false);
            run.run_to(Actor::Java, At::Call);
            run.run_to(Actor::Signal, At::Arrive);
            run.run_to(Actor::Helper, At::Step(helper_at));
            // The signal ended the call, and Java leaves it.
            run.take(Turn::Run(Actor::Java));
            run.world.table().interrupted = true;
            run.run_to(Actor::Java, At::Drain);
            assert!(!run.can(Turn::Run(Actor::Java)), "{helper_at:?}");
            run.run_to(Actor::Helper, At::Step(Step::Raise));
            run.run_to(Actor::Java, At::Step(Step::Enter));
            assert!(!run.can(Turn::Deliver), "{helper_at:?}");
            assert_eq!(run.fault(), None);
        }
    }

    #[test]
    fn a_call_that_no_signal_reaches_makes_no_system_call() {
        struct None;
        impl Bell for None {
            fn ring(&self) {
                panic!("rang");
            }
            fn listen(&self) {
                panic!("listened");
            }
            fn rest(&self) {
                panic!("rested");
            }
            fn tick(&self) {
                panic!("ticked");
            }
            fn give_way(&self) {
                panic!("gave way");
            }
            fn take_tick(&self) {
                panic!("took a tick");
            }
        }
        let alarm = Alarm::new();
        let pending = AtomicU8::new(0);
        assert!(alarm.enter(&None, &pending));
        assert!(alarm.busy());
        alarm.leave(&None);
        assert!(!alarm.busy());
        pending.store(1, SeqCst);
        assert!(!alarm.enter(&None, &pending));
        assert!(!alarm.busy());
    }
}

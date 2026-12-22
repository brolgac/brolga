//! A signal that lands between two steps of a wait or a write. `wait_window.c` and
//! `open_window.c` put it there, so no test depends on when a signal arrives.

use std::{
    fs,
    io::{Read, Seek},
    os::fd::{AsFd, AsRawFd},
    path::PathBuf,
    process::{Command, Output, Stdio},
    time::Duration,
};

use tempfile::TempDir;

use super::{
    Log, ModalFixture, OpenWindow, Seen, Step, allow_preload, assert_same_lines, follow_steps,
    signalled_process, sorted_lines,
};
use crate::{
    common::{Compiled, dies_with_test, join_rethrowing, run_tool, spawn_in_test},
    oracle,
    terminal::{Screen, open_terminal},
    test_program,
};

const STOP_SIGNALS: [libc::c_int; 3] = [libc::SIGHUP, libc::SIGINT, libc::SIGTERM];

/// The wait-window fixture and `wait_window.c`.
struct WaitWindow {
    fixture: ModalFixture,
    _work: TempDir,
    shim: PathBuf,
}

impl WaitWindow {
    fn new() -> Self {
        let work = TempDir::new().expect("scratch dir");
        fs::write(
            work.path().join("wait_window.c"),
            include_str!("../wait_window.c"),
        )
        .expect("write the shim");
        run_tool(
            work.path(),
            "cc",
            &[
                "-shared",
                "-fPIC",
                "-O1",
                "-o",
                "wait_window.so",
                "wait_window.c",
                "-ldl",
                "-lpthread",
            ],
        );
        let shim = work.path().join("wait_window.so");
        Self {
            fixture: ModalFixture::new("WaitWindow"),
            _work: work,
            shim,
        }
    }

    /// The program compiled `how`, with the shim and `env`.
    fn command(
        &self,
        how: Compiled<'_>,
        mode: &str,
        setup: &[&str],
        env: &[(&str, &str)],
    ) -> Command {
        let mut cmd = self.fixture.command(Some(how), mode, setup);
        cmd.env("LD_PRELOAD", &self.shim)
            .env("WAIT_WINDOW_LOG", "1")
            .envs(env.iter().copied());
        allow_preload(&mut cmd);
        cmd
    }

    /// Runs it with its input held open, and nothing sent to it, until it ends. Returns what the
    /// shim recorded, and the run with those lines taken out of its standard error.
    fn run(
        &self,
        how: Compiled<'_>,
        mode: &str,
        setup: &[&str],
        env: &[(&str, &str)],
    ) -> (Vec<String>, Output) {
        let what = format!("{} {env:?}", self.fixture.what(how, mode));
        let cmd = self.command(how, mode, setup, env);
        let steps = [Step::Await("ready"), Step::AwaitEnd];
        let (stdout, mut output) =
            test_program::signalled_output(&cmd, &what, |output, input, stop, signal| {
                follow_steps(output, input, signal, stop, &steps)
            });
        output.stdout = stdout;
        take_events(output)
    }

    /// What the JVM does when `signal` finds the program in the wait of `mode`.
    fn jvm(&self, mode: &str, signal: libc::c_int) -> Output {
        let mut cmd = self.fixture.command(None, mode, &[]);
        // Longer than the test waits, so only the signal can end it.
        cmd.env("SLEEP", "600000");
        let mut steps = vec![Step::Await("ready")];
        // Time to fill the pipe. A signal that comes sooner gives the same result.
        steps.extend((mode == "flood").then_some(Step::Settle));
        steps.extend([Step::Signal(signal), Step::AwaitEnd]);
        let mut output = signalled_process(cmd, &steps, &format!("WaitWindow {mode} on the JVM"));
        assert_eq!(
            output.status.code(),
            Some(128 + signal),
            "{mode}: {output:?}"
        );
        // How much of a flood a pipe holds depends on when the signal came.
        if mode == "flood" {
            output.stdout.clear();
        }
        output
    }
}

fn take_events(mut output: Output) -> (Vec<String>, Output) {
    let text = String::from_utf8_lossy(&output.stderr).into_owned();
    let (events, rest): (Vec<&str>, Vec<&str>) =
        text.lines().partition(|line| line.starts_with("shim: "));
    output.stderr = rest
        .iter()
        .flat_map(|line| format!("{line}\n").into_bytes())
        .collect();
    let events = events
        .iter()
        .map(|line| line["shim: ".len()..].to_owned())
        .collect();
    (events, output)
}

/// The builds a signal is tried on: the JIT for `SIGTERM` alone, since it takes far longer.
fn builds(fixture: &ModalFixture, signal: libc::c_int) -> Vec<Compiled<'_>> {
    fixture.compiled(signal == libc::SIGTERM)
}

/// Asserts that a run a signal ended during a wait matches the JVM's.
fn assert_wait_parity(mode: &str, what: &str, mut native: Output, jvm: &Output) {
    match mode {
        "flood" => native.stdout.clear(),
        // Only the compiled program reports that every thread waits.
        "idle" => {
            let report = String::from_utf8_lossy(&native.stderr);
            assert!(
                report.starts_with("Deadlock: no runnable threads\n"),
                "{what}: {report}"
            );
            native.stderr.clear();
        }
        _ => {}
    }
    assert_same_lines(what, &native, jvm);
}

/// A signal that lands after the runtime's last look for one and before it waits ends the wait:
/// in a read, in a sleep, with every thread waiting for good, and in a write's wait for room.
/// The signals are blocked from the look until the wait itself unblocks them. A wait that sleeps
/// through the signal is one the shim has to end.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal before `ppoll`"
)]
fn a_signal_just_before_a_wait_runs_the_hook() {
    let program = WaitWindow::new();
    std::thread::scope(|scope| {
        let program = &program;
        let runs = ["read", "sleep", "idle", "flood"].map(|mode| {
            spawn_in_test(scope, move || {
                for signal in STOP_SIGNALS {
                    let jvm = program.jvm(mode, signal);
                    let number = signal.to_string();
                    let env = [
                        ("SLEEP", "600000"),
                        ("WAIT_WINDOW_SIGNAL", number.as_str()),
                        ("WAIT_WINDOW_RAISE", "before"),
                    ];
                    for how in builds(&program.fixture, signal) {
                        let what = format!("{} signal {signal}", program.fixture.what(how, mode));
                        let (events, output) = program.run(how, mode, &[], &env);
                        assert_eq!(
                            events,
                            [format!("raise {signal}"), "wait-interrupted".to_owned()],
                            "{what}: {output:?}"
                        );
                        assert_wait_parity(mode, &what, output, &jvm);
                    }
                }
            })
        });
        for run in runs {
            join_rethrowing(run);
        }
    });
}

/// A signal that lands as a wait ends by itself still begins the shutdown. A sleep that ran out
/// has no later look for it, so the wait has to look once more. A read that became ready is
/// looked at again by the task that waits. In both, a lost signal would let `main` reach its
/// `exit` and give the status.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal after `ppoll`"
)]
fn a_signal_as_a_wait_ends_is_not_lost() {
    let program = WaitWindow::new();
    for signal in STOP_SIGNALS {
        let number = signal.to_string();
        for (mode, ended) in [("sleep", "wait-expired"), ("read", "wait-ready")] {
            let jvm = program.jvm(mode, signal);
            let mut env = vec![
                ("SLEEP", "200"),
                ("WAIT_WINDOW_SIGNAL", number.as_str()),
                ("WAIT_WINDOW_RAISE", "after"),
            ];
            env.extend((mode == "read").then_some(("WAIT_WINDOW_INPUT", "1")));
            for how in builds(&program.fixture, signal) {
                let what = format!("{} signal {signal}", program.fixture.what(how, mode));
                let (events, output) = program.run(how, mode, &[], &env);
                assert_eq!(
                    events,
                    [ended.to_owned(), format!("raise {signal}")],
                    "{what}: {output:?}"
                );
                assert_wait_parity(mode, &what, output, &jvm);
            }
        }
    }
}

/// A read of a descriptor that is closed returns from its wait and reports the error. The JVM
/// does not leave a closed standard stream closed, so it gives no result to compare with. The
/// JIT's process gets `/dev/null` in the stream's place, so only executables are run.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library ends a wait that spins"
)]
fn a_read_of_a_closed_descriptor_reports_its_error() {
    let program = WaitWindow::new();
    let closed = ["sh", "-c", "exec \"$0\" \"$@\" <&-"];
    for how in program.fixture.compiled(false) {
        let what = program.fixture.what(how, "closed");
        let (events, output) = program.run(how, "closed", &closed, &[]);
        assert!(events.is_empty(), "{what}: {events:?}");
        assert_eq!(
            (
                String::from_utf8_lossy(&output.stdout).as_ref(),
                output.status.code()
            ),
            ("ready\nfailed: Read error\nhook\n", Some(0)),
            "{what}: {output:?}"
        );
    }
}

/// The handler puts `errno` back. A signal lands as an `open` has failed for a name that does not
/// exist, and the system refuses the timer the handler asks for, which sets `errno`. The
/// program's exception still names the open's own error.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal inside `open`"
)]
fn a_signal_handler_keeps_errno() {
    let program = OpenWindow::new();
    let missing = program.work.path().join("missing");
    let steps = [Step::Await("ready")];
    let jvm = program.run(None, &missing, &[], &steps);
    let term = libc::SIGTERM;
    let number = term.to_string();
    let env = [
        ("OPEN_WINDOW_SIGNAL", number.as_str()),
        ("OPEN_WINDOW_MODE", "failed"),
        ("OPEN_WINDOW_REFUSE", "arm"),
        ("OPEN_WINDOW_LOG", "1"),
    ];
    for how in program.fixture.compiled(true) {
        let what = program.fixture.what(how, "failed");
        let run = Log::read(program.run(Some(how), &missing, &env, &steps));
        assert_eq!(sorted_lines(&run.output), sorted_lines(&jvm), "{what}");
        assert_eq!(run.output.status.code(), Some(128 + term), "{what}");
        assert_eq!(run.count(Seen::Signal), 1, "{what}");
        assert_eq!(run.count(Seen::ArmRefused), 1, "{what}");
    }
}

/// Returns once no process holds the program's side of the terminal, leaving its output unread.
fn await_hang_up(controller: &impl AsFd) {
    let mut hang_up = libc::pollfd {
        fd: controller.as_fd().as_raw_fd(),
        events: 0,
        revents: 0,
    };
    // SAFETY: One live `pollfd`.
    let ready = unsafe { libc::poll(&mut hang_up, 1, 60_000) };
    assert_eq!(ready, 1, "the program did not end");
}

/// Reads the terminal up to the line `ready`, sends `signal` if one is given once the program has
/// had time to fill the terminal, and reads no more. A signal that comes sooner gives the same
/// result.
fn drive_unread(
    controller: impl Read + AsFd,
    signal: Option<libc::c_int>,
    send: &dyn Fn(libc::c_int),
) {
    let mut screen = Screen::new(controller);
    screen.wait_for("ready\r\n");
    if let Some(signal) = signal {
        std::thread::sleep(Duration::from_millis(300));
        send(signal);
    }
    await_hang_up(screen.output());
}

/// The status and standard error of the JVM, signalled while its standard output is a terminal
/// that nothing reads.
fn jvm_on_unread_terminal(program: &WaitWindow, signal: libc::c_int) -> (Option<i32>, String) {
    let (controller, terminal) = open_terminal();
    let mut errors = tempfile::tempfile().expect("a file for standard error");
    let mut command = program.fixture.command(None, "flood", &[]);
    command
        .stdin(Stdio::null())
        .stdout(Stdio::from(terminal))
        .stderr(Stdio::from(errors.try_clone().expect("share the file")));
    dies_with_test(&mut command);
    let mut command = oracle::Java::wrap(command);
    let child = command.spawn().expect("failed to run java");
    // The terminal hangs up only once nobody holds the program's side.
    drop(command);
    let pid = i32::try_from(child.id()).expect("a process id");
    // SAFETY: `kill` reads no memory, and the child is not yet waited for.
    let send = |signal| assert_eq!(unsafe { libc::kill(pid, signal) }, 0);
    drive_unread(fs::File::from(controller), Some(signal), &send);
    let status = match child.wait_or_hang().expect("java") {
        Ok(status) => status,
        Err(hang) => panic!("{hang}"),
    };
    errors.rewind().expect("read standard error again");
    let mut text = String::new();
    errors.read_to_string(&mut text).expect("standard error");
    (status.code(), text)
}

/// A signal stops a program that writes to a terminal nothing reads, and its hook runs. Once with
/// a terminal that fills and a signal from the test, and once with the signal just before a
/// `write` that waits, on a terminal whose output the shim has stopped. Such a write moves nothing
/// and only the timer can end it.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal before `write`"
)]
fn a_signal_stops_a_program_writing_to_a_full_terminal_as_on_openjdk() {
    let program = WaitWindow::new();
    for signal in STOP_SIGNALS {
        let jvm = jvm_on_unread_terminal(&program, signal);
        assert_eq!(jvm, (Some(128 + signal), "hook\n".to_owned()));
        let number = signal.to_string();
        let stopped = [
            ("WAIT_WINDOW_SIGNAL", number.as_str()),
            ("WAIT_WINDOW_STOP", "1"),
        ];
        let raised = [
            "stopped".to_owned(),
            format!("raise {signal}"),
            "write-interrupted".to_owned(),
        ];
        for how in builds(&program.fixture, signal) {
            for (env, sent, expected) in [
                (&[][..], Some(signal), &[][..]),
                (&stopped[..], None, &raised[..]),
            ] {
                let what = format!("{} {env:?}", program.fixture.what(how, "flood"));
                let cmd = program.command(how, "flood", &[], env);
                let (controller, terminal) = open_terminal();
                let ((), output) = test_program::terminal_output(
                    &cmd,
                    &what,
                    controller,
                    terminal,
                    |screen, send| drive_unread(screen, sent, send),
                );
                let (events, output) = take_events(output);
                assert_eq!(events, expected, "{what}: {output:?}");
                let stderr = String::from_utf8_lossy(&output.stderr).into_owned();
                assert_eq!((output.status.code(), stderr), jvm, "{what}");
            }
        }
    }
}

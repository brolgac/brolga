//! The waits and writes of macOS, run on Linux by a runtime built with them. `write_window.c`,
//! `wait_window.c` and `open_window.c` stand in front of the calls they make there.

use std::{
    fs,
    os::fd::{AsRawFd, OwnedFd},
    path::Path,
    process::Output,
};

use tempfile::TempDir;

use super::{
    STOP_SIGNALS, WaitWindow, read_of_a_closed_descriptor, signal_as_waits_end,
    signal_just_before_waits, signals_stop_a_writer_to_a_full_terminal, switch_while_a_write_waits,
};
use crate::{
    common::{assert_same_output, join_rethrowing, spawn_in_test},
    platform::on_linux,
    runtime::{
        Log, ModalFixture, OpenWindow, Seen, Step, Waits, WriteRun, WriteWindow, allow_preload,
        assert_same_lines, follow_steps, hooked_programs_write_to_an_inherited_file,
        signalled_process, signalled_process_over, signals_stop_a_writer_to_a_full_socket,
        signals_stop_hooked_programs, sorted_lines, without_the_large_write,
    },
    test_program,
};

#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal before `pselect`"
)]
fn a_signal_just_before_a_wait_runs_the_hook() {
    // A write that fills a pipe waits inside `write` here, and has tests of its own.
    signal_just_before_waits(
        &WaitWindow::on(Waits::Macos),
        &[
            ("read", "wait fd 0 in"),
            ("sleep", "wait none timed"),
            ("idle", "wait none unlimited"),
        ],
    );
}

#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal after `pselect`"
)]
fn a_signal_as_a_wait_ends_is_not_lost() {
    signal_as_waits_end(&WaitWindow::on(Waits::Macos));
}

#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library ends a wait that spins"
)]
fn a_read_of_a_closed_descriptor_reports_its_error() {
    read_of_a_closed_descriptor(&WaitWindow::on(Waits::Macos));
}

/// The handler wakes the alarm's helper with a `write`, which the shim has leave `errno` set.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal inside `open`"
)]
fn a_signal_handler_keeps_errno() {
    let program = OpenWindow::on(Waits::Macos);
    let missing = program.work.path().join("missing");
    let steps = [Step::Await("ready")];
    let jvm = program.run(None, &missing, &[], &steps);
    assert!(jvm.status.success() && jvm.stderr.is_empty(), "{jvm:?}");
    let term = libc::SIGTERM;
    let number = term.to_string();
    let env = [
        ("OPEN_WINDOW_SIGNAL", number.as_str()),
        ("OPEN_WINDOW_MODE", "failed"),
        ("OPEN_WINDOW_LOG", "1"),
    ];
    for how in program.fixture.compiled(false) {
        let what = program.fixture.what(how, "failed");
        let run = Log::read(program.run(Some(how), &missing, &env, &steps));
        assert_eq!(sorted_lines(&run.output), sorted_lines(&jvm), "{what}");
        assert_eq!(String::from_utf8_lossy(&run.output.stderr), "", "{what}");
        assert_eq!(run.output.status.code(), Some(128 + term), "{what}");
        assert_eq!(run.count(Seen::Signal), 1, "{what}");
        assert_eq!(run.count(Seen::Rang), 1, "{what}");
    }
}

#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal before `write`"
)]
fn a_signal_stops_a_program_writing_to_a_full_terminal_as_on_openjdk() {
    signals_stop_a_writer_to_a_full_terminal(&WaitWindow::on(Waits::Macos));
}

/// The ticks the shim sleeps through come before the `open` of a FIFO, so only a later one ends
/// it. A program that starts with the tick's signal blocked unblocks it.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal inside `open`"
)]
fn a_signal_just_before_an_open_ends_its_wait() {
    let program = OpenWindow::on(Waits::Macos);
    let missing = program.work.path().join("missing");
    let steps = [Step::Await("ready")];
    for signal in STOP_SIGNALS {
        let number = signal.to_string();
        for (mode, path) in [("window", &program.fifo), ("enoent", &missing)] {
            let env = [
                ("OPEN_WINDOW_SIGNAL", number.as_str()),
                ("OPEN_WINDOW_MODE", mode),
                ("OPEN_WINDOW_LOG", "1"),
            ];
            // An open of a name that does not exist fails here as the signal lands, which the
            // JVM's run does not reach, so its open is left to end by itself.
            let jvm =
                (mode == "window").then(|| Log::read(program.run(None, path, &env, &steps)).output);
            for blocked in [&[][..], &["--block-signal=URG"]] {
                for how in program.fixture.compiled(false) {
                    let what = format!(
                        "{} {blocked:?} signal {signal}",
                        program.fixture.what(how, mode)
                    );
                    let run = Log::read(program.run_from(how, path, blocked, &env, &steps));
                    assert_eq!(run.count(Seen::Signal), 1, "{what}");
                    match &jvm {
                        Some(jvm) => {
                            assert_same_output(&what, &run.output, jvm);
                            run.assert_order(
                                &[(Seen::Signal, signal), (Seen::Enter, 0), (Seen::Marker, 0)],
                                &what,
                            );
                        }
                        None => {
                            let stdout = String::from_utf8_lossy(&run.output.stdout);
                            assert!(stdout.contains("(No such file or directory)"), "{what}");
                            assert_eq!(run.output.status.code(), Some(128 + signal), "{what}");
                        }
                    }
                }
            }
        }
    }
}

#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "Linux only: a runtime with the waits of macOS runs on Linux here"
)]
fn signals_stop_a_program_with_hooks_as_on_openjdk() {
    signals_stop_hooked_programs(&ModalFixture::on("Signals", Waits::Macos));
}

#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "Linux only: a runtime with the waits of macOS runs on Linux here"
)]
fn a_signal_stops_a_program_writing_to_a_full_socket_as_on_openjdk() {
    signals_stop_a_writer_to_a_full_socket(&ModalFixture::on("Signals", Waits::Macos));
}

#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "Linux only: a runtime with the waits of macOS runs on Linux here"
)]
fn a_program_with_a_hook_writes_to_an_inherited_file() {
    hooked_programs_write_to_an_inherited_file(&ModalFixture::on("Signals", Waits::Macos));
}

/// A signal that lands between a write's look for one and the `write` that waits runs the hook
/// with no second signal.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal before `write`"
)]
fn a_signal_just_before_a_blocking_write_runs_the_hook() {
    let program = WriteWindow::on(Waits::Macos);
    for signal in STOP_SIGNALS {
        let number = signal.to_string();
        let steps = [Step::Await("ready"), Step::Signal(signal)];
        for target in ["out", "file"] {
            let jvm = program.jvm("held", target, &steps);
            let env = [
                ("TARGET", target),
                ("WRITE_WINDOW_SIGNAL", number.as_str()),
                ("WRITE_WINDOW_RAISE", "write"),
                ("WRITE_WINDOW_HOLD", "1"),
            ];
            for how in program.fixture.compiled(false) {
                let what = format!("{} {env:?}", program.fixture.what(how, "held"));
                let run = program.run(how, "held", &env, &[]);
                assert_same_lines(&what, &run.output, &jvm);
                assert_eq!(run.count("raise"), 1, "{what}: {:?}", run.events);
                assert_eq!(run.count("interrupted"), 1, "{what}: {:?}", run.events);
                assert_eq!(run.count("stalled"), 0, "{what}: {:?}", run.events);
            }
        }
    }
}

/// A write that waits is ended during every shutdown, whether a signal, `System.exit` or the end
/// of the last thread began it, and whether a hook or a daemon writes.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library raises the signal before `write`"
)]
fn every_blocked_write_of_a_shutdown_is_ended() {
    let program = WriteWindow::on(Waits::Macos);
    let term = [Step::Await("ready"), Step::Signal(libc::SIGTERM)];
    let ignored: &[&str] = &["--ignore-signal=HUP,INT,TERM"];
    for (mode, setup, steps) in [
        ("later", &[][..], &term[..]),
        ("exit", &[], &[]),
        ("exit", ignored, &[]),
        ("natural", &[], &[]),
        ("hookwriter", &[], &term),
    ] {
        let jvm = program.jvm(mode, "out", steps);
        let env = [("WRITE_WINDOW_HOLD", "1")];
        for how in program.fixture.compiled(false) {
            let what = format!("{} {setup:?}", program.fixture.what(how, mode));
            let run = program.run_from(how, mode, setup, &env, steps);
            assert_same_lines(&what, &run.output, &jvm);
            assert_eq!(run.count("held"), 1, "{what}: {:?}", run.events);
            assert_eq!(run.count("interrupted"), 1, "{what}: {:?}", run.events);
            assert_eq!(run.count("stalled"), 0, "{what}: {:?}", run.events);
        }
    }
}

/// What a run of the mode `largeheld` prints: the large write, whole, and only then the hook's
/// lines. The JVM gives the bytes, from the run that writes them and ends.
fn large_then_hook(program: &WriteWindow) -> Vec<u8> {
    let mut expected = b"ready\n".to_vec();
    expected.extend(program.jvm("large", "out", &[]).stdout);
    expected
}

/// Runs the large write with a signal that lands in its first `write`, which moves nothing.
fn large_write_with_a_signal_pending(
    program: &WriteWindow,
    target: &str,
    more: &[(&str, &str)],
    check: impl Fn(&str, &WriteRun),
) {
    let number = libc::SIGTERM.to_string();
    let mut env = vec![
        ("TARGET", target),
        ("WRITE_WINDOW_SIGNAL", number.as_str()),
        ("WRITE_WINDOW_RAISE", "write"),
        ("WRITE_WINDOW_EINTR", "1"),
    ];
    env.extend_from_slice(more);
    let expected = large_then_hook(program);
    for how in program.fixture.compiled(false) {
        let what = format!("{} {env:?}", program.fixture.what(how, "largeheld"));
        let run = program.run(how, "largeheld", &env, &[]);
        assert_eq!(
            String::from_utf8_lossy(&run.output.stdout),
            String::from_utf8_lossy(&expected),
            "{what}: {:?}",
            run.events
        );
        assert_eq!(
            run.output.status.code(),
            Some(128 + libc::SIGTERM),
            "{what}"
        );
        assert_eq!(run.count("raise"), 1, "{what}: {:?}", run.events);
        check(&what, &run);
    }
}

/// A pending signal cuts nothing while the pipe has room: the whole write goes before the hook
/// runs, though the hook prints to the same pipe.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library stands in for `write`"
)]
fn a_write_with_room_goes_on_while_a_signal_is_pending() {
    let program = WriteWindow::on(Waits::Macos);
    large_write_with_a_signal_pending(&program, "file", &[], |what, run| {
        assert_eq!(run.writes(), ["wrote 512"; 24], "{what}: {:?}", run.events);
    });
}

/// A write that moves less than it was offered goes on from the count it returned. Standard
/// output's monitor keeps the hook's line behind the write.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library stands in for `write`"
)]
fn a_write_goes_on_from_the_count_the_call_returned() {
    let program = WriteWindow::on(Waits::Macos);
    let short = [("WRITE_WINDOW_SHORT", "100")];
    large_write_with_a_signal_pending(&program, "out", &short, |what, run| {
        let short_writes = run.writes().iter().filter(|w| **w == "wrote 100").count();
        assert_eq!(short_writes, 122, "{what}: {:?}", run.events);
    });
}

/// A datagram socket that has room only once a hook has run gets one message, when a tick ends a
/// write that began during the shutdown.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library stands in for `write`"
)]
fn a_tick_does_not_split_a_datagram() {
    let program = WriteWindow::on(Waits::Macos);
    let term = [Step::Await("ready"), Step::Signal(libc::SIGTERM)];
    let jvm = without_the_large_write(program.jvm("largelater", "file", &term));
    let env = [("TARGET", "file"), ("WRITE_WINDOW_DGRAM", "open")];
    for how in program.fixture.compiled(false) {
        let what = program.fixture.what(how, "largelater");
        let run = program.run(how, "largelater", &env, &term);
        assert_same_lines(&what, &run.output, &jvm);
        assert_eq!(run.count("stalled"), 0, "{what}: {:?}", run.events);
        run.assert_order(&what, &["interrupted", "hook", "wrote 12288"]);
        assert_eq!(
            run.messages(),
            ["message 12288"],
            "{what}: {:?}",
            run.events
        );
    }
}

/// And when the signal lands just before the write of one that began with no signal.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library stands in for `write`"
)]
fn a_signal_does_not_split_a_datagram() {
    let program = WriteWindow::on(Waits::Macos);
    for signal in STOP_SIGNALS {
        let number = signal.to_string();
        let steps = [Step::Await("ready"), Step::Signal(signal)];
        let jvm = without_the_large_write(program.jvm("largeheld", "file", &steps));
        let env = [
            ("TARGET", "file"),
            ("WRITE_WINDOW_SIGNAL", number.as_str()),
            ("WRITE_WINDOW_RAISE", "write"),
            ("WRITE_WINDOW_DGRAM", "open"),
        ];
        for how in program.fixture.compiled(false) {
            let what = format!("{} {env:?}", program.fixture.what(how, "largeheld"));
            let run = program.run(how, "largeheld", &env, &[]);
            assert_same_lines(&what, &run.output, &jvm);
            assert_eq!(run.count("raise"), 1, "{what}: {:?}", run.events);
            assert_eq!(run.count("stalled"), 0, "{what}: {:?}", run.events);
            let raised = format!("raise {signal}");
            run.assert_order(&what, &[&raised, "interrupted", "hook", "wrote 12288"]);
            assert_eq!(
                run.messages(),
                ["message 12288"],
                "{what}: {:?}",
                run.events
            );
        }
    }
}

/// Runs `NonblockingWrite` with a standard output that does not block and is read only once the
/// program has ended.
fn on_a_nonblocking_pipe(fixture: &ModalFixture, mode: &str) -> Vec<(String, Output)> {
    let channel = || {
        let (output, input) = std::io::pipe().expect("stdout pipe");
        // SAFETY: `F_SETFL` changes only the flags of the pipe's write end.
        let set = unsafe { libc::fcntl(input.as_raw_fd(), libc::F_SETFL, libc::O_NONBLOCK) };
        assert_eq!(set, 0, "make the pipe nonblocking");
        (OwnedFd::from(output), OwnedFd::from(input))
    };
    let steps = [Step::AwaitEnd];
    let (output, child_output) = channel();
    let what = format!("{mode} on the JVM");
    let jvm = signalled_process_over(
        fixture.command(None, mode, &[]),
        fs::File::from(output),
        child_output,
        &steps,
        &what,
    );
    let mut runs = vec![(what, jvm)];
    for how in fixture.compiled(false) {
        let what = fixture.what(how, mode);
        let cmd = fixture.command(Some(how), mode, &[]);
        let (stdout, mut actual) = test_program::signalled_output_over(
            &cmd,
            &what,
            channel(),
            |output, input, stop, signal| follow_steps(output, input, signal, stop, &steps),
        );
        actual.stdout = stdout;
        runs.push((what, actual));
    }
    runs
}

/// A pipe that does not block takes what it holds and then fails the write, before a shutdown
/// and during one, as on the JVM.
#[test]
fn a_nonblocking_pipe_fails_a_write_that_has_no_room() {
    let fixture = ModalFixture::on("NonblockingWrite", Waits::Macos);
    for mode in ["before", "during"] {
        let runs = on_a_nonblocking_pipe(&fixture, mode);
        let (_, jvm) = &runs[0];
        assert!(
            String::from_utf8_lossy(&jvm.stderr).contains("Resource temporarily unavailable"),
            "{jvm:?}"
        );
        for (what, actual) in &runs[1..] {
            assert_same_output(what, actual, jvm);
        }
    }
}

/// A program that cannot have its alarm says which call failed, and does not start.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library refuses `pipe` and `pthread_create`"
)]
fn a_refused_pipe_or_thread_stops_the_program_before_it_starts() {
    let program = WaitWindow::on(Waits::Macos);
    for (refused, call) in [("pipe", "pipe"), ("thread", "pthread_create")] {
        for how in program.fixture.compiled(false) {
            let what = program.fixture.what(how, refused);
            let mut cmd = program.fixture.command(Some(how), "sleep", &[]);
            cmd.env("LD_PRELOAD", &program.shim)
                .env("WAIT_WINDOW_REFUSE", refused);
            allow_preload(&mut cmd);
            let output = signalled_process(cmd, &[], &what);
            let stderr = String::from_utf8_lossy(&output.stderr);
            let line = format!(
                "Error: cannot start the thread that ends blocked calls at a signal: {call}: "
            );
            assert!(
                stderr.starts_with(&line) && stderr.lines().count() == 1,
                "{what}: {stderr}"
            );
            assert_eq!(output.status.code(), Some(1), "{what}");
            assert!(output.stdout.is_empty(), "{what}: {output:?}");
        }
    }
}

/// The lines of `DrainedWrite` run `how`, with a FIFO of its own.
fn drained(
    fixture: &ModalFixture,
    how: Option<crate::common::Compiled<'_>>,
    mode: &str,
    writer: &str,
    setup: &[&str],
    what: &str,
) -> Output {
    let work = TempDir::new().expect("scratch dir");
    let fifo = work.path().join("fifo");
    make_fifo(&fifo);
    let mut cmd = fixture.command(how, mode, setup);
    cmd.env("WRITER", writer).env("FIFO", &fifo);
    let steps = if mode == "signal" {
        &[Step::Await("ready"), Step::Signal(libc::SIGTERM)][..]
    } else {
        &[]
    };
    signalled_process(cmd, steps, what)
}

fn make_fifo(path: &Path) {
    let path =
        std::ffi::CString::new(path.to_str().expect("a UTF-8 path")).expect("a path holds no NUL");
    // SAFETY: `path` is a C string.
    let made = unsafe { libc::mkfifo(path.as_ptr(), 0o600) };
    assert_eq!(made, 0, "mkfifo: {}", std::io::Error::last_os_error());
}

/// A write into a full pipe that only another hook reads ends, whoever writes and however the
/// shutdown began, with every byte there once and in order. It holds with Linux's writes too.
#[test]
fn a_hooks_write_that_another_hook_drains_ends() {
    let fixtures = [Waits::Host, Waits::Macos].map(|waits| ModalFixture::on("DrainedWrite", waits));
    let ignored: &[&str] = &["--ignore-signal=HUP,INT,TERM"];
    std::thread::scope(|scope| {
        let fixtures = &fixtures;
        let runs = [
            ("exit", "hook", &[][..]),
            ("exit", "hook", ignored),
            ("natural", "hook", &[]),
            ("signal", "hook", &[]),
            ("exit", "daemon", &[]),
            ("natural", "daemon", &[]),
            ("signal", "daemon", &[]),
            ("signal", "main", &[]),
        ]
        .into_iter()
        .filter(|(_, _, setup)| {
            setup.is_empty()
                || on_linux(
                    "needs a macOS port: GNU `env` ignores or blocks a signal for the program",
                )
        })
        .map(|(mode, writer, setup)| {
            spawn_in_test(scope, move || {
                let what = format!("{mode} {writer} {setup:?}");
                let jvm = drained(&fixtures[0], None, mode, writer, setup, &what);
                for fixture in fixtures {
                    for how in fixture.compiled(false) {
                        let what = format!("{} {writer} {setup:?}", fixture.what(how, mode));
                        let actual = drained(fixture, Some(how), mode, writer, setup, &what);
                        assert_same_lines(&what, &actual, &jvm);
                    }
                }
            })
        });
        for run in runs.collect::<Vec<_>>() {
            join_rethrowing(run);
        }
    });
}

/// A write that has room keeps the turn, so another hook's line does not land inside it.
#[test]
fn a_hooks_line_that_has_room_is_not_split() {
    let fixture = ModalFixture::on("LongHookLines", Waits::Macos);
    let run = |how, what: &str| signalled_process(fixture.command(how, "natural", &[]), &[], what);
    let jvm = run(None, "LongHookLines");
    for how in fixture.compiled(false) {
        let what = fixture.what(how, "natural");
        assert_same_lines(&what, &run(Some(how), &what), &jvm);
    }
}

/// A write cut by a signal that stops nothing keeps the turn, as a waiting write does on Linux.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library stands in for `write`"
)]
fn a_write_cut_before_a_shutdown_keeps_the_turn() {
    let program = WriteWindow::on(Waits::Macos);
    let fixture = ModalFixture::on("LineBesideThread", Waits::Macos);
    let urgent = libc::SIGURG.to_string();
    let jvm = signalled_process(
        fixture.command(None, "natural", &[]),
        &[],
        "LineBesideThread",
    );
    for how in fixture.compiled(false) {
        let what = fixture.what(how, "natural");
        let mut cmd = fixture.command(Some(how), "natural", &[]);
        cmd.env("LD_PRELOAD", &program.shim)
            .env("WRITE_WINDOW_LOG", "1")
            .env("WRITE_WINDOW_SIGNAL", &urgent)
            .env("WRITE_WINDOW_RAISE", "write")
            .env("WRITE_WINDOW_EINTR", "1")
            .env("WRITE_WINDOW_SHORT", "100");
        allow_preload(&mut cmd);
        let run = signalled_process(cmd, &[], &what);
        let events = String::from_utf8_lossy(&run.stderr);
        assert!(events.contains("shim: faked-eintr"), "{what}: {events}");
        assert_eq!(run.status.code(), jvm.status.code(), "{what}");
        assert_eq!(sorted_lines(&run), sorted_lines(&jvm), "{what}");
    }
}

/// A hook's write waits for room, and another process makes the descriptor non-blocking. The write
/// goes on as far as the next room takes it and then fails, as on the JVM.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library switches the flag before `pselect`"
)]
fn a_descriptor_switched_while_a_hooks_write_waits_fails_at_the_next_wait() {
    let program = WaitWindow::with("WriteWithoutRoom", Waits::Macos);
    for (what, events) in switch_while_a_write_waits(&program, "inHook", 5) {
        assert_eq!(
            events.first().map(String::as_str),
            Some("wait fd 1 out"),
            "{what}"
        );
    }
}

/// A write that finds no room waits for it before it writes, so no `write` has to be ended.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: an `LD_PRELOAD` library stands in for `write`"
)]
fn a_write_with_no_room_waits_before_it_writes() {
    let program = WriteWindow::on(Waits::Macos);
    let fixture = ModalFixture::on("DrainedWrite", Waits::Macos);
    for how in fixture.compiled(false) {
        let what = fixture.what(how, "exit");
        let work = TempDir::new().expect("scratch dir");
        let fifo = work.path().join("fifo");
        make_fifo(&fifo);
        let mut cmd = fixture.command(Some(how), "exit", &[]);
        cmd.env("WRITER", "hook")
            .env("FIFO", &fifo)
            .env("LD_PRELOAD", &program.shim)
            .env("WRITE_WINDOW_LOG", "1");
        allow_preload(&mut cmd);
        let output = signalled_process(cmd, &[], &what);
        let events = String::from_utf8_lossy(&output.stderr);
        assert_eq!(output.status.code(), Some(0), "{what}: {events}");
        // As many pieces as the bytes fill, each made once and ended by nothing.
        assert_eq!(
            events.matches("shim: wrote 512\n").count(),
            512,
            "{what}: {events}"
        );
        assert!(!events.contains("shim: interrupted"), "{what}: {events}");
    }
}

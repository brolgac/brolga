//! A thread that waits for the console, a pipe or a FIFO lets the others run, in a program with
//! no shutdown hook.
//!
//! The fixture `BlockedDescriptor` ticks beside the waiting thread. Each case gives the waiting
//! call what it waits for only after ticks have arrived, and runs the same steps against the JVM.

use std::{
    ffi::CString,
    fs::{File, OpenOptions},
    io::{BufRead, BufReader, Read, Write},
    os::{
        fd::{AsRawFd, FromRawFd, OwnedFd},
        unix::{
            ffi::OsStrExt,
            net::{UnixDatagram, UnixStream},
            process::{CommandExt, ExitStatusExt},
        },
    },
    path::Path,
    process::{Child, ChildStdout, Command, Stdio},
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
        mpsc,
    },
    time::{Duration, Instant},
};

use brolgac::OptConfig;
use tempfile::TempDir;

use super::{allow_preload, tasks::TaskProgram};
use crate::common::{dies_with_test, test_build, without_optimizer};

/// What the harness does next.
#[derive(Clone, Copy)]
enum Step {
    /// Waits for the line on standard error.
    Line(&'static str),
    /// Waits for ticks that arrive from now on.
    Ticks,
    Write(&'static str),
    CloseStdin,
    /// Starts to read standard output, which nothing has read.
    DrainStdout,
    CloseStdout,
    OpenFifoWriter,
    OpenFifoReader,
    FifoWrite(&'static str),
    /// Starts to read the FIFO.
    DrainFifo,
    CloseFifo,
    Terminate,
    /// Waits for the program to end.
    Ended,
    /// Sees that no tick arrives, as none can while one call holds every thread.
    Quiet,
    /// Gives the program time to reach a call, where ticks cannot show that it has.
    Pause,
}

use Step::{
    CloseFifo, CloseStdin, CloseStdout, DrainFifo, DrainStdout, Ended, FifoWrite, Line,
    OpenFifoReader, OpenFifoWriter, Pause, Quiet, Terminate, Ticks, Write as Send,
};

/// What a run left behind.
#[derive(Debug, PartialEq)]
struct Run {
    status: (Option<i32>, Option<i32>),
    /// Standard error without the ticks.
    said: Vec<String>,
    stdout: Vec<u8>,
    fifo: Vec<u8>,
}

/// What the program gets as standard input.
enum Input {
    Pipe,
    /// One end of a socket pair. The harness keeps the other.
    Socket,
    Fifo,
    /// A FIFO that holds these bytes before the program starts.
    FilledFifo(&'static str),
    /// A pipe whose read end does not block.
    Nonblocking,
    /// A pipe, for a program that may have 256 descriptors.
    FewDescriptors,
}

const PATIENCE: Duration = Duration::from_secs(60);

fn mkfifo(path: &Path) {
    let path = CString::new(path.as_os_str().as_bytes()).expect("no NUL in a temporary path");
    // SAFETY: A C string.
    assert_eq!(unsafe { libc::mkfifo(path.as_ptr(), 0o600) }, 0);
}

/// Output of a program, which ends when its other end closes or, once the program has ended, when
/// nothing is left in it.
///
/// On macOS the standard library makes a pipe and then marks it close-on-exec. A program that
/// another test starts in between keeps the pipe open for as long as it runs.
struct Output<R> {
    from: R,
    ended: Arc<AtomicBool>,
}

impl<R: Read + AsRawFd> Read for Output<R> {
    fn read(&mut self, into: &mut [u8]) -> std::io::Result<usize> {
        loop {
            // Asked before the poll, which then sees everything the program wrote.
            let ended = self.ended.load(Ordering::Acquire);
            let mut ready = libc::pollfd {
                fd: self.from.as_raw_fd(),
                events: libc::POLLIN,
                revents: 0,
            };
            // SAFETY: One entry, whose descriptor `from` holds open.
            match unsafe { libc::poll(&raw mut ready, 1, 50) } {
                0 if ended => return Ok(0),
                0 => {}
                1 => return self.from.read(into),
                _ => return Err(std::io::Error::last_os_error()),
            }
        }
    }
}

struct Harness {
    child: Child,
    what: String,
    lines: mpsc::Receiver<String>,
    said: Vec<String>,
    /// When what the harness waits for now has taken too long. Ticks keep coming meanwhile.
    until: Instant,
    /// Set once the program has ended, for its [`Output`].
    ended: Arc<AtomicBool>,
}

impl Harness {
    /// Reads the standard error of `child`, which has to be a pipe.
    fn new(mut child: Child, what: String) -> Self {
        let ended = Arc::new(AtomicBool::new(false));
        let stderr = Output {
            from: child.stderr.take().expect("piped"),
            ended: Arc::clone(&ended),
        };
        let (send, lines) = mpsc::channel();
        std::thread::spawn(move || {
            for line in BufReader::new(stderr).lines() {
                if send.send(line.expect("standard error is UTF-8")).is_err() {
                    break;
                }
            }
        });
        Self {
            child,
            what,
            lines,
            said: Vec::new(),
            until: Instant::now() + PATIENCE,
            ended,
        }
    }

    /// Starts to read what the program writes to `from`.
    fn drain(
        &self,
        from: impl Read + AsRawFd + std::marker::Send + 'static,
    ) -> mpsc::Receiver<Vec<u8>> {
        let mut from = Output {
            from,
            ended: Arc::clone(&self.ended),
        };
        let (done, all) = mpsc::channel();
        std::thread::spawn(move || {
            let mut bytes = Vec::new();
            from.read_to_end(&mut bytes).expect("read to the end");
            done.send(bytes).ok();
        });
        all
    }

    fn line(&mut self) -> String {
        let left = self.until.saturating_duration_since(Instant::now());
        let line = if left.is_zero() {
            Err(mpsc::RecvTimeoutError::Timeout)
        } else {
            self.lines.recv_timeout(left)
        };
        let line = line.unwrap_or_else(|e| {
            self.child.kill().ok();
            panic!("{}: no line ({e}), after {:?}", self.what, self.said)
        });
        if line != "tick" {
            self.said.push(line.clone());
        }
        line
    }

    /// Takes the lines until standard error ends, which is when the program does.
    fn finish(&mut self) {
        loop {
            let left = self.until.saturating_duration_since(Instant::now());
            if self
                .child
                .try_wait()
                .expect("ask for the program")
                .is_some()
            {
                self.ended.store(true, Ordering::Release);
            }
            match self.lines.recv_timeout(left.min(Duration::from_millis(50))) {
                Ok(line) if line == "tick" && !left.is_zero() => {}
                Ok(line) if line != "tick" => self.said.push(line),
                Err(mpsc::RecvTimeoutError::Timeout) if !left.is_zero() => {}
                Err(mpsc::RecvTimeoutError::Disconnected) => break,
                _ => {
                    self.child.kill().ok();
                    panic!("{}: still running, after {:?}", self.what, self.said);
                }
            }
        }
    }
}

fn run(mut command: Command, what: &str, input: Input, steps: &[Step]) -> Run {
    let folder = TempDir::new().expect("a folder for the FIFO");
    let fifo = folder.path().join("fifo");
    mkfifo(&fifo);
    command.arg(&fifo);
    let mut socket = None;
    let mut input_writer: Option<Box<dyn Write>> = None;
    match input {
        Input::Pipe => {
            command.stdin(Stdio::piped());
        }
        Input::FewDescriptors => {
            command.stdin(Stdio::piped());
            // SAFETY: `setrlimit` may be called between a fork and an exec.
            unsafe {
                command.pre_exec(|| {
                    let few = libc::rlimit {
                        rlim_cur: 256,
                        rlim_max: 256,
                    };
                    match libc::setrlimit(libc::RLIMIT_NOFILE, &few) {
                        0 => Ok(()),
                        _ => Err(std::io::Error::last_os_error()),
                    }
                });
            }
        }
        Input::Socket => {
            let (ours, theirs) = UnixStream::pair().expect("a socket pair");
            socket = Some(ours.try_clone().expect("a second handle"));
            input_writer = Some(Box::new(ours));
            command.stdin(Stdio::from(OwnedFd::from(theirs)));
        }
        Input::Fifo | Input::FilledFifo(_) => {
            let path = folder.path().join("input");
            mkfifo(&path);
            // Both ends at once does not wait (fifo(7)), and then each end opens at once.
            let both = OpenOptions::new()
                .read(true)
                .write(true)
                .open(&path)
                .expect("open both ends");
            let reader = File::open(&path).expect("open the reader");
            input_writer = Some(Box::new(
                OpenOptions::new()
                    .write(true)
                    .open(&path)
                    .expect("open the writer"),
            ));
            drop(both);
            if let Input::FilledFifo(text) = input {
                let writer = input_writer.as_mut().expect("just opened");
                writer.write_all(text.as_bytes()).expect("fill the FIFO");
            }
            command.stdin(Stdio::from(reader));
        }
        Input::Nonblocking => {
            let (reader, writer) = std::io::pipe().expect("a pipe");
            // SAFETY: An open descriptor that this function owns.
            let set = unsafe { libc::fcntl(reader.as_raw_fd(), libc::F_SETFL, libc::O_NONBLOCK) };
            assert_eq!(set, 0);
            input_writer = Some(Box::new(writer));
            command.stdin(Stdio::from(reader));
        }
    }
    let mut child = dies_with_test(&mut command)
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .expect("start the program");
    // `command` holds the child's standard input, which would keep its other end open.
    drop(command);
    if let Some(stdin) = child.stdin.take() {
        input_writer = Some(Box::new(stdin));
    }
    let mut stdout: Option<ChildStdout> = child.stdout.take();
    let mut harness = Harness::new(child, what.to_owned());
    let mut output = None;
    let mut fifo_end: Option<File> = None;
    let mut fifo_output = None;
    while harness.line() != "waiting" {}
    for &step in steps {
        harness.until = Instant::now() + PATIENCE;
        match step {
            Line(wanted) => {
                while !harness.said.iter().any(|line| line == wanted) {
                    harness.line();
                }
            }
            Ticks => {
                // What was sent before now does not show that anything runs now.
                while let Ok(line) = harness.lines.try_recv() {
                    if line != "tick" {
                        harness.said.push(line);
                    }
                }
                for _ in 0..5 {
                    while harness.line() != "tick" {}
                }
            }
            Send(text) => {
                let to = input_writer.as_mut().expect("standard input is open");
                to.write_all(text.as_bytes()).expect("write the input");
                to.flush().expect("flush the input");
            }
            CloseStdin => {
                input_writer = None;
                if let Some(socket) = &socket {
                    socket
                        .shutdown(std::net::Shutdown::Write)
                        .expect("end the socket's input");
                }
            }
            DrainStdout => output = Some(harness.drain(stdout.take().expect("not yet read"))),
            CloseStdout => stdout = None,
            OpenFifoWriter => {
                fifo_end = Some(
                    OpenOptions::new()
                        .write(true)
                        .open(&fifo)
                        .expect("open the FIFO to write"),
                );
            }
            OpenFifoReader => fifo_end = Some(File::open(&fifo).expect("open the FIFO to read")),
            FifoWrite(text) => fifo_end
                .as_mut()
                .expect("the FIFO is open")
                .write_all(text.as_bytes())
                .expect("write the FIFO"),
            DrainFifo => {
                fifo_output = Some(harness.drain(fifo_end.take().expect("the FIFO is open")))
            }
            CloseFifo => fifo_end = None,
            Ended => harness.finish(),
            Pause => std::thread::sleep(Duration::from_millis(500)),
            Quiet => {
                // Ticks sent before the call began may still be on their way.
                std::thread::sleep(Duration::from_millis(200));
                while let Ok(line) = harness.lines.try_recv() {
                    if line != "tick" {
                        harness.said.push(line);
                    }
                }
                let next = harness.lines.recv_timeout(Duration::from_millis(500));
                assert_eq!(next, Err(mpsc::RecvTimeoutError::Timeout), "{what}");
            }
            Terminate => {
                let pid = libc::pid_t::try_from(harness.child.id()).expect("a pid fits");
                // SAFETY: The child has not been reaped.
                assert_eq!(unsafe { libc::kill(pid, libc::SIGTERM) }, 0);
            }
        }
    }
    if output.is_none() {
        output = stdout.take().map(|from| harness.drain(from));
    }
    harness.until = Instant::now() + PATIENCE;
    harness.finish();
    let status = harness.child.wait().expect("reap the program");
    let collect = |from: Option<mpsc::Receiver<Vec<u8>>>| {
        from.map_or_else(Vec::new, |all| {
            all.recv_timeout(PATIENCE).expect("the output ends")
        })
    };
    Run {
        status: (status.code(), status.signal()),
        said: harness.said,
        stdout: collect(output),
        fifo: collect(fifo_output),
    }
}

/// `sleep` keeps both pipes open after the shell has ended.
#[test]
fn a_programs_output_ends_with_it_though_another_process_holds_the_pipe() {
    let start = Instant::now();
    let mut child = Command::new("sh")
        .args(["-c", "sleep 30 & echo out; echo err >&2"])
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .expect("start the shell");
    let stdout = child.stdout.take().expect("piped");
    let mut harness = Harness::new(child, "a held pipe".to_owned());
    let output = harness.drain(stdout);
    harness.finish();
    assert_eq!(harness.said, ["err"]);
    assert_eq!(
        output.recv_timeout(PATIENCE).expect("the output ends"),
        b"out\n"
    );
    assert!(
        start.elapsed() < Duration::from_secs(20),
        "waited for `sleep`"
    );
}

struct Case {
    mode: &'static str,
    input: fn() -> Input,
    steps: &'static [Step],
}

const fn case(mode: &'static str, steps: &'static [Step]) -> Case {
    Case {
        mode,
        input: || Input::Pipe,
        steps,
    }
}

fn assert_cases(cases: &[Case]) {
    assert_cases_of("BlockedDescriptor", cases);
}

fn assert_cases_of(fixture: &'static str, cases: &[Case]) {
    let builds = [
        TaskProgram::build_with(fixture, test_build(OptConfig::all_enabled())),
        TaskProgram::build_with(
            fixture,
            test_build(without_optimizer(&OptConfig::all_enabled())),
        ),
    ];
    for case in cases {
        let go = |command: Command, side: &str| {
            let what = format!("{} {side}", case.mode);
            run(command, &what, (case.input)(), case.steps)
        };
        let jvm = go(builds[0].jvm_platform_command(&[case.mode]), "jvm");
        for (build, side) in builds.iter().zip(["optimized", "unoptimized"]) {
            for stress in ["0", "1"] {
                // A collection on every allocation takes too long over a megabyte of output.
                if stress == "1" && side == "unoptimized" {
                    continue;
                }
                let mut command = build.command(&[case.mode]);
                command.env("JRT_GC_STRESS", stress);
                let native = go(command, side);
                assert_eq!(native, jvm, "{} {side}, stress {stress}", case.mode);
            }
        }
    }
}

#[test]
fn a_thread_that_reads_standard_input_lets_the_others_run_as_on_openjdk() {
    const LINES: &[Step] = &[
        Ticks,
        Send("abc\n"),
        Line("read abc"),
        Ticks,
        Send("de"),
        Ticks,
        Send("f\n"),
        CloseStdin,
    ];
    const CHUNK: &[Step] = &[Ticks, Send("abc"), Line("read abc"), Ticks, CloseStdin];
    assert_cases(&[
        case("stdin", CHUNK),
        Case {
            mode: "stdin",
            input: || Input::Socket,
            steps: CHUNK,
        },
        Case {
            mode: "stdin",
            input: || Input::Fifo,
            steps: CHUNK,
        },
        case("stdin-lines", LINES),
        Case {
            mode: "stdin-error",
            input: || Input::Nonblocking,
            steps: &[],
        },
    ]);
}

#[test]
fn a_thread_that_opens_or_reads_a_fifo_lets_the_others_run_as_on_openjdk() {
    const READ: &[Step] = &[
        Ticks,
        OpenFifoWriter,
        Line("opened"),
        Ticks,
        FifoWrite("abc\n"),
        CloseFifo,
    ];
    const COPY: &[Step] = &[Ticks, OpenFifoWriter, Ticks, FifoWrite("abc"), CloseFifo];
    assert_cases(&[
        case("fis", READ),
        case("raf", READ),
        case("files", READ),
        case("reader", READ),
        case("copy", COPY),
        case("devices", &[]),
    ]);
}

#[test]
fn a_thread_that_writes_to_a_full_pipe_lets_the_others_run_as_on_openjdk() {
    const FIFO: &[Step] = &[Ticks, OpenFifoReader, Line("opened"), Ticks, DrainFifo];
    assert_cases(&[
        case("stdout", &[Ticks, DrainStdout]),
        case("stderr-and-stdout", &[Ticks, DrainStdout]),
        case("changed", &[Line("changed"), Ticks, DrainStdout]),
        case("fos", FIFO),
        case(
            "raf-write",
            &[Line("opened"), OpenFifoReader, Ticks, DrainFifo],
        ),
        case("files-out", FIFO),
        case("append", &[Ticks, OpenFifoReader, Line("wrote"), DrainFifo]),
        case(
            "broken",
            &[Ticks, OpenFifoReader, Line("opened"), Ticks, CloseFifo],
        ),
        case("broken", &[Ticks, OpenFifoReader, Ticks, CloseFifo]),
    ]);
    assert_cases(&[case("stdout", &[Ticks, CloseStdout])]);
}

/// Descriptors past those whose kind the runtime remembers.
#[test]
fn a_thread_that_waits_on_a_high_descriptor_lets_the_others_run_as_on_openjdk() {
    assert_cases(&[
        case(
            "high-fis",
            &[
                Ticks,
                OpenFifoWriter,
                Line("opened"),
                Ticks,
                FifoWrite("abc\n"),
                CloseFifo,
            ],
        ),
        case(
            "high-fos",
            &[Ticks, OpenFifoReader, Line("opened"), Ticks, DrainFifo],
        ),
    ]);
}

/// With no descriptor left for the poller the read holds every thread, so its input comes with no
/// wait for ticks. Afterwards the threads sleep and wait as before.
#[test]
fn a_program_out_of_descriptors_reads_and_sleeps_as_on_openjdk() {
    assert_cases(&[Case {
        mode: "no-descriptors",
        input: || Input::FewDescriptors,
        steps: &[
            Line("full"),
            // The read has to wait, which is what needs a poller.
            Pause,
            Send("abc"),
            Line("read abc"),
            Line("slept"),
            Ticks,
            Send("de"),
            Line("read de"),
        ],
    }]);
}

#[test]
fn a_standard_input_that_c_code_replaced_is_read_as_on_openjdk() {
    assert_cases(&[Case {
        mode: "replaced",
        input: || Input::Socket,
        steps: &[Ticks, Send("abc"), Line("read abc"), Line("read end")],
    }]);
}

#[test]
fn second_users_of_a_waiting_stream_block_or_wait_as_on_openjdk() {
    // Nothing is read or written before the states are said, so the first call still waits then.
    const WRITERS: &[Step] = &[
        Ticks,
        OpenFifoReader,
        Line("states RUNNABLE BLOCKED"),
        Ticks,
        DrainFifo,
    ];
    const READERS: &[Step] = &[
        Ticks,
        OpenFifoWriter,
        Line("states RUNNABLE BLOCKED"),
        Ticks,
        FifoWrite("x"),
        Ticks,
        FifoWrite("y"),
        CloseFifo,
    ];
    assert_cases(&[
        case("two-files", READERS),
        case("two-files-out", WRITERS),
        case("two-data-out", WRITERS),
    ]);
}

#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS expectation: the JVM's close there ends a read of standard input, and waits for one of a FIFO"
)]
fn a_close_under_a_waiting_read_does_as_on_openjdk() {
    assert_cases(&[
        case(
            "close-system-in",
            &[Line("closed RUNNABLE"), Ticks, Send("x")],
        ),
        case(
            "close-fis",
            &[
                Ticks,
                OpenFifoWriter,
                Line("closed RUNNABLE"),
                Ticks,
                FifoWrite("x"),
            ],
        ),
        case(
            "close-raf",
            &[
                Ticks,
                OpenFifoWriter,
                Line("closed RUNNABLE"),
                Ticks,
                FifoWrite("x"),
            ],
        ),
    ]);
}

#[test]
fn interrupts_and_second_readers_of_a_waiting_read_do_as_on_openjdk() {
    assert_cases(&[
        case(
            "two-system-in",
            &[
                Line("states RUNNABLE BLOCKED"),
                Ticks,
                Send("x"),
                Line("first read x"),
                Send("y"),
                CloseStdin,
            ],
        ),
        case(
            "interrupt",
            &[Line("interrupted RUNNABLE true"), Ticks, Send("x")],
        ),
        case(
            "interrupt-virtual",
            &[Line("interrupted RUNNABLE true"), Ticks, Send("x")],
        ),
    ]);
}

#[test]
fn a_signal_while_a_thread_waits_for_a_descriptor_does_as_on_openjdk() {
    assert_cases(&[
        case("stdin", &[Ticks, Terminate]),
        case("fis", &[Ticks, Terminate]),
        // Nothing reads what it wrote, which is closed once it has ended.
        case("stdout", &[Ticks, Terminate, Ended, CloseStdout]),
    ]);
    // Ticks go on before the signal on the JVM only, so each call gets time to begin instead.
    assert_cases_of(
        "BlockedDescriptorHook",
        &[
            case("read", &[Pause, Terminate]),
            case(
                "write",
                &[Pause, Terminate, Line("hook"), Ended, CloseStdout],
            ),
        ],
    );
}

#[test]
fn a_program_with_a_shutdown_hook_holds_every_thread_while_it_waits_and_writes_its_bytes() {
    for opts in [
        OptConfig::all_enabled(),
        without_optimizer(&OptConfig::all_enabled()),
    ] {
        let program = TaskProgram::build_with("BlockedDescriptorHook", test_build(opts));
        let run = run(
            program.command(&["holds"]),
            "holds",
            Input::Pipe,
            &[Quiet, Send("abc"), Line("read abc"), Quiet, DrainStdout],
        );
        assert_eq!(run.status, (Some(0), None));
        assert_eq!(run.said, ["waiting", "read abc", "wrote false", "hook"]);
        assert_eq!(run.stdout.len(), 1 << 20);
        assert!(run.stdout.iter().all(|&byte| byte == b'x'));
    }
}

/// Runs `command` with a datagram socket as standard output, which nothing reads until ticks
/// show that the write waits. Gives the datagrams.
fn datagrams(mut command: Command, what: &str) -> Vec<Vec<u8>> {
    let (ours, theirs) = UnixDatagram::pair().expect("a socket pair");
    let child = dies_with_test(&mut command)
        .stdin(Stdio::null())
        .stdout(Stdio::from(OwnedFd::from(theirs)))
        .stderr(Stdio::piped())
        .spawn()
        .expect("start the program");
    drop(command);
    let mut harness = Harness::new(child, what.to_owned());
    while harness.line() != "waiting" {}
    for _ in 0..20 {
        while harness.line() != "tick" {}
    }
    ours.set_read_timeout(Some(PATIENCE))
        .expect("set a time limit");
    let mut room = vec![0; 1 << 16];
    let all = (0..200)
        .map(|_| {
            let n = ours.recv(&mut room).expect("a datagram");
            room[..n].to_vec()
        })
        .collect();
    harness.until = Instant::now() + PATIENCE;
    harness.finish();
    assert_eq!(harness.said, ["waiting", "wrote"], "{what}");
    assert!(harness.child.wait().expect("reap").success(), "{what}");
    ours.set_nonblocking(true).expect("set the flag");
    assert!(
        ours.recv(&mut room).is_err(),
        "{what}: one datagram too many"
    );
    all
}

#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "Linux only: elsewhere a full datagram socket refuses a write, and `PIPE_BUF` is smaller"
)]
fn a_datagram_and_a_write_of_up_to_pipe_buf_stay_whole_as_on_openjdk() {
    let builds = [
        TaskProgram::build_with("BlockedDescriptor", test_build(OptConfig::all_enabled())),
        TaskProgram::build_with(
            "BlockedDescriptor",
            test_build(without_optimizer(&OptConfig::all_enabled())),
        ),
    ];
    let jvm = datagrams(
        builds[0].jvm_platform_command(&["datagrams"]),
        "datagrams jvm",
    );
    for build in &builds {
        let native = datagrams(build.command(&["datagrams"]), "datagrams");
        let lengths = |all: &[Vec<u8>]| all.iter().map(Vec::len).collect::<Vec<_>>();
        assert_eq!(lengths(&native), lengths(&jvm));
        assert!(native == jvm, "the datagrams differ in their bytes");
    }
    // Two threads write records of `PIPE_BUF` to one pipe and to one FIFO, which fill.
    let check = |records: &[u8], what: &str| {
        assert_eq!(records.len(), 400 * 4096, "{what}");
        let mut seen = [0, 0];
        for record in records.chunks(4096) {
            assert!(
                record.iter().all(|&byte| byte == record[0]),
                "{what}: a record was split"
            );
            seen[usize::from(record[0] - b'a')] += 1;
        }
        assert_eq!(seen, [200, 200], "{what}");
    };
    for build in &builds {
        let pipe = run(
            build.command(&["records"]),
            "records",
            Input::Pipe,
            &[Ticks, DrainStdout],
        );
        assert_eq!(pipe.status, (Some(0), None));
        check(&pipe.stdout, "a pipe");
        let fifo = run(
            build.command(&["records-fifo"]),
            "records-fifo",
            Input::Pipe,
            &[Ticks, OpenFifoReader, Ticks, DrainFifo],
        );
        assert_eq!(fifo.status, (Some(0), None));
        check(&fifo.fifo, "a FIFO");
    }
}

/// The limit the status page states: a thread that never lets another run keeps a reader that
/// has waited from going on, also once its input is there.
#[test]
fn a_spinning_thread_keeps_a_waiting_reader_from_going_on() {
    let program =
        TaskProgram::build_with("BlockedDescriptor", test_build(OptConfig::all_enabled()));
    let mut child = dies_with_test(&mut program.command(&["spinner"]))
        .stdin(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .expect("start the program");
    let mut stderr = BufReader::new(child.stderr.take().expect("piped"));
    let mut line = String::new();
    // The ticker runs first once the read has parked.
    while line != "tick\n" {
        line.clear();
        assert_ne!(
            stderr.read_line(&mut line).expect("read"),
            0,
            "the program ended"
        );
    }
    let mut stdin = child.stdin.take().expect("piped");
    stdin.write_all(b"x").expect("write the input");
    // Nothing can show that the program never goes on. It reads and ends at once otherwise.
    std::thread::sleep(Duration::from_secs(2));
    let ended = child.try_wait().expect("ask about the program");
    child.kill().expect("stop the program");
    child.wait().expect("reap the program");
    assert_eq!(ended, None);
}

/// A library that `LD_PRELOAD` puts in front of the C library.
fn shim(folder: &TempDir, code: &str) -> std::path::PathBuf {
    let source = folder.path().join("shim.c");
    let library = folder.path().join("shim.so");
    std::fs::write(&source, code).expect("write the shim");
    let built = Command::new("cc")
        .args(["-shared", "-fPIC", "-o"])
        .arg(&library)
        .arg(&source)
        .status()
        .expect("run cc");
    assert!(built.success(), "the shim builds");
    library
}

/// The limit the status page states for a FIFO or a terminal: another reader takes the bytes
/// between the runtime's `poll` and its read, which then holds every thread until more arrive.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: LD_PRELOAD puts a shim in front of the C library"
)]
fn bytes_that_another_reader_takes_after_poll_leave_every_thread_waiting() {
    const STEAL: &str = r#"
#define _GNU_SOURCE
#include <dlfcn.h>
#include <poll.h>
#include <signal.h>
#include <unistd.h>
int ppoll(struct pollfd *fds, nfds_t n, const struct timespec *limit, const sigset_t *mask) {
    static int taken;
    int (*real)(struct pollfd *, nfds_t, const struct timespec *, const sigset_t *) =
        dlsym(RTLD_NEXT, "ppoll");
    int ready = real(fds, n, limit, mask);
    if (!taken && n == 1 && fds[0].fd == 0 && (fds[0].revents & POLLIN)) {
        char bytes[64];
        taken = 1;
        if (read(0, bytes, sizeof bytes) > 0 && write(2, "taken\n", 6) != 6)
            _exit(70);
    }
    return ready;
}
"#;
    let program =
        TaskProgram::build_with("BlockedDescriptor", test_build(OptConfig::all_enabled()));
    let folder = TempDir::new().expect("a folder for the shim");
    let mut command = program.command(&["stdin"]);
    command.env("LD_PRELOAD", shim(&folder, STEAL));
    allow_preload(&mut command);
    let run = run(
        command,
        "another reader",
        Input::FilledFifo("abc"),
        &[
            Line("taken"),
            Quiet,
            Send("def"),
            Line("read def"),
            Ticks,
            CloseStdin,
        ],
    );
    assert_eq!(run.status, (Some(0), None));
    assert_eq!(run.said, ["waiting", "taken", "read def", "read end"]);
}

/// A callback from C keeps the thread: nothing else runs while it reads, opens or writes, and each
/// call still completes.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: C code can't call back into Java there"
)]
fn a_call_that_waits_inside_a_callback_from_c_holds_every_thread() {
    let program = TaskProgram::build_with(
        "BlockedDescriptorCallback",
        test_build(OptConfig::all_enabled()),
    );
    let run = run(
        program.command(&["callback"]),
        "callback",
        Input::Pipe,
        &[
            Line("in callback"),
            Quiet,
            Send("abc"),
            Line("read abc"),
            Quiet,
            OpenFifoWriter,
            Line("opened"),
            Quiet,
            DrainStdout,
        ],
    );
    assert_eq!(run.status, (Some(0), None));
    assert_eq!(
        run.said,
        ["waiting", "in callback", "read abc", "opened", "wrote"]
    );
    assert_eq!(run.stdout.len(), 1 << 20);
}

/// Starts `command` as a background job of a new session whose terminal is its standard input, and
/// stays as the shell would: it says when the job stops for `SIGTTIN`, then brings it to the
/// foreground and ends as it ends.
fn in_the_background(command: &mut Command) {
    // SAFETY: Between `fork` and `exec` the closure makes system calls only.
    unsafe {
        command.pre_exec(|| {
            let failed = || Err(std::io::Error::last_os_error());
            if libc::setsid() < 0 || libc::ioctl(0, libc::TIOCSCTTY as _, 0) != 0 {
                return failed();
            }
            let job = libc::fork();
            if job < 0 {
                return failed();
            }
            if job == 0 {
                libc::setpgid(0, 0);
                return Ok(());
            }
            libc::setpgid(job, job);
            // `spawn` waits for every copy of its pipe to close, and this process never calls
            // `exec`.
            for fd in 3..1024 {
                libc::close(fd);
            }
            let mut status = 0;
            libc::waitpid(job, &mut status, libc::WUNTRACED);
            if libc::WIFSTOPPED(status) && libc::WSTOPSIG(status) == libc::SIGTTIN {
                let said = b"stopped\n";
                libc::write(2, said.as_ptr().cast(), said.len());
                libc::signal(libc::SIGTTOU, libc::SIG_IGN);
                libc::tcsetpgrp(0, job);
                libc::kill(-job, libc::SIGCONT);
                libc::waitpid(job, &mut status, 0);
            }
            libc::_exit(if libc::WIFEXITED(status) {
                libc::WEXITSTATUS(status)
            } else {
                99
            })
        });
    }
}

#[test]
fn a_background_job_that_reads_its_terminal_stops_as_on_openjdk() {
    let program =
        TaskProgram::build_with("BlockedDescriptor", test_build(OptConfig::all_enabled()));
    let go = |mut command: Command, side: &str| {
        let folder = TempDir::new().expect("a folder for the FIFO");
        command.arg(folder.path().join("unused"));
        let (mut master, terminal) = terminal();
        // In this order: the tie to the test is the session leader's, made before the fork.
        crate::platform::end_session_with_test(&mut command);
        in_the_background(&mut command);
        let child = command
            .stdin(terminal)
            .stdout(Stdio::null())
            .stderr(Stdio::piped())
            .spawn()
            .expect("start the program");
        drop(command);
        let mut harness = Harness::new(child, format!("background {side}"));
        while harness.line() != "stopped" {}
        for _ in 0..5 {
            while harness.line() != "tick" {}
        }
        master.write_all(b"abc\n").expect("type");
        harness.until = Instant::now() + PATIENCE;
        while !harness.said.iter().any(|said| said == "read abc") {
            harness.line();
        }
        master.write_all(b"\x04").expect("end the input");
        harness.finish();
        let status = harness.child.wait().expect("reap the program").code();
        (harness.said, status)
    };
    let jvm = go(program.jvm_platform_command(&["stdin"]), "jvm");
    let native = go(program.command(&["stdin"]), "native");
    assert_eq!(native, jvm);
}

/// The two ends of a new terminal.
fn terminal() -> (File, OwnedFd) {
    let (mut master, mut side) = (0, 0);
    // SAFETY: `openpty` writes two descriptors, and takes null for the name and the settings.
    let made = unsafe {
        libc::openpty(
            &mut master,
            &mut side,
            std::ptr::null_mut(),
            std::ptr::null_mut(),
            std::ptr::null_mut(),
        )
    };
    assert_eq!(made, 0, "a pty");
    // A program that held the test's end would keep the terminal open after the test.
    // SAFETY: An open descriptor.
    let set = unsafe { libc::fcntl(master, libc::F_SETFD, libc::FD_CLOEXEC) };
    assert_eq!(set, 0, "close the test's end on exec");
    // SAFETY: Both are new and owned here.
    unsafe { (File::from_raw_fd(master), OwnedFd::from_raw_fd(side)) }
}

fn flags(fd: &OwnedFd) -> (i32, bool) {
    let mut settings = std::mem::MaybeUninit::<libc::termios>::uninit();
    // SAFETY: An open terminal, and `tcgetattr` fills the settings it is checked to have filled.
    unsafe {
        assert_eq!(libc::tcgetattr(fd.as_raw_fd(), settings.as_mut_ptr()), 0);
        let echo = settings.assume_init().c_lflag & libc::ECHO != 0;
        // macOS adds a flag of its own to a descriptor that has been written to.
        let kept = libc::O_ACCMODE | libc::O_NONBLOCK | libc::O_APPEND | libc::O_ASYNC;
        (libc::fcntl(fd.as_raw_fd(), libc::F_GETFL) & kept, echo)
    }
}

/// Runs a program whose standard input and output are a terminal. `typed` is typed once ticks
/// have arrived and, where the program prompts, the prompt is out. Gives what the program said
/// and its status, and checks that it left the terminal's flags and echo as they were.
fn on_a_terminal(
    mut command: Command,
    mode: &str,
    typed: Option<&str>,
) -> (Vec<String>, Option<i32>) {
    let folder = TempDir::new().expect("a folder for the FIFO");
    let fifo = folder.path().join("fifo");
    mkfifo(&fifo);
    command.arg(&fifo);
    let (mut master, side) = terminal();
    let before = flags(&side);
    if mode == "stopped-prompt-exit" {
        // SAFETY: An open terminal. This is what Ctrl-S does.
        assert_eq!(unsafe { libc::tcflow(side.as_raw_fd(), libc::TCOOFF) }, 0);
    }
    let clone = || side.try_clone().expect("a second handle");
    let child = dies_with_test(&mut command)
        .stdin(clone())
        .stdout(clone())
        .stderr(Stdio::piped())
        .spawn()
        .expect("start the program");
    drop(command);
    let mut harness = Harness::new(child, mode.to_owned());
    while harness.line() != "waiting" {}
    if mode == "stopped-prompt-exit" {
        while flags(&side).1 {
            harness.line();
        }
    }
    if mode.starts_with("password-") {
        let mut shown = Vec::new();
        while !shown.ends_with(b"password: ") {
            let mut byte = [0];
            master.read_exact(&mut byte).expect("read the prompt");
            shown.push(byte[0]);
        }
        assert!(!flags(&side).1, "{mode}: echo is off at the prompt");
    }
    for _ in 0..5 {
        while harness.line() != "tick" {}
    }
    match typed {
        Some(text) => {
            // macOS loses an end of input typed together with the line before it.
            let line = text.trim_end_matches('\u{4}');
            master.write_all(line.as_bytes()).expect("type");
            if line != text {
                while !harness.said.iter().any(|said| said == "read abc") {
                    harness.line();
                }
                master.write_all(b"\x04").expect("end the input");
            }
        }
        None => OpenOptions::new()
            .write(true)
            .open(&fifo)
            .and_then(|mut go| go.write_all(b"g"))
            .expect("let the program end"),
    }
    harness.until = Instant::now() + PATIENCE;
    harness.finish();
    let status = harness.child.wait().expect("reap the program").code();
    assert_eq!(flags(&side), before, "{mode}: the terminal as it was");
    (harness.said, status)
}

#[test]
fn a_thread_that_waits_at_a_terminal_lets_the_others_run_as_on_openjdk() {
    let program =
        TaskProgram::build_with("BlockedDescriptor", test_build(OptConfig::all_enabled()));
    for (mode, typed) in [
        ("console", Some("abc\n")),
        ("password", Some("abc\n")),
        ("stdin", Some("abc\n\u{4}")),
        ("password-return", None),
        ("password-exit", None),
        ("stopped-prompt-exit", None),
    ] {
        let jvm = on_a_terminal(program.jvm_platform_command(&[mode]), mode, typed);
        let native = on_a_terminal(program.command(&[mode]), mode, typed);
        assert_eq!(native, jvm, "{mode}");
    }
}

/// A system that gives no thread for a helper: the wait holds every thread, and the read still
/// gets its bytes.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: LD_PRELOAD puts a shim in front of the C library"
)]
fn with_no_helper_thread_a_waiting_read_still_gets_its_bytes() {
    let program =
        TaskProgram::build_with("BlockedDescriptor", test_build(OptConfig::all_enabled()));
    let folder = TempDir::new().expect("a folder for the shim");
    let shim = shim(&folder, "int pthread_create(void) { return 11; }\n");
    let mut command = program.command(&["stdin"]);
    command.env("LD_PRELOAD", &shim);
    allow_preload(&mut command);
    // Nothing can tick while the read waits, so the input comes with no wait for ticks.
    let run = run(
        command,
        "no helper",
        Input::Pipe,
        &[Send("abc"), CloseStdin],
    );
    assert_eq!(run.status, (Some(0), None));
    assert_eq!(run.said, ["waiting", "read abc", "read end"]);
}

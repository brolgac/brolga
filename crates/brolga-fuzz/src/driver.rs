//! Runs generated programs on the JVM and through the brolgac CLI with the optimizer on and off,
//! and records every difference.

use std::collections::BTreeMap;
use std::fmt::Write as _;
use std::fs;
use std::os::unix::process::{CommandExt, ExitStatusExt};
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Mutex, mpsc};
use std::time::{Duration, Instant};

use sha2::{Digest, Sha256};

use crate::progress::{Folder, Summary, next_batch};
use crate::shrink::{ShrinkStats, shrink};
use crate::threads::{THREADS_VERSION, ThreadSize, generate_threads};
use crate::{GENERATOR_VERSION, Program, Size, generate};

/// The exit status brolgac uses for a structured finding (unsupported input).
const EXIT_UNSUPPORTED: i32 = 3;
const BATCH: u64 = 64;
/// The maximum heap of both the JVM and the compiled program.
const JVM_MAX_HEAP: &str = "256m";
/// The compiled program's maximum heap for threaded programs, small so that the allocation
/// pressure in them makes collections run while threads are parked.
const THREADS_NATIVE_HEAP: &str = "16m";
/// The JVM's `-Xmx` for threaded programs, four times the compiled program's. The JVM is the
/// oracle for output and not for memory, and its own threads' overhead must not run it out.
const THREADS_JVM_HEAP: &str = "64m";
/// How often a threaded program runs on the JVM, to check that it has one output.
const THREADS_JVM_RUNS: usize = 5;

/// Which generator makes the programs.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Mode {
    /// Single-threaded programs ([`generate`]).
    Single,
    /// Programs with threads ([`generate_threads`]).
    Threads,
}

pub struct Config {
    pub brolgac: PathBuf,
    pub stdlib: PathBuf,
    pub out: PathBuf,
    pub from: u64,
    pub count: u64,
    pub jobs: usize,
    /// Small programs ([`Size::small`]) instead of full-size ones.
    pub small: bool,
    /// How long after the start to stop starting batches. The batch running then finishes.
    pub deadline: Option<Duration>,
    pub shrink: bool,
    pub shrink_evals: usize,
    pub shrink_time: Duration,
    pub run_timeout: Duration,
    pub compile_timeout: Duration,
    /// Address-space limit for compiled programs, in bytes.
    pub memory: u64,
    /// Extra arguments for every brolgac call, such as `--collector mark-region`.
    pub brolgac_args: Vec<String>,
    pub mode: Mode,
    /// A `JRT_GC_STRESS` interval for the compiled program, which then collects that often.
    pub gc_stress: Option<usize>,
}

#[derive(Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Debug)]
pub enum Opt {
    On,
    Off,
}

impl Opt {
    pub fn flag(self) -> &'static str {
        match self {
            Opt::On => "--opt-java=on",
            Opt::Off => "--opt-java=off",
        }
    }

    pub fn name(self) -> &'static str {
        match self {
            Opt::On => "on",
            Opt::Off => "off",
        }
    }
}

impl Config {
    /// One past the last seed. Panics when it does not fit in a `u64`, since seeds past it
    /// cannot be named.
    pub fn end(&self) -> u64 {
        self.from.checked_add(self.count).unwrap_or_else(|| {
            panic!(
                "--from {} and --seeds {} run past u64::MAX",
                self.from, self.count
            )
        })
    }

    fn size(&self) -> Size {
        if self.small {
            Size::small()
        } else {
            Size::full()
        }
    }

    fn thread_size(&self) -> ThreadSize {
        if self.small {
            ThreadSize::small()
        } else {
            ThreadSize::full()
        }
    }

    /// The program for `seed` in package `pkg`.
    fn generate(&self, seed: u64, pkg: &str) -> Program {
        match self.mode {
            Mode::Single => generate(seed, &self.size(), Some(pkg)),
            Mode::Threads => generate_threads(seed, &self.thread_size(), Some(pkg)),
        }
    }

    fn size_name(&self) -> &'static str {
        match (self.mode, self.small) {
            (Mode::Single, true) => "small",
            (Mode::Single, false) => "full",
            (Mode::Threads, true) => "threads-small",
            (Mode::Threads, false) => "threads-full",
        }
    }

    /// The generator's name and version, as reports print them.
    fn generator_label(&self) -> String {
        match self.mode {
            Mode::Single => GENERATOR_VERSION.to_string(),
            Mode::Threads => format!("threads {THREADS_VERSION}"),
        }
    }

    fn generator_version(&self) -> u32 {
        match self.mode {
            Mode::Single => GENERATOR_VERSION,
            Mode::Threads => THREADS_VERSION,
        }
    }

    /// The `-Xmx` of the JVM runs.
    fn jvm_heap(&self) -> &'static str {
        match self.mode {
            Mode::Single => JVM_MAX_HEAP,
            Mode::Threads => THREADS_JVM_HEAP,
        }
    }

    /// The maximum heap of the compiled program.
    fn native_heap(&self) -> &'static str {
        match self.mode {
            Mode::Single => JVM_MAX_HEAP,
            Mode::Threads => THREADS_NATIVE_HEAP,
        }
    }

    /// How many times the JVM runs a program before the compiled one is compared with it.
    fn jvm_runs(&self) -> usize {
        match self.mode {
            Mode::Single => 1,
            Mode::Threads => THREADS_JVM_RUNS,
        }
    }

    /// What a resumed run in the same folder must match. A single-threaded run's text is the
    /// one older folders hold.
    fn identity(&self) -> String {
        match self.mode {
            Mode::Single => format!(
                "generator {GENERATOR_VERSION}\nsize {}\nbrolgac args {}\n{}compiler {}\n",
                self.size_name(),
                self.brolgac_args.join(" "),
                self.gc_stress
                    .map_or_else(String::new, |n| format!("gc stress {n}\n")),
                self.compiler_digest()
            ),
            Mode::Threads => format!(
                "generator {}\nsize {}\nbrolgac args {}\ngc stress {}\ncompiler {}\n",
                self.generator_label(),
                self.size_name(),
                self.brolgac_args.join(" "),
                self.gc_stress.map_or_else(String::new, |n| n.to_string()),
                self.compiler_digest()
            ),
        }
    }

    /// SHA-256 over the compiler binary and every file of the standard library folder, in path
    /// order. A resumed run with a different compiler would mix two compilers' results.
    fn compiler_digest(&self) -> String {
        let mut hash = Sha256::new();
        hash.update(fs::read(&self.brolgac).expect("read the brolgac binary"));
        let mut files = Vec::new();
        collect_files(&self.stdlib, &mut files);
        files.sort();
        for file in files {
            hash.update(
                file.strip_prefix(&self.stdlib)
                    .expect("under the folder")
                    .as_os_str()
                    .as_encoded_bytes(),
            );
            hash.update(fs::read(&file).expect("read a standard library file"));
        }
        hash.finalize().iter().fold(String::new(), |mut hex, b| {
            write!(hex, "{b:02x}").expect("write to a string");
            hex
        })
    }
}

fn collect_files(dir: &Path, files: &mut Vec<PathBuf>) {
    for entry in fs::read_dir(dir).expect("read a standard library folder") {
        let path = entry.expect("read a folder entry").path();
        if path.is_dir() {
            collect_files(&path, files);
        } else {
            files.push(path);
        }
    }
}

/// One of a program's three runs.
#[derive(Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Debug)]
pub enum Side {
    Jvm,
    Native(Opt),
}

impl Side {
    pub fn name(self) -> &'static str {
        match self {
            Side::Jvm => "jvm",
            Side::Native(opt) => opt.name(),
        }
    }
}

/// What went wrong with one program.
#[derive(Clone, PartialEq, Eq, PartialOrd, Ord, Debug)]
pub enum Failure {
    /// The compiler panicked at this source location.
    Panic {
        opt: Opt,
        location: String,
    },
    /// The compiler reported the program as unsupported.
    Unsupported {
        opt: Opt,
        message: String,
    },
    /// The compiler failed some other way.
    CompileError {
        opt: Opt,
        message: String,
    },
    CompileTimeout {
        opt: Opt,
    },
    /// The compiled program printed something else or exited differently from the JVM.
    Differs {
        opt: Opt,
    },
    /// A proof of the optimizer failed at run time (`--trap-proofs`).
    Trapped {
        opt: Opt,
        check: String,
        function: String,
    },
    RunTimeout {
        opt: Opt,
    },
    /// javac rejected the program: a generator bug.
    JavacRejected,
    /// The JVM did not finish, or ran out of memory or stack: a generator bug.
    JvmUnexpected {
        what: String,
    },
    /// Run once more, these sides printed something else, exited differently or timed out.
    /// The program depends on something no run pins, such as an identity hash. It stays a
    /// finding to explain.
    Nondeterministic {
        sides: Vec<Side>,
    },
}

impl Failure {
    pub fn label(&self) -> String {
        match self {
            Failure::Panic { opt, location } => format!("panic-{} at {location}", opt.name()),
            Failure::Unsupported { opt, message } => {
                format!("unsupported-{}: {message}", opt.name())
            }
            Failure::CompileError { opt, message } => {
                format!("compile-error-{}: {message}", opt.name())
            }
            Failure::CompileTimeout { opt } => format!("compile-timeout-{}", opt.name()),
            Failure::Differs { opt } => format!("differs-{}", opt.name()),
            Failure::Trapped {
                opt,
                check,
                function,
            } => {
                format!("trapped-{}: {check} in {function}", opt.name())
            }
            Failure::RunTimeout { opt } => format!("run-timeout-{}", opt.name()),
            Failure::JavacRejected => "javac-rejected".into(),
            Failure::JvmUnexpected { what } => format!("jvm-unexpected: {what}"),
            Failure::Nondeterministic { sides } => {
                let names: Vec<&str> = sides.iter().map(|s| s.name()).collect();
                format!("nondeterministic: {}", names.join(", "))
            }
        }
    }

    /// A kind for the summary, without the detail.
    pub fn kind(&self) -> &'static str {
        match self {
            Failure::Panic { .. } => "panic",
            Failure::Unsupported { .. } => "unsupported",
            Failure::CompileError { .. } => "compile-error",
            Failure::CompileTimeout { .. } => "compile-timeout",
            Failure::Differs { .. } => "differs",
            Failure::Trapped { .. } => "trapped",
            Failure::RunTimeout { .. } => "run-timeout",
            Failure::JavacRejected => "javac-rejected",
            Failure::JvmUnexpected { .. } => "jvm-unexpected",
            Failure::Nondeterministic { .. } => "nondeterministic",
        }
    }

    fn opt(&self) -> Option<Opt> {
        match self {
            Failure::Panic { opt, .. }
            | Failure::Unsupported { opt, .. }
            | Failure::CompileError { opt, .. }
            | Failure::CompileTimeout { opt }
            | Failure::Differs { opt }
            | Failure::Trapped { opt, .. }
            | Failure::RunTimeout { opt } => Some(*opt),
            Failure::JavacRejected
            | Failure::JvmUnexpected { .. }
            | Failure::Nondeterministic { .. } => None,
        }
    }
}

/// A finished child process.
pub struct Ran {
    pub stdout: Vec<u8>,
    pub stderr: String,
    /// The exit code, or 128 + the signal number.
    pub code: i32,
    pub timed_out: bool,
}

/// Runs `cmd` with stdout and stderr in files under `dir`, killing it after `timeout`.
pub fn run_limited(
    mut cmd: Command,
    dir: &Path,
    name: &str,
    timeout: Duration,
    memory: Option<u64>,
) -> Ran {
    let out_path = dir.join(format!("{name}.out"));
    let err_path = dir.join(format!("{name}.err"));
    cmd.stdin(Stdio::null())
        .stdout(fs::File::create(&out_path).expect("create stdout file"))
        .stderr(fs::File::create(&err_path).expect("create stderr file"));
    if let Some(limit) = memory {
        // SAFETY: `setrlimit` is async-signal-safe and touches only the child's own limits; the
        // closure allocates nothing.
        unsafe {
            cmd.pre_exec(move || {
                let rl = libc::rlimit {
                    rlim_cur: limit,
                    rlim_max: limit,
                };
                if libc::setrlimit(libc::RLIMIT_AS, &rl) != 0 {
                    return Err(std::io::Error::last_os_error());
                }
                Ok(())
            });
        }
    }
    let mut child = cmd.spawn().expect("spawn a child process");
    let start = Instant::now();
    let mut timed_out = false;
    let status = loop {
        if let Some(s) = child.try_wait().expect("wait for a child") {
            break s;
        }
        if start.elapsed() > timeout {
            timed_out = true;
            let _ = child.kill();
            break child.wait().expect("wait for a killed child");
        }
        std::thread::sleep(Duration::from_millis(5));
    };
    let code = status
        .code()
        .unwrap_or_else(|| 128 + status.signal().expect("no code means a signal"));
    Ran {
        stdout: fs::read(&out_path).expect("read stdout file"),
        stderr: String::from_utf8_lossy(&fs::read(&err_path).expect("read stderr file"))
            .into_owned(),
        code,
        timed_out,
    }
}

/// One run's result: stdout and exit code.
#[derive(PartialEq, Eq, Debug)]
pub struct Observed {
    pub stdout: Vec<u8>,
    pub code: i32,
}

impl Observed {
    fn text(&self) -> String {
        format!(
            "{}\nexit {}\n",
            String::from_utf8_lossy(&self.stdout),
            self.code
        )
    }
}

/// Everything known about one program after it ran.
pub struct Outcome {
    pub jvm: Option<Observed>,
    pub native: BTreeMap<Opt, Observed>,
    /// A failing program's sides run once more; a side that timed out the second time is absent.
    pub again: BTreeMap<Side, Observed>,
    pub failures: Vec<Failure>,
    pub logs: BTreeMap<String, String>,
}

/// Compiles `src` with javac into `dir/cls`, as class `pkg.Main`.
fn javac(sources: &[PathBuf], cls: &Path, dir: &Path, name: &str) -> Ran {
    let mut cmd = Command::new("javac");
    cmd.args([
        "-J-XX:+IgnoreUnrecognizedVMOptions",
        "-J-XX:TieredStopAtLevel=1",
        "-proc:none",
        "-encoding",
        "UTF-8",
        "-nowarn",
        "-Xmaxerrs",
        "10000",
        "-d",
    ])
    .arg(cls)
    .args(sources);
    run_limited(cmd, dir, name, Duration::from_secs(300), None)
}

/// Runs a compiled program `main` (such as `f12.Main`) whose classes are under `cls`. With
/// `compile_only`, neither the JVM nor the compiled program runs.
fn check_program(
    cfg: &Config,
    cls: &Path,
    main: &str,
    dir: &Path,
    opts: &[Opt],
    compile_only: bool,
) -> Outcome {
    let mut out = Outcome {
        jvm: None,
        native: BTreeMap::new(),
        again: BTreeMap::new(),
        failures: Vec::new(),
        logs: BTreeMap::new(),
    };
    let expected = if compile_only {
        None
    } else {
        let jvm = run_limited(
            jvm_command(cfg, cls, main, false),
            dir,
            "jvm",
            cfg.run_timeout,
            None,
        );
        out.logs.insert("jvm".into(), jvm.stderr.clone());
        if jvm.timed_out {
            out.failures.push(Failure::JvmUnexpected {
                what: "timeout".into(),
            });
            return out;
        }
        // A threaded program must have one output whatever the schedule, so the JVM runs it
        // again, once pinned to one processor and the rest as the first. A program whose
        // output varies is a generator bug.
        for run in 1..cfg.jvm_runs() {
            let again = run_limited(
                jvm_command(cfg, cls, main, run == 1),
                dir,
                "jvm-repeat",
                cfg.run_timeout,
                None,
            );
            if again.timed_out || again.stdout != jvm.stdout || again.code != jvm.code {
                out.logs.insert("jvm-repeat".into(), again.stderr.clone());
                out.failures.push(Failure::JvmUnexpected {
                    what: "multiple outputs".into(),
                });
                return out;
            }
        }
        for what in ["OutOfMemoryError", "StackOverflowError", "InternalError"] {
            let stdout = String::from_utf8_lossy(&jvm.stdout);
            if jvm.stderr.contains(what) || stdout.contains(what) {
                out.logs.insert("jvm-stdout".into(), stdout.into_owned());
                out.failures
                    .push(Failure::JvmUnexpected { what: what.into() });
                return out;
            }
        }
        Some(Observed {
            stdout: jvm.stdout,
            code: jvm.code,
        })
    };
    for &opt in opts {
        let bin = dir.join(format!("main-{}", opt.name()));
        let mut c = Command::new(&cfg.brolgac);
        c.arg("-cp")
            .arg(cls)
            .args(["--main", main, "--stdlib"])
            .arg(&cfg.stdlib)
            .arg(opt.flag())
            .arg("--verify-each-pass")
            .arg("--trap-proofs")
            .arg("--verify-codegen")
            .args(&cfg.brolgac_args)
            .arg("-o")
            .arg(&bin);
        let compiled = run_limited(
            c,
            dir,
            &format!("compile-{}", opt.name()),
            cfg.compile_timeout,
            None,
        );
        out.logs
            .insert(format!("compile-{}", opt.name()), compiled.stderr.clone());
        if compiled.timed_out {
            out.failures.push(Failure::CompileTimeout { opt });
            continue;
        }
        if compiled.code != 0 {
            let first_line = |s: &str| {
                s.lines()
                    .next()
                    .unwrap_or("")
                    .chars()
                    .take(200)
                    .collect::<String>()
            };
            let f = if let Some(loc) = panic_location(&compiled.stderr) {
                Failure::Panic { opt, location: loc }
            } else if compiled.code == EXIT_UNSUPPORTED {
                Failure::Unsupported {
                    opt,
                    message: first_line(&compiled.stderr),
                }
            } else {
                Failure::CompileError {
                    opt,
                    message: first_line(&compiled.stderr),
                }
            };
            out.failures.push(f);
            continue;
        }
        let Some(expected) = &expected else {
            continue;
        };
        let ran = run_limited(
            native_command(cfg, &bin),
            dir,
            &format!("run-{}", opt.name()),
            cfg.run_timeout,
            Some(cfg.memory),
        );
        out.logs
            .insert(format!("run-{}", opt.name()), ran.stderr.clone());
        if ran.timed_out {
            out.failures.push(Failure::RunTimeout { opt });
            continue;
        }
        let got = Observed {
            stdout: ran.stdout,
            code: ran.code,
        };
        if let Some((check, function)) = trap(&ran.stderr) {
            out.failures.push(Failure::Trapped {
                opt,
                check,
                function,
            });
        } else if got.stdout != expected.stdout || got.code != expected.code {
            out.failures.push(Failure::Differs { opt });
        }
        out.native.insert(opt, got);
    }
    out.jvm = expected;
    out
}

/// The JVM running `main` from the classes under `cls`, pinned to one processor if `pinned`.
fn jvm_command(cfg: &Config, cls: &Path, main: &str, pinned: bool) -> Command {
    // Without perf data the JVM never warns on stdout about another process's locked
    // hsperfdata file, which reads as a difference.
    let mut java = if pinned {
        let mut taskset = Command::new("taskset");
        taskset.args(["-c", "0", "java"]);
        taskset
    } else {
        Command::new("java")
    };
    java.arg(format!("-Xmx{}", cfg.jvm_heap()))
        .args([
            "-XX:TieredStopAtLevel=1",
            "-XX:+UseSerialGC",
            "-XX:-UsePerfData",
            "-cp",
        ])
        .arg(cls)
        .arg(main);
    java
}

/// The compiled program `bin`.
fn native_command(cfg: &Config, bin: &Path) -> Command {
    // The same maximum heap as the JVM's `-Xmx` for single-threaded programs, so running out of
    // memory behaves alike.
    let mut cmd = Command::new(bin);
    cmd.env("BROLGA_MAX_HEAP", cfg.native_heap());
    if let Some(interval) = cfg.gc_stress {
        cmd.env("JRT_GC_STRESS", interval.to_string());
    }
    cmd
}

/// Runs each side `first` observed once more through `again`, which gives `None` for a run
/// that timed out. Returns the sides whose second run differs from their first, and the second
/// runs that finished.
fn rerun(
    first: &Outcome,
    mut again: impl FnMut(Side) -> Option<Observed>,
) -> (Vec<Side>, BTreeMap<Side, Observed>) {
    let sides = first
        .jvm
        .iter()
        .map(|o| (Side::Jvm, o))
        .chain(first.native.iter().map(|(opt, o)| (Side::Native(*opt), o)));
    let mut changed = Vec::new();
    let mut finished = BTreeMap::new();
    for (side, before) in sides {
        let after = again(side);
        if after.as_ref() != Some(before) {
            changed.push(side);
        }
        if let Some(after) = after {
            finished.insert(side, after);
        }
    }
    (changed, finished)
}

/// Runs `side` of the program `main`, checked under `dir`, once more as [`check_program`] ran
/// it; `None` if it timed out.
fn run_again(cfg: &Config, side: Side, cls: &Path, main: &str, dir: &Path) -> Option<Observed> {
    let ran = match side {
        Side::Jvm => run_limited(
            jvm_command(cfg, cls, main, false),
            dir,
            "jvm-again",
            cfg.run_timeout,
            None,
        ),
        Side::Native(opt) => run_limited(
            native_command(cfg, &dir.join(format!("main-{}", opt.name()))),
            dir,
            &format!("run-{}-again", opt.name()),
            cfg.run_timeout,
            Some(cfg.memory),
        ),
    };
    (!ran.timed_out).then_some(Observed {
        stdout: ran.stdout,
        code: ran.code,
    })
}

/// `crates/x/src/y.rs:12:5` from a Rust panic message.
fn panic_location(stderr: &str) -> Option<String> {
    let line = stderr.lines().find(|l| l.contains("panicked at "))?;
    let rest = line.split("panicked at ").nth(1)?;
    Some(rest.trim_end_matches(':').trim().to_owned())
}

/// How a call to [`run_seeds`] ended.
pub struct RunResult {
    /// Totals over every batch the output folder holds, from this call and earlier ones.
    pub total: Summary,
    pub programs_now: u64,
    pub stopped_at_deadline: bool,
}

/// Runs seeds `cfg.from..cfg.from + cfg.count` that the output folder has not finished, and
/// writes `cfg.out` (see [`crate::progress`]). The summary is rewritten after every batch.
pub fn run_seeds(cfg: &Config) -> RunResult {
    assert!(cfg.jobs >= 1, "--jobs must be at least 1");
    let end = cfg.end();
    let (folder, done) = Folder::open(
        &cfg.out,
        &cfg.identity(),
        cfg.generator_version(),
        cfg.size_name(),
    );
    let started = Instant::now();
    let done_ranges = done.joined_seeds();
    let total = Mutex::new(done);
    let mut programs_now = 0;
    let mut stopped_at_deadline = false;
    let (tx, rx) = mpsc::sync_channel::<(PathBuf, Vec<(u64, Program)>, Vec<u64>)>(1);
    std::thread::scope(|scope| {
        // javac runs one batch ahead of the workers. The thread owns the sender, so the
        // workers' loop ends when it does.
        let producer = scope.spawn(move || {
            let mut next = cfg.from;
            while let Some((first, last)) = next_batch(next, end, BATCH, &done_ranges) {
                if cfg.deadline.is_some_and(|d| started.elapsed() >= d) {
                    return true;
                }
                let dir = cfg.out.join("work").join(format!("batch-{first}"));
                let src = dir.join("src");
                let cls = dir.join("cls");
                fs::create_dir_all(&cls).expect("create batch folders");
                let mut programs = Vec::new();
                let mut sources = Vec::new();
                for seed in first..last {
                    let pkg = format!("f{seed}");
                    let p = cfg.generate(seed, &pkg);
                    let path = src.join(&pkg).join("Main.java");
                    fs::create_dir_all(path.parent().expect("a source folder")).expect("create");
                    fs::write(&path, p.source()).expect("write a source");
                    sources.push(path);
                    programs.push((seed, p));
                }
                let mut rejected = Vec::new();
                if javac(&sources, &cls, &dir, "javac").code != 0 {
                    // Find the programs javac rejects, one at a time.
                    for (i, s) in sources.iter().enumerate() {
                        let one = dir.join(format!("one-{i}"));
                        fs::create_dir_all(&one).expect("create");
                        if javac(std::slice::from_ref(s), &cls, &one, "javac").code != 0 {
                            rejected.push(programs[i].0);
                        }
                    }
                }
                tx.send((dir, programs, rejected))
                    .expect("the workers stopped early");
                next = last;
            }
            false
        });
        let past_deadline = || cfg.deadline.is_some_and(|d| started.elapsed() >= d);
        for (dir, programs, rejected) in rx {
            // javac may have compiled a batch or two ahead; past the deadline they go unrun.
            if past_deadline() {
                let _ = fs::remove_dir_all(&dir);
                continue;
            }
            let batch_started = Instant::now();
            let first = programs.first().expect("a batch has programs").0;
            let last = programs.last().expect("a batch has programs").0 + 1;
            let batch = Mutex::new(Summary {
                seeds: vec![(first, last)],
                ..Summary::default()
            });
            let next = AtomicUsize::new(0);
            std::thread::scope(|inner| {
                for _ in 0..cfg.jobs {
                    inner.spawn(|| {
                        loop {
                            let i = next.fetch_add(1, Ordering::Relaxed);
                            let Some((seed, program)) = programs.get(i) else {
                                break;
                            };
                            let failures = run_one(cfg, &dir, *seed, program, &rejected);
                            let labels: Vec<String> = failures.iter().map(Failure::label).collect();
                            if !failures.is_empty() {
                                folder.finding(*seed, &labels);
                            }
                            let mut s = batch.lock().expect("batch lock");
                            s.programs += 1;
                            for (tag, n) in &program.tags {
                                let e = s.tags.entry((*tag).to_owned()).or_insert((0, 0));
                                e.0 += 1;
                                e.1 += u64::from(*n);
                            }
                            for f in &failures {
                                *s.failures.entry(f.kind().to_owned()).or_insert(0) += 1;
                            }
                            if !failures.is_empty() {
                                s.failing_seeds.push((*seed, labels.join("; ")));
                            }
                        }
                    });
                }
            });
            let _ = fs::remove_dir_all(&dir);
            let mut batch = batch.into_inner().expect("batch lock");
            batch.seconds = batch_started.elapsed().as_secs_f64();
            batch.failing_seeds.sort();
            folder.finish_batch(&batch);
            programs_now += batch.programs;
            let mut total = total.lock().expect("total lock");
            total.add(batch);
            write_summary(cfg, &total, "running");
        }
        stopped_at_deadline = producer.join().expect("the javac thread panicked");
    });
    let total = total.into_inner().expect("total lock");
    let state = if stopped_at_deadline {
        "stopped at the --minutes deadline"
    } else {
        "finished"
    };
    write_summary(cfg, &total, state);
    RunResult {
        total,
        programs_now,
        stopped_at_deadline,
    }
}

/// Generates the programs of seeds `cfg.from..cfg.end()`, compiles them with javac and runs each
/// on the JVM as many times as the mode asks, with no compiled program. Returns the seeds whose
/// JVM runs differ, time out or fail to compile. A threaded program that prints two outputs on
/// the JVM breaks the generator's claim that every schedule gives one.
pub fn jvm_check(cfg: &Config) -> Vec<(u64, Vec<Failure>)> {
    assert!(cfg.jobs >= 1, "--jobs must be at least 1");
    let end = cfg.end();
    let root = cfg.out.join("jvm-check");
    let bad = Mutex::new(Vec::new());
    let mut first = cfg.from;
    while first < end {
        let last = first.saturating_add(BATCH).min(end);
        let dir = root.join(format!("batch-{first}"));
        let cls = dir.join("cls");
        fs::create_dir_all(&cls).expect("create batch folders");
        let mut sources = Vec::new();
        for seed in first..last {
            let pkg = format!("f{seed}");
            let path = dir.join("src").join(&pkg).join("Main.java");
            fs::create_dir_all(path.parent().expect("a source folder")).expect("create");
            fs::write(&path, cfg.generate(seed, &pkg).source()).expect("write a source");
            sources.push(path);
        }
        let mut rejected = Vec::new();
        if javac(&sources, &cls, &dir, "javac").code != 0 {
            for (i, s) in sources.iter().enumerate() {
                let one = dir.join(format!("one-{i}"));
                fs::create_dir_all(&one).expect("create");
                if javac(std::slice::from_ref(s), &cls, &one, "javac").code != 0 {
                    rejected.push(first + i as u64);
                }
            }
        }
        let next = AtomicUsize::new(0);
        std::thread::scope(|scope| {
            for _ in 0..cfg.jobs {
                scope.spawn(|| {
                    loop {
                        let i = next.fetch_add(1, Ordering::Relaxed);
                        let seed = first + i as u64;
                        if seed >= last {
                            break;
                        }
                        let failures = if rejected.contains(&seed) {
                            vec![Failure::JavacRejected]
                        } else {
                            let work = dir.join(format!("run-{seed}"));
                            let cp = work.join("cp");
                            copy_dir(&cls.join(format!("f{seed}")), &cp.join(format!("f{seed}")));
                            let out = check_program(
                                cfg,
                                &cp,
                                &format!("f{seed}.Main"),
                                &work,
                                &[],
                                false,
                            );
                            let _ = fs::remove_dir_all(&work);
                            out.failures
                        };
                        if !failures.is_empty() {
                            bad.lock().expect("bad lock").push((seed, failures));
                        }
                    }
                });
            }
        });
        let _ = fs::remove_dir_all(&dir);
        first = last;
    }
    let mut bad = bad.into_inner().expect("bad lock");
    bad.sort_by_key(|(seed, _)| *seed);
    bad
}

/// Compiles and runs one program of a batch, recording a failure under `failures/<seed>/`.
fn run_one(
    cfg: &Config,
    dir: &Path,
    seed: u64,
    program: &Program,
    rejected: &[u64],
) -> Vec<Failure> {
    if rejected.contains(&seed) {
        let outcome = Outcome {
            jvm: None,
            native: BTreeMap::new(),
            again: BTreeMap::new(),
            failures: vec![Failure::JavacRejected],
            logs: BTreeMap::new(),
        };
        record_failure(cfg, seed, program, &outcome);
        return outcome.failures;
    }
    let work = dir.join(format!("run-{seed}"));
    // Each program gets its own class path: brolgac reads every class on it, so one program
    // must not see another's classes.
    let cp = work.join("cp");
    copy_dir(
        &dir.join("cls").join(format!("f{seed}")),
        &cp.join(format!("f{seed}")),
    );
    let main = format!("f{seed}.Main");
    let mut outcome = check_program(cfg, &cp, &main, &work, &[Opt::On, Opt::Off], false);
    if !outcome.failures.is_empty() {
        // A side that changes between runs makes the difference itself unreliable, so the
        // failure names it.
        let (changed, again) = rerun(&outcome, |side| run_again(cfg, side, &cp, &main, &work));
        outcome.again = again;
        if !changed.is_empty() {
            outcome
                .failures
                .push(Failure::Nondeterministic { sides: changed });
        }
        record_failure(cfg, seed, program, &outcome);
    }
    let _ = fs::remove_dir_all(&work);
    outcome.failures
}

fn copy_dir(from: &Path, to: &Path) {
    fs::create_dir_all(to).expect("create a class folder");
    for entry in fs::read_dir(from).expect("read a class folder") {
        let entry = entry.expect("read a class folder entry");
        let target = to.join(entry.file_name());
        if entry.file_type().expect("a file type").is_dir() {
            copy_dir(&entry.path(), &target);
        } else {
            fs::copy(entry.path(), target).expect("copy a class file");
        }
    }
}

fn record_failure(cfg: &Config, seed: u64, program: &Program, outcome: &Outcome) {
    let dir = cfg.out.join("failures").join(seed.to_string());
    fs::create_dir_all(&dir).expect("create a failure folder");
    let src = program.source();
    fs::write(dir.join("Main.java"), &src).expect("write");
    write_outcome(&dir, outcome);
    let labels: Vec<String> = outcome.failures.iter().map(Failure::label).collect();
    fs::write(
        dir.join("failure.txt"),
        format!(
            "generator {} seed {seed}\n{}\n",
            cfg.generator_label(),
            labels.join("\n")
        ),
    )
    .expect("write");
    // A reduction checks each candidate once, which a program that changes between runs
    // would steer at random.
    let nondeterministic = outcome
        .failures
        .iter()
        .any(|f| matches!(f, Failure::Nondeterministic { .. }));
    if cfg.shrink && !nondeterministic {
        let target = shrink_target(&outcome.failures);
        if let Some(target) = target {
            let (small, stats) = shrink_program(cfg, seed, program, &target);
            let rdir = dir.join("reduced");
            fs::create_dir_all(&rdir).expect("create");
            let rsrc = small.print();
            fs::write(rdir.join("Main.java"), &rsrc).expect("write");
            let check = evaluate(cfg, seed, &rsrc, &rdir.join("check"));
            if let Some(o) = check {
                write_outcome(&rdir, &o);
            }
            fs::write(
                rdir.join("shrink.txt"),
                format!(
                    "target {}\nevaluations {}\naccepted {}\nrounds {}\nlines {} -> {}\n",
                    target.label(),
                    stats.evaluations,
                    stats.accepted,
                    stats.rounds,
                    crate::tree::line_count(&src),
                    crate::tree::line_count(&rsrc)
                ),
            )
            .expect("write");
        }
    }
}

fn write_outcome(dir: &Path, o: &Outcome) {
    if let Some(j) = &o.jvm {
        fs::write(dir.join("jvm.txt"), j.text()).expect("write");
    }
    for (opt, n) in &o.native {
        fs::write(dir.join(format!("{}.txt", opt.name())), n.text()).expect("write");
    }
    for (side, n) in &o.again {
        fs::write(dir.join(format!("{}-again.txt", side.name())), n.text()).expect("write");
    }
    for (name, log) in &o.logs {
        if !log.is_empty() {
            fs::write(dir.join(format!("{name}.log")), log).expect("write");
        }
    }
}

/// The failure a reduction keeps: the first compiler failure or difference.
fn shrink_target(failures: &[Failure]) -> Option<Failure> {
    failures
        .iter()
        .find(|f| !matches!(f, Failure::JavacRejected | Failure::JvmUnexpected { .. }))
        .cloned()
}

/// The kind and the place from the runtime's report of a failed proof (`--trap-proofs`): a
/// removed check that failed, a devirtualized call whose receiver dispatches elsewhere, a call to
/// a method reachability removed, or an allocation or dispatch on a class it found never
/// instantiated.
fn trap(stderr: &str) -> Option<(String, String)> {
    stderr.lines().find_map(|l| {
        let l = l.strip_prefix("brolgac: ")?;
        if let Some((check, function)) = l.split_once(" the optimizer removed failed in ") {
            let check = check
                .strip_prefix("an ")
                .or_else(|| check.strip_prefix("a "))
                .unwrap_or(check);
            return Some((check.to_owned(), function.to_owned()));
        }
        if let Some(function) =
            l.strip_prefix("an instanceof check the optimizer folded gave the wrong result in ")
        {
            return Some(("instanceof fold".to_owned(), function.to_owned()));
        }
        if let Some(function) =
            l.strip_prefix("a null comparison the optimizer folded met a null value in ")
        {
            return Some(("null fold".to_owned(), function.to_owned()));
        }
        for (suffix, check) in [
            (
                " returned null, which the optimizer proved it never does",
                "nonnull return",
            ),
            (
                " held null, which the optimizer proved it never does",
                "nonnull field",
            ),
            (
                " received null, which the optimizer proved no call passes",
                "nonnull param",
            ),
        ] {
            if let Some(name) = l.strip_suffix(suffix) {
                return Some((check.to_owned(), name.to_owned()));
            }
        }
        if let Some(rest) = l.strip_prefix("a call the optimizer devirtualized in ") {
            let (site, _) = rest.split_once(" dispatches to another method")?;
            return Some(("devirtualized call".to_owned(), site.to_owned()));
        }
        if let Some(rest) = l.strip_prefix("allocated an object of class ") {
            let (class, _) = rest.split_once(", which reachability analysis")?;
            return Some(("uninstantiated class".to_owned(), class.to_owned()));
        }
        if let Some(rest) = l.strip_prefix("called ") {
            let (method, _) = rest.split_once(", which reachability analysis removed")?;
            return Some(("removed method".to_owned(), method.to_owned()));
        }
        let rest = l.strip_prefix("dispatched a call on an object of class ")?;
        let (class, _) = rest.split_once(", which reachability analysis")?;
        Some(("uninstantiated class".to_owned(), class.to_owned()))
    })
}

/// True if `got` still shows `target`. Messages of unsupported and compile errors may change as
/// code is removed, so only their kind and configuration count.
fn same_failure(target: &Failure, got: &[Failure]) -> bool {
    got.iter().any(|g| match (target, g) {
        (Failure::Unsupported { opt: a, .. }, Failure::Unsupported { opt: b, .. })
        | (Failure::CompileError { opt: a, .. }, Failure::CompileError { opt: b, .. }) => a == b,
        // Inlining can move a check to another function as the program shrinks.
        (
            Failure::Trapped {
                opt: a, check: x, ..
            },
            Failure::Trapped {
                opt: b, check: y, ..
            },
        ) => a == b && x == y,
        _ => g == target,
    })
}

/// Compiles and runs `src` (in package `f<seed>`) in `dir`, or `None` if javac rejects it.
fn evaluate(cfg: &Config, seed: u64, src: &str, dir: &Path) -> Option<Outcome> {
    let _ = fs::remove_dir_all(dir);
    let pkg = format!("f{seed}");
    let path = dir.join("src").join(&pkg).join("Main.java");
    fs::create_dir_all(path.parent().expect("a source folder")).expect("create");
    fs::write(&path, src).expect("write");
    let cls = dir.join("cls");
    fs::create_dir_all(&cls).expect("create");
    if javac(&[path], &cls, dir, "javac").code != 0 {
        return None;
    }
    Some(check_program(
        cfg,
        &cls,
        &format!("{pkg}.Main"),
        dir,
        &[Opt::On, Opt::Off],
        false,
    ))
}

fn shrink_program(
    cfg: &Config,
    seed: u64,
    program: &Program,
    target: &Failure,
) -> (crate::tree::Tree, ShrinkStats) {
    let counter = AtomicUsize::new(0);
    let root = cfg.out.join("work").join(format!("shrink-{seed}"));
    let compile_only = matches!(
        target,
        Failure::Panic { .. }
            | Failure::Unsupported { .. }
            | Failure::CompileError { .. }
            | Failure::CompileTimeout { .. }
    );
    let opts: Vec<Opt> = match target.opt() {
        Some(o) => vec![o],
        None => vec![Opt::On, Opt::Off],
    };
    let result = shrink(
        &program.tree,
        cfg.shrink_evals,
        Instant::now() + cfg.shrink_time,
        cfg.jobs.min(8),
        |src| {
            let n = counter.fetch_add(1, Ordering::Relaxed);
            let dir = root.join(n.to_string());
            let pkg = format!("f{seed}");
            let path = dir.join("src").join(&pkg).join("Main.java");
            fs::create_dir_all(path.parent().expect("a source folder")).expect("create");
            fs::write(&path, src).expect("write");
            let cls = dir.join("cls");
            fs::create_dir_all(&cls).expect("create");
            let ok = javac(&[path], &cls, &dir, "javac").code == 0
                && same_failure(
                    target,
                    &check_program(cfg, &cls, &format!("{pkg}.Main"), &dir, &opts, compile_only)
                        .failures,
                );
            let _ = fs::remove_dir_all(&dir);
            ok
        },
    );
    let _ = fs::remove_dir_all(&root);
    result
}

fn write_summary(cfg: &Config, s: &Summary, state: &str) {
    let minutes = s.seconds / 60.0;
    let mut t = String::new();
    writeln!(t, "generator {}", cfg.generator_label()).expect("a String accepts writes");
    writeln!(t, "size {}", cfg.size_name()).expect("a String accepts writes");
    if let Some(n) = cfg.gc_stress {
        writeln!(t, "gc stress {n}").expect("a String accepts writes");
    }
    writeln!(t, "state {state}").expect("a String accepts writes");
    let ranges: Vec<String> = s
        .joined_seeds()
        .iter()
        .map(|(first, end)| format!("{first}..{end}"))
        .collect();
    writeln!(t, "seeds {}", ranges.join(", ")).expect("a String accepts writes");
    if !cfg.brolgac_args.is_empty() {
        writeln!(t, "brolgac args {}", cfg.brolgac_args.join(" "))
            .expect("a String accepts writes");
    }
    writeln!(t, "programs {}", s.programs).expect("a String accepts writes");
    writeln!(t, "failing_seeds {}", s.failing_seeds.len()).expect("a String accepts writes");
    // Worker time over every batch, so the rate holds across restarts.
    writeln!(t, "minutes {minutes:.2}").expect("a String accepts writes");
    writeln!(
        t,
        "programs_per_minute {:.1}",
        s.programs as f64 / minutes.max(1e-9)
    )
    .expect("a String accepts writes");
    writeln!(t, "jobs {}", cfg.jobs).expect("a String accepts writes");
    writeln!(t, "\n[failures by kind]").expect("a String accepts writes");
    for (k, n) in &s.failures {
        writeln!(t, "{k} {n}").expect("a String accepts writes");
    }
    writeln!(t, "\n[failing seeds]").expect("a String accepts writes");
    for (seed, label) in &s.failing_seeds {
        writeln!(t, "{seed} {label}").expect("a String accepts writes");
    }
    writeln!(t, "\n[tags: programs containing, occurrences]").expect("a String accepts writes");
    for (tag, (p, n)) in &s.tags {
        writeln!(t, "{tag} {p} {n}").expect("a String accepts writes");
    }
    // Whole or not at all, like the batch files.
    let tmp = cfg.out.join("summary.tmp");
    fs::write(&tmp, t).expect("write the summary");
    fs::rename(&tmp, cfg.out.join("summary.txt")).expect("rename the summary");
}

#[cfg(test)]
mod tests {
    use std::collections::BTreeMap;

    use std::path::PathBuf;
    use std::time::Duration;

    use super::{Config, Failure, Mode, Observed, Opt, Outcome, Side, rerun, run_seeds, trap};

    fn config(brolgac: PathBuf, stdlib: PathBuf) -> Config {
        Config {
            brolgac,
            stdlib,
            out: PathBuf::from("unused"),
            from: 0,
            count: 1,
            jobs: 1,
            small: false,
            deadline: None,
            shrink: false,
            shrink_evals: 0,
            shrink_time: Duration::ZERO,
            run_timeout: Duration::ZERO,
            compile_timeout: Duration::ZERO,
            memory: 0,
            brolgac_args: Vec::new(),
            mode: Mode::Single,
            gc_stress: None,
        }
    }

    #[test]
    #[should_panic(expected = "--jobs must be at least 1")]
    fn zero_jobs_is_refused() {
        let mut cfg = config(PathBuf::new(), PathBuf::new());
        cfg.jobs = 0;
        run_seeds(&cfg);
    }

    #[test]
    #[should_panic(expected = "run past u64::MAX")]
    fn a_seed_range_past_u64_max_is_refused() {
        let mut cfg = config(PathBuf::new(), PathBuf::new());
        cfg.from = 5;
        cfg.count = u64::MAX;
        run_seeds(&cfg);
    }

    /// A folder that a single-threaded run started keeps resuming, so its identity text is the
    /// one older runs wrote.
    #[test]
    fn a_single_threaded_identity_is_the_text_older_folders_hold() {
        let dir = tempfile::tempdir().unwrap();
        let bin = dir.path().join("brolgac");
        let lib = dir.path().join("stdlib");
        std::fs::create_dir_all(lib.join("java")).unwrap();
        std::fs::write(&bin, "compiler").unwrap();
        std::fs::write(lib.join("java/Object.class"), "object").unwrap();
        let mut cfg = config(bin, lib);
        cfg.brolgac_args = vec!["--collector".into(), "mark-region".into()];
        let digest = cfg.compiler_digest();
        assert_eq!(
            cfg.identity(),
            format!(
                "generator {}\nsize full\nbrolgac args --collector mark-region\ncompiler {digest}\n",
                crate::GENERATOR_VERSION
            )
        );
        cfg.mode = Mode::Threads;
        assert_ne!(
            cfg.identity().lines().next(),
            Some(format!("generator {}", crate::GENERATOR_VERSION).as_str())
        );
    }

    #[test]
    fn the_identity_changes_with_the_compiler_or_its_library() {
        let dir = tempfile::tempdir().unwrap();
        let bin = dir.path().join("brolgac");
        let lib = dir.path().join("stdlib");
        std::fs::create_dir_all(lib.join("java")).unwrap();
        std::fs::write(&bin, "compiler one").unwrap();
        std::fs::write(lib.join("java/Object.class"), "object").unwrap();
        let cfg = config(bin.clone(), lib.clone());
        let first = cfg.identity();
        assert_eq!(first, cfg.identity());
        std::fs::write(&bin, "compiler two").unwrap();
        let second = cfg.identity();
        assert_ne!(first, second);
        std::fs::write(lib.join("java/Object.class"), "other").unwrap();
        assert_ne!(second, cfg.identity());
    }

    fn observed(text: &str, code: i32) -> Observed {
        Observed {
            stdout: text.as_bytes().to_vec(),
            code,
        }
    }

    /// The JVM and both binaries ran; the JVM printed `a`, the binaries `b`.
    fn differing() -> Outcome {
        Outcome {
            jvm: Some(observed("a", 0)),
            native: BTreeMap::from([(Opt::On, observed("b", 0)), (Opt::Off, observed("b", 0))]),
            again: BTreeMap::new(),
            failures: vec![
                Failure::Differs { opt: Opt::On },
                Failure::Differs { opt: Opt::Off },
            ],
            logs: BTreeMap::new(),
        }
    }

    #[test]
    fn a_rerun_that_repeats_changes_no_side() {
        let first = differing();
        let mut ran = Vec::new();
        let (changed, again) = rerun(&first, |side| {
            ran.push(side);
            Some(match side {
                Side::Jvm => observed("a", 0),
                Side::Native(_) => observed("b", 0),
            })
        });
        assert_eq!(
            ran,
            [Side::Jvm, Side::Native(Opt::On), Side::Native(Opt::Off)]
        );
        assert!(changed.is_empty(), "{changed:?}");
        assert_eq!(again.len(), 3);
    }

    #[test]
    fn a_rerun_names_each_side_that_changed() {
        let first = differing();
        let (changed, again) = rerun(&first, |side| match side {
            Side::Jvm => Some(observed("a", 0)),
            // Another exit code is a change, and so is a timeout.
            Side::Native(Opt::On) => Some(observed("b", 1)),
            Side::Native(Opt::Off) => None,
        });
        assert_eq!(changed, [Side::Native(Opt::On), Side::Native(Opt::Off)]);
        assert_eq!(
            again.keys().copied().collect::<Vec<_>>(),
            [Side::Jvm, Side::Native(Opt::On)]
        );
        let failure = Failure::Nondeterministic { sides: changed };
        assert_eq!(failure.label(), "nondeterministic: on, off");
        assert_eq!(failure.kind(), "nondeterministic");
    }

    #[test]
    fn a_rerun_skips_sides_that_never_ran() {
        let mut first = differing();
        first.native.remove(&Opt::Off);
        let (changed, _) = rerun(&first, |side| {
            assert_ne!(
                side,
                Side::Native(Opt::Off),
                "off did not run the first time"
            );
            Some(observed("other", 0))
        });
        assert_eq!(changed, [Side::Jvm, Side::Native(Opt::On)]);
        assert_eq!(
            Failure::Nondeterministic { sides: changed }.label(),
            "nondeterministic: jvm, on"
        );
    }

    #[test]
    fn trap_reads_each_report() {
        let t = |s: &str| trap(s).map(|(k, p)| format!("{k} | {p}"));
        assert_eq!(
            t("x\nbrolgac: an array bounds check the optimizer removed failed in jm_f\n")
                .as_deref(),
            Some("array bounds check | jm_f")
        );
        assert_eq!(
            t("brolgac: a null check the optimizer removed failed in jm_g").as_deref(),
            Some("null check | jm_g")
        );
        assert_eq!(
            t("brolgac: called C.m, which reachability analysis removed as unreachable").as_deref(),
            Some("removed method | C.m")
        );
        assert_eq!(
            t("brolgac: dispatched a call on an object of class C, which reachability analysis found never instantiated").as_deref(),
            Some("uninstantiated class | C")
        );
        assert_eq!(
            t("brolgac: a call the optimizer devirtualized in jm_h dispatches to another method on a receiver of class D").as_deref(),
            Some("devirtualized call | jm_h")
        );
        assert_eq!(
            t("brolgac: allocated an object of class E, which reachability analysis counted as never instantiated").as_deref(),
            Some("uninstantiated class | E")
        );
        assert_eq!(
            t("brolgac: an instanceof check the optimizer folded gave the wrong result in jm_i")
                .as_deref(),
            Some("instanceof fold | jm_i")
        );
        assert_eq!(
            t("brolgac: a null comparison the optimizer folded met a null value in jm_j")
                .as_deref(),
            Some("null fold | jm_j")
        );
        assert_eq!(
            t("brolgac: jm_k returned null, which the optimizer proved it never does").as_deref(),
            Some("nonnull return | jm_k")
        );
        assert_eq!(
            t("brolgac: C.f held null, which the optimizer proved it never does").as_deref(),
            Some("nonnull field | C.f")
        );
        assert_eq!(
            t("brolgac: jm_l received null, which the optimizer proved no call passes").as_deref(),
            Some("nonnull param | jm_l")
        );
        assert_eq!(t("Exception in thread \"main\" X"), None);
    }
}

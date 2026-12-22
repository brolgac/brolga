//! Whether the process runs with privileges its user did not start it with, and the one way the
//! runtime reads its own environment variables.
//!
//! Linux reports privilege through `AT_SECURE` in its auxiliary vector. macOS reports set-ID
//! history through `issetugid`, and unequal real and effective IDs also mark a privileged process.
//! The runtime's own variables (`BROLGA_*`, `JRT_*` and `JAVA_TOOL_OPTIONS`) change limits and
//! collector behaviour, so a privileged process does not read them. Every such read goes through
//! [`own_variable`].

use std::ffi::OsString;

/// Whether the platform reports elevated or changed process privileges.
pub fn is_privileged() -> bool {
    #[cfg(test)]
    if let Some(faked) = faked::get() {
        return faked;
    }
    secure_exec()
}

#[cfg(not(miri))]
fn secure_exec() -> bool {
    // The platform answers whether the process has acquired elevated privileges.
    crate::platform::is_privileged()
}

/// Miri cannot inspect OS privilege state, and a process it runs is never set-user-ID.
#[cfg(miri)]
fn secure_exec() -> bool {
    false
}

/// The value of one of the runtime's own variables, or `None` when it is unset or the process is
/// privileged.
pub fn own_variable(name: &str) -> Option<OsString> {
    if is_privileged() {
        return None;
    }
    std::env::var_os(name)
}

/// Replaces the predicate for the calling thread, so tests can run both answers in one process.
#[cfg(test)]
pub(crate) mod faked {
    use std::cell::Cell;

    thread_local! {
        static ANSWER: Cell<Option<bool>> = const { Cell::new(None) };
    }

    pub(super) fn get() -> Option<bool> {
        ANSWER.with(Cell::get)
    }

    /// Restores the real predicate when dropped.
    pub(crate) struct Guard;

    impl Drop for Guard {
        fn drop(&mut self) {
            ANSWER.with(|answer| answer.set(None));
        }
    }

    /// Makes [`super::is_privileged`] answer `privileged` on this thread until the guard drops.
    pub(crate) fn set(privileged: bool) -> Guard {
        ANSWER.with(|answer| answer.set(Some(privileged)));
        Guard
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_test_process_is_not_privileged() {
        assert!(!is_privileged());
    }

    #[test]
    fn the_faked_answer_holds_until_the_guard_drops() {
        {
            let _guard = faked::set(true);
            assert!(is_privileged());
        }
        assert!(!is_privileged());
    }

    #[test]
    #[cfg_attr(miri, ignore = "Miri hides the host environment")]
    fn a_privileged_process_reads_no_variable_of_its_own() {
        // PATH stands in for a runtime variable, since a test cannot set one without racing
        // other threads.
        assert!(own_variable("PATH").is_some());
        let _guard = faked::set(true);
        assert_eq!(own_variable("PATH"), None);
    }

    /// The readers of the runtime's own variables, each in a process of its own because
    /// each caches its answer and a bad value ends the process. The parent sets a value no
    /// reader accepts. A child that fakes a privileged process must start without noticing it,
    /// and the same child without the fake must fail, which shows the value was bad and was
    /// read.
    const CHILD: &str = "BROLGA_TEST_PRIVILEGE_CHILD";

    const READERS: [(&str, &str); 4] = [
        ("max-heap", "BROLGA_MAX_HEAP"),
        ("stack-size", "BROLGA_STACK_SIZE"),
        ("gc-stress", "JRT_GC_STRESS"),
        ("tool-options", "JAVA_TOOL_OPTIONS"),
    ];

    fn run_child_reader(reader: &str) {
        match reader {
            "max-heap" => {
                let heap =
                    crate::limits::setting(crate::limits::MAX_HEAP_VAR, "heap", 7, |v| v > 0);
                assert_eq!(heap, 7, "the compiled value stands");
            }
            "stack-size" => {
                let stack =
                    crate::limits::setting(crate::limits::STACK_SIZE_VAR, "stack", 7, |_| true);
                assert_eq!(stack, 7, "the compiled value stands");
            }
            "gc-stress" => assert_eq!(crate::gc::read_gc_stress_env(), 0),
            "tool-options" => {
                assert_eq!(crate::launcher_options::options(), &Default::default());
            }
            other => panic!("no reader {other}"),
        }
    }

    #[test]
    #[cfg_attr(miri, ignore = "starts a process")]
    fn a_privileged_process_ignores_every_runtime_variable() {
        if let Ok(spec) = std::env::var(CHILD) {
            let (reader, mode) = spec.split_once(':').expect("the spec has a mode");
            let _guard = (mode == "faked").then(|| faked::set(true));
            run_child_reader(reader);
            std::process::exit(0);
        }
        let exe = std::env::current_exe().expect("the test binary has a path");
        for (reader, variable) in READERS {
            for mode in ["faked", "real"] {
                let out = std::process::Command::new(&exe)
                    .args([
                        "--exact",
                        "privilege::tests::a_privileged_process_ignores_every_runtime_variable",
                        "--nocapture",
                        "--test-threads=1",
                    ])
                    .env(CHILD, format!("{reader}:{mode}"))
                    .env(variable, "not-a-value")
                    .output()
                    .expect("the test binary starts");
                let stderr = String::from_utf8_lossy(&out.stderr);
                assert_eq!(
                    out.status.success(),
                    mode == "faked",
                    "{variable} {mode}: {stderr}"
                );
            }
        }
    }

    /// `JRT_STACK_HIGH_WATER` names a file the runtime writes at exit, so it is the variable
    /// that matters most in a privileged process. Its child arms the report and exits. A
    /// faked privileged child must leave no file, and the same child without the fake must
    /// write one.
    #[cfg(all(debug_assertions, not(miri)))]
    #[test]
    fn a_privileged_process_writes_no_high_water_file() {
        const VARIABLE: &str = "JRT_STACK_HIGH_WATER";
        if let Ok(mode) = std::env::var(CHILD) {
            let _guard = (mode == "faked").then(|| faked::set(true));
            crate::limits::arm_high_water_for_test();
            std::process::exit(0);
        }
        let exe = std::env::current_exe().expect("the test binary has a path");
        for mode in ["faked", "real"] {
            let path = std::env::temp_dir()
                .join(format!("brolga-high-water-{}-{mode}", std::process::id()));
            let _ = std::fs::remove_file(&path);
            let out = std::process::Command::new(&exe)
                .args([
                    "--exact",
                    "privilege::tests::a_privileged_process_writes_no_high_water_file",
                    "--nocapture",
                    "--test-threads=1",
                ])
                .env(CHILD, mode)
                .env(VARIABLE, &path)
                .output()
                .expect("the test binary starts");
            let stderr = String::from_utf8_lossy(&out.stderr);
            assert!(out.status.success(), "{mode}: {stderr}");
            let written = path.exists();
            let _ = std::fs::remove_file(&path);
            assert_eq!(written, mode == "real", "{VARIABLE} {mode}: {stderr}");
        }
    }

    /// A panic in a privileged program prints no backtrace. Rust's default hook reads
    /// `RUST_BACKTRACE` and prints instruction pointers, so the runtime's hook replaces it. Each
    /// child panics with the variable set. The control child keeps the default hook and must print
    /// a backtrace under `full`, which shows the setup can see one. The children with the
    /// runtime's hook, privileged by the fake and not, must print the message and nothing else.
    #[test]
    #[cfg_attr(miri, ignore = "starts a process")]
    fn a_panic_prints_no_backtrace_whatever_the_variable_says() {
        if let Ok(mode) = std::env::var(CHILD) {
            let _guard = (mode != "plain").then(|| faked::set(true));
            if mode != "control" {
                crate::shutdown::jrt_install_panic_hook();
            }
            panic!("planted panic");
        }
        let exe = std::env::current_exe().expect("the test binary has a path");
        for backtrace in ["0", "1", "full"] {
            for mode in ["control", "privileged", "plain"] {
                let out = std::process::Command::new(&exe)
                    .args([
                        "--exact",
                        "privilege::tests::a_panic_prints_no_backtrace_whatever_the_variable_says",
                        "--nocapture",
                        "--test-threads=1",
                    ])
                    .env(CHILD, mode)
                    .env("RUST_BACKTRACE", backtrace)
                    .output()
                    .expect("the test binary starts");
                let stderr = String::from_utf8_lossy(&out.stderr);
                let printed = stderr.contains("stack backtrace:");
                let label = format!("RUST_BACKTRACE={backtrace} {mode}: {stderr}");
                if mode == "control" {
                    assert_eq!(printed, backtrace != "0", "{label}");
                } else {
                    assert!(!printed, "{label}");
                    assert!(stderr.starts_with("brolga runtime panicked at "), "{label}");
                    assert!(stderr.contains("planted panic"), "{label}");
                    assert_eq!(stderr.lines().count(), 2, "{label}");
                }
            }
        }
    }

    /// An allocation failure goes to std's allocation error hook, not the panic hook, and that
    /// hook reads `RUST_BACKTRACE` itself. With the runtime's panic hook installed and the
    /// process faked privileged, neither an infallible allocation the allocator refuses nor an
    /// explicit `handle_alloc_error` may print a backtrace, whatever the variable says. The
    /// control child skips the hook, so it shows that a backtrace is printed when nothing
    /// removes the variable. The test allocator that refuses an allocation refuses std's own too,
    /// so only the explicit case can show frames, and the refused case checks that none appear.
    #[test]
    #[cfg_attr(miri, ignore = "starts a process")]
    fn an_allocation_failure_prints_no_backtrace_whatever_the_variable_says() {
        if let Ok(spec) = std::env::var(CHILD) {
            let (mode, hook) = spec.split_once(':').expect("the spec has a hook setting");
            let _guard = faked::set(true);
            if hook == "hook" {
                crate::shutdown::jrt_install_panic_hook();
            }
            match mode {
                "refused" => {
                    let v: Vec<u8> = crate::rust_heap::refusing(|| Vec::with_capacity(64));
                    std::hint::black_box(v);
                }
                "explicit" => std::alloc::handle_alloc_error(std::alloc::Layout::new::<u64>()),
                other => panic!("no mode {other}"),
            }
            std::process::exit(0);
        }
        let exe = std::env::current_exe().expect("the test binary has a path");
        for backtrace in ["1", "full"] {
            for mode in ["refused", "explicit"] {
                for hook in ["control", "hook"] {
                    let out = std::process::Command::new(&exe)
                        .args([
                            "--exact",
                            "privilege::tests::an_allocation_failure_prints_no_backtrace_whatever_the_variable_says",
                            "--nocapture",
                            "--test-threads=1",
                        ])
                        .env(CHILD, format!("{mode}:{hook}"))
                        .env("RUST_BACKTRACE", backtrace)
                        .output()
                        .expect("the test binary starts");
                    let stderr = String::from_utf8_lossy(&out.stderr);
                    let label = format!("RUST_BACKTRACE={backtrace} {mode} {hook}: {stderr}");
                    assert!(stderr.contains("memory allocation of "), "{label}");
                    // The test allocator refuses every allocation under `refusing`, std's
                    // included, so the control cannot print its frames in that mode.
                    let printable = mode == "explicit" && hook == "control";
                    assert_eq!(stderr.contains("stack backtrace:"), printable, "{label}");
                }
            }
        }
    }

    /// The files that read the environment on purpose: this one, `System.getenv` in `host.rs`,
    /// and the locale variables in `locale.rs`. A read elsewhere must go through
    /// [`own_variable`], or be listed here with its reason. A line that names `CHILD` reads the
    /// marker a test sets for its own child process.
    const READS_THE_ENVIRONMENT: [&str; 3] = ["privilege.rs", "host.rs", "locale.rs"];

    #[test]
    #[cfg_attr(miri, ignore = "Miri does not read the source folder")]
    fn the_runtime_reads_its_variables_only_through_the_privilege_check() {
        let reads = [
            concat!("env::", "var"),
            concat!("env::", "vars"),
            concat!("get", "env("),
        ];
        let sources = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("src");
        for entry in std::fs::read_dir(sources).expect("read the sources") {
            let path = entry.expect("a source").path();
            let name = path.file_name().expect("a file name").to_string_lossy();
            if !path.is_file() || READS_THE_ENVIRONMENT.contains(&name.as_ref()) {
                continue;
            }
            let text = std::fs::read_to_string(&path).expect("read a source");
            for (number, line) in text.lines().enumerate() {
                if !line.contains("CHILD") {
                    for read in reads {
                        assert!(
                            !line.contains(read),
                            "{}:{} reads the environment directly: {line}",
                            path.display(),
                            number + 1
                        );
                    }
                }
            }
        }
    }
}

//! The `Files` methods that write, against the JVM, comparing what they leave on disk as well as
//! what they print.

use std::{
    ffi::CString,
    fs,
    os::unix::{
        ffi::OsStrExt,
        fs::{MetadataExt, PermissionsExt, symlink},
        process::CommandExt,
    },
    path::{Path, PathBuf},
    process::Command,
    time::{Duration, SystemTime, UNIX_EPOCH},
};

use brolgac::OptConfig;
use tempfile::TempDir;

use crate::{
    ScratchDir, assert_same_output, compile_program_to_executable_with_opts, fixtures_dir, oracle,
    platform::{self, on_linux},
    run_tool, runtime_staticlib, stdlib_classes,
    test_program::TestProgram,
};

/// One step in building a case's starting tree. A path starting `other/` is on another file system.
#[derive(Clone, Copy)]
enum Make {
    File(&'static str, &'static str),
    Dir(&'static str),
    Link(&'static str, &'static str),
    HardLink(&'static str, &'static str),
    Mode(&'static str, u32),
    /// Seconds since the epoch, which may be negative, and nanoseconds.
    Modified(&'static str, i64, u32),
    /// An extended attribute, skipped where the file system has none.
    Tag(&'static str),
    Fifo(&'static str),
}

use Make::{Dir, Fifo, File, HardLink, Link, Mode, Modified, Tag};

const TAG: &str = "user.brolgac-test";

/// Times before this are ones a case set, so a snapshot shows them exactly.
const SET_BY_A_CASE: i64 = 1_500_000_000;

/// What a case leaves on disk.
#[derive(Clone, Copy, PartialEq)]
enum Leaves {
    WhatTheJvmLeaves,
    /// The call fails as on the JVM, which has already removed or overwritten the target. Here
    /// nothing changes: every entry is the one that was there, not a new one like it.
    EverythingAsItWas,
}

use Leaves::{EverythingAsItWas, WhatTheJvmLeaves};

struct Case {
    call: String,
    tree: &'static [Make],
    leaves: Leaves,
}

/// The tree every combination of source, target and option runs on.
const MATRIX: &[Make] = &[
    File("f", "F"),
    Mode("f", 0o776),
    Modified("f", 981_173_106, 123_456_789),
    Tag("f"),
    HardLink("hf", "f"),
    File("g", "G"),
    Dir("e"),
    Mode("e", 0o770),
    Modified("e", 1_012_709_106, 0),
    Dir("n"),
    File("n/x", "X"),
    Link("lf", "f"),
    Link("lg", "g"),
    Link("le", "e"),
    Link("dl", "nowhere"),
    Link("ln", "n"),
];

/// Files and folders the process may not read, list or write.
const LOCKED: &[Make] = &[
    File("s", "S"),
    File("t", "T"),
    Dir("ro"),
    File("ro/s", "ROS"),
    File("ro/t", "ROT"),
    Dir("ro/sd"),
    File("unreadable", "U"),
    Mode("unreadable", 0),
    Dir("empty"),
    Dir("full"),
    File("full/x", "X"),
    Dir("unlistable"),
    Mode("unlistable", 0o300),
    Dir("unlistablefull"),
    File("unlistablefull/x", "X"),
    Dir("unlistablefull/sub"),
    File("unlistablefull/sub/y", "Y"),
    Mode("unlistablefull", 0o300),
    Link("intofull", "unlistablefull/x"),
    Link("tofull", "unlistablefull"),
    Link("circle", "circle"),
    Dir("closed"),
    File("closed/t", "T"),
    Mode("closed", 0),
    Mode("ro", 0o555),
];

const TWO_FILE_SYSTEMS: &[Make] = &[
    File("s", "S"),
    File("t", "T"),
    Dir("empty"),
    Dir("full"),
    File("full/x", "X"),
    Link("l", "s"),
    File("other/s", "OS"),
    Mode("other/s", 0o6750),
    Modified("other/s", 981_173_106, 123_456_789),
    Tag("other/s"),
    File("other/t", "OT"),
    Dir("other/empty"),
    Mode("other/empty", 0o750),
    Modified("other/empty", 1_012_709_106, 5),
    Dir("other/full"),
    File("other/full/x", "X"),
    Link("other/l", "nowhere"),
    File("other/unreadable", "U"),
    Mode("other/unreadable", 0),
    Dir("other/unlistable"),
    Mode("other/unlistable", 0o300),
    Dir("other/ro"),
    File("other/ro/s", "ROS"),
    Dir("other/ro/sd"),
    Link("other/ro/l", "x"),
    Mode("other/ro", 0o555),
    Dir("unlistable"),
    Modified("unlistable", 1_012_709_106, 7),
    Mode("unlistable", 0o300),
    Dir("unlistablefull"),
    File("unlistablefull/x", "X"),
    Mode("unlistablefull", 0o300),
];

/// Files and folders of the caller's own, to copy with their attributes.
const ATTRIBUTES: &[Make] = &[
    File("own", "x"),
    Mode("own", 0o4751),
    File("groupid", "x"),
    Mode("groupid", 0o2640),
    File("tagged", "x"),
    Tag("tagged"),
    // An extended attribute cannot be set on a file that may not be written.
    File("readonly", "x"),
    Tag("readonly"),
    Mode("readonly", 0o444),
    Dir("dir"),
    Modified("dir", 1_012_709_106, 7),
    Mode("dir", 0o2751),
    File("t", "T"),
];

/// Sources that are reached through the target.
const THROUGH_THE_TARGET: &[Make] = &[
    Dir("d"),
    File("d/x", "X"),
    Link("ld", "d"),
    File("f", "F"),
    Link("b", "f"),
    Link("a", "b"),
    Dir("e"),
];

const STREAM: &[Make] = &[
    File("t", "T"),
    Dir("empty"),
    Dir("full"),
    File("full/x", "X"),
    Link("l", "t"),
    Link("dl", "nowhere"),
];

const BEFORE_1970: &[Make] = &[
    File("fraction", "F"),
    Modified("fraction", -100, 500_000_000),
    File("whole", "W"),
    Modified("whole", -100, 0),
    File("t", "T"),
];

fn matrix() -> Vec<Case> {
    let sources = ["f", "hf", "e", "n", "lf", "le", "dl", "absent"];
    let targets = [
        "new", "f", "g", "e", "n", "lf", "lg", "dl", "no/child", "n/new", "g/child",
    ];
    let copies = [
        "",
        " REPLACE_EXISTING",
        " COPY_ATTRIBUTES",
        " NOFOLLOW_LINKS",
        " REPLACE_EXISTING NOFOLLOW_LINKS",
        " REPLACE_EXISTING COPY_ATTRIBUTES",
        " COPY_ATTRIBUTES NOFOLLOW_LINKS",
    ];
    let moves = [
        "",
        " REPLACE_EXISTING",
        " ATOMIC_MOVE",
        " ATOMIC_MOVE REPLACE_EXISTING",
    ];
    let mut calls = Vec::new();
    for source in sources {
        for target in targets {
            for options in copies {
                calls.push(format!("copy {source} {target}{options}"));
            }
            for options in moves {
                calls.push(format!("move {source} {target}{options}"));
            }
        }
    }
    for options in ["", " REPLACE_EXISTING", " ATOMIC_MOVE"] {
        calls.push(format!("move n n/x{options}"));
        calls.push(format!("move n n{options}"));
    }
    calls.push("copy n n/x".to_owned());
    calls.push("copy n n/x REPLACE_EXISTING".to_owned());
    for operation in ["copy", "move"] {
        for options in [
            "ATOMIC_MOVE",
            "COPY_ATTRIBUTES",
            "NOFOLLOW_LINKS",
            "CUSTOM",
            "NULL",
            "ATOMIC_MOVE COPY_ATTRIBUTES",
            "ATOMIC_MOVE CUSTOM",
            "CUSTOM ATOMIC_MOVE",
            "REPLACE_EXISTING REPLACE_EXISTING",
        ] {
            calls.push(format!("{operation} f new {options}"));
        }
        calls.push(format!("{operation} absent new CUSTOM"));
        calls.push(format!("{operation} f f CUSTOM"));
    }
    calls
        .into_iter()
        .map(|call| {
            // The JVM deletes the target, then fails because the source went with it or the
            // rename is impossible.
            let leaves = match call.as_str() {
                "copy lf lf REPLACE_EXISTING"
                | "copy lf lf REPLACE_EXISTING COPY_ATTRIBUTES"
                | "move n n/x REPLACE_EXISTING" => EverythingAsItWas,
                _ => WhatTheJvmLeaves,
            };
            Case {
                call,
                tree: MATRIX,
                leaves,
            }
        })
        .collect()
}

fn on(tree: &'static [Make], leaves: Leaves, calls: &[&str]) -> impl Iterator<Item = Case> {
    calls.iter().map(move |call| Case {
        call: (*call).to_owned(),
        tree,
        leaves,
    })
}

fn failures() -> Vec<Case> {
    let mut cases = Vec::new();
    cases.extend(on(
        LOCKED,
        WhatTheJvmLeaves,
        &[
            "copy unreadable new",
            "copy unreadable t",
            "copy unreadable t REPLACE_EXISTING",
            "copy unreadable unreadable",
            "copy unreadable full REPLACE_EXISTING",
            "move unreadable new",
            "move unreadable t REPLACE_EXISTING",
            "move unreadable full REPLACE_EXISTING",
            "copy unlistable new",
            "copy unlistable new COPY_ATTRIBUTES",
            // A writable target in a folder that is not.
            "copy s ro/t REPLACE_EXISTING",
            "move s ro/t REPLACE_EXISTING",
            "stream - ro/t REPLACE_EXISTING",
            "copy s ro/new",
            "move s ro/new",
            "move ro/s ro/t REPLACE_EXISTING",
            "move ro/s new",
            "move ro/s full REPLACE_EXISTING",
            "copy s unlistable REPLACE_EXISTING",
            "copy s unlistablefull REPLACE_EXISTING",
            "move s unlistable REPLACE_EXISTING",
            "move s unlistablefull REPLACE_EXISTING",
            "copy s empty/. REPLACE_EXISTING",
            "move s empty/. REPLACE_EXISTING",
            "copy s empty/.. REPLACE_EXISTING",
            "move s empty/.. REPLACE_EXISTING",
            "copy empty full REPLACE_EXISTING",
            "move full full/inside",
            "move full/x full REPLACE_EXISTING",
            // A source under a file.
            "copy s/child new",
            "copy s/child t REPLACE_EXISTING",
            "move s/child new",
            "move s/child t REPLACE_EXISTING",
            "move s/child new ATOMIC_MOVE",
            // A source inside a folder that cannot be listed, so the folder is not empty.
            "copy unlistablefull/x unlistablefull REPLACE_EXISTING",
            "move unlistablefull/x unlistablefull REPLACE_EXISTING",
            "copy unlistablefull/sub/y unlistablefull REPLACE_EXISTING",
            "move unlistablefull/sub/y unlistablefull REPLACE_EXISTING",
            "copy intofull unlistablefull REPLACE_EXISTING",
            "move intofull unlistablefull REPLACE_EXISTING",
            "copy tofull/x unlistablefull REPLACE_EXISTING",
            "move tofull/x unlistablefull REPLACE_EXISTING",
            // Targets that cannot be looked up, which is not the same as absent.
            "copy s closed/t",
            "copy s closed/t REPLACE_EXISTING",
            "copy s closed/new",
            "move s closed/t",
            "move s closed/t REPLACE_EXISTING",
            "stream - closed/t REPLACE_EXISTING",
            "copy s t/under REPLACE_EXISTING",
            "move s t/under",
            "copy s circle/under",
            "move s circle/under REPLACE_EXISTING",
            "stream - circle/under REPLACE_EXISTING",
        ],
    ));
    cases.extend(on(
        LOCKED,
        EverythingAsItWas,
        &[
            "move ro/s t REPLACE_EXISTING",
            "move ro/s empty REPLACE_EXISTING",
            "move ro/sd t REPLACE_EXISTING",
            "copy /proc/self/mem t REPLACE_EXISTING",
            // A source reached through an empty folder that cannot be listed.
            "copy unlistable/../s unlistable REPLACE_EXISTING",
            "move unlistable/../s unlistable REPLACE_EXISTING",
        ],
    ));
    cases.extend(on(
        TWO_FILE_SYSTEMS,
        WhatTheJvmLeaves,
        &[
            "move other/s new",
            "move other/s t",
            "move other/s t REPLACE_EXISTING",
            "move other/s empty REPLACE_EXISTING",
            "move other/s full REPLACE_EXISTING",
            "move other/s l REPLACE_EXISTING",
            "move s other/t REPLACE_EXISTING",
            "move other/empty new",
            "move other/empty t REPLACE_EXISTING",
            "move other/empty empty REPLACE_EXISTING",
            "move other/full new",
            "move other/full full REPLACE_EXISTING",
            "move other/full t",
            "move other/l new",
            "move other/l t REPLACE_EXISTING",
            "move other/absent new",
            "move other/s new ATOMIC_MOVE",
            "move other/absent new ATOMIC_MOVE",
            "move other/s t ATOMIC_MOVE",
            "copy other/s new",
            "copy other/s new COPY_ATTRIBUTES",
            "copy other/empty new COPY_ATTRIBUTES",
            "copy other/l new NOFOLLOW_LINKS COPY_ATTRIBUTES",
            "copy other/s t REPLACE_EXISTING COPY_ATTRIBUTES",
            "move other/unreadable new",
            "move other/unlistable new",
            "move s other/ro/new",
            "move s other/ro/s REPLACE_EXISTING",
            "move other/ro/s new",
            "move other/ro/s full REPLACE_EXISTING",
            "move other/s unlistable REPLACE_EXISTING",
            "move other/s unlistablefull REPLACE_EXISTING",
            "move other/empty unlistable REPLACE_EXISTING",
            "move other/empty unlistablefull REPLACE_EXISTING",
            "move other/l unlistable REPLACE_EXISTING",
            "move other/l unlistablefull REPLACE_EXISTING",
        ],
    ));
    cases.extend(on(
        TWO_FILE_SYSTEMS,
        EverythingAsItWas,
        &[
            "move other/unreadable t REPLACE_EXISTING",
            "move other/unlistable t REPLACE_EXISTING",
            "move other/ro/s t REPLACE_EXISTING",
            "move other/ro/s empty REPLACE_EXISTING",
            "move other/ro/sd t REPLACE_EXISTING",
            "move other/ro/l t REPLACE_EXISTING",
            "move other/ro/s unlistable REPLACE_EXISTING",
            "move other/ro/sd unlistable REPLACE_EXISTING",
            "move other/ro/l unlistable REPLACE_EXISTING",
            "move other/unreadable unlistable REPLACE_EXISTING",
            "move other/full unlistable REPLACE_EXISTING",
            "move other/full t REPLACE_EXISTING",
            "move other/full empty REPLACE_EXISTING",
            "move other/full l REPLACE_EXISTING",
        ],
    ));
    cases.extend(on(
        THROUGH_THE_TARGET,
        WhatTheJvmLeaves,
        &["move a b REPLACE_EXISTING"],
    ));
    cases.extend(on(
        THROUGH_THE_TARGET,
        EverythingAsItWas,
        &[
            "copy ld/x ld REPLACE_EXISTING",
            "move ld/x ld REPLACE_EXISTING",
            "copy a b REPLACE_EXISTING",
            "copy e/../f e REPLACE_EXISTING",
            "move e/../f e REPLACE_EXISTING",
        ],
    ));
    cases.extend(on(
        STREAM,
        WhatTheJvmLeaves,
        &[
            "stream - new",
            "stream - t",
            "stream - t REPLACE_EXISTING",
            "stream - l",
            "stream - l REPLACE_EXISTING",
            "stream - dl",
            "stream - dl REPLACE_EXISTING",
            "stream - empty REPLACE_EXISTING",
            "stream - full REPLACE_EXISTING",
            "stream - no/child",
            "stream - t COPY_ATTRIBUTES",
            "stream - t NULL",
            "copy /dev/null new",
            // A new target keeps what arrived.
            "failing-stream - new",
            "failing-stream - new REPLACE_EXISTING",
        ],
    ));
    cases.extend(on(
        STREAM,
        EverythingAsItWas,
        &[
            "failing-stream - t REPLACE_EXISTING",
            "failing-stream - l REPLACE_EXISTING",
            "failing-stream - empty REPLACE_EXISTING",
        ],
    ));
    cases.extend(on(
        BEFORE_1970,
        WhatTheJvmLeaves,
        &[
            "copy fraction new COPY_ATTRIBUTES",
            "copy fraction new",
            "copy whole new COPY_ATTRIBUTES",
            "move fraction new",
        ],
    ));
    cases.extend(on(
        BEFORE_1970,
        EverythingAsItWas,
        &["copy fraction t REPLACE_EXISTING COPY_ATTRIBUTES"],
    ));
    cases.retain(|case| {
        !case.call.contains("other/")
            || on_linux("needs a macOS port: a second file system is `/dev/shm`")
    });
    cases.retain(|case| {
        !case.call.contains("/proc/")
            || on_linux(
                "needs a macOS port: `/proc/self/mem` makes a read fail after the file opens",
            )
    });
    cases
}

fn attributes() -> Vec<Case> {
    on(
        ATTRIBUTES,
        WhatTheJvmLeaves,
        &[
            "copy own new COPY_ATTRIBUTES",
            "copy groupid new COPY_ATTRIBUTES",
            "copy tagged new COPY_ATTRIBUTES",
            "copy readonly new COPY_ATTRIBUTES",
            "copy dir new COPY_ATTRIBUTES",
            "copy own t REPLACE_EXISTING COPY_ATTRIBUTES",
            "copy own new",
            "copy dir new",
            // Another user's files, whose owner a copy cannot keep: plain, set-uid, set-gid, and
            // directories, one of them set-gid and one sticky.
            "copy /etc/hostname new COPY_ATTRIBUTES",
            "copy /usr/bin/passwd new COPY_ATTRIBUTES",
            "copy /usr/bin/chage new COPY_ATTRIBUTES",
            "copy /usr/bin/passwd t REPLACE_EXISTING COPY_ATTRIBUTES",
            "copy /usr/share new COPY_ATTRIBUTES",
            "copy /var/mail new COPY_ATTRIBUTES",
            "copy /tmp new COPY_ATTRIBUTES",
            "copy /bin new COPY_ATTRIBUTES NOFOLLOW_LINKS",
        ],
    )
    .collect()
}

fn c_path(path: &Path) -> CString {
    CString::new(path.as_os_str().as_bytes()).expect("path without NUL")
}

fn modified_at(seconds: i64, nanos: u32) -> SystemTime {
    let whole = Duration::from_secs(seconds.unsigned_abs());
    let base = if seconds < 0 {
        UNIX_EPOCH - whole
    } else {
        UNIX_EPOCH + whole
    };
    base + Duration::from_nanos(u64::from(nanos))
}

fn build(tree: &[Make], here: &Path, there: &Path) {
    let at = |path: &str| match path.strip_prefix("other/") {
        Some(rest) => there.join(rest),
        None => here.join(path),
    };
    for step in tree {
        match *step {
            File(path, contents) => fs::write(at(path), contents).expect("write"),
            Dir(path) => fs::create_dir(at(path)).expect("create dir"),
            Link(path, to) => symlink(to, at(path)).expect("symlink"),
            HardLink(path, to) => fs::hard_link(at(to), at(path)).expect("hard link"),
            Mode(path, mode) => {
                fs::set_permissions(at(path), fs::Permissions::from_mode(mode)).expect("chmod")
            }
            Modified(path, seconds, nanos) => fs::File::open(at(path))
                .and_then(|f| f.set_modified(modified_at(seconds, nanos)))
                .expect("set time"),
            Fifo(path) => {
                let path = c_path(&at(path));
                // SAFETY: `path` is a NUL-terminated string.
                let rc = unsafe { libc::mkfifo(path.as_ptr(), 0o666) };
                assert_eq!(rc, 0, "mkfifo: {}", std::io::Error::last_os_error());
            }
            Tag(path) => {
                if let Err(error) = platform::set_attribute(&at(path), TAG, b"y") {
                    assert_eq!(
                        error.raw_os_error(),
                        Some(libc::ENOTSUP),
                        "setxattr: {error}"
                    );
                }
            }
        }
    }
}

/// Runs `look` with the owner permissions `needed` added to `path`, then puts its mode back.
fn with_access<T>(path: &Path, mode: u32, needed: u32, look: impl FnOnce() -> T) -> T {
    if mode & needed == needed {
        return look();
    }
    let set = |mode: u32| {
        fs::set_permissions(path, fs::Permissions::from_mode(mode & 0o7777)).expect("chmod")
    };
    set(mode | needed);
    let result = look();
    set(mode);
    result
}

/// One line per entry under `path`: kind, mode, owner, contents or link target, and any time a
/// case set. With `identity`, also the inode and the exact time, which tell an entry from a new
/// one like it. `written` names the folders where temporary names come and go, whose times change.
fn describe(path: &Path, name: &str, identity: Option<&[String]>, lines: &mut Vec<String>) {
    let Ok(meta) = fs::symlink_metadata(path) else {
        return;
    };
    let mut line = format!("{name} {:o} {}:{}", meta.mode(), meta.uid(), meta.gid());
    if let Some(written) = identity {
        line += &format!(" inode {}", meta.ino());
        if !written.iter().any(|w| w == name) {
            line += &format!(" at {}.{:09}", meta.mtime(), meta.mtime_nsec());
        }
    }
    if meta.is_symlink() {
        let to = fs::read_link(path).expect("read link");
        lines.push(format!("{line} -> {}", to.display()));
        return;
    }
    if meta.mtime() < SET_BY_A_CASE {
        line += &format!(" modified {}.{:09}", meta.mtime(), meta.mtime_nsec());
    }
    if platform::has_attribute(path, TAG) {
        line += " tagged";
    }
    if meta.is_file() {
        let bytes = with_access(path, meta.mode(), 0o400, || fs::read(path)).expect("read");
        // A program's bytes are compared by length and sum.
        if bytes.len() > 100 {
            let sum: u64 = bytes.iter().map(|&b| u64::from(b)).sum();
            line += &format!(" {} bytes, sum {sum}", bytes.len());
        } else {
            line += &format!(" {:?}", String::from_utf8_lossy(&bytes));
        }
    }
    lines.push(line);
    if meta.is_dir() {
        with_access(path, meta.mode(), 0o500, || {
            let mut names: Vec<String> = fs::read_dir(path)
                .expect("list")
                .map(|e| e.expect("entry").file_name().into_string().expect("UTF-8"))
                .collect();
            names.sort();
            for child in names {
                describe(
                    &path.join(&child),
                    &format!("{name}/{child}"),
                    identity,
                    lines,
                );
            }
        });
    }
}

/// A folder on a different file system from `dir`, so that no rename reaches it.
fn on_another_file_system(dir: &Path) -> TempDir {
    let device = |path: &Path| fs::metadata(path).ok().map(|m| m.dev());
    let candidate = [
        PathBuf::from("/dev/shm"),
        PathBuf::from(env!("CARGO_TARGET_TMPDIR")),
    ]
    .into_iter()
    .find(|path| device(path).is_some_and(|d| Some(d) != device(dir)))
    .expect("a second file system: neither /dev/shm nor the build folder is one");
    tempfile::Builder::new()
        .prefix("brolgac-other-")
        .tempdir_in(candidate)
        .expect("scratch dir on the other file system")
}

/// The folder `other/` stands for, on a different file system from `dir` where the system has a
/// known one.
fn other_folder(dir: &Path) -> TempDir {
    if on_linux("needs a macOS port: a second file system is `/dev/shm`") {
        on_another_file_system(dir)
    } else {
        TempDir::new().expect("scratch dir")
    }
}

/// What a run printed, and each case's tree before and after.
struct Run {
    output: std::process::Output,
    before: Vec<Snapshot>,
    after: Vec<Snapshot>,
}

/// One case's two folders, as [`describe`] reports them without and with identity.
struct Snapshot {
    shape: Vec<String>,
    identity: Vec<String>,
}

fn run(cases: &[Case], program: impl FnOnce(&Path) -> std::process::Output) -> Run {
    let dir = ScratchDir(TempDir::new().expect("scratch dir"));
    let here = dir.0.path();
    let other = ScratchDir(other_folder(here));
    let there = other.0.path();
    symlink(there, here.join("other")).expect("link to the other file system");
    let folders: Vec<(PathBuf, PathBuf)> = (0..cases.len())
        .map(|n| (here.join(format!("c{n}")), there.join(format!("c{n}"))))
        .collect();
    let mut calls = String::new();
    for (case, (near, far)) in cases.iter().zip(&folders) {
        fs::create_dir(near).expect("case dir");
        fs::create_dir(far).expect("case dir");
        build(case.tree, near, far);
        calls += &case.call;
        calls.push('\n');
    }
    fs::write(here.join("cases"), calls).expect("write cases");
    let snapshot = || -> Vec<Snapshot> {
        cases
            .iter()
            .zip(&folders)
            .map(|(case, (near, far))| {
                let written = written_folders(&case.call);
                let of = |identity: Option<&[String]>| {
                    let mut lines = Vec::new();
                    describe(near, ".", identity, &mut lines);
                    describe(far, "other", identity, &mut lines);
                    lines
                };
                Snapshot {
                    shape: of(None),
                    identity: of(Some(&written)),
                }
            })
            .collect()
    };
    let before = snapshot();
    let output = program(here);
    let after = snapshot();
    Run {
        output,
        before,
        after,
    }
}

/// The two folders of a case and the folder of the call's target, as [`describe`] names them.
fn written_folders(call: &str) -> Vec<String> {
    let target = call.split(' ').nth(2).expect("a target");
    let mut written = vec![".".to_owned(), "other".to_owned()];
    if let Some((parent, _)) = target.rsplit_once('/') {
        written.push(if parent == "other" || parent.starts_with("other/") {
            parent.to_owned()
        } else {
            format!("./{parent}")
        });
    }
    written
}

/// A fixture compiled for the JVM and natively, with the optimizer off and on.
struct Program {
    name: &'static str,
    classes: TempDir,
    executables: Vec<(&'static str, PathBuf)>,
}

impl Program {
    fn compile(name: &'static str) -> Self {
        let classes = TempDir::new().expect("temp dir");
        let source = fixtures_dir().join(format!("{name}.java"));
        run_tool(
            classes.path(),
            "javac",
            &[
                "-encoding",
                "utf-8",
                "-d",
                ".",
                source.to_str().expect("UTF-8 path"),
            ],
        );
        let mut binaries = stdlib_classes().to_vec();
        for entry in fs::read_dir(classes.path()).expect("classes") {
            let path = entry.expect("entry").path();
            if path.extension().is_some_and(|e| e == "class") {
                binaries.push(fs::read(path).expect("class file"));
            }
        }
        let executables = [
            ("unopt", OptConfig::disabled()),
            ("opt", OptConfig::all_enabled()),
        ]
        .into_iter()
        .map(|(label, config)| {
            let exe = classes.path().join(format!("{name}-{label}"));
            compile_program_to_executable_with_opts(
                &binaries,
                name,
                runtime_staticlib(),
                &exe,
                config,
            )
            .expect("brolgac compilation failed");
            (label, exe)
        })
        .collect();
        Self {
            name,
            classes,
            executables,
        }
    }

    fn on_the_jvm(&self, dir: &Path, umask: libc::mode_t) -> std::process::Output {
        let mut java = oracle::java();
        java.arg("-Dstdout.encoding=UTF-8")
            .arg("-cp")
            .arg(self.classes.path())
            .arg(self.name);
        let output = oracle::Java::wrap(under_umask(&java.into_command(), umask))
            .current_dir(dir)
            .output()
            .expect("failed to run java");
        assert!(
            output.status.success(),
            "{}",
            String::from_utf8_lossy(&output.stderr)
        );
        output
    }

    fn natively(&self, exe: &Path, dir: &Path, umask: libc::mode_t) -> std::process::Output {
        under_umask(&Command::new(exe), umask)
            .current_dir(dir)
            .test_output(self.name)
    }
}

/// `command`, run by a shell that sets this umask first. The test runner rebuilds a command from
/// its program and arguments, so the umask travels as part of them.
fn under_umask(command: &Command, umask: libc::mode_t) -> Command {
    let mut shell = Command::new("sh");
    shell
        .arg("-c")
        .arg(format!("umask {umask:03o} && exec \"$@\""))
        .arg("sh")
        .arg(command.get_program())
        .args(command.get_args());
    for (name, value) in command.get_envs() {
        match value {
            Some(value) => shell.env(name, value),
            None => shell.env_remove(name),
        };
    }
    shell
}

const UMASK: libc::mode_t = 0o022;

fn check(program: &Program, cases: &[Case], umask: libc::mode_t) {
    let jvm = run(cases, |dir| program.on_the_jvm(dir, umask));
    for (label, exe) in &program.executables {
        let label = format!("{label}, umask {umask:03o}");
        let native = run(cases, |dir| program.natively(exe, dir, umask));
        assert_same_output(&label, &native.output, &jvm.output);

        let mut wrong = Vec::new();
        for (n, case) in cases.iter().enumerate() {
            let (ours, theirs) = (&native.after[n], &jvm.after[n]);
            let problem = match case.leaves {
                WhatTheJvmLeaves if ours.shape != theirs.shape => {
                    Some(("differs from the JVM", &theirs.shape, &ours.shape))
                }
                EverythingAsItWas if ours.identity != native.before[n].identity => Some((
                    "changed the tree",
                    &native.before[n].identity,
                    &ours.identity,
                )),
                EverythingAsItWas if theirs.shape == jvm.before[n].shape => Some((
                    "is listed as differing, but the JVM changes nothing",
                    &theirs.shape,
                    &ours.shape,
                )),
                _ => None,
            };
            if let Some((what, expected, actual)) = problem {
                wrong.push(format!(
                    "case {n} `{}` {what}\n  expected {expected:#?}\n  actual {actual:#?}",
                    case.call
                ));
            }
        }
        assert!(
            wrong.is_empty(),
            "{label}: {} cases\n{}",
            wrong.len(),
            wrong[..wrong.len().min(8)].join("\n")
        );
    }
}

/// Every pairing of a file, hard link, directory, link and missing path as source and target, with
/// every set of options.
#[test]
fn files_copy_and_move_match_openjdk() {
    check(&Program::compile("FilesCopyMove"), &matrix(), UMASK);
}

/// Permissions, two file systems, sources reached through the target and streams that fail. Where
/// the JVM loses the target on a failure, we keep it.
#[test]
fn files_copy_and_move_failures_keep_the_target() {
    check(&Program::compile("FilesCopyMove"), &failures(), UMASK);
}

/// `COPY_ATTRIBUTES` where the owner carries over and where it cannot, under umasks that leave
/// the group and others some access, none, and nobody any.
#[test]
fn files_copy_attributes_matches_openjdk() {
    let program = Program::compile("FilesCopyMove");
    for umask in [0o022, 0o077, 0o777] {
        check(&program, &attributes(), umask);
    }
}

const MORE: &[Make] = &[
    Dir("d"),
    Link("dangling", "nowhere"),
    Dir("readonly"),
    Mode("readonly", 0o555),
    File("unreadable", "U"),
    Mode("unreadable", 0),
    Dir("times"),
    File("times/nanos", ""),
    Modified("times/nanos", 981_173_106, 123_456_789),
    File("times/whole", ""),
    Modified("times/whole", 981_173_106, 0),
    File("times/tenth", ""),
    Modified("times/tenth", 981_173_106, 100_000_000),
    File("times/micro", ""),
    Modified("times/micro", 981_173_106, 1_000),
    File("times/epoch", ""),
    Modified("times/epoch", 0, 0),
    File("times/before", ""),
    Modified("times/before", -1, 999_999_999),
    File("times/old", ""),
    Modified("times/old", -2_166_000_000, 250_000_000),
    File("times/millisecond", ""),
    Modified("times/millisecond", -2, 998_500_000),
    File("times/later", ""),
    Modified("times/later", 7_258_118_400, 0),
    Link("times/link", "nanos"),
    Dir("w"),
    Dir("w/a"),
    Dir("w/a/b"),
    Dir("w/c"),
    File("w/a/f", "1"),
    File("w/a/b/g", "2"),
    Link("w/a/lf", "f"),
    Link("w/a/b/up", ".."),
    Link("w/c/toa", "../a"),
    Link("w/c/dangling", "nowhere"),
    Dir("self"),
    Link("self/me", "."),
    Link("circle", "circle"),
    Dir("holder"),
    Link("holder/circle", "circle"),
    Dir("beneath"),
    File("beneath/file", ""),
    Link("beneath/under", "file/child"),
    Dir("denied"),
    Dir("denied/open"),
    Dir("denied/locked"),
    File("denied/locked/f", ""),
    Mode("denied/locked", 0),
    Dir("unsearchable"),
    File("unsearchable/f", ""),
    Mode("unsearchable", 0o600),
];

/// `text` with every temporary name's random number replaced.
fn without_random_numbers(text: &str) -> String {
    let mut out = String::new();
    let mut digits = String::new();
    for c in text.chars().chain(['\0']) {
        if c.is_ascii_digit() {
            digits.push(c);
            continue;
        }
        out += if digits.len() >= 12 { "N" } else { &digits };
        digits.clear();
        out.push(c);
    }
    out.pop();
    out
}

/// Creating files and temporary files, with the permissions they get, then times, walks, lines and
/// copies to and from streams.
#[test]
fn files_create_walk_and_lines_match_openjdk() {
    let program = Program::compile("FilesMore");
    let run = |launch: &dyn Fn(&Path) -> std::process::Output| {
        let dir = ScratchDir(TempDir::new().expect("scratch dir"));
        build(MORE, dir.0.path(), dir.0.path());
        let output = launch(dir.0.path());
        let mut tree = Vec::new();
        describe(dir.0.path(), ".", None, &mut tree);
        let mut tree: Vec<String> = tree.iter().map(|l| without_random_numbers(l)).collect();
        tree.sort();
        (output, tree)
    };
    let (jvm, jvm_tree) = run(&|dir| program.on_the_jvm(dir, UMASK));
    for (label, exe) in &program.executables {
        let (native, tree) = run(&|dir| program.natively(exe, dir, UMASK));
        assert_same_output(label, &native, &jvm);
        assert_eq!(tree, jvm_tree, "{label}: files left behind");
    }
}

/// Folders of links, loops and entries that cannot be read, to walk.
const WALK: &[Make] = &[
    Dir("w"),
    Dir("w/a"),
    Dir("w/a/b"),
    Dir("w/c"),
    File("w/a/f", "1"),
    File("w/a/b/g", "22"),
    Link("w/a/lf", "f"),
    Link("w/a/b/up", ".."),
    Link("w/c/toa", "../a"),
    Link("w/c/dangling", "nowhere"),
    Dir("w/self"),
    Link("w/self/me", "."),
    Link("circle", "circle"),
    Link("loop", "loop2"),
    Link("loop2", "loop"),
    Dir("w/denied"),
    Dir("w/denied/open"),
    Dir("w/denied/locked"),
    File("w/denied/locked/f", ""),
    Link("w/denied/tolocked", "locked"),
    Mode("w/denied/locked", 0),
    Dir("w/unsearchable"),
    File("w/unsearchable/f", ""),
    Mode("w/unsearchable", 0o600),
    File("w/noread", "x"),
    Mode("w/noread", 0),
    Dir("special"),
    Fifo("special/pipe"),
    File("special/plain", "p"),
    Dir("flat"),
    Dir("flat/d1"),
    Dir("flat/d2"),
    File("flat/d1/a", ""),
    File("flat/d1/b", ""),
    File("flat/d2/a", ""),
    File("flat/d2/b", ""),
    File("flat/f1", "1"),
    File("flat/f2", "2"),
    Link("flat/l1", "f1"),
    Dir("v"),
    Dir("v/d1"),
    File("v/f1", "1"),
    File("v/f2", "2"),
    File("v/f3", "3"),
    File("v/d1/x", ""),
    Dir("v2"),
    Dir("v2/d1"),
    Dir("v2/d2"),
    Dir("v2/d3"),
    Dir("v2/d4"),
    Dir("v2/d5"),
    File("v2/d1/x", ""),
    File("v2/d2/x", ""),
    File("v2/d3/x", ""),
    File("v2/d4/x", ""),
    File("v2/d5/x", ""),
    Dir("v3"),
    Dir("v3/sw"),
    File("v3/sw/in", ""),
    File("v3/g1", "1"),
    File("v3/g2", ""),
    Dir("v4"),
    File("v4/h1", ""),
    File("v4/h2", ""),
    File("v4/h3", ""),
    Dir("keep"),
    File("keep/precious", "gold"),
    Dir("del"),
    Dir("del/sub"),
    File("del/a", ""),
    File("del/sub/b", ""),
    Link("del/tokeep", "../keep"),
    Link("del/sub/tofile", "../../keep/precious"),
    Dir("t"),
    Dir("closed"),
    Dir("closed/inner"),
    File("closed/inner/f", ""),
    Link("t/lnk", "../closed/inner"),
    Mode("closed", 0),
    Dir("outside"),
    File("outside/victim", "v"),
    Dir("fdel"),
    Dir("fdel/sub"),
    File("fdel/a", ""),
    File("fdel/sub/b", ""),
    Link("fdel/toout", "../outside"),
    Link("fdel/sub/tofile", "../../keep/precious"),
];

/// Files of every kind and mode, to ask about and to change.
const PERMISSIONS: &[Make] = &[
    File("f", "hello"),
    Mode("f", 0o640),
    Modified("f", 981_173_106, 123_456_789),
    HardLink("hf", "f"),
    Dir("d"),
    Mode("d", 0o750),
    Link("lf", "f"),
    Link("ld", "d"),
    Link("dangling", "nowhere"),
    Link("circle", "circle"),
    File("unreadable", "U"),
    Mode("unreadable", 0),
    Dir("locked"),
    File("locked/f", ""),
    Mode("locked", 0),
    Dir("empty"),
    Fifo("pipe"),
    Mode("pipe", 0o600),
    File("old", "o"),
    Modified("old", -100, 500_000_000),
    File("readonly", "r"),
    Mode("readonly", 0o444),
    File("exec", "e"),
    Mode("exec", 0o755),
    File("noexec", "n"),
    Mode("noexec", 0o644),
    File("ownwrite", "w"),
    Mode("ownwrite", 0o200),
    File("setuid", "s"),
    Mode("setuid", 0o4755),
    Dir("sticky"),
    Mode("sticky", 0o1777),
];

/// Links and the folders to make them in, one of the folders on another file system.
const LINKS: &[Make] = &[
    File("f", "hello"),
    Mode("f", 0o640),
    HardLink("hf", "f"),
    Dir("d"),
    Mode("d", 0o750),
    Link("lf", "f"),
    Link("ld", "d"),
    Link("dangling", "nowhere"),
    Link("circle", "circle"),
    File("g", "G"),
    File("unreadable", "U"),
    Mode("unreadable", 0),
    Dir("locked"),
    File("locked/f", ""),
    Mode("locked", 0),
    Dir("empty"),
    Fifo("pipe"),
    Mode("pipe", 0o600),
    Dir("readonly"),
    Mode("readonly", 0o555),
    File("other/f", "O"),
    Link("other/lf", "f"),
    Dir("other/d"),
];

/// Runs `name` on the JVM and natively, each in a folder built from `tree`, under every umask, and
/// requires the same output and the same tree afterwards.
fn fixture_matches_openjdk(name: &'static str, tree: &'static [Make], umasks: &[libc::mode_t]) {
    let program = Program::compile(name);
    let run = |umask: libc::mode_t,
               launch: &dyn Fn(&Path, libc::mode_t) -> std::process::Output| {
        let dir = ScratchDir(TempDir::new().expect("scratch dir"));
        let other = ScratchDir(other_folder(dir.0.path()));
        symlink(other.0.path(), dir.0.path().join("other")).expect("link to the other file system");
        build(tree, dir.0.path(), other.0.path());
        let output = launch(dir.0.path(), umask);
        let mut lines = Vec::new();
        describe(dir.0.path(), ".", None, &mut lines);
        describe(other.0.path(), "other", None, &mut lines);
        // The link to the other file system names a folder that differs from run to run.
        lines.retain(|line| !line.starts_with("./other "));
        let mut lines: Vec<String> = lines.iter().map(|l| without_random_numbers(l)).collect();
        lines.sort();
        (output, lines)
    };
    for &umask in umasks {
        let (jvm, jvm_tree) = run(umask, &|dir, umask| program.on_the_jvm(dir, umask));
        for (label, exe) in &program.executables {
            let (native, native_tree) = run(umask, &|dir, umask| program.natively(exe, dir, umask));
            let label = format!("{label}, umask {umask:03o}");
            assert_same_output(&label, &native, &jvm);
            assert_eq!(native_tree, jvm_tree, "{label}: the tree left behind");
        }
    }
}

/// `walkFileTree` and `Files.find`: every result at every callback, links followed and not,
/// loops, entries that cannot be read and entries that change during the walk.
#[test]
fn files_walk_file_tree_and_find_match_openjdk() {
    fixture_matches_openjdk("FilesWalkTree", WALK, &[UMASK]);
}

/// Attributes, views, the string form of both, time stamps and owners.
#[test]
fn files_attributes_match_openjdk() {
    fixture_matches_openjdk("FilesAttributes", PERMISSIONS, &[UMASK]);
}

/// Permissions, access checks, and initial attributes of created files and folders, under umasks
/// that leave the group and others some access, none, and write access too.
#[test]
fn files_permissions_match_openjdk() {
    fixture_matches_openjdk("FilesPermissions", PERMISSIONS, &[0o022, 0o077, 0o002]);
}

/// Symbolic and hard links, `isSameFile` and `isHidden`.
#[test]
fn files_links_match_openjdk() {
    fixture_matches_openjdk("FilesLinks", LINKS, &[UMASK]);
}

/// A program with its output piped, which a watchdog kills when the deadline passes. The
/// deadline runs from the start through every read and wait, so a program that hangs or ignores
/// a signal fails the test instead of stopping it.
struct Supervised {
    child: std::process::Child,
    output: std::io::BufReader<std::process::ChildStdout>,
    stop_watchdog: Option<std::sync::mpsc::Sender<()>>,
    watchdog: Option<std::thread::JoinHandle<bool>>,
}

impl Supervised {
    fn start(command: &mut Command, deadline: Duration) -> Self {
        let mut child = crate::common::dies_with_test(command)
            .stdout(std::process::Stdio::piped())
            .spawn()
            .expect("start the program");
        let output = std::io::BufReader::new(child.stdout.take().expect("piped output"));
        let pid = libc::pid_t::try_from(child.id()).expect("a pid");
        let (stop_watchdog, stopped) = std::sync::mpsc::channel::<()>();
        let watchdog = std::thread::spawn(move || {
            let overdue =
                stopped.recv_timeout(deadline) == Err(std::sync::mpsc::RecvTimeoutError::Timeout);
            if overdue {
                // SAFETY: The child is reaped only after this thread has been joined.
                unsafe { libc::kill(pid, libc::SIGKILL) };
            }
            overdue
        });
        Self {
            child,
            output,
            stop_watchdog: Some(stop_watchdog),
            watchdog: Some(watchdog),
        }
    }

    /// Starts `exe` with `args` and waits for its first line, which says it is about to begin.
    fn start_ready(exe: &Path, args: &[&std::ffi::OsStr], deadline: Duration) -> Self {
        Self::start_ready_with(exe, args, deadline, &[], None)
    }

    /// [`Self::start_ready`] with `envs` set and, when given, a library loaded first.
    fn start_ready_with(
        exe: &Path,
        args: &[&std::ffi::OsStr],
        deadline: Duration,
        envs: &[(&str, &str)],
        preload: Option<&Path>,
    ) -> Self {
        let mut command = Command::new(exe);
        command.args(args).envs(envs.iter().copied());
        if let Some(library) = preload {
            // An ASan build checks that its runtime loads first, which a preloaded library breaks.
            let asan = match std::env::var("ASAN_OPTIONS") {
                Ok(options) => format!("{options}:verify_asan_link_order=0"),
                Err(_) => "verify_asan_link_order=0".to_owned(),
            };
            command.env("LD_PRELOAD", library).env("ASAN_OPTIONS", asan);
        }
        let mut program = Self::start(&mut command, deadline);
        assert_eq!(program.line(), "ready", "{args:?}");
        program
    }

    /// The next line of output, or an empty string at its end.
    fn line(&mut self) -> String {
        use std::io::BufRead;

        let mut line = String::new();
        self.output.read_line(&mut line).expect("read a line");
        line.trim_end().to_owned()
    }

    /// Whether the program has exited, without reaping it.
    fn has_exited(&self) -> bool {
        let pid = libc::id_t::try_from(self.child.id()).expect("a pid");
        // SAFETY: An all-zero `siginfo_t` is a valid value, and `waitid` writes only to it.
        let mut info: libc::siginfo_t = unsafe { std::mem::zeroed() };
        // SAFETY: `WNOWAIT` leaves the child unreaped, and `WNOHANG` returns at once.
        let rc = unsafe {
            libc::waitid(
                libc::P_PID,
                pid,
                &mut info,
                libc::WEXITED | libc::WNOHANG | libc::WNOWAIT,
            )
        };
        assert_eq!(rc, 0, "{}", std::io::Error::last_os_error());
        // SAFETY: `waitid` filled `info`, and `si_pid` is zero until the child has exited.
        unsafe { info.si_pid() != 0 }
    }

    fn rest(&mut self) -> Vec<String> {
        std::iter::from_fn(|| Some(self.line()))
            .take_while(|line| !line.is_empty())
            .collect()
    }

    fn signal(&self, signal: libc::c_int) {
        let pid = libc::pid_t::try_from(self.child.id()).expect("a pid");
        // SAFETY: The child is not reaped until `finish`.
        assert_eq!(unsafe { libc::kill(pid, signal) }, 0);
    }

    /// Waits for the program to exit and reaps it. Returns its status, and whether the watchdog
    /// had to kill it.
    fn finish(mut self) -> (std::process::ExitStatus, bool) {
        let pid = libc::id_t::try_from(self.child.id()).expect("a pid");
        loop {
            // SAFETY: An all-zero `siginfo_t` is a valid value, and `waitid` writes only to it.
            let mut info: libc::siginfo_t = unsafe { std::mem::zeroed() };
            // SAFETY: `WNOWAIT` leaves the child unreaped, so the watchdog's pid stays its own.
            let rc =
                unsafe { libc::waitid(libc::P_PID, pid, &mut info, libc::WEXITED | libc::WNOWAIT) };
            if rc == 0 {
                break;
            }
            assert_eq!(
                std::io::Error::last_os_error().kind(),
                std::io::ErrorKind::Interrupted
            );
        }
        self.stop_watchdog.take();
        let overdue = self
            .watchdog
            .take()
            .expect("a watchdog")
            .join()
            .expect("watchdog");
        (self.child.wait().expect("reap the program"), overdue)
    }
}

impl Drop for Supervised {
    fn drop(&mut self) {
        if let Some(watchdog) = self.watchdog.take() {
            let _ = self.child.kill();
            self.stop_watchdog.take();
            let _ = watchdog.join();
            let _ = self.child.wait();
        }
    }
}

const PROGRAM_DEADLINE: Duration = Duration::from_secs(30);

/// A program that never prints, and one that ignores what it is told, both end at the deadline.
#[test]
fn a_program_that_hangs_is_stopped_at_its_deadline() {
    let started = std::time::Instant::now();
    let mut command = Command::new("sh");
    command.args(["-c", "exec sleep 1000"]);
    let mut silent = Supervised::start(&mut command, Duration::from_millis(300));
    assert_eq!(silent.line(), "", "no output before the kill");
    let (status, overdue) = silent.finish();
    assert!(overdue && !status.success());

    let mut command = Command::new("sh");
    command.args(["-c", "trap '' TERM; echo ready; while :; do sleep 1; done"]);
    let mut stubborn = Supervised::start(&mut command, Duration::from_secs(15));
    assert_eq!(stubborn.line(), "ready");
    stubborn.signal(libc::SIGTERM);
    let (status, overdue) = stubborn.finish();
    assert!(overdue && !status.success());
    assert!(started.elapsed() < Duration::from_secs(60));
}

/// The names in `dir`, sorted.
fn names(dir: &Path) -> Vec<String> {
    let mut names: Vec<String> = fs::read_dir(dir)
        .expect("list the folder")
        .map(|e| e.expect("entry").file_name().to_string_lossy().into_owned())
        .collect();
    names.sort();
    names
}

/// A signal that stops the program while it replaces a target must not leave the target under a
/// temporary name, whichever of the three signals it is and whether the program has a hook.
/// The program stops at a different point in its loop each time.
#[test]
fn a_signal_does_not_strand_the_target_under_a_temporary_name() {
    let program = Program::compile("FilesMoveRaces");
    let signals = [
        (libc::SIGTERM, 40u64),
        (libc::SIGINT, 10),
        (libc::SIGHUP, 10),
    ];
    for (label, exe) in &program.executables {
        for (mode, hook) in [("swap", false), ("swap-hook", true), ("swap-across", false)] {
            if mode == "swap-across"
                && !on_linux("needs a macOS port: a second file system is `/dev/shm`")
            {
                continue;
            }
            for (signal, trials) in signals {
                for trial in 0..trials {
                    let what = format!("{label}, {mode}, signal {signal}, trial {trial}");
                    let dir = ScratchDir(TempDir::new().expect("scratch dir"));
                    let other = ScratchDir(other_folder(dir.0.path()));
                    let mut args = vec![mode.as_ref(), dir.0.path().as_os_str()];
                    if mode == "swap-across" {
                        args.push(other.0.path().as_os_str());
                    }
                    let mut command = Command::new(exe);
                    command.args(&args);
                    // SAFETY: `signal` is async-signal-safe. The test sends these signals to
                    // the child, which must not inherit an ignored disposition from its runner.
                    unsafe {
                        command.pre_exec(|| {
                            for signal in [libc::SIGTERM, libc::SIGINT, libc::SIGHUP] {
                                if libc::signal(signal, libc::SIG_DFL) == libc::SIG_ERR {
                                    return Err(std::io::Error::last_os_error());
                                }
                            }
                            Ok(())
                        });
                    }
                    let mut program = Supervised::start(&mut command, PROGRAM_DEADLINE);
                    assert_eq!(program.line(), "ready", "{args:?}");
                    std::thread::sleep(Duration::from_micros(200 + trial * 137 % 1000));
                    program.signal(signal);
                    let said = program.rest();
                    let (status, overdue) = program.finish();
                    assert!(!overdue, "{what}: the program ignored the signal");
                    assert_eq!(status.code(), Some(128 + signal), "{what}");
                    if hook {
                        assert_eq!(said, ["target present"], "{what}");
                    }
                    let in_dir = names(dir.0.path());
                    if mode == "swap-across" {
                        // The copy a signal cut short may stay beside the target, as a partial
                        // file under a temporary name. The old target may not.
                        assert!(in_dir.iter().all(|n| n == "s"), "{what}: {in_dir:?}");
                        let there = names(other.0.path());
                        assert!(there.iter().any(|n| n == "t"), "{what}: {there:?}");
                        let content = fs::read(other.0.path().join("t")).expect("the target");
                        assert!(
                            content == b"old" || content == b"new",
                            "{what}: {content:?}"
                        );
                    } else {
                        assert!(
                            in_dir.iter().any(|n| n == "t")
                                && in_dir.iter().all(|n| n == "t" || n == "s"),
                            "{what}: the folder holds {in_dir:?}"
                        );
                    }
                }
            }
        }
    }
}

const SIZE: u64 = 128 << 20;

/// A source with its first and last bytes marked and a mode that is not the default.
fn marked_source(path: &Path) {
    use std::io::{Seek, SeekFrom, Write};

    let mut file = fs::File::create(path).expect("source");
    file.set_len(SIZE).expect("size");
    file.write_all(b"FIRSTFIR").expect("first bytes");
    file.seek(SeekFrom::Start(SIZE - 8)).expect("seek");
    file.write_all(b"LASTLAST").expect("last bytes");
    fs::set_permissions(path, fs::Permissions::from_mode(0o640)).expect("mode");
}

/// Whether `path` is a complete copy of what [`marked_source`] makes.
fn is_marked_copy(path: &Path) -> bool {
    use std::io::{Read, Seek, SeekFrom};

    let meta = fs::metadata(path).expect("the copy");
    let mut file = fs::File::open(path).expect("open the copy");
    let (mut first, mut last) = ([0u8; 8], [0u8; 8]);
    file.read_exact(&mut first).expect("first bytes");
    file.seek(SeekFrom::Start(SIZE - 8)).expect("seek");
    file.read_exact(&mut last).expect("last bytes");
    meta.len() == SIZE
        && meta.mode() & 0o7777 == 0o640
        && &first == b"FIRSTFIR"
        && &last == b"LASTLAST"
}

/// What stands at a target before a move replaces it.
#[derive(Clone, Copy, Debug)]
enum Target {
    Absent,
    File,
    /// A directory that cannot be listed and holds a file, so only removing it shows that.
    UnlistableDirectory,
}

/// When another process saves a file over the source of a move to another file system.
#[derive(Clone, Copy, Debug)]
enum Save {
    Never,
    /// Once the copy has begun and before the move takes the source away.
    BeforeTheSourceIsTaken,
    /// Once the move has set the source aside to look at it.
    AfterTheSourceIsTaken,
}

/// A file that another process saves over the source of a move to another file system, while the
/// move copies it, is not removed. The move says so. A new target keeps the copy. An old target
/// stays as it was, and the copy waits beside it under the name the failure gives. A file saved
/// once the source is set aside is not the move's, so it stays and the move goes on.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: a preloaded library fails or holds Linux's `renameat2` and `statx`"
)]
fn a_move_across_file_systems_leaves_a_file_saved_over_its_source() {
    let program = Program::compile("FilesMoveRaces");
    let dir = ScratchDir(TempDir::new().expect("scratch dir"));
    let other = ScratchDir(on_another_file_system(dir.0.path()));
    let tools = ScratchDir(TempDir::new().expect("scratch dir"));
    let library = fail_calls_library(tools.0.path());
    let signal = tools.0.path().join("signal");
    let signal_name = signal.to_str().expect("UTF-8 signal path");
    let (source, saved) = (other.0.path().join("source"), other.0.path().join("saved"));
    let target = dir.0.path().join("target");
    // Moves a fresh source, with `save` ordered by the preloaded library, and returns what the
    // program printed after `ready` and the inode of the old target.
    let move_it = |exe: &Path, kind: Target, save: Save, what: &str| {
        marked_source(&source);
        for entry in fs::read_dir(dir.0.path()).expect("list the target folder") {
            let path = entry.expect("entry").path();
            if fs::symlink_metadata(&path).expect("entry kind").is_dir() {
                fs::set_permissions(&path, fs::Permissions::from_mode(0o700)).expect("unlock");
                fs::remove_dir_all(&path).expect("remove the old directory");
            } else {
                fs::remove_file(&path).expect("remove the old file");
            }
        }
        match kind {
            Target::Absent => {}
            Target::File => fs::write(&target, "OLD-TARGET").expect("old target"),
            Target::UnlistableDirectory => {
                fs::create_dir(&target).expect("old directory");
                fs::write(target.join("x"), "OLD-X").expect("file inside");
                fs::set_permissions(&target, fs::Permissions::from_mode(0o300)).expect("lock");
            }
        }
        let old_inode = fs::symlink_metadata(&target).ok().map(|m| m.ino());
        let mut args = vec!["across".as_ref(), source.as_os_str(), target.as_os_str()];
        if !matches!(kind, Target::Absent) {
            args.push("REPLACE_EXISTING".as_ref());
        }
        let hold = match save {
            Save::Never => None,
            Save::BeforeTheSourceIsTaken => Some("WAIT_RENAMEAT2_READY"),
            Save::AfterTheSourceIsTaken => Some("WAIT_RENAMEAT2_DONE"),
        };
        let envs: Vec<(&str, &str)> = hold
            .map(|hold| [("WAIT_RENAMEAT2_SOURCE", "source"), (hold, signal_name)])
            .into_iter()
            .flatten()
            .collect();
        let mut program = Supervised::start_ready_with(
            exe,
            &args,
            Duration::from_secs(180),
            &envs,
            hold.map(|_| library.as_path()),
        );
        let its_turn = || match save {
            Save::Never => true,
            Save::BeforeTheSourceIsTaken => fs::read_dir(dir.0.path())
                .expect("list the target folder")
                .any(|e| {
                    e.expect("entry")
                        .metadata()
                        .is_ok_and(|m| m.len() >= 1 << 20)
                }),
            Save::AfterTheSourceIsTaken => !source.exists(),
        };
        let started = std::time::Instant::now();
        while !its_turn() {
            assert!(
                !program.has_exited(),
                "{what}: the move ended before the save"
            );
            assert!(
                started.elapsed() < Duration::from_secs(60),
                "{what}: the move did not come as far as the save"
            );
            std::thread::sleep(Duration::from_micros(200));
        }
        if hold.is_some() {
            fs::write(&saved, "SAVED").expect("write the saved file");
            fs::rename(&saved, &source).expect("save over the source");
            fs::write(&signal, "saved").expect("signal that the file is saved");
        }
        let said = program.rest();
        let (status, overdue) = program.finish();
        assert!(status.success() && !overdue, "{what}");
        if hold.is_some() {
            fs::remove_file(&signal).expect("remove the signal");
        }
        (said, old_inode)
    };
    let in_order = |first: &str, second: &Path| {
        let second = second.file_name().expect("a name").to_string_lossy();
        let mut both = vec![first.to_owned(), second.into_owned()];
        both.sort();
        both
    };
    // The old directory, at `path`, is the one the move found, with its mode and its contents.
    let is_old_directory = |path: &Path, old_inode: Option<u64>, what: &str| {
        let now = fs::symlink_metadata(path).expect("old directory");
        assert_eq!(Some(now.ino()), old_inode, "{what}");
        assert_eq!(now.mode() & 0o7777, 0o300, "{what}");
        assert_eq!(
            fs::read_to_string(path.join("x")).expect("old contents"),
            "OLD-X",
            "{what}"
        );
        fs::set_permissions(path, fs::Permissions::from_mode(0o700)).expect("unlock");
        assert_eq!(names(path), ["x"], "{what}");
    };
    let saved_file_stays = |what: &str| {
        assert_eq!(
            fs::read_to_string(&source).expect("the saved file stays"),
            "SAVED",
            "{what}"
        );
    };
    for (label, exe) in &program.executables {
        for kind in [Target::Absent, Target::File, Target::UnlistableDirectory] {
            let what = format!("{label}, {kind:?}, no save");
            if !matches!(kind, Target::UnlistableDirectory) {
                assert_eq!(
                    move_it(exe, kind, Save::Never, &what).0,
                    ["moved"],
                    "{what}"
                );
                assert!(
                    names(other.0.path()).is_empty(),
                    "{what}: the source stays after a plain move"
                );
                assert!(is_marked_copy(&target), "{what}");
            }

            let what = format!("{label}, {kind:?}, saved before the source is taken");
            let (said, old_inode) = move_it(exe, kind, Save::BeforeTheSourceIsTaken, &what);
            saved_file_stays(&what);
            assert_eq!(names(other.0.path()), ["source"], "{what}");
            let [threw] = said.as_slice() else {
                panic!("{what}: printed {said:?}")
            };
            let reason = threw.strip_prefix("threw ").expect("a reason");
            if matches!(kind, Target::Absent) {
                assert_eq!(
                    reason,
                    "was replaced during the move, so it was left in place; the copy is at the target",
                    "{what}"
                );
                assert_eq!(names(dir.0.path()), ["target"], "{what}");
                assert!(is_marked_copy(&target), "{what}");
            } else {
                let prefix = "was replaced during the move, so it was left in place; the old target is back and a complete copy is at ";
                let kept = PathBuf::from(
                    reason
                        .strip_prefix(prefix)
                        .unwrap_or_else(|| panic!("{what}: {reason}")),
                );
                assert_eq!(kept.parent(), Some(dir.0.path()), "{what}");
                assert_eq!(names(dir.0.path()), in_order("target", &kept), "{what}");
                assert!(is_marked_copy(&kept), "{what}");
                if matches!(kind, Target::File) {
                    let now = fs::symlink_metadata(&target).expect("old target").ino();
                    assert_eq!(Some(now), old_inode, "{what}");
                    assert_eq!(
                        fs::read_to_string(&target).expect("old contents"),
                        "OLD-TARGET",
                        "{what}"
                    );
                } else {
                    is_old_directory(&target, old_inode, &what);
                }
            }

            let what = format!("{label}, {kind:?}, saved after the source is taken");
            let (said, old_inode) = move_it(exe, kind, Save::AfterTheSourceIsTaken, &what);
            saved_file_stays(&what);
            assert!(is_marked_copy(&target), "{what}");
            if !matches!(kind, Target::UnlistableDirectory) {
                assert_eq!(said, ["moved"], "{what}");
                assert_eq!(names(other.0.path()), ["source"], "{what}");
                assert_eq!(names(dir.0.path()), ["target"], "{what}");
                continue;
            }
            // The old directory cannot be removed, and the source cannot go back to its name.
            assert_eq!(said.len(), 5, "{what}: {said:?}");
            assert_eq!(said[0], "threw null", "{what}");
            let set_aside = |original: &Path| {
                let at = said[1..]
                    .chunks(2)
                    .find(|pair| {
                        pair[1]
                            .strip_prefix("suppressed-other ")
                            .expect("other tag")
                            == original.to_str().expect("UTF-8 path")
                    })
                    .unwrap_or_else(|| panic!("{what}: {original:?} aside is not in {said:?}"));
                PathBuf::from(at[0].strip_prefix("suppressed-file ").expect("file tag"))
            };
            let (source_aside, target_aside) = (set_aside(&source), set_aside(&target));
            assert_ne!(source_aside, target_aside, "{what}");
            assert_eq!(source_aside.parent(), source.parent(), "{what}");
            assert_eq!(target_aside.parent(), target.parent(), "{what}");
            assert_eq!(
                names(other.0.path()),
                in_order("source", &source_aside),
                "{what}"
            );
            assert_eq!(
                names(dir.0.path()),
                in_order("target", &target_aside),
                "{what}"
            );
            assert!(is_marked_copy(&source_aside), "{what}");
            is_old_directory(&target_aside, old_inode, &what);
            fs::remove_file(&source_aside).expect("remove the validated source aside");
        }
    }
}

/// A source whose path is a few bytes under the system's limit moves to another file system as
/// it would without the rename that checks it, which needs no longer path than a name.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: a second file system and a path near Linux's 4096-byte limit"
)]
fn a_move_of_a_source_near_the_path_limit_still_moves() {
    let program = Program::compile("FilesMoveRaces");
    let dir = ScratchDir(TempDir::new().expect("scratch dir"));
    let other = ScratchDir(on_another_file_system(dir.0.path()));
    let mut long = other.0.path().to_path_buf();
    while long.as_os_str().len() + 201 < 4080 {
        long.push("d".repeat(200));
    }
    let room = 4088 - long.as_os_str().len() - 1;
    long.push("e".repeat(room));
    long.push("f");
    assert!(long.as_os_str().len() >= 4088, "{}", long.as_os_str().len());
    fs::create_dir_all(long.parent().expect("a parent")).expect("deep folders");
    let target = dir.0.path().join("target");
    for (label, exe) in &program.executables {
        for replace in [false, true] {
            let what = format!("{label}, replace {replace}");
            fs::write(&long, "LONG").expect("source");
            let _ = fs::remove_file(&target);
            let mut args = vec!["across".as_ref(), long.as_os_str(), target.as_os_str()];
            if replace {
                fs::write(&target, "old").expect("old target");
                args.push("REPLACE_EXISTING".as_ref());
            }
            let mut program = Supervised::start_ready(exe, &args, PROGRAM_DEADLINE);
            assert_eq!(program.rest(), ["moved"], "{what}");
            let (status, overdue) = program.finish();
            assert!(status.success() && !overdue, "{what}");
            assert_eq!(
                fs::read_to_string(&target).expect("target"),
                "LONG",
                "{what}"
            );
            assert!(!long.exists(), "{what}");
            assert_eq!(names(dir.0.path()), ["target"], "{what}");
        }
    }
}

/// What another process does to the source of a move to another file system while it copies.
#[derive(Clone, Copy, Debug)]
enum Meanwhile {
    /// Removes it, so the source name holds nothing.
    Removes,
    /// Saves a file over it and makes its folder read-only, so the move cannot set that file
    /// aside to look at it.
    SavesAndLocks,
}

/// Runs `across` on a fresh marked source while `meanwhile` happens once the copy has begun.
/// Returns what the program printed after `ready`, or None when the copy finished first.
fn move_while(
    exe: &Path,
    source: &Path,
    target_dir: &Path,
    old_target: bool,
    meanwhile: Meanwhile,
    failing: Option<(&Path, &[(&str, &str)])>,
) -> Option<Vec<String>> {
    marked_source(source);
    let ready = failing.and_then(|(_, envs)| {
        envs.iter()
            .find(|(name, _)| *name == "WAIT_RENAMEAT2_READY")
            .map(|(_, path)| Path::new(path))
    });
    if let Some(ready) = ready
        && ready.exists()
    {
        fs::remove_file(ready).expect("remove the earlier signal");
    }
    let target = target_dir.join("target");
    for entry in fs::read_dir(target_dir).expect("list the target folder") {
        fs::remove_file(entry.expect("entry").path()).expect("remove the earlier file");
    }
    if old_target {
        fs::write(&target, "OLD-TARGET").expect("old target");
    }
    let mut args = vec!["across".as_ref(), source.as_os_str(), target.as_os_str()];
    if old_target {
        args.push("REPLACE_EXISTING".as_ref());
    }
    let (library, envs) = failing.map_or((None, &[][..]), |(library, envs)| (Some(library), envs));
    let mut program =
        Supervised::start_ready_with(exe, &args, Duration::from_secs(180), envs, library);
    let started = std::time::Instant::now();
    let mut acted = false;
    loop {
        let copying = fs::read_dir(target_dir)
            .expect("list the target folder")
            .any(|e| {
                e.expect("entry")
                    .metadata()
                    .is_ok_and(|m| m.len() >= 1 << 20)
            });
        if copying {
            let folder = source.parent().expect("a folder");
            match meanwhile {
                Meanwhile::Removes => acted = fs::remove_file(source).is_ok(),
                Meanwhile::SavesAndLocks => {
                    let saved = folder.join("saved");
                    fs::write(&saved, "SAVED").expect("write the saved file");
                    fs::rename(&saved, source).expect("save over the source");
                    fs::set_permissions(folder, fs::Permissions::from_mode(0o555))
                        .expect("lock the folder");
                    acted = true;
                }
            }
            if let Some(ready) = ready {
                fs::write(ready, "ready").expect("signal that the source changed");
            }
            break;
        }
        if program.has_exited() {
            break;
        }
        assert!(started.elapsed() < Duration::from_secs(60), "no copy began");
        std::thread::sleep(Duration::from_micros(200));
    }
    let said = program.rest();
    let (status, overdue) = program.finish();
    assert!(status.success() && !overdue);
    if let Some(ready) = ready
        && ready.exists()
    {
        fs::remove_file(ready).expect("remove the signal");
    }
    if let Meanwhile::SavesAndLocks = meanwhile {
        let folder = source.parent().expect("a folder");
        fs::set_permissions(folder, fs::Permissions::from_mode(0o700)).expect("unlock the folder");
    }
    (acted && said != ["moved"]).then_some(said)
}

/// A move whose source name holds nothing when it fails keeps the complete copy, and says where.
/// The target name holds the complete copy for a new target, and the old target for an existing
/// one, with the copy beside it. A move whose source name holds another file that it cannot set
/// aside leaves that file and removes its copy.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: a preloaded library fails or holds Linux's `renameat2` and `statx`"
)]
fn a_move_whose_source_vanishes_keeps_its_copy() {
    let program = Program::compile("FilesMoveRaces");
    let dir = ScratchDir(TempDir::new().expect("scratch dir"));
    let other = ScratchDir(on_another_file_system(dir.0.path()));
    let tools = ScratchDir(TempDir::new().expect("scratch dir"));
    let library = fail_calls_library(tools.0.path());
    let source = other.0.path().join("source");
    let target = dir.0.path().join("target");
    let ready = tools.0.path().join("ready");
    let ready_name = ready.to_str().expect("UTF-8 signal path");
    for (label, exe) in &program.executables {
        for old_target in [false, true] {
            let what = format!("{label}, old target {old_target}");

            // Removed meanwhile.
            let said = move_while(
                exe,
                &source,
                dir.0.path(),
                old_target,
                Meanwhile::Removes,
                Some((
                    &library,
                    &[
                        ("WAIT_RENAMEAT2_SOURCE", "source"),
                        ("WAIT_RENAMEAT2_READY", ready_name),
                    ],
                )),
            )
            .unwrap_or_else(|| panic!("{what}: the source was not removed during the move"));
            let [threw] = said.as_slice() else {
                panic!("{what}: printed {said:?}")
            };
            let marker = if old_target {
                "was removed during the move; the old target is back and a complete copy is at "
            } else {
                "; nothing could be read at the source name, so the complete copy was kept at "
            };
            let (reason, kept) = threw
                .strip_prefix("threw ")
                .and_then(|r| r.split_once(marker))
                .unwrap_or_else(|| panic!("{what}: {threw}"));
            assert!(old_target || !reason.is_empty(), "{what}");
            let kept = PathBuf::from(kept);
            assert!(
                names(other.0.path()).is_empty(),
                "{what}: the source stays gone"
            );
            assert!(is_marked_copy(&kept), "{what}: {kept:?}");
            if old_target {
                assert_eq!(kept.parent(), Some(dir.0.path()), "{what}");
                assert_ne!(kept, target, "{what}");
                assert_eq!(
                    fs::read_to_string(&target).expect("old target"),
                    "OLD-TARGET",
                    "{what}"
                );
                let mut expected = vec![
                    "target".to_owned(),
                    kept.file_name()
                        .expect("a name")
                        .to_string_lossy()
                        .into_owned(),
                ];
                expected.sort();
                assert_eq!(names(dir.0.path()), expected, "{what}");
            } else {
                assert_eq!(kept, target, "{what}");
                assert_eq!(names(dir.0.path()), ["target"], "{what}");
            }

            // Saved over and locked meanwhile.
            let said = move_while(
                exe,
                &source,
                dir.0.path(),
                old_target,
                Meanwhile::SavesAndLocks,
                Some((
                    &library,
                    &[
                        ("WAIT_RENAMEAT2_SOURCE", "source"),
                        ("WAIT_RENAMEAT2_READY", ready_name),
                    ],
                )),
            )
            .unwrap_or_else(|| panic!("{what}: the save did not land during the move"));
            assert_eq!(said.len(), 1, "{what}: {said:?}");
            assert!(said[0].starts_with("threw "), "{what}: {said:?}");
            assert_eq!(names(other.0.path()), ["source"], "{what}");
            assert_eq!(
                fs::read_to_string(&source).expect("saved file"),
                "SAVED",
                "{what}"
            );
            if old_target {
                assert_eq!(names(dir.0.path()), ["target"], "{what}");
                assert_eq!(
                    fs::read_to_string(&target).expect("old target"),
                    "OLD-TARGET",
                    "{what}"
                );
            } else {
                assert!(names(dir.0.path()).is_empty(), "{what}");
            }
        }
    }
}

/// Builds the library that fails chosen calls (`fail_calls.c`) in `dir`.
fn fail_calls_library(dir: &Path) -> PathBuf {
    let library = dir.join("fail_calls.so");
    let source = Path::new(env!("CARGO_MANIFEST_DIR")).join("tests/file_trees/fail_calls.c");
    let built = Command::new("cc")
        .args(["-shared", "-fPIC", "-O1", "-o"])
        .arg(&library)
        .arg(source)
        .arg("-ldl")
        .status()
        .expect("run cc");
    assert!(built.success(), "cc builds fail_calls.c");
    library
}

/// The text after `marker` in `reason`, up to `until` or its end.
fn between<'a>(reason: &'a str, marker: &str, until: &str) -> &'a str {
    let rest = reason
        .split_once(marker)
        .unwrap_or_else(|| panic!("{reason:?} lacks {marker:?}"))
        .1;
    rest.split_once(until).map_or(rest, |(head, _)| head)
}

/// A source that vanished has no location, so a failed undo names none for it. The old target and
/// the copy are named where they are. The old target is at its temporary name, and the copy is at
/// the target when withdrawing it failed and under its own temporary name when restoring the old
/// target failed.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: a preloaded library fails or holds Linux's `renameat2` and `statx`"
)]
fn a_move_names_no_source_when_it_vanished_and_an_undo_fails() {
    let program = Program::compile("FilesMoveRaces");
    let dir = ScratchDir(TempDir::new().expect("scratch dir"));
    let other = ScratchDir(on_another_file_system(dir.0.path()));
    let tools = ScratchDir(TempDir::new().expect("scratch dir"));
    let library = fail_calls_library(tools.0.path());
    let source = other.0.path().join("source");
    let target = dir.0.path().join("target");
    let source_name = source.to_str().expect("UTF-8 source path");
    let ready = tools.0.path().join("ready");
    let ready_name = ready.to_str().expect("UTF-8 signal path");
    for (label, exe) in &program.executables {
        // The fourth call withdraws the copy, and the fifth puts the old target back.
        for (failing, copy_at_target) in [("4", true), ("5", false)] {
            let what = format!("{label}, renameat2 {failing} fails");
            let said = move_while(
                exe,
                &source,
                dir.0.path(),
                true,
                Meanwhile::Removes,
                Some((
                    &library,
                    &[
                        ("FAIL_RENAMEAT2", failing),
                        ("WAIT_RENAMEAT2_MISSING", source_name),
                        ("WAIT_RENAMEAT2_SOURCE", "source"),
                        ("WAIT_RENAMEAT2_READY", ready_name),
                    ],
                )),
            )
            .unwrap_or_else(|| panic!("{what}: the source was not removed during the move"));
            let [threw] = said.as_slice() else {
                panic!("{what}: printed {said:?}")
            };
            let reason = threw.strip_prefix("threw ").expect("a reason");
            assert!(
                reason.starts_with("was removed during the move; "),
                "{what}: {reason}"
            );
            assert!(
                !reason.contains("what was at the source"),
                "{what}: {reason}"
            );
            let old = PathBuf::from(between(
                reason,
                "the old target is at ",
                " and a complete copy",
            ));
            let copy = PathBuf::from(between(reason, " and a complete copy is at ", "\n"));
            assert_eq!(
                fs::read_to_string(&old).expect("the old target is there"),
                "OLD-TARGET",
                "{what}"
            );
            assert_ne!(old, target, "{what}");
            assert!(is_marked_copy(&copy), "{what}: {copy:?}");
            assert_eq!(copy == target, copy_at_target, "{what}: {copy:?}");
            assert!(names(other.0.path()).is_empty(), "{what}");
            let mut expected = vec![
                old.file_name()
                    .expect("old target name")
                    .to_string_lossy()
                    .into_owned(),
                copy.file_name()
                    .expect("copy name")
                    .to_string_lossy()
                    .into_owned(),
            ];
            expected.sort();
            assert_eq!(names(dir.0.path()), expected, "{what}");
        }
    }
}

/// When setting the old target aside fails before the copy has moved, the copy is named at the
/// temporary name it still has, and the target is the old target.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: a preloaded library fails or holds Linux's `renameat2` and `statx`"
)]
fn a_move_names_the_copy_where_it_is_when_the_old_target_cannot_be_set_aside() {
    let program = Program::compile("FilesMoveRaces");
    let dir = ScratchDir(TempDir::new().expect("scratch dir"));
    let other = ScratchDir(on_another_file_system(dir.0.path()));
    let tools = ScratchDir(TempDir::new().expect("scratch dir"));
    let library = fail_calls_library(tools.0.path());
    let source = other.0.path().join("source");
    let target = dir.0.path().join("target");
    let source_name = source.to_str().expect("UTF-8 source path");
    for (label, exe) in &program.executables {
        let said = move_while(
            exe,
            &source,
            dir.0.path(),
            true,
            Meanwhile::Removes,
            // Keep the injected rename waiting until the source has been removed.
            Some((
                &library,
                &[
                    ("FAIL_RENAMEAT2", "1"),
                    ("WAIT_RENAMEAT2_MISSING", source_name),
                    ("FAIL_STATX", "6"),
                ],
            )),
        )
        .unwrap_or_else(|| panic!("{label}: the source was not removed during the move"));
        let [threw] = said.as_slice() else {
            panic!("{label}: printed {said:?}")
        };
        let kept = PathBuf::from(between(threw, "so the complete copy was kept at ", "\n"));
        assert_ne!(kept, target, "{label}: {threw}");
        assert!(is_marked_copy(&kept), "{label}: {kept:?}");
        assert!(names(other.0.path()).is_empty(), "{label}");
        let mut expected = vec![
            "target".to_owned(),
            kept.file_name()
                .expect("copy name")
                .to_string_lossy()
                .into_owned(),
        ];
        expected.sort();
        assert_eq!(names(dir.0.path()), expected, "{label}");
        assert_eq!(
            fs::read_to_string(&target).expect("the old target"),
            "OLD-TARGET",
            "{label}"
        );
    }
}

/// A move to another volume keeps a file's resource fork, also when nobody may write the file, or
/// fails and leaves the source and the target as they were (decision 0168). The JVM deletes the
/// source of a fork that does not fit, so there is no comparison with it. The volumes are smaller
/// than the large fork, and only macOS can make them.
#[test]
fn a_move_to_a_small_volume_keeps_the_resource_fork_or_the_source() {
    let mut program = None;
    let small: Vec<u8> = (0..300_u32).map(|i| (i % 251) as u8).collect();
    let large = small.repeat(30_000);
    for file_system in ["HFS+", "ExFAT"] {
        let Some(volume) = platform::Volume::small(file_system) else {
            return;
        };
        let program = program.get_or_insert_with(|| Program::compile("MoveToVolume"));
        let sources = TempDir::new().expect("scratch dir");
        // The system keeps folders of its own at the top of a volume.
        let folder = volume.path().join("folder");
        fs::create_dir(&folder).expect("a folder on the volume");
        let (source, target) = (sources.path().join("source"), folder.join("target"));
        for (label, exe) in &program.executables {
            for (fork, mode, replaces) in [
                (&small, 0o644, false),
                (&small, 0o444, false),
                (&small, 0o644, true),
                (&large, 0o644, false),
                (&large, 0o444, true),
            ] {
                let what = format!(
                    "{label}, {file_system}, a fork of {} bytes, mode {mode:o}, replacing {replaces}",
                    fork.len()
                );
                fs::write(&source, "new").expect("the source");
                fs::write(source.join("..namedfork/rsrc"), fork).expect("its fork");
                fs::set_permissions(&source, fs::Permissions::from_mode(mode)).expect("its mode");
                if replaces {
                    fs::write(&target, "old").expect("the old target");
                }
                let before = names(&folder);
                let mut command = Command::new(exe);
                command.args([&source, &target]);
                command.args(replaces.then_some("replace"));
                let output = command.test_output(&what);
                let said = String::from_utf8_lossy(&output.stdout);
                if fork.len() == small.len() {
                    assert_eq!(said, "moved\n", "{what}: {output:?}");
                    assert!(!source.exists(), "{what}: the source is still there");
                    assert_eq!(fs::read(&target).expect("the target"), b"new", "{what}");
                    assert!(volume.resource_fork(&target) == *fork, "{what}: the fork");
                    fs::remove_file(&target).expect("the target goes");
                } else {
                    assert_eq!(said, "failed\n", "{what}: {output:?}");
                    assert_eq!(fs::read(&source).expect("the source"), b"new", "{what}");
                    assert!(volume.resource_fork(&source) == *fork, "{what}: the fork");
                    assert_eq!(names(&folder), before, "{what}");
                    if replaces {
                        assert_eq!(fs::read(&target).expect("the target"), b"old", "{what}");
                        fs::remove_file(&target).expect("the target goes");
                    }
                    fs::remove_file(&source).expect("the source goes");
                }
                assert!(names(&folder).is_empty(), "{what}: {:?}", names(&folder));
            }
        }
    }
}

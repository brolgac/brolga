//! A cache of successful `javac` runs, so the test binaries and the suites that run them at the
//! same time do not compile one fixture again and again.
//!
//! The key covers everything javac reads: the JDK (its `release` file and the size and time of
//! its module image), the environment variables javac honours, and every argument. An argument
//! that names an existing file or folder, alone or in a class path list, counts by its contents,
//! and a file also by its base name, which javac records; where it lives does not count, so runs
//! in different temporary folders share entries. The output folder's contents before the run are
//! part of the key too, since a staged compile reads earlier stages from it. A changed source,
//! class path or JDK therefore gives a new key, and an empty cache, as on a clean tree, runs
//! javac itself.
//!
//! An entry holds the files the run created or changed in the output folder and the run's
//! stdout and stderr. Failed runs are not stored. `BROLGAC_TEST_JAVAC_CACHE=off` runs javac every
//! time.

use std::ffi::{OsStr, OsString};
use std::fs;
use std::os::unix::ffi::OsStrExt;
use std::os::unix::process::ExitStatusExt;
use std::path::{Path, PathBuf};
use std::process::{Command, ExitStatus, Output};
use std::sync::OnceLock;

use sha2::{Digest, Sha256};

use brolgac::stdlib::JAVAC_ENV;

/// Runs the javac command `cmd`, from the cache when the same run has succeeded before.
pub fn output(cmd: &mut Command, cache_root: &Path) -> Output {
    if std::env::var_os("BROLGAC_TEST_JAVAC_CACHE").is_some_and(|v| v == "off") {
        return cmd.output().expect("failed to invoke javac");
    }
    let (cwd, args) = cwd_and_args(cmd);
    let out_dir = args
        .iter()
        .position(|a| a == "-d")
        .map(|i| cwd.join(&args[i + 1]))
        .expect("a cached javac run names its output folder with -d");
    let before = snapshot(&out_dir);
    let key = run_key(cmd, &cwd, &args);
    let entry = cache_root.join(&key);

    if let Some(output) = replay(&entry, &out_dir) {
        return output;
    }
    let output = cmd.output().expect("failed to invoke javac");
    if output.status.success() {
        store(cache_root, &entry, &out_dir, &before, &output);
    }
    output
}

/// The key [`output`] files the javac command `cmd` under, as it would be run now.
pub fn key(cmd: &Command) -> String {
    let (cwd, args) = cwd_and_args(cmd);
    run_key(cmd, &cwd, &args)
}

fn cwd_and_args(cmd: &Command) -> (PathBuf, Vec<OsString>) {
    let cwd = cmd
        .get_current_dir()
        .map(Path::to_owned)
        .unwrap_or_else(|| std::env::current_dir().expect("working directory"));
    (cwd, cmd.get_args().map(OsStr::to_owned).collect())
}

fn run_key(cmd: &Command, cwd: &Path, args: &[OsString]) -> String {
    let mut h = Sha256::new();
    let mut field = |label: &str, bytes: &[u8]| {
        h.update(label.as_bytes());
        h.update((bytes.len() as u64).to_le_bytes());
        h.update(bytes);
    };
    field("jdk", jdk_identity().as_bytes());
    field("program", cmd.get_program().as_bytes());
    for name in JAVAC_ENV {
        let set = cmd
            .get_envs()
            .find(|(k, _)| *k == name)
            .map(|(_, v)| v.map(OsStr::to_owned));
        let value = set.unwrap_or_else(|| std::env::var_os(name));
        field(
            name,
            value
                .as_deref()
                .map_or(b"<unset>".as_slice(), OsStr::as_bytes),
        );
    }
    for arg in args {
        if let Some(argfile) = arg.as_bytes().strip_prefix(b"@") {
            let listed = fs::read_to_string(cwd.join(OsStr::from_bytes(argfile)))
                .expect("javac argument file");
            field("argfile", b"");
            for line in listed.lines() {
                path_field(
                    &mut field,
                    &cwd.join(line.trim().trim_matches('"')),
                    line.as_bytes(),
                );
            }
            continue;
        }
        // `--patch-module` takes `MODULE=PATHS`.
        let paths = match arg.as_bytes().strip_prefix(b"java.base=") {
            Some(patch) => {
                field("patch", b"java.base");
                OsStr::from_bytes(patch)
            }
            None => arg.as_os_str(),
        };
        let parts: Vec<PathBuf> = std::env::split_paths(paths).map(|p| cwd.join(p)).collect();
        if parts.iter().any(|p| p.exists()) {
            field("paths", b"");
            for (part, raw) in parts.iter().zip(std::env::split_paths(paths)) {
                path_field(&mut field, part, raw.as_os_str().as_bytes());
            }
        } else {
            field("arg", arg.as_bytes());
        }
    }
    hex(&h.finalize())
}

/// Keys an existing file by its base name and bytes and a folder by its files; anything else
/// by its text.
fn path_field(field: &mut impl FnMut(&str, &[u8]), path: &Path, raw: &[u8]) {
    if path.is_dir() {
        field("dir", &tree_hash(path));
    } else if path.is_file() {
        let name = path.file_name().expect("a file has a name");
        field("file", name.as_bytes());
        field("bytes", &tree_hash(path));
    } else {
        field("text", raw);
    }
}

/// The JDK the `javac` on `PATH` runs, which may be a launcher shim: its home as javac's own
/// JVM reports it, its `release` file, and its module image's size and time.
fn jdk_identity() -> &'static str {
    static ID: OnceLock<String> = OnceLock::new();
    ID.get_or_init(|| {
        let settings = Command::new("javac")
            .args([
                "-J-XX:-UsePerfData",
                "-J-XshowSettings:properties",
                "-version",
            ])
            .output()
            .expect("failed to invoke javac");
        let text = String::from_utf8_lossy(&settings.stderr).into_owned()
            + &String::from_utf8_lossy(&settings.stdout);
        let home = text
            .lines()
            .find_map(|l| l.trim().strip_prefix("java.home = "))
            .expect("javac reports java.home");
        let home = Path::new(home);
        let release = fs::read_to_string(home.join("release")).expect("<jdk>/release");
        let modules = fs::metadata(home.join("lib/modules")).expect("<jdk>/lib/modules");
        let mtime = modules.modified().expect("module image time");
        format!("{text}\n{release}\n{}\n{mtime:?}", modules.len())
    })
}

/// A hash of a file's bytes, or of a folder's files with their relative names.
fn tree_hash(path: &Path) -> Vec<u8> {
    let mut h = Sha256::new();
    if path.is_dir() {
        for (rel, bytes) in snapshot(path) {
            h.update(rel.as_os_str().as_bytes());
            h.update([0]);
            h.update((bytes.len() as u64).to_le_bytes());
            h.update(&bytes);
        }
    } else {
        h.update(fs::read(path).expect("javac input"));
    }
    h.finalize().to_vec()
}

/// Every file under `dir` with its path relative to `dir`, sorted.
fn snapshot(dir: &Path) -> Vec<(PathBuf, Vec<u8>)> {
    fn walk(base: &Path, dir: &Path, out: &mut Vec<(PathBuf, Vec<u8>)>) {
        let Ok(entries) = fs::read_dir(dir) else {
            return;
        };
        for entry in entries {
            let path = entry.expect("dir entry").path();
            if path.is_dir() {
                walk(base, &path, out);
            } else {
                let rel = path.strip_prefix(base).expect("under base").to_owned();
                out.push((rel, fs::read(&path).expect("read file")));
            }
        }
    }
    let mut files = Vec::new();
    walk(dir, dir, &mut files);
    files.sort();
    files
}

fn replay(entry: &Path, out_dir: &Path) -> Option<Output> {
    let stdout = fs::read(entry.join("stdout")).ok()?;
    let stderr = fs::read(entry.join("stderr")).expect("cache entry stderr");
    for (rel, bytes) in snapshot(&entry.join("files")) {
        let dest = out_dir.join(rel);
        fs::create_dir_all(dest.parent().expect("file has a parent")).expect("output folder");
        fs::write(dest, bytes).expect("write cached class file");
    }
    Some(Output {
        status: ExitStatus::from_raw(0),
        stdout,
        stderr,
    })
}

/// Records the run in a staging folder and renames it into place, so a reader sees a whole entry
/// or none. When another process stored the same key first, its entry is kept.
fn store(
    cache_root: &Path,
    entry: &Path,
    out_dir: &Path,
    before: &[(PathBuf, Vec<u8>)],
    output: &Output,
) {
    fs::create_dir_all(cache_root).expect("javac cache folder");
    let staging = tempfile::Builder::new()
        .prefix(".staging-")
        .tempdir_in(cache_root)
        .expect("javac cache staging folder");
    for (rel, bytes) in snapshot(out_dir) {
        let unchanged = before
            .binary_search_by(|(r, _)| r.cmp(&rel))
            .is_ok_and(|i| before[i].1 == bytes);
        if !unchanged {
            let dest = staging.path().join("files").join(&rel);
            fs::create_dir_all(dest.parent().expect("file has a parent")).expect("entry folder");
            fs::write(dest, bytes).expect("write cache entry");
        }
    }
    fs::write(staging.path().join("stderr"), &output.stderr).expect("write cache entry");
    // `stdout` is written last: `replay` treats an entry with it as complete.
    fs::write(staging.path().join("stdout"), &output.stdout).expect("write cache entry");
    let staged = staging.keep();
    if fs::rename(&staged, entry).is_err() {
        fs::remove_dir_all(&staged).expect("remove unused staging folder");
    }
}

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

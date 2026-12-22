//! macOS. There is no anonymous file that Apple's linker is known to read, so the object file is
//! a file in a private folder under the temporary folder. A [`Sweeper`] removes it when this
//! process ends without doing so.
//!
//! There is no `O_PATH` and no `/proc` either, so a device is opened when it is written, and the
//! copy beside the output is written by this process through the descriptor that created it.

use std::{
    fs::{self, File, OpenOptions, Permissions},
    io,
    os::unix::{
        fs::{OpenOptionsExt, PermissionsExt},
        process::CommandExt,
    },
    path::{Path, PathBuf},
    process::{Child, Command, Stdio},
};

use super::{Host, ObjectFile};
use crate::{CompilerError, output::Staging};

pub(crate) struct MacOs;

impl Host for MacOs {
    type ObjectFile = PrivateFile;
    type Device = PathBuf;

    fn object_file() -> Result<PrivateFile, CompilerError> {
        PrivateFile::new()
    }

    fn device(output: &Path) -> Option<PathBuf> {
        let is_device = fs::metadata(output).is_ok_and(|m| !m.is_file() && !m.is_dir());
        is_device.then(|| output.to_owned())
    }

    fn write_device(output: PathBuf, linked: &Path) -> io::Result<()> {
        // Opening truncates nothing, so a file that has taken the path since loses nothing.
        let mut device = OpenOptions::new().write(true).open(&output)?;
        let found = device.metadata()?;
        if found.is_file() || found.is_dir() {
            return Err(io::Error::other(format!(
                "something else replaced {} while brolgac was writing it",
                output.display()
            )));
        }
        io::copy(&mut File::open(linked)?, &mut device)?;
        Ok(())
    }

    fn create(path: &Path) -> io::Result<File> {
        OpenOptions::new()
            .write(true)
            .create_new(true)
            .mode(0o777)
            .open(path)
    }

    fn fill(mut file: &File, linked: &Path) -> io::Result<()> {
        io::copy(&mut File::open(linked)?, &mut file)?;
        Ok(())
    }
}

pub(crate) struct PrivateFile {
    /// Dropped before the folder, so that it never acts on a folder this process has removed.
    _sweeper: Sweeper,
    path: PathBuf,
    _folder: Staging,
}

impl PrivateFile {
    fn new() -> Result<Self, CompilerError> {
        let folder = Staging::new()?;
        let path = folder.object();
        let sweeper = Sweeper::watch(&path).map_err(|e| {
            CompilerError::Linker(format!(
                "cannot run `/bin/sh`, which removes the object file if brolgac is stopped: {e}"
            ))
        })?;
        create_private(&path).map_err(|e| {
            CompilerError::Linker(format!(
                "cannot make a temporary file for the object file: {e}"
            ))
        })?;
        Ok(Self {
            _sweeper: sweeper,
            path,
            _folder: folder,
        })
    }
}

/// Creates the file `path`, which only its owner can read and write, whatever the umask.
fn create_private(path: &Path) -> io::Result<()> {
    let owner = Permissions::from_mode(0o600);
    OpenOptions::new()
        .write(true)
        .create_new(true)
        .mode(0o600)
        .open(path)?
        .set_permissions(owner)
}

impl ObjectFile for PrivateFile {
    fn path(&self) -> &Path {
        &self.path
    }

    fn explain(&self, error: CompilerError) -> CompilerError {
        let path = self.path.display().to_string();
        match error {
            CompilerError::Linker(output) if output.contains(&path) => {
                CompilerError::Linker(format!(
                    "{path} in the linker's output is the object file brolgac made from your \
                     program, in a temporary folder that is removed when the build ends.\n{output}"
                ))
            }
            other => other,
        }
    }
}

/// A shell that removes the object file and its folder once its standard input closes. The
/// kernel closes it however this process ends, `SIGKILL` included, so this needs no signal
/// handler. The shell has a process group of its own, which a terminal's Ctrl-C does not reach.
struct Sweeper(Child);

impl Sweeper {
    fn watch(object: &Path) -> io::Result<Self> {
        let folder = object.parent().expect("an object file is in a folder");
        // It removes these two names and nothing else.
        const SWEEP: &str = r#"read -r _; /bin/rm -f -- "$1"; /bin/rmdir -- "$2""#;
        Command::new("/bin/sh")
            .args(["-c", SWEEP, "sh"])
            .args([object, folder])
            .stdin(Stdio::piped())
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .process_group(0)
            .spawn()
            .map(Self)
    }
}

impl Drop for Sweeper {
    fn drop(&mut self) {
        // The folder's owner removes it. Killing the shell first keeps the two from racing, and
        // fails only when it has already ended.
        let _ = self.0.kill();
        let _ = self.0.wait();
    }
}

#[cfg(test)]
mod tests {
    use std::{
        os::unix::process::ExitStatusExt,
        time::{Duration, Instant},
    };

    use super::*;

    /// Where [`an_owner_of_an_object_file`] writes the path of its object file.
    const REPORT: &str = "BROLGAC_TEST_OBJECT_REPORT";

    fn mode(path: &Path) -> u32 {
        fs::metadata(path).expect("metadata").permissions().mode() & 0o777
    }

    #[test]
    fn the_object_file_is_private_and_removed_with_its_owner() {
        let object = PrivateFile::new().expect("an object file");
        let path = object.path().to_owned();
        let folder = path.parent().expect("a folder").to_owned();
        assert_eq!(mode(&folder), 0o700);
        assert_eq!(mode(&path), 0o600);
        fs::write(&path, b"bytes").expect("write by path");
        assert_eq!(mode(&path), 0o600);
        drop(object);
        assert!(!folder.exists(), "{}", folder.display());
    }

    /// Not a test of its own. The test below runs it in another process and stops that process.
    #[test]
    fn an_owner_of_an_object_file() {
        let Some(report) = std::env::var_os(REPORT).map(PathBuf::from) else {
            return;
        };
        let object = PrivateFile::new().expect("an object file");
        fs::write(object.path(), b"bytes").expect("write by path");
        let partial = report.with_extension("partial");
        fs::write(&partial, object.path().as_os_str().as_encoded_bytes()).expect("report");
        fs::rename(partial, report).expect("report");
        std::thread::sleep(Duration::from_secs(600));
    }

    #[test]
    fn a_signal_that_stops_the_owner_removes_the_object_file() {
        let wait_for = |done: &dyn Fn() -> bool, what: &str| {
            let deadline = Instant::now() + Duration::from_secs(60);
            while !done() {
                assert!(Instant::now() < deadline, "{what}");
                std::thread::sleep(Duration::from_millis(10));
            }
        };
        for signal in [libc::SIGINT, libc::SIGTERM, libc::SIGHUP, libc::SIGKILL] {
            let work = tempfile::tempdir().expect("temp dir");
            let temp = work.path().join("tmp");
            fs::create_dir(&temp).expect("mkdir");
            let report = work.path().join("report");
            let mut owner = Command::new(std::env::current_exe().expect("this test binary"));
            owner
                .args(["--exact", "host::macos::tests::an_owner_of_an_object_file"])
                .env(REPORT, &report)
                .env("TMPDIR", &temp)
                .stdout(Stdio::null())
                .process_group(0);
            // SAFETY: `signal` is async-signal-safe. A test run in the background inherits an
            // ignored SIGINT, which the owner would inherit in turn.
            unsafe {
                owner.pre_exec(move || {
                    if signal != libc::SIGKILL {
                        libc::signal(signal, libc::SIG_DFL);
                    }
                    Ok(())
                });
            }
            let mut owner = owner.spawn().expect("spawn the owner");
            wait_for(&|| report.exists(), "no object file was made");
            let object = PathBuf::from(fs::read_to_string(&report).expect("the report"));
            assert!(object.starts_with(&temp) && object.exists());

            // SAFETY: the group holds only the owner, which has not been waited for.
            let sent =
                unsafe { libc::kill(-libc::pid_t::try_from(owner.id()).expect("pid"), signal) };
            assert_eq!(sent, 0);
            assert_eq!(owner.wait().expect("wait").signal(), Some(signal));
            wait_for(
                &|| fs::read_dir(&temp).expect("read tmp").next().is_none(),
                &format!("signal {signal} left the folder"),
            );
        }
    }

    #[test]
    fn a_link_error_that_names_the_file_says_what_it_is() {
        let object = PrivateFile::new().expect("an object file");
        let output = format!("ld: cannot open {}\n", object.path().display());
        let explained = object
            .explain(CompilerError::Linker(output.clone()))
            .to_string();
        assert!(explained.contains("is the object file brolgac made from your program"));
        assert!(explained.ends_with(&output));
    }
}

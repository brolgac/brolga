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
        Self::swept_by(Command::new("/bin/sh"))
    }

    /// [`PrivateFile::new`] with the sweeper run by `shell`.
    fn swept_by(shell: Command) -> Result<Self, CompilerError> {
        let folder = Staging::new()?;
        let path = folder.object();
        let sweeper = Sweeper::watch(shell, &path).map_err(|e| {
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
    fn watch(mut shell: Command, object: &Path) -> io::Result<Self> {
        let folder = object.parent().expect("an object file is in a folder");
        let name = object.file_name().expect("an object file has a name");
        // It removes these two names and nothing else.
        const SWEEP: &str = r#"read -r _; /bin/rm -f -- "$1"; /bin/rmdir -- "$2""#;
        shell
            .args(["-c", SWEEP, "sh"])
            .args([name, folder.as_os_str()])
            // A user's environment could end the `read` early or stop the script, as `TMOUT`,
            // an exported `read` and `SHELLOPTS` do in bash.
            .env_clear()
            // `rm` gets a bare name in the folder the shell holds, so it removes nothing
            // elsewhere if the folder's path comes to lead there.
            .current_dir(folder)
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
        os::unix::{fs::symlink, process::ExitStatusExt},
        time::{Duration, Instant},
    };

    use tempfile::TempDir;

    use super::*;

    /// Where [`an_owner_of_an_object_file`] writes the path of its object file.
    const REPORT: &str = "BROLGAC_TEST_OBJECT_REPORT";

    /// The shell that owner runs its sweeper with, when it is not the product's.
    const SHELL: &str = "BROLGAC_TEST_SWEEPER_SHELL";

    fn mode(path: &Path) -> u32 {
        fs::metadata(path).expect("metadata").permissions().mode() & 0o777
    }

    fn wait_for(done: impl Fn() -> bool, what: &str) {
        let deadline = Instant::now() + Duration::from_secs(60);
        while !done() {
            assert!(Instant::now() < deadline, "{what}");
            std::thread::sleep(Duration::from_millis(10));
        }
    }

    /// Another process that holds an object file, in a temporary folder of its own.
    struct Owner {
        process: Child,
        work: TempDir,
        temp: PathBuf,
        object: PathBuf,
    }

    impl Owner {
        /// Starts an owner from a command that `configure` may change.
        fn start(configure: impl FnOnce(&mut Command)) -> Self {
            let work = tempfile::tempdir().expect("temp dir");
            let temp = work.path().join("tmp");
            fs::create_dir(&temp).expect("mkdir");
            let report = work.path().join("report");
            let mut command = Command::new(std::env::current_exe().expect("this test binary"));
            command
                .args(["--exact", "host::macos::tests::an_owner_of_an_object_file"])
                .env(REPORT, &report)
                .env("TMPDIR", &temp)
                .stdout(Stdio::null())
                .process_group(0);
            configure(&mut command);
            let process = command.spawn().expect("spawn the owner");
            let mut owner = Self {
                process,
                work,
                temp,
                object: PathBuf::new(),
            };
            wait_for(|| report.exists(), "no object file was made");
            owner.object = PathBuf::from(fs::read_to_string(&report).expect("the report"));
            assert!(owner.object.starts_with(&owner.temp) && owner.object.exists());
            owner
        }

        /// Ends the owner with `signal`.
        fn end(&mut self, signal: libc::c_int) {
            let group = -libc::pid_t::try_from(self.process.id()).expect("pid");
            // SAFETY: the group holds only the owner, which has not been waited for.
            let sent = unsafe { libc::kill(group, signal) };
            assert_eq!(sent, 0);
            assert_eq!(self.process.wait().expect("wait").signal(), Some(signal));
        }

        fn wait_for_an_empty_temporary_folder(&self, what: &str) {
            wait_for(
                || fs::read_dir(&self.temp).expect("read tmp").next().is_none(),
                what,
            );
        }
    }

    impl Drop for Owner {
        fn drop(&mut self) {
            // A failed test leaves no owner asleep. Both do nothing once it has been waited for.
            let _ = self.process.kill();
            let _ = self.process.wait();
        }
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

    /// Not a test of its own. The tests below run it in another process and stop that process.
    #[test]
    fn an_owner_of_an_object_file() {
        let Some(report) = std::env::var_os(REPORT).map(PathBuf::from) else {
            return;
        };
        let object = match std::env::var_os(SHELL) {
            Some(shell) => {
                let mut shell = Command::new(shell);
                shell.arg("--posix");
                PrivateFile::swept_by(shell)
            }
            None => PrivateFile::new(),
        }
        .expect("an object file");
        fs::write(object.path(), b"bytes").expect("write by path");
        let partial = report.with_extension("partial");
        fs::write(&partial, object.path().as_os_str().as_encoded_bytes()).expect("report");
        fs::rename(partial, report).expect("report");
        std::thread::sleep(Duration::from_secs(600));
    }

    #[test]
    fn a_signal_that_stops_the_owner_removes_the_object_file() {
        for signal in [libc::SIGINT, libc::SIGTERM, libc::SIGHUP, libc::SIGKILL] {
            let mut owner = Owner::start(|command| {
                // SAFETY: `signal` is async-signal-safe. A test run in the background inherits
                // an ignored SIGINT, which the owner would inherit in turn.
                unsafe {
                    command.pre_exec(move || {
                        if signal != libc::SIGKILL {
                            libc::signal(signal, libc::SIG_DFL);
                        }
                        Ok(())
                    });
                }
            });
            owner.end(signal);
            owner.wait_for_an_empty_temporary_folder(&format!("signal {signal} left the folder"));
        }
    }

    /// Runs an owner whose environment sets `name`, and checks that its sweeper waits while it
    /// lives and removes the file when it is killed. The `/bin/sh` of macOS is bash, which these
    /// variables change. That of most Linux systems is not, so this names bash.
    fn assert_bash_sweeper_ignores(name: &str, value: &str) {
        let mut owner = Owner::start(|command| {
            command.env(SHELL, "/bin/bash").env(name, value);
        });
        // Longer than the `TMOUT` a test gives.
        std::thread::sleep(Duration::from_secs(2));
        assert!(owner.object.exists(), "{name} ended the wait");
        owner.end(libc::SIGKILL);
        owner.wait_for_an_empty_temporary_folder(&format!("{name} left the folder"));
    }

    #[test]
    fn a_users_tmout_does_not_end_the_sweepers_wait() {
        assert_bash_sweeper_ignores("TMOUT", "1");
    }

    #[test]
    fn a_users_exported_read_does_not_replace_the_sweepers() {
        assert_bash_sweeper_ignores("BASH_FUNC_read%%", "() { return 0; }");
    }

    #[test]
    fn a_users_errexit_does_not_stop_the_sweeper() {
        assert_bash_sweeper_ignores("SHELLOPTS", "errexit");
    }

    #[test]
    fn a_folder_name_that_leads_elsewhere_costs_nothing_there() {
        let mut owner = Owner::start(|_| {});
        let folder = owner.object.parent().expect("a folder");
        let held = owner.work.path().join("held");
        let other = owner.work.path().join("other");
        fs::create_dir(&other).expect("mkdir");
        let theirs = other.join("object.o");
        fs::write(&theirs, b"theirs").expect("write");
        fs::rename(folder, &held).expect("rename");
        symlink(&other, folder).expect("symlink");

        owner.end(libc::SIGKILL);
        let ours = held.join("object.o");
        wait_for(
            || !ours.exists() || !theirs.exists(),
            "the sweeper removed nothing",
        );
        assert!(theirs.exists(), "the sweeper followed the folder's name");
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

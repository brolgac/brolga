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

    #[cfg(target_os = "macos")]
    fn create_private_folder(path: &Path) -> io::Result<()> {
        acl::create_folder_without_inheritance(path)
    }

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

/// Access control lists. A folder can hand entries of its list on to what is made in it, and those
/// let others in whatever the mode is.
#[cfg(target_os = "macos")]
mod acl {
    use std::{
        ffi::{CString, c_char, c_int, c_void},
        fs::DirBuilder,
        io,
        os::unix::{ffi::OsStrExt, fs::DirBuilderExt},
        path::Path,
        ptr::NonNull,
    };

    // From `sys/acl.h`, `sys/fcntl.h` and `sys/stat.h`. The `libc` crate has none of them.
    unsafe extern "C" {
        fn acl_init(count: c_int) -> *mut c_void;
        fn acl_free(object: *mut c_void) -> c_int;
        fn acl_get_flagset_np(object: *mut c_void, flags: *mut *mut c_void) -> c_int;
        fn acl_add_flag_np(flags: *mut c_void, flag: u32) -> c_int;
        fn acl_set_flagset_np(object: *mut c_void, flags: *mut c_void) -> c_int;
        fn filesec_init() -> *mut c_void;
        fn filesec_free(security: *mut c_void);
        fn filesec_set_property(
            security: *mut c_void,
            property: c_int,
            value: *const c_void,
        ) -> c_int;
        fn mkdirx_np(path: *const c_char, security: *mut c_void) -> c_int;
    }

    const ACL_FLAG_NO_INHERIT: u32 = 1 << 17;
    const FILESEC_MODE: c_int = 4;
    const FILESEC_ACL: c_int = 5;

    /// An `acl_t` that this owns.
    struct List(NonNull<c_void>);

    impl Drop for List {
        fn drop(&mut self) {
            // SAFETY: `acl_init` returned it, and nothing uses it any more.
            unsafe { acl_free(self.0.as_ptr()) };
        }
    }

    /// A `filesec_t` that this owns.
    struct Security(NonNull<c_void>);

    impl Drop for Security {
        fn drop(&mut self) {
            // SAFETY: `filesec_init` returned it, and nothing uses it any more.
            unsafe { filesec_free(self.0.as_ptr()) };
        }
    }

    fn check(status: c_int) -> io::Result<()> {
        if status == 0 {
            Ok(())
        } else {
            Err(io::Error::last_os_error())
        }
    }

    /// An empty list whose owner takes no entries from the folder it is made in.
    fn empty_list() -> io::Result<List> {
        // SAFETY: no pointer goes in.
        let list = NonNull::new(unsafe { acl_init(1) }).ok_or_else(io::Error::last_os_error)?;
        let list = List(list);
        let mut flags = std::ptr::null_mut();
        // SAFETY: the list is live, and `flags` points into it once the first call succeeds.
        unsafe {
            check(acl_get_flagset_np(list.0.as_ptr(), &mut flags))?;
            check(acl_add_flag_np(flags, ACL_FLAG_NO_INHERIT))?;
            check(acl_set_flagset_np(list.0.as_ptr(), flags))?;
        }
        Ok(list)
    }

    /// Whether the volume that holds `folder` has no access control lists, as ExFAT and FAT.
    fn has_no_lists(folder: &Path) -> io::Result<bool> {
        let folder = CString::new(folder.as_os_str().as_bytes())?;
        // SAFETY: the path ends in a zero byte.
        Ok(unsafe { libc::pathconf(folder.as_ptr(), libc::_PC_EXTENDED_SECURITY_NP) } == 0)
    }

    /// Creates the folder `path` with mode 0700 and no access control entries. One call makes it
    /// with both, so there is no moment at which it has the entries of its parent. A volume without
    /// lists refuses that call, and has no entries to inherit.
    pub(super) fn create_folder_without_inheritance(path: &Path) -> io::Result<()> {
        if let Some(parent) = path.parent()
            && has_no_lists(parent)?
        {
            return DirBuilder::new().mode(0o700).create(path);
        }
        let path = CString::new(path.as_os_str().as_bytes())?;
        let list = empty_list()?;
        // SAFETY: no pointer goes in.
        let security =
            NonNull::new(unsafe { filesec_init() }).ok_or_else(io::Error::last_os_error)?;
        let security = Security(security);
        let mode: libc::mode_t = 0o700;
        // SAFETY: the mode is read as a `mode_t` and the list as an `acl_t`, which they are, and
        // both are copied. The path ends in a zero byte.
        unsafe {
            check(filesec_set_property(
                security.0.as_ptr(),
                FILESEC_MODE,
                (&raw const mode).cast(),
            ))?;
            let list = list.0.as_ptr();
            check(filesec_set_property(
                security.0.as_ptr(),
                FILESEC_ACL,
                (&raw const list).cast(),
            ))?;
            check(mkdirx_np(path.as_ptr(), security.0.as_ptr()))
        }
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

    /// The temporary folder hands an entry for a group on to every folder and file made in it.
    #[cfg(target_os = "macos")]
    #[test]
    fn a_private_folder_takes_no_access_from_the_folder_it_is_in() {
        const ENTRY: &str = "group:staff allow list,search,add_file,add_subdirectory,\
                             delete_child,read,write,file_inherit,directory_inherit";
        let temp = tempfile::tempdir().expect("temp dir");
        let given = Command::new("/bin/chmod")
            .args(["+a", ENTRY])
            .arg(temp.path())
            .status()
            .expect("run chmod");
        assert!(given.success());
        // `ls` prints a line for the name, and one for each entry.
        let entries = |path: &Path| {
            let listed = Command::new("/bin/ls")
                .arg("-lde")
                .arg(path)
                .output()
                .expect("run ls");
            assert!(listed.status.success());
            String::from_utf8_lossy(&listed.stdout).lines().count() - 1
        };
        let plain = temp.path().join("plain");
        fs::create_dir(&plain).expect("mkdir");
        assert_eq!(entries(&plain), 1, "the entry is not handed on");

        // `Staging` sets the mode again, so this looks at the folder as it is made.
        let made = temp.path().join("made");
        MacOs::create_private_folder(&made).expect("a folder");
        assert_eq!((entries(&made), mode(&made)), (0, 0o700));

        let folder = Staging::under(temp.path()).expect("a private folder");
        let object = folder.object();
        create_private(&object).expect("an object file");
        let path = object.parent().expect("a folder").to_owned();
        assert_eq!((entries(&path), mode(&path)), (0, 0o700));
        assert_eq!((entries(&object), mode(&object)), (0, 0o600));
        drop(folder);
        assert!(!path.exists(), "{}", path.display());
    }

    /// ExFAT has no access control lists, and refuses a folder that comes with one.
    #[cfg(target_os = "macos")]
    #[test]
    fn a_private_folder_can_be_made_on_a_volume_without_access_control_lists() {
        struct Mounted(PathBuf);
        impl Drop for Mounted {
            fn drop(&mut self) {
                // It may not be mounted, when that has failed.
                let _ = Command::new("/usr/bin/hdiutil")
                    .args(["detach", "-quiet", "-force"])
                    .arg(&self.0)
                    .status();
            }
        }
        let temp = tempfile::tempdir().expect("temp dir");
        let image = temp.path().join("volume.dmg");
        let volume = Mounted(temp.path().join("volume"));
        fs::create_dir(&volume.0).expect("a folder to mount on");
        let mut create = Command::new("/usr/bin/hdiutil");
        create
            .args(["create", "-quiet", "-size", "5m", "-volname", "brolgac"])
            .args(["-fs", "ExFAT"])
            .arg(&image);
        let mut attach = Command::new("/usr/bin/hdiutil");
        attach
            .args([
                "attach",
                "-quiet",
                "-nobrowse",
                "-noautoopen",
                "-mountpoint",
            ])
            .arg(&volume.0)
            .arg(&image);
        for mut step in [create, attach] {
            assert!(step.status().expect("run hdiutil").success(), "{step:?}");
        }

        let folder = Staging::under(&volume.0).expect("a private folder");
        let object = folder.object();
        create_private(&object).expect("an object file");
        let path = object.parent().expect("a folder").to_owned();
        assert_eq!(mode(&path), 0o700);
        drop(folder);
        assert!(!path.exists(), "{}", path.display());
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

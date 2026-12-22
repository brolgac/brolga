//! Writing the executable. A build that fails leaves the output path as it was, and one that
//! succeeds replaces it in a single `rename`.
//!
//! The linker never sees the output path, because GNU ld removes the file it is asked to write
//! before it knows the link will succeed. It writes into a private folder under the temporary
//! folder. A finished executable is then copied to a new file beside the output, since `rename`
//! does not cross file systems, and renamed over it.
//!
//! Anyone who can write the output's folder can change what a name there leads to at any moment.
//! So the build writes only through descriptors it has opened and looked at, never by name.
//!
//! `cp` makes the copy beside the output, so this process never holds the executable open for
//! writing. A thread that starts another process meanwhile would pass the descriptor on to it,
//! and until that child ran its own program, running the executable would fail with `ETXTBSY`.

use std::{
    fs::{self, File, Metadata, OpenOptions, Permissions},
    io,
    os::unix::fs::{MetadataExt, OpenOptionsExt, PermissionsExt},
    path::{Path, PathBuf},
    process::Command,
};

use tempfile::TempDir;

use crate::{CompilerError, object_file};

/// A folder only this user can enter, where the linker writes the executable. Dropping it removes
/// the folder and whatever the linker left in it.
pub(crate) struct Staging {
    folder: TempDir,
}

impl Staging {
    pub(crate) fn new() -> Result<Self, CompilerError> {
        // An empty `TMPDIR` would mean the current folder.
        let under = Some(std::env::temp_dir())
            .filter(|set| !set.as_os_str().is_empty())
            .unwrap_or_else(|| PathBuf::from("/tmp"));
        let owner_only = Permissions::from_mode(0o700);
        tempfile::Builder::new()
            .prefix("brolgac-link-")
            // Nobody else may swap the executable before it is installed.
            .permissions(owner_only.clone())
            .tempdir_in(&under)
            .and_then(|folder| {
                // The umask applies to a new folder, and may take the owner's access too.
                fs::set_permissions(folder.path(), owner_only)?;
                Ok(Self { folder })
            })
            .map_err(|source| CompilerError::LinkFolder { under, source })
    }

    /// Where the linker writes.
    pub(crate) fn executable(&self) -> PathBuf {
        self.folder.path().join("executable")
    }

    /// Where a copy of the object file goes when the link needs it changed.
    pub(crate) fn object(&self) -> PathBuf {
        self.folder.path().join("object.o")
    }
}

/// Puts a copy of the executable `linked` at `output`.
///
/// A file or symlink at `output` is replaced, and a symlink's target is left alone. A device or
/// pipe, reached directly or through a symlink, receives the bytes and stays what it is. On an
/// error a file, symlink or directory at `output` is unchanged.
pub(crate) fn install(linked: &Path, output: &Path) -> io::Result<()> {
    // The umask may have left the linker's output unreadable.
    fs::set_permissions(linked, Permissions::from_mode(0o700))?;
    Destination::of(output).receive(linked, output)
}

/// What the output path leads to.
enum Destination {
    /// A device or pipe, held by a descriptor that names it without opening it. Renaming over
    /// `/dev/null` would replace the device with a file.
    Device(File),
    /// Anything else, or nothing. A new file is renamed over the path.
    Replaceable,
}

impl Destination {
    fn of(output: &Path) -> Self {
        let found = OpenOptions::new()
            .read(true)
            .custom_flags(destination_open_flags())
            .open(output);
        match found {
            Ok(found) if found.metadata().is_ok_and(|m| !m.is_file() && !m.is_dir()) => {
                Self::Device(found)
            }
            _ => Self::Replaceable,
        }
    }

    fn receive(self, linked: &Path, output: &Path) -> io::Result<()> {
        match self {
            Self::Device(device) => {
                let mut device = OpenOptions::new().write(true).open(held_path(&device)?)?;
                io::copy(&mut File::open(linked)?, &mut device)?;
                Ok(())
            }
            Self::Replaceable => Reservation::beside(output)?.replace(linked, output),
        }
    }
}

/// A new file beside the output, under a name nothing else had. Dropping it removes the file,
/// unless it was renamed or the name has since been given to something else.
struct Reservation {
    /// Open for reading only, for the reason in the module comment.
    file: File,
    name: PathBuf,
}

impl Reservation {
    fn beside(output: &Path) -> io::Result<Self> {
        let folder = match output.parent() {
            Some(parent) if !parent.as_os_str().is_empty() => parent,
            _ => Path::new("."),
        };
        let (file, name) = tempfile::Builder::new()
            .prefix(".brolgac-")
            .make_in(folder, |path| {
                OpenOptions::new()
                    .read(true)
                    // `create_new` would need write access.
                    .custom_flags(libc::O_CREAT | libc::O_EXCL)
                    // The mode a linker gives an executable, before the umask takes its share.
                    .mode(0o777)
                    .open(path)
            })?
            .into_parts();
        // `Drop` removes the file, after making sure the name still leads to it.
        let name = name.keep().map_err(|failed| failed.error)?;
        Ok(Self { file, name })
    }

    /// Copies `linked` into the reserved file and renames it to `output`.
    fn replace(self, linked: &Path, output: &Path) -> io::Result<()> {
        let mode = self.file.metadata()?.permissions();
        // `cp` has to open the file for writing, whatever the umask left of its mode.
        self.file.set_permissions(Permissions::from_mode(0o600))?;
        let copy = Command::new("cp")
            .arg("--")
            .args([linked, &held_path(&self.file)?])
            .output()
            .map_err(|e| io::Error::new(e.kind(), format!("cannot run `cp`: {e}")))?;
        if !copy.status.success() {
            let stderr = String::from_utf8_lossy(&copy.stderr);
            return Err(io::Error::other(format!(
                "`cp` failed ({}): {}",
                copy.status,
                stderr.trim()
            )));
        }
        self.file.set_permissions(mode)?;
        if !self.holds_its_name() {
            return Err(io::Error::other(format!(
                "something else replaced {} while brolgac was writing it",
                self.name.display()
            )));
        }
        fs::rename(&self.name, output)
    }

    /// Whether the name still leads to the reserved file itself.
    fn holds_its_name(&self) -> bool {
        match (fs::symlink_metadata(&self.name), self.file.metadata()) {
            (Ok(named), Ok(held)) => identity(&named) == identity(&held),
            _ => false,
        }
    }
}

impl Drop for Reservation {
    fn drop(&mut self) {
        if self.holds_its_name() {
            // The build has already failed, and that is the error to report.
            let _ = fs::remove_file(&self.name);
        }
    }
}

/// A path that opens `file` itself, for this process and its children, whatever its names lead
/// to by now.
fn held_path(file: &File) -> io::Result<PathBuf> {
    let path = object_file::proc_path(file)?;
    if identity(&fs::metadata(&path)?) != identity(&file.metadata()?) {
        return Err(io::Error::other(format!(
            "{} does not lead to the file brolgac opened, so /proc is not the kernel's own",
            path.display()
        )));
    }
    Ok(path)
}

fn identity(metadata: &Metadata) -> (u64, u64) {
    (metadata.dev(), metadata.ino())
}

#[cfg(target_os = "linux")]
fn destination_open_flags() -> libc::c_int {
    libc::O_PATH
}

#[cfg(target_os = "macos")]
fn destination_open_flags() -> libc::c_int {
    panic!("macOS destination inspection without O_PATH is not implemented")
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::{io::Read, os::unix::fs::symlink};

    /// Another writer of the folder takes the reserved name for a symlink to a file, or for a
    /// file of their own, before the copy.
    #[test]
    fn a_name_that_is_swapped_before_the_copy_receives_nothing() {
        for takes_a_symlink in [true, false] {
            let folder = tempfile::tempdir().expect("temp dir");
            let [linked, output, victim, aside] =
                ["linked", "app", "victim", "aside"].map(|name| folder.path().join(name));
            fs::write(&linked, "the executable").expect("write");
            fs::write(&output, "the previous build").expect("write");
            fs::write(&victim, "kept").expect("write");

            let reservation = Reservation::beside(&output).expect("reserve");
            let name = reservation.name.clone();
            fs::rename(&name, &aside).expect("rename");
            if takes_a_symlink {
                symlink(&victim, &name).expect("symlink");
            } else {
                fs::write(&name, "theirs").expect("write");
            }
            let refused = reservation
                .replace(&linked, &output)
                .expect_err("the name was swapped");

            assert!(refused.to_string().contains("something else"), "{refused}");
            let read = |path: &Path| fs::read_to_string(path).expect("read");
            assert_eq!(read(&victim), "kept");
            assert_eq!(read(&output), "the previous build");
            // The copy went into the reserved file, wherever it is now.
            assert_eq!(read(&aside), "the executable");
            // What took the name is not the build's to remove.
            if takes_a_symlink {
                assert_eq!(fs::read_link(&name).expect("still a link"), victim);
            } else {
                assert_eq!(read(&name), "theirs");
            }
        }
    }

    /// The output is a symlink to a pipe when the build looks, and to a file when it writes.
    #[test]
    fn a_device_path_that_changes_after_the_check_still_writes_to_the_device() {
        let folder = tempfile::tempdir().expect("temp dir");
        let [linked, output, victim, pipe] =
            ["linked", "app", "victim", "pipe"].map(|name| folder.path().join(name));
        fs::write(&linked, "the executable").expect("write");
        fs::write(&victim, "a file that is longer than the executable").expect("write");
        assert!(
            Command::new("mkfifo")
                .arg(&pipe)
                .status()
                .expect("mkfifo")
                .success()
        );
        // Holding both ends keeps either side from waiting for the other.
        let mut reader = OpenOptions::new()
            .read(true)
            .write(true)
            .open(&pipe)
            .expect("open the pipe");
        symlink(&pipe, &output).expect("symlink");

        let destination = Destination::of(&output);
        fs::remove_file(&output).expect("remove");
        symlink(&victim, &output).expect("symlink");
        destination.receive(&linked, &output).expect("write");

        assert_eq!(
            fs::read_to_string(&victim).expect("read"),
            "a file that is longer than the executable"
        );
        let mut received = [0; "the executable".len()];
        reader.read_exact(&mut received).expect("read the pipe");
        assert_eq!(&received, b"the executable");
    }

    /// A process that starts others on many threads can run an executable as soon as it has
    /// installed it. A child between `fork` and `exec` holds every descriptor of its parent,
    /// and a file that anything holds open for writing cannot be run.
    #[test]
    fn an_installed_executable_runs_while_other_threads_start_processes() {
        let folder = tempfile::tempdir().expect("temp dir");
        let linked = folder.path().join("linked");
        fs::copy("/bin/true", &linked).expect("copy an executable");
        std::thread::scope(|scope| {
            for thread in 0..8 {
                let (folder, linked) = (folder.path(), &linked);
                scope.spawn(move || {
                    for round in 0..100 {
                        let output = folder.join(format!("{thread}-{round}"));
                        install(linked, &output).expect("install");
                        let status = Command::new(&output).status();
                        assert!(
                            status.as_ref().is_ok_and(|s| s.success()),
                            "thread {thread}, round {round}: {status:?}"
                        );
                    }
                });
            }
        });
    }
}

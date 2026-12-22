//! Linux. The object file is an anonymous file in memory, which the linker opens through
//! `/proc`. It has no name in any folder, so a build writes no path but its output, and the
//! kernel frees it when the compiler exits, however it exits.
//!
//! `cp` makes the copy beside the output, so this process never holds the executable open for
//! writing. A thread that starts another process meanwhile would pass the descriptor on to it,
//! and until that child ran its own program, running the executable would fail with `ETXTBSY`.

use std::{
    fs::{self, File, Metadata, OpenOptions},
    io,
    os::{
        fd::{AsRawFd, FromRawFd, OwnedFd},
        unix::fs::{MetadataExt, OpenOptionsExt},
    },
    path::{Path, PathBuf},
    process::Command,
};

use super::{Host, ObjectFile};
use crate::CompilerError;

pub(crate) struct Linux;

impl Host for Linux {
    type ObjectFile = MemoryFile;
    /// Names the device without opening it.
    type Device = File;

    fn object_file() -> Result<MemoryFile, CompilerError> {
        MemoryFile::new()
    }

    fn device(output: &Path) -> Option<File> {
        let found = OpenOptions::new()
            .read(true)
            .custom_flags(libc::O_PATH)
            .open(output)
            .ok()?;
        let is_device = found.metadata().is_ok_and(|m| !m.is_file() && !m.is_dir());
        is_device.then_some(found)
    }

    fn write_device(device: File, linked: &Path) -> io::Result<()> {
        let mut device = OpenOptions::new().write(true).open(held_path(&device)?)?;
        io::copy(&mut File::open(linked)?, &mut device)?;
        Ok(())
    }

    /// The file is open for reading only, for the reason in the module comment.
    fn create(path: &Path) -> io::Result<File> {
        OpenOptions::new()
            .read(true)
            // `create_new` would need write access.
            .custom_flags(libc::O_CREAT | libc::O_EXCL)
            .mode(0o777)
            .open(path)
    }

    fn fill(file: &File, linked: &Path) -> io::Result<()> {
        let copy = Command::new("cp")
            .arg("--")
            .args([linked, &held_path(file)?])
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
        Ok(())
    }
}

pub(crate) struct MemoryFile {
    /// Keeps the file alive. Closed on `exec`, since the linker opens [`ObjectFile::path`]
    /// and inherits nothing.
    _file: File,
    path: PathBuf,
}

impl MemoryFile {
    fn new() -> Result<Self, CompilerError> {
        let file = File::from(memory_file().map_err(|e| {
            CompilerError::Linker(format!(
                "cannot make an in-memory file for the object file: {e}"
            ))
        })?);
        let path = proc_path(&file).map_err(|e| {
            CompilerError::Linker(format!(
                "cannot read /proc/self: {e}. brolgac hands the object file to the linker \
                 through /proc, so /proc must be mounted"
            ))
        })?;
        require_path_to(&file, &path)?;
        Ok(Self { _file: file, path })
    }
}

impl ObjectFile for MemoryFile {
    /// Where this process and its children open the file, for as long as `self` lives.
    fn path(&self) -> &Path {
        &self.path
    }

    fn explain(&self, error: CompilerError) -> CompilerError {
        let path = self.path.display().to_string();
        match error {
            CompilerError::Linker(output) if output.contains(&path) => {
                CompilerError::Linker(format!(
                    "{path} in the linker's output is the object file brolgac made from your \
                     program, held in memory. If `cc` could not open it, either /proc is missing \
                     where `cc` runs or does not show brolgac's process there, or `cc` is not \
                     allowed to read that process, as happens when the brolgac binary is not \
                     readable, is setuid or setgid, or has file capabilities.\n{output}"
                ))
            }
            other => other,
        }
    }
}

/// Where `/proc` shows `file` to this process and its children.
fn proc_path(file: &File) -> io::Result<PathBuf> {
    // This process's number as the mounted `/proc` counts it, which differs from `getpid`
    // inside a PID namespace that kept an outer `/proc`.
    let process = fs::read_link("/proc/self")?;
    Ok(Path::new("/proc")
        .join(process)
        .join("fd")
        .join(file.as_raw_fd().to_string()))
}

/// A path that opens `file` itself, for this process and its children, whatever its names lead
/// to by now.
fn held_path(file: &File) -> io::Result<PathBuf> {
    let path = proc_path(file)?;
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

/// Fails unless `path` leads to `file`. The object is written by opening `path`, which follows
/// links and truncates, so a `/proc` that is not the kernel's could aim that write at any file.
fn require_path_to(file: &File, path: &Path) -> Result<(), CompilerError> {
    let ours = identity(&file.metadata().expect("fstat of an open file"));
    let problem = match fs::metadata(path) {
        Ok(found) if identity(&found) == ours => return Ok(()),
        Ok(_) => "it is another file".to_owned(),
        Err(e) => e.to_string(),
    };
    Err(CompilerError::Linker(format!(
        "{} does not lead to the object file brolgac made: {problem}. brolgac hands the object \
         file to the linker through /proc, so /proc must be the kernel's own",
        path.display()
    )))
}

/// An empty file in memory, closed on `exec` and sealed against being made executable, since
/// nothing runs it. A kernel before 6.3 refuses the seal's flag, so it gets a call without it.
fn memory_file() -> io::Result<OwnedFd> {
    let create = |flags| {
        // SAFETY: the name is a NUL-terminated string.
        let fd = unsafe { libc::memfd_create(c"brolgac-object".as_ptr(), flags) };
        if fd < 0 {
            return Err(io::Error::last_os_error());
        }
        // SAFETY: `memfd_create` returned a new descriptor that nothing else owns.
        Ok(unsafe { OwnedFd::from_raw_fd(fd) })
    };
    match create(libc::MFD_CLOEXEC | libc::MFD_NOEXEC_SEAL) {
        Err(e) if e.raw_os_error() == Some(libc::EINVAL) => create(libc::MFD_CLOEXEC),
        result => result,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_file_opens_by_its_path_and_closes_on_exec() {
        let object = MemoryFile::new().expect("an object file");
        fs::write(object.path(), b"bytes").expect("write by path");
        assert_eq!(fs::read(object.path()).expect("read by path"), b"bytes");
        // SAFETY: the descriptor is open for as long as `object` lives.
        let flags = unsafe { libc::fcntl(object._file.as_raw_fd(), libc::F_GETFD) };
        assert_eq!(flags & libc::FD_CLOEXEC, libc::FD_CLOEXEC);
    }

    #[test]
    fn a_path_that_leads_elsewhere_is_refused() {
        let object = MemoryFile::new().unwrap();
        let folder = tempfile::tempdir().unwrap();
        let other = folder.path().join("other");
        fs::write(&other, "kept").unwrap();
        let link = folder.path().join("link");
        std::os::unix::fs::symlink(&other, &link).unwrap();
        for (path, problem) in [
            (&other, "it is another file"),
            (&link, "it is another file"),
            (&folder.path().join("absent"), "No such file"),
        ] {
            let refused = require_path_to(&object._file, path)
                .unwrap_err()
                .to_string();
            assert!(refused.contains(problem), "{refused}");
        }
        require_path_to(&object._file, object.path()).expect("its own path");
        assert_eq!(fs::read_to_string(&other).unwrap(), "kept");
    }

    #[test]
    fn two_object_files_are_separate() {
        let (a, b) = (MemoryFile::new().unwrap(), MemoryFile::new().unwrap());
        fs::write(a.path(), b"a").unwrap();
        fs::write(b.path(), b"b").unwrap();
        assert_eq!(fs::read(a.path()).unwrap(), b"a");
        assert_eq!(fs::read(b.path()).unwrap(), b"b");
    }

    #[test]
    fn a_link_error_that_names_the_file_says_what_it_is() {
        let object = MemoryFile::new().unwrap();
        let output = format!("cc: error: {}: No such file\n", object.path().display());
        let explained = object
            .explain(CompilerError::Linker(output.clone()))
            .to_string();
        assert!(explained.contains("is the object file brolgac made from your program"));
        assert!(explained.ends_with(&output));
        let other = "undefined reference to `jrt_missing'\n";
        assert_eq!(
            object
                .explain(CompilerError::Linker(other.into()))
                .to_string(),
            format!("linker failed: {other}")
        );
    }
}

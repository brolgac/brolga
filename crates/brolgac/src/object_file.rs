//! The object file a build hands to the linker.
//!
//! It is an anonymous file in memory, which the linker opens through `/proc`. It has no name in
//! any folder, so a build writes no path but its output, and the kernel frees it when the
//! compiler exits, however it exits.

use std::{
    fs::{self, File},
    io,
    os::{fd::OwnedFd, unix::fs::MetadataExt},
    path::{Path, PathBuf},
};

#[cfg(any(target_os = "linux", test))]
use std::os::fd::{AsRawFd, FromRawFd};

use crate::CompilerError;

pub(crate) struct ObjectFile {
    /// Keeps the file alive. Closed on `exec`, since the linker opens [`ObjectFile::path`]
    /// and inherits nothing.
    _file: File,
    path: PathBuf,
}

impl ObjectFile {
    pub(crate) fn new() -> Result<Self, CompilerError> {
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

    /// Where this process and its children open the file, for as long as `self` lives.
    pub(crate) fn path(&self) -> &Path {
        &self.path
    }

    /// Says what the path in a failed link's output is.
    pub(crate) fn explain(&self, error: CompilerError) -> CompilerError {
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
#[cfg(target_os = "linux")]
pub(crate) fn proc_path(file: &File) -> io::Result<PathBuf> {
    // This process's number as the mounted `/proc` counts it, which differs from `getpid`
    // inside a PID namespace that kept an outer `/proc`.
    let process = fs::read_link("/proc/self")?;
    Ok(Path::new("/proc")
        .join(process)
        .join("fd")
        .join(file.as_raw_fd().to_string()))
}

/// Fails unless `path` leads to `file`. The object is written by opening `path`, which follows
/// links and truncates, so a `/proc` that is not the kernel's could aim that write at any file.
fn require_path_to(file: &File, path: &Path) -> Result<(), CompilerError> {
    let identity = |m: &fs::Metadata| (m.dev(), m.ino());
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
#[cfg(target_os = "linux")]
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

#[cfg(target_os = "macos")]
pub(crate) fn proc_path(_file: &File) -> io::Result<PathBuf> {
    panic!("macOS object file staging without /proc is not implemented")
}

#[cfg(target_os = "macos")]
fn memory_file() -> io::Result<OwnedFd> {
    panic!("macOS object file staging without memfd_create is not implemented")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_file_opens_by_its_path_and_closes_on_exec() {
        let object = ObjectFile::new().expect("an object file");
        fs::write(object.path(), b"bytes").expect("write by path");
        assert_eq!(fs::read(object.path()).expect("read by path"), b"bytes");
        // SAFETY: the descriptor is open for as long as `object` lives.
        let flags = unsafe { libc::fcntl(object._file.as_raw_fd(), libc::F_GETFD) };
        assert_eq!(flags & libc::FD_CLOEXEC, libc::FD_CLOEXEC);
    }

    #[test]
    fn a_path_that_leads_elsewhere_is_refused() {
        let object = ObjectFile::new().unwrap();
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
        let (a, b) = (ObjectFile::new().unwrap(), ObjectFile::new().unwrap());
        fs::write(a.path(), b"a").unwrap();
        fs::write(b.path(), b"b").unwrap();
        assert_eq!(fs::read(a.path()).unwrap(), b"a");
        assert_eq!(fs::read(b.path()).unwrap(), b"b");
    }

    #[test]
    fn a_link_error_that_names_the_file_says_what_it_is() {
        let object = ObjectFile::new().unwrap();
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

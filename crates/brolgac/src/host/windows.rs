//! Windows. The object file is a file in a private folder under the temporary folder, which is
//! removed when the build ends. A build that is stopped leaves that folder behind.

use std::{
    fs::{self, File, OpenOptions},
    io, mem,
    os::windows::{fs::OpenOptionsExt, io::AsRawHandle},
    path::{Path, PathBuf},
};

use windows_sys::Win32::Storage::FileSystem::{
    BY_HANDLE_FILE_INFORMATION, FILE_FLAG_OPEN_REPARSE_POINT, FILE_TYPE_CHAR, FILE_TYPE_PIPE,
    GetFileInformationByHandle, GetFileType,
};

use super::{Host, ObjectFile};
use crate::{CompilerError, output::Staging};

pub(crate) struct Windows;

impl Host for Windows {
    type ObjectFile = PrivateFile;
    /// The open device.
    type Device = File;

    /// A user's temporary folder lets in that user, administrators and the system, and what is
    /// made in it takes that over.
    fn create_private_folder(path: &Path) -> io::Result<()> {
        fs::create_dir(path)
    }

    /// There is no umask, so the owner has every access already.
    fn open_to_owner(_path: &Path) -> io::Result<()> {
        Ok(())
    }

    fn make_writable(_file: &File) -> io::Result<()> {
        Ok(())
    }

    fn is_at(file: &File, path: &Path) -> io::Result<bool> {
        let named = OpenOptions::new()
            .access_mode(0)
            .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT)
            .open(path)?;
        Ok(identity(&named)? == identity(file)?)
    }

    fn object_file() -> Result<PrivateFile, CompilerError> {
        let folder = Staging::new()?;
        let path = folder.object();
        File::create_new(&path).map_err(|e| {
            CompilerError::Linker(format!(
                "cannot make a temporary file for the object file: {e}"
            ))
        })?;
        Ok(PrivateFile {
            path,
            _folder: folder,
        })
    }

    /// Opening truncates and creates nothing, so a file at `output` stays as it is.
    fn device(output: &Path) -> Option<File> {
        let found = OpenOptions::new().write(true).open(output).ok()?;
        // SAFETY: the handle is open for as long as `found` lives.
        let kind = unsafe { GetFileType(found.as_raw_handle()) };
        matches!(kind, FILE_TYPE_CHAR | FILE_TYPE_PIPE).then_some(found)
    }

    fn write_device(mut device: File, linked: &Path) -> io::Result<()> {
        io::copy(&mut File::open(linked)?, &mut device)?;
        Ok(())
    }

    /// Other processes may read, write, rename and delete the file while it is open, which is
    /// what lets this process rename it.
    fn create(path: &Path) -> io::Result<File> {
        File::create_new(path)
    }

    fn fill(mut file: &File, linked: &Path) -> io::Result<()> {
        io::copy(&mut File::open(linked)?, &mut file)?;
        Ok(())
    }
}

/// The volume that holds `file`, and the file's number there.
fn identity(file: &File) -> io::Result<(u32, u32, u32)> {
    // SAFETY: a zeroed structure of integers is plain data.
    let mut found: BY_HANDLE_FILE_INFORMATION = unsafe { mem::zeroed() };
    // SAFETY: the handle is open, and `found` is this call's to fill.
    if unsafe { GetFileInformationByHandle(file.as_raw_handle(), &mut found) } == 0 {
        return Err(io::Error::last_os_error());
    }
    Ok((
        found.dwVolumeSerialNumber,
        found.nFileIndexHigh,
        found.nFileIndexLow,
    ))
}

pub(crate) struct PrivateFile {
    path: PathBuf,
    _folder: Staging,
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

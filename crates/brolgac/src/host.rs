//! What the compiler asks of the system it runs on to hand files over: the object file to `cc`,
//! and the finished executable to the output path. Each system has one [`Host`].

#[cfg(target_os = "linux")]
mod linux;
#[cfg(any(target_os = "macos", test))]
pub(crate) mod macos;

use std::{
    fs::{DirBuilder, File},
    io,
    os::unix::fs::DirBuilderExt,
    path::Path,
};

use crate::CompilerError;

#[cfg(target_os = "linux")]
pub(crate) use linux::Linux as Current;
#[cfg(target_os = "macos")]
pub(crate) use macos::MacOs as Current;

pub(crate) trait Host {
    type ObjectFile: ObjectFile;
    /// A device or pipe that the output path leads to. Renaming over `/dev/null` would replace
    /// the device with a file.
    type Device;

    /// Creates the folder `path`, which nobody but its owner can enter, before the umask takes its
    /// share of the mode. Fails if the name is taken.
    fn create_private_folder(path: &Path) -> io::Result<()> {
        DirBuilder::new().mode(0o700).create(path)
    }

    /// A new, empty object file, which lasts no longer than this process.
    fn object_file() -> Result<Self::ObjectFile, CompilerError>;

    /// The device or pipe that `output` leads to, if it leads to one.
    fn device(output: &Path) -> Option<Self::Device>;

    /// Writes the bytes of `linked` to `device`, and never over a file.
    fn write_device(device: Self::Device, linked: &Path) -> io::Result<()>;

    /// Creates the file `path`, which is to receive an executable, with the mode a linker gives
    /// one before the umask takes its share. Fails if the name is taken.
    fn create(path: &Path) -> io::Result<File>;

    /// Copies `linked` into `file`, which [`Host::create`] returned, whatever its name leads to
    /// by now.
    fn fill(file: &File, linked: &Path) -> io::Result<()>;
}

pub(crate) trait ObjectFile {
    /// Where the compiler writes the object, and where `cc` reads it.
    fn path(&self) -> &Path;

    /// Says what that path in a failed link's output is.
    fn explain(&self, error: CompilerError) -> CompilerError;
}

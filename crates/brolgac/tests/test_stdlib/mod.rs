//! The standard library the test binaries compile against, kept in the build folder.
//!
//! The library lives in `<build>/tmp/stdlib-<key>-<index key>`. The key is the javac cache's
//! key for the library's javac run: the JDK, the environment javac reads, every argument, and the
//! name and bytes of every source file. The index key is the start of the compiler key, which
//! changes with the code that writes the library index. A changed source or frontend gives a new
//! folder, and an unchanged tree reuses the folder it built before.
//!
//! Each process builds into a staging folder beside it and renames that into place, so a reader
//! sees a whole library or none. When another process renamed its copy first, that copy is used
//! and this one removed. Nothing goes in the system temporary folder.

use std::fs;
use std::path::{Path, PathBuf};
use std::process::Command;
use std::sync::OnceLock;

use crate::{CachedJavac, javac_cache};

pub fn dir() -> &'static Path {
    static DIR: OnceLock<PathBuf> = OnceLock::new();
    DIR.get_or_init(|| {
        let parent = Path::new(env!("CARGO_TARGET_TMPDIR"));
        fs::create_dir_all(parent).expect("failed to create the build folder's tmp");
        let staging = tempfile::Builder::new()
            .prefix("stdlib.building-")
            .tempdir_in(parent)
            .expect("failed to create a library staging folder");
        let mut cmd = command(&brolgac::stdlib::workspace_root(), staging.path());
        let dir = parent.join(format!("stdlib-{}-{}", javac_cache::key(&cmd), index_key()));
        if dir.is_dir() {
            return dir;
        }
        let output = cmd.cached_output().expect("failed to invoke javac");
        brolgac::stdlib::finish(staging.path(), &output).unwrap_or_else(|e| panic!("{e}"));
        // A rename onto an existing library fails; that library is the same one.
        if fs::rename(staging.path(), &dir).is_err() {
            assert!(dir.is_dir(), "failed to rename the library into place");
        }
        dir
    })
}

/// The library's javac run for the sources under `workspace`, with its generated source
/// written into `out`.
pub fn command(workspace: &Path, out: &Path) -> Command {
    brolgac::stdlib::javac_command(workspace, out).unwrap_or_else(|e| panic!("{e}"))
}

/// The first eight bytes of the compiler key, in hex.
fn index_key() -> String {
    brolga_frontend::index::COMPILER_KEY[..8]
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect()
}

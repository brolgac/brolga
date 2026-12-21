//! Where the compiler finds its default standard library and runtime.
//!
//! A development build reads them from beside its own binary, where the library is rebuilt from
//! the checkout when it changes ([`crate::stdlib::ensure_current`]). A release build, the `dist`
//! feature, is installed as `<prefix>/bin/brolgac` with its files in `<prefix>/lib/brolgac`. It
//! never writes there, so the prefix may be read-only, and it carries no path of the machine it
//! was built on.

use std::fmt;
use std::fs;
use std::io;
use std::path::{Path, PathBuf};

/// The file in a release's library folder that names the release it belongs to.
pub const RELEASE_FILE: &str = "release";

/// The file in a release's library folder that names the JDK whose javac built the library, the
/// version `System.getProperty("java.version")` returns.
pub const BUILD_JDK_FILE: &str = "build-jdk";

/// The file in a release's documentation folder that `--notices` prints: the notices every
/// program the compiler builds must carry, written by `scripts/third_party.py`.
pub const PROGRAM_NOTICES_FILE: &str = "PROGRAM-NOTICES";

/// This compiler's release id: the crate version and the commit `just dist` built.
#[cfg(feature = "dist")]
pub const RELEASE_ID: &str = concat!(env!("CARGO_PKG_VERSION"), "+", env!("BROLGAC_COMMIT"));

/// The version `--version` prints: the release id in a release build.
#[cfg(feature = "dist")]
pub const VERSION: &str = RELEASE_ID;

/// The version `--version` prints.
#[cfg(not(feature = "dist"))]
pub const VERSION: &str = env!("CARGO_PKG_VERSION");

/// Why a release build cannot use its installed files.
#[derive(Debug)]
pub enum InstallError {
    /// The compiler binary's path cannot be resolved.
    Exe { exe: PathBuf, error: io::Error },
    /// The binary does not sit two folders below a prefix.
    Layout { exe: PathBuf },
    /// The release file cannot be read.
    Release { file: PathBuf, error: io::Error },
    /// The release file names a different release than the compiler's.
    Mismatch {
        file: PathBuf,
        compiler: String,
        installed: String,
    },
    /// The release's notices for built programs cannot be read.
    Notices { file: PathBuf, error: io::Error },
    /// A development build has no notices for built programs; only `just dist` writes them.
    NoNotices,
}

impl fmt::Display for InstallError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            InstallError::Exe { exe, error } => {
                write!(
                    f,
                    "cannot resolve the compiler's path {}: {error}",
                    exe.display()
                )
            }
            InstallError::Layout { exe } => write!(
                f,
                "{} is not in a <prefix>/bin folder, so its library folder <prefix>/lib/brolgac \
                 cannot be found; pass --stdlib and --runtime",
                exe.display()
            ),
            InstallError::Release { file, error } => write!(
                f,
                "cannot read {}: {error}. The compiler looks for its library and runtime in \
                 <prefix>/lib/brolgac beside <prefix>/bin; reinstall, or pass --stdlib and \
                 --runtime",
                file.display()
            ),
            InstallError::Mismatch {
                file,
                compiler,
                installed,
            } => write!(
                f,
                "{} is from release {installed}, but this compiler is release {compiler}; \
                 install the compiler and its library folder from the same archive",
                file.display()
            ),
            InstallError::Notices { file, error } => write!(
                f,
                "cannot read {}: {error}. A release keeps the notices for built programs in \
                 <prefix>/share/doc/brolgac; reinstall from the archive",
                file.display()
            ),
            InstallError::NoNotices => write!(
                f,
                "a development build carries no notices for built programs; `just dist` writes \
                 them into a release archive as share/doc/brolgac/{PROGRAM_NOTICES_FILE}"
            ),
        }
    }
}

impl std::error::Error for InstallError {}

/// The library folder of the release whose binary is `exe`: `<prefix>/lib/brolgac` for
/// `<prefix>/bin/brolgac`. Symlinks to the binary are resolved first, because on some platforms
/// the running binary's path is the one it was started by.
pub fn lib_dir(exe: &Path) -> Result<PathBuf, InstallError> {
    let resolved = exe.canonicalize().map_err(|error| InstallError::Exe {
        exe: exe.to_owned(),
        error,
    })?;
    let prefix = resolved.ancestors().nth(2).ok_or(InstallError::Layout {
        exe: resolved.clone(),
    })?;
    Ok(prefix.join("lib").join("brolgac"))
}

/// The documentation folder of the release whose binary is `exe`: `<prefix>/share/doc/brolgac`
/// for `<prefix>/bin/brolgac`.
pub fn doc_dir(exe: &Path) -> Result<PathBuf, InstallError> {
    let lib = lib_dir(exe)?;
    let prefix = lib
        .ancestors()
        .nth(2)
        .expect("the library folder is <prefix>/lib/brolgac");
    Ok(prefix.join("share").join("doc").join("brolgac"))
}

/// Checks that `lib_dir`'s release file names `release`. The file is one line, the release id.
pub fn check_release(lib_dir: &Path, release: &str) -> Result<(), InstallError> {
    let file = lib_dir.join(RELEASE_FILE);
    let text = fs::read_to_string(&file).map_err(|error| InstallError::Release {
        file: file.clone(),
        error,
    })?;
    let installed = text.strip_suffix('\n').unwrap_or(&text);
    if installed == release {
        Ok(())
    } else {
        Err(InstallError::Mismatch {
            file,
            compiler: release.to_owned(),
            installed: installed.to_owned(),
        })
    }
}

/// The folder holding the default `stdlib` library folder and `libbrolga_rt.a`: the binary's
/// own folder.
#[cfg(not(feature = "dist"))]
pub fn files_dir(exe: &Path) -> Result<PathBuf, InstallError> {
    Ok(exe
        .parent()
        .expect("the compiler binary sits in a folder")
        .to_owned())
}

/// The folder holding the default `stdlib` library folder and `libbrolga_rt.a`: the release's
/// library folder, after checking it belongs to this compiler's release.
#[cfg(feature = "dist")]
pub fn files_dir(exe: &Path) -> Result<PathBuf, InstallError> {
    let dir = lib_dir(exe)?;
    check_release(&dir, RELEASE_ID)?;
    Ok(dir)
}

/// What `--notices` prints. A development build has no notices to print.
#[cfg(not(feature = "dist"))]
pub fn notices_text(_exe: &Path) -> Result<String, InstallError> {
    Err(InstallError::NoNotices)
}

/// What `--notices` prints: the release's notices for built programs, as written.
#[cfg(feature = "dist")]
pub fn notices_text(exe: &Path) -> Result<String, InstallError> {
    let file = doc_dir(exe)?.join(PROGRAM_NOTICES_FILE);
    fs::read_to_string(&file).map_err(|error| InstallError::Notices { file, error })
}

/// What `--version` prints.
#[cfg(not(feature = "dist"))]
pub fn version_text(_exe: &Path) -> String {
    format!("brolgac {VERSION}")
}

/// What `--version` prints: the release id, the JDK that built the release's library, and
/// whether the library's index matches this compiler.
#[cfg(feature = "dist")]
pub fn version_text(exe: &Path) -> String {
    let library = match lib_dir(exe) {
        Ok(dir) => format!(
            "{}\n{}",
            build_jdk_line(&dir),
            index_line(&dir.join("stdlib"))
        ),
        Err(e) => format!("standard library: {e}"),
    };
    format!("brolgac {VERSION}\n{library}")
}

/// The line saying whether the library index in `stdlib` matches this compiler, or why not.
#[cfg(feature = "dist")]
fn index_line(stdlib: &Path) -> String {
    match brolga_frontend::index::LibraryIndex::open(stdlib) {
        Ok(_) => "standard library index matches this compiler".to_owned(),
        Err(e) => format!("standard library: {e}"),
    }
}

/// The line naming the JDK that built the library in `lib_dir`, or why it cannot be read.
pub fn build_jdk_line(lib_dir: &Path) -> String {
    let file = lib_dir.join(BUILD_JDK_FILE);
    match fs::read_to_string(&file) {
        Ok(text) => format!(
            "standard library built with JDK {}; java.version reports it",
            text.trim_end()
        ),
        Err(e) => format!("standard library: cannot read {}: {e}", file.display()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::os::unix::fs::symlink;

    /// `<root>/<rel>`, created as an empty file with its folders.
    fn touch(root: &Path, rel: &str) -> PathBuf {
        let path = root.join(rel);
        fs::create_dir_all(path.parent().unwrap()).unwrap();
        fs::write(&path, "").unwrap();
        path
    }

    #[test]
    fn lib_dir_is_two_folders_up() {
        let tmp = tempfile::tempdir().unwrap();
        let root = tmp.path().canonicalize().unwrap();
        let exe = touch(&root, "opt/brolgac/bin/brolgac");
        assert_eq!(lib_dir(&exe).unwrap(), root.join("opt/brolgac/lib/brolgac"));
    }

    /// The path a binary was started by may be a symlink in another prefix, as `current_exe`
    /// returns on platforms without `/proc`. The library folder is the target's.
    #[test]
    fn lib_dir_follows_symlinks_to_the_binary() {
        let tmp = tempfile::tempdir().unwrap();
        let root = tmp.path().canonicalize().unwrap();
        touch(&root, "opt/brolgac/bin/brolgac");
        fs::create_dir_all(root.join("usr/local/bin")).unwrap();
        let absolute = root.join("usr/local/bin/brolgac");
        symlink(root.join("opt/brolgac/bin/brolgac"), &absolute).unwrap();
        let relative = root.join("usr/local/bin/brolgac-rel");
        symlink("../../../opt/brolgac/bin/brolgac", &relative).unwrap();
        // A symlinked prefix folder, as when /opt/brolgac links to a versioned folder.
        symlink(root.join("opt/brolgac"), root.join("opt/current")).unwrap();
        let through_folder = root.join("opt/current/bin/brolgac");

        let expected = root.join("opt/brolgac/lib/brolgac");
        for exe in [&absolute, &relative, &through_folder] {
            assert_eq!(lib_dir(exe).unwrap(), expected, "{}", exe.display());
        }
    }

    #[test]
    fn doc_dir_is_share_doc_under_the_prefix() {
        let tmp = tempfile::tempdir().unwrap();
        let root = tmp.path().canonicalize().unwrap();
        let exe = touch(&root, "opt/brolgac/bin/brolgac");
        assert_eq!(
            doc_dir(&exe).unwrap(),
            root.join("opt/brolgac/share/doc/brolgac")
        );
    }

    #[test]
    fn lib_dir_errors_without_a_prefix() {
        assert!(matches!(
            lib_dir(Path::new("/")),
            Err(InstallError::Layout { .. })
        ));
        let tmp = tempfile::tempdir().unwrap();
        let missing = tmp.path().join("bin/brolgac");
        assert!(matches!(lib_dir(&missing), Err(InstallError::Exe { .. })));
    }

    #[test]
    fn release_file_must_name_the_compiler_release() {
        let tmp = tempfile::tempdir().unwrap();
        let dir = tmp.path();
        let err = check_release(dir, "0.1.0+abc").unwrap_err();
        assert!(matches!(err, InstallError::Release { .. }), "{err}");

        fs::write(dir.join(RELEASE_FILE), "0.1.0+abc\n").unwrap();
        check_release(dir, "0.1.0+abc").unwrap();
        fs::write(dir.join(RELEASE_FILE), "0.1.0+abc").unwrap();
        check_release(dir, "0.1.0+abc").unwrap();

        fs::write(dir.join(RELEASE_FILE), "0.1.0+def\n").unwrap();
        let err = check_release(dir, "0.1.0+abc").unwrap_err();
        let message = err.to_string();
        assert!(
            message.contains("release 0.1.0+def") && message.contains("release 0.1.0+abc"),
            "{message}"
        );
    }

    #[test]
    fn build_jdk_line_names_the_jdk_or_the_missing_file() {
        let tmp = tempfile::tempdir().unwrap();
        let dir = tmp.path();
        let missing = build_jdk_line(dir);
        assert!(
            missing.contains("cannot read") && missing.contains(BUILD_JDK_FILE),
            "{missing}"
        );
        fs::write(dir.join(BUILD_JDK_FILE), "25.0.5.1\n").unwrap();
        assert_eq!(
            build_jdk_line(dir),
            "standard library built with JDK 25.0.5.1; java.version reports it"
        );
    }
}

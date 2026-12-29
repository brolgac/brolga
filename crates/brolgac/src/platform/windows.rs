//! Windows: COFF objects. Another system links them for x86-64 with MinGW-w64's GCC driver and
//! GNU ld, and for aarch64 with llvm-mingw's Clang driver and LLD. On Windows, which is x86-64,
//! the linker is LLD, which comes with brolgac together with the C runtime's objects and
//! libraries, so that nothing has to be installed.

use std::{
    collections::BTreeMap,
    ffi::OsString,
    io,
    path::{Path, PathBuf},
    process::Command,
};

use cranelift_module::DataDescription;
use cranelift_object::object::{self, BinaryFormat};

use super::{Link, Platform, Target};
use crate::{CompilerError, Symbols, install, project};

pub(crate) struct Windows;

/// Holds the settings record. An image's section header keeps eight bytes of a name, and a
/// stripped program has no string table for a longer one.
const SETTINGS_SECTION: &str = ".brolga";

/// The main thread's stack. Windows fixes it when the program starts, so it holds the largest
/// stack a program may ask for without the linker's help: the default stack and the runtime's
/// reserve fit eight times over.
const STACK_BYTES: u64 = 16 * 1024 * 1024;

/// The folder of the linker and of what it links in every program, beside the runtime.
const LINK_FOLDER: &str = "windows-link";

/// The libraries of the C runtime and of Windows that Rust's standard library and the runtime
/// call. LLD reads each once and finds what one needs of another whatever their order.
/// `scripts/windows_link.py` puts them in the folder.
const LIBRARIES: [&str; 9] = [
    "unwind", "mingw32", "mingwex", "msvcrt", "kernel32", "advapi32", "ntdll", "ws2_32", "userenv",
];

/// The arguments of the LLD in `folder` for `link`. They are what the GCC driver would give a
/// linker for a static program, with those of [`Windows::link_arguments`].
fn lld_arguments(folder: &Path, link: &Link<'_>) -> Vec<OsString> {
    let mut search = OsString::from("-L");
    search.push(folder);
    let mut arguments: Vec<OsString> = vec![
        "-flavor".into(),
        "gnu".into(),
        "-m".into(),
        "i386pep".into(),
        "-Bstatic".into(),
        folder.join("crt2.o").into(),
        search,
        link.object.into(),
        link.runtime.into(),
        "-o".into(),
        link.output.into(),
        "--gc-sections".into(),
        format!("--undefined={}", project::RECORD_SYMBOL).into(),
        "--stack".into(),
        STACK_BYTES.to_string().into(),
        "--no-insert-timestamp".into(),
    ];
    match link.symbols {
        Symbols::Stripped => arguments.push("--strip-all".into()),
        Symbols::Kept => {}
    }
    arguments.extend(LIBRARIES.map(|library| format!("-l{library}").into()));
    arguments
}

impl Platform for Windows {
    fn without_sockets(&self) -> Option<&'static str> {
        Some("Windows")
    }

    fn composes_file_names(&self) -> bool {
        false
    }

    fn binary_format(&self) -> BinaryFormat {
        BinaryFormat::Coff
    }

    fn settings_section(&self) -> &'static str {
        SETTINGS_SECTION
    }

    fn place_settings_record(&self, record: &mut DataDescription) {
        record.set_custom_section(SETTINGS_SECTION);
    }

    fn code_section(&self) -> &'static str {
        ".text"
    }

    fn finish_object(&self, _object: &mut object::write::Object<'static>) {}

    fn linker(&self) -> &'static str {
        match super::selected() {
            Target::WindowsArm64 => "aarch64-w64-mingw32-clang",
            Target::WindowsX64 | Target::Host => "x86_64-w64-mingw32-gcc",
        }
    }

    fn link_command(&self, link: &Link<'_>) -> Result<Command, CompilerError> {
        if !cfg!(windows) {
            let mut command = Command::new(self.linker());
            command.args(self.link_arguments(link));
            return Ok(command);
        }
        let exe = std::env::current_exe().expect("the running binary has a path");
        let folder = install::files_dir(&exe)
            .map_err(|e| CompilerError::Linker(e.to_string()))?
            .join(LINK_FOLDER);
        let mut command = Command::new(folder.join("rust-lld.exe"));
        command.args(lld_arguments(&folder, link));
        Ok(command)
    }

    /// GNU ld drops unreferenced sections of a COFF object as it does of an ELF one, and each
    /// function has its own section. The libraries after the runtime are the Windows ones that
    /// Rust's standard library and the runtime call. `-static` leaves the program needing no
    /// MinGW library at run time. Windows loads the program at an address it picks for each run
    /// when the linker can be trusted with that.
    fn link_arguments(&self, link: &Link<'_>) -> Vec<OsString> {
        let mut arguments: Vec<OsString> = vec![
            link.object.into(),
            link.runtime.into(),
            "-o".into(),
            link.output.into(),
            "-static".into(),
            "-Wl,--gc-sections".into(),
            format!("-Wl,--undefined={}", project::RECORD_SYMBOL).into(),
            format!("-Wl,--stack,{STACK_BYTES}").into(),
            // Two builds of one program have the same bytes.
            "-Wl,--no-insert-timestamp".into(),
        ];
        if !places_thread_locals(&linker_version(self.linker())) {
            // The executable loads where it was linked for.
            arguments.push("-Wl,--disable-dynamicbase,--disable-reloc-section".into());
        }
        match link.symbols {
            Symbols::Stripped => arguments.push("-Wl,--strip-all".into()),
            Symbols::Kept => {}
        }
        arguments.extend(
            [
                "-lkernel32",
                "-ladvapi32",
                "-lntdll",
                "-luserenv",
                "-lws2_32",
                "-ldbghelp",
            ]
            .map(OsString::from),
        );
        arguments
    }

    fn listable_object(&self, object: &Path, _copy: &Path) -> io::Result<PathBuf> {
        Ok(object.to_owned())
    }

    /// Every function's section has one name, so the linker's list of what it drops names no
    /// function, and none is reported.
    fn dropped_functions(
        &self,
        _functions: &BTreeMap<String, u64>,
        _printed: &str,
        _listing: &Path,
    ) -> Result<Vec<String>, CompilerError> {
        Ok(Vec::new())
    }

    fn linker_not_started(&self, error: &io::Error) -> CompilerError {
        if cfg!(windows) {
            return CompilerError::Linker(format!(
                "cannot run the linker that comes with brolgac, {LINK_FOLDER}\\rust-lld.exe: \
                 {error}. Reinstall brolgac from its archive"
            ));
        }
        let install = match super::selected() {
            Target::WindowsArm64 => "it is part of llvm-mingw; put that toolchain's `bin` on PATH",
            Target::WindowsX64 | Target::Host => {
                "on Debian or Ubuntu, install the package mingw-w64"
            }
        };
        CompilerError::Linker(format!(
            "cannot run the C compiler `{}`: {error}. brolgac links with it; {install}",
            self.linker()
        ))
    }

    fn explain_link_failure(&self, printed: &str) -> String {
        printed.to_owned()
    }
}

/// The first GNU ld whose programs keep their thread-local variables when Windows moves them.
const THREAD_LOCALS_PLACED: (u32, u32) = (2, 44);

/// What the linker that `driver` runs prints about its version, or nothing when it cannot be
/// asked. The link that follows reports a driver that does not start.
fn linker_version(driver: &str) -> String {
    Command::new(driver)
        .arg("-Wl,--version")
        .output()
        .map(|output| String::from_utf8_lossy(&output.stdout).into_owned())
        .unwrap_or_default()
}

/// Whether a program from the linker that printed `version` runs at any address. The runtime's
/// thread-local variables are found by their offsets in a block. An older GNU ld lists each
/// offset among the addresses that a move of the image changes, so a moved program reads its
/// thread-local variables from the wrong place. A linker that is not recognized counts as one
/// of those.
fn places_thread_locals(version: &str) -> bool {
    version.lines().any(|line| {
        if line.starts_with("LLD ") {
            return true;
        }
        let Some(number) = line
            .strip_prefix("GNU ld ")
            .and_then(|rest| rest.split_whitespace().last())
        else {
            return false;
        };
        let mut parts = number.split('.').map(str::parse::<u32>);
        match (parts.next(), parts.next()) {
            (Some(Ok(major)), Some(Ok(minor))) => (major, minor) >= THREAD_LOCALS_PLACED,
            _ => false,
        }
    })
}

#[cfg(test)]
mod tests {
    use super::places_thread_locals;

    #[test]
    fn gnu_ld_places_thread_locals_from_2_44() {
        assert!(!places_thread_locals(
            "GNU ld (GNU Binutils) 2.41.90.20240122\nCopyright (C) 2024\n"
        ));
        assert!(!places_thread_locals(
            "GNU ld (GNU Binutils for Ubuntu) 2.43.1\n"
        ));
        assert!(places_thread_locals("GNU ld (GNU Binutils) 2.44\n"));
        assert!(places_thread_locals(
            "GNU ld (GNU Binutils) 2.45.90.20260105\n"
        ));
        assert!(places_thread_locals("GNU ld (GNU Binutils) 3.0\n"));
    }

    #[test]
    fn lld_places_thread_locals() {
        assert!(places_thread_locals(
            "LLD 21.0.0 (compatible with GNU linkers)\n"
        ));
    }

    #[test]
    fn an_unrecognized_linker_does_not_place_thread_locals() {
        assert!(!places_thread_locals(""));
        assert!(!places_thread_locals("GNU ld (GNU Binutils) trunk\n"));
        assert!(!places_thread_locals(
            "mold 2.40.4 (compatible with GNU ld)\n"
        ));
    }
}

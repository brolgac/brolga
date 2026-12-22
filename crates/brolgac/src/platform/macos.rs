//! macOS: Mach-O objects, linked by Apple's linker through `cc`.
//!
//! A Mach-O object has one section of code, and the linker divides it at each symbol. So
//! `-dead_strip` drops single functions and data objects with no section of their own.

use std::{
    collections::BTreeMap,
    ffi::OsString,
    io,
    path::{Path, PathBuf},
};

use cranelift_module::DataDescription;
use cranelift_object::object::{self, BinaryFormat, macho};
use rustc_hash::FxHashSet;

use super::{Link, Platform};
use crate::{CompilerError, Symbols};

pub(crate) struct MacOs;

/// The oldest macOS a built program runs on.
const MINIMUM_MAJOR: u16 = 15;

/// Holds the settings record. A Mach-O section name has at most 16 bytes.
const SETTINGS_SECTION: &str = "__brolgasettings";

impl Platform for MacOs {
    fn binary_format(&self) -> BinaryFormat {
        BinaryFormat::MachO
    }

    fn settings_section(&self) -> &'static str {
        SETTINGS_SECTION
    }

    /// The record's symbol is marked `N_NO_DEAD_STRIP`. Apple's `-u` would fail a link that has
    /// no record.
    fn place_settings_record(&self, record: &mut DataDescription) {
        record.set_custom_section(&format!("__TEXT,{SETTINGS_SECTION}"));
        record.set_used(true);
    }

    fn code_section(&self) -> &'static str {
        "__text"
    }

    /// Sets `LC_BUILD_VERSION`, which tells the linker the system and version an object is for.
    fn finish_object(&self, object: &mut object::write::Object<'static>) {
        let mut version = object::write::MachOBuildVersion::default();
        version.platform = macho::PLATFORM_MACOS;
        version.minos = macho::Version::new(MINIMUM_MAJOR, 0, 0);
        object.set_macho_build_version(version);
    }

    /// Stripping leaves out debug information (`-S`), exports nothing but what the system needs
    /// (`-no_exported_symbols`) and so leaves every other symbol local, which `-x` omits. A
    /// binary with symbols kept still has `-S`, because the debug map would hold paths of the
    /// build machine.
    fn link_arguments(&self, link: &Link<'_>) -> Vec<OsString> {
        let mut arguments: Vec<OsString> = vec![
            link.object.into(),
            link.runtime.into(),
            "-o".into(),
            link.output.into(),
            format!("-mmacos-version-min={MINIMUM_MAJOR}.0").into(),
            "-Wl,-dead_strip".into(),
            // Two Java methods with the same code keep their own addresses, which stack traces
            // tell apart.
            "-Wl,-no_deduplicate".into(),
        ];
        match link.symbols {
            Symbols::Stripped => arguments
                .extend(["-Wl,-S", "-Wl,-x", "-Wl,-no_exported_symbols"].map(OsString::from)),
            Symbols::Kept => arguments.push("-Wl,-S".into()),
        }
        if let Some(listing) = link.listing {
            // `-Wl` would split a path at its commas.
            arguments.extend(["-Xlinker", "-map", "-Xlinker"].map(OsString::from));
            arguments.push(listing.into());
        }
        if link.address_sanitizer {
            arguments.push("-fsanitize=address".into());
        }
        arguments
    }

    fn listable_object(&self, object: &Path, _copy: &Path) -> io::Result<PathBuf> {
        Ok(object.to_owned())
    }

    fn dropped_functions(
        &self,
        functions: &BTreeMap<String, u64>,
        _printed: &str,
        listing: &Path,
    ) -> Result<Vec<String>, CompilerError> {
        // The map quotes string literals of the runtime, which need not be UTF-8.
        let map = std::fs::read(listing)?;
        dropped_in_map(&String::from_utf8_lossy(&map), functions)
    }

    fn missing_linker(&self) -> &'static str {
        "install Apple's Command Line Tools with `xcode-select --install`"
    }

    /// `cc` is there without the Command Line Tools, and then only says that they are missing.
    fn explain_link_failure(&self, printed: &str) -> String {
        let no_tools = [
            "no developer tools were found",
            "invalid active developer path",
        ]
        .iter()
        .any(|said| printed.contains(said));
        if no_tools {
            format!(
                "Apple's Command Line Tools are missing; install them with \
                 `xcode-select --install`\n{printed}"
            )
        } else {
            printed.to_owned()
        }
    }
}

/// The functions that a `-map` file lists under `# Dead Stripped Symbols:`. Each function must
/// be listed there or under `# Symbols:`, so that a map this does not understand is an error
/// rather than a wrong answer.
fn dropped_in_map(
    map: &str,
    functions: &BTreeMap<String, u64>,
) -> Result<Vec<String>, CompilerError> {
    let mut kept = FxHashSet::default();
    let mut dead = FxHashSet::default();
    let mut heading = "";
    for line in map.lines() {
        if line.starts_with("# ") && line.ends_with(':') {
            heading = line;
            continue;
        }
        // `address size [file] name`, where a dropped symbol has `<<dead>>` for its address.
        let Some((_, name)) = line.split_once("] ") else {
            continue;
        };
        // Mach-O puts `_` before every symbol.
        let Some(symbol) = name.strip_prefix('_') else {
            continue;
        };
        match heading {
            "# Symbols:" => kept.insert(symbol),
            "# Dead Stripped Symbols:" => dead.insert(symbol),
            _ => false,
        };
    }
    if let Some(missing) = functions
        .keys()
        .find(|f| !kept.contains(f.as_str()) && !dead.contains(f.as_str()))
    {
        return Err(CompilerError::Linker(format!(
            "cannot tell which functions the link dropped: the linker's map does not list \
             `_{missing}`"
        )));
    }
    Ok(functions
        .keys()
        .filter(|f| dead.contains(f.as_str()))
        .cloned()
        .collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn arguments(symbols: Symbols, listing: bool, address_sanitizer: bool) -> Vec<OsString> {
        MacOs.link_arguments(&Link {
            object: Path::new("/tmp/brolgac-link-o/object.o"),
            runtime: Path::new("/lib/libbrolga_rt.a"),
            output: Path::new("/tmp/brolgac-link-x/executable"),
            symbols,
            listing: listing.then_some(Path::new("/tmp/a,b/listing")),
            address_sanitizer,
        })
    }

    #[test]
    fn a_stripped_build_has_these_arguments_in_this_order() {
        assert_eq!(
            arguments(Symbols::Stripped, false, false),
            [
                "/tmp/brolgac-link-o/object.o",
                "/lib/libbrolga_rt.a",
                "-o",
                "/tmp/brolgac-link-x/executable",
                "-mmacos-version-min=15.0",
                "-Wl,-dead_strip",
                "-Wl,-no_deduplicate",
                "-Wl,-S",
                "-Wl,-x",
                "-Wl,-no_exported_symbols",
            ]
        );
    }

    #[test]
    fn kept_symbols_a_listing_and_the_sanitizer_have_their_own_arguments() {
        assert_eq!(
            arguments(Symbols::Kept, true, true),
            [
                "/tmp/brolgac-link-o/object.o",
                "/lib/libbrolga_rt.a",
                "-o",
                "/tmp/brolgac-link-x/executable",
                "-mmacos-version-min=15.0",
                "-Wl,-dead_strip",
                "-Wl,-no_deduplicate",
                "-Wl,-S",
                "-Xlinker",
                "-map",
                "-Xlinker",
                "/tmp/a,b/listing",
                "-fsanitize=address",
            ]
        );
    }

    /// The layout `ld64` writes for `-map` with `-dead_strip`.
    const MAP: &str = "# Path: /tmp/executable\n\
                       # Arch: arm64\n\
                       # Object files:\n\
                       [  0] linker synthesized\n\
                       [  1] /tmp/object.o\n\
                       # Sections:\n\
                       # Address\tSize    \tSegment\tSection\n\
                       0x100000340\t0x00000010\t__TEXT\t__text\n\
                       # Symbols:\n\
                       # Address\tSize    \tFile  Name\n\
                       0x100000340\t0x00000008\t[  1] _main\n\
                       0x100000348\t0x00000008\t[  1] _jm_kept\n\
                       \n\
                       # Dead Stripped Symbols:\n\
                       #        \tSize    \tFile  Name\n\
                       <<dead>> \t0x00000010\t[  1] _jm_dropped\n\
                       <<dead>> \t0x00000010\t[  1] _not_a_function\n";

    fn functions(symbols: &[&str]) -> BTreeMap<String, u64> {
        symbols.iter().map(|s| ((*s).to_owned(), 8)).collect()
    }

    #[test]
    fn the_map_names_the_functions_the_link_dropped() {
        let dropped = dropped_in_map(MAP, &functions(&["jm_dropped", "jm_kept"])).expect("a map");
        assert_eq!(dropped, ["jm_dropped"]);
    }

    #[test]
    fn a_map_that_does_not_list_a_function_is_an_error() {
        for map in [MAP, "a map in another layout\n"] {
            let error = dropped_in_map(map, &functions(&["jm_absent"]))
                .expect_err("the function is not listed")
                .to_string();
            assert!(error.contains("does not list `_jm_absent`"), "{error}");
        }
    }

    #[test]
    fn a_link_without_the_tools_says_how_to_install_them() {
        let shim = "xcode-select: note: no developer tools were found, requesting install.\n";
        let explained = MacOs.explain_link_failure(shim);
        assert!(explained.starts_with("Apple's Command Line Tools are missing"));
        assert!(explained.ends_with(shim));
        let other = "Undefined symbols for architecture arm64\n";
        assert_eq!(MacOs.explain_link_failure(other), other);
    }
}

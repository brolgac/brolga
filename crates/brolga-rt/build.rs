//! Unpacks the committed zone table, which `scripts/tz_tables.py` writes gzip-compressed, into
//! `OUT_DIR` for `zone_table.rs` to include.

use std::io::Read;
use std::path::PathBuf;

fn main() {
    // The waits of macOS, on macOS and in the tests that run them on Linux.
    println!("cargo::rustc-check-cfg=cfg(macos_waits)");
    let target = std::env::var("CARGO_CFG_TARGET_OS").expect("cargo sets the target");
    let tested = std::env::var_os("CARGO_FEATURE_TEST_MACOS_WAITS").is_some();
    // `PROFILE` is `release` for the release profile and every profile that inherits it.
    let released = std::env::var("PROFILE").expect("cargo sets the profile") == "release";
    assert!(
        !(tested && released),
        "the feature test-macos-waits is for tests, and is not built in the release profile"
    );
    if target == "macos" || tested {
        println!("cargo::rustc-cfg=macos_waits");
    }

    let source = "data/tzdb.bin.gz";
    println!("cargo::rerun-if-changed={source}");
    println!("cargo::rerun-if-changed=build.rs");
    let file = std::fs::File::open(source).expect("data/tzdb.bin.gz is committed");
    let mut raw = Vec::new();
    flate2::read::GzDecoder::new(file)
        .read_to_end(&mut raw)
        .expect("data/tzdb.bin.gz is a gzip file");
    let out = PathBuf::from(std::env::var_os("OUT_DIR").expect("cargo sets OUT_DIR"));
    std::fs::write(out.join("tzdb.bin"), raw).expect("OUT_DIR is writable");
}

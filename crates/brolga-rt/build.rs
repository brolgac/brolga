//! Unpacks the committed zone table, which `scripts/tz_tables.py` writes gzip-compressed, into
//! `OUT_DIR` for `zone_table.rs` to include.

use std::io::Read;
use std::path::PathBuf;

fn main() {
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

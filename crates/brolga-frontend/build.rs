//! Writes the compiler key into `OUT_DIR/compiler_key.rs`. The key is a SHA-256 over this
//! crate's manifest and sources and the locked `ristretto_classfile` package, which together
//! define how class facts are extracted and how the library index encodes them. A library index
//! records the key of the compiler that wrote it, and a compiler with another key refuses it.
//! The key holds no path, so a release keeps its key when its archive moves.

use std::fs;
use std::path::{Path, PathBuf};

use sha2::{Digest, Sha256};

/// The parser the facts are read with.
const PARSER: &str = "ristretto_classfile";

fn main() {
    let manifest_dir =
        PathBuf::from(std::env::var_os("CARGO_MANIFEST_DIR").expect("cargo sets it"));
    let lock = manifest_dir.join("../../Cargo.lock");
    println!("cargo::rerun-if-changed=build.rs");
    println!("cargo::rerun-if-changed=Cargo.toml");
    println!("cargo::rerun-if-changed=src");
    println!("cargo::rerun-if-changed=../../Cargo.lock");

    let mut files = vec![
        manifest_dir.join("build.rs"),
        manifest_dir.join("Cargo.toml"),
    ];
    let mut sources = Vec::new();
    collect(&manifest_dir.join("src"), &mut sources);
    sources.sort();
    files.extend(sources);

    let mut hash = Sha256::new();
    for file in &files {
        let relative = file
            .strip_prefix(&manifest_dir)
            .expect("collected under the crate")
            .to_str()
            .expect("source paths are UTF-8");
        field(&mut hash, relative.as_bytes());
        field(
            &mut hash,
            &fs::read(file).expect("a source file is readable"),
        );
    }
    let lock_text = fs::read_to_string(&lock).expect("the workspace has a Cargo.lock");
    field(&mut hash, locked_package(&lock_text, PARSER).as_bytes());

    let bytes: Vec<String> = hash
        .finalize()
        .iter()
        .map(|b| format!("0x{b:02x}"))
        .collect();
    let out = PathBuf::from(std::env::var_os("OUT_DIR").expect("cargo sets OUT_DIR"));
    fs::write(
        out.join("compiler_key.rs"),
        format!("[{}]\n", bytes.join(", ")),
    )
    .expect("OUT_DIR is writable");
}

/// Adds a length-prefixed field, so no two field lists hash alike.
fn field(hash: &mut Sha256, bytes: &[u8]) {
    hash.update((bytes.len() as u64).to_le_bytes());
    hash.update(bytes);
}

fn collect(dir: &Path, out: &mut Vec<PathBuf>) {
    for entry in fs::read_dir(dir).expect("the source folder is readable") {
        let path = entry.expect("a source folder entry is readable").path();
        if path.is_dir() {
            collect(&path, out);
        } else {
            out.push(path);
        }
    }
}

/// The one `[[package]]` entry of `lock` named `name`.
fn locked_package<'a>(lock: &'a str, name: &str) -> &'a str {
    let header = format!("name = \"{name}\"\n");
    let mut found = lock
        .split("[[package]]\n")
        .filter(|entry| entry.starts_with(&header));
    let entry = found
        .next()
        .unwrap_or_else(|| panic!("Cargo.lock has no {name} package"));
    assert!(found.next().is_none(), "Cargo.lock locks {name} twice");
    entry
}

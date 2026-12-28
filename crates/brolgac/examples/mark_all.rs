//! Builds a program with every method judged as if it were marked `@NoAllocation`, with the
//! optimizer off and proof checks trapping, for `tests/manual/no_allocation_mark_all.py`. No
//! option of the compiler does this.
//!
//! Arguments: the standard library's folder, the runtime library, the program's class folder,
//! its main class and the executable to write. Prints how many marks held.

use std::{
    cell::Cell,
    env, fs,
    path::{Path, PathBuf},
    process::ExitCode,
};

use brolgac::{OptConfig, ProofChecks, testing};

fn class_files(dir: &Path, out: &mut Vec<PathBuf>) {
    for entry in fs::read_dir(dir).expect("a class folder is readable") {
        let path = entry.expect("a folder entry is readable").path();
        if path.is_dir() {
            class_files(&path, out);
        } else if path.extension().is_some_and(|e| e == "class") {
            out.push(path);
        }
    }
}

fn classes(dir: &str) -> Vec<Vec<u8>> {
    let mut paths = Vec::new();
    class_files(Path::new(dir), &mut paths);
    paths.sort();
    paths
        .iter()
        .map(|path| fs::read(path).expect("a class file is readable"))
        .collect()
}

fn main() -> ExitCode {
    let args: Vec<String> = env::args().skip(1).collect();
    let [stdlib, runtime, program, entry, executable] = args.as_slice() else {
        eprintln!("usage: mark_all STDLIB RUNTIME CLASSES MAIN EXECUTABLE");
        return ExitCode::from(2);
    };
    let mut binaries = classes(stdlib);
    binaries.extend(classes(program));
    let held = Cell::new(0);
    let built = testing::compile_program_removing(
        &binaries,
        entry,
        Path::new(runtime),
        Path::new(executable),
        OptConfig {
            proof_checks: ProofChecks::Trap,
            ..OptConfig::disabled()
        },
        testing::WrongAnalysis {
            every_method_marked: Some(&held),
            ..Default::default()
        },
    );
    match built {
        Ok(_) => {
            println!("held {}", held.get());
            ExitCode::SUCCESS
        }
        Err(error) => {
            eprintln!("{error}");
            ExitCode::FAILURE
        }
    }
}

//! Compiles a program from the class files of a library folder and its own, as the differential
//! tests do, without the library's index: its classes may be changed ones, and the program's own
//! may be in the library's reserved package. For tests/tls/mutate.py.
//!
//! link_with_library LIBRARY CLASSES ENTRY RUNTIME OUTPUT

use std::path::{Path, PathBuf};
use std::process::ExitCode;

use brolgac::{OptConfig, compile_program_to_executable_with_opts};

/// Every class file below `folder`, in the order of their paths.
fn classes(folder: &Path) -> Vec<PathBuf> {
    let mut found = Vec::new();
    let mut folders = vec![folder.to_owned()];
    while let Some(folder) = folders.pop() {
        for entry in std::fs::read_dir(&folder).expect("a folder of classes lists") {
            let path = entry.expect("a folder entry reads").path();
            if path.is_dir() {
                folders.push(path);
            } else if path
                .extension()
                .is_some_and(|extension| extension == "class")
            {
                found.push(path);
            }
        }
    }
    found.sort();
    found
}

fn main() -> ExitCode {
    let arguments: Vec<String> = std::env::args().skip(1).collect();
    let [library, program, entry, runtime, output] = arguments.as_slice() else {
        eprintln!("link_with_library LIBRARY CLASSES ENTRY RUNTIME OUTPUT");
        return ExitCode::from(2);
    };
    let binaries: Vec<Vec<u8>> = [library, program]
        .into_iter()
        .flat_map(|folder| classes(Path::new(folder)))
        .map(|path| std::fs::read(path).expect("a class file reads"))
        .collect();
    let compiled = compile_program_to_executable_with_opts(
        &binaries,
        entry,
        Path::new(runtime),
        Path::new(output),
        OptConfig::default(),
    );
    match compiled {
        Ok(_) => ExitCode::SUCCESS,
        Err(failed) => {
            eprintln!("{failed}");
            ExitCode::FAILURE
        }
    }
}

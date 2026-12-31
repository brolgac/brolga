//! Differential tests: each program is compiled and run, and its output is compared with OpenJDK's.
//!
//! Tests live in the modules below; helpers shared by several of them are in `common`.

mod compile_cache;
mod file_trees;
mod javac_cache;
mod oracle;
mod platform;
mod regex_battery;
mod terminal;
mod test_program;
mod test_stdlib;

#[path = "differential/build.rs"]
mod build;
#[path = "differential/classpath.rs"]
mod classpath;
#[path = "differential/collections.rs"]
mod collections;
#[path = "differential/common.rs"]
mod common;
#[path = "differential/contracts.rs"]
mod contracts;
#[path = "differential/io.rs"]
mod io;
#[path = "differential/language.rs"]
mod language;
#[path = "differential/locale.rs"]
mod locale;
#[path = "differential/null_checks.rs"]
mod null_checks;
#[path = "differential/null_safety.rs"]
mod null_safety;
#[path = "differential/optimizer.rs"]
mod optimizer;
#[path = "differential/programs.rs"]
mod programs;
#[path = "differential/runtime.rs"]
mod runtime;
#[path = "differential/strings.rs"]
mod strings;
#[path = "differential/time.rs"]
mod time;

pub(crate) use common::{
    CachedJavac, ScratchDir, assert_fixture_parity_all_modes, assert_same_output,
    compile_program_to_executable_with_opts, fixtures_dir, run_tool, runtime_staticlib,
    stdlib_classes,
};

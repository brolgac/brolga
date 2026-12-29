//! `scripts/idea.py` writes the IntelliJ project from the same definitions the library build
//! uses. This test runs it and compares its output with the javac run the build makes.

use std::{fs, path::Path, process::Command};

use brolgac::stdlib;
use tempfile::TempDir;

/// The text between `start` and the next `"` in `text`.
fn after<'a>(text: &'a str, start: &str) -> &'a str {
    let begin = text
        .find(start)
        .unwrap_or_else(|| panic!("{start} is missing"))
        + start.len();
    let len = text[begin..].find('"').expect("the value ends");
    &text[begin..begin + len]
}

#[test]
fn idea_project_matches_the_library_build() {
    let workspace = stdlib::workspace_root();
    let scratch = TempDir::new().expect("a scratch folder");
    // The script writes the path without links, and the temporary folder of macOS is behind one.
    let scratch_path = scratch.path().canonicalize().expect("the scratch folder");
    let build_out = scratch_path.join("build");
    let idea = scratch_path.join("idea");
    let generated = scratch_path.join("generated");

    // The build's javac run: its flags, and the `--patch-module` value whose last folder holds the
    // generated class.
    let build = stdlib::javac_command(&workspace, &build_out).expect("the library build prepares");
    let args: Vec<String> = build
        .get_args()
        .map(|arg| arg.to_string_lossy().into_owned())
        .collect();
    let patch_at = args
        .iter()
        .position(|arg| arg == "--patch-module")
        .expect("the build patches a module");
    let flags: Vec<&str> = args[..patch_at]
        .iter()
        .filter(|arg| !arg.starts_with("-J"))
        .map(String::as_str)
        .collect();
    let patch = args[patch_at + 1]
        .strip_prefix("java.base=")
        .expect("the build patches java.base");
    let mut folders: Vec<&str> = patch.split(':').collect();
    let build_generated = folders.pop().expect("the patch has a generated folder");
    // The build has compiled its bindings to C into the output folder. IntelliJ reads their sources.
    let compiled = folders.remove(0);
    assert_eq!(Path::new(compiled), build_out);

    let status = Command::new("python3")
        .arg(workspace.join("scripts/idea.py"))
        .arg("--root")
        .arg(&workspace)
        .arg("--idea")
        .arg(&idea)
        .arg("--generated")
        .arg(&generated)
        .status()
        .expect("python3 runs");
    assert!(status.success(), "scripts/idea.py failed");

    let compiler = fs::read_to_string(idea.join("compiler.xml")).expect("compiler.xml");
    let expected = format!(
        "{} --patch-module java.base={}:{}",
        flags.join(" "),
        folders.join(":"),
        generated.display()
    );
    assert_eq!(after(&compiler, "options=\""), expected);

    let name = workspace
        .file_name()
        .expect("the workspace has a name")
        .to_string_lossy();
    let module = fs::read_to_string(idea.join(format!("{name}.iml"))).expect("the module file");
    for folder in &folders {
        let relative = Path::new(folder)
            .strip_prefix(&workspace)
            .expect("a source root is in the workspace");
        let url = format!("url=\"file://$MODULE_DIR$/{}\"", relative.display());
        assert!(module.contains(&url), "the module lacks {url}");
    }
    let generated_url = format!("url=\"file://{}\"", generated.display());
    assert!(
        module.contains(&generated_url),
        "the module lacks {generated_url}"
    );
    assert_eq!(
        module.matches("<sourceFolder ").count(),
        folders.len() + 1,
        "the module has a source root the build lacks"
    );
    assert!(
        module.find("<orderEntry type=\"sourceFolder\"")
            < module.find("<orderEntry type=\"inheritedJdk\""),
        "the module's sources must come before the JDK"
    );

    let modules = fs::read_to_string(idea.join("modules.xml")).expect("modules.xml");
    assert!(modules.contains(&format!("/.idea/{name}.iml\"")));

    let written =
        fs::read_to_string(generated.join("java/lang/BuildJdk.java")).expect("the generated class");
    let (marker, body) = written
        .split_once('\n')
        .expect("the class has a first line");
    assert!(marker.starts_with("// Written by scripts/idea.py"));
    let built = fs::read_to_string(Path::new(build_generated).join("java/lang/BuildJdk.java"))
        .expect("the build's generated class");
    assert_eq!(body, built);
}

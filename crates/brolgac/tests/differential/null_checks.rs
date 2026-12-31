//! The tests of parameters that `[null-safety] runtime-checks` asks for. The JVM ignores the
//! setting, so it runs a second version of each fixture with the tests written by hand.

use std::{
    fs,
    path::{Path, PathBuf},
    process::Command,
};

use brolgac::{
    OptConfig,
    project::{NullSafetyLevel, NullSafetyTable},
};
use tempfile::TempDir;

use super::common::{
    CachedJavac, Invocation, IrText, assert_class_dir_parity_in, classes_with_stdlib,
    compile_program_to_executable_with_opts, extract_func_ir, javac_command,
    jspecify_annotations_cp, optimizer_runs, runtime_staticlib, stdlib_dir, workspace_root,
};

fn fixture(name: &str) -> String {
    fs::read_to_string(
        workspace_root()
            .join("tests/nullchecks")
            .join(format!("{name}.java")),
    )
    .expect("the fixture reads")
}

/// `source` with each `/*check…:…*/` marker replaced by the calls that the setting stands for.
/// The message of `a=2` is `a`, or with `positions`, `parameter 2`.
fn by_hand(source: &str, positions: bool) -> String {
    let mut parts = source.split("/*check");
    let mut out = parts.next().expect("a split has a first part").to_owned();
    let mut markers = 0;
    for part in parts {
        let (marker, rest) = part.split_once("*/").expect("a marker ends");
        let (kind, names) = marker.split_once(':').expect("a marker names parameters");
        let calls: Vec<String> = names
            .split(',')
            .map(|entry| {
                let (name, position) = entry.split_once('=').unwrap_or((entry, ""));
                let message = if positions {
                    format!("parameter {position}")
                } else {
                    name.to_owned()
                };
                format!("java.util.Objects.requireNonNull({name}, \"{message}\");")
            })
            .collect();
        let calls = calls.join(" ");
        let compact = kind
            .strip_prefix("-compact(")
            .and_then(|record| record.strip_suffix(')'));
        match (kind, compact) {
            ("", _) => out.push_str(&calls),
            ("-super", _) => out.push_str(&format!("{calls} super();")),
            (_, Some(record)) => out.push_str(&format!("{record} {{ {calls} }}")),
            _ => panic!("no marker `check{kind}`"),
        }
        out.push_str(rest);
        markers += 1;
    }
    assert!(markers > 0, "a fixture marks its tests");
    out
}

/// Compiles the class `name` with `source` on top of the annotations.
fn compile(name: &str, source: &str, options: &[&str]) -> TempDir {
    let dir = TempDir::new().expect("a temporary folder");
    let file = dir.path().join(format!("{name}.java"));
    fs::write(&file, source).expect("the source writes");
    let javac = javac_command()
        .args(options)
        .arg("-cp")
        .arg(jspecify_annotations_cp())
        .arg("-d")
        .arg(dir.path())
        .arg(&file)
        .cached_output()
        .expect("javac runs");
    assert!(
        javac.status.success(),
        "{}",
        String::from_utf8_lossy(&javac.stderr)
    );
    dir
}

fn checks() -> NullSafetyTable {
    NullSafetyTable {
        level: NullSafetyLevel::Off,
        packages: None,
        runtime_checks: true,
    }
}

/// Every compiled mode of `name` with the setting prints what the JVM prints of the version
/// written by hand.
fn assert_as_by_hand(name: &str, source: &str, options: &[&str], positions: bool) {
    let marked = compile(name, source, options);
    let hand = compile(name, &by_hand(source, positions), options);
    let table = checks();
    assert_class_dir_parity_in(
        marked.path(),
        name,
        &[Invocation {
            jvm_class_dir: Some(hand.path()),
            null_safety: Some(&table),
            ..Default::default()
        }],
        Default::default(),
        None,
        IrText::Drop,
    );
}

#[test]
fn argument_checks_throw_what_tests_written_by_hand_throw() {
    let name = "ArgumentChecks";
    assert_as_by_hand(name, &fixture(name), &["-g"], false);
}

#[test]
fn a_synchronized_method_tests_its_arguments_inside_its_lock() {
    let name = "ArgumentChecksLocked";
    assert_as_by_hand(name, &fixture(name), &["-g"], false);
}

#[test]
fn generated_code_and_any_librarys_nullable_get_no_test() {
    let name = "ArgumentChecksGenerated";
    assert_as_by_hand(name, &fixture(name), &["-g"], false);
}

#[test]
fn an_argument_is_named_from_the_class_file_or_else_by_its_position() {
    let name = "ArgumentChecksNames";
    let source = fixture(name);
    assert_as_by_hand(name, &source, &[], true);
    assert_as_by_hand(name, &source, &["-g"], false);
    assert_as_by_hand(name, &source, &["-parameters"], false);
}

/// Builds `dir`'s class `entry` with `table` and returns the binary and the optimized IR.
fn build(dir: &Path, entry: &str, table: NullSafetyTable, out: &Path) -> (Vec<u8>, String) {
    let artifacts = compile_program_to_executable_with_opts(
        &classes_with_stdlib(dir),
        entry,
        runtime_staticlib(),
        out,
        OptConfig {
            keep_ir_text: true,
            null_safety: table,
            ..OptConfig::all_enabled()
        },
    )
    .unwrap_or_else(|e| panic!("{entry} compiles: {e}"));
    let ir = artifacts.java_ir().to_owned();
    (fs::read(out).expect("the binary reads"), ir)
}

fn without_checks() -> NullSafetyTable {
    NullSafetyTable {
        runtime_checks: false,
        ..checks()
    }
}

#[test]
fn a_program_with_no_marked_code_has_the_same_bytes_with_the_setting() {
    let source = "public class Unmarked {
        static void say(String s) { System.out.println(s); }
        public static void main(String[] a) { say(null); }
    }";
    let dir = compile("Unmarked", source, &[]);
    let out = TempDir::new().expect("a temporary folder");
    let exe = out.path().join("Unmarked");
    let with = build(dir.path(), "Unmarked", checks(), &exe).0;
    let without = build(dir.path(), "Unmarked", without_checks(), &exe).0;
    assert!(with == without, "the setting changed an unmarked program");
}

#[test]
fn a_test_that_cannot_fail_goes_away_and_costs_no_scalar_replacement() {
    let source = "import org.jspecify.annotations.*;
    @NullMarked public class Proven {
        record Box(Object held) {}
        static int of(Box box) { return box.held().hashCode() & 0; }
        static void keep(Object value) { System.out.println(value != null); }
        @NullUnmarked static Object maybe(int n) { return n > 5 ? null : \"x\"; }
        @NullUnmarked public static void main(String[] args) {
            int sum = 0;
            for (int i = 0; i < 10; i++) sum += of(new Box(\"b\"));
            System.out.println(sum);
            keep(maybe(args.length));
        }
    }";
    let dir = compile("Proven", source, &[]);
    let out = TempDir::new().expect("a temporary folder");
    let ir = build(dir.path(), "Proven", checks(), &out.path().join("Proven")).1;
    if optimizer_runs() {
        let symbol =
            brolga_frontend::mangle_method_symbol("Proven", "main", "([Ljava/lang/String;)V");
        let main = extract_func_ir(&ir, &symbol);
        assert!(
            !main.contains("java.new "),
            "the box is scalar replaced: {main}"
        );
        assert_eq!(
            main.matches("java.null_check ").count(),
            1,
            "only the value that may be null is tested: {main}"
        );
    }
}

#[test]
fn only_the_projects_packages_are_tested() {
    let dir = TempDir::new().expect("a temporary folder");
    let write = |path: &str, text: &str| {
        let path = dir.path().join(path);
        fs::create_dir_all(path.parent().expect("a source has a folder")).expect("a folder");
        fs::write(&path, text).expect("a source writes");
        path
    };
    let sources: Vec<PathBuf> = vec![
        write(
            "app/Main.java",
            "package app; import org.jspecify.annotations.*;
             @NullMarked public class Main {
                 static void own(String s) {}
                 @NullUnmarked public static void main(String[] a) {
                     lib.Library.take(null); System.out.println(\"library returned\");
                     own(null);
                 }
             }",
        ),
        write(
            "lib/Library.java",
            "package lib; import org.jspecify.annotations.*;
             @NullMarked public class Library { public static void take(String s) {} }",
        ),
    ];
    let classes = dir.path().join("classes");
    let javac = javac_command()
        .arg("-cp")
        .arg(jspecify_annotations_cp())
        .arg("-d")
        .arg(&classes)
        .args(&sources)
        .cached_output()
        .expect("javac runs");
    assert!(javac.status.success(), "{javac:?}");
    let exe = dir.path().join("main");
    build(&classes, "app/Main", checks(), &exe);
    let run = Command::new(&exe).output().expect("the program runs");
    let stderr = String::from_utf8_lossy(&run.stderr);
    assert_eq!(String::from_utf8_lossy(&run.stdout), "library returned\n");
    assert!(stderr.contains("app.Main.own"), "{stderr}");
}

/// Runs `brolgac` in `dir` with `brolga.toml` holding `table`.
fn brolgac(dir: &Path, table: &str, arguments: &[&str]) -> std::process::Output {
    fs::write(dir.join("brolga.toml"), format!("[null-safety]\n{table}\n")).expect("writes");
    Command::new(env!("CARGO_BIN_EXE_brolgac"))
        .current_dir(dir)
        .args(["-cp", ".", "--stdlib"])
        .arg(stdlib_dir())
        .arg("--runtime")
        .arg(runtime_staticlib())
        .args(arguments)
        .output()
        .expect("brolgac runs")
}

#[test]
fn the_setting_changes_no_verdict_where_no_contract_catches_a_test() {
    // A dereference that the build refuses, and a method marked `@NoAllocation` that lets the
    // exception of its callee's test leave it.
    let source = "import org.jspecify.annotations.*;
    import brolga.contract.NoAllocation;
    @NullMarked public class Verdict {
        static @Nullable String kept;
        @NoAllocation static void store(String s) { kept = s; }
        static void use(@Nullable String s) { s.length(); }
        public static void main(String[] a) { store(\"x\"); use(null); }
    }";
    let annotation = workspace_root().join("jstdlib/brolga/contract/NoAllocation.java");
    let dir = compile(
        "Verdict",
        source,
        &[annotation.to_str().expect("a UTF-8 path")],
    );
    for level in ["error", "warn", "off"] {
        for arguments in [
            &["--main", "Verdict", "--check"][..],
            &["--check"],
            &["--main", "Verdict", "-o", "out"],
        ] {
            let run = |checks: bool| {
                let table = format!("level = \"{level}\"\nruntime-checks = {checks}");
                let out = brolgac(dir.path(), &table, arguments);
                (out.status.code(), out.stdout, out.stderr)
            };
            assert_eq!(run(true), run(false), "{level} {arguments:?}");
        }
    }
}

/// `@NoAllocation` methods over `store`, which the setting gives a test: `catches` catches what
/// it throws, `leaves` lets it go to a caller without the mark.
fn contracts(catches: bool, store: &str) -> TempDir {
    let mark = if catches { "@NoAllocation" } else { "" };
    let source = format!(
        "import org.jspecify.annotations.*;
         import brolga.contract.NoAllocation;
         @NullMarked public class Contracts {{
             static int n;
             static @Nullable String kept;
             static void store(String s) {{ {store} kept = s; }}
             @NullUnmarked static void hop(String s) {{ store(s); }}
             {mark} static void catches(@Nullable String s) {{
                 try {{ hop(s); }} catch (NullPointerException e) {{ n++; }}
             }}
             @NoAllocation static void leaves(@Nullable String s) {{ hop(s); }}
             @NullUnmarked public static void main(String[] a) {{
                 catches(null);
                 try {{ leaves(null); }} catch (NullPointerException e) {{ n += 10; }}
                 System.out.println(n);
             }}
         }}"
    );
    let annotation = workspace_root().join("jstdlib/brolga/contract/NoAllocation.java");
    compile(
        "Contracts",
        &source,
        &[annotation.to_str().expect("a UTF-8 path")],
    )
}

const BUILD: [&str; 4] = ["--main", "Contracts", "-o", "out"];
const CHECK: [&str; 3] = ["--main", "Contracts", "--check"];
const ON: &str = "level = \"off\"\nruntime-checks = true";
const OFF: &str = "level = \"off\"";

/// What the build and `--check` print where they refuse, or nothing where they accept.
fn refusals(dir: &Path, table: &str) -> [Option<String>; 2] {
    [&BUILD[..], &CHECK[..]].map(|arguments| {
        let out = brolgac(dir, table, arguments);
        let text = [out.stdout, out.stderr].concat();
        (!out.status.success()).then(|| String::from_utf8_lossy(&text).into_owned())
    })
}

#[test]
fn a_contract_that_catches_what_an_inserted_test_throws_is_refused() {
    let dir = contracts(true, "");
    assert_eq!(refusals(dir.path(), OFF), [None, None]);
    for refused in refusals(dir.path(), ON) {
        let text = refused.expect("refused with the setting");
        for part in [
            "Allocation:CaughtException",
            "Contracts.catches",
            "thrown by the test of parameter 1 on entry",
            "a runtime null check, which `runtime-checks = true` under [null-safety]",
        ] {
            assert!(text.contains(part), "no {part:?} in {text}");
        }
        assert!(!text.contains(": Contracts.leaves, line"), "{text}");
    }
    // The same rule refuses a test that the program writes, with or without the setting.
    let written = contracts(true, "java.util.Objects.requireNonNull(s);");
    for table in [OFF, ON] {
        for refused in refusals(written.path(), table) {
            let text = refused.expect("a written test is judged");
            assert!(text.contains("Contracts.catches"), "{text}");
            assert!(!text.contains("runtime-checks"), "{text}");
        }
    }
}

#[test]
fn a_contract_holds_where_an_inserted_test_throws_out_of_it() {
    let dir = contracts(false, "");
    assert_eq!(refusals(dir.path(), ON), [None, None]);
    for proofs in [&[][..], &["--trap-proofs"][..]] {
        let out = brolgac(dir.path(), ON, &[&BUILD[..], proofs].concat());
        assert!(out.status.success(), "{out:?}");
        let run = Command::new(dir.path().join("out"))
            .output()
            .expect("the program runs");
        assert!(run.status.success(), "{proofs:?}: {run:?}");
        assert_eq!(String::from_utf8_lossy(&run.stdout), "11\n");
    }
}

#[test]
fn a_binary_and_an_exception_query_show_the_setting() {
    let dir = contracts(false, "");
    let query = [&CHECK[..], &["--throws=Contracts.leaves"]].concat();
    for (table, on) in [(ON, true), (OFF, false)] {
        assert!(brolgac(dir.path(), table, &BUILD).status.success());
        let record = Command::new(env!("CARGO_BIN_EXE_brolgac"))
            .arg("--settings")
            .arg(dir.path().join("out"))
            .output()
            .expect("brolgac runs");
        let record = String::from_utf8_lossy(&record.stdout);
        assert_eq!(
            record.contains("[null-safety]\nruntime-checks = true\n"),
            on,
            "{record}"
        );
        assert_eq!(record.contains("null-safety"), on, "{record}");

        let out = brolgac(dir.path(), table, &query);
        let report = String::from_utf8_lossy(&out.stdout);
        assert!(out.status.success(), "{out:?}");
        assert_eq!(report.contains("NullPointerException"), on, "{report}");
        assert!(!report.contains("65536"), "{report}");
    }
}

#[test]
fn a_value_that_is_not_true_or_false_is_refused() {
    let dir = TempDir::new().expect("a temporary folder");
    let run = brolgac(dir.path(), "runtime-checks = \"yes\"", &["--check"]);
    let stderr = String::from_utf8_lossy(&run.stderr);
    assert!(!run.status.success(), "{run:?}");
    assert!(
        stderr.contains("brolga.toml") && stderr.contains("expected a boolean"),
        "{stderr}"
    );
}

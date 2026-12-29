//! `@NoAllocation`: which marked methods a build refuses, that every way of compiling agrees,
//! and that the check at run time reports an allocation that the walk let through.

use std::{
    collections::{BTreeMap, BTreeSet},
    fs,
    os::unix::process::{CommandExt, ExitStatusExt},
    path::Path,
    process::{Command, Stdio},
    sync::atomic::Ordering,
};

use brolga_frontend::{Finding, FindingKind};
use brolga_rt::{HeapUse, RuntimeThrows};
use brolgac::{CompilerError, ContractSection, OptConfig, ProofChecks, Verdict};
use tempfile::TempDir;

use super::common::{
    assert_class_dir_parity_all_modes, collect_files_with_ext, fixture, javac_class_dir,
    javac_with_stdlib, join_rethrowing, runtime_staticlib, spawn_in_test, stdlib_classes,
    test_build, under_asan, without_optimizer, workspace_root,
};
use crate::{runtime::CALLBACKS, test_program::TestProgram};

const CASES: &str = include_str!("contracts/Main.java");
const RULES: &str = include_str!("contracts/Rules.java");

/// The cases that the program runs when it is given a case's name.
const REFUSED: [&str; 22] = [
    "objectAllocates",
    "arrayAllocates",
    "varargsAllocates",
    "boxingAllocates",
    "stringAllocates",
    "lambdaAllocates",
    "iteratorAllocates",
    "builderAllocates",
    "initializerAllocates",
    "runtimeAllocates",
    "severalAllocates",
    "interfaceElementAllocates",
    "libraryInitializerAllocates",
    "openKeyAllocates",
    "unknownKeyAllocates",
    "keptMessageAllocates",
    "caughtAllocates",
    "implicitAllocates",
    "finallyAllocates",
    "monitorAllocates",
    "endlessAllocates",
    "Making",
];

fn annotation() -> std::path::PathBuf {
    workspace_root().join("jstdlib/brolga/contract/NoAllocation.java")
}

/// `source` as `Main.java`, compiled with the annotation.
fn compile(source: &str) -> TempDir {
    let folder = TempDir::new().expect("a temporary folder is creatable");
    let file = folder.path().join("Main.java");
    fs::write(&file, source).expect("the source is writable");
    javac_class_dir(&[file, annotation()])
}

fn program_classes(dir: &Path) -> Vec<Vec<u8>> {
    let mut paths = Vec::new();
    collect_files_with_ext(dir, "class", &mut paths);
    paths.sort();
    paths
        .iter()
        .map(|path| fs::read(path).expect("a class file is readable"))
        .collect()
}

fn with_library(dir: &Path) -> Vec<Vec<u8>> {
    let mut classes = stdlib_classes().to_vec();
    classes.extend(program_classes(dir));
    classes
}

/// Each marked method's verdict, and the findings, as `--check` gives them.
fn check(dir: &Path) -> (BTreeMap<String, Verdict>, Vec<Finding>) {
    let report = brolgac::check_reachable_program_bytes_with_stdlib(
        &program_classes(dir),
        stdlib_classes(),
        "Main",
    )
    .expect("the check runs");
    let Some(ContractSection::Checked { methods }) = report.contracts else {
        panic!("the marks are judged: {:?}", report.contracts);
    };
    let verdicts = methods
        .into_iter()
        .map(|contract| (contract.method, contract.verdict))
        .collect();
    let findings = report
        .program_classes
        .into_iter()
        .flat_map(|class| class.methods)
        .flat_map(|method| method.findings)
        .collect();
    (verdicts, findings)
}

fn refusals(classes: &[Vec<u8>], opt: OptConfig) -> Vec<Finding> {
    let folder = TempDir::new().expect("a temporary folder is creatable");
    let built = brolgac::compile_program_to_executable_with_opts(
        classes,
        "Main",
        runtime_staticlib(),
        &folder.path().join("Main"),
        opt,
    );
    match built {
        Err(CompilerError::Unsupported(findings)) => findings,
        other => panic!("the build is refused: {other:?}"),
    }
}

fn refused(method: &str) -> bool {
    method.contains("Allocates") || method.starts_with("Main$Making.")
}

/// The cases without the marks of the lines that `drop` picks.
fn unmarked(drop: impl Fn(&str) -> bool) -> String {
    CASES
        .lines()
        .map(|line| {
            if drop(line) {
                line.replace("@NoAllocation ", "")
            } else {
                line.to_owned()
            }
        })
        .collect::<Vec<_>>()
        .join("\n")
}

fn marked_allocating(line: &str) -> bool {
    line.contains("Allocates(") || line.contains("class Making ")
}

#[test]
fn each_marked_method_gets_the_verdict_its_name_says() {
    let classes = compile(CASES);
    let (verdicts, findings) = check(classes.path());
    for (method, verdict) in &verdicts {
        if method.starts_with("Main.unreached") {
            assert_eq!(*verdict, Verdict::NotReached, "{method}");
        } else if refused(method) {
            assert_eq!(*verdict, Verdict::Refused, "{method}");
        } else {
            assert!(
                matches!(verdict, Verdict::Holds { .. }),
                "{method}: {verdict:?}"
            );
        }
    }
    assert_eq!(
        findings.len(),
        REFUSED.len(),
        "one finding for each refused method"
    );
}

#[test]
fn every_way_of_compiling_refuses_what_the_check_lists() {
    let dir = compile(CASES);
    let (_, mut listed) = check(dir.path());
    let classes = with_library(dir.path());
    let optimized = refusals(&classes, test_build(OptConfig::all_enabled()));
    let unoptimized = refusals(&classes, test_build(OptConfig::disabled()));
    let trusting = refusals(
        &classes,
        OptConfig {
            proof_checks: ProofChecks::Trust,
            ..OptConfig::all_enabled()
        },
    );
    let jit = match brolgac::run_program_jit_with_opts(&classes, "Main", OptConfig::all_enabled()) {
        Err(CompilerError::Unsupported(findings)) => findings,
        other => panic!("the run is refused: {}", other.is_ok()),
    };
    assert_eq!(unoptimized, optimized);
    assert_eq!(trusting, optimized);
    assert_eq!(jit, optimized);
    let key = |finding: &Finding| format!("{finding:?}");
    let mut built = optimized;
    built.sort_by_key(key);
    listed.sort_by_key(key);
    assert_eq!(built, listed);
}

#[test]
fn a_verdict_does_not_depend_on_the_other_marks() {
    let (all, _) = check(compile(CASES).path());
    for drop in [marked_allocating as fn(&str) -> bool, |line: &str| {
        !marked_allocating(line)
    }] {
        let (some, _) = check(compile(&unmarked(drop)).path());
        assert!(some.len() > 10 && some.len() < all.len());
        for (method, verdict) in &some {
            assert_eq!(all.get(method), Some(verdict), "{method}");
        }
    }
}

#[test]
fn the_annotation_need_not_be_on_the_class_path() {
    let dir = compile(CASES);
    let with = check(dir.path());
    fs::remove_file(dir.path().join("brolga/contract/NoAllocation.class"))
        .expect("javac wrote the annotation");
    assert_eq!(check(dir.path()), with);
}

#[test]
fn methods_that_hold_run_under_the_trap_as_on_the_jvm() {
    let dir = compile(&unmarked(marked_allocating));
    let (verdicts, findings) = check(dir.path());
    assert!(findings.is_empty(), "{findings:?}");
    assert!(verdicts.len() > 20);
    assert_class_dir_parity_all_modes(dir.path(), "Main", &[], None);
}

/// Builds with proof checks a program whose refused marks do not stop it. The optimizer is off,
/// so it removes no allocation.
fn build_ignoring_marks(classes: &[Vec<u8>], executable: &Path) {
    brolgac::testing::compile_program_removing(
        classes,
        "Main",
        runtime_staticlib(),
        executable,
        without_optimizer(&OptConfig {
            proof_checks: ProofChecks::Trap,
            ..OptConfig::all_enabled()
        }),
        brolgac::testing::WrongAnalysis {
            marks_ignored: true,
            ..Default::default()
        },
    )
    .expect("ignored marks do not stop the build");
}

fn assert_reports_allocation(executable: &Path, case: &str) {
    let mut command = Command::new(executable);
    if !case.is_empty() {
        command.arg(case);
    }
    let out = command.test_output(case);
    let stderr = String::from_utf8_lossy(&out.stderr);
    assert!(
        out.status.signal() == Some(libc::SIGABRT)
            && stderr.contains("which is marked as not allocating, allocated on the heap"),
        "{case}: {out:?}"
    );
}

/// A method that the walk wrongly passed aborts the program, in a build with proof checks, when
/// it returns or loops after its allocation. The optimizer is off, so it removes none.
#[test]
fn the_trap_reports_what_each_refused_method_allocates() {
    let dir = compile(CASES);
    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    for case in REFUSED {
        assert_reports_allocation(&executable, case);
    }
}

/// A `static synchronized` method locks its class's `Class` object, which is made at its first
/// use, in a program that can run a second thread.
#[test]
fn entering_a_static_synchronized_method_counts_where_there_are_threads() {
    let program = |start: &str| {
        format!(
            "import brolga.contract.NoAllocation;
            public class Main {{
                static int counter;
                @NoAllocation static synchronized void locked() {{ counter++; }}
                public static void main(String[] args) throws InterruptedException {{
                    {start}
                    locked();
                    System.out.println(counter);
                }}
            }}"
        )
    };
    let alone = compile(&program(""));
    let (verdicts, _) = check(alone.path());
    assert!(matches!(verdicts["Main.locked()"], Verdict::Holds { .. }));
    assert_class_dir_parity_all_modes(alone.path(), "Main", &[], None);

    let threaded = compile(&program(
        "Thread other = new Thread(() -> {}); other.start(); other.join();",
    ));
    let (verdicts, _) = check(threaded.path());
    assert_eq!(verdicts["Main.locked()"], Verdict::Refused);
    let executable = threaded.path().join("Main");
    build_ignoring_marks(&with_library(threaded.path()), &executable);
    assert_reports_allocation(&executable, "");
}

/// A class starts its interfaces after its superclass, so the superclass's initializer can call
/// a default method on an object of the class before the interface has started. A guard in that
/// method, or below it, is then the interface's first use.
#[test]
fn a_default_method_can_be_the_first_use_of_its_interface() {
    let source = "import brolga.contract.NoAllocation;
        public class Main {
            static Object sink;
            static String which = \"\";
            interface Early {
                Object MADE = make();
                static Object make() { return new int[which.length() + 4]; }
                @NoAllocation default void ownFirstUseAllocates() { sink = MADE; }
                default void use() { sink = MADE; }
                @NoAllocation static void enteredThroughItsGuardHolds() { sink = MADE; }
            }
            @NoAllocation static void calledFirstUseAllocates(Early early) { early.use(); }
            static class Above {
                static {
                    Below below = new Below();
                    if (which.equals(\"own\")) below.ownFirstUseAllocates();
                    if (which.equals(\"called\")) calledFirstUseAllocates(below);
                }
            }
            static class Below extends Above implements Early {}
            public static void main(String[] args) {
                which = args[0];
                Below below = new Below();
                if (which.equals(\"static\")) Early.enteredThroughItsGuardHolds();
                System.out.println(sink != null);
            }
        }";
    let dir = compile(source);
    let (verdicts, _) = check(dir.path());
    assert_eq!(verdicts.len(), 3);
    for (method, verdict) in verdicts {
        assert_eq!(
            verdict == Verdict::Refused,
            method.contains("Allocates"),
            "{method}: {verdict:?}"
        );
    }
    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    for case in ["own", "called"] {
        assert_reports_allocation(&executable, case);
    }
    let out = Command::new(&executable)
        .arg("static")
        .test_output("static");
    assert!(out.status.success(), "{out:?}");
}

/// A lambda that holds no values is one object, which its own class's initializer makes. That
/// initializer runs where the lambda is first made when the lambda's interface has a default
/// method and an initializer that cannot run before `main`. The lambda's class is not the class
/// of the method that makes it, so the marked method's own class having started says nothing.
#[test]
fn a_lambda_first_made_under_a_mark_counts_when_its_class_starts_there() {
    let source = "import brolga.contract.NoAllocation;
        public class Main {
            static int n;
            static String which = \"\";
            static void body() { n++; }
            interface Late {
                int LENGTH = which.length();
                default void twice() { run(); run(); }
                void run();
            }
            interface Plain {
                int LENGTH = which.length();
                void run();
            }
            @NoAllocation static Late lateInterfaceAllocates() { return Main::body; }
            @NoAllocation static Plain plainInterfaceHolds() { return Main::body; }
            public static void main(String[] args) {
                which = args[0];
                if (which.equals(\"late\")) lateInterfaceAllocates().run();
                if (which.equals(\"plain\")) plainInterfaceHolds().run();
                System.out.println(n);
            }
        }";
    let dir = compile(source);
    let (verdicts, _) = check(dir.path());
    assert_eq!(verdicts.len(), 2);
    for (method, verdict) in verdicts {
        assert_eq!(
            verdict == Verdict::Refused,
            method.contains("Allocates"),
            "{method}: {verdict:?}"
        );
    }
    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    assert_reports_allocation(&executable, "late");
    let out = Command::new(&executable).arg("plain").test_output("plain");
    assert!(out.status.success(), "{out:?}");
}

/// An initializer that nothing can observe runs before `main`, so no marked method is the first
/// use of its class, with or without the check at run time. One that prints does not.
#[test]
fn an_initializer_that_runs_before_main_counts_for_no_mark() {
    let dir = compile(
        "import brolga.contract.NoAllocation;
        public class Main {
            static class Table {
                static final int[] VALUES = new int[3];
                static int filled;
                static { fill(); }
                @NoAllocation static void fill() { filled = 1; }
            }
            static class Printing {
                static final int[] VALUES;
                static { VALUES = new int[3]; System.out.println(\"made \" + VALUES.length); }
            }
            @NoAllocation static int tableHolds() { return Table.VALUES[0] + Table.filled; }
            @NoAllocation static int printingAllocates() { return Printing.VALUES[0]; }
            public static void main(String[] args) {
                System.out.println(tableHolds());
                if (args.length > 0) printingAllocates();
            }
        }",
    );
    let (verdicts, _) = check(dir.path());
    assert!(
        matches!(verdicts["Main.tableHolds()"], Verdict::Holds { .. }),
        "{verdicts:?}"
    );
    assert_eq!(verdicts["Main.printingAllocates()"], Verdict::Refused);
    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    let out = Command::new(&executable).test_output("the pure initializer");
    assert!(out.status.success(), "{out:?}");
}

/// Where the program has threads, an initializer that enters a `synchronized` method runs at
/// first use, and the walk judges it there.
#[test]
fn an_initializer_that_locks_a_monitor_counts_where_there_are_threads() {
    let dir = compile(
        "import brolga.contract.NoAllocation;
        public class Main {
            static class Table {
                static final int[] VALUES = new int[3];
                static int filled;
                static { fill(); }
                static synchronized void fill() { filled = 1; }
            }
            @NoAllocation static int readAllocates() { return Table.VALUES[0]; }
            public static void main(String[] args) throws InterruptedException {
                Thread other = new Thread(() -> {});
                other.start();
                other.join();
                System.out.println(readAllocates());
            }
        }",
    );
    let (verdicts, _) = check(dir.path());
    assert_eq!(verdicts["Main.readAllocates()"], Verdict::Refused);
    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    assert_reports_allocation(&executable, "");
}

/// A mark belongs to the method that carries it: one on a method without a body is a finding,
/// and an override carries none. What C calls back counts for the call to C.
#[test]
fn marks_are_judged_where_they_stand_and_through_calls_from_c() {
    if !CALLBACKS {
        return;
    }
    let dir = compile(RULES);
    let (verdicts, findings) = check(dir.path());
    let verdict = |method: &str| &verdicts[method];
    assert_eq!(*verdict("Main$Base.draw()"), Verdict::Refused);
    assert_eq!(*verdict("Main$Shape.area()"), Verdict::Refused);
    assert_eq!(*verdict("Main$Base.held()"), Verdict::NotReached);
    assert_eq!(*verdict("Main$Unused.never()"), Verdict::NotReached);
    assert_eq!(*verdict("Main.callsC()"), Verdict::Refused);
    assert!(
        matches!(verdict("Main.readsBack()"), Verdict::Holds { .. }),
        "{verdicts:?}"
    );
    let chain = findings
        .iter()
        .find_map(|finding| match &finding.kind {
            FindingKind::Allocation { chain, .. } => Some(chain),
            _ => None,
        })
        .expect("the call to C has a finding");
    let methods: Vec<&str> = chain.iter().map(|step| step.method.as_str()).collect();
    assert_eq!(methods.first(), Some(&"callsC"), "{methods:?}");
    assert_eq!(methods.last(), Some(&"callback"), "{methods:?}");

    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    assert_reports_allocation(&executable, "call");
}

/// A program whose marked methods look a key up in a `HashMap` a number of calls below them.
/// Every method on the way declares the key's type, or `Object` where `erased` says so.
fn lookups(cases: &[(&str, &str, &str, usize)]) -> String {
    let mut methods = String::new();
    let mut run = String::new();
    for &(name, declared, key, below) in cases {
        for step in 1..below {
            let callee = step + 1;
            let body = if callee == below && declared.ends_with("[]") {
                "return map.get(key[0]);".to_owned()
            } else if callee == below {
                "return map.get(key);".to_owned()
            } else {
                format!("return {name}{callee}(key);")
            };
            methods.push_str(&format!(
                "static String {name}{step}({declared} key) {{ {body} }}\n"
            ));
        }
        methods.push_str(&format!(
            "@NoAllocation static String {name}() {{ return {name}1({key}); }}\n"
        ));
        run.push_str(&format!(
            "map.put({key}, \"{name}\"); System.out.println({name}());\n"
        ));
    }
    format!(
        "import brolga.contract.NoAllocation;
        import java.util.HashMap;
        public class Main {{
            record Point(int x, int y) {{}}
            enum Color {{ RED, GREEN }}
            interface Key {{}}
            static final class Quiet implements Key {{}}
            static final class Noisy implements Key {{
                public int hashCode() {{ return new int[3].length; }}
            }}
            static final Point ORIGIN = new Point(0, 0);
            static final Integer SEVEN = 7;
            static final Point[] POINTS = {{ORIGIN}};
            static final Key KEY = new Quiet();
            static HashMap<Object, String> map = new HashMap<>();
            {methods}
            public static void main(String[] args) {{
                map.put(new Noisy(), \"noisy\");
                {run}
            }}
        }}"
    )
}

/// A class is followed from where it is fixed, not from the mark, so a lookup holds at any depth
/// for a key whose type is declared final on the way. A key that is only an interface's is one
/// that any `hashCode` may run for.
#[test]
fn a_lookup_far_below_a_mark_knows_a_key_of_a_declared_final_type() {
    let keys = [
        ("string", "String", "\"banana\""),
        ("record", "Point", "ORIGIN"),
        ("enumeration", "Color", "Color.GREEN"),
        ("integer", "Integer", "SEVEN"),
        ("element", "Point[]", "POINTS"),
        ("open", "Key", "KEY"),
    ];
    let names: Vec<(String, &str, &str, usize)> = keys
        .iter()
        .flat_map(|&(name, declared, key)| {
            [4, 9, 20].map(|below| (format!("{name}{below}At"), declared, key, below))
        })
        .collect();
    let cases: Vec<(&str, &str, &str, usize)> = names
        .iter()
        .map(|(name, declared, key, below)| (name.as_str(), *declared, *key, *below))
        .collect();
    let (verdicts, _) = check(compile(&lookups(&cases)).path());
    for (name, declared, ..) in &cases {
        let verdict = &verdicts[&format!("Main.{name}()")];
        if *declared == "Key" {
            assert_eq!(*verdict, Verdict::Refused, "{name}");
        } else {
            assert!(
                matches!(verdict, Verdict::Holds { .. }),
                "{name}: {verdict:?}"
            );
        }
    }
    let holding: Vec<_> = cases.iter().copied().filter(|c| c.1 != "Key").collect();
    let dir = compile(&lookups(&holding));
    assert_class_dir_parity_all_modes(dir.path(), "Main", &[], None);
}

/// Handed on as an `Object`, a literal's class is followed eight calls and no further.
#[test]
fn a_class_that_nothing_declares_is_followed_eight_calls_from_where_it_is_fixed() {
    // The literal is handed on `below - 1` times to the lookup's method, then to `get`, to
    // `hash` and to `hashCode`.
    let source = lookups(&[
        ("near", "Object", "\"a\"", 2),
        ("far", "Object", "\"b\"", 10),
    ]);
    let (verdicts, _) = check(compile(&source).path());
    assert!(
        matches!(verdicts["Main.near()"], Verdict::Holds { .. }),
        "{verdicts:?}"
    );
    assert_eq!(verdicts["Main.far()"], Verdict::Refused);
}

/// Recursion fixes a class again at each turn, with a `new` or a cast, so it meets the same
/// contexts again and the walk ends.
#[test]
fn the_walk_ends_for_recursion_that_fixes_a_class_at_each_turn() {
    let dir = compile(
        "import brolga.contract.NoAllocation;
        public class Main {
            static int seen;
            static void look(Object o) { seen += o.hashCode(); }
            static void cast(Object o, int n) { look(o); if (n > 0) cast((String) o, n - 1); }
            static void handed(Object o, int n) { look(o); if (n > 0) handed(o, n - 1); }
            static void made(Object o, int n) { if (n > 0) made(new Object(), n - 1); }
            @NoAllocation static void castHolds() { cast(\"a\", 40); }
            @NoAllocation static void handedHolds() { handed(\"a\", 3); }
            @NoAllocation static void madeAllocates() { made(\"a\", 40); }
            public static void main(String[] args) {
                castHolds();
                System.out.println(seen);
                madeAllocates();
            }
        }",
    );
    let (verdicts, _) = check(dir.path());
    assert!(
        matches!(verdicts["Main.castHolds()"], Verdict::Holds { .. }),
        "{verdicts:?}"
    );
    assert_eq!(verdicts["Main.madeAllocates()"], Verdict::Refused);
}

/// A check that could not judge the marks says so, and a mark that holds reads differently from
/// one that nothing reaches, in text and in JSON.
#[test]
fn the_check_report_tells_a_held_mark_from_one_not_judged() {
    let report = |source: &str| {
        let dir = compile(source);
        let report = brolgac::check_reachable_program_bytes_with_stdlib(
            &program_classes(dir.path()),
            stdlib_classes(),
            "Main",
        )
        .expect("the check runs");
        let json = serde_json::to_value(&report).expect("a report is serializable");
        (report.format_text(), json["contracts"].clone())
    };
    let program = |extra: &str| {
        format!(
            "import brolga.contract.NoAllocation;
            public class Main {{
                @NoAllocation static void held() {{}}
                @NoAllocation static void unreached() {{}}
                {extra}
                public static void main(String[] args) {{ held(); {} }}
            }}",
            if extra.is_empty() { "" } else { "outside();" }
        )
    };
    let (text, json) = report(&program(""));
    assert!(
        text.contains("Contracts: 2 methods marked as not allocating, 1 not checked"),
        "{text}"
    );
    assert!(text.contains("1 method checked"), "{text}");
    assert!(
        text.contains("not reached from Main.main, not checked"),
        "{text}"
    );
    assert_eq!(json["status"], "checked");
    assert_eq!(json["methods"][0]["verdict"], "holds");
    assert_eq!(json["methods"][1]["verdict"], "not_reached");

    let (text, json) = report(&program("static native void outside();"));
    assert!(
        text.contains("not checked because of the findings above"),
        "{text}"
    );
    assert_eq!(json, serde_json::json!({"status": "not_run", "marked": 2}));
}

/// The names each section of the built runtime refers to, by the section's own name. The compiler
/// gives functions of equal code one section, named for one of them, so a name that is defined in
/// another's section counts as that one too.
fn runtime_references() -> BTreeMap<String, BTreeSet<String>> {
    let objdump = |what: &str| {
        let out = Command::new("objdump")
            .arg(what)
            .arg(runtime_staticlib())
            .output()
            .expect("objdump runs");
        assert!(out.status.success(), "{out:?}");
        String::from_utf8_lossy(&out.stdout).into_owned()
    };
    let symbol = |section: &str| {
        let mut name = section;
        for prefix in [".text.", ".data.rel.ro.", ".data.", ".rodata.", ".bss."] {
            if let Some(rest) = name.strip_prefix(prefix) {
                name = rest;
                for place in ["unlikely.", "hot.", "rel.local."] {
                    name = name.strip_prefix(place).unwrap_or(name);
                }
                break;
            }
        }
        name.to_owned()
    };
    let mut homes: BTreeMap<String, BTreeSet<String>> = BTreeMap::new();
    for line in objdump("-t").lines() {
        // The value, flags and section, a tab, then the size, the visibility and the name.
        let Some((place, named)) = line.split_once('\t') else {
            continue;
        };
        if let (Some(home), Some(name)) = (
            place.split_whitespace().last(),
            named.split_whitespace().last(),
        ) && home.starts_with('.')
        {
            homes.entry(symbol(name)).or_default().insert(symbol(home));
        }
    }
    let mut references: BTreeMap<String, BTreeSet<String>> = BTreeMap::new();
    let mut section = None;
    for line in objdump("-r").lines() {
        if let Some(rest) = line.strip_prefix("RELOCATION RECORDS FOR [") {
            let name = rest.trim_end_matches("]:");
            let debugging = [".debug", ".eh_frame", ".gcc", ".llvm", ".stack"]
                .iter()
                .any(|prefix| name.starts_with(prefix));
            section = (!debugging).then(|| symbol(name));
            continue;
        }
        let fields: Vec<&str> = line.split_whitespace().collect();
        if let (Some(from), [_, kind, value]) = (&section, fields.as_slice())
            && kind.starts_with("R_")
        {
            let target = value
                .split_once("+0x")
                .or_else(|| value.split_once("-0x"))
                .map_or(*value, |(target, _)| target);
            let target = symbol(target);
            let named = references.entry(from.clone()).or_default();
            named.extend(homes.get(&target).into_iter().flatten().cloned());
            named.insert(target);
        }
    }
    references
}

/// The symbols that can reach one of `roots` through references, going through none that
/// `stop` names.
fn reaching(
    referrers: &BTreeMap<&str, Vec<&str>>,
    roots: &[&str],
    stop: impl Fn(&str) -> bool,
) -> BTreeSet<String> {
    let mut reached: BTreeSet<String> = roots.iter().map(|&r| r.to_owned()).collect();
    let mut work: Vec<&str> = roots.to_vec();
    while let Some(name) = work.pop() {
        for &from in referrers.get(name).into_iter().flatten() {
            if !stop(from) && reached.insert(from.to_owned()) {
                work.push(from);
            }
        }
    }
    reached
}

/// The runtime table says of each entry whether it can allocate on the Java heap. Every
/// allocation there enters `alloc_slow` or the fast path that calls it when it has no free slot,
/// so an entry that says "never" refers to no code that leads there. A string that is made once
/// and kept is not counted. The Java vtables that the runtime holds lead to every `toString`, so
/// they are left out: the walk follows the calls the runtime makes back into Java itself.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: it reads an ELF runtime's relocations with objdump"
)]
fn no_runtime_entry_allocates_more_than_its_table_entry_says() {
    // With the sanitizer each object file names its vtables from `vtable.0` on, so the walk, which
    // goes by names, would join unrelated ones. The other builds have the same calls.
    if under_asan() {
        return;
    }

    let mut references = runtime_references();
    references.retain(|name, _| {
        !["jmeta_", "VTABLE", "ITABLE"]
            .iter()
            .any(|table| name.contains(table))
    });
    let mut referrers: BTreeMap<&str, Vec<&str>> = BTreeMap::new();
    for (from, targets) in &references {
        for target in targets {
            referrers.entry(target).or_default().push(from);
        }
    }
    let roots: Vec<&str> = referrers
        .keys()
        .copied()
        .filter(|name| name.contains("2gc10alloc_slow"))
        .collect();
    assert!(!roots.is_empty(), "the runtime has an allocator");
    // Rust symbols encode each identifier with its length. Match complete identifiers, not
    // words shared by exception getters and constructors.
    let names = |symbol: &str, functions: &[&str]| {
        functions.iter().any(|function| {
            symbol == *function
                || symbol.contains(
                    &function
                        .split("::")
                        .map(|part| format!("{}{part}", part.len()))
                        .collect::<String>(),
                )
        })
    };
    // `String.valueOf` asks an array for its text without a table. The walk judges that call as
    // one of `toString`, which can reach an array's.
    let not_counted = |symbol: &str| {
        names(
            symbol,
            &[
                "made_once_string",
                "throw_vm_error",
                "raise_vm_error",
                "call_object_to_string",
            ],
        )
    };
    let all = reaching(&referrers, &roots, not_counted);
    // The first four build an exception with its trace and message. The fifth builds an
    // initCause failure's message before asking one of them to raise it.
    let not_to_throw = reaching(&referrers, &roots, |symbol| {
        not_counted(symbol)
            || names(
                symbol,
                &[
                    "throw_builtin",
                    "throw_builtin_with_msg",
                    "throw_builtin_with_pieces",
                    "throw_null_reference",
                    "throw_cause_already_set",
                    "class_init::fail",
                    "class_init::throw_no_class_def",
                ],
            )
    });

    for entry in [
        "jrt_alloc_object",
        "jrt_object_to_string",
        "jrt_string_value_of_i32",
    ] {
        assert!(not_to_throw.contains(entry), "the references lose {entry}");
    }

    let specs = brolga_rt::runtime_fn_specs()
        .iter()
        .chain(brolga_rt::hook_entries().iter().map(|hook| &hook.spec));
    let mut wrong = Vec::new();
    let mut may_and_does = 0;
    for spec in specs {
        match spec.heap {
            HeapUse::Never if all.contains(spec.name) => {
                wrong.push(format!("{} says never and can allocate", spec.name));
            }
            HeapUse::OnlyToThrow if not_to_throw.contains(spec.name) => {
                wrong.push(format!("{} says only to throw and can allocate", spec.name));
            }
            // The walk asks which exceptions a caller can catch. What a guard makes, it knows.
            HeapUse::OnlyToThrow
                if spec.throws == RuntimeThrows::NONE
                    && spec.name != "jrt_init_class"
                    && all.contains(spec.name) =>
            {
                wrong.push(format!("{} makes an exception it does not name", spec.name));
            }
            HeapUse::May if all.contains(spec.name) => may_and_does += 1,
            _ => {}
        }
    }
    assert!(wrong.is_empty(), "{}", wrong.join("\n"));
    assert!(may_and_does > 30, "the references are read: {may_and_does}");
}

const EDGES: &str = include_str!("contracts/Edges.java");

/// The walk may refuse conservatively; a held mark must never trip the independent trap.
#[test]
fn implicit_errors_and_generated_calls_match_the_allocation_trap() {
    let cases = [
        ("nullThrown", true, true),
        ("nullReferenceThrown", true, true),
        ("constructorRefuses", true, true),
        ("arrayIndex", true, true),
        ("division", true, true),
        ("interfaceCall", true, true),
        ("virtualCall", true, true),
        ("existingLambda", true, true),
        ("cachedLambda", false, false),
        ("concat", true, true),
        ("recordText", true, true),
        ("enumValues", true, true),
        ("lazyInitializer", true, true),
        ("escapingFinally", false, false),
        ("monitor", false, false),
        ("numberText", true, true),
        ("cloneArray", true, true),
        ("classObject", true, true),
        ("cast", true, true),
        ("nullReceiver", true, true),
        ("typeSwitch", false, false),
        ("multiArray", true, true),
        ("caughtExplicit", true, true),
        ("recordHash", false, false),
        ("escapingNullThrow", false, false),
        ("yieldTask", false, false),
        ("methodHandle", true, true),
        ("varHandleGet", false, false),
        ("varHandleAdd", false, false),
        ("firstInitializerFailure", true, true),
        ("laterInitializerFailure", true, true),
        ("stackOverflow", false, false),
        ("fillTrace", true, true),
        ("startTask", true, false),
        ("staticMonitor", true, false),
    ];
    let dir = compile(EDGES);
    let (verdicts, _) = check(dir.path());
    assert_eq!(verdicts.len(), cases.len());
    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    for (name, refused, traps) in cases {
        let verdict = &verdicts[&format!("Main.{name}()")];
        assert_eq!(*verdict == Verdict::Refused, refused, "{name}: {verdict:?}");
        let out = Command::new(&executable).arg(name).test_output(name);
        let trapped = out.status.signal() == Some(libc::SIGABRT)
            && String::from_utf8_lossy(&out.stderr).contains("which is marked as not allocating");
        assert_eq!(trapped, traps, "{name}: {out:?}");
        if !refused {
            assert!(!trapped, "held mark {name} trapped");
        }
    }
    let passing = EDGES
        .lines()
        .map(|line| {
            if cases
                .iter()
                .any(|(name, refused, _)| *refused && line.contains(&format!("void {name}(")))
            {
                line.replace("@NoAllocation ", "")
            } else {
                line.to_owned()
            }
        })
        .collect::<Vec<_>>()
        .join("\n");
    // The parity helper builds once per mode and runs each invocation against the JVM.
    let passing = compile(&passing);
    let arguments: Vec<[&str; 1]> = cases
        .iter()
        .filter(|(_, refused, _)| !*refused)
        .map(|(name, _, _)| [*name])
        .collect();
    let invocations: Vec<_> = arguments
        .iter()
        .map(|args| super::common::Invocation {
            args,
            ..Default::default()
        })
        .collect();
    super::common::assert_class_dir_parity_in(
        passing.path(),
        "Main",
        &invocations,
        Default::default(),
        None,
        super::common::IrText::Drop,
    );
}

#[test]
fn neighboring_contract_class_names_keep_their_marks() {
    let folder = TempDir::new().expect("source folder");
    let source = folder.path().join("NoAllocationGame.java");
    fs::write(&source, "package brolga.contract; public class NoAllocationGame { public static Object sink; @NoAllocation public static void tick() { sink=new Object(); } public static class Nested { @NoAllocation public static void tick() { sink=new Object(); } } }").expect("write source");
    let main = folder.path().join("Main.java");
    fs::write(&main, "public class Main { public static void main(String[] args) { brolga.contract.NoAllocationGame.tick(); brolga.contract.NoAllocationGame.Nested.tick(); } }").expect("write source");
    let dir = javac_class_dir(&[source, main, annotation()]);
    let (verdicts, findings) = check(dir.path());
    assert_eq!(verdicts.len(), 2);
    assert!(verdicts.values().all(|v| *v == Verdict::Refused));
    assert_eq!(findings.len(), 2);
    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    assert_reports_allocation(&executable, "");
}

#[test]
fn caught_exceptions_include_guards_handlers_and_throwable_runtime_entries() {
    let source = include_str!("contracts/Exceptions.java");
    let dir = compile(source);
    let (verdicts, _) = check(dir.path());
    for (method, verdict) in verdicts {
        assert_eq!(
            verdict == Verdict::Refused,
            method.contains("Allocates"),
            "{method}: {verdict:?}"
        );
    }
    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    for case in [
        "caller",
        "store",
        "stringIndex",
        "remainder",
        "parse",
        "negative",
        "multi",
        "monitor",
        "wait",
        "first",
        "parent",
        "default",
        "interface",
        "error",
        "later",
        "own",
        "vmHandler",
        "userVm",
        "text",
        "getSuppressed",
        "addSuppressed",
        "cause",
        "field",
        "sequence",
        "arrayText",
        "beforeMemory",
        "belowMemory",
        "memoryHandler",
        "translatedHere",
        "translatedAbove",
        "translatedOwn",
    ] {
        assert_reports_allocation(&executable, case);
    }
    for case in [
        "getter",
        "vmBroad",
        "oom",
        "floating",
        "library",
        "translatedElsewhere",
    ] {
        let out = Command::new(&executable).arg(case).test_output(case);
        assert!(out.status.success(), "{case}: {out:?}");
    }
    let plain = compile(&source.replace("@NoAllocation ", ""));
    let cases = [
        "caller",
        "store",
        "stringIndex",
        "remainder",
        "parse",
        "negative",
        "multi",
        "monitor",
        "wait",
        "first",
        "parent",
        "default",
        "interface",
        "error",
        "later",
        "own",
        "vmHandler",
        "userVm",
        "text",
        "getSuppressed",
        "addSuppressed",
        "cause",
        "field",
        "sequence",
        "arrayText",
        "beforeMemory",
        "belowMemory",
        "memoryHandler",
        "getter",
        "vmBroad",
        "oom",
        "floating",
        "library",
        "translatedHere",
        "translatedAbove",
        "translatedOwn",
        "translatedElsewhere",
    ];
    let args: Vec<_> = cases.iter().map(|case| [*case]).collect();
    let invocations: Vec<_> = args
        .iter()
        .map(|args| super::common::Invocation {
            args,
            ..Default::default()
        })
        .collect();
    super::common::assert_class_dir_parity_in(
        plain.path(),
        "Main",
        &invocations,
        Default::default(),
        None,
        super::common::IrText::Drop,
    );
}

/// The verifier accepts Object at interface uses; the runtime must make the linkage error.
#[test]
fn interface_receiver_errors_count_for_calls_and_special_calls() {
    use ristretto_classfile::{ClassFile, attributes::Instruction};
    let source = "import brolga.contract.NoAllocation;
        public class Main {
            static int count;
            static Object wrong = new Object();
            static I right = new Good();
            interface I {
                void call();
                private void secret() {}
                @NoAllocation static void specialAllocates(Object o) {
                    try { ((I)o).secret(); } catch (IllegalAccessError e) { count++; }
                }
            }
            static class Good implements I { public void call() {} }
            @NoAllocation static void interfaceAllocates() {
                try { ((I)wrong).call(); } catch (IncompatibleClassChangeError e) { count++; }
            }
            public static void main(String[] args) {
                if (args[0].equals(\"interface\")) interfaceAllocates(); else I.specialAllocates(wrong);
                System.out.println(count);
            }
        }";
    let patch = |dir: &Path| {
        for (class, method, descriptor) in [
            ("Main", "interfaceAllocates", "()V"),
            ("Main$I", "specialAllocates", "(Ljava/lang/Object;)V"),
        ] {
            let path = dir.join(format!("{class}.class"));
            let mut file = ClassFile::from_bytes(&fs::read(path).expect("class readable"))
                .expect("class parses");
            let (code, _) = super::common::method_code(&mut file, method, descriptor);
            let cast = code
                .iter()
                .find(|op| matches!(op, Instruction::Checkcast(_)))
                .expect("javac emits a cast")
                .clone();
            let special = code.iter().find_map(|op| match op {
                Instruction::Invokeinterface(index, count) => Some((*index, *count)),
                _ => None,
            });
            super::common::replace_first_instruction(
                dir,
                class,
                method,
                descriptor,
                cast,
                &[Instruction::Nop, Instruction::Nop, Instruction::Nop],
            );
            if class == "Main$I"
                && let Some((index, count)) = special
            {
                super::common::replace_first_instruction(
                    dir,
                    class,
                    method,
                    descriptor,
                    Instruction::Invokeinterface(index, count),
                    &[
                        Instruction::Invokespecial(index),
                        Instruction::Nop,
                        Instruction::Nop,
                    ],
                );
            }
        }
    };
    let dir = compile(source);
    patch(dir.path());
    let (verdicts, _) = check(dir.path());
    assert_eq!(verdicts.len(), 2);
    assert!(
        verdicts.values().all(|v| *v == Verdict::Refused),
        "{verdicts:?}"
    );
    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    for case in ["interface", "special"] {
        assert_reports_allocation(&executable, case);
    }
    let plain = compile(&source.replace("@NoAllocation ", ""));
    patch(plain.path());
    let invocations = [
        super::common::Invocation {
            args: &["interface"],
            ..Default::default()
        },
        super::common::Invocation {
            args: &["special"],
            ..Default::default()
        },
    ];
    super::common::assert_class_dir_parity_in(
        plain.path(),
        "Main",
        &invocations,
        Default::default(),
        None,
        super::common::IrText::Drop,
    );
}

#[test]
fn vm_error_bookkeeping_is_uncounted_and_later_class_errors_still_count() {
    let dir = compile(
        "import brolga.contract.NoAllocation;
        public class Main {
            static int count;
            static void recurse() { recurse(); }
            static int overflow() { recurse(); return 1; }
            static class Child { static int value = overflow(); }
            @NoAllocation static void first() {
                try { count = Child.value; } catch (StackOverflowError e) { count++; }
            }
            @NoAllocation static void later() {
                try { count = Child.value; } catch (NoClassDefFoundError e) { count++; }
            }
            public static void main(String[] args) {
                if (args[0].equals(\"first\")) first();
                else { try { count = Child.value; } catch (StackOverflowError e) {} later(); }
            }
        }",
    );
    let (verdicts, _) = check(dir.path());
    assert_eq!(verdicts["Main.later()"], Verdict::Refused);
    // The walk may conservatively refuse first(): its lazy guard could also see a class
    // previously made erroneous. The trap must still exempt this execution's implicit VME.
    let executable = dir.path().join("Main");
    build_ignoring_marks(&with_library(dir.path()), &executable);
    let out = Command::new(&executable)
        .arg("first")
        .test_output("implicit VME initialization failure");
    assert!(out.status.success(), "{out:?}");
    assert_reports_allocation(&executable, "later");
}

/// Builds with proof checks, with the walk's facts broken as `wrong` says, runs the program and
/// gives what it wrote to standard error, and whether it aborted.
fn run_with_walk(source: &str, wrong: brolgac::testing::WrongAnalysis<'_>) -> (bool, String) {
    let dir = compile(source);
    let executable = dir.path().join("Main");
    brolgac::testing::compile_program_removing(
        &with_library(dir.path()),
        "Main",
        runtime_staticlib(),
        &executable,
        without_optimizer(&OptConfig {
            proof_checks: ProofChecks::Trap,
            ..OptConfig::all_enabled()
        }),
        wrong,
    )
    .expect("the program builds");
    let out = Command::new(&executable).test_output("walk claims");
    (
        out.status.signal() == Some(libc::SIGABRT),
        String::from_utf8_lossy(&out.stderr).into_owned(),
    )
}

/// The walk's claim that nothing reaches a handler is checked in every function, marked or not.
#[test]
fn a_handler_that_the_walk_takes_for_unreachable_aborts_when_it_runs() {
    let source = "public class Main {
            static int[] a = new int[1];
            static void read(int i) {
                try { System.out.println(a[i]); }
                catch (ArrayIndexOutOfBoundsException e) { System.out.println(\"caught\"); }
            }
            public static void main(String[] args) { read(2); }
        }";
    let (aborted, said) = run_with_walk(source, Default::default());
    assert!(!aborted, "{said}");
    let read = brolga_frontend::mangle_method_symbol("Main", "read", "(I)V");
    let (aborted, said) = run_with_walk(
        source,
        brolgac::testing::WrongAnalysis {
            handlers_unreached_in: &[&read],
            ..Default::default()
        },
    );
    assert!(
        aborted && said.contains("took for unreachable"),
        "{aborted}: {said}"
    );
}

/// So is its claim that a guard runs no initializer.
#[test]
fn a_class_that_the_walk_takes_to_have_started_aborts_where_it_has_not() {
    let source = "public class Main {
            static class Late {
                static int value;
                static { System.out.println(\"starting\"); value = 1; }
            }
            public static void main(String[] args) { System.out.println(Late.value); }
        }";
    let (aborted, said) = run_with_walk(source, Default::default());
    assert!(!aborted, "{said}");
    let (aborted, said) = run_with_walk(
        source,
        brolgac::testing::WrongAnalysis {
            taken_as_started: &["Main$Late"],
            ..Default::default()
        },
    );
    assert!(
        aborted && said.contains("took a class to have started"),
        "{aborted}: {said}"
    );
}

/// The fixtures of the sample: those where judging every method has found a hole, and others for
/// as many kinds of code as a minute allows. The whole set is
/// `tests/manual/no_allocation_mark_all.py`.
const SAMPLE: [&str; 39] = [
    "ClassInitGuards",
    "IndyLinkPerInstruction",
    "GenericTypes",
    "ArenasClosedOutOfOrder",
    "ArrayHandleModes",
    "ArrayListOverrides",
    "ArrayStores",
    "ArraysAndStrings",
    "AssertStatements",
    "BlockingQueueThreads",
    "CheckExceptionPlacement",
    "ClassInitControls",
    "ClassInitCycles",
    "ClassInitErrors",
    "ClassInitLambdaReentry",
    "ClassInitTriggers",
    "ClassSwitch",
    "CleanerContract",
    "CloneCalls",
    "CompletableAsync",
    "ConcatThrowingToString",
    "ConcurrentMapDefaults",
    "CurrentThreadSwitches",
    "DoubleStreamOperations",
    "EntryInitError",
    "EnumConstantsDuringInit",
    "EnumInitOrder",
    "EnumPatternSwitches",
    "ExceptionConstructors",
    "Exceptions",
    "ForeignUpcallThrows",
    "ForeignUpcalls",
    "FunctionInterfaces",
    "InlineCallExceptions",
    "InlinedClassInitGuards",
    "InlinedThrows",
    "InterfaceReceiverArrays",
    "InterfacesAndItables",
    "IoUncaughtToString",
];

/// Builds a fixture with every method judged as if marked, and runs it under the checks of the
/// marks that hold and of what the walk claims. Some fixtures fill the address space they are
/// given, so each run has a limit.
fn every_method_of_a_fixture_holds_up(name: &str) {
    let (dir, classes) = javac_with_stdlib(&[fixture(&format!("{name}.java"))]);
    let executable = dir.path().join("program");
    let held = std::cell::Cell::new(0);
    brolgac::testing::compile_program_removing(
        &classes,
        name,
        runtime_staticlib(),
        &executable,
        without_optimizer(&OptConfig {
            proof_checks: ProofChecks::Trap,
            ..OptConfig::all_enabled()
        }),
        brolgac::testing::WrongAnalysis {
            every_method_marked: Some(&held),
            ..Default::default()
        },
    )
    .unwrap_or_else(|error| panic!("{name} builds: {error}"));
    assert!(held.get() > 0, "{name}: no method holds");
    let mut command = Command::new(&executable);
    command.current_dir(dir.path()).stdin(Stdio::null());
    // SAFETY: `setrlimit` is async-signal-safe and only reads the limit it is given.
    unsafe {
        command.pre_exec(|| {
            let limit = libc::rlimit {
                rlim_cur: 4 << 30,
                rlim_max: 4 << 30,
            };
            match libc::setrlimit(libc::RLIMIT_AS, &limit) {
                0 => Ok(()),
                _ => Err(std::io::Error::last_os_error()),
            }
        });
    }
    let out = command.test_output(name);
    let said = String::from_utf8_lossy(&out.stderr);
    for trap in [
        "which is marked as not allocating",
        "took for unreachable",
        "took a class to have started",
    ] {
        assert!(!said.contains(trap), "{name}: {said}");
    }
}

#[test]
fn every_method_of_a_sample_of_fixtures_holds_up_as_if_marked() {
    // A build for a processor without callbacks refuses the fixtures that ask for one.
    let sample: Vec<_> = SAMPLE
        .iter()
        .filter(|name| CALLBACKS || !name.starts_with("ForeignUpcall"))
        .collect();
    let next = std::sync::atomic::AtomicUsize::new(0);
    let workers = std::thread::available_parallelism().map_or(1, |n| n.get().min(8));
    std::thread::scope(|scope| {
        let handles: Vec<_> = (0..workers)
            .map(|_| {
                spawn_in_test(scope, || {
                    while let Some(name) = sample.get(next.fetch_add(1, Ordering::Relaxed)) {
                        every_method_of_a_fixture_holds_up(name);
                    }
                })
            })
            .collect();
        for handle in handles {
            join_rethrowing(handle);
        }
    });
}

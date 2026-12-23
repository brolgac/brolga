//! Every test that needs Linux says why. `tests/platform/mod.rs` describes the two forms a mark
//! takes and the reasons it may give.
//!
//! `cargo test -p brolgac --test platform_gates -- --nocapture` lists them.
//!
//! The check also fails on any other condition on the operating system in the sources it reads,
//! and on any use of `on_linux` besides a direct call, so that a test cannot be switched off
//! without a reason.
//!
//! It reads Rust tokens, so it cannot see
//!
//! - what a Java fixture, a C source or a shell command that a test runs asks of the system
//! - a test that looks for a file at run time and returns early
//! - a condition that a macro or a build script builds, or one on `target_arch`
//! - which of two functions of one name a call reaches, since it follows a step's mark to its
//!   tests by function names
//!
//! One more check is about the files themselves: no two may have names that differ only in case.

use std::{
    collections::{BTreeMap, BTreeSet},
    fs,
    path::{Path, PathBuf},
    process::Command,
};

const KINDS: [&str; 3] = [
    "Linux only",
    "needs a macOS port",
    "needs a macOS expectation",
];

/// The folders under `crates/` whose sources are read.
const ROOTS: [&str; 3] = ["brolgac/tests", "brolga-frontend", "brolga-fuzz"];

/// The one folder that may ask which system it runs on, and this file, which names the conditions.
const EXEMPT: [&str; 2] = ["brolgac/tests/platform/", "brolgac/tests/platform_gates.rs"];

/// The names in a `cfg` condition that choose by operating system.
const SYSTEM_CONDITIONS: [&str; 7] = [
    "target_os",
    "target_vendor",
    "target_family",
    "target_env",
    "target_abi",
    "unix",
    "windows",
];

/// One piece of Rust source. Comments and spaces leave none.
#[derive(PartialEq)]
enum Token {
    Word(String),
    Punct(char),
    /// What a string literal holds, as written.
    Text(String),
    Char,
}

fn is_word(c: char) -> bool {
    c.is_alphanumeric() || c == '_'
}

fn lex(text: &str) -> Vec<Token> {
    let chars: Vec<char> = text.chars().collect();
    let at = |i: usize| chars.get(i).copied().unwrap_or('\0');
    let between =
        |from: usize, to: usize| -> String { chars[from..to.min(chars.len())].iter().collect() };
    let mut tokens = Vec::new();
    let mut i = 0;
    while i < chars.len() {
        let c = chars[i];
        if c.is_whitespace() {
            i += 1;
        } else if c == '/' && at(i + 1) == '/' {
            while i < chars.len() && chars[i] != '\n' {
                i += 1;
            }
        } else if c == '/' && at(i + 1) == '*' {
            // Block comments nest.
            let mut depth = 0;
            while i < chars.len() {
                match (at(i), at(i + 1)) {
                    ('/', '*') => (depth, i) = (depth + 1, i + 2),
                    ('*', '/') => (depth, i) = (depth - 1, i + 2),
                    _ => i += 1,
                }
                if depth == 0 {
                    break;
                }
            }
        } else if is_word(c) {
            let from = i;
            while is_word(at(i)) {
                i += 1;
            }
            let word = between(from, i);
            let hashes = (i..chars.len()).take_while(|&j| chars[j] == '#').count();
            if matches!(word.as_str(), "r" | "br" | "cr") && at(i + hashes) == '"' {
                i += hashes + 1;
                let from = i;
                while i < chars.len()
                    && !(chars[i] == '"' && (1..=hashes).all(|n| at(i + n) == '#'))
                {
                    i += 1;
                }
                tokens.push(Token::Text(between(from, i)));
                i += hashes + 1;
            } else {
                tokens.push(Token::Word(word));
            }
        } else if c == '"' {
            i += 1;
            let from = i;
            while i < chars.len() && chars[i] != '"' {
                i += if chars[i] == '\\' { 2 } else { 1 };
            }
            tokens.push(Token::Text(between(from, i)));
            i += 1;
        } else if c == '\'' && (at(i + 1) == '\\' || at(i + 2) == '\'') {
            // A character literal. A lifetime has no closing quote and stays punctuation.
            i += if at(i + 1) == '\\' { 3 } else { 2 };
            while i < chars.len() && chars[i] != '\'' {
                i += 1;
            }
            i += 1;
            tokens.push(Token::Char);
        } else {
            tokens.push(Token::Punct(c));
            i += 1;
        }
    }
    tokens
}

struct Source {
    path: String,
    tokens: Vec<Token>,
}

impl Source {
    fn read(path: &str, text: &str) -> Self {
        Self {
            path: path.to_owned(),
            tokens: lex(text),
        }
    }

    fn word(&self, at: usize) -> Option<&str> {
        match self.tokens.get(at) {
            Some(Token::Word(word)) => Some(word),
            _ => None,
        }
    }

    fn punct(&self, at: usize) -> Option<char> {
        match self.tokens.get(at) {
            Some(&Token::Punct(c)) => Some(c),
            _ => None,
        }
    }

    fn text(&self, at: usize) -> Option<&str> {
        match self.tokens.get(at) {
            Some(Token::Text(text)) => Some(text),
            _ => None,
        }
    }

    /// The bracket that closes the one at `open`, or the end of the source.
    fn closing(&self, open: usize) -> usize {
        let mut depth = 0;
        for at in open..self.tokens.len() {
            match self.punct(at) {
                Some('(' | '[' | '{') => depth += 1,
                Some(')' | ']' | '}') => depth -= 1,
                _ => continue,
            }
            if depth == 0 {
                return at;
            }
        }
        self.tokens.len()
    }
}

struct Function {
    file: usize,
    name: String,
    /// The tokens from `fn` to the closing brace.
    start: usize,
    end: usize,
    is_test: bool,
    is_public: bool,
}

/// The functions of `source` that have a body.
fn functions(file: usize, source: &Source) -> Vec<Function> {
    let test_attribute = lex("#[test]");
    let mut found: Vec<Function> = Vec::new();
    let mut previous = 0;
    for start in 0..source.tokens.len() {
        if source.word(start) != Some("fn") {
            continue;
        }
        let Some(name) = source.word(start + 1) else {
            continue;
        };
        // The body's brace, or the `;` of a declaration, outside the signature's brackets.
        let mut brackets = 0;
        let open = (start + 2..source.tokens.len()).find(|&at| {
            match source.punct(at) {
                Some('(' | '[') => brackets += 1,
                Some(')' | ']') => brackets -= 1,
                Some('{' | ';') => return brackets == 0,
                _ => {}
            }
            false
        });
        let Some(open) = open.filter(|&open| source.punct(open) == Some('{')) else {
            continue;
        };
        // The attributes and visibility of this function follow whatever item came before it.
        let head = &source.tokens[previous..start];
        let after = head
            .iter()
            .rposition(|t| matches!(t, Token::Punct('}' | ';' | '{')))
            .map_or(0, |at| at + 1);
        let head = &head[after..];
        found.push(Function {
            file,
            name: name.to_owned(),
            start,
            end: source.closing(open),
            is_test: head
                .windows(test_attribute.len())
                .any(|w| w == test_attribute),
            is_public: head
                .iter()
                .any(|t| matches!(t, Token::Word(w) if w == "pub")),
        });
        previous = start;
    }
    found
}

/// A mark: the function it stands on or in, and its reason.
struct Mark {
    function: usize,
    reason: String,
}

#[derive(Default)]
struct Found {
    /// Tests that do not run off Linux, and tests that run with a step left out, by reason.
    ignored: BTreeMap<String, BTreeSet<String>>,
    stepped: BTreeMap<String, BTreeSet<String>>,
    problems: Vec<String>,
}

fn well_formed(reason: &str) -> bool {
    reason
        .split_once(": ")
        .is_some_and(|(kind, why)| KINDS.contains(&kind) && why.split_whitespace().count() > 2)
}

/// The reason of the whole-test mark that starts at `at`, and where its condition names the
/// system.
fn whole_mark(source: &Source, at: usize) -> Option<(&str, usize)> {
    let form = lex(r#"#[cfg_attr(not(target_os = "linux"), ignore ="#);
    if !source.tokens[at..].starts_with(&form) {
        return None;
    }
    let reason = source.text(at + form.len())?;
    let mut end = at + form.len() + 1;
    if source.punct(end) == Some(',') {
        end += 1;
    }
    if source.punct(end) != Some(')') || source.punct(end + 1) != Some(']') {
        return None;
    }
    let condition = form
        .iter()
        .position(|t| matches!(t, Token::Word(w) if w == "target_os"))
        .expect("the form names it");
    Some((reason, at + condition))
}

/// The places in a `cfg` condition that choose by operating system.
fn system_conditions(source: &Source) -> BTreeSet<usize> {
    let mut found = BTreeSet::new();
    for at in 0..source.tokens.len() {
        if !matches!(source.word(at), Some("cfg" | "cfg_attr" | "cfg_select")) {
            continue;
        }
        let open = at
            + if source.punct(at + 1) == Some('!') {
                2
            } else {
                1
            };
        if !matches!(source.punct(open), Some('(' | '[' | '{')) {
            continue;
        }
        for inner in open..source.closing(open) {
            // A segment of a path, such as `std::os::unix`, is no condition.
            let in_path =
                source.punct(inner - 1) == Some(':') || source.punct(inner + 1) == Some(':');
            if source
                .word(inner)
                .is_some_and(|word| SYSTEM_CONDITIONS.contains(&word))
                && !in_path
            {
                found.insert(inner);
            }
        }
    }
    found
}

/// Whether the source takes `OS` or `FAMILY` from `std::env::consts`, or renames that module.
fn reads_system_constant(source: &Source, at: usize) -> bool {
    let is_constant = |at: usize| matches!(source.word(at), Some("OS" | "FAMILY"));
    if source.word(at) != Some("consts") {
        return false;
    }
    if source.word(at + 1) == Some("as") {
        return true;
    }
    if source.punct(at + 1) != Some(':') || source.punct(at + 2) != Some(':') {
        return false;
    }
    match source.punct(at + 3) {
        Some('{') => (at + 3..source.closing(at + 3)).any(is_constant),
        Some('*') => true,
        _ => is_constant(at + 3),
    }
}

/// What the `on_linux` at `at` is: a step with its reason, an import, or a mistake.
fn gate_use(source: &Source, at: usize) -> Result<Option<&str>, &'static str> {
    // An import reaches back to `use` without leaving what a use tree can hold.
    let imported = (0..at)
        .rev()
        .take_while(|&i| !matches!(source.punct(i), Some(';' | '(' | ')' | '=')))
        .any(|i| source.word(i) == Some("use"));
    if imported {
        return match source.word(at + 1) {
            Some("as") => Err("`on_linux` imported under another name"),
            _ => Ok(None),
        };
    }
    let before = at.checked_sub(1);
    if before.is_some_and(|i| source.word(i) == Some("fn") || source.punct(i) == Some('.'))
        || source.punct(at + 1) != Some('(')
    {
        return Err("`on_linux` used other than in a direct call");
    }
    let reason = source.text(at + 2).filter(|_| {
        source.punct(at + 3) == Some(')')
            || source.punct(at + 3) == Some(',') && source.punct(at + 4) == Some(')')
    });
    reason
        .map(Some)
        .ok_or("`on_linux` without a reason written out")
}

/// Whether the body of `caller` calls something named `name`.
fn calls(source: &Source, caller: &Function, name: &str) -> bool {
    (caller.start + 2..caller.end)
        .any(|at| source.word(at) == Some(name) && source.punct(at + 1) == Some('('))
}

/// The tests that are `of` or call it, directly or through other functions.
fn tests_reaching(sources: &[Source], all: &[Function], of: usize) -> BTreeSet<String> {
    let mut seen = BTreeSet::from([of]);
    let mut queue = vec![of];
    let mut tests = BTreeSet::new();
    while let Some(next) = queue.pop() {
        let callee = &all[next];
        if callee.is_test {
            tests.insert(format!("{}: {}", sources[callee.file].path, callee.name));
            continue;
        }
        for (index, caller) in all.iter().enumerate() {
            let visible = callee.is_public || caller.file == callee.file;
            if visible && calls(&sources[caller.file], caller, &callee.name) && seen.insert(index) {
                queue.push(index);
            }
        }
    }
    tests
}

fn scan(sources: &[Source]) -> Found {
    let mut found = Found::default();
    let mut all = Vec::new();
    let mut marks = Vec::new();
    let mut steps = Vec::new();
    for (file, source) in sources.iter().enumerate() {
        let first = all.len();
        all.extend(functions(file, source));
        let here = &all[first..];
        let line = |what: &str| format!("{}: {what}", source.path);

        // The conditions that are part of a whole test's mark.
        let mut accounted = BTreeSet::new();
        for at in 0..source.tokens.len() {
            let Some((reason, condition)) = whole_mark(source, at) else {
                continue;
            };
            accounted.insert(condition);
            match here.iter().position(|f| f.start > at) {
                Some(next) if here[next].is_test => marks.push(Mark {
                    function: first + next,
                    reason: reason.to_owned(),
                }),
                _ => found.problems.push(line("a mark that stands on no test")),
            }
        }
        let constants = (0..source.tokens.len()).filter(|&at| reads_system_constant(source, at));
        for at in system_conditions(source).into_iter().chain(constants) {
            if !accounted.contains(&at) {
                let name = source.word(at).expect("a condition is a word");
                found.problems.push(line(&format!(
                    "`{name}` outside tests/platform and not a test's mark with a reason"
                )));
            }
        }
        for at in 0..source.tokens.len() {
            if source.word(at) != Some("on_linux") {
                continue;
            }
            let reason = match gate_use(source, at) {
                Ok(Some(reason)) => reason,
                Ok(None) => continue,
                Err(why) => {
                    found.problems.push(line(why));
                    continue;
                }
            };
            // The innermost function around the call.
            match here.iter().rposition(|f| f.start < at && at < f.end) {
                Some(around) => steps.push(Mark {
                    function: first + around,
                    reason: reason.to_owned(),
                }),
                None => found.problems.push(line("`on_linux` outside a function")),
            }
        }
    }

    for (mark, whole) in marks
        .iter()
        .map(|mark| (mark, true))
        .chain(steps.iter().map(|mark| (mark, false)))
    {
        let function = &all[mark.function];
        let place = format!("{}: {}", sources[function.file].path, function.name);
        if !well_formed(&mark.reason) {
            found.problems.push(format!(
                "{place}: the reason {:?} is not `<kind>: <why>` with a kind of {KINDS:?}",
                mark.reason
            ));
        }
        let tests = tests_reaching(sources, &all, mark.function);
        if tests.is_empty() {
            found
                .problems
                .push(format!("{place}: no test reaches this step"));
        }
        let by_reason = if whole {
            &mut found.ignored
        } else {
            &mut found.stepped
        };
        by_reason
            .entry(mark.reason.clone())
            .or_default()
            .extend(tests);
    }

    // A test that does not run has no step to leave out.
    let not_run: BTreeSet<&String> = found.ignored.values().flatten().collect();
    for tests in found.stepped.values_mut() {
        tests.retain(|test| !not_run.contains(test));
    }
    found.stepped.retain(|_, tests| !tests.is_empty());
    found
}

fn collect(folder: &Path, into: &mut Vec<PathBuf>) {
    for entry in fs::read_dir(folder).expect("list a source folder") {
        let path = entry.expect("a folder entry").path();
        if path.is_dir() {
            if path.file_name().is_some_and(|name| name != "target") {
                collect(&path, into);
            }
        } else if path.extension().is_some_and(|e| e == "rs") {
            into.push(path);
        }
    }
}

fn list(title: &str, by_reason: &BTreeMap<String, BTreeSet<String>>) {
    println!("\n{title}");
    for (reason, tests) in by_reason {
        println!("\n  {reason}");
        for test in tests {
            println!("    {test}");
        }
    }
}

fn count(by_reason: &BTreeMap<String, BTreeSet<String>>, kind: &str) -> usize {
    by_reason
        .iter()
        .filter(|(reason, _)| reason.starts_with(kind))
        .flat_map(|(_, tests)| tests)
        .collect::<BTreeSet<_>>()
        .len()
}

#[test]
fn every_platform_mark_gives_a_reason() {
    let crates = Path::new(env!("CARGO_MANIFEST_DIR"))
        .parent()
        .expect("the crate sits in crates/");
    let mut paths = Vec::new();
    for root in ROOTS {
        collect(&crates.join(root), &mut paths);
    }
    paths.sort();
    let sources: Vec<Source> = paths
        .iter()
        .filter_map(|path| {
            let name = path
                .strip_prefix(crates)
                .expect("under crates/")
                .to_str()
                .expect("a UTF-8 source path");
            if EXEMPT.iter().any(|exempt| name.starts_with(exempt)) {
                return None;
            }
            let text = fs::read_to_string(path).expect("read a source file");
            Some(Source::read(name, &text))
        })
        .collect();
    let found = scan(&sources);

    list("Tests that do not run off Linux:", &found.ignored);
    list(
        "Tests that run off Linux with a step left out:",
        &found.stepped,
    );
    println!();
    for (title, by_reason) in [("not run", &found.ignored), ("with a step", &found.stepped)] {
        for kind in KINDS {
            println!("{title}, {kind}: {}", count(by_reason, kind));
        }
        println!("{title}, in all: {}", count(by_reason, ""));
    }
    assert!(found.problems.is_empty(), "{}", found.problems.join("\n"));
    assert!(
        !found.ignored.is_empty() && !found.stepped.is_empty(),
        "the check read no marks"
    );
}

/// The groups of files or folders whose paths differ only in case, each in order.
fn case_clashes<'a>(files: impl IntoIterator<Item = &'a str>) -> Vec<Vec<&'a str>> {
    let mut spellings: BTreeMap<String, BTreeSet<&str>> = BTreeMap::new();
    for file in files {
        let ends = file.match_indices('/').map(|(at, _)| at);
        for end in ends.chain([file.len()]) {
            let path = &file[..end];
            spellings
                .entry(path.to_lowercase())
                .or_default()
                .insert(path);
        }
    }
    spellings
        .into_values()
        .filter(|paths| paths.len() > 1)
        .map(|paths| paths.into_iter().collect())
        .collect()
}

/// The usual volume of a Mac holds only one of two such files, so a checkout there lacks the
/// other. Git knows both on every system. A copy of the sources without Git's folder is not
/// checked.
#[test]
fn no_two_tracked_files_differ_only_in_case() {
    let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../..");
    if !root.join(".git").exists() {
        println!("no .git folder, so the tracked files are unknown");
        return;
    }
    let listed = Command::new("git")
        // A container can hold the checkout under another user, which Git refuses by itself.
        .args(["-c", "safe.directory=*", "ls-files", "-z"])
        .current_dir(&root)
        .output()
        .expect("run git");
    assert!(
        listed.status.success(),
        "git ls-files: {}",
        String::from_utf8_lossy(&listed.stderr)
    );
    let files = String::from_utf8(listed.stdout).expect("tracked names are UTF-8");
    let clashes = case_clashes(files.split_terminator('\0'));
    assert!(!files.is_empty(), "git lists the tracked files");
    assert!(
        clashes.is_empty(),
        "these names differ only in case: {clashes:?}"
    );
}

#[test]
fn a_name_that_differs_only_in_case_is_found() {
    assert_eq!(
        case_clashes(["a/One.java", "a/Two.java", "a/one.java"]),
        [["a/One.java", "a/one.java"]]
    );
    assert_eq!(
        case_clashes(["Tests/a", "tests/b"]),
        [["Tests", "tests"]],
        "a folder clashes too"
    );
    assert!(case_clashes(["a/b", "a/c", "b/a"]).is_empty());
}

fn scan_text(text: &str) -> Found {
    scan(&[Source::read("a.rs", text)])
}

#[test]
fn a_mark_is_read_however_it_is_laid_out() {
    let found = scan_text(
        r##"
        use crate::platform::{self, on_linux};

        /// Says `target_os` in a comment.
        /* outer /* inner */ target_os */
        #[test]
        #[cfg_attr(
            not(target_os = "linux"),
            ignore = "Linux only: there is no such thing",
        )]
        fn whole() {
            let text = r#"target_os { "#;
            let target_os_name = "cfg!(target_os)";
            let brace = '{';
            std::os::unix::fs::symlink(text, target_os_name);
            helper(text);
        }

        fn helper<'a>(x: &'a str) {
            if !on_linux(
                "needs a macOS port: there is no such thing",
            ) {}
        }

        #[test]
        fn stepped() {
            helper("on_linux(x) }");
        }
        "##,
    );
    assert_eq!(found.problems, Vec::<String>::new());
    let tests = |by_reason: &BTreeMap<String, BTreeSet<String>>| {
        by_reason.values().flatten().cloned().collect::<Vec<_>>()
    };
    assert_eq!(tests(&found.ignored), ["a.rs: whole"]);
    assert_eq!(tests(&found.stepped), ["a.rs: stepped"]);
}

#[test]
fn a_mark_without_a_reason_is_reported() {
    for text in [
        r#"#[test] #[cfg_attr(not(target_os = "linux"), ignore)] fn a() {}"#,
        r#"#[test] #[cfg_attr(not(target_os = "linux"), ignore = "Linux")] fn a() {}"#,
        r#"#[test] #[cfg_attr(target_os = "macos", ignore = "Linux only: a b c")] fn a() {}"#,
        r#"#[cfg(target_os = "linux")] #[test] fn a() {}"#,
        r#"#[cfg(unix)] #[test] fn a() {}"#,
        r#"#[cfg(windows)] #[test] fn a() {}"#,
        r#"#[cfg(any(unix, miri))] #[test] fn a() {}"#,
        r#"#[test] fn a() { if cfg!(target_os = "linux") {} }"#,
        r#"#[test] fn a() { if cfg!(target_env = "gnu") {} }"#,
        r#"#[test] fn a() { if cfg!(target_vendor = "unknown") {} }"#,
        r#"#[test] fn a() { if std::env::consts::OS == "linux" {} }"#,
        r#"use std::env::consts::{ARCH, OS};"#,
        r#"#[test] fn a() { on_linux(REASON); }"#,
        r#"#[test] fn a() { on_linux("because it does"); }"#,
        r#"#[test] fn a() { use crate::platform::on_linux as linux; if linux("") {} }"#,
        r#"#[test] fn a() { if (on_linux)("") {} }"#,
        r#"#[test] fn a() { let gate = on_linux; if gate("") {} }"#,
        r#"#[test] fn a() { run(on_linux); }"#,
        r#"fn unused() { on_linux("Linux only: there is no such thing"); }"#,
    ] {
        assert_eq!(scan_text(text).problems.len(), 1, "{text}");
    }
}

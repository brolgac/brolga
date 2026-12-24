//! Which runtime entries can switch tasks, read from the compiled runtime.
//!
//! The runtime is built unoptimized, so no call is inlined away, and each section of its archive
//! that refers to another is an edge. A walk backwards from the stack switch finds everything
//! that reaches it. The walk ends at:
//!
//! - a function that stops its task for good, at once or after others run, and so never returns
//!   to its caller;
//! - the table of runtime specs and `Class`'s vtable, which hold entries' addresses and call
//!   none; the compiler follows dispatch through a vtable itself;
//! - `enum_constants_table`, which initializes an enum and so may wait for another task. The
//!   compiler counts that wait through the enum's initialization, for the entries the test names.
//!
//! A call through the scheduler's table, `JRT_TASK_PATHS`, leaves no reference to its target.
//! For each field whose function reaches the switch, the walk adds the functions whose source
//! calls through that field. A program that can register a hook has `JRT_HOOK_TASK_PATHS`
//! instead, so its walk is a second one, and finds the waits that switch only there.
//!
//! The walk cannot see any other indirect call, a switch compiled in only without debug
//! assertions, or Java code the runtime calls back into, which `VIRTUAL_CALLBACKS` and
//! `ENUM_VALUES_CALLERS` list.

use std::{
    collections::{BTreeMap, BTreeSet},
    fs,
    path::PathBuf,
    process::Command,
};

use brolga_rt::MaySwitch;
use object::{
    Object, ObjectSection, ObjectSymbol, RelocationTarget, SectionIndex, SectionKind,
    SymbolSection, read::archive::ArchiveFile,
};

use crate::common::workspace_root;

/// The functions of `tasks.rs` that never return to their caller. `hooked_halt` lets the hooks
/// run before it stops its task.
const NEVER_RETURN: [&str; 3] = ["stop", "end_task", "hooked_halt"];

/// Whether `name` is a mapping symbol, such as `$x` or `$d`, with which aarch64 objects mark
/// where code and data start. It names no function or static.
fn is_mapping_symbol(name: &str) -> bool {
    matches!(name.split('.').next(), Some("$x" | "$d"))
}

/// The runtime as a graph of the archive's sections.
#[derive(Default)]
struct Archive {
    /// The nodes that refer to each node.
    referrers: Vec<Vec<usize>>,
    /// Every symbol a section defines, with its node.
    symbols: Vec<(String, usize)>,
}

impl Archive {
    fn read(bytes: &[u8]) -> Self {
        let archive = ArchiveFile::parse(bytes).expect("the runtime is an archive");
        let members: Vec<object::File<'_>> = archive
            .members()
            .map(|member| member.expect("an archive member reads"))
            .filter_map(|member| {
                let data = member.data(bytes).expect("an archive member reads");
                object::File::parse(data).ok()
            })
            .collect();
        let mut graph = Archive::default();
        let mut nodes: BTreeMap<(usize, usize), usize> = BTreeMap::new();
        for (m, file) in members.iter().enumerate() {
            for section in file.sections() {
                nodes.insert((m, section.index().0), graph.referrers.len());
                graph.referrers.push(Vec::new());
            }
        }
        let node = |m: usize, section: SectionIndex| nodes[&(m, section.0)];
        let mut globals: BTreeMap<&str, Vec<usize>> = BTreeMap::new();
        for (m, file) in members.iter().enumerate() {
            for symbol in file.symbols() {
                let SymbolSection::Section(section) = symbol.section() else {
                    continue;
                };
                let name = symbol.name().expect("a symbol has a UTF-8 name");
                if is_mapping_symbol(name) {
                    continue;
                }
                graph.symbols.push((name.to_owned(), node(m, section)));
                if symbol.is_global() {
                    globals.entry(name).or_default().push(node(m, section));
                }
            }
        }
        for (m, file) in members.iter().enumerate() {
            for section in file.sections() {
                // Unwind and debug tables refer to code without running it.
                if !matches!(
                    section.kind(),
                    SectionKind::Text
                        | SectionKind::Data
                        | SectionKind::ReadOnlyData
                        | SectionKind::ReadOnlyDataWithRel
                        | SectionKind::ReadOnlyString
                ) || section.name().is_ok_and(|n| n == ".eh_frame")
                {
                    continue;
                }
                let from = node(m, section.index());
                for (_, relocation) in section.relocations() {
                    match relocation.target() {
                        RelocationTarget::Section(to) => graph.referrers[node(m, to)].push(from),
                        RelocationTarget::Symbol(index) => {
                            let symbol = file
                                .symbol_by_index(index)
                                .expect("a relocation names a symbol");
                            match symbol.section() {
                                SymbolSection::Section(to) => {
                                    graph.referrers[node(m, to)].push(from);
                                }
                                _ => {
                                    let name = symbol.name().expect("a symbol has a UTF-8 name");
                                    for &to in globals.get(name).into_iter().flatten() {
                                        graph.referrers[to].push(from);
                                    }
                                }
                            }
                        }
                        _ => {}
                    }
                }
            }
        }
        graph
    }

    /// The nodes of the functions whose symbol `matches`, of which there is at least one.
    fn find(&self, what: &str, matches: impl Fn(&str) -> bool) -> Vec<usize> {
        let found: Vec<usize> = self
            .symbols
            .iter()
            .filter(|(name, _)| matches(name))
            .map(|&(_, node)| node)
            .collect();
        assert!(!found.is_empty(), "the runtime defines no {what}");
        found
    }

    /// The nodes of the function or static `name`: an exported one, or one at the top of
    /// `module`, the crate's root when `None`.
    fn item(&self, module: Option<&str>, name: &str) -> Vec<usize> {
        if name.starts_with("jrt_") {
            return self.find(name, |symbol| symbol == name);
        }
        // Both of rustc's manglings spell a path as its parts, each behind its length. The
        // older one follows the path with a hash.
        let module = module.map_or_else(String::new, |m| format!("{}{m}", m.len()));
        let path = format!("9brolga_rt{module}{}{name}", name.len());
        self.find(name, |symbol| {
            symbol
                .split_once(&path)
                .is_some_and(|(_, rest)| rest.is_empty() || rest.starts_with("17h"))
        })
    }

    /// The symbols that name the node `node`.
    fn names(&self, node: usize) -> impl Iterator<Item = &str> {
        self.symbols
            .iter()
            .filter(move |(name, at)| *at == node && !name.is_empty())
            .map(|(name, _)| name.as_str())
    }

    /// Marks `from` and everything that reaches it, without passing through `ends`.
    fn reach(&self, from: Vec<usize>, ends: &BTreeSet<usize>, reached: &mut [bool]) {
        let mut work = from;
        while let Some(node) = work.pop() {
            if ends.contains(&node) || std::mem::replace(&mut reached[node], true) {
                continue;
            }
            work.extend(&self.referrers[node]);
        }
    }
}

/// Builds the runtime with no optimization, and returns its archive.
fn unoptimized_runtime() -> PathBuf {
    let root = workspace_root();
    let target = std::env::var_os("CARGO_TARGET_DIR")
        .map_or_else(|| root.join("target"), PathBuf::from)
        .join("may-switch");
    // A run under a sanitizer sets flags of its own; the workspace's apply without them.
    let status = Command::new("cargo")
        .args([
            "build",
            "--profile",
            "dev",
            "-p",
            "brolga-rt",
            "--target-dir",
        ])
        .arg(&target)
        .env_remove("RUSTFLAGS")
        .env_remove("CARGO_ENCODED_RUSTFLAGS")
        .current_dir(&root)
        .status()
        .expect("failed to invoke cargo build -p brolga-rt");
    assert!(status.success(), "building the unoptimized runtime failed");
    target.join("debug").join("libbrolga_rt.a")
}

/// Each of the runtime's source files, by module name, without its unit tests.
fn sources() -> BTreeMap<String, String> {
    let folder = workspace_root().join("crates/brolga-rt/src");
    fs::read_dir(folder)
        .expect("the runtime's sources are a folder")
        .map(|entry| entry.expect("a folder entry reads").path())
        .filter(|path| path.extension().is_some_and(|e| e == "rs"))
        .map(|path| {
            let module = path
                .file_stem()
                .and_then(|s| s.to_str())
                .expect("a source file has a UTF-8 name")
                .to_owned();
            let text = fs::read_to_string(&path).expect("a source file reads");
            let code = text
                .split("\n#[cfg(test)]\nmod tests {")
                .next()
                .expect("split yields the text before the tests")
                .lines()
                .filter(|line| !line.trim_start().starts_with("//"))
                .collect::<Vec<_>>()
                .join("\n");
            (module, code)
        })
        .collect()
}

/// The name of the function a top-level line declares.
fn declared(line: &str) -> Option<&str> {
    if line.starts_with(' ') {
        return None;
    }
    let (_, rest) = line.split_once("fn ")?;
    rest.split(|c: char| !(c.is_alphanumeric() || c == '_'))
        .next()
}

/// The fields of the table `name`, each with the function of `tasks.rs` it holds. A field that
/// holds none is left out.
fn table<'a>(tasks: &'a str, name: &str) -> Vec<(&'a str, &'a str)> {
    let (_, rest) = tasks
        .split_once(&format!(
            "pub static {name}: Cooperative = Cooperative {{\n"
        ))
        .expect("tasks.rs defines the table");
    let (body, _) = rest.split_once("\n};").expect("the table ends");
    body.lines()
        .map(|line| {
            let entry = line.trim().trim_end_matches(',');
            entry.split_once(": ").unwrap_or((entry, entry))
        })
        .filter(|&(field, value)| value != "None" && field != "reserved")
        .map(|(field, value)| {
            let some = value
                .strip_prefix("Some(")
                .and_then(|v| v.strip_suffix(')'));
            (field, some.unwrap_or(value))
        })
        .collect()
}

/// The functions, by module, whose source calls through the table's `field`. A field that is
/// read for a later call would hide that call, so it panics.
fn callers<'a>(sources: &'a BTreeMap<String, String>, field: &str) -> Vec<(&'a str, &'a str)> {
    let access = format!(".{field}");
    let mut found = Vec::new();
    for (module, code) in sources {
        let mut function = None;
        for line in code.lines() {
            function = declared(line).or(function);
            for (at, _) in line.match_indices(&access) {
                let after = &line[at + access.len()..];
                if after.starts_with(|c: char| c.is_alphanumeric() || c == '_') {
                    continue;
                }
                // An optional field is called as `tasks.field.expect("…")(…)`.
                if after.starts_with(")(") || after.starts_with(".expect(") {
                    let function = function.expect("a call sits in a function");
                    found.push((module.as_str(), function));
                } else {
                    assert!(
                        after.starts_with('('),
                        "{module}.rs reads the table's `{field}` without calling it: {line}"
                    );
                }
            }
        }
    }
    assert!(!found.is_empty(), "nothing calls through `{field}`");
    found
}

#[test]
fn mapping_symbols_are_told_from_names() {
    for name in ["$x", "$d", "$x.1", "$d.realdata"] {
        assert!(is_mapping_symbol(name), "{name} is a mapping symbol");
    }
    for name in ["jrt_enum_label", "_ZN9brolga_rt5tasks4stopE", "$xyz", "x"] {
        assert!(!is_mapping_symbol(name), "{name} names something");
    }
}

/// The runtime entries listed as [`MaySwitch::Yes`] are the ones that can switch tasks and
/// return, and in a program that can register a hook `SWITCHING_WAITS` are the only others. An
/// entry left out that can reach the switch would let compiled code keep what it read before the
/// call.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: the relocations are read from an ELF archive"
)]
fn runtime_entries_that_can_switch_are_listed() {
    let bytes = fs::read(unoptimized_runtime()).expect("the runtime archive reads");
    let archive = Archive::read(&bytes);
    let sources = sources();
    let tasks = &sources["tasks"];

    let mut ends: BTreeSet<usize> = ["runtime_fn_specs", "hook_entries", "CLASS_VTABLE"]
        .into_iter()
        .flat_map(|name| archive.item(None, name))
        .collect();
    let enum_lookup = archive.item(None, "enum_constants_table");
    let initializing: BTreeSet<&str> = enum_lookup
        .iter()
        .flat_map(|&node| &archive.referrers[node])
        .flat_map(|&from| archive.names(from))
        .collect();
    let counted: BTreeSet<&str> = brolga_rt::ENUM_VALUES_CALLERS
        .iter()
        .copied()
        // Compiled for `JavaEnumLabelOp`, whose initialization the compiler follows.
        .chain(["jrt_enum_label"])
        .collect();
    assert_eq!(
        initializing, counted,
        "the entries that initialize an enum, and those the compiler counts that for"
    );
    ends.extend(enum_lookup);
    for name in NEVER_RETURN {
        let declaration = tasks
            .lines()
            .find(|line| declared(line) == Some(name))
            .unwrap_or_else(|| panic!("tasks.rs declares `{name}`"));
        assert!(declaration.contains("-> !"), "`{name}` can return");
        ends.extend(archive.item(Some("tasks"), name));
    }

    let specs = brolga_rt::runtime_fn_specs();
    let mut listed: BTreeSet<&str> = specs
        .iter()
        .filter(|spec| spec.may_switch == MaySwitch::Yes)
        .map(|spec| spec.name)
        .collect();
    for (paths, waits) in [
        ("JRT_TASK_PATHS", &[][..]),
        ("JRT_HOOK_TASK_PATHS", &brolga_rt::shutdown::SWITCHING_WAITS),
    ] {
        listed.extend(waits);
        let reached = reaching_the_switch(&archive, &sources, paths, &ends);
        let can_switch: BTreeSet<&str> = specs
            .iter()
            .filter(|spec| {
                archive
                    .item(None, spec.name)
                    .iter()
                    .any(|&node| reached[node])
            })
            .map(|spec| spec.name)
            .collect();
        assert_eq!(
            listed, can_switch,
            "the entries listed as able to switch, and those the runtime shows can with {paths}"
        );
        // A hook entry switches on the same paths as the base it takes the place of.
        for entry in brolga_rt::hook_entries() {
            let switches = archive
                .item(None, entry.spec.name)
                .iter()
                .any(|&node| reached[node]);
            assert_eq!(
                switches,
                listed.contains(entry.base),
                "`{}` and `{}` switch alike",
                entry.spec.name,
                entry.base
            );
        }
    }
}

/// Which nodes reach the stack switch in a program whose task paths are the table `paths`.
fn reaching_the_switch(
    archive: &Archive,
    sources: &BTreeMap<String, String>,
    paths: &str,
    ends: &BTreeSet<usize>,
) -> Vec<bool> {
    let mut reached = vec![false; archive.referrers.len()];
    let switch = archive.find("stack switch", |symbol| symbol.contains("switch_stacks"));
    archive.reach(switch, ends, &mut reached);
    let mut followed = BTreeSet::new();
    loop {
        let switching: Vec<&str> = table(&sources["tasks"], paths)
            .into_iter()
            .filter(|&(field, function)| {
                !followed.contains(field)
                    && archive
                        .item(Some("tasks"), function)
                        .iter()
                        .any(|&node| reached[node])
            })
            .map(|(field, _)| field)
            .collect();
        if switching.is_empty() {
            break;
        }
        for field in switching {
            followed.insert(field);
            for (module, function) in callers(sources, field) {
                // `lib.rs` is the crate's root.
                let module = (module != "lib").then_some(module);
                archive.reach(archive.item(module, function), ends, &mut reached);
            }
        }
    }
    reached
}

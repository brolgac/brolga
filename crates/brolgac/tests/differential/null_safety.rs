//! JSpecify's null annotations as `--check` reads them. The expected tables come from what
//! `javap -v -p` prints of the same class files, so nobody types them.

use std::{
    collections::{BTreeMap, BTreeSet},
    fs,
    path::{Path, PathBuf},
    process::Command,
};

use brolga_frontend::{CodeStatus, Declared, KnownFacts, NullTables, Nullness};
use brolgac::{CheckReport, CheckSections, CompilerError, project::NullSafetyLevel};
use ristretto_classfile::{ClassFile, attributes::Attribute};
use tempfile::TempDir;

use super::common::{
    CachedJavac, collect_files_with_ext, compile_java_stages, javac_command,
    jspecify_annotations_cp, runtime_staticlib, stdlib_classes, stdlib_dir, workspace_root,
};

#[path = "null_places.rs"]
mod places;

#[path = "null_rules.rs"]
mod rules;

// ---- class files -------------------------------------------------------------------------

/// Compiles `sources` on top of the annotations.
fn compile(sources: &[PathBuf], options: &[&str]) -> TempDir {
    let dir = TempDir::new().expect("a temporary folder");
    let mut annotations = Vec::new();
    collect_files_with_ext(jspecify_annotations_cp(), "class", &mut annotations);
    let javac = javac_command()
        .args(options)
        .arg("-cp")
        .arg(jspecify_annotations_cp())
        .arg("-d")
        .arg(dir.path())
        .args(sources)
        .cached_output()
        .expect("javac runs");
    assert!(
        javac.status.success(),
        "{}",
        String::from_utf8_lossy(&javac.stderr)
    );
    dir
}

fn fixture_sources() -> Vec<PathBuf> {
    let mut sources = Vec::new();
    collect_files_with_ext(
        &workspace_root().join("tests/nullmarks"),
        "java",
        &mut sources,
    );
    sources.sort();
    assert!(!sources.is_empty(), "no fixtures");
    sources
}

fn class_files(dir: &Path) -> Vec<PathBuf> {
    let mut files = Vec::new();
    collect_files_with_ext(dir, "class", &mut files);
    files.sort();
    files
}

fn binaries(dir: &Path) -> Vec<Vec<u8>> {
    class_files(dir)
        .iter()
        .map(|p| fs::read(p).expect("a class file"))
        .collect()
}

/// The whole-input check with `level = "error"`, so that what it reports refuses the program.
fn check_strict(
    classes: &[Vec<u8>],
    stdlib: &[Vec<u8>],
    packages: Option<&[String]>,
) -> Result<CheckReport, CompilerError> {
    brolgac::check::check_whole_program_with_null_safety(
        classes,
        KnownFacts::default(),
        stdlib,
        packages,
        NullSafetyLevel::Error,
    )
}

/// The same for what `entry`'s `main` reaches.
fn check_from_main(
    classes: &[Vec<u8>],
    stdlib: &[Vec<u8>],
    entry: &str,
) -> Result<CheckReport, CompilerError> {
    check_from_main_knowing(classes, KnownFacts::default(), stdlib, entry)
}

fn check_from_main_knowing(
    classes: &[Vec<u8>],
    known: KnownFacts,
    stdlib: &[Vec<u8>],
    entry: &str,
) -> Result<CheckReport, CompilerError> {
    let sections = CheckSections {
        null_safety_level: NullSafetyLevel::Error,
        ..CheckSections::default()
    };
    brolgac::check_reachable_program_with_sections(classes, known, stdlib, entry, sections)
}

fn check_whole(classes: &[Vec<u8>], packages: &[&str]) -> Result<CheckReport, CompilerError> {
    let packages: Vec<String> = packages.iter().map(|&p| p.to_owned()).collect();
    check_strict(classes, &[], Some(&packages))
}

fn tables_of(classes: &[Vec<u8>]) -> NullTables {
    check_whole(classes, &["app"])
        .expect("the check runs")
        .null_tables
        .expect("the program has annotations")
}

// ---- what javap prints -------------------------------------------------------------------

#[derive(Debug, Default, Clone)]
struct Annotation {
    /// The simple name, such as `Nullable`.
    name: String,
    target: String,
    parameter: Option<usize>,
    type_parameter: Option<usize>,
    path: Vec<String>,
}

#[derive(Debug, Default)]
struct Member {
    header: String,
    descriptor: String,
    flags: String,
    signature: Option<String>,
    /// The flags and name of each `MethodParameters` row.
    parameters: Vec<(String, String)>,
    types: Vec<Annotation>,
    declarations: Vec<String>,
    has_code: bool,
    /// Slot to name, from `LocalVariableTable`.
    locals: BTreeMap<usize, String>,
}

#[derive(Debug, Default)]
struct Javap {
    name: String,
    superclass: String,
    flags: String,
    signature: Option<String>,
    types: Vec<Annotation>,
    declarations: Vec<String>,
    members: Vec<Member>,
    /// `InnerClasses`: name, outer name.
    inner: Vec<(String, Option<String>, bool)>,
    enclosing: Option<(String, Option<(String, String)>)>,
    /// The parameter count of the type each lambda body is used at, by name and descriptor.
    lambdas: BTreeMap<(String, String), usize>,
}

fn after<'a>(line: &'a str, mark: &str) -> Option<&'a str> {
    line.split_once(mark).map(|(_, rest)| rest.trim())
}

/// The number of parameters of a method descriptor.
fn descriptor_types(descriptor: &str) -> (Vec<String>, String) {
    let (parameters, result) = descriptor
        .strip_prefix('(')
        .and_then(|d| d.split_once(')'))
        .expect("a method descriptor");
    (split_types(parameters), result.to_owned())
}

/// Splits concatenated type signatures or descriptors.
fn split_types(text: &str) -> Vec<String> {
    let mut types = Vec::new();
    let mut start = 0;
    let mut depth = 0;
    let mut in_name = false;
    for (i, c) in text.char_indices() {
        match c {
            '<' => depth += 1,
            '>' => depth -= 1,
            'L' | 'T' if !in_name => in_name = true,
            ';' if depth == 0 => {
                types.push(text[start..=i].to_owned());
                start = i + 1;
                in_name = false;
            }
            'B' | 'C' | 'D' | 'F' | 'I' | 'J' | 'S' | 'Z' | 'V' if !in_name && depth == 0 => {
                types.push(text[start..=i].to_owned());
                start = i + 1;
            }
            _ => {}
        }
    }
    types
}

/// The type parameters that lead `signature`, each with its first bound, and what follows.
fn type_parameters(signature: &str) -> (Vec<(String, String)>, &str) {
    let Some(rest) = signature.strip_prefix('<') else {
        return (Vec::new(), signature);
    };
    let mut depth = 0;
    let end = rest
        .find(|c| match c {
            '<' => {
                depth += 1;
                false
            }
            '>' if depth == 0 => true,
            '>' => {
                depth -= 1;
                false
            }
            _ => false,
        })
        .expect("closed type parameters");
    let mut inside = &rest[..end];
    let mut found = Vec::new();
    while let Some((name, bounds)) = inside.split_once(':') {
        let bounds = bounds.trim_start_matches(':');
        let first = split_types(bounds).into_iter().next().expect("a bound");
        inside = &bounds[first.len()..];
        while let Some(more) = inside.strip_prefix(':') {
            inside = &more[split_types(more)[0].len()..];
        }
        found.push((name.to_owned(), first));
    }
    (found, &rest[end + 1..])
}

fn parse_javap(text: &str) -> Javap {
    let mut class = Javap::default();
    let mut pool: BTreeMap<String, String> = BTreeMap::new();
    let lines: Vec<&str> = text.lines().collect();
    let mut in_body = false;
    let mut section = "";
    let mut code_section = "";
    let mut lambda_arguments: Vec<String> = Vec::new();
    for (i, &line) in lines.iter().enumerate() {
        let indent = line.len() - line.trim_start().len();
        let text = line.trim();
        if text == "{" && indent == 0 {
            in_body = true;
            section = "";
            continue;
        }
        if text == "}" && indent == 0 {
            in_body = false;
            section = "";
            continue;
        }
        if let Some((index, entry)) = text.split_once(" = ")
            && index.starts_with('#')
            && let Some(comment) = after(entry, "//")
        {
            pool.insert(index.to_owned(), comment.to_owned());
            continue;
        }
        let top = if in_body { 4 } else { 0 };
        if in_body && indent == 2 && text.ends_with(';') {
            class.members.push(Member {
                header: text.to_owned(),
                ..Member::default()
            });
            section = "";
            continue;
        }
        if indent == top && !text.is_empty() {
            section = text.split(':').next().unwrap_or_default();
            if !in_body {
                if let Some(rest) = after(text, "flags:") {
                    class.flags = rest.to_owned();
                } else if text.starts_with("Signature:") {
                    class.signature = after(text, "//").map(str::to_owned);
                } else if text.starts_with("EnclosingMethod:") {
                    let numbers = after(text, ":").expect("indexes");
                    let numbers = numbers.split_whitespace().next().expect("indexes");
                    let (owner, method) = numbers.split_once('.').expect("two indexes");
                    let owner = pool[owner].clone();
                    let method = (method != "#0").then(|| {
                        let (name, descriptor) = pool[method].split_once(':').expect("name");
                        (name.trim_matches('"').to_owned(), descriptor.to_owned())
                    });
                    class.enclosing = Some((owner, method));
                }
                continue;
            }
        }
        if indent == 2 && !in_body {
            // The header block and class attribute rows.
            if let Some(rest) = after(text, "flags:") {
                class.flags = rest.to_owned();
            }
            if text.starts_with("this_class:") {
                class.name = after(text, "//").expect("a name").to_owned();
            }
            if text.starts_with("super_class:") {
                class.superclass = after(text, "//").unwrap_or_default().to_owned();
            }
        }
        if !in_body && section == "InnerClasses" && text.starts_with(['#', 'p', 's', 'f', 'a']) {
            let comment = after(text, "//").expect("an inner class");
            let mut words = comment.split("class ").map(str::trim);
            let first = words.next().unwrap_or_default();
            let name = words.next().expect("a class");
            let name = name.trim_end_matches(" of").to_owned();
            let outer = words.next().map(str::to_owned);
            // An anonymous class has no simple name before the comment's first word.
            let _ = first;
            let modifiers = text.split('#').next().unwrap_or_default();
            class
                .inner
                .push((name, outer, modifiers.contains("static")));
        }
        if !in_body && section == "BootstrapMethods" {
            if indent >= 6 && text.starts_with('#') {
                let value = text.split_once(' ').expect("an argument").1;
                lambda_arguments.push(value.to_owned());
                if lambda_arguments.len() == 3
                    && let Some(handle) = lambda_arguments[1].split_once(' ')
                    && let Some((owner_and_name, descriptor)) = handle.1.split_once(':')
                    && let Some((owner, name)) = owner_and_name.rsplit_once('.')
                    && owner == class.name
                    && lambda_arguments[2].starts_with('(')
                {
                    let used_at = descriptor_types(&lambda_arguments[2]).0.len();
                    class
                        .lambdas
                        .insert((name.to_owned(), descriptor.to_owned()), used_at);
                }
            } else if text.contains("REF_") {
                lambda_arguments.clear();
            }
        }
        let annotations = matches!(
            section,
            "RuntimeVisibleTypeAnnotations" | "RuntimeVisibleAnnotations"
        );
        if annotations && text.contains("(") && text.starts_with(|c: char| c.is_ascii_digit()) {
            let full = lines[i + 1].trim();
            let name = full
                .strip_prefix("org.jspecify.annotations.")
                .map(str::to_owned);
            let Some(name) = name else { continue };
            let (types, declarations) = match class.members.last_mut() {
                Some(member) if in_body => (&mut member.types, &mut member.declarations),
                _ => (&mut class.types, &mut class.declarations),
            };
            if section == "RuntimeVisibleAnnotations" {
                declarations.push(name);
                continue;
            }
            let details = after(text, "():").expect("a target");
            let mut annotation = Annotation {
                name,
                target: details.split(',').next().expect("a target").to_owned(),
                ..Annotation::default()
            };
            let number = |key: &str| {
                after(details, key).map(|rest| {
                    rest.split(|c: char| !c.is_ascii_digit())
                        .next()
                        .expect("digits")
                        .parse()
                        .expect("a number")
                })
            };
            // A bound's `param_index` is the type parameter's.
            if annotation.target.ends_with("TYPE_PARAMETER_BOUND") {
                annotation.type_parameter = number("param_index=");
            } else {
                annotation.parameter = number("param_index=");
            }
            if let Some(path) = after(details, "location=[") {
                let path = path.trim_end_matches(']');
                annotation.path = path.split(", ").map(str::to_owned).collect();
            }
            types.push(annotation);
            continue;
        }
        let Some(member) = class.members.last_mut().filter(|_| in_body) else {
            continue;
        };
        if let Some(rest) = text.strip_prefix("descriptor:").filter(|_| indent == 4) {
            member.descriptor = rest.trim().to_owned();
        } else if let Some(rest) = text.strip_prefix("flags:").filter(|_| indent == 4) {
            member.flags = rest.to_owned();
        } else if text.starts_with("Signature:") && indent == 4 {
            member.signature = after(text, "//").map(str::to_owned);
        } else if section == "MethodParameters" && indent == 6 && !text.starts_with("Name ") {
            let mut words = text.split_whitespace();
            let name = if text.starts_with("<no name>") {
                words.nth(1);
                "<none>".to_owned()
            } else {
                words.next().expect("a name").to_owned()
            };
            let flags: Vec<&str> = words.collect();
            member.parameters.push((flags.join(" "), name));
        } else if section == "Code" {
            member.has_code = true;
            if indent == 6 {
                code_section = text.split(':').next().unwrap_or_default();
            } else if code_section == "LocalVariableTable"
                && !text.starts_with("Start")
                && !text.is_empty()
            {
                let words: Vec<&str> = text.split_whitespace().collect();
                // A slot's first entry at offset 0 is the parameter.
                if words.len() >= 5 && words[0] == "0" {
                    let slot = words[2].parse().expect("a slot");
                    member.locals.insert(slot, words[3].to_owned());
                }
            }
        }
    }
    class
}

fn javap(dir: &Path) -> BTreeMap<String, Javap> {
    let files: Vec<PathBuf> = class_files(dir);
    files
        .iter()
        .map(|file| {
            let out = Command::new("javap")
                .args(["-v", "-p"])
                .arg(file)
                .output()
                .expect("javap runs");
            assert!(out.status.success(), "javap failed for {}", file.display());
            let class = parse_javap(&String::from_utf8_lossy(&out.stdout));
            assert!(!class.name.is_empty(), "no name in {}", file.display());
            (class.name.clone(), class)
        })
        .collect()
}

// ---- the expectation ---------------------------------------------------------------------

fn said(annotations: &[String]) -> Option<bool> {
    let marked = annotations.iter().any(|a| a == "NullMarked");
    let unmarked = annotations.iter().any(|a| a == "NullUnmarked");
    (marked != unmarked).then_some(marked)
}

struct Oracle<'a> {
    classes: &'a BTreeMap<String, Javap>,
}

impl Oracle<'_> {
    fn method_named<'c>(class: &'c Javap, name: &str, descriptor: &str) -> Option<&'c Member> {
        class.members.iter().find(|m| {
            m.descriptor == descriptor && Self::method_name(class, m).as_deref() == Some(name)
        })
    }

    /// `None` for a field.
    fn method_name(class: &Javap, member: &Member) -> Option<String> {
        if member.header == "static {};" {
            return Some("<clinit>".to_owned());
        }
        let (before, _) = member.header.split_once('(')?;
        let last = before.split_whitespace().last().expect("a name");
        let binary = class.name.replace('/', ".");
        Some(if last == binary {
            "<init>".to_owned()
        } else {
            last.to_owned()
        })
    }

    fn around(&self, class: &Javap) -> Option<(&Javap, Option<&Member>)> {
        if let Some((owner, method)) = &class.enclosing {
            let owner = self.classes.get(owner)?;
            let method = method
                .as_ref()
                .and_then(|(name, descriptor)| Self::method_named(owner, name, descriptor));
            return Some((owner, method));
        }
        let outer = class
            .inner
            .iter()
            .find(|(name, ..)| *name == class.name)?
            .1
            .as_ref()?;
        Some((self.classes.get(outer)?, None))
    }

    fn marked(&self, class: &Javap) -> bool {
        if let Some(mark) = said(&class.declarations) {
            return mark;
        }
        match self.around(class) {
            Some((outer, method)) => method
                .and_then(|m| said(&m.declarations))
                .unwrap_or_else(|| self.marked(outer)),
            None => {
                let package = class.name.rsplit_once('/').map_or("", |(p, _)| p);
                self.classes
                    .get(&format!("{package}/package-info"))
                    .and_then(|info| said(&info.declarations))
                    .unwrap_or(false)
            }
        }
    }

    fn method_marked(&self, class: &Javap, member: &Member) -> bool {
        if let Some(mark) = said(&member.declarations) {
            return mark;
        }
        let name = Self::method_name(class, member).expect("a method");
        if let Some(rest) = name.strip_prefix("lambda$") {
            let host = rest.rsplit_once('$').expect("a number").0;
            let host = match host {
                "new" => "<init>",
                "static" => "<clinit>",
                other => other,
            };
            let marks: BTreeSet<bool> = class
                .members
                .iter()
                .filter(|m| Self::method_name(class, m).as_deref() == Some(host))
                .map(|m| said(&m.declarations).unwrap_or_else(|| self.marked(class)))
                .collect();
            if marks.len() == 1 {
                return marks.contains(&true);
            }
        }
        self.marked(class)
    }

    /// Whether the type variable `name`, seen from `member` of `class`, excludes null.
    fn excludes_null(&self, class: &Javap, member: Option<&Member>, name: &str) -> bool {
        let declared = |signature: Option<&str>| {
            let (parameters, _) = type_parameters(signature.unwrap_or_default());
            let index = parameters.iter().position(|(n, _)| n == name)?;
            Some((index, parameters[index].1.clone()))
        };
        let found = member.and_then(|m| {
            let found = declared(m.signature.as_deref())?;
            Some((found, &m.types, self.method_marked(class, m), Some(m)))
        });
        let found = found.or_else(|| {
            let found = declared(class.signature.as_deref())?;
            Some((found, &class.types, self.marked(class), None))
        });
        let Some(((index, bound), types, marked, member_of)) = found else {
            let (outer, method) = self.around(class).expect("the variable is declared");
            return self.excludes_null(outer, method, name);
        };
        let annotated = types.iter().any(|a| {
            a.target.ends_with("TYPE_PARAMETER_BOUND")
                && a.type_parameter == Some(index)
                && a.name == "Nullable"
                // One within a type argument of the bound is not on the bound.
                && a.path.iter().all(|s| s == "INNER_TYPE")
        });
        if annotated || !marked {
            return false;
        }
        match bound.strip_prefix('T') {
            Some(next) => self.excludes_null(class, member_of, next.trim_end_matches(';')),
            None => true,
        }
    }

    /// How many `INNER_TYPE` steps lead to the class that `ty` names: one for each class around
    /// it that it is not static in. `None` for a local class, and for what names no class.
    fn depth(class: &Javap, ty: &str) -> Option<usize> {
        let mut name = String::new();
        let mut arguments = 0;
        for c in ty.trim_start_matches('[').strip_prefix('L')?.chars() {
            match c {
                '<' => arguments += 1,
                '>' => arguments -= 1,
                ';' => {}
                '.' if arguments == 0 => name.push('$'),
                c if arguments == 0 => name.push(c),
                _ => {}
            }
        }
        let mut steps = 0;
        loop {
            match class.inner.iter().find(|(n, ..)| *n == name) {
                Some((_, _, true)) | None => return Some(steps),
                Some((_, outer, false)) => name = outer.clone()?,
            }
            steps += 1;
        }
    }

    /// The levels of `ty` as `annotations` and the defaults give them.
    fn declared(
        &self,
        ty: &str,
        annotations: &[&Annotation],
        marked: bool,
        class: &Javap,
        member: Option<&Member>,
    ) -> Option<Declared> {
        let dimensions = ty.len() - ty.trim_start_matches('[').len();
        let element = &ty[dimensions..];
        let reference = element.starts_with(['L', 'T']);
        let count = dimensions + usize::from(reference);
        if count == 0 {
            return None;
        }
        let variable = element
            .strip_prefix('T')
            .map(|v| v.trim_end_matches(';').to_owned());
        let levels = (0..count)
            .map(|level| {
                // An annotation on a level has that many `ARRAY` steps and none within type
                // arguments. One on the element has as many `INNER_TYPE` steps as it is nested;
                // with fewer it is on a class around it.
                let here: BTreeSet<&str> = annotations
                    .iter()
                    .filter(|a| {
                        a.path.iter().filter(|s| *s == "ARRAY").count() == level
                            && a.path.iter().all(|s| s == "ARRAY" || s == "INNER_TYPE")
                            && (level < dimensions
                                || Self::depth(class, element).is_none_or(|depth| {
                                    a.path.iter().filter(|s| *s == "INNER_TYPE").count() == depth
                                }))
                    })
                    .map(|a| a.name.as_str())
                    .collect();
                match (here.contains("Nullable"), here.contains("NonNull")) {
                    (true, false) => Nullness::Nullable,
                    (false, true) => Nullness::NonNull,
                    (true, true) => Nullness::Unspecified,
                    (false, false) if !marked => Nullness::Unspecified,
                    (false, false) => match &variable {
                        Some(name)
                            if level + 1 == count && !self.excludes_null(class, member, name) =>
                        {
                            Nullness::Unspecified
                        }
                        _ => Nullness::NonNull,
                    },
                }
            })
            .collect();
        Some(Declared {
            levels,
            variable: variable.is_some(),
            root_explicit: {
                let here: BTreeSet<_> = annotations
                    .iter()
                    .filter(|a| {
                        a.path.iter().all(|s| s == "INNER_TYPE")
                            && (if dimensions > 0 {
                                a.path.is_empty()
                            } else {
                                Self::depth(class, element).is_none_or(|d| a.path.len() == d)
                            })
                    })
                    .map(|a| a.name.as_str())
                    .collect();
                here.contains("Nullable") != here.contains("NonNull")
            },
        })
    }

    fn unspecified(ty: &str) -> Option<Declared> {
        let dimensions = ty.len() - ty.trim_start_matches('[').len();
        let element = &ty[dimensions..];
        let count = dimensions + usize::from(element.starts_with(['L', 'T']));
        (count > 0).then(|| Declared {
            levels: vec![Nullness::Unspecified; count],
            variable: element.starts_with('T'),
            root_explicit: false,
        })
    }

    /// The positions in the descriptor that the source declares, in order.
    fn source_positions(&self, class: &Javap, member: &Member) -> Vec<usize> {
        let name = Self::method_name(class, member).expect("a method");
        let count = descriptor_types(&member.descriptor).0.len();
        if name.starts_with("lambda$") {
            let own = class.lambdas[&(name, member.descriptor.clone())];
            return (count - own..count).collect();
        }
        let anonymous = class.enclosing.is_some()
            && class.name.rsplit_once('$').is_some_and(|(_, last)| {
                !last.is_empty() && last.bytes().all(|b| b.is_ascii_digit())
            });
        if member.flags.contains("ACC_SYNTHETIC") || (name == "<init>" && anonymous) {
            return Vec::new();
        }
        (0..count)
            .filter(|&i| {
                let flags = member.parameters.get(i).map_or("", |p| p.0.as_str());
                let outer_this = i == 0
                    && name == "<init>"
                    && class.superclass != "java/lang/Record"
                    && flags.contains("mandated");
                !outer_this && !flags.contains("synthetic")
            })
            .collect()
    }

    /// The tables as `javap`'s text gives them, with the fixtures' project being `app`.
    fn tables(&self) -> BTreeMap<String, brolga_frontend::ClassNullness> {
        let mut tables = BTreeMap::new();
        for class in self.classes.values() {
            if class.name.ends_with("package-info") || class.flags.contains("ACC_SYNTHETIC") {
                continue;
            }
            let mut table = brolga_frontend::ClassNullness::default();
            for member in &class.members {
                let synthetic =
                    member.flags.contains("ACC_SYNTHETIC") || member.flags.contains("ACC_BRIDGE");
                let Some(name) = Self::method_name(class, member) else {
                    if synthetic {
                        continue;
                    }
                    let field = member
                        .header
                        .trim_end_matches(';')
                        .split_whitespace()
                        .last()
                        .expect("a field name");
                    let ty = member.signature.as_deref().unwrap_or(&member.descriptor);
                    let on_field: Vec<&Annotation> = member
                        .types
                        .iter()
                        .filter(|a| a.target == "FIELD")
                        .collect();
                    table.fields.insert(
                        (field.to_owned(), member.descriptor.clone()),
                        self.declared(ty, &on_field, self.marked(class), class, None),
                    );
                    continue;
                };
                let lambda = synthetic && name.starts_with("lambda$");
                let marked = self.method_marked(class, member);
                let judged = !synthetic || lambda;
                let (erased, erased_result) = descriptor_types(&member.descriptor);
                let (generic, generic_result) = match &member.signature {
                    Some(signature) => {
                        let (_, rest) = type_parameters(signature);
                        let (parameters, result) = descriptor_types(rest);
                        let result = result.split('^').next().expect("a result").to_owned();
                        (Some(parameters), Some(result))
                    }
                    None => (None, None),
                };
                let positions = self.source_positions(class, member);
                let parameters = erased
                    .iter()
                    .enumerate()
                    .map(|(position, erased_type)| {
                        let index = positions.iter().position(|&p| p == position);
                        let ty = match &generic {
                            Some(g) if g.len() == erased.len() => Some(&g[position]),
                            Some(g) => index.and_then(|i| g.get(i)),
                            None => Some(erased_type),
                        };
                        let (Some(index), Some(ty)) = (index, ty) else {
                            return Self::unspecified(ty.unwrap_or(erased_type));
                        };
                        let on_parameter: Vec<&Annotation> = member
                            .types
                            .iter()
                            .filter(|a| {
                                a.target == "METHOD_FORMAL_PARAMETER" && a.parameter == Some(index)
                            })
                            .collect();
                        self.declared(ty, &on_parameter, marked && !lambda, class, Some(member))
                    })
                    .collect();
                let result = generic_result.unwrap_or(erased_result);
                let on_return: Vec<&Annotation> = member
                    .types
                    .iter()
                    .filter(|a| a.target == "METHOD_RETURN")
                    .collect();
                let returns = if synthetic && !lambda {
                    Self::unspecified(&result)
                } else {
                    self.declared(&result, &on_return, marked && !lambda, class, Some(member))
                };
                let code = match () {
                    () if !marked || !judged => CodeStatus::Unspecified,
                    () if class.name.starts_with("app/") => CodeStatus::Checked,
                    () => CodeStatus::Declared,
                };
                table.methods.insert(
                    brolga_frontend::MethodName {
                        name,
                        descriptor: member.descriptor.clone(),
                    },
                    brolga_frontend::MethodNullness {
                        code,
                        parameters,
                        returns,
                        counted: judged && member.has_code,
                        // No fixture here is annotated `Generated`.
                        generated: false,
                    },
                );
            }
            tables.insert(class.name.clone(), table);
        }
        tables
    }
}

fn assert_tables_are_javaps(dir: &Path) -> NullTables {
    let actual = tables_of(&binaries(dir));
    let classes = javap(dir);
    let expected = Oracle { classes: &classes }.tables();
    assert_eq!(
        actual.classes.keys().collect::<Vec<_>>(),
        expected.keys().collect::<Vec<_>>()
    );
    for (name, expected) in &expected {
        let actual = &actual.classes[name];
        assert_eq!(actual.ignored, 0, "ignored annotations of {name}");
        assert_eq!(actual.fields, expected.fields, "fields of {name}");
        assert_eq!(
            actual.methods.keys().collect::<Vec<_>>(),
            expected.methods.keys().collect::<Vec<_>>(),
            "methods of {name}"
        );
        for (method, expected) in &expected.methods {
            assert_eq!(actual.methods[method], *expected, "{name} {method:?}");
        }
    }
    actual
}

/// Uses no index of the class file's: in the fixtures a parameter is `@Nullable` where its name
/// starts with `maybe`, and `javac -g` names each slot.
fn assert_maybe_parameters_are_the_nullable_ones(dir: &Path, tables: &NullTables) {
    let classes = javap(dir);
    let mut maybes = 0;
    for (name, table) in &tables.classes {
        let class = &classes[name];
        let anonymous = name
            .rsplit_once('$')
            .is_some_and(|(_, last)| last.bytes().all(|b| b.is_ascii_digit()));
        for member in &class.members {
            let Some(method) = Oracle::method_name(class, member) else {
                continue;
            };
            if member.locals.is_empty()
                || (method == "<init>" && anonymous)
                || member.flags.contains("ACC_BRIDGE")
            {
                continue;
            }
            let id = brolga_frontend::MethodName {
                name: method,
                descriptor: member.descriptor.clone(),
            };
            let mut slot = usize::from(!member.flags.contains("ACC_STATIC"));
            let (types, _) = descriptor_types(&member.descriptor);
            // A captured variable keeps its name, and nobody declares it on a lambda's method.
            let captured = class
                .lambdas
                .get(&(id.name.clone(), id.descriptor.clone()))
                .map_or(0, |own| types.len() - own);
            for (position, (ty, declared)) in
                types.iter().zip(&table.methods[&id].parameters).enumerate()
            {
                if position >= captured
                    && let Some(declared) = declared
                    && let Some(local) = member.locals.get(&slot)
                {
                    let maybe = local.starts_with("maybe");
                    assert_eq!(
                        declared.nullness() == Nullness::Nullable,
                        maybe,
                        "{name} {id:?} parameter `{local}`: {declared:?}"
                    );
                    maybes += usize::from(maybe);
                }
                slot += if ty == "J" || ty == "D" { 2 } else { 1 };
            }
        }
    }
    assert!(maybes >= 20, "only {maybes} nullable parameters were seen");
}

// ---- the tests ---------------------------------------------------------------------------

#[test]
fn null_tables_are_what_javap_prints() {
    let dir = compile(&fixture_sources(), &["-g", "-parameters"]);
    let tables = assert_tables_are_javaps(dir.path());
    assert_maybe_parameters_are_the_nullable_ones(dir.path(), &tables);
}

#[test]
fn null_tables_are_what_javap_prints_without_names_of_parameters() {
    let dir = compile(&fixture_sources(), &[]);
    assert_tables_are_javaps(dir.path());
}

/// Class files without `MethodParameters`, as an older `javac` writes them.
#[test]
fn null_tables_hold_without_method_parameters() {
    let dir = compile(&fixture_sources(), &["-g"]);
    let stripped: Vec<Vec<u8>> = binaries(dir.path())
        .iter()
        .map(|bytes| {
            let mut class = ClassFile::from_slice(bytes).expect("parses");
            for method in &mut class.methods {
                method
                    .attributes
                    .retain(|a| !matches!(a, Attribute::MethodParameters { .. }));
            }
            let mut out = Vec::new();
            class.to_bytes(&mut out).expect("writes");
            out
        })
        .collect();
    let without = tables_of(&stripped);
    let with = tables_of(&binaries(dir.path()));
    // Which parameters an anonymous class or a `values` method adds is told by other things.
    for (name, class) in &with.classes {
        for (method, expected) in &class.methods {
            assert_eq!(
                without.classes[name].methods[method].parameters, expected.parameters,
                "{name} {method:?}"
            );
        }
    }
}

// ---- bridges ------------------------------------------------------------------------------

/// `javac` copies annotations to the bridges it writes, whose own types they do not fit.
#[test]
fn bridges_carry_annotations_that_do_not_fit_and_are_not_read() {
    let dir = compile(&fixture_sources(), &[]);
    let classes = javap(dir.path());
    let carried: Vec<&Annotation> = ["Scheduling", "Rows", "Arrays", "Nested", "Shown"]
        .iter()
        .flat_map(|name| {
            let annotated: Vec<&Annotation> = classes[&format!("app/Bridges${name}")]
                .members
                .iter()
                .filter(|m| m.flags.contains("ACC_BRIDGE"))
                .flat_map(|m| &m.types)
                .collect();
            assert!(!annotated.is_empty(), "no annotated bridge in {name}");
            annotated
        })
        .collect();
    // A bridge has no `Signature`, so none of these fits it.
    assert!(
        carried
            .iter()
            .any(|a| a.target == "METHOD_TYPE_PARAMETER_BOUND")
    );
    for step in ["TYPE_ARGUMENT", "ARRAY", "INNER_TYPE"] {
        assert!(
            carried
                .iter()
                .any(|a| a.path.iter().any(|s| s.starts_with(step))),
            "no {step} path on a bridge"
        );
    }
    let tables = tables_of(&binaries(dir.path()));
    let ignored: usize = tables.classes.values().map(|class| class.ignored).sum();
    assert_eq!(ignored, 0);
}

// ---- annotations that fit nowhere ---------------------------------------------------------

/// Changes the first type annotation that `change` takes, and returns the file.
fn damage(
    bytes: &[u8],
    change: impl Fn(&mut ristretto_classfile::attributes::TypeAnnotation) -> bool,
) -> Vec<u8> {
    let mut class = ClassFile::from_slice(bytes).expect("parses");
    let mut done = false;
    let attributes = class
        .fields
        .iter_mut()
        .flat_map(|f| &mut f.attributes)
        .chain(class.methods.iter_mut().flat_map(|m| &mut m.attributes))
        .chain(&mut class.attributes);
    for attribute in attributes {
        if let Attribute::RuntimeVisibleTypeAnnotations {
            type_annotations, ..
        } = attribute
        {
            done = done || type_annotations.iter_mut().any(&change);
        }
    }
    assert!(done, "nothing to damage");
    let mut out = Vec::new();
    class.to_bytes(&mut out).expect("writes");
    out
}

#[test]
fn an_annotation_that_fits_nowhere_builds_and_leaves_its_place_unspecified() {
    use ristretto_classfile::attributes::{TargetPath, TargetType, TypeAnnotation};
    let dir = TempDir::new().expect("a temporary folder");
    let source = dir.path().join("Broken.java");
    fs::write(
        &source,
        "import java.util.List;
         import org.jspecify.annotations.*;
         @NullMarked
         public class Broken<T extends @NonNull Object> {
             @NonNull String field;
             List<@Nullable String> list;
             T value;
             void take(@NonNull String s, String t) {}
             public static void main(String[] args) {}
         }",
    )
    .expect("writes");
    let out = compile(&[source], &[]);
    let good = fs::read(out.path().join("Broken.class")).expect("the class");
    let step = |kind, index| TargetPath {
        type_path_kind: kind,
        type_argument_index: index,
    };
    let is_field =
        |a: &TypeAnnotation| matches!(a.target_type, TargetType::Empty { target_type: 0x13 });
    let on_field = |path: Vec<TargetPath>| {
        move |a: &mut TypeAnnotation| {
            let field = is_field(a);
            if field {
                a.type_path.clone_from(&path);
            }
            field
        }
    };
    // The list's annotation is the one that has a path.
    let on_list = |path: Vec<TargetPath>| {
        move |a: &mut TypeAnnotation| {
            let list = !a.type_path.is_empty();
            if list {
                a.type_path.clone_from(&path);
            }
            list
        }
    };
    let bound = |type_parameter: u8, bound: u8| {
        move |a: &mut TypeAnnotation| {
            if let TargetType::TypeParameterBound {
                type_parameter_index,
                bound_index,
                ..
            } = &mut a.target_type
            {
                (*type_parameter_index, *bound_index) = (type_parameter, bound);
                return true;
            }
            false
        }
    };
    let parameter = |a: &mut TypeAnnotation| {
        if let TargetType::FormalParameter {
            formal_parameter_index,
            ..
        } = &mut a.target_type
        {
            *formal_parameter_index = 2;
            return true;
        }
        false
    };
    // The nullness of each level of what a case may have meant.
    let levels = |table: &brolga_frontend::ClassNullness, place: &str| -> Vec<Nullness> {
        if place == "take" {
            let (_, method) = table
                .methods
                .iter()
                .find(|(name, _)| name.name == "take")
                .expect("the method");
            return method
                .parameters
                .iter()
                .flatten()
                .flat_map(|p| p.levels.clone())
                .collect();
        }
        let (_, declared) = table
            .fields
            .iter()
            .find(|((name, _), _)| name == place)
            .expect("the field");
        declared.as_ref().expect("a reference").levels.clone()
    };
    let cases = [
        ("parameter index", "take", damage(&good, parameter)),
        (
            "array step on a class",
            "field",
            damage(&good, on_field(vec![step(0, 0)])),
        ),
        (
            "inner step on a top-level class",
            "field",
            damage(&good, on_field(vec![step(1, 0)])),
        ),
        (
            "wildcard step alone",
            "field",
            damage(&good, on_field(vec![step(2, 0)])),
        ),
        (
            "type argument of a plain class",
            "field",
            damage(&good, on_field(vec![step(3, 0)])),
        ),
        (
            "type argument out of range",
            "list",
            damage(&good, on_list(vec![step(3, 1)])),
        ),
        (
            "wildcard step on an exact argument",
            "list",
            damage(&good, on_list(vec![step(3, 0), step(2, 0)])),
        ),
        (
            "type parameter out of range",
            "value",
            damage(&good, bound(1, 0)),
        ),
        ("bound out of range", "value", damage(&good, bound(0, 1))),
        (
            "a parameter's target on a field",
            "field",
            damage(&good, |a| {
                let field = is_field(a);
                if field {
                    a.target_type = TargetType::FormalParameter {
                        target_type: 0x16,
                        formal_parameter_index: 0,
                    };
                }
                field
            }),
        ),
        (
            "annotation type out of the pool",
            "field",
            damage(&good, |a| {
                a.type_index = 60_000;
                true
            }),
        ),
    ];
    let table_of = |bytes: &[u8]| {
        check_whole(&[bytes.to_vec()], &[""])
            .expect("the check runs")
            .null_tables
            .expect("the class has annotations")
            .classes
            .remove("Broken")
            .expect("the class")
    };
    let untouched = table_of(&good);
    assert_eq!(untouched.ignored, 0);
    for (what, place, bytes) in cases {
        assert!(
            !levels(&untouched, place).contains(&Nullness::Unspecified),
            "{what}: the place says nothing to begin with"
        );
        let table = table_of(&bytes);
        assert_eq!(table.ignored, 1, "{what}");
        assert!(
            levels(&table, place)
                .iter()
                .all(|&said| said == Nullness::Unspecified),
            "{what}: {:?}",
            levels(&table, place)
        );
        let built = TempDir::new().expect("a temporary folder");
        fs::write(built.path().join("Broken.class"), bytes).expect("writes");
        let build = Command::new(env!("CARGO_BIN_EXE_brolgac"))
            .current_dir(built.path())
            .args(["-cp", ".", "--main", "Broken", "-o", "out", "--stdlib"])
            .arg(stdlib_dir())
            .arg("--runtime")
            .arg(runtime_staticlib())
            .output()
            .expect("brolgac runs");
        assert!(
            build.status.success(),
            "{what}: {}",
            String::from_utf8_lossy(&build.stderr)
        );
    }
}

// ---- what a user sees --------------------------------------------------------------------

/// A marked main package with a lambda, an unmarked package below it, a marked library and an
/// unmarked method nobody calls.
fn counted_program() -> TempDir {
    let dir = TempDir::new().expect("a temporary folder");
    let sources = [
        (
            "app/package-info.java",
            "@org.jspecify.annotations.NullMarked package app;",
        ),
        (
            "app/Main.java",
            "package app;
             public class Main {
                 public static void main(String[] args) {
                     app.sub.Below.take();
                     lib.Library.give();
                     Runnable r = () -> {};
                     r.run();
                 }
                 static void unreached() {}
             }",
        ),
        (
            "app/sub/Below.java",
            "package app.sub; public class Below { public static void take() {} }",
        ),
        (
            "lib/Library.java",
            "package lib;
             @org.jspecify.annotations.NullMarked
             public class Library { public static void give() {} }",
        ),
    ];
    let paths: Vec<PathBuf> = sources
        .iter()
        .map(|(name, text)| {
            let path = dir.path().join("src").join(name);
            fs::create_dir_all(path.parent().expect("a folder")).expect("folders");
            fs::write(&path, text).expect("writes");
            path
        })
        .collect();
    let classes = dir.path().join("classes");
    fs::create_dir(&classes).expect("a folder");
    let annotations = workspace_root().join("tests/annotations");
    let mut annotation_sources = Vec::new();
    collect_files_with_ext(&annotations, "java", &mut annotation_sources);
    compile_java_stages(&[annotation_sources, paths], &classes);
    dir
}

#[test]
fn check_reads_scopes_through_the_declaration_tables() {
    let dir = counted_program();
    let bytes = binaries(&dir.path().join("classes"));
    for packages in [vec!["app"], vec!["lib"]] {
        let report = check_whole(&bytes, &packages).expect("check runs");
        let tables = report.null_tables.as_ref().expect("annotations read");
        for name in ["app/Main", "lib/Library"] {
            let method = tables.classes[name]
                .methods
                .values()
                .find(|m| m.counted)
                .expect("method");
            assert_eq!(
                method.code,
                if packages[0] == name.split('/').next().expect("package") {
                    CodeStatus::Checked
                } else {
                    CodeStatus::Declared
                }
            );
        }
        assert!(!report.format_text().contains("Null safety"));
        assert!(
            serde_json::from_str::<serde_json::Value>(&report.format_json())
                .expect("JSON")
                .get("null_safety")
                .is_none()
        );
    }
}

#[test]
fn a_program_without_annotations_has_no_null_safety_block() {
    let dir = TempDir::new().expect("a temporary folder");
    let source = dir.path().join("Main.java");
    // Naming the annotations in a string is not having one.
    fs::write(
        &source,
        "public class Main { public static void main(String[] args) {
             System.out.println(\"Lorg/jspecify/annotations/Nullable;\"); } }",
    )
    .expect("writes");
    let out = compile(&[source], &[]);
    let report =
        check_from_main(&binaries(out.path()), stdlib_classes(), "Main").expect("the check runs");
    assert_eq!(report.null_tables, None);
    assert!(!report.format_json().contains("null_safety"));
    assert!(!report.format_text().contains("Null safety"));
}

#[test]
fn flow_checks_each_condition_and_each_sink_on_original_bytecode() {
    let out = compile(
        &[
            workspace_root().join("tests/nullflow/Flow.java"),
            workspace_root().join("tests/nullflow/Library.java"),
            workspace_root().join("tests/nullflow/Switches.java"),
        ],
        &["-g"],
    );
    let packages = [String::new()];
    let report =
        check_strict(&binaries(out.path()), stdlib_classes(), Some(&packages)).expect("check runs");
    for class in &report.program_classes {
        for method in &class.methods {
            let nulls: Vec<_> = method
                .findings
                .iter()
                .filter(|f| {
                    matches!(
                        f.kind,
                        brolga_frontend::FindingKind::NullDereference { .. }
                            | brolga_frontend::FindingKind::NullForNonNull { .. }
                    )
                })
                .collect();
            if method.name.starts_with("bad")
                && !matches!(
                    method.name.as_str(),
                    "badCapture" | "badCopies" | "badLocal" | "badAnonymous"
                )
            {
                assert!(
                    !nulls.is_empty(),
                    "{} has no finding: {}",
                    method.name,
                    report.format_text()
                );
            }
            if method.name == "badOnceAfterDereference" {
                assert_eq!(
                    nulls.len(),
                    1,
                    "a completed dereference must narrow its receiver"
                );
            }
            if method.name.starts_with("safe") {
                assert!(nulls.is_empty(), "{}: {nulls:?}", method.name);
            }
            if method.name.starts_with("lambda$badCapture$")
                || method.name.starts_with("lambda$badCopies$")
            {
                assert!(!nulls.is_empty(), "capture lost its nullable state");
            }
            if method.name.starts_with("lambda$safeCapture$")
                || method.name.starts_with("lambda$safeCopies$")
            {
                assert!(nulls.is_empty(), "capture lost its narrowed state");
            }
            if class.class.contains("Switches$") && method.name == "run" {
                assert_eq!(
                    !nulls.is_empty(),
                    class.class.ends_with("2"),
                    "{}: {nulls:?}",
                    class.class
                );
            }
            for finding in nulls {
                assert!(finding.location.bytecode_offset.is_some());
                assert!(finding.location.line.is_some());
            }
        }
    }
}

/// An argument load cannot throw or change a local. Removing it from a protected range
/// preserves JVM behavior and prevents it from hiding a premature call postcondition.
fn protect_require_call_after_loading_its_argument(dir: &Path) -> bool {
    use ristretto_classfile::{Constant, attributes::Instruction as I};
    let file = dir.join("Main.class");
    let bytes = fs::read(&file).expect("class reads");
    let mut class = ClassFile::from_slice(&bytes).expect("class parses");
    let cp = &class.constant_pool;
    let mut changed = false;
    for method in &mut class.methods {
        for attr in &mut method.attributes {
            let Attribute::Code {
                code,
                exception_table,
                ..
            } = attr
            else {
                continue;
            };
            let offsets = brolga_frontend::finding::CodeOffsets::new(code);
            for handler in exception_table {
                let start = offsets
                    .index_at(i64::from(handler.range_pc.start))
                    .expect("try start");
                let mut at = start;
                while code.get(at).is_some_and(|i| {
                    matches!(
                        i,
                        I::Aload(_)
                            | I::Aload_w(_)
                            | I::Aload_0
                            | I::Aload_1
                            | I::Aload_2
                            | I::Aload_3
                            | I::Nop
                    )
                }) {
                    at += 1;
                }
                let Some(I::Invokestatic(index)) = code.get(at) else {
                    continue;
                };
                let Some(Constant::MethodRef {
                    class_index,
                    name_and_type_index,
                }) = cp.get(*index)
                else {
                    continue;
                };
                let (name, _) = cp
                    .try_get_name_and_type(*name_and_type_index)
                    .expect("method name and descriptor");
                if cp
                    .try_get_class(*class_index)
                    .expect("owner")
                    .to_rust_string()
                    != "java/util/Objects"
                    || cp.try_get_utf8(*name).expect("name").to_rust_string() != "requireNonNull"
                {
                    continue;
                }
                let pc = offsets.byte_offset(at);
                if at > start && pc < u32::from(handler.range_pc.end) {
                    handler.range_pc.start =
                        u16::try_from(pc).expect("code is shorter than 64 KiB");
                    changed = true;
                }
            }
        }
    }
    if changed {
        let mut output = Vec::new();
        class.to_bytes(&mut output).expect("class writes");
        fs::write(file, output).expect("class replaces");
    }
    changed
}

/// Moves the call of the superclass's constructor in `Main$1` before the stores of the
/// captured variables. The JVM allows it, `javac` never writes it.
fn construct_the_superclass_first(dir: &Path) {
    use ristretto_classfile::attributes::Instruction as I;
    let file = dir.join("Main$1.class");
    let bytes = fs::read(&file).expect("class reads");
    let mut class = ClassFile::from_slice(&bytes).expect("class parses");
    let mut changed = 0;
    for method in &mut class.methods {
        for attr in &mut method.attributes {
            let Attribute::Code { code, .. } = attr else {
                continue;
            };
            if let [.., I::Aload_0, I::Invokespecial(_), I::Return] = code.as_slice() {
                let end = code.len() - 1;
                code[..end].rotate_right(2);
                changed += 1;
            }
        }
    }
    assert_eq!(changed, 1, "one constructor");
    let mut output = Vec::new();
    class.to_bytes(&mut output).expect("class writes");
    fs::write(file, output).expect("class replaces");
}

/// Makes `iconst_2` of the `iconst_1` that the method `name` returns, or that is stored in
/// the field `name`, or for "local", in a local variable. A `boolean` keeps only the low bit, so both now mean `false`.
fn turn_true_into_two(dir: &Path, name: &str) {
    use ristretto_classfile::{Constant, attributes::Instruction as I};
    let file = dir.join("Main.class");
    let bytes = fs::read(&file).expect("class reads");
    let mut class = ClassFile::from_slice(&bytes).expect("class parses");
    let cp = &class.constant_pool;
    let mut changed = 0;
    for method in &mut class.methods {
        let returns = cp.try_get_utf8(method.name_index).expect("method name") == name;
        for attr in &mut method.attributes {
            let Attribute::Code { code, .. } = attr else {
                continue;
            };
            for at in 1..code.len() {
                let wanted = match &code[at] {
                    I::Ireturn => returns,
                    I::Istore(_) | I::Istore_0 | I::Istore_1 | I::Istore_2 | I::Istore_3 => {
                        name == "local"
                    }
                    I::Putfield(index) => {
                        let Some(Constant::FieldRef {
                            name_and_type_index,
                            ..
                        }) = cp.get(*index)
                        else {
                            panic!("a field reference");
                        };
                        let (field, _) = cp
                            .try_get_name_and_type(*name_and_type_index)
                            .expect("field name");
                        cp.try_get_utf8(*field).expect("field name") == name
                    }
                    _ => false,
                };
                if wanted && code[at - 1] == I::Iconst_1 {
                    code[at - 1] = I::Iconst_2;
                    changed += 1;
                }
            }
        }
    }
    assert_eq!(changed, 1, "one `true` of {name}");
    let mut output = Vec::new();
    class.to_bytes(&mut output).expect("class writes");
    fs::write(file, output).expect("class replaces");
}

// The synthetic flag changes reflection metadata without changing field accesses or values.
fn mark_capture_field_synthetic(dir: &Path) -> usize {
    let mut count = 0;
    for file in class_files(dir) {
        let bytes = fs::read(&file).expect("class reads");
        let mut class = ClassFile::from_slice(&bytes).expect("class parses");
        let mut changed = false;
        for field in &mut class.fields {
            if class
                .constant_pool
                .try_get_utf8(field.name_index)
                .expect("field name")
                .to_rust_string()
                == "val$slot"
            {
                field.access_flags |= ristretto_classfile::FieldAccessFlags::SYNTHETIC;
                count += 1;
                changed = true;
            }
        }
        if changed {
            let mut bytes = Vec::new();
            class.to_bytes(&mut bytes).expect("class writes");
            fs::write(file, bytes).expect("class replaces");
        }
    }
    count
}

/// The stand-ins for Guava's classes, written under `dir`.
fn support_sources(dir: &Path) -> Vec<PathBuf> {
    brolga_fuzz::nullflow::SUPPORT
        .iter()
        .map(|(name, text)| {
            let path = dir.join(name);
            fs::create_dir_all(path.parent().expect("a folder")).expect("folders");
            fs::write(&path, text).expect("source writes");
            path
        })
        .collect()
}

fn class_names(classes: &[Vec<u8>]) -> BTreeSet<String> {
    classes
        .iter()
        .map(|bytes| {
            let cf = ClassFile::from_slice(bytes).expect("a class file");
            cf.class_name().expect("a name").to_rust_string()
        })
        .collect()
}

#[test]
fn flow_acceptance_oracle_runs_marked_random_programs_on_the_jvm() {
    let mut accepted = 0;
    let mut equivalent_variants = 0;
    for seed in 0..brolga_fuzz::nullflow::SEEDS {
        let dir = TempDir::new().expect("temporary folder");
        let source = dir.path().join("Main.java");
        let text = brolga_fuzz::nullflow::generate(seed);
        fs::write(&source, &text).expect("source writes");
        let mut sources = support_sources(dir.path());
        sources.push(source.clone());
        let out = compile(&sources, &[]);
        if seed == 97 {
            let before = crate::oracle::java()
                .arg("-cp")
                .arg(out.path())
                .arg("Main")
                .output()
                .expect("original JVM run");
            assert_eq!(mark_capture_field_synthetic(out.path()), 1);
            let after = crate::oracle::java()
                .arg("-cp")
                .arg(out.path())
                .arg("Main")
                .output()
                .expect("synthetic-field JVM run");
            assert_eq!(
                (before.status.code(), before.stdout, before.stderr),
                (after.status.code(), after.stdout, after.stderr.clone())
            );
            assert!(String::from_utf8_lossy(&after.stderr).contains("NullPointerException"));
        }
        if matches!(seed, 108 | 109 | 113 | 114) {
            match seed {
                108 => turn_true_into_two(out.path(), "raw"),
                109 => turn_true_into_two(out.path(), "isMissing"),
                113 => turn_true_into_two(out.path(), "local"),
                _ => construct_the_superclass_first(out.path()),
            }
            let run = crate::oracle::java()
                .arg("-cp")
                .arg(out.path())
                .arg("Main")
                .output()
                .expect("patched JVM run");
            assert!(String::from_utf8_lossy(&run.stderr).contains("NullPointerException"));
        }
        if seed < 80 && (if seed < 24 { seed } else { seed % 36 }) == 13 {
            let before = crate::oracle::java()
                .arg("-cp")
                .arg(out.path())
                .arg("Main")
                .output()
                .expect("original JVM run");
            assert!(protect_require_call_after_loading_its_argument(out.path()));
            let after = crate::oracle::java()
                .arg("-cp")
                .arg(out.path())
                .arg("Main")
                .output()
                .expect("variant JVM run");
            assert_eq!(
                (before.status.code(), before.stdout, before.stderr),
                (after.status.code(), after.stdout, after.stderr),
                "handler variant changed JVM behavior at seed {seed}"
            );
            equivalent_variants += 1;
        }
        let report =
            check_from_main(&binaries(out.path()), stdlib_classes(), "Main").expect("check runs");
        // A module's mark is the class's own, so it gives the same verdict.
        if seed >= 183 {
            fs::write(
                &source,
                text.replace("@NullMarked public class", "public class"),
            )
            .expect("source writes");
            let unmarked = compile(&sources, &[]);
            let classes = binaries(unmarked.path());
            let names = class_names(&classes)
                .into_iter()
                .filter(|name| !name.starts_with("com/google/"))
                .collect();
            let by_module = check_from_main_knowing(
                &classes,
                KnownFacts::default().marked_by_module(names),
                stdlib_classes(),
                "Main",
            )
            .expect("check runs");
            assert_eq!(
                by_module.refuses_build(),
                report.refuses_build(),
                "seed {seed} under a module's mark"
            );
        }
        // These are about calls: each is refused, and each does throw.
        let wrong_assert = brolga_fuzz::nullflow::WRONG_ASSERTS.contains(&seed);
        if wrong_assert {
            assert!(!report.refuses_build(), "seed {seed} is refused");
        } else if seed >= 117 {
            assert!(report.refuses_build(), "seed {seed} is accepted");
            let run = crate::oracle::java()
                .arg("-cp")
                .arg(out.path())
                .arg("Main")
                .output()
                .expect("JVM runs");
            assert!(
                String::from_utf8_lossy(&run.stderr).contains("NullPointerException"),
                "seed {seed} doesn't throw: {}",
                String::from_utf8_lossy(&run.stderr)
            );
        }
        if !report.refuses_build() {
            accepted += 1;
            let run = |options: &[&str]| {
                let run = crate::oracle::java()
                    .args(options)
                    .arg("-cp")
                    .arg(out.path())
                    .arg("Main")
                    .output()
                    .expect("JVM runs");
                String::from_utf8_lossy(&run.stderr).into_owned()
            };
            let stderr = run(&[]);
            if wrong_assert {
                assert!(
                    stderr.contains("NullPointerException"),
                    "seed {seed} doesn't throw: {stderr}"
                );
                let asserting = run(&["-ea"]);
                assert!(
                    asserting.contains("java.lang.AssertionError"),
                    "seed {seed} with -ea: {asserting}"
                );
            } else {
                assert!(
                    !stderr.contains("NullPointerException"),
                    "accepted seed {seed} throws NPE: {stderr}\n{text}"
                );
            }
        }
    }
    eprintln!(
        "nullflow oracle: {accepted} accepted; {equivalent_variants} equivalent handler variants"
    );
    assert!(equivalent_variants > 0);
    assert!(accepted >= 8, "too few programs accepted: {accepted}");
    assert!(accepted < 70, "too few programs refused: {accepted}");
}

#[test]
fn flow_reports_exactly_the_three_documented_example_uses() {
    let mut total = 0;
    for (path, name, expected) in [
        ("tests/benchmarks/http-server/Shop.java", "Shop", 2),
        ("examples/inventory/Inventory.java", "Inventory", 1),
    ] {
        let dir = TempDir::new().expect("temporary folder");
        let text = fs::read_to_string(workspace_root().join(path)).expect("example source");
        let text = format!(
            "import org.jspecify.annotations.*;\n{}",
            text.replace(
                &format!(
                    "public {}class {name}",
                    if name == "Shop" { "final " } else { "" }
                ),
                &format!(
                    "@NullMarked public {}class {name}",
                    if name == "Shop" { "final " } else { "" }
                )
            )
        );
        let source = dir.path().join(format!("{name}.java"));
        fs::write(&source, text).expect("source writes");
        let out = compile(&[source], &[]);
        let report =
            check_from_main(&binaries(out.path()), stdlib_classes(), name).expect("check runs");
        let nulls: Vec<_> = report
            .program_classes
            .iter()
            .flat_map(|c| &c.methods)
            .flat_map(|m| &m.findings)
            .filter(|f| {
                matches!(
                    f.kind,
                    brolga_frontend::FindingKind::NullDereference { .. }
                        | brolga_frontend::FindingKind::NullForNonNull { .. }
                )
            })
            .collect();
        assert_eq!(nulls.len(), expected, "{}", report.format_text());
        total += nulls.len();
    }
    assert_eq!(total, 3);
}

#[test]
fn flow_build_check_and_project_levels_agree_before_optimization() {
    let dir = TempDir::new().expect("temporary folder");
    let source = dir.path().join("Main.java");
    fs::write(&source,"import org.jspecify.annotations.*; @NullMarked public class Main { static void f(@Nullable String x) { x.length(); } public static void main(String[] a) { f(null); } }").expect("source writes");
    let classes = compile(&[source], &[]);
    let invoke = |level: &str, check: bool, opt: &str| {
        fs::write(
            dir.path().join("brolga.toml"),
            format!("[null-safety]\nlevel = \"{level}\"\n"),
        )
        .expect("project writes");
        let mut command = Command::new(env!("CARGO_BIN_EXE_brolgac"));
        command
            .current_dir(dir.path())
            .arg("-cp")
            .arg(classes.path())
            .args(["--main", "Main", "--stdlib"])
            .arg(stdlib_dir())
            .arg("--runtime")
            .arg(runtime_staticlib())
            .arg(opt);
        if check {
            command.arg("--check");
        } else {
            command.arg("-o").arg(dir.path().join("main"));
        }
        command.output().expect("compiler runs")
    };
    let mut errors = Vec::new();
    for opt in ["--opt-java=on", "--opt-java=off"] {
        for check in [true, false] {
            let error = invoke("error", check, opt);
            assert!(!error.status.success(), "error level accepted: {error:?}");
            let output = format!(
                "{}{}",
                String::from_utf8_lossy(&error.stdout),
                String::from_utf8_lossy(&error.stderr)
            );
            assert!(output.contains("NullDereference"), "{output}");
            errors.push(output);
            let warning = invoke("warn", check, opt);
            assert!(warning.status.success(), "warning refused: {warning:?}");
            let output = format!(
                "{}{}",
                String::from_utf8_lossy(&warning.stdout),
                String::from_utf8_lossy(&warning.stderr)
            );
            assert!(output.contains("warning[NullDereference]"), "{output}");
            let off = invoke("off", check, opt);
            assert!(off.status.success(), "off refused: {off:?}");
            assert!(!String::from_utf8_lossy(&off.stdout).contains("NullDereference"));
            assert!(!String::from_utf8_lossy(&off.stderr).contains("NullDereference"));
        }
    }
    assert_eq!(
        errors[0], errors[2],
        "check findings depend on optimization"
    );
    assert_eq!(
        errors[1], errors[3],
        "build findings depend on optimization"
    );
    for level in ["error", "warn", "off"] {
        fs::write(
            dir.path().join("brolga.toml"),
            format!("[null-safety]\nlevel = \"{level}\"\n"),
        )
        .expect("project writes");
        let query = Command::new(env!("CARGO_BIN_EXE_brolgac"))
            .current_dir(dir.path())
            .arg("-cp")
            .arg(classes.path())
            .args(["--main", "Main", "--check", "--throws=Main.f", "--stdlib"])
            .arg(stdlib_dir())
            .output()
            .expect("query runs");
        assert_eq!(query.status.success(), level != "error", "{query:?}");
        let value: serde_json::Value = serde_json::from_slice(&query.stdout).expect("query JSON");
        assert_eq!(
            value.get("null_safety_warnings").is_some(),
            level == "warn",
            "{value}"
        );
    }
    fs::write(
        dir.path().join("brolga.toml"),
        "[null-safety]\nruntime-checks = true\n",
    )
    .expect("project writes");
    let run = Command::new(env!("CARGO_BIN_EXE_brolgac"))
        .current_dir(dir.path())
        .arg("--check")
        .output()
        .expect("compiler runs");
    assert!(!run.status.success());
    assert!(String::from_utf8_lossy(&run.stderr).contains("runtime-checks"));
}

#[test]
fn flow_follows_visibility_bridge_declarations() {
    let root = workspace_root().join("tests/nullflow/bridge");
    let out = compile(
        &[root.join("base/Shown.java"), root.join("app/Main.java")],
        &[],
    );
    let report =
        check_from_main(&binaries(out.path()), stdlib_classes(), "app/Main").expect("check runs");
    let nulls: Vec<_> = report
        .program_classes
        .iter()
        .flat_map(|c| &c.methods)
        .flat_map(|m| &m.findings)
        .filter(|f| {
            matches!(
                f.kind,
                brolga_frontend::FindingKind::NullDereference { .. }
                    | brolga_frontend::FindingKind::NullForNonNull { .. }
            )
        })
        .collect();
    assert_eq!(nulls.len(), 2, "{}", report.format_text());
}

#[test]
fn local_array_annotations_require_an_unambiguous_retained_type() {
    let source_dir = TempDir::new().unwrap();
    let source = source_dir.path().join("Probe.java");
    let mut erased = Vec::new();
    for (declaration, expected) in [("Probe.Inner", 0), ("Object", 1)] {
        fs::write(&source, format!("import org.jspecify.annotations.*; @NullMarked public class Probe {{ class Inner {{}} static void take(Object x) {{}} static void run(Inner[] input) {{ @Nullable {declaration}[] local = input; take(local[0]); }} }}")).unwrap();
        for debug in [false, true] {
            let out = compile(
                std::slice::from_ref(&source),
                if debug { &["-g"] } else { &[] },
            );
            if !debug {
                erased.push(fs::read(out.path().join("Probe.class")).unwrap());
            }
            let report = check_whole(&binaries(out.path()), &[""]).unwrap();
            let count = report
                .program_classes
                .iter()
                .flat_map(|c| &c.methods)
                .flat_map(|m| &m.findings)
                .filter(|f| {
                    matches!(
                        f.kind,
                        brolga_frontend::FindingKind::NullForNonNull { .. }
                            | brolga_frontend::FindingKind::NullDereference { .. }
                    )
                })
                .count();
            assert_eq!(
                count,
                if debug { expected } else { 0 },
                "debug={debug} {declaration}: {}",
                report.format_text()
            );
        }
    }
    assert_eq!(
        erased[0], erased[1],
        "without local descriptors these distinct type uses have identical class files"
    );
}

#[test]
fn a_whole_input_check_obeys_the_projects_null_error_policy() {
    let dir = TempDir::new().unwrap();
    let source = dir.path().join("Main.java");
    fs::write(&source, "import org.jspecify.annotations.*; @NullMarked public class Main { static void f(@Nullable String value) { value.length(); } }").unwrap();
    let classes = compile(&[source], &[]);
    for level in ["error", "warn", "off"] {
        fs::write(
            dir.path().join("brolga.toml"),
            format!("[null-safety]\nlevel = \"{level}\"\n"),
        )
        .unwrap();
        let run = Command::new(env!("CARGO_BIN_EXE_brolgac"))
            .current_dir(dir.path())
            .arg("-cp")
            .arg(classes.path())
            .arg("--stdlib")
            .arg(stdlib_dir())
            .arg("--check")
            .output()
            .unwrap();
        assert_eq!(run.status.success(), level != "error", "{run:?}");
        assert_eq!(
            String::from_utf8_lossy(&run.stdout).contains("NullDereference"),
            level != "off",
            "{run:?}"
        );
    }
}

#[test]
fn flow_accepts_three_thousand_guarded_random_programs() {
    for batch in 0..30 {
        let dir = TempDir::new().expect("source folder");
        let mut sources: Vec<_> = (batch * 100..(batch + 1) * 100)
            .map(|seed| {
                let name = format!("Safe{seed}");
                let path = dir.path().join(format!("{name}.java"));
                fs::write(
                    &path,
                    brolga_fuzz::nullflow::generate_safe(seed)
                        .replace("class Main", &format!("class {name}")),
                )
                .expect("source writes");
                path
            })
            .collect();
        let runner = dir.path().join("GuardedBatch.java");
        let calls = (batch * 100..(batch + 1) * 100)
            .map(|seed| format!("Safe{seed}.main(args);"))
            .collect::<String>();
        fs::write(&runner, format!("public class GuardedBatch {{ public static void main(String[] args) {{ {calls} }} }}")).expect("runner writes");
        sources.push(runner);
        sources.extend(support_sources(dir.path()));
        // Every tenth batch is marked by a module in place of its classes' own marks.
        let by_module = batch % 10 == 9;
        if by_module {
            for seed in batch * 100..(batch + 1) * 100 {
                let path = dir.path().join(format!("Safe{seed}.java"));
                let text = fs::read_to_string(&path).expect("source reads");
                fs::write(
                    &path,
                    text.replace("@NullMarked public class", "public class"),
                )
                .expect("source writes");
            }
        }
        let out = compile(&sources, &[]);
        let classes = binaries(out.path());
        let marked = if by_module {
            class_names(&classes)
                .into_iter()
                .filter(|name| !name.starts_with("com/google/"))
                .collect()
        } else {
            BTreeSet::new()
        };
        let report = brolgac::check::check_whole_program_with_null_safety(
            &classes,
            KnownFacts::default().marked_by_module(marked),
            stdlib_classes(),
            Some(&[String::new()]),
            NullSafetyLevel::Error,
        )
        .expect("check runs");
        assert!(
            !report.refuses_build(),
            "batch {batch}: {:#?}",
            report
                .program_classes
                .iter()
                .flat_map(|c| &c.methods)
                .flat_map(|m| &m.findings)
                .collect::<Vec<_>>()
        );
        let run = crate::oracle::java()
            .arg("-cp")
            .arg(out.path())
            .arg("GuardedBatch")
            .output()
            .expect("JVM runs the hundred independent programs");
        assert!(
            run.status.success(),
            "batch {batch}: {}",
            String::from_utf8_lossy(&run.stderr)
        );
    }
    eprintln!("nullflow guarded oracle: 3000/3000 accepted and executed on the JVM");
}

#[test]
fn capture_copies_must_hold_at_every_creation_site() {
    for same in [true, false] {
        let dir = TempDir::new().unwrap();
        let source = dir.path().join("Sites.java");
        let second = if same { "x" } else { "y" };
        fs::write(&source, format!("import org.jspecify.annotations.*; @NullMarked public class Sites {{ static Runnable make(@Nullable String x, @Nullable String y, boolean copy) {{ if(copy){{String z=x;return ()->{{if(z!=null)x.length();}};}} String z={second};return ()->{{if(z!=null)x.length();}}; }} }}")).unwrap();
        let out = compile(&[source], &[]);
        let file = out.path().join("Sites.class");
        let bytes = fs::read(&file).unwrap();
        let mut class = ClassFile::from_slice(&bytes).unwrap();
        // The bodies perform the same operations on their two captured arguments. Point
        // both sites at one body to exercise the intersection across creation sites.
        let methods = class
            .attributes
            .iter_mut()
            .find_map(|a| {
                if let Attribute::BootstrapMethods { methods, .. } = a {
                    Some(methods)
                } else {
                    None
                }
            })
            .unwrap();
        assert_eq!(methods.len(), 2);
        methods[1].arguments[1] = methods[0].arguments[1];
        let mut bytes = Vec::new();
        class.to_bytes(&mut bytes).unwrap();
        fs::write(file, bytes).unwrap();
        let report = check_whole(&binaries(out.path()), &[""]).unwrap();
        assert_eq!(
            report.refuses_build(),
            !same,
            "same={same}: {}",
            report.format_text()
        );
    }
}

#[test]
fn a_capture_without_a_recognizable_field_name_stays_unspecified() {
    let dir = TempDir::new().unwrap();
    let source = dir.path().join("Captures.java");
    fs::write(&source, "import org.jspecify.annotations.*; @NullMarked class Captures { static void f(@Nullable String x) { class Local { int read(){return x.length();} } new Local().read(); } }").unwrap();
    let out = compile(&[source], &[]);
    assert!(
        check_whole(&binaries(out.path()), &[""])
            .unwrap()
            .refuses_build()
    );
    let file = out.path().join("Captures$1Local.class");
    let bytes = fs::read(&file).unwrap();
    let mut class = ClassFile::from_slice(&bytes).unwrap();
    let index = class
        .fields
        .iter()
        .find(|field| {
            class
                .constant_pool
                .try_get_utf8(field.name_index)
                .unwrap()
                .to_rust_string()
                == "val$x"
        })
        .unwrap()
        .name_index;
    class
        .constant_pool
        .set(index, ristretto_classfile::Constant::utf8("capture"))
        .unwrap();
    let mut bytes = Vec::new();
    class.to_bytes(&mut bytes).unwrap();
    fs::write(file, bytes).unwrap();
    assert!(
        !check_whole(&binaries(out.path()), &[""])
            .unwrap()
            .refuses_build()
    );
}

#[test]
fn flow_preserves_saved_predicates_and_final_fields() {
    let dir = TempDir::new().unwrap();
    let source = dir.path().join("Relations.java");
    fs::write(
        &source,
        r#"
import org.jspecify.annotations.*;
@NullMarked final class Relations {
 final @Nullable String value;
 static final @Nullable String STATIC = System.getProperty("unknown");
 Relations(@Nullable String x) { value=x; }
 static void check(@Nullable String x) { if(x==null)throw new IllegalArgumentException(); }
 static void state(boolean b) { if(!b)throw new IllegalArgumentException(); }
 static boolean has(@Nullable String x) {return x!=null && !x.isEmpty();}
 static int safe(@Nullable String x, Relations r) {
  int n=0; boolean ok=x!=null; if(ok)n+=x.length();
  boolean assigned=false; String y=null; if(x!=null){y=x;assigned=true;} if(assigned)n+=y.length();
  if(java.util.Objects.nonNull(x))n+=x.length();
  if(!java.util.Objects.isNull(x))n+=x.length();
  if(String.class.isInstance(x))n+=x.length();
  if("yes".equals(x))n+=x.length();
  if(r.value!=null)n+=r.value.length();
  if(STATIC!=null)n+=STATIC.length();
  if(has(x))n+=x.length();
  try {if(x==null)return n;Integer.parseInt("bad");} catch(NumberFormatException e){n+=x.length();}
  return n;
 }
 static int asserted(@Nullable String x) {check(x);return x.length();}
 static int assertedBoolean(@Nullable String x) {state(x!=null);return x.length();}
 int number=3;
 static int zero(){return new Relations(null).number;}
}
"#,
    )
    .unwrap();
    let out = compile(&[source], &["-g"]);
    let report = check_whole(&binaries(out.path()), &[""]).unwrap();
    assert!(!report.refuses_build(), "{}", report.format_text());
}

#[test]
fn saved_facts_do_not_survive_reassignment_or_partial_helper_guards() {
    let dir = TempDir::new().unwrap();
    let source = dir.path().join("InvalidRelations.java");
    fs::write(&source, r#"
import org.jspecify.annotations.*;
@NullMarked final class InvalidRelations {
 final @Nullable String value;
 @Nullable String mutable;
 InvalidRelations(@Nullable String x) {value=x;mutable=x;}
 @NullUnmarked static @NonNull String lie(@Nullable String x) {return x;}
 static boolean conditional(@Nullable String x,@Nullable String y) {if(lie(y)==null)return true;return x!=null;}
 static int untrusted(@Nullable String x){return conditional(x,null)?x.length():0;}
 static void log(@Nullable String x) {}
 static void early(@Nullable String x) {if(x==null)return;x.length();}
 static int flag(@Nullable String x){boolean ok=x!=null;ok=true;return ok?x.length():0;}
 static int value(@Nullable String x){boolean ok=x!=null;x=null;return ok?x.length():0;}
 static int receiver(InvalidRelations r){if(r.value==null)return 0;r=new InvalidRelations(null);return r.value.length();}
 static int logged(@Nullable String x){log(x);return x.length();}
 static int returned(@Nullable String x){early(x);return x.length();}
 static int caught(@Nullable String x){try{Integer.parseInt("bad");if(x==null)return 0;}catch(NumberFormatException e){return x.length();}return 0;}
 static void clear(InvalidRelations r){r.mutable=null;}
 static int field(InvalidRelations r){if(r.mutable==null)return 0;clear(r);return r.mutable.length();}
}
"#).unwrap();
    let out = compile(&[source], &[]);
    let report = check_whole(&binaries(out.path()), &[""]).unwrap();
    for method in [
        "flag",
        "value",
        "receiver",
        "logged",
        "returned",
        "caught",
        "field",
        "untrusted",
    ] {
        assert!(
            report
                .program_classes
                .iter()
                .flat_map(|c| &c.methods)
                .any(|m| m.name == method && !m.findings.is_empty()),
            "missing {method}: {}",
            report.format_text()
        );
    }
}

#[test]
fn a_boolean_assertion_after_a_switch_preserves_its_argument() {
    let dir = TempDir::new().unwrap();
    let source = dir.path().join("Safe11.java");
    fs::write(
        &source,
        r#"import org.jspecify.annotations.*; @NullMarked class Safe11 {
 static void state(boolean b){if(!b)throw new IllegalArgumentException();}
 static int f(@Nullable String x){int n=0;
  if(String.class.isInstance(x))n+=x.length();
  if(x!=null)n+=x.length();if(java.util.Objects.nonNull(x))n+=x.length();
  n+=switch(x){case null->0;case "a"->x.length();default->x.length();};
  try{state(x!=null);}catch(IllegalArgumentException e){return n;}
  n+=x.length();if(java.util.Objects.nonNull(x))n+=x.length();return n;
 }}"#,
    )
    .unwrap();
    let out = compile(&[source], &["-g"]);
    let report = check_strict(
        &binaries(out.path()),
        stdlib_classes(),
        Some(&[String::new()]),
    )
    .unwrap();
    assert!(!report.refuses_build(), "{:#?}", report.program_classes);
}

#[test]
fn cyclic_capture_targets_stay_unspecified() {
    use ristretto_classfile::{Constant, MethodAccessFlags};
    for synthetic in [false, true] {
        let dir = TempDir::new().unwrap();
        let source = dir.path().join("Flip.java");
        fs::write(&source,r#"import org.jspecify.annotations.*;
@NullMarked class Flip {
 static void lambda$flip(String x) {String y=x==null?"ok":null;Runnable r=()->System.out.println(y);System.out.println(r!=null);}
 public static void main(String[] args){lambda$flip("ok");}
}"#).unwrap();
        let out = compile(&[source], &[]);
        let path = out.path().join("Flip.class");
        let bytes = fs::read(&path).unwrap();
        let mut class = ClassFile::from_slice(&bytes).unwrap();
        let cp = &class.constant_pool;
        let target = (1..=cp.len())
            .filter_map(|index| u16::try_from(index).ok())
            .find(|&index| {
                let Some(Constant::MethodRef {
                    name_and_type_index,
                    ..
                }) = cp.get(index)
                else {
                    return false;
                };
                let (name, _) = cp.try_get_name_and_type(*name_and_type_index).unwrap();
                cp.try_get_utf8(*name).unwrap().to_rust_string() == "lambda$flip"
            })
            .unwrap();
        let implementation = class
            .attributes
            .iter()
            .find_map(|a| {
                if let Attribute::BootstrapMethods { methods, .. } = a {
                    Some(methods[0].arguments[1])
                } else {
                    None
                }
            })
            .unwrap();
        let mut handle = class.constant_pool.get(implementation).unwrap().clone();
        let Constant::MethodHandle {
            reference_index, ..
        } = &mut handle
        else {
            panic!("implementation is a handle");
        };
        *reference_index = target;
        class.constant_pool.set(implementation, handle).unwrap();
        if synthetic {
            for method in &mut class.methods {
                if class
                    .constant_pool
                    .try_get_utf8(method.name_index)
                    .unwrap()
                    .to_rust_string()
                    == "lambda$flip"
                {
                    method.access_flags |= MethodAccessFlags::SYNTHETIC;
                }
            }
        }
        let mut bytes = vec![];
        class.to_bytes(&mut bytes).unwrap();
        fs::write(&path, bytes).unwrap();
        let run = crate::oracle::java()
            .args(["-Xverify:all", "-cp"])
            .arg(out.path())
            .arg("Flip")
            .output()
            .unwrap();
        assert!(
            run.status.success(),
            "{}",
            String::from_utf8_lossy(&run.stderr)
        );
        let report = check_strict(
            &binaries(out.path()),
            stdlib_classes(),
            Some(&[String::new()]),
        )
        .unwrap();
        assert!(!report.refuses_build(), "{}", report.format_text());
    }
}

#[test]
fn recursive_local_classes_keep_their_nullable_capture() {
    let dir = TempDir::new().unwrap();
    let source = dir.path().join("Recursive.java");
    fs::write(&source,r#"import org.jspecify.annotations.*;
@NullMarked class Recursive {
 static int f(@Nullable String x){class I {int n(int i){return i==0?x.length():new I().n(i-1);}}return new I().n(1);}
 public static void main(String[] args){System.out.println(f(null));}
}"#).unwrap();
    let out = compile(&[source], &[]);
    let run = crate::oracle::java()
        .arg("-cp")
        .arg(out.path())
        .arg("Recursive")
        .output()
        .unwrap();
    assert!(String::from_utf8_lossy(&run.stderr).contains("NullPointerException"));
    let report = check_strict(
        &binaries(out.path()),
        stdlib_classes(),
        Some(&[String::new()]),
    )
    .unwrap();
    assert!(report.refuses_build(), "{}", report.format_text());
}

#[test]
fn field_facts_expire_at_java_execution_and_aliasing_stores() {
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("Main.java");
    fs::write(&source, r#"
import org.jspecify.annotations.*;
@NullMarked public class Main {
    @Nullable String value;
    volatile @Nullable String cache;
    static @Nullable String shared;
    static class Init { static int n = clear(); static void toStringMarker(){} }
    static int clear() { shared=null; return 1; }
    static class Alloc { static int n = clear(); }
    static class Parent { static @Nullable String inherited; }
    static class Child extends Parent { }
    static void inherited() { if(Child.inherited!=null)Child.inherited.length(); }
    static void initializedByCall() { Init.toStringMarker();shared="ok";int n=Init.n;shared.length(); }

    String lazy() { if(cache==null)synchronized(this){if(cache==null)cache="ok";}return cache; }
    synchronized String locked() { if(value==null)value="ok";return value; }
    void safe(Main other) { if(value!=null){other.cache=null;int[] a={1};int n=a.length+a[0];String s=(String)value;value.length();} }
    void drop() { value=null; }
    static void quiet() { }
    void safeVolatileField() { if(cache!=null){quiet();cache.length();} }
    void forget() { cache=null; }
    void unsafeVolatileDrop() { if(cache!=null){forget();cache.length();} }
    void safeCall() { if(value!=null){clear();value.length();} }
    void unsafeCall() { if(value!=null){drop();value.length();} }
    void unsafeUntestedCall() { String s=value;drop();value.length(); }
    void unsafeAlias(Main other) { if(value!=null){other.value=null;value.length();} }
    void unsafeJoin(boolean b) { if(value!=null){if(b)value=null;value.length();} }
    void unsafeMonitor() { if(value!=null){synchronized(this){value.length();}} }
    void unsafeHandler() { if(value!=null){try{Integer.parseInt("bad");}catch(RuntimeException e){value.length();}} }
    static void unsafeInit() { if(shared!=null){int n=Init.n;shared.length();} }
    static void unsafeNew() { if(shared!=null){new Alloc();shared.length();} }
    static boolean guard(@Nullable String s){return (s!=null)|false;}
    static void booleans(@Nullable String s){if(guard(s))s.length();if((s!=null)&true)s.length();if(!((s!=null)^true))s.length();}
    static void capture(@Nullable String s){boolean ok=s!=null;Runnable r=()->{if(ok)s.length();};r.run();}
}
"#).expect("source writes");
    let out = compile(&[source], &["-g"]);
    let report = check_whole(&binaries(out.path()), &[""]).expect("check runs");
    let text = report.format_text();
    assert!(text.contains("a call may have changed the field after its null test"));
    assert!(text.contains("Copy the field into a local variable first"));
    let untested = report
        .program_classes
        .iter()
        .find(|c| c.class == "Main")
        .unwrap()
        .methods
        .iter()
        .find(|m| m.name == "unsafeUntestedCall")
        .unwrap();
    assert!(untested.findings.iter().all(|f| match &f.kind {
        brolga_frontend::FindingKind::NullDereference { origin, .. } =>
            !origin.contains("a call may have changed"),
        _ => true,
    }));
    let methods: BTreeMap<_, _> = report
        .program_classes
        .iter()
        .filter(|c| c.class == "Main")
        .flat_map(|c| &c.methods)
        .map(|m| {
            (
                m.name.as_str(),
                m.findings
                    .iter()
                    .filter(|f| {
                        matches!(
                            f.kind,
                            brolga_frontend::FindingKind::NullDereference { .. }
                                | brolga_frontend::FindingKind::NullForNonNull { .. }
                        )
                    })
                    .count(),
            )
        })
        .collect();
    for (name, count) in methods {
        assert_eq!(count > 0, name.starts_with("unsafe"), "{name}: {report:#?}");
    }
}

// A test of a field outlasts whatever stores only values that can't be null. Each `unsafe`
// method can meet a null, and no `safe` one can.
#[test]
fn a_test_of_a_field_outlasts_the_stores_that_cannot_be_null() {
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("Main.java");
    fs::write(&source, r#"
import java.lang.invoke.*;
import org.jspecify.annotations.*;
@NullMarked public class Main {
    private volatile @Nullable String cached;
    static @Nullable String lazy, refreshed, dropped, passed, copied, made, absent, mixed, source, handled;
    static @Nullable String moved, kept, published;
    static @Nullable String @Nullable [] elements;
    static volatile boolean go, done;
    static final VarHandle HANDLED;
    static { try { HANDLED = MethodHandles.lookup().findStaticVarHandle(Main.class, "handled", String.class); }
        catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); } }
    static class Node { @Nullable String next; Node(@Nullable String next) { this.next = next; } }
    static Node node = new Node("a");

    String safeDoubleChecked() {
        if (cached == null) { synchronized (this) { if (cached == null) { cached = "ready"; } } }
        return cached;
    }
    static String safeLazy() { if (lazy == null) lazy = "x"; Thread.yield(); return lazy; }
    static void refresh() { refreshed = new String("b"); }
    static void safeCachedInACall() { if (refreshed != null) { refresh(); refreshed.length(); } }
    static void drop() { dropped = null; }
    static void refill() { dropped = "b"; }
    static void safeRefilled() { if (dropped != null) { refill(); dropped.length(); } }
    static void unsafeDropped() { if (dropped != null) { drop(); dropped.length(); } }
    static void pass(@Nullable String s) { passed = s; }
    static void unsafeParameter() { if (passed != null) { pass(null); passed.length(); } }
    static void unsafeUnmarked() { if (copied != null) { Old.copy(); copied.length(); } }
    static void safeUnmarkedNew() { if (made != null) { Old.make(); made.length(); } }
    static void init() { if (absent == null) absent = "a"; }
    static void unsafeFoundNull() { if (absent == null) { init(); absent.length(); } }
    static void swap() { node = new Node(null); }
    static void unsafeOtherObject() { if (node.next != null) { swap(); node.next.length(); } }
    static void mix(boolean b) { mixed = b ? new String("b") : null; }
    static void unsafeOnePath() { if (mixed != null) { mix(false); mixed.length(); } }
    static void unmove() { source = null; }
    static void move() { if (source != null) { unmove(); moved = source; } }
    static void unsafeCopied() { if (moved != null) { move(); moved.length(); } }
    static void keep() { if (source != null) kept = source; }
    static void safeCopied() { if (kept != null) { keep(); kept.length(); } }
    static void unsafeVarHandle() { if (handled != null) { HANDLED.set((String) null); handled.length(); } }
    static void renew() { elements = new String[] { null }; }
    static void unsafeElements() { if (elements != null) { renew(); elements[0].length(); } }
    static @Nullable String chosen;
    static @Nullable Object inner;
    static void safeQualifiedNew() { if (inner != null) { Old.qualified(new Old()); inner.hashCode(); } }
    static void unsafeUnmarkedChoice() { if (chosen != null) { Old.choose(true); chosen.length(); } }
    static @Nullable String settled;
    static void safeNeverNulled() {
        settled = "a";
        if (settled != null) {
            synchronized (Main.class) { settled.length(); }
            try { Integer.parseInt("1"); } catch (NumberFormatException e) { settled.length(); }
        }
    }
    static class Label {
        @Nullable String text, part;
        void safeStoreElsewhere(Label other) {
            if (text != null) { other.text = "ready"; text.length(); }
        }
        void safeSecondStore(Label a, Label b) {
            if (text != null) { a.text = "a"; b.text = "b"; text.length(); a.text.length(); }
        }
        void unsafeStoreElsewhere(Label other, @Nullable String s) {
            if (text != null) { other.text = s; text.length(); }
        }
        void unsafeFoundNullElsewhere(Label other) {
            if (text == null) { other.text = "ready"; text.length(); }
        }
    }
    static class Chain {
        @Nullable Chain next; @Nullable String name;
        void unsafeNameOfAnother(Chain other) {
            if (next != null && next.name != null) { other.next = new Chain(); next.name.length(); }
        }
    }
    static void unsafeFromThread() {
        if (published != null) { go = true; while (!done) { } published.length(); }
    }

    static void safeLibraryField(java.io.StreamTokenizer tokens) throws java.io.IOException {
        if (tokens.sval == null) { tokens.nextToken(); tokens.sval.length(); }
    }

    public static void main(String[] args) throws java.io.IOException {
        safeLibraryField(new java.io.StreamTokenizer(new java.io.StringReader("a")));
        new Main().safeDoubleChecked().length(); safeLazy(); safeCachedInACall(); safeRefilled();
        unsafeDropped(); unsafeParameter(); unsafeUnmarked(); safeUnmarkedNew(); unsafeFoundNull();
        unsafeOtherObject(); unsafeOnePath(); unsafeCopied(); safeCopied(); unsafeVarHandle();
        unsafeElements(); safeNeverNulled(); unsafeUnmarkedChoice(); inner = "i"; safeQualifiedNew();
        Label label = new Label();
        label.text = "a";
        label.safeStoreElsewhere(label); label.safeSecondStore(label, new Label());
        label.unsafeStoreElsewhere(label, null); label.unsafeFoundNullElsewhere(new Label());
        new Chain().unsafeNameOfAnother(new Chain());
        new Thread(() -> { while (!go) { } published = null; done = true; }).start();
        new Thread(() -> new Main().safeDoubleChecked().length()).start();
        unsafeFromThread();
    }
}
@NullUnmarked class Old {
    static String none() { return null; }
    static void copy() { Main.copied = none(); }
    static void make() { Main.made = new String("m"); }
    class Inner {}
    static void qualified(Old old) { Main.inner = old.new Inner(); }
    static void choose(boolean none) { Main.chosen = none ? null : new String("c"); }
}
"#).expect("source writes");
    let out = compile(&[source], &["-g"]);
    let report =
        check_from_main(&binaries(out.path()), stdlib_classes(), "Main").expect("check runs");
    let methods = report
        .program_classes
        .iter()
        .filter(|c| ["Main", "Main$Label", "Main$Chain"].contains(&c.class.as_str()))
        .flat_map(|c| &c.methods)
        .collect::<Vec<_>>();
    assert!(methods.iter().any(|m| m.name == "unsafeNameOfAnother"));
    for method in methods {
        let refused = method.findings.iter().any(|f| {
            matches!(
                f.kind,
                brolga_frontend::FindingKind::NullDereference { .. }
                    | brolga_frontend::FindingKind::NullForNonNull { .. }
            )
        });
        assert_eq!(
            refused,
            method.name.starts_with("unsafe"),
            "{}: {}",
            method.name,
            report.format_text()
        );
    }
}

#[test]
fn a_private_field_keeps_no_test_where_a_class_of_its_nest_is_missing() {
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("Outer.java");
    fs::write(
        &source,
        r#"
import org.jspecify.annotations.*;
interface Api {}
@NullMarked public class Outer implements Api {
    private @Nullable String value = "a";
    public void use(Runnable r) { if (value != null) { r.run(); value.length(); } }
    public static class Other {}
    @NullMarked public class Inner implements Runnable {
        private @Nullable String own = "b";
        public void run() { value = "c"; }
        public void useOwn(Runnable r) { if (own != null) { r.run(); own.length(); } }
    }
}
"#,
    )
    .expect("source writes");
    let out = compile(&[source], &[]);
    let refused = |missing: &[&str]| {
        let given = class_files(out.path())
            .iter()
            .filter(|p| {
                missing
                    .iter()
                    .all(|&name| p.file_stem().is_some_and(|n| n != name))
            })
            .map(|p| fs::read(p).expect("a class file"))
            .collect::<Vec<_>>();
        check_whole(&given, &[""])
            .expect("check runs")
            .program_classes
            .iter()
            .flat_map(|c| &c.methods)
            .filter(|m| {
                m.findings
                    .iter()
                    .any(|f| matches!(f.kind, brolga_frontend::FindingKind::NullDereference { .. }))
            })
            .map(|m| m.name.clone())
            .collect::<BTreeSet<_>>()
    };
    let names = |names: &[&str]| names.iter().map(|&n| n.to_owned()).collect::<BTreeSet<_>>();
    assert_eq!(refused(&[]), names(&[]));
    assert_eq!(refused(&["Outer$Other"]), names(&["use", "useOwn"]));
    assert_eq!(refused(&["Outer$Inner"]), names(&["use"]));
    assert_eq!(refused(&["Outer"]), names(&["useOwn"]));
    // `Outer` can't be loaded without `Api`. That is reported, its methods aren't checked, and its
    // list of members doesn't count.
    assert_eq!(refused(&["Outer$Other", "Api"]), names(&["useOwn"]));
}

#[test]
fn a_store_after_a_constructor_is_of_the_new_object_only_where_that_was_copied() {
    use super::common::replace_first_instruction;
    use ristretto_classfile::attributes::Instruction::{Astore_0, Dup, Nop};
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("Main.java");
    fs::write(
        &source,
        r#"
import org.jspecify.annotations.*;
@NullMarked public class Main {
    static @Nullable Object value = "a";
    static void use() { if (value != null) { Old.put(); value.hashCode(); } }
    public static void main(String[] args) { use(); }
}
@NullUnmarked class Old {
    static void put() { Object none = null; Main.value = new Object(); }
}
"#,
    )
    .expect("source writes");
    let out = compile(&[source], &[]);
    let refused = || {
        check_from_main(&binaries(out.path()), stdlib_classes(), "Main")
            .expect("check runs")
            .format_text()
            .contains("NullDereference")
    };
    assert!(!refused(), "the new object is stored");
    // The null stays on the stack, and the constructor takes the only reference to the object.
    for taken in [Astore_0, Dup] {
        replace_first_instruction(out.path(), "Old", "put", "()V", taken, &[Nop]);
    }
    assert!(refused(), "null is stored");
}

#[test]
fn oversized_methods_are_unchecked_without_hiding_small_method_findings() {
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("Main.java");
    let locals = (0..129)
        .map(|i| format!("int v{i}={i};"))
        .collect::<String>();
    let instructions = "n++;".repeat(4097);
    fs::write(&source, format!("import org.jspecify.annotations.*; @NullMarked class Main {{static void largeLocals(@Nullable String s){{{locals}s.length();}}static void largeCode(@Nullable String s){{int n=0;{instructions}s.length();}}static void small(@Nullable String s){{s.length();}}}}" )).unwrap();
    let out = compile(&[source], &[]);
    let report = check_whole(&binaries(out.path()), &[""]).unwrap();
    let methods = &report
        .program_classes
        .iter()
        .find(|c| c.class == "Main")
        .unwrap()
        .methods;
    for name in ["largeLocals", "largeCode", "small"] {
        let method = methods.iter().find(|m| m.name == name).unwrap();
        assert_eq!(method.findings.is_empty(), name != "small", "{method:?}");
    }
}

/// Replaces the constant that `ldc` in the method `name` loads with a dynamic one, made by
/// `Main.make`.
fn load_a_dynamic_constant(class: &mut ClassFile<'_>, name: &str, descriptor: &str, wide: bool) {
    use ristretto_classfile::{
        Constant, ReferenceKind,
        attributes::{BootstrapMethod, Instruction as I},
    };
    let pool = &mut class.constant_pool;
    let owner = pool.add_class("Main").expect("class constant");
    let bootstrap = pool
        .add_method_ref(
            owner,
            "make",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Object;",
        )
        .expect("method constant");
    let handle = pool
        .add_method_handle(ReferenceKind::InvokeStatic, bootstrap)
        .expect("handle constant");
    let attribute = pool.add_utf8("BootstrapMethods").expect("attribute name");
    let methods = vec![BootstrapMethod {
        bootstrap_method_ref: handle,
        arguments: vec![],
    }];
    assert!(
        !class
            .attributes
            .iter()
            .any(|a| matches!(a, Attribute::BootstrapMethods { .. }))
    );
    class.attributes.push(Attribute::BootstrapMethods {
        name_index: attribute,
        methods,
    });
    let constant = pool
        .add_dynamic(0, "made", descriptor)
        .expect("dynamic constant");
    let method = class
        .methods
        .iter_mut()
        .find(|m| pool.try_get_utf8(m.name_index).expect("method name") == name)
        .expect("the method");
    let mut changed = 0;
    for attr in &mut method.attributes {
        let Attribute::Code { code, .. } = attr else {
            continue;
        };
        for instruction in code {
            let old = match instruction {
                I::Ldc(index) => u16::from(*index),
                I::Ldc_w(index) | I::Ldc2_w(index) => *index,
                _ => continue,
            };
            let marked = match pool.get(old) {
                Some(Constant::String(_)) => {
                    pool.try_get_string(old).expect("a string").to_rust_string() == "MARK"
                }
                Some(Constant::Long(value)) => *value == 123_456_789_012,
                _ => false,
            };
            if !marked {
                continue;
            }
            *instruction = if descriptor == "J" {
                I::Ldc2_w(constant)
            } else if wide {
                I::Ldc_w(constant)
            } else {
                I::Ldc(u8::try_from(constant).expect("a small constant pool"))
            };
            changed += 1;
        }
    }
    assert_eq!(changed, 1);
}

// Loading a dynamic constant runs its bootstrap method, which can write any field. No such
// load gets as far as a build, so the null check needs no rule for it.
#[test]
fn a_program_that_loads_a_dynamic_constant_is_refused() {
    for (descriptor, wide) in [
        ("Ljava/lang/String;", false),
        ("Ljava/lang/String;", true),
        ("J", true),
    ] {
        let dir = TempDir::new().expect("source folder");
        let source = dir.path().join("Main.java");
        let load = if descriptor == "J" {
            "long made=123456789012L;"
        } else {
            "String made=\"MARK\";"
        };
        fs::write(&source, format!("import java.lang.invoke.MethodHandles;import org.jspecify.annotations.*;@NullMarked public class Main{{static @Nullable String shared;static Object make(MethodHandles.Lookup l,String n,Class<?> t){{shared=null;return n;}}static void load(){{shared=\"a\";{load}shared.length();}}public static void main(String[] args){{load();}}}}")).expect("source writes");
        let out = compile(&[source], &[]);
        let file = out.path().join("Main.class");
        let bytes = fs::read(&file).expect("class reads");
        let mut class = ClassFile::from_slice(&bytes).expect("class parses");
        load_a_dynamic_constant(&mut class, "load", descriptor, wide);
        let mut changed = Vec::new();
        class.to_bytes(&mut changed).expect("class writes");
        fs::write(&file, changed).expect("class replaces");
        let report =
            check_from_main(&binaries(out.path()), stdlib_classes(), "Main").expect("check runs");
        assert!(report.refuses_build());
        let text = report.format_text();
        assert!(
            text.contains("unsupported bootstrap method Main.make"),
            "{descriptor} {wide}: {text}"
        );
    }
}

/// Every message about a lost field test, each with a program that gets it, and the programs
/// that get none.
#[test]
fn a_finding_says_what_ended_what_was_known_about_the_field() {
    // What runs between the test and the use, and what the message calls it. `USE` stands
    // for the use of the field.
    let causes = [
        ("noop();USE", "a call"),
        ("int n=Init.n;USE", "the first use of class Main$Init"),
        ("int n=Late.n;USE", "a use of class Main$Late"),
        ("synchronized(lock){USE}", "a `synchronized` block"),
        (
            "other.value=null;USE",
            "a write to the field through another reference",
        ),
        (
            "try{int q=1/zero;}catch(ArithmeticException e){USE}",
            "the code before a `catch` block",
        ),
    ];
    let proofs = [
        ("if(value!=null){BODY}", "its null test"),
        ("value=\"a\";BODY", "it was set"),
        ("if(value==null)value=\"a\";BODY", "it was tested or set"),
    ];
    // Only 32 classes' initialization is followed in one method.
    let classes: String = (0..32).map(|i| format!("static class C{i}{{}}")).collect();
    let many: String = (0..32).map(|i| format!("new C{i}();")).collect();
    let mut methods = String::new();
    let mut expected = BTreeMap::new();
    for (c, (cause, said)) in causes.iter().enumerate() {
        for (p, (proof, after)) in proofs.iter().enumerate() {
            let name = format!("lost{c}_{p}");
            let before = if said.starts_with("a use of") {
                many.clone()
            } else {
                String::new()
            };
            let body = proof.replace("BODY", &cause.replace("USE", "value.length();"));
            methods.push_str(&format!("void {name}(Main other){{{before}{body}}}\n"));
            expected.insert(
                name,
                Some(format!("({said} may have changed the field after {after})")),
            );
        }
    }
    let silent = [
        "if(value==null){noop();value.length();}",
        "if(value!=null){noop();other.value.length();}",
        "value=\"a\";noop();other.value.length();",
        "noop();value.length();",
        "value=null;noop();value.length();",
        "value=\"a\";value=null;noop();value.length();",
        "if(value!=null){}else{noop();}value.length();",
        "String s=value;noop();s.length();",
        "if(other.value!=null){noop();}other=this;noop();other.value.length();",
        // One path lost a test and the other never made one, in either order.
        "if(zero==0){if(value==null){return;}noop();}value.length();",
        "if(zero!=0){}else{if(value==null){return;}noop();}value.length();",
        "if(zero==0){if(value==null){return;}noop();}else{if(zero==1){noop();}if(zero==2){noop();}if(zero==3){noop();}}value.length();",
        // A test that found null also ends what an earlier one left behind.
        "if(value!=null){noop();if(value==null){noop();value.length();}}",
        // The other path may be null by itself, so a lost test doesn't explain the value.
        "String s;if(zero==0){value=\"a\";noop();s=value;}else{s=null;}s.length();",
        "String s;if(zero!=0){s=null;}else{value=\"a\";noop();s=value;}s.length();",
    ];
    for (index, body) in silent.iter().enumerate() {
        let name = format!("silent{index}");
        methods.push_str(&format!("void {name}(Main other){{{body}}}\n"));
        expected.insert(name, None);
    }
    // A loop reads the fields of two objects in another order than the code before it does.
    methods.push_str(
        "void lostLoop(Main other){String s=value;if(other.value!=null){while(zero==0){other.value.length();noop();String t=value;}}}\n",
    );
    expected.insert(
        "lostLoop".to_owned(),
        Some("(a call may have changed the field after its null test)".to_owned()),
    );
    // Only the paths on which the field's knowledge ended give the words. A test of a
    // parameter, of another field or of this one elsewhere adds none.
    let set = "value=\"a\";noop();";
    for (name, body) in [
        (
            "lostMerge0",
            "String s;if(zero==0){SETs=value;}else{String p=other.value;if(p==null)return;s=p;}s.length();",
        ),
        (
            "lostMerge1",
            "String s;if(zero!=0){String p=other.value;if(p==null)return;s=p;}else{SETs=value;}s.length();",
        ),
        (
            "lostMerge2",
            "String s;if(zero==0){SETs=value;}else{if(other.value==null)return;s=other.value;}s.length();",
        ),
        (
            "lostMerge3",
            "if(zero==0){SET}else{if(value==null)return;}value.length();",
        ),
        (
            "lostMerge4",
            "if(zero==0){if(value==null)return;}else{SET}value.length();",
        ),
    ] {
        let body = body.replace("SET", set);
        methods.push_str(&format!("void {name}(Main other){{{body}}}\n"));
        expected.insert(
            name.to_owned(),
            Some("(a call may have changed the field after it was set)".to_owned()),
        );
    }
    // The message stays with the right object when another one's field is read first.
    let both = "if(value!=null&&other.value!=null){noop();FIRST.length();SECOND.length();}";
    for (name, first, second) in [
        ("lostBoth0", "value", "other.value"),
        ("lostBoth1", "other.value", "value"),
    ] {
        let body = both.replace("FIRST", first).replace("SECOND", second);
        methods.push_str(&format!("void {name}(Main other){{{body}}}\n"));
        expected.insert(
            name.to_owned(),
            Some("(a call may have changed the field after its null test)".to_owned()),
        );
    }
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("Main.java");
    fs::write(&source, format!("import org.jspecify.annotations.*;\n@NullMarked public class Main{{@Nullable String value;final Object lock=new Object();static int zero;static void noop(){{if(zero==1)new Main().value=null;}}static int one(){{noop();return 1;}}static class Init{{static int n=one();}}static class Late{{static int n=one();}}{classes}\n{methods}}}")).expect("source writes");
    let out = compile(&[source], &[]);
    let report = check_whole(&binaries(out.path()), &[""]).expect("check runs");
    let main = report
        .program_classes
        .iter()
        .find(|c| c.class == "Main")
        .expect("the class");
    for (name, message) in expected {
        let method = main
            .methods
            .iter()
            .find(|m| m.name == name)
            .expect("the method");
        let origins: Vec<_> = method
            .findings
            .iter()
            .filter_map(|f| match &f.kind {
                brolga_frontend::FindingKind::NullDereference { origin, .. } => Some(origin),
                _ => None,
            })
            .collect();
        assert!(!origins.is_empty(), "{name}");
        for finding in &method.findings {
            let text = finding.kind.to_string();
            let copy = text.contains("Copy the field into a local variable first");
            assert_eq!(copy, message.is_some(), "{name}: {text}");
        }
        for origin in origins {
            match &message {
                Some(message) => assert!(origin.ends_with(message.as_str()), "{name}: {origin}"),
                None => assert!(!origin.contains("may have changed"), "{name}: {origin}"),
            }
        }
    }
}

/// The methods of `tests/fixtures/findings/NullIdioms.java` that the check refuses, and why.
/// Every other method is accepted.
const REFUSED_IDIOMS: &[(&str, &str)] = &[
    // The value can be null.
    ("exceptionMessage", "`getMessage()` may give null"),
    ("property", "`System.getProperty` may give null"),
    ("resource", "`getResourceAsStream` may give null"),
    // Safe, and not yet known to be.
    (
        "loopOverKeys",
        "`println` in the body of the walk may change a collection",
    ),
    // Not a goal of #1115.
    (
        "streamFilterGetter",
        "a stream's filter says nothing of what its getter gives next",
    ),
];

/// What the check refuses of the same methods besides, in a program that starts a thread.
const REFUSED_WITH_A_THREAD: &[(&str, &str)] = &[];

#[test]
fn the_everyday_idioms_are_accepted_or_refused_as_listed() {
    let source = workspace_root().join("tests/fixtures/findings/NullIdioms.java");
    refused_idioms_are(&source, REFUSED_IDIOMS);
}

#[test]
fn the_everyday_idioms_in_a_program_with_a_thread_are_accepted_or_refused_as_listed() {
    let text = fs::read_to_string(workspace_root().join("tests/fixtures/findings/NullIdioms.java"))
        .expect("the fixture reads");
    let quit = "if (args.length < 99) return;";
    assert!(text.contains(quit), "`main` returns before its calls");
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("NullIdioms.java");
    let started = format!("new Thread(() -> {{}}).start();\n        {quit}");
    fs::write(&source, text.replace(quit, &started)).expect("source writes");
    refused_idioms_are(&source, &[REFUSED_IDIOMS, REFUSED_WITH_A_THREAD].concat());
}

fn refused_idioms_are(source: &Path, listed: &[(&str, &str)]) {
    let out = compile(&[source.to_owned()], &[]);
    let whole = check_strict(
        &binaries(out.path()),
        stdlib_classes(),
        Some(&[String::new()]),
    )
    .expect("check runs");
    let reachable =
        check_from_main(&binaries(out.path()), stdlib_classes(), "NullIdioms").expect("check runs");
    let expected: BTreeSet<String> = listed.iter().map(|r| r.0.to_owned()).collect();
    for (mode, report) in [("whole", whole), ("reachable", reachable)] {
        let refused: BTreeSet<String> = report
            .program_classes
            .iter()
            .flat_map(|c| &c.methods)
            .filter(|m| {
                m.findings.iter().any(|f| {
                    matches!(
                        f.kind,
                        brolga_frontend::FindingKind::NullDereference { .. }
                            | brolga_frontend::FindingKind::NullForNonNull { .. }
                    )
                })
            })
            .map(|m| {
                // A lambda's finding belongs to the method that declares it.
                m.name
                    .strip_prefix("lambda$")
                    .and_then(|n| n.split('$').next())
                    .unwrap_or(&m.name)
                    .to_owned()
            })
            .collect();
        assert_eq!(refused, expected, "{mode}: {}", report.format_text());
    }
}

/// Every method of `calls` tests a field, makes one call and reads the field. Which of them the
/// check refuses, where `rest` is more of the class's members.
fn refused_after_calls(rest: &str, calls: &[(&str, &str)]) -> BTreeSet<String> {
    let methods: String = calls
        .iter()
        .map(|(name, call)| format!("void {name}(){{if(value!=null){{{call}value.length();}}}}\n"))
        .collect();
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("Main.java");
    fs::write(
        &source,
        format!(
            "import java.lang.foreign.*;import java.lang.invoke.MethodHandle;import org.jspecify.annotations.*;\n@NullMarked public class Main{{@Nullable String value;@Nullable String other;static void quiet(){{}}\n{rest}\n{methods}}}"
        ),
    )
    .expect("source writes");
    let out = compile(&[source], &[]);
    let report = check_strict(
        &binaries(out.path()),
        stdlib_classes(),
        Some(&[String::new()]),
    )
    .expect("check runs");
    report
        .program_classes
        .iter()
        .filter(|c| c.class == "Main")
        .flat_map(|c| &c.methods)
        .filter(|m| calls.iter().any(|(name, _)| m.name == *name))
        .filter(|m| !m.findings.is_empty())
        .map(|m| m.name.clone())
        .collect()
}

fn names(names: &[&str]) -> BTreeSet<String> {
    names.iter().map(|&n| n.to_owned()).collect()
}

#[test]
fn a_field_test_ends_at_the_calls_that_can_write_the_field() {
    // As many fields as one method's set holds, and one more.
    let fields: String = (0..257).map(|i| format!("int f{i};")).collect();
    let store = |n: usize| (0..n).map(|i| format!("f{i}=1;")).collect::<String>();
    let rest = format!(
        "{fields} void most(){{{}}} void more(){{{}}}
         void writesOther(){{other=null;}} void writes(){{value=null;}}
         interface Listener{{void on();}} @Nullable Listener listener;
         static int c() throws Throwable {{
             MethodHandle h=Linker.nativeLinker().downcallHandle(Linker.nativeLinker().defaultLookup().find(\"abs\").orElseThrow(),FunctionDescriptor.of(ValueLayout.JAVA_INT,ValueLayout.JAVA_INT));
             return (int)h.invokeExact(1);
         }}
         static void foreign(){{try{{c();}}catch(Throwable t){{}}}}
         volatile boolean flag; void readsVolatile(){{boolean b=flag;}} synchronized void locked(){{}}
         void block(){{synchronized(this){{}}}}
         static void reads(){{try{{new java.io.FileInputStream(\"f\").read();}}catch(java.io.IOException e){{}}}}
         Thread spare=new Thread(); void startsSpare(){{spare.start();}}",
        store(256),
        store(257),
    );
    let calls = [
        ("afterQuiet", "quiet();"),
        ("afterOther", "writesOther();"),
        ("afterWrite", "writes();"),
        ("afterMost", "most();"),
        ("afterMore", "more();"),
        ("afterForeign", "foreign();"),
        (
            "afterUnseen",
            "java.util.Objects.requireNonNull(listener).on();",
        ),
        ("afterVolatile", "readsVolatile();"),
        ("afterLocked", "locked();"),
        ("afterPrint", "System.out.println(\"a\");"),
        ("afterBlock", "block();"),
        ("afterYield", "Thread.yield();"),
        ("afterStart", "startsSpare();"),
        ("afterRead", "reads();"),
    ];
    assert_eq!(
        refused_after_calls(&rest, &calls),
        names(&["afterWrite", "afterMore", "afterForeign", "afterUnseen"])
    );
    // A second thread that writes another field ends no more tests of this one.
    let idle = format!("{rest} static void start(Main m){{new Thread(()->m.other=null).start();}}");
    assert_eq!(
        refused_after_calls(&idle, &calls),
        names(&["afterWrite", "afterMore", "afterForeign", "afterUnseen",])
    );
    // With one that writes this field, whatever can let it run or hand over to it ends the
    // test too.
    let threaded =
        format!("{rest} static void start(Main m){{new Thread(()->m.value=null).start();}}");
    assert_eq!(
        refused_after_calls(&threaded, &calls),
        names(&[
            "afterWrite",
            "afterMore",
            "afterForeign",
            "afterUnseen",
            "afterVolatile",
            "afterLocked",
            "afterPrint",
            "afterBlock",
            "afterYield",
            "afterStart",
            "afterRead",
        ])
    );
    // A shutdown hook can run as any method of the program begins.
    let hooked = format!(
        "{rest} static void hook(Main m){{Runtime.getRuntime().addShutdownHook(new Thread(()->m.value=null));}}"
    );
    let refused = refused_after_calls(&hooked, &calls);
    for name in ["afterQuiet", "afterOther", "afterMost"] {
        assert!(refused.contains(name), "{name}: {refused:?}");
    }
}

/// Whether the check refuses `text`, the source of class `name`, with the program it needs
/// around it in `others`.
fn refuses(name: &str, text: &str) -> bool {
    refuses_as(name, text, false)
}

/// The same for a program that starts at `name`'s `main`, so that nothing calls it from outside.
fn refuses_from_main(name: &str, text: &str) -> bool {
    refuses_as(name, text, true)
}

fn refuses_as(name: &str, text: &str, from_main: bool) -> bool {
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join(format!("{name}.java"));
    fs::write(&source, format!("import java.util.*;import java.util.concurrent.*;import java.util.function.*;import java.lang.invoke.*;import org.jspecify.annotations.*;\n{text}"))
        .expect("source writes");
    let out = compile(&[source], &[]);
    let report = if from_main {
        check_from_main(&binaries(out.path()), stdlib_classes(), name)
    } else {
        check_strict(
            &binaries(out.path()),
            stdlib_classes(),
            Some(&[String::new()]),
        )
    }
    .expect("check runs");
    report
        .program_classes
        .iter()
        .flat_map(|c| &c.methods)
        .any(|m| !m.findings.is_empty())
}

#[test]
fn a_null_that_needs_a_program_of_its_own_shape_is_refused() {
    // The entry class's initializer runs before `main`, and a thread reads what it writes.
    assert!(refuses_from_main(
        "Main",
        "@NullMarked public class Main {
           static { Worker.value=\"a\"; new Thread(Worker::run).start();
             while(!Worker.tested){Thread.yield();} Worker.value=null; Worker.cleared=true; }
           public static void main(String[] args){} }
         @NullMarked class Worker { static @Nullable String value; static volatile boolean tested, cleared;
           static void run(){ if(value!=null){ tested=true; while(!cleared){Thread.yield();} value.length(); } } }"
    ));
    // A callback that isn't given, which a method of the library calls.
    assert!(refuses(
        "Main",
        "@NullMarked public class Main { @Nullable String value;
           public void run(Consumer<String> c){ if(value!=null){ List.of(\"a\").forEach(c); value.length(); } } }"
    ));
    // A map whose methods another thread can run between two of them.
    assert!(refuses(
        "Main",
        "@NullMarked public class Main { static final Map<String,String> map=new Hashtable<>();
           static void read(String k){ if(map.containsKey(k)){map.get(k).length();} }
           public static void main(String[] args){ new Thread(()->map.remove(\"a\")).start(); read(\"a\"); } }"
    ));
    // A blocking queue that the library makes.
    assert!(refuses(
        "Main",
        "@NullMarked public class Main { final Queue<Runnable> queue; Main(Queue<Runnable> q){queue=q;}
           void drainOne(){ if(!queue.isEmpty()){queue.poll().run();} }
           public static void main(String[] args){ var pool=(ThreadPoolExecutor)Executors.newFixedThreadPool(1);
             new Main(pool.getQueue()).drainOne(); pool.shutdown(); } }"
    ));
    // More repeated accessors than the check has room for leave a field its room.
    let nine: String = (0..9).map(|i| format!("int f{i},")).collect();
    let calls: String = (0..9).map(|i| format!("n+=d.f{i}()+d.f{i}();")).collect();
    assert!(!refuses(
        "Main",
        &format!(
            "@NullMarked public class Main {{ record Many({nine} int last){{}} @Nullable String value;
               int run(Many d,int a,int b,int c){{ int n=0; {calls} if(value!=null){{n+=value.length();}} return n; }}
               public static void main(String[] args){{}} }}"
        )
    ));
    // The lock that each method of a `Hashtable` takes doesn't span two of them, and a caller
    // that isn't given may use threads.
    assert!(refuses(
        "Main",
        "@NullMarked public class Main { static final Map<String,String> map=new Hashtable<>();
           static void read(String k){ if(map.containsKey(k)){map.get(k).length();} } }"
    ));
    // The value of a `putIfAbsent` replaces the map that was read for it.
    assert!(refuses_from_main(
        "Main",
        "@NullMarked public class Main { static Map<String,Box> map=new HashMap<>();
           static class Box { Box(){ map=new HashMap<>(); } }
           static void run(String k){ map.putIfAbsent(k,new Box()); map.get(k).toString(); }
           public static void main(String[] args){ run(\"a\"); } }"
    ));
    // A `VarHandle` stores a map that nothing assigns.
    assert!(refuses_from_main(
        "Main",
        "@NullMarked public class Main {
           static class Bad extends HashMap<String,String> { @Override public boolean containsKey(Object k){return true;}
             @Override public @Nullable String get(Object k){return null;} }
           static final VarHandle MAP; static { try { MAP=MethodHandles.lookup().findVarHandle(Main.class,\"map\",Map.class); }
             catch(ReflectiveOperationException e){throw new ExceptionInInitializerError(e);} }
           Map<String,String> map=new HashMap<>();
           void read(String k){ MAP.set(this,new Bad()); if(map.containsKey(k)){map.get(k).length();} }
           public static void main(String[] args){ new Main().read(\"a\"); } }"
    ));
    // Elements of an array, accessed in modes that order memory, hand a write over.
    assert!(refuses_from_main(
        "Main",
        "@NullMarked public class Main { static @Nullable String value; static final boolean[] flags=new boolean[2];
           static final VarHandle F=MethodHandles.arrayElementVarHandle(boolean[].class);
           public static void main(String[] args){ value=\"a\";
             new Thread(()->{ while(!(boolean)F.getAcquire(flags,0)){Thread.onSpinWait();} value=null; F.setRelease(flags,1,true); }).start();
             if(value!=null){ F.setRelease(flags,0,true); while(!(boolean)F.getAcquire(flags,1)){} value.length(); } } }"
    ));
    // Concurrent queues hand a write over, also where they are declared as `Queue`.
    assert!(refuses_from_main(
        "Main",
        "@NullMarked public class Main { static @Nullable String value;
           public static void main(String[] args){ value=\"a\";
             Queue<String> go=new ConcurrentLinkedQueue<>(), back=new ConcurrentLinkedQueue<>();
             new Thread(()->{ while(go.isEmpty()){Thread.onSpinWait();} value=null; back.add(\"a\"); }).start();
             if(value!=null){ go.add(\"a\"); while(back.isEmpty()){} value.length(); } } }"
    ));
    // Without a `main`, code that isn't given can set a field that isn't private to null.
    assert!(refuses(
        "Main",
        "@NullMarked public class Main { public @Nullable String value=\"a\";
           public void use(Runnable r){ if(value!=null){ r.run(); value.length(); } } }"
    ));
    assert!(!refuses(
        "Main",
        "@NullMarked public class Main { private @Nullable String value=\"a\";
           public void use(Runnable r){ if(value!=null){ r.run(); value.length(); } } }"
    ));
    // A reference queue hands a write over, without a lock or a `volatile` field.
    assert!(refuses_from_main(
        "Main",
        "@NullMarked public class Main { static @Nullable String value;
           public static void main(String[] args){ var go=new java.lang.ref.ReferenceQueue<Object>(); var back=new java.lang.ref.ReferenceQueue<Object>();
             var first=new java.lang.ref.WeakReference<Object>(new Object(),go); var second=new java.lang.ref.WeakReference<Object>(new Object(),back);
             value=\"a\";
             new Thread(()->{ while(go.poll()==null){Thread.onSpinWait();} value=null; second.enqueue(); }).start();
             if(value!=null){ first.enqueue(); while(back.poll()==null){} value.length(); } } }"
    ));
    // A callback that isn't given is called through a supertype of what a method takes.
    assert!(refuses(
        "Main",
        "@NullMarked public class Main { interface Action extends Consumer<String> {}
           private @Nullable String value=\"a\"; public void forget(){value=null;}
           public void run(Action action){ if(value!=null){ List.of(\"a\").forEach(action); value.length(); } } }"
    ));
    // The same shapes without what makes them unsafe.
    assert!(!refuses(
        "Main",
        "@NullMarked public class Main { static final Map<String,String> map=new HashMap<>();
           static void read(String k){ if(map.containsKey(k)){map.get(k).length();} }
           public static void main(String[] args){ new Thread(()->{}).start(); read(\"a\"); } }"
    ));
}

/// Each method reads a collection that it asked first. Which of them the check refuses, where
/// `extra` is more of the class's members.
fn refused_reads(extra: &str) -> BTreeSet<String> {
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("Main.java");
    let members = r#"
        final Map<String,String> map=new HashMap<>(); Map<String,String> other=new HashMap<>();
        final Map<String,@Nullable String> holes=new HashMap<>();
        final Deque<String> queue=new ArrayDeque<>(); final Deque<@Nullable String> gaps=new LinkedList<>();
        Map<String,String> given;
        Main(Map<String,String> given){this.given=given;}
        static void quiet(){} static void use(String s){s.length();}
        void drop(String k){map.remove(k);}
        void guard(String k){if(!map.containsKey(k))return;quiet();use(map.get(k));}
        void walk(){int n=0;for(String k:map.keySet()){n+=map.get(k).length();}}
        void peeked(){if(!queue.isEmpty()){use(queue.peek());use(queue.peek());}}
        void put(String k){map.putIfAbsent(k,"v");use(map.get(k));}
        void nullableValue(String k){if(holes.containsKey(k))use(holes.get(k));}
        void nullableElement(){if(!gaps.isEmpty())use(gaps.peek());}
        void undeclared(String k){if(given.containsKey(k))use(given.get(k));}
        void local(Map<String,String> m,String k){if(m.containsKey(k))use(m.get(k));}
        void otherKey(String k,String j){if(map.containsKey(k))use(map.get(j));}
        void otherMap(String k){if(map.containsKey(k))use(other.get(k));}
        void newKey(String k){if(map.containsKey(k)){k="b";use(map.get(k));}}
        void removed(String k){if(map.containsKey(k)){drop(k);use(map.get(k));}}
        void cleared(String k){if(other.containsKey(k)){other.clear();use(other.get(k));}}
        void replaced(String k){if(other.containsKey(k)){other=new HashMap<>();use(other.get(k));}}
        void oneWay(String k,boolean b){if(b||map.containsKey(k))use(map.get(k));}
        void caught(String k){if(map.containsKey(k)){try{drop(k);throw new RuntimeException();}catch(RuntimeException e){use(map.get(k));}}}
        void locked(String k){if(map.containsKey(k)){synchronized(this){use(map.get(k));}}}
        void afterwards(String k){if(map.containsKey(k)){quiet();}use(map.get(k));}
        void maybePut(String k,@Nullable String v){map.putIfAbsent(k,v);use(map.get(k));}
        void walkRemoving(){for(String k:map.keySet()){drop(k);use(map.get(k));}}
        void walkOther(){for(String k:map.keySet()){use(other.get(k));}}
        void polled(){if(!queue.isEmpty()){use(queue.poll());use(queue.poll());}}
        void empty(){if(queue.isEmpty())use(queue.peek());}
    "#;
    fs::write(
        &source,
        format!(
            "import java.util.*;import org.jspecify.annotations.*;\n@NullMarked public class Main{{{members}{extra}}}"
        ),
    )
    .expect("source writes");
    let out = compile(&[source], &[]);
    let report = check_strict(
        &binaries(out.path()),
        stdlib_classes(),
        Some(&[String::new()]),
    )
    .expect("check runs");
    report
        .program_classes
        .iter()
        .filter(|c| c.class == "Main")
        .flat_map(|c| &c.methods)
        .filter(|m| {
            m.findings.iter().any(|f| {
                matches!(
                    f.kind,
                    brolga_frontend::FindingKind::NullDereference { .. }
                        | brolga_frontend::FindingKind::NullForNonNull { .. }
                )
            })
        })
        .map(|m| m.name.clone())
        .collect()
}

#[test]
fn a_read_of_a_collection_gives_a_value_after_the_method_asked_it() {
    let refused = [
        "nullableValue",
        "nullableElement",
        "undeclared",
        "local",
        "otherKey",
        "otherMap",
        "newKey",
        "removed",
        "cleared",
        "replaced",
        "oneWay",
        "afterwards",
        "caught",
        "locked",
        "maybePut",
        "walkRemoving",
        "walkOther",
        "polled",
        "empty",
    ];
    // `undeclared` holds a field whose stores aren't new collections, which matters only where
    // the program makes a collection that changes by itself.
    let mut plain = names(&refused);
    plain.remove("undeclared");
    assert_eq!(refused_reads(""), plain);
    let concurrent = "static Object made(){return new java.util.concurrent.ConcurrentHashMap<>();}";
    assert_eq!(refused_reads(concurrent), names(&refused));
    let weak = "static Object made(){return new WeakHashMap<>();}";
    assert_eq!(refused_reads(weak), names(&refused));
    // A map of the program's own could be in a field that something else than a new collection
    // of the library's is stored in, which `given` is.
    let own = "static final class Odd extends HashMap<String,String>{}";
    assert_eq!(refused_reads(own), names(&refused));
    let anonymous = "Map<String,String> odd=new HashMap<>(){};
        void anonymousMap(String k){if(odd.containsKey(k))use(odd.get(k));}";
    let mut more = names(&refused);
    more.insert("anonymousMap".to_owned());
    assert_eq!(refused_reads(anonymous), more);
}

// Check mode carries on past a method that fails to lift. The call that may select it is one of
// which nothing is known.
#[test]
fn a_method_that_fails_to_lift_behind_a_dispatch_is_a_call_of_which_nothing_is_known() {
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("Main.java");
    fs::write(&source, "import java.lang.invoke.MethodHandles;import org.jspecify.annotations.*;@NullMarked public class Main{@Nullable String value;static Object make(MethodHandles.Lookup l,String n,Class<?> t){return n;}static class Base{void act(){}}static final class Odd extends Base{@Override void act(){String made=\"MARK\";}}void use(Base b){if(value!=null){b.act();value.length();}}void forget(){value=null;}public static void main(String[] args){new Main().use(args.length>0?new Base():new Odd());}}").expect("source writes");
    let out = compile(&[source], &[]);
    let file = out.path().join("Main$Odd.class");
    let bytes = fs::read(&file).expect("class reads");
    let mut class = ClassFile::from_slice(&bytes).expect("class parses");
    load_a_dynamic_constant(&mut class, "act", "Ljava/lang/String;", true);
    let mut changed = Vec::new();
    class.to_bytes(&mut changed).expect("class writes");
    fs::write(&file, changed).expect("class replaces");
    let whole = check_strict(
        &binaries(out.path()),
        stdlib_classes(),
        Some(&[String::new()]),
    )
    .expect("check runs");
    let reachable =
        check_from_main(&binaries(out.path()), stdlib_classes(), "Main").expect("check runs");
    for report in [whole, reachable] {
        let text = report.format_text();
        assert!(
            text.contains("a call may have changed the field after its null test"),
            "{text}"
        );
    }
}

#[test]
fn getter_checks_follow_the_fields_of_every_target_and_step() {
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("Main.java");
    fs::write(
        &source,
        r#"
import org.jspecify.annotations.*;
@NullMarked public class Main {
    @Nullable String value;
    volatile @Nullable String changing;
    @Nullable String get() { return value; }
    @Nullable String read() { return changing; }
    @Nullable String computed() { return value == null ? "x" : value; }
    synchronized @Nullable String locked() { return value; }
    @Nullable String effect() { changing = null; return value; }
    void clear() { value = null; }
    void indirect() { clear(); }
    @NullUnmarked String unmarked() { return value; }
    @Nullable String[] entries = new String[1];
    @NullUnmarked String[] raw() { return entries; }
    @Nullable String[] items() { return entries; }
    void element() { raw(); items()[0].length(); }
    void stillNullable() { unmarked(); get().length(); }
    void plain() { if (get()!=null) get().length(); }
    void mixed() { if (value!=null) get().length(); if (get()!=null) value.length(); }
    void unrelated() { if (get()!=null) { changing=null; get().length(); } }
    void setter() { if (get()!=null) { clear(); get().length(); } }
    void transitive() { if (get()!=null) { indirect(); get().length(); } }
    void alias(Main m) { if (get()!=null) { m.value=null; get().length(); } }
    void other(Main m) { if (get()!=null) m.get().length(); }
    void monitor() { if (get()!=null) { synchronized(this) {} get().length(); } }
    void start() { new Thread(this::clear).start(); }
    synchronized void pause() throws Exception { if (get()!=null) { wait(); get().length(); } }
    void unstable() { if (read()!=null) read().length(); }
    void calculation() { if (computed()!=null) computed().length(); }
    void locking() { if (locked()!=null) locked().length(); }
    void sideEffect() { if (effect()!=null) effect().length(); }

    Main next = this;
    Main child() { return next; }
    void chain() { if (child().get()!=null) child().get().length(); }
    void head(Main m) { if (child().get()!=null) { next=m; child().get().length(); } }
    void tail() { if (child().get()!=null) { child().clear(); child().get().length(); } }

    interface View { @Nullable String text(); }
    static class A implements View {
        @Nullable String a;
        public @Nullable String text() { return a; }
        void reset() { a=null; }
    }
    static class B extends A {
        @Nullable String b;
        public @Nullable String text() { return b; }
        boolean fill() { b="set"; return true; }
    }
    void asserted(A x) { assert x.text()!=null; x.text().length(); }
    void conditionalStore(A x, B y) { assert y.fill() && x.text()!=null; x.text().length(); }
    void both(A x) { if (x.text()!=null) x.text().length(); }
    void viaInterface(View x) { if (x.text()!=null) x.text().length(); }
    void first(A x) { if (x.text()!=null) { x.reset(); x.text().length(); } }
    void second(A x, B y) { if (x.text()!=null) { y.b=null; x.text().length(); } }
    static class Base { @Nullable String s; @Nullable String note(){ return s; } }
    static class Bad extends Base { @Nullable String note(){ s=null; return s; } }
    void override(Base x) { if (x.note()!=null) x.note().length(); }
}
"#,
    )
    .expect("source writes");
    let out = compile(&[source], &[]);
    let report = check_strict(
        &binaries(out.path()),
        stdlib_classes(),
        Some(&[String::new()]),
    )
    .expect("check runs");
    let refused: BTreeSet<_> = report
        .program_classes
        .iter()
        .flat_map(|c| &c.methods)
        .filter(|m| !m.findings.is_empty())
        .map(|m| m.name.clone())
        .collect();
    assert_eq!(
        refused,
        names(&[
            "setter",
            "conditionalStore",
            "stillNullable",
            "element",
            "transitive",
            "alias",
            "other",
            "monitor",
            "pause",
            "unstable",
            "calculation",
            "locking",
            "sideEffect",
            "head",
            "tail",
            "first",
            "second",
            "override"
        ]),
        "{}",
        report.format_text()
    );
}

#[test]
fn getter_checks_from_main_consider_only_instantiated_receivers() {
    for (created, refused) in [("Main", false), ("Bad", true)] {
        assert_eq!(refuses_from_main("Main", &format!(
            "@NullMarked public class Main {{
                @Nullable String value;
                @Nullable String get() {{return value;}}
                static class Bad extends Main {{ @Override @Nullable String get() {{value=null; return value;}} }}
                static void use(Main x) {{if(x.get()!=null)x.get().length();}}
                public static void main(String[] args) {{use(new {created}());}}
            }}"
        )), refused, "{created}");
    }
}

#[test]
fn a_constructor_store_ends_a_test_even_for_a_final_alternative() {
    assert!(refuses_from_main(
        "FinalStale",
        r#"
        @NullMarked public class FinalStale {
            static class A {
                final @Nullable String s;
                A() {
                    if (text() == null) {
                        s = "x";
                        @Nullable String n = null;
                        if (text() != null) n.length();
                    } else {
                        s = "y";
                    }
                }
                @Nullable String text() { return s; }
            }
            static class B extends A {
                @Nullable String t;
                @Override @Nullable String text() { return t; }
            }
            public static void main(String[] args) { new B(); new A(); }
        }"#
    ));
}

#[test]
fn getter_checks_distinguish_super_from_dispatch_and_cover_generated_receivers() {
    assert!(!refuses(
        "Main",
        r#"
        @NullMarked class Parent {
            @Nullable String value;
            @Nullable String get() { return value; }
        }
        @NullMarked public class Main extends Parent {
            @Override @Nullable String get() { return value == null ? "x" : value; }
            void read() { if (super.get()!=null) super.get().length(); }
        }"#
    ));
    for receiver in [
        "() -> calls++ == 0 ? \"x\" : null",
        "new View() { public @Nullable String get() { return calls++ == 0 ? \"x\" : null; } }",
        "Choice.SPECIAL",
    ] {
        assert!(
            refuses_from_main(
                "Main",
                &format!(
                    r#"
            @NullMarked public class Main {{
                static int calls;
                interface View {{ @Nullable String get(); }}
                static class Plain implements View {{
                    @Nullable String s;
                    public @Nullable String get() {{return s;}}
                }}
                enum Choice implements View {{
                    SPECIAL {{ public @Nullable String get() {{return calls++ == 0 ? "x" : null;}} }},
                    PLAIN;
                    @Nullable String value;
                    public @Nullable String get() {{return value;}}
                }}
                static void read(View x) {{ if(x.get()!=null) x.get().length(); }}
                public static void main(String[] args) {{ read(new Plain()); read({receiver}); }}
            }}"#
                )
            ),
            "{receiver}"
        );
    }
}

#[test]
fn getter_checks_track_a_mutable_field_beside_a_final_one() {
    for (write, refused) in [("quiet();", false), ("y.value=null;", true)] {
        assert_eq!(
            refuses(
                "Main",
                &format!(
                    r#"
            @NullMarked public class Main {{
                static class Fixed {{
                    final @Nullable String value;
                    Fixed() {{ value = "x"; }}
                    @Nullable String get() {{ return value; }}
                }}
                static class Mutable extends Fixed {{
                    @Nullable String value;
                    @Override @Nullable String get() {{ return value; }}
                }}
                static void quiet() {{}}
                void test(Fixed x, Mutable y) {{ if (x.get()!=null) {{ {write} x.get().length(); }} }}
            }}"#
                )
            ),
            refused,
            "{write}"
        );
    }
}

#[test]
fn getter_checks_end_when_another_thread_can_clear_the_field() {
    assert!(refuses_from_main(
        "Main",
        r#"
        @NullMarked public class Main {
            @Nullable String value = "x";
            @Nullable String get() { return value; }
            public static void main(String[] args) throws Exception {
                Main m = new Main();
                Thread t = new Thread(() -> m.value=null);
                if (m.get()!=null) { t.start(); t.join(); m.get().length(); }
            }
        }"#
    ));
}

#[test]
fn getter_checks_bound_distinct_fields_instead_of_receiver_classes() {
    for (count, refused) in [(16, false), (17, true)] {
        let classes: String = (0..count).map(|i| format!(
            "static class C{i} implements View {{ @Nullable String s; public @Nullable String get() {{return s;}} }}"
        )).collect();
        assert_eq!(
            refuses(
                "Main",
                &format!(
                    r#"
            @NullMarked public class Main {{
                interface View {{ @Nullable String get(); }}
                {classes}
                static class Also extends C0 {{}}
                void read(View v) {{ if (v.get()!=null) v.get().length(); }}
            }}"#
                )
            ),
            refused,
            "{count}"
        );
    }
}

/// The instruction resolves before checking its receiver. Only its handler can continue.
#[test]
fn a_missing_dependency_leaves_only_the_handler_for_the_null_check() {
    let dir = TempDir::new().expect("source folder");
    let source = dir.path().join("App.java");
    fs::write(
        &source,
        r#"
import org.jspecify.annotations.*;
class Gone { void f() {} }
@NullMarked class App {
    static void use(@Nullable Gone g, @Nullable Object other) {
        try {
            g.f();
            other.toString();
        } catch (LinkageError e) {
            other.hashCode();
        }
    }
    public static void main(String[] args) { use(null, null); }
}
"#,
    )
    .expect("write source");
    let classes = compile(&[source], &[]);
    fs::remove_file(classes.path().join("Gone.class")).expect("omit dependency");
    let checked =
        check_from_main(&binaries(classes.path()), stdlib_classes(), "App").expect("check");
    let sites: Vec<_> = checked
        .program_classes
        .iter()
        .flat_map(|c| &c.methods)
        .flat_map(|m| &m.findings)
        .collect();
    assert_eq!(sites.len(), 2, "{sites:?}");
    assert_eq!(sites[0].kind.missing_class(), Some("Gone"));
    assert!(matches!(
        sites[1].kind,
        brolga_frontend::FindingKind::NullDereference { .. }
    ));
    assert_eq!(sites[1].location.line, Some(10));
}

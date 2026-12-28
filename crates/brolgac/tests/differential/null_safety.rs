//! JSpecify's null annotations as `--check` reads them. The expected tables come from what
//! `javap -v -p` prints of the same class files, so nobody types them.

use std::{
    collections::{BTreeMap, BTreeSet},
    fs,
    path::{Path, PathBuf},
    process::Command,
};

use brolga_frontend::{CodeStatus, Declared, NullTables, Nullness};
use brolgac::{CheckReport, CompilerError, NullSafetySection};
use ristretto_classfile::{ClassFile, attributes::Attribute};
use tempfile::TempDir;

use super::common::{
    CachedJavac, collect_files_with_ext, compile_java_stages, javac_command,
    jspecify_annotations_cp, runtime_staticlib, stdlib_classes, stdlib_dir, workspace_root,
};

#[path = "null_places.rs"]
mod places;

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

fn check_whole(classes: &[Vec<u8>], packages: &[&str]) -> Result<CheckReport, CompilerError> {
    let packages: Vec<String> = packages.iter().map(|&p| p.to_owned()).collect();
    brolgac::check_whole_program_with_packages(classes, &[], Some(&packages))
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
        })
    }

    fn unspecified(ty: &str) -> Option<Declared> {
        let dimensions = ty.len() - ty.trim_start_matches('[').len();
        let element = &ty[dimensions..];
        let count = dimensions + usize::from(element.starts_with(['L', 'T']));
        (count > 0).then(|| Declared {
            levels: vec![Nullness::Unspecified; count],
            variable: element.starts_with('T'),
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

fn run_check(dir: &Path, arguments: &[&str]) -> String {
    let out = Command::new(env!("CARGO_BIN_EXE_brolgac"))
        .current_dir(dir)
        .args(arguments)
        .arg("--check")
        .arg("--stdlib")
        .arg(stdlib_dir())
        .arg("--runtime")
        .arg(runtime_staticlib())
        .output()
        .expect("brolgac runs");
    assert!(
        out.status.success(),
        "{}",
        String::from_utf8_lossy(&out.stderr)
    );
    String::from_utf8(out.stdout).expect("UTF-8")
}

fn block(report: &str) -> Vec<&str> {
    report
        .lines()
        .skip_while(|l| *l != "Null safety (methods):")
        .take_while(|l| !l.is_empty())
        .collect()
}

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

fn counts(checked: usize, declared: usize, unmarked: usize) -> Vec<String> {
    vec![
        "Null safety (methods):".to_owned(),
        format!("  checked: {checked}"),
        format!("  declared by libraries: {declared}"),
        format!("  unmarked: {unmarked}"),
    ]
}

#[test]
fn check_counts_reached_methods_by_how_their_code_is_taken() {
    let dir = counted_program();
    let arguments = ["-cp", "classes", "--main", "app.Main"];
    // `main` and its lambda; `give`; `take`.
    assert_eq!(block(&run_check(dir.path(), &arguments)), counts(2, 1, 1));
    let json = run_check(dir.path(), &[&arguments[..], &["--format=json"]].concat());
    let json: serde_json::Value = serde_json::from_str(&json).expect("JSON");
    assert_eq!(
        json["null_safety"],
        serde_json::json!({
            "status": "counted",
            "checked_methods": 2,
            "declared_methods": 1,
            "unmarked_methods": 1,
        })
    );
}

#[test]
fn the_project_file_says_which_packages_are_the_project() {
    let dir = counted_program();
    let arguments = ["-cp", "classes", "--main", "app.Main"];
    fs::write(
        dir.path().join("brolga.toml"),
        "[null-safety]\npackages = [\"lib\"]\n",
    )
    .expect("writes");
    assert_eq!(block(&run_check(dir.path(), &arguments)), counts(1, 2, 1));
    // With no entry class, every method counts: the two constructors and `unreached` too.
    let whole = run_check(dir.path(), &["-cp", "classes"]);
    assert_eq!(block(&whole), counts(2, 4, 2), "{whole}");
}

#[test]
fn without_an_entry_class_or_packages_nothing_is_counted() {
    let dir = counted_program();
    let report = run_check(dir.path(), &["-cp", "classes"]);
    assert_eq!(
        block(&report),
        ["Null safety (methods):", "  not counted without --main"]
    );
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
    let report = brolgac::check_reachable_program_bytes_with_stdlib(
        &binaries(out.path()),
        stdlib_classes(),
        "Main",
    )
    .expect("the check runs");
    assert_eq!(report.null_safety, None);
    assert_eq!(report.null_tables, None);
    assert!(!report.format_json().contains("null_safety"));
    assert!(!report.format_text().contains("Null safety"));
    assert!(matches!(
        brolgac::check_reachable_program_bytes_with_stdlib(
            &binaries(counted_program().path().join("classes").as_path()),
            stdlib_classes(),
            "app/Main",
        )
        .expect("the check runs")
        .null_safety,
        Some(NullSafetySection::Counted { .. })
    ));
}

#[test]
fn a_mark_on_a_module_in_a_jar_marks_nothing() {
    let dir = TempDir::new().expect("a temporary folder");
    let mut sources = Vec::new();
    collect_files_with_ext(
        &workspace_root().join("tests/annotations"),
        "java",
        &mut sources,
    );
    for (name, text) in [
        (
            "module-info.java",
            "@org.jspecify.annotations.NullMarked module m { }",
        ),
        (
            "app/Main.java",
            "package app; public class Main {
                 static @org.jspecify.annotations.Nullable String held;
                 public static void main(String[] args) {} }",
        ),
    ] {
        let path = dir.path().join("src").join(name);
        fs::create_dir_all(path.parent().expect("a folder")).expect("folders");
        fs::write(&path, text).expect("writes");
        sources.push(path);
    }
    let classes = dir.path().join("classes");
    let javac = javac_command()
        .arg("-d")
        .arg(&classes)
        .args(&sources)
        .cached_output()
        .expect("javac runs");
    assert!(
        javac.status.success(),
        "{}",
        String::from_utf8_lossy(&javac.stderr)
    );
    assert!(classes.join("module-info.class").is_file());
    let jar = Command::new("jar")
        .current_dir(dir.path())
        .args(["--create", "--file", "m.jar", "-C", "classes", "."])
        .status()
        .expect("jar runs");
    assert!(jar.success());
    let report = run_check(dir.path(), &["-cp", "m.jar", "--main", "app.Main"]);
    assert_eq!(block(&report), counts(0, 0, 1), "{report}");
}

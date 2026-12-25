//! Resource bundle classes, found at compile time. `ResourceBundle.getBundle` finds a class
//! bundle by name at run time; a compiled program can create only classes it was built with. So
//! for each string constant that a program class mentioning `getBundle` holds, the compiler
//! looks for class path classes named that base name or the base name followed by `_`, keeps
//! those the JVM would instantiate, and generates [`BUNDLE_TABLE`] methods that pass them to the
//! library. The lifter sends a `getBundle` call whose name is such a constant to its method, so a
//! bundle class is compiled only when a reachable lookup can find it.
//!
//! The JVM, by probe, skips a class of a bundle's name that is not a `ResourceBundle`, is
//! abstract, or has no public no-argument constructor, and creates one that is not public. A
//! base name with a `/` names no class. Properties bundles are resources, embedded by the
//! resource plan.

use std::collections::{BTreeMap, BTreeSet};

use brolga_frontend::bundles::{
    BUNDLE_TABLE, GET_BUNDLE_DESCRIPTORS, HIDDEN_GET_BUNDLE, RESOURCE_BUNDLE, hidden_descriptor,
    table_method,
};
use brolga_frontend::descriptor::parse_method_descriptor;
use ristretto_classfile::{
    ClassAccessFlags, ClassFile, Constant, MethodAccessFlags, attributes::Instruction,
};

use crate::{
    CompilerError,
    services::{Builder, Generated, build_index, bundle_factory_class, is_subtype},
};

/// The classes a compile adds for resource bundles, and what they stand for.
#[derive(Debug, Default)]
pub struct BundlePlan {
    pub classes: Vec<Vec<u8>>,
    /// For `--why`: each bundle's table method as `class.method`, and each factory class.
    pub names: BTreeMap<String, String>,
}

/// The classes that hold each base name's bundle classes, with what each stands for; empty when
/// no lookup can find one.
pub fn plan(
    program: &[Vec<u8>],
    stdlib: &dyn Fn() -> Result<Vec<Vec<u8>>, CompilerError>,
) -> Result<BundlePlan, CompilerError> {
    let bases = candidate_bases(program);
    if bases.is_empty() {
        return Ok(BundlePlan::default());
    }
    let names: BTreeSet<String> = program
        .iter()
        .filter_map(|bytes| {
            let class = ClassFile::from_slice(bytes).ok()?;
            let name = class.constant_pool.try_get_class(class.this_class).ok()?;
            Some(name.to_str_lossy().into_owned())
        })
        .collect();
    let mut matches: BTreeMap<&str, Vec<&str>> = BTreeMap::new();
    for base in &bases {
        if base.contains('/') || base.is_empty() {
            continue;
        }
        let internal = base.replace('.', "/");
        let prefix = format!("{internal}_");
        let found: Vec<&str> = names
            .get(&internal)
            .into_iter()
            .chain(
                names
                    .range(prefix.clone()..)
                    .take_while(|n| n.starts_with(&prefix)),
            )
            .map(String::as_str)
            .collect();
        if !found.is_empty() {
            matches.insert(base, found);
        }
    }
    if matches.is_empty() {
        return Ok(BundlePlan::default());
    }
    let index = build_index(program, &stdlib()?);
    let mut tables: BTreeMap<&str, Vec<&str>> = BTreeMap::new();
    for (base, found) in matches {
        let bundles: Vec<&str> = found
            .into_iter()
            .filter(|class| {
                index.get(*class).is_some_and(|summary| {
                    summary.public_no_arg_constructor
                        && !summary.access.contains(ClassAccessFlags::ABSTRACT)
                        && is_subtype(&index, class, RESOURCE_BUNDLE)
                })
            })
            .collect();
        if !bundles.is_empty() {
            tables.insert(base, bundles);
        }
    }
    if tables.is_empty() {
        return Ok(BundlePlan::default());
    }
    let (classes, factories) = generate(&tables)?;
    let mut names: BTreeMap<String, String> = tables
        .keys()
        .map(|base| {
            (
                format!("{BUNDLE_TABLE}.{}", table_method(base)),
                format!("the bundles named {base}"),
            )
        })
        .collect();
    for (class, factory) in factories {
        names.insert(
            factory,
            format!("a class of bundle {}", bundle_of(&tables, class)),
        );
    }
    names.insert(BUNDLE_TABLE.to_owned(), "the bundle table".to_owned());
    Ok(BundlePlan { classes, names })
}

/// Every string constant of a program class that mentions `ResourceBundle` and `getBundle`. A
/// constant base name passed to `getBundle` is one of them.
fn candidate_bases(program: &[Vec<u8>]) -> BTreeSet<String> {
    let owner = memchr::memmem::Finder::new(RESOURCE_BUNDLE);
    let method = memchr::memmem::Finder::new("getBundle");
    let mut bases = BTreeSet::new();
    for bytes in program {
        if owner.find(bytes).is_none() || method.find(bytes).is_none() {
            continue;
        }
        // A class that does not parse is reported by the lifter.
        let Ok(class) = ClassFile::from_slice(bytes) else {
            continue;
        };
        for constant in class.constant_pool.iter() {
            if let Constant::String(index) = constant
                && let Ok(text) = class.constant_pool.try_get_utf8(*index)
            {
                bases.insert(text.to_str_lossy().into_owned());
            }
        }
    }
    bases
}

/// The bundle names whose table lists `class`, joined.
fn bundle_of(tables: &BTreeMap<&str, Vec<&str>>, class: &str) -> String {
    let bases: Vec<&str> = tables
        .iter()
        .filter(|(_, classes)| classes.contains(&class))
        .map(|(base, _)| *base)
        .collect();
    bases.join(", ")
}

/// The table class, with one method per base name and `getBundle` descriptor, and one factory
/// class per bundle class, with the factory of each bundle class.
fn generate<'t>(tables: &BTreeMap<&str, Vec<&'t str>>) -> Result<Generated<'t>, CompilerError> {
    let mut factories: BTreeMap<&str, String> = BTreeMap::new();
    for class in tables.values().flatten() {
        let next = format!("{BUNDLE_TABLE}$Factory{}", factories.len());
        factories.entry(class).or_insert(next);
    }
    let mut table = Builder::new(BUNDLE_TABLE, &[])?;
    for (base, classes) in tables {
        for descriptor in GET_BUNDLE_DESCRIPTORS {
            let params = parse_method_descriptor(descriptor)
                .expect("a getBundle descriptor parses")
                .params
                .len();
            let object = table.class("java/lang/Object")?;
            let mut code: Vec<Instruction> = (0..params)
                .map(|i| match i {
                    0 => Instruction::Aload_0,
                    1 => Instruction::Aload_1,
                    2 => Instruction::Aload_2,
                    _ => Instruction::Aload_3,
                })
                .collect();
            code.push(table.push_int(classes.len())?);
            code.push(Instruction::Anewarray(object));
            for (i, class) in classes.iter().enumerate() {
                let factory = &factories[class];
                let factory_ref = table.class(factory)?;
                let init = table.method_ref(factory, "<init>", "()V")?;
                code.extend([Instruction::Dup, table.push_int(i)?]);
                code.extend([
                    Instruction::New(factory_ref),
                    Instruction::Dup,
                    Instruction::Invokespecial(init),
                    Instruction::Aastore,
                ]);
            }
            let hidden = table.method_ref(
                RESOURCE_BUNDLE,
                HIDDEN_GET_BUNDLE,
                &hidden_descriptor(descriptor),
            )?;
            code.push(Instruction::Invokestatic(hidden));
            code.push(Instruction::Areturn);
            let params = u16::try_from(params).expect("at most four parameters");
            table.method(
                MethodAccessFlags::PUBLIC | MethodAccessFlags::STATIC,
                &table_method(base),
                descriptor,
                params + 5,
                params,
                code,
            )?;
        }
    }
    let mut classes = vec![table.finish()?];
    for (class, factory) in &factories {
        classes.push(bundle_factory_class(factory, class)?);
    }
    Ok((classes, factories))
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A class file with this name and string constants, and no code.
    fn class(name: &str, strings: &[&str]) -> Vec<u8> {
        let mut b = Builder::new(name, &[]).expect("builder");
        for s in strings {
            b.string(s).expect("string constant");
        }
        b.finish().expect("class bytes")
    }

    fn no_stdlib() -> Result<Vec<Vec<u8>>, CompilerError> {
        panic!("the library is read only when a class has a bundle's name")
    }

    /// A program whose classes never name `getBundle` gets no classes and reads no library.
    #[test]
    fn programs_without_get_bundle_pay_nothing() {
        let program = [
            class("app/Main", &["app.Messages"]),
            class("app/Messages_fr", &[]),
        ];
        assert!(plan(&program, &no_stdlib).expect("plan").classes.is_empty());
    }

    /// A constant that names no class gets no table, and reads no library either.
    #[test]
    fn names_without_classes_pay_nothing() {
        let program = [class(
            "app/Main",
            &["java/util/ResourceBundle", "getBundle", "app.Messages"],
        )];
        assert!(plan(&program, &no_stdlib).expect("plan").classes.is_empty());
    }
}

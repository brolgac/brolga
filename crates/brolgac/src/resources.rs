//! Class path resources that a compiled program can read with `getResourceAsStream`, or find by
//! address with `getResource`.
//!
//! The JVM reads a resource on the user's machine when the program asks for it. A compiled
//! program cannot, so the compiler copies resources from the build machine into the binary, and
//! it copies only what the program asks for by name. The rule, under the default
//! [`ResourceSelection::Referenced`]: a resource is embedded when a string constant in reachable
//! code is the name argument of a call that resolves to the standard library's
//! `Class.getResourceAsStream` or `getResource`, or `ClassLoader.getResourceAsStream`,
//! `getSystemResourceAsStream`, `getResource`, `getSystemResource`, `getResources`,
//! `getSystemResources` or `resources`. The constant must flow straight into the call, as
//! `ldc` followed by `invoke` does; a name held in a local, a field or a computation does not
//! count. A method of the program that only shares the name and descriptor is not a lookup.
//!
//! `Class.getResourceAsStream` and `getResource` resolve a relative name against the package of their receiver,
//! which must then be a class literal in the same method (an array literal counts as its element
//! class); with any other receiver only an absolute name, starting with `/`, is embedded. A
//! receiver from the bootstrap classes (`java.*`, primitives) finds nothing, as on the JVM.
//! A name with a `.`, `..` or empty segment finds nothing, at compile time or at run time. The
//! JVM resolves such a name against a directory on the class path but matches it exactly in a
//! jar, so the compiler warns instead of guessing which one the program meant.
//!
//! The first file of a name in class path order stands for it. A program that reaches a lookup of
//! every file of a name (`getResources`, `getSystemResources`, `resources`) gets the later files
//! of each embedded name too, under the numbers of their class path entries.
//!
//! A `ResourceBundle.getBundle` call whose base name is a constant embeds every class path
//! resource named after that base name, with `.` replaced by `/`, and an optional `_` suffix,
//! ending in `.properties`: the bundle's properties files for every locale.
//!
//! A lookup whose name is not a constant, or not one the compiler can resolve, is reported, since
//! it finds only resources embedded for another reason. [`ResourceSelection::All`] embeds every
//! resource instead, except hidden ones: a resource whose name, or whose file's real path inside
//! its class path directory, has a component starting with `.`, such as `.env` or `.git/config`.
//! Those are embedded only when a lookup names them.

use std::collections::{BTreeMap, BTreeSet};
use std::io;

use brolga_frontend::{
    ClassOrigin, LiftedProgram,
    bundles::{
        BUNDLE_TABLE, GET_BUNDLE_DESCRIPTORS, NEW_BUNDLE, NEW_BUNDLE_DESCRIPTOR, RESOURCE_BUNDLE,
        base_of_table_method,
    },
    descriptor::element_class,
    java_dialect::{
        JavaConstClassOp, JavaConstPrimitiveClassOp, JavaConstStringOp, JavaInvokeInterfaceOp,
        JavaInvokeSpecialOp, JavaInvokeStaticOp, JavaInvokeVirtualOp, JavaLocalLoadOp,
        JavaLocalStoreOp,
    },
    shown,
};
use pliron::{
    builtin::{
        op_interfaces::{OneRegionInterface, SingleBlockRegionInterface, SymbolOpInterface},
        ops::FuncOp,
    },
    context::{Context, Ptr},
    linked_list::ContainsLinkedList,
    operation::Operation,
    value::DefiningEntity,
    value::Value,
};
use serde::{Deserialize, Serialize};
use thiserror::Error;

use crate::CompilerError;

/// One resource a provider offers.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ResourceListing {
    /// The name a lookup uses, as `pkg/file.txt`.
    pub name: String,
    pub size: u64,
    /// Where the bytes come from, as `dir/pkg/file.txt` or `lib.jar!pkg/file.txt`.
    pub origin: String,
    /// Whether the name, or the real path of the file it reads, has a component starting with
    /// `.`.
    pub hidden: bool,
    /// The number of the class path entry that holds the file, counted from 1 in search order.
    #[serde(skip)]
    pub entry: u32,
    /// Whether an earlier entry holds a file of the name.
    #[serde(skip)]
    pub later: bool,
}

/// A class path file whose bytes could not be read when the compile asked for them.
#[derive(Debug, Error)]
#[error("cannot read {origin} on the class path: {source}")]
pub struct ResourceError {
    /// A file as `dir/file`, a jar, or a jar entry as `jar!entry`.
    pub origin: String,
    pub source: io::Error,
}

/// Where resources come from, such as a class path.
pub trait ResourceProvider {
    fn listing(&self) -> Vec<ResourceListing>;

    /// The bytes of resources [`ResourceProvider::listing`] named, in the order given.
    fn read_resources(&self, names: &[String]) -> Result<Vec<Vec<u8>>, ResourceError>;

    /// The files that [`ResourceProvider::listing`] leaves out because an earlier class path
    /// entry holds the name, in class path order.
    fn later_copies(&self, _name: &str) -> Vec<ResourceListing> {
        Vec::new()
    }

    /// The bytes of files [`ResourceProvider::later_copies`] named, in the order given.
    fn read_later_copies(
        &self,
        _copies: &[&ResourceListing],
    ) -> Result<Vec<Vec<u8>>, ResourceError> {
        unreachable!("a provider that lists later copies reads them")
    }

    /// For each service, a binary name such as `svc.Greeter`, every file named
    /// `META-INF/services/<service>` in class path order, shadowed copies included.
    fn service_files(&self, services: &[String]) -> Result<Vec<Vec<ServiceFile>>, ResourceError> {
        Ok(vec![Vec::new(); services.len()])
    }

    /// Warnings about what stands for `name`, for a resource the program asks for.
    fn resource_notes(&self, _name: &str) -> Vec<String> {
        Vec::new()
    }

    /// Every `provides` of every module descriptor, in class path order.
    fn module_provides(&self) -> Vec<ModuleProvides> {
        Vec::new()
    }
}

/// One provider a module descriptor declares. Class names are internal, such as `svc/Greeter`.
#[derive(Debug, Clone)]
pub struct ModuleProvides {
    /// The folder or jar holding the descriptor.
    pub source: String,
    pub module: String,
    pub service: String,
    pub provider: String,
}

/// A service configuration file read from a provider.
#[derive(Debug, Clone)]
pub struct ServiceFile {
    /// Where the bytes come from, as `dir/META-INF/services/svc.Greeter` or
    /// `lib.jar!META-INF/services/svc.Greeter`.
    pub origin: String,
    pub bytes: Vec<u8>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, serde::Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum ResourceSelection {
    /// Resources a lookup names with a constant.
    Referenced,
    /// Every resource except hidden ones.
    All,
}

/// The resources available to a compile and the rule that picks among them.
#[derive(Clone, Copy)]
pub struct Resources<'a> {
    pub provider: &'a dyn ResourceProvider,
    pub selection: ResourceSelection,
}

/// An entry of the binary's resource table.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct EmbeddedResource {
    pub name: String,
    /// What the table key holds after the name and a 0xFF byte, which no UTF-8 name has: the
    /// number of a class path entry, or nothing for the list of a name's later entries.
    pub entry: Option<String>,
    /// The key of the entry whose bytes this one shares.
    pub alias_of: Option<Vec<u8>>,
    pub bytes: Vec<u8>,
}

impl EmbeddedResource {
    fn key(&self) -> Vec<u8> {
        let mut key = self.name.as_bytes().to_vec();
        if let Some(entry) = &self.entry {
            key.push(0xFF);
            key.extend_from_slice(entry.as_bytes());
        }
        key
    }
}

/// What a compile embeds, and the lookups it could not resolve to an embedded resource.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct ResourcePlan {
    pub embedded: Vec<ResourceListing>,
    /// One message per lookup in the program's own code whose resource is not embedded.
    pub warnings: Vec<String>,
}

impl ResourcePlan {
    /// One line per embedded resource and per warning, as the compiler prints them.
    pub fn lines(&self) -> Vec<String> {
        let mut lines: Vec<String> = self
            .embedded
            .iter()
            .map(|r| {
                format!(
                    "embedded resource {} ({} bytes) from {}",
                    r.name, r.size, r.origin
                )
            })
            .collect();
        lines.extend(self.warnings.iter().cloned());
        lines
    }
}

/// What the resource lookups in reachable code ask for.
pub(crate) struct Lookups {
    /// Each resolved name, with the methods that look it up.
    names: BTreeMap<String, BTreeSet<String>>,
    /// Each constant bundle base name, with the methods that look it up.
    bundles: BTreeMap<String, Bundle>,
    /// Warnings for lookups no constant name resolves.
    warnings: BTreeSet<Warning>,
    /// Whether a lookup of every file of a name is reachable.
    every_file: bool,
}

/// The `getBundle` calls with one constant base name.
#[derive(Default)]
struct Bundle {
    callers: BTreeSet<String>,
    /// Whether the call goes to the bundle table, so the name has bundle classes.
    has_classes: bool,
}

impl Bundle {
    /// Whether `resource` is a properties file of the bundle `base`.
    fn holds(base: &str, resource: &str) -> bool {
        let path = base.replace('.', "/");
        resource
            .strip_prefix(path.as_str())
            .and_then(|rest| rest.strip_suffix(".properties"))
            .is_some_and(|suffix| suffix.is_empty() || suffix.starts_with('_'))
    }
}

/// A lookup the compiler cannot serve, by whether `--resources=all` can.
#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord)]
enum Warning {
    /// The name finds nothing however resources are selected, such as one with a `.` segment.
    Unrepairable(String),
    /// The name is unknown at compile time; embedding every resource serves it unless it names
    /// a hidden one.
    Dynamic(String),
}

const HIDDEN_NOTE: &str = "a resource with a path component starting with `.` is embedded only \
                           when a lookup names it with a constant";

/// The receiver of a lookup on `Class`.
enum Receiver {
    /// A class literal in the same method, naming this class.
    Literal(String),
    /// A primitive class literal, such as `int.class`, which finds nothing.
    Primitive,
    Unknown,
}

/// How a resolved lookup reads its name.
enum Lookup {
    /// A lookup of `Class` on this receiver.
    Class(Receiver),
    /// A lookup of `ClassLoader`: the name as written.
    Exact,
    /// A call through this interface, whose implementation the compiler cannot know.
    Interface(String),
}

/// The standard library's lookups by method name and what each returns, and whether it finds
/// every file of the name.
const LOOKUPS: [(&str, &str, bool); 7] = [
    ("getResourceAsStream", "java/io/InputStream", false),
    ("getSystemResourceAsStream", "java/io/InputStream", false),
    ("getResource", "java/net/URL", false),
    ("getSystemResource", "java/net/URL", false),
    ("getResources", "java/util/Enumeration", true),
    ("getSystemResources", "java/util/Enumeration", true),
    ("resources", "java/util/stream/Stream", true),
];

/// Whether a method of this name and descriptor is one of [`LOOKUPS`], and if so whether it
/// finds every file of a name.
fn lookup_named(name: &str, descriptor: &str) -> Option<bool> {
    let returned = descriptor
        .strip_prefix("(Ljava/lang/String;)L")?
        .strip_suffix(';')?;
    LOOKUPS
        .iter()
        .find(|(n, r, _)| *n == name && *r == returned)
        .map(|&(_, _, every_file)| every_file)
}

/// The lookup `op` calls, if it resolves to one of the standard library's, and whether it finds
/// every file of the name.
fn as_lookup(ctx: &Context, lifted: &LiftedProgram, op: Ptr<Operation>) -> Option<(Lookup, bool)> {
    if let Some(c) = Operation::get_op::<JavaInvokeInterfaceOp>(op, ctx) {
        return lookup_named(&c.name(ctx), &c.descriptor(ctx))
            .map(|every_file| (Lookup::Interface(c.owner(ctx)), every_file));
    }
    let (owner, name, descriptor) =
        if let Some(c) = Operation::get_op::<JavaInvokeVirtualOp>(op, ctx) {
            (c.owner(ctx), c.name(ctx), c.descriptor(ctx))
        } else if let Some(c) = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx) {
            (c.owner(ctx), c.name(ctx), c.descriptor(ctx))
        } else {
            let c = Operation::get_op::<JavaInvokeStaticOp>(op, ctx)?;
            (c.owner(ctx), c.name(ctx), c.descriptor(ctx))
        };
    let every_file = lookup_named(&name, &descriptor)?;
    let resolved = lifted.metadata.resolve_method(&owner, &name, &descriptor)?;
    match resolved.declarer.name.as_str() {
        "java/lang/Class" => {
            let receiver = match op.deref(ctx).get_operand(0).defining_entity() {
                DefiningEntity::Op(def) => {
                    if let Some(c) = Operation::get_op::<JavaConstClassOp>(def, ctx) {
                        Receiver::Literal(c.class_name(ctx))
                    } else if Operation::get_op::<JavaConstPrimitiveClassOp>(def, ctx).is_some() {
                        Receiver::Primitive
                    } else {
                        Receiver::Unknown
                    }
                }
                _ => Receiver::Unknown,
            };
            Some((Lookup::Class(receiver), every_file))
        }
        "java/lang/ClassLoader" => Some((Lookup::Exact, every_file)),
        _ => None,
    }
}

/// Whether a class loader of the program implements `interface`, so that a call through it may be
/// a lookup.
fn loader_implements(lifted: &LiftedProgram, interface: &str) -> bool {
    let hierarchy = &lifted.metadata;
    hierarchy.classes.iter().any(|class| {
        !class.is_interface
            && hierarchy.is_subtype(&class.name, "java/lang/ClassLoader")
            && hierarchy.is_subtype(&class.name, interface)
    })
}

/// Whether `op` looks up a resource bundle by the name in its first operand, and if so whether
/// the lifter sent it to the bundle table.
fn as_bundle_lookup(ctx: &Context, lifted: &LiftedProgram, op: Ptr<Operation>) -> Option<bool> {
    let call = Operation::get_op::<JavaInvokeStaticOp>(op, ctx)?;
    let (owner, name, descriptor) = (call.owner(ctx), call.name(ctx), call.descriptor(ctx));
    if owner == BUNDLE_TABLE {
        return base_of_table_method(&name).map(|_| true);
    }
    if name != "getBundle" || !GET_BUNDLE_DESCRIPTORS.contains(&descriptor.as_str()) {
        return None;
    }
    let resolved = lifted.metadata.resolve_method(&owner, &name, &descriptor)?;
    (resolved.declarer.name == RESOURCE_BUNDLE).then_some(false)
}

/// The local that holds `newBundle`'s base name, after the receiver.
const BASE_NAME_SLOT: u16 = 1;

/// Whether `func`, a `newBundle`, assigns its base name parameter. The entry block's stores put
/// the parameters in their locals.
fn stores_base_name(ctx: &Context, func: FuncOp) -> bool {
    func.get_region(ctx).deref(ctx).iter(ctx).skip(1).any(|bb| {
        bb.deref(ctx).iter(ctx).any(|op| {
            Operation::get_op::<JavaLocalStoreOp>(op, ctx)
                .is_some_and(|store| store.slot(ctx) == BASE_NAME_SLOT)
        })
    })
}

/// The base name operand of a `newBundle` call, virtual or through `super`.
fn new_bundle_base(ctx: &Context, op: Ptr<Operation>) -> Option<Value> {
    let (name, descriptor) = if let Some(call) = Operation::get_op::<JavaInvokeVirtualOp>(op, ctx) {
        (call.name(ctx), call.descriptor(ctx))
    } else {
        let call = Operation::get_op::<JavaInvokeSpecialOp>(op, ctx)?;
        (call.name(ctx), call.descriptor(ctx))
    };
    (name == NEW_BUNDLE && descriptor == NEW_BUNDLE_DESCRIPTOR)
        .then(|| op.deref(ctx).get_operand(1))
}

/// Whether every `/`-separated segment of `name` is a plain file name.
fn plain_segments(name: &str) -> bool {
    name.split('/')
        .all(|segment| !matches!(segment, "" | "." | ".."))
}

/// The resource a constant name resolves to, or why it resolves to none.
fn resolve(lookup: &Lookup, text: &str) -> Result<Option<String>, Warning> {
    let name = match lookup {
        Lookup::Interface(_) => unreachable!("interface lookups are warned about before resolving"),
        Lookup::Exact => {
            if text.starts_with('/') {
                // A loader lookup with a leading `/` finds nothing, on the JVM as here.
                return Ok(None);
            }
            text.to_owned()
        }
        Lookup::Class(receiver) => {
            let element = match receiver {
                Receiver::Primitive => return Ok(None),
                Receiver::Literal(literal) => Some(element_class(literal)),
                Receiver::Unknown => None,
            };
            if let Some(element) = element
                && element.is_none_or(|c| c.starts_with("java/"))
            {
                // A bootstrap class sees no class path resource.
                return Ok(None);
            }
            match (text.strip_prefix('/'), element.flatten()) {
                (Some(absolute), _) => absolute.to_owned(),
                (None, Some(class)) => match class.rsplit_once('/') {
                    Some((package, _)) => format!("{package}/{text}"),
                    None => text.to_owned(),
                },
                (None, None) => {
                    return Err(Warning::Dynamic(format!(
                        "looks up the relative resource name \"{text}\" on a Class that is not a \
                         class literal, so its package is unknown and nothing is embedded; use an \
                         absolute name or a class literal"
                    )));
                }
            }
        }
    };
    if plain_segments(&name) {
        Ok(Some(name))
    } else {
        Err(Warning::Unrepairable(format!(
            "looks up \"{text}\", which has a `.`, `..` or empty segment, so the compiled program \
             finds nothing; the JVM may find a file or folder by such a name"
        )))
    }
}

/// The resource lookups in `lifted`'s functions. Run it after pruning and before optimization,
/// while each constant still sits next to the call it feeds.
pub(crate) fn lookups(ctx: &Context, lifted: &LiftedProgram) -> Lookups {
    let mut lookups = Lookups {
        names: BTreeMap::new(),
        bundles: BTreeMap::new(),
        warnings: BTreeSet::new(),
        every_file: false,
    };
    // The methods that call `getBundle` with a base name built at run time.
    let mut built_names = Vec::new();
    // Whether a call of `newBundle` gives the program every bundle class it has.
    let mut direct = false;
    let top_ops: Vec<_> = lifted
        .module
        .get_body(ctx, 0)
        .deref(ctx)
        .iter(ctx)
        .collect();
    for op in top_ops {
        let Some(func) = Operation::get_op::<FuncOp>(op, ctx) else {
            continue;
        };
        let symbol = func.get_symbol_name(ctx).to_string();
        let method = lifted
            .func_methods
            .get(&symbol)
            .expect("every lifted function has a method");
        let written = shown(&method.class, &method.name, &method.descriptor);
        let caller = written.member(written.owner, "");
        // The library's classes have the program's origin, and `ClassLoader` passes names on.
        let from_program = !method.class.starts_with("java/")
            && lifted
                .metadata
                .get(&method.class)
                .is_some_and(|c| c.origin == ClassOrigin::User);
        let passes_name_on = method.name == NEW_BUNDLE && !stores_base_name(ctx, func);
        for bb in func.get_region(ctx).deref(ctx).iter(ctx) {
            for inner in bb.deref(ctx).iter(ctx) {
                if let Some(has_classes) = as_bundle_lookup(ctx, lifted, inner) {
                    let base = match inner.deref(ctx).get_operand(0).defining_entity() {
                        DefiningEntity::Op(def) => Operation::get_op::<JavaConstStringOp>(def, ctx)
                            .and_then(|c| String::from_utf16(&c.units(ctx)).ok()),
                        _ => None,
                    };
                    match base {
                        Some(base) => {
                            let bundle = lookups.bundles.entry(base).or_default();
                            bundle.callers.insert(caller.clone());
                            bundle.has_classes |= has_classes;
                        }
                        None if from_program => built_names.push(caller.clone()),
                        None => {}
                    }
                    continue;
                }
                if let Some(name) = new_bundle_base(ctx, inner) {
                    // `getBundle` in the library calls it too.
                    let from_program = from_program && !method.class.starts_with(RESOURCE_BUNDLE);
                    direct |= from_program;
                    match name.defining_entity() {
                        DefiningEntity::Op(def)
                            if let Some(base) =
                                Operation::get_op::<JavaConstStringOp>(def, ctx)
                                    .and_then(|c| String::from_utf16(&c.units(ctx)).ok()) =>
                        {
                            let bundle = lookups.bundles.entry(base).or_default();
                            bundle.callers.insert(caller.clone());
                            // A class of the name needs no constant, so none is reported missing.
                            bundle.has_classes = true;
                        }
                        // An override that hands on the name it was given adds no name.
                        DefiningEntity::Op(def)
                            if passes_name_on
                                && Operation::get_op::<JavaLocalLoadOp>(def, ctx)
                                    .is_some_and(|load| load.slot(ctx) == BASE_NAME_SLOT) => {}
                        _ if from_program => {
                            lookups.warnings.insert(Warning::Dynamic(format!(
                                "{caller} calls ResourceBundle.Control.newBundle with a base \
                                 name built at run time; properties bundles for that call are \
                                 found only among the embedded resources. Pass --resources=all \
                                 to embed every resource ({HIDDEN_NOTE})"
                            )));
                        }
                        _ => {}
                    }
                    continue;
                }
                let Some((lookup, every_file)) = as_lookup(ctx, lifted, inner) else {
                    continue;
                };
                if let Lookup::Interface(interface) = &lookup
                    && !loader_implements(lifted, interface)
                {
                    continue;
                }
                lookups.every_file |= every_file;
                if let Lookup::Interface(interface) = &lookup {
                    if from_program {
                        lookups.warnings.insert(Warning::Dynamic(format!(
                            "{caller} looks up a resource through the interface {interface}, so \
                             the compiler cannot tell which method runs and embeds nothing for \
                             it. Call it on a ClassLoader or Class, or pass --resources=all to \
                             embed every resource ({HIDDEN_NOTE})"
                        )));
                    }
                    continue;
                }
                let operands = inner.deref(ctx).get_num_operands();
                let name = inner.deref(ctx).get_operand(operands - 1);
                let constant = match name.defining_entity() {
                    DefiningEntity::Op(def) => Operation::get_op::<JavaConstStringOp>(def, ctx)
                        .and_then(|c| String::from_utf16(&c.units(ctx)).ok()),
                    _ => None,
                };
                let warning = match constant.map(|text| resolve(&lookup, &text)) {
                    Some(Ok(Some(resolved))) => {
                        lookups
                            .names
                            .entry(resolved)
                            .or_default()
                            .insert(caller.clone());
                        continue;
                    }
                    Some(Ok(None)) => continue,
                    Some(Err(Warning::Unrepairable(reason))) => {
                        Warning::Unrepairable(format!("{caller} {reason}"))
                    }
                    Some(Err(Warning::Dynamic(reason))) => {
                        Warning::Dynamic(format!("{caller} {reason}"))
                    }
                    None => Warning::Dynamic(format!(
                        "{caller} looks up a resource by a name built at run time; it finds only \
                         resources embedded for another reason. Pass --resources=all to embed \
                         every resource ({HIDDEN_NOTE})"
                    )),
                };
                if from_program {
                    lookups.warnings.insert(warning);
                }
            }
        }
    }
    let classes = if direct {
        ""
    } else {
        ", and never as bundle classes"
    };
    for caller in built_names {
        lookups.warnings.insert(Warning::Dynamic(format!(
            "{caller} calls ResourceBundle.getBundle with a base name built at run time; bundles \
             for that call are found only among the embedded resources, as properties \
             files{classes}. Pass --resources=all to embed every resource ({HIDDEN_NOTE})"
        )));
    }
    lookups
}

impl Lookups {
    /// Whether `resource` is a properties file of a bundle a lookup names.
    fn bundle_file(&self, resource: &str) -> bool {
        resource.ends_with(".properties")
            && self
                .bundles
                .keys()
                .any(|base| Bundle::holds(base, resource))
    }
}

/// Picks the resources `resources` selects, sorted by name as the runtime's lookup requires,
/// without reading them.
pub(crate) fn plan(resources: Resources<'_>, lookups: &Lookups) -> ResourcePlan {
    let mut listing = resources.provider.listing();
    let listed: BTreeSet<String> = listing.iter().map(|r| r.name.clone()).collect();
    let mut warnings: Vec<String> = Vec::new();
    match resources.selection {
        ResourceSelection::Referenced => {
            listing.retain(|r| lookups.names.contains_key(&r.name) || lookups.bundle_file(&r.name));
            warnings.extend(lookups.warnings.iter().map(|w| match w {
                Warning::Unrepairable(text) | Warning::Dynamic(text) => text.clone(),
            }));
        }
        ResourceSelection::All => {
            let before = listing.len();
            listing.retain(|r| {
                !r.hidden || lookups.names.contains_key(&r.name) || lookups.bundle_file(&r.name)
            });
            // A dynamic lookup may want one of the hidden resources left out.
            let skipped_hidden = listing.len() < before;
            warnings.extend(lookups.warnings.iter().filter_map(|w| match w {
                Warning::Unrepairable(text) => Some(text.clone()),
                Warning::Dynamic(text) => skipped_hidden.then(|| text.clone()),
            }));
        }
    }
    // What a constant lookup or a bundle names is asked for. With every resource embedded so
    // is what is embedded, except the archives' own files.
    let mut asked: BTreeSet<&str> = lookups.names.keys().map(String::as_str).collect();
    asked.extend(
        listing
            .iter()
            .map(|r| r.name.as_str())
            .filter(|name| lookups.bundle_file(name) || !name.starts_with("META-INF/")),
    );
    let mut noted = BTreeSet::new();
    for name in asked {
        let notes = resources.provider.resource_notes(name);
        if !notes.is_empty() {
            noted.insert(name.to_owned());
            warnings.extend(notes);
        }
    }
    for (name, callers) in &lookups.names {
        if !listed.contains(name) && !noted.contains(name) {
            for caller in callers {
                warnings.push(format!(
                    "{caller} looks up resource \"{name}\", which is not on the class path"
                ));
            }
        }
    }
    for (base, bundle) in &lookups.bundles {
        if !bundle.has_classes && !listed.iter().any(|name| Bundle::holds(base, name)) {
            for caller in &bundle.callers {
                warnings.push(format!(
                    "{caller} looks up resource bundle \"{base}\", which has no properties \
                     file or bundle class on the class path"
                ));
            }
        }
    }
    if lookups.every_file {
        let all = resources.selection == ResourceSelection::All;
        let copies: Vec<ResourceListing> = listing
            .iter()
            .flat_map(|first| resources.provider.later_copies(&first.name))
            // With every resource embedded, a hidden copy still needs a lookup to name it.
            .filter(|copy| {
                !all || !copy.hidden
                    || lookups.names.contains_key(&copy.name)
                    || lookups.bundle_file(&copy.name)
            })
            .collect();
        listing.extend(copies);
    }
    listing.sort_by(|a, b| (&a.name, a.entry).cmp(&(&b.name, b.entry)));
    ResourcePlan {
        embedded: listing,
        warnings,
    }
}

/// Reads the resources `plan` embeds, as the entries of the binary's table. A file listed under
/// two names, as a multi-release jar's versioned entry is, is stored once.
pub(crate) fn read(
    resources: Resources<'_>,
    plan: &ResourcePlan,
) -> Result<Vec<EmbeddedResource>, CompilerError> {
    // An address that names an entry is relative to every file of that entry, the first files
    // of their names included.
    let numbered: BTreeSet<u32> = plan
        .embedded
        .iter()
        .filter(|r| r.later)
        .map(|r| r.entry)
        .collect();
    let mut table = Vec::new();
    // Where the table takes the bytes of each listing that is read, and the key they are under.
    let (mut firsts, mut copies) = (Vec::new(), Vec::new());
    let mut stored: BTreeMap<&str, Vec<u8>> = BTreeMap::new();
    for listing in &plan.embedded {
        let resource = EmbeddedResource {
            name: listing.name.clone(),
            entry: listing.later.then(|| listing.entry.to_string()),
            alias_of: stored.get(listing.origin.as_str()).cloned(),
            bytes: Vec::new(),
        };
        let key = resource.alias_of.clone().unwrap_or_else(|| resource.key());
        if resource.alias_of.is_none() {
            stored.insert(&listing.origin, key.clone());
            let read = if listing.later {
                &mut copies
            } else {
                &mut firsts
            };
            read.push((table.len(), listing));
        }
        table.push(resource);
        if !listing.later && numbered.contains(&listing.entry) {
            table.push(EmbeddedResource {
                name: listing.name.clone(),
                entry: Some(listing.entry.to_string()),
                alias_of: Some(key),
                bytes: Vec::new(),
            });
        }
    }
    let names: Vec<String> = firsts.iter().map(|(_, r)| r.name.clone()).collect();
    for ((at, _), bytes) in firsts
        .iter()
        .zip(resources.provider.read_resources(&names)?)
    {
        table[*at].bytes = bytes;
    }
    if !copies.is_empty() {
        let listings: Vec<&ResourceListing> = copies.iter().map(|&(_, r)| r).collect();
        let bytes = resources.provider.read_later_copies(&listings)?;
        for ((at, _), bytes) in copies.iter().zip(bytes) {
            table[*at].bytes = bytes;
        }
    }
    let mut later: BTreeMap<&str, Vec<u8>> = BTreeMap::new();
    for listing in plan.embedded.iter().filter(|r| r.later) {
        later
            .entry(&listing.name)
            .or_default()
            .extend_from_slice(&listing.entry.to_le_bytes());
    }
    table.extend(later.into_iter().map(|(name, entries)| EmbeddedResource {
        name: name.to_owned(),
        entry: Some(String::new()),
        alias_of: None,
        bytes: entries,
    }));
    Ok(table)
}
/// The table blob the runtime reads; see `brolga_rt::resources`.
pub(crate) fn table_blob(resources: &[EmbeddedResource]) -> Vec<u8> {
    let mut sorted: Vec<(Vec<u8>, &EmbeddedResource)> =
        resources.iter().map(|r| (r.key(), r)).collect();
    sorted.sort_by(|a, b| a.0.cmp(&b.0));
    let header = 8 + 32 * resources.len();
    let mut blob = Vec::new();
    blob.extend_from_slice(&(resources.len() as u64).to_le_bytes());
    let mut body = Vec::new();
    // Where each stored file's key and bytes are.
    let mut placed: BTreeMap<&[u8], [usize; 4]> = BTreeMap::new();
    for (key, resource) in sorted.iter().filter(|(_, r)| r.alias_of.is_none()) {
        let name_offset = header + body.len();
        body.extend_from_slice(key);
        let data_offset = header + body.len();
        body.extend_from_slice(&resource.bytes);
        placed.insert(
            key,
            [name_offset, key.len(), data_offset, resource.bytes.len()],
        );
    }
    for (key, resource) in &sorted {
        let words = match &resource.alias_of {
            None => placed[key.as_slice()],
            Some(target) => {
                let [_, _, data_offset, data_len] = *placed
                    .get(target.as_slice())
                    .expect("a shared file is stored in the table");
                let name_offset = header + body.len();
                body.extend_from_slice(key);
                [name_offset, key.len(), data_offset, data_len]
            }
        };
        for word in words {
            blob.extend_from_slice(&(word as u64).to_le_bytes());
        }
    }
    let size = header + body.len();
    blob.extend_from_slice(&body);
    assert_eq!(blob.len(), size);
    blob
}

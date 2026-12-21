//! Generates a Java program from a seed.
//!
//! Every program is valid and terminates by construction:
//! - loops count a fresh counter up to a constant of at most 8, and the body never assigns it;
//! - every method has a level, and a body calls only methods of lower levels. Overrides share
//!   their slot's level, and `super` calls go up a finite chain;
//! - a recursive method takes a depth that every call lowers, starting from a constant of at
//!   most 5;
//! - lambda, anonymous-class and `toString` bodies call no generated method;
//! - static initializers may call anything, because each runs at most once (JLS 12.4.2);
//! - a cost estimate multiplies loop bounds and callee costs, and stops adding work past a budget;
//! - strings are cut to 64 characters on every assignment and return, so no loop doubles one.
//!
//! Output depends only on what the JLS and the API pin: no identity hashes, no default
//! `Object.toString`, no hash-ordered collections, no time, no threads, no reflection, no
//! exception messages, no transcendental `Math` functions.

use std::collections::BTreeMap;

use crate::parts;
use crate::rng::Rng;
use crate::tree::{Kind, NodeId, Part, Tree};

mod collections;
mod generics;

use collections::Coll;

/// Bumped whenever a seed's program text changes.
pub const GENERATOR_VERSION: u32 = 12;

/// How large a program is.
#[derive(Clone, Debug)]
pub struct Size {
    pub classes: usize,
    pub ifaces: usize,
    pub enums: usize,
    pub records: usize,
    pub exceptions: usize,
    pub static_methods: usize,
    pub slots: usize,
    pub main_stmts: usize,
    pub body_stmts: usize,
    pub expr_depth: u32,
    pub stmt_depth: u32,
    pub method_budget: u64,
    pub main_budget: u64,
    /// Weight of collection types and statements. Each collection pulls in library code, so the
    /// fixed-seed test keeps it low to keep its compile time flat.
    pub collections: u32,
}

impl Size {
    /// For the fixed-seed test, whose programs compile in a debug build.
    pub fn small() -> Self {
        Size {
            classes: 4,
            ifaces: 1,
            enums: 1,
            records: 1,
            exceptions: 1,
            static_methods: 4,
            slots: 3,
            main_stmts: 8,
            body_stmts: 3,
            expr_depth: 3,
            stmt_depth: 2,
            method_budget: 400,
            main_budget: 20_000,
            collections: 2,
        }
    }

    /// For long runs.
    pub fn full() -> Self {
        Size {
            classes: 7,
            ifaces: 2,
            enums: 2,
            records: 2,
            exceptions: 2,
            static_methods: 8,
            slots: 6,
            main_stmts: 14,
            body_stmts: 5,
            expr_depth: 4,
            stmt_depth: 3,
            method_budget: 2_000,
            main_budget: 100_000,
            collections: 3,
        }
    }
}

/// A generated program and the constructs it contains.
pub struct Program {
    pub tree: Tree,
    pub tags: BTreeMap<&'static str, u32>,
    /// The `Main.p` marker that ends each method body.
    pub body_ends: Vec<u32>,
    /// Classes and enums, the types whose initializer can fail.
    pub init_types: usize,
}

impl Program {
    pub fn source(&self) -> String {
        self.tree.print()
    }

    /// How much of the program a run reached, read from the JVM's standard output.
    pub fn coverage(&self, jvm_stdout: &str) -> Coverage {
        let printed: std::collections::HashSet<u32> = jvm_stdout
            .lines()
            .filter_map(|l| l.strip_prefix('p')?.split(' ').next()?.parse().ok())
            .collect();
        Coverage {
            bodies: self.body_ends.len(),
            bodies_ended: self
                .body_ends
                .iter()
                .filter(|m| printed.contains(m))
                .count(),
            init_types: self.init_types,
            init_failures: jvm_stdout
                .lines()
                .filter(|l| *l == "caught java.lang.ExceptionInInitializerError")
                .count(),
        }
    }
}

/// Reach of one or more runs. A failed initializer prints one `ExceptionInInitializerError`, so
/// `init_failures` counts failed classes; an initializer that fails because another one did
/// rethrows the same error and is not counted.
#[derive(Clone, Copy, Debug, Default)]
pub struct Coverage {
    pub bodies: usize,
    pub bodies_ended: usize,
    pub init_types: usize,
    pub init_failures: usize,
}

impl Coverage {
    pub fn add(&mut self, o: Coverage) {
        self.bodies += o.bodies;
        self.bodies_ended += o.bodies_ended;
        self.init_types += o.init_types;
        self.init_failures += o.init_failures;
    }

    /// Percent of method bodies that ran to their end.
    pub fn bodies_ended_pct(&self) -> f64 {
        100.0 * self.bodies_ended as f64 / self.bodies as f64
    }

    /// Percent of classes and enums whose initializer did not fail.
    pub fn init_survived_pct(&self) -> f64 {
        100.0 * (self.init_types - self.init_failures) as f64 / self.init_types as f64
    }
}

/// The program for `seed`. With `package`, it is declared in that package.
pub fn generate(seed: u64, size: &Size, package: Option<&str>) -> Program {
    let mut g = Gen::new(seed, size.clone());
    g.skeleton();
    let tree_root = g.bodies(package);
    g.t.root = Some(tree_root);
    g.tag_init_cycles();
    Program {
        init_types: g.classes.len() + g.enums.len(),
        tree: g.t,
        tags: g.tags,
        body_ends: g.body_ends,
    }
}

#[derive(Clone, PartialEq, Eq, Debug)]
enum Ty {
    Bool,
    Byte,
    Short,
    Char,
    Int,
    Long,
    Float,
    Double,
    Str,
    Sb,
    Obj,
    Class(usize),
    Iface(usize),
    Enum(usize),
    Record(usize),
    Arr(Box<Ty>),
    IntOp,
    Coll(Box<Coll>),
}

impl Ty {
    fn is_numeric(&self) -> bool {
        matches!(
            self,
            Ty::Byte | Ty::Short | Ty::Char | Ty::Int | Ty::Long | Ty::Float | Ty::Double
        )
    }

    fn is_integral(&self) -> bool {
        matches!(self, Ty::Byte | Ty::Short | Ty::Char | Ty::Int | Ty::Long)
    }

    /// A reference, whose field is null until something assigns it.
    fn is_ref(&self) -> bool {
        !self.is_numeric() && *self != Ty::Bool
    }

    /// True if `Main.mix` can take a value of this type without printing an identity.
    fn mixable(&self) -> bool {
        match self {
            Ty::Coll(c) => c.mixable(),
            _ => !matches!(self, Ty::Arr(_) | Ty::IntOp | Ty::Iface(_)),
        }
    }
}

#[derive(Clone)]
struct Field {
    name: String,
    ty: Ty,
}

struct ClassDef {
    name: String,
    parent: Option<usize>,
    ifaces: Vec<usize>,
    is_abstract: bool,
    nested: bool,
    statics: Vec<Field>,
    insts: Vec<Field>,
    ctor_level: u32,
    ctor_cost: u64,
    depth: u32,
    members: Vec<NodeId>,
    init_refs: Vec<usize>,
}

struct IfaceDef {
    name: String,
    consts: Vec<Field>,
    members: Vec<NodeId>,
}

struct EnumDef {
    name: String,
    consts: Vec<&'static str>,
    statics: Vec<Field>,
}

struct RecordDef {
    name: String,
    comps: Vec<Field>,
}

struct Method {
    owner: Option<usize>,
    name: String,
    params: Vec<Ty>,
    ret: Option<Ty>,
    level: u32,
    cost: u64,
    recursive: bool,
    /// The last parameter is an array declared `T...`.
    varargs: bool,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Root {
    Class(usize),
    Iface(usize),
}

struct Slot {
    name: String,
    params: Vec<Ty>,
    ret: Option<Ty>,
    level: u32,
    cost: u64,
    root: Root,
    has_default: bool,
    abstract_in_root: bool,
    impls: Vec<usize>,
    /// `(implementing class, instance field)` for implementations that write a field first.
    writes: Vec<(usize, String)>,
}

#[derive(Clone)]
struct Local {
    name: String,
    ty: Ty,
    mutable: bool,
    /// An `Integer` pattern binding, read as `int` through `intValue()`.
    boxed: bool,
}

impl Local {
    /// A `for` counter is not effectively final, so lambdas cannot capture it.
    fn capturable(&self) -> bool {
        !self.mutable && !self.name.starts_with('i')
    }

    fn read(&self) -> String {
        if self.boxed {
            format!("{}.intValue()", self.name)
        } else {
            self.name.clone()
        }
    }
}

/// Where a body is generated.
#[derive(Clone)]
struct Env {
    /// Methods of a lower level may be called.
    level: u32,
    /// The type of `this`, in an instance context.
    this_ty: Option<Ty>,
    locals: Vec<Local>,
    ret: Option<Ty>,
    loops: u32,
    /// Labeled statements around the current one, outermost first.
    labels: Vec<Label>,
    /// How many times the current statement runs per call of the body.
    mult: u64,
    cost: u64,
    budget: u64,
    /// Lambda, anonymous-class and `toString` bodies call no generated method.
    leaf: bool,
    /// The recursive method being generated and how many self-calls it may still make.
    rec: Option<(usize, u32)>,
    /// The slot whose override is being generated, when the parent has an implementation.
    super_slot: Option<usize>,
    /// Statement nesting depth.
    depth: u32,
    /// Inside a static initializer of this class, if any.
    clinit_of: Option<usize>,
    /// Inside the body of a `try`.
    in_try: bool,
    in_if: bool,
    /// In a static initializer or field initializer, where `return` is not allowed.
    initializer: bool,
    /// A field initializer may not read its owner's statics: javac rejects self and forward
    /// references, qualified ones included for enums.
    no_statics_of: Option<String>,
}

impl Env {
    fn new(level: u32, budget: u64) -> Self {
        Env {
            level,
            this_ty: None,
            locals: Vec::new(),
            ret: None,
            loops: 0,
            labels: Vec::new(),
            mult: 1,
            cost: 0,
            budget,
            leaf: false,
            rec: None,
            super_slot: None,
            depth: 0,
            clinit_of: None,
            in_try: false,
            in_if: false,
            initializer: false,
            no_statics_of: None,
        }
    }

    fn leaf(&self) -> Env {
        let mut e = Env::new(0, 0);
        e.leaf = true;
        e.locals = self
            .locals
            .iter()
            .filter(|l| l.capturable())
            .cloned()
            .collect();
        e.initializer = self.initializer;
        e.no_statics_of = self.no_statics_of.clone();
        e
    }

    fn charge(&mut self, units: u64) {
        self.cost = self.cost.saturating_add(self.mult.saturating_mul(units));
    }

    fn can_afford(&self, units: u64) -> bool {
        self.cost.saturating_add(self.mult.saturating_mul(units)) <= self.budget
    }
}

/// A label in scope: `continue` may name it only when it labels a loop.
#[derive(Clone)]
struct Label {
    name: String,
    is_loop: bool,
    /// Loops open just inside the label, so a jump from deeper also leaves a loop.
    loops: u32,
}

/// Flags set while a statement's parts are generated, for coverage tags.
#[derive(Default, Clone, Copy)]
struct Seen {
    alloc: bool,
    call: bool,
    arith: bool,
}

const INT_LITS: &[&str] = &[
    "0",
    "1",
    "(-1)",
    "2",
    "3",
    "7",
    "31",
    "100",
    "255",
    "(-128)",
    "65535",
    "1073741824",
    "Integer.MAX_VALUE",
    "Integer.MIN_VALUE",
    "(-2147483647)",
];
const LONG_LITS: &[&str] = &[
    "0L",
    "1L",
    "(-1L)",
    "Long.MAX_VALUE",
    "Long.MIN_VALUE",
    "4294967296L",
    "2147483648L",
    "(-9007199254740993L)",
    "1099511627776L",
];
const DOUBLE_LITS: &[&str] = &[
    "0.0",
    "(-0.0)",
    "1.0",
    "0.5",
    "(-1.5)",
    "0.1",
    "1e308",
    "Double.MAX_VALUE",
    "Double.MIN_VALUE",
    "Double.NaN",
    "Double.POSITIVE_INFINITY",
    "Double.NEGATIVE_INFINITY",
    "3.0E10",
    "2.5e-5",
    "9.007199254740993E15",
];
const FLOAT_LITS: &[&str] = &[
    "0.0f",
    "(-0.0f)",
    "1.5f",
    "0.1f",
    "Float.NaN",
    "Float.MAX_VALUE",
    "Float.MIN_VALUE",
    "16777217.0f",
    "Float.POSITIVE_INFINITY",
];
const CHAR_LITS: &[&str] = &[
    "'a'",
    "'z'",
    "'A'",
    "'0'",
    "' '",
    "'\\u0000'",
    "'\\uffff'",
    "'\\u00e9'",
    "'B'",
];
const STR_LITS: &[&str] = &[
    "\"\"",
    "\"a\"",
    "\"abc\"",
    "\"Hello, World\"",
    "\"  pad \"",
    "\"\\u00e9t\\u00e9\"",
    "\"123\"",
    "\"-7\"",
    "\"A\"",
    "\"B\"",
    "\"null\"",
];
const ENUM_NAMES: &[&str] = &["A", "B", "C", "D"];

/// Exceptions a `catch` may name, most specific first, so that a subsequence never names a class
/// after one of its superclasses. `None` stands for the generated exceptions.
const CATCHABLE: &[Option<&str>] = &[
    Some("ArithmeticException"),
    Some("ArrayIndexOutOfBoundsException"),
    Some("StringIndexOutOfBoundsException"),
    Some("IndexOutOfBoundsException"),
    Some("NegativeArraySizeException"),
    Some("NullPointerException"),
    Some("ClassCastException"),
    Some("ArrayStoreException"),
    Some("IllegalArgumentException"),
    None,
    Some("ExceptionInInitializerError"),
    Some("NoClassDefFoundError"),
    Some("RuntimeException"),
    Some("Error"),
    Some("Throwable"),
];

/// Pairs that may share a multi-catch, because neither is a subclass of the other.
const MULTI_CATCH: &[(&str, &str)] = &[
    ("ArithmeticException", "ArrayIndexOutOfBoundsException"),
    ("NullPointerException", "ClassCastException"),
    ("ExceptionInInitializerError", "NoClassDefFoundError"),
    ("NegativeArraySizeException", "ArrayStoreException"),
    ("IndexOutOfBoundsException", "IllegalArgumentException"),
];

struct Gen {
    rng: Rng,
    size: Size,
    t: Tree,
    tags: BTreeMap<&'static str, u32>,
    classes: Vec<ClassDef>,
    ifaces: Vec<IfaceDef>,
    enums: Vec<EnumDef>,
    records: Vec<RecordDef>,
    exceptions: Vec<String>,
    methods: Vec<Method>,
    slots: Vec<Slot>,
    holders: Vec<Field>,
    main_members: Vec<NodeId>,
    next_level: u32,
    /// Whether the initializer being generated leaves its statements unguarded.
    fragile: bool,
    body_ends: Vec<u32>,
    next_name: u32,
    next_print: u32,
    seen: Seen,
    /// Bounded generic methods the statements call, by the class that bounds them.
    bounded: BTreeMap<usize, String>,
    /// Classes implementing `Main.Src` for a class, by that class.
    bridges: BTreeMap<usize, String>,
}

impl Gen {
    fn new(seed: u64, size: Size) -> Self {
        Gen {
            rng: Rng::new(seed),
            size,
            t: Tree::default(),
            tags: BTreeMap::new(),
            classes: Vec::new(),
            ifaces: Vec::new(),
            enums: Vec::new(),
            records: Vec::new(),
            exceptions: Vec::new(),
            methods: Vec::new(),
            slots: Vec::new(),
            holders: Vec::new(),
            main_members: Vec::new(),
            next_level: 1,
            fragile: false,
            body_ends: Vec::new(),
            next_name: 0,
            next_print: 0,
            seen: Seen::default(),
            bounded: BTreeMap::new(),
            bridges: BTreeMap::new(),
        }
    }

    fn tag(&mut self, name: &'static str) {
        *self.tags.entry(name).or_insert(0) += 1;
    }

    fn fresh(&mut self, prefix: &str) -> String {
        self.next_name += 1;
        format!("{prefix}{}", self.next_name)
    }

    fn level(&mut self) -> u32 {
        self.next_level += 1;
        self.next_level
    }

    // ---- types ----

    fn jname(&self, ty: &Ty) -> String {
        match ty {
            Ty::Bool => "boolean".into(),
            Ty::Byte => "byte".into(),
            Ty::Short => "short".into(),
            Ty::Char => "char".into(),
            Ty::Int => "int".into(),
            Ty::Long => "long".into(),
            Ty::Float => "float".into(),
            Ty::Double => "double".into(),
            Ty::Str => "String".into(),
            Ty::Sb => "StringBuilder".into(),
            Ty::Obj => "Object".into(),
            Ty::Class(k) => self.cname(*k),
            Ty::Iface(i) => self.ifaces[*i].name.clone(),
            Ty::Enum(e) => self.enums[*e].name.clone(),
            Ty::Record(r) => self.records[*r].name.clone(),
            Ty::Arr(el) => format!("{}[]", self.jname(el)),
            Ty::IntOp => "IntUnaryOperator".into(),
            Ty::Coll(c) => self.coll_jname(c),
        }
    }

    /// A literal of `ty`, used by the shrinker to replace an expression.
    fn lit(&self, ty: &Ty) -> String {
        match ty {
            Ty::Bool => "false".into(),
            Ty::Byte => "(byte) 0".into(),
            Ty::Short => "(short) 0".into(),
            Ty::Char => "'a'".into(),
            Ty::Int => "0".into(),
            Ty::Long => "0L".into(),
            Ty::Float => "0.0f".into(),
            Ty::Double => "0.0".into(),
            Ty::Str => "\"\"".into(),
            _ => format!("(({}) null)", self.jname(ty)),
        }
    }

    /// A type for a field, local or parameter.
    fn value_ty(&mut self, allow_arrays: bool) -> Ty {
        let w = [
            4,
            2,
            2,
            2,
            12,
            6,
            2,
            5,
            6,
            2,
            4,
            if self.classes.is_empty() { 0 } else { 6 },
            if self.ifaces.is_empty() { 0 } else { 2 },
            if self.enums.is_empty() { 0 } else { 2 },
            if self.records.is_empty() { 0 } else { 2 },
            if allow_arrays { 4 } else { 0 },
            2,
            if allow_arrays {
                self.size.collections
            } else {
                0
            },
        ];
        match self.rng.weighted(&w) {
            0 => Ty::Bool,
            1 => Ty::Byte,
            2 => Ty::Short,
            3 => Ty::Char,
            4 => Ty::Int,
            5 => Ty::Long,
            6 => Ty::Float,
            7 => Ty::Double,
            8 => Ty::Str,
            9 => Ty::Sb,
            10 => Ty::Obj,
            11 => Ty::Class(self.rng.below(self.classes.len())),
            12 => Ty::Iface(self.rng.below(self.ifaces.len())),
            13 => Ty::Enum(self.rng.below(self.enums.len())),
            14 => Ty::Record(self.rng.below(self.records.len())),
            15 => {
                let el = self.value_ty(false);
                if matches!(el, Ty::IntOp | Ty::Sb) {
                    Ty::Arr(Box::new(Ty::Int))
                } else {
                    Ty::Arr(Box::new(el))
                }
            }
            16 => Ty::IntOp,
            _ => self.coll_ty(),
        }
    }

    fn ret_ty(&mut self) -> Option<Ty> {
        match self.rng.weighted(&[5, 2, 2, 2, 2, 2, 1, 2]) {
            0 => Some(Ty::Int),
            1 => Some(Ty::Long),
            2 => Some(Ty::Str),
            3 => Some(Ty::Bool),
            4 => Some(Ty::Double),
            5 => None,
            6 => Some(Ty::Obj),
            _ => {
                if self.classes.is_empty() {
                    Some(Ty::Int)
                } else {
                    Some(Ty::Class(self.rng.below(self.classes.len())))
                }
            }
        }
    }

    /// How code anywhere in the file names class `k`.
    fn cname(&self, k: usize) -> String {
        if self.classes[k].nested {
            format!("Main.{}", self.classes[k].name)
        } else {
            self.classes[k].name.clone()
        }
    }

    fn is_ancestor_or_self(&self, anc: usize, mut k: usize) -> bool {
        loop {
            if k == anc {
                return true;
            }
            match self.classes[k].parent {
                Some(p) => k = p,
                None => return false,
            }
        }
    }

    fn implements(&self, k: usize, i: usize) -> bool {
        let mut c = Some(k);
        while let Some(x) = c {
            if self.classes[x].ifaces.contains(&i) {
                return true;
            }
            c = self.classes[x].parent;
        }
        false
    }

    /// Concrete classes whose instances have type `ty`.
    fn concrete_of(&self, ty: &Ty) -> Vec<usize> {
        (0..self.classes.len())
            .filter(|&j| !self.classes[j].is_abstract)
            .filter(|&j| match ty {
                Ty::Class(k) => self.is_ancestor_or_self(*k, j),
                Ty::Iface(i) => self.implements(j, *i),
                _ => false,
            })
            .collect()
    }

    /// Instance fields of class `k`, inherited ones included.
    fn inst_fields(&self, k: usize) -> Vec<Field> {
        let mut out = Vec::new();
        let mut c = Some(k);
        while let Some(x) = c {
            out.extend(self.classes[x].insts.iter().cloned());
            c = self.classes[x].parent;
        }
        out
    }

    /// True if a receiver of type `ty` has slot `s`.
    fn has_slot(&self, ty: &Ty, s: usize) -> bool {
        match (ty, self.slots[s].root) {
            (Ty::Class(k), Root::Class(r)) => self.is_ancestor_or_self(r, *k),
            (Ty::Class(k), Root::Iface(i)) => self.implements(*k, i),
            (Ty::Iface(i), Root::Iface(r)) => *i == r,
            _ => false,
        }
    }

    // ---- skeleton ----

    fn skeleton(&mut self) {
        for i in 0..self.size.exceptions {
            self.exceptions.push(format!("Main.X{i}"));
        }
        for i in 0..self.size.ifaces {
            self.ifaces.push(IfaceDef {
                name: format!("I{i}"),
                consts: Vec::new(),
                members: Vec::new(),
            });
        }
        let n_enums = self.size.enums;
        for e in 0..n_enums {
            let n = self.rng.range(2, 4) as usize;
            self.enums.push(EnumDef {
                name: format!("E{e}"),
                consts: ENUM_NAMES[..n].to_vec(),
                statics: Vec::new(),
            });
        }
        for k in 0..self.size.classes {
            let parent = if k > 0 && self.rng.chance(55) {
                Some(self.rng.below(k))
            } else {
                None
            };
            let mut ifaces = Vec::new();
            if !self.ifaces.is_empty() && self.rng.chance(45) {
                ifaces.push(self.rng.below(self.ifaces.len()));
            }
            let depth = parent.map_or(0, |p| self.classes[p].depth + 1);
            let ctor_level = self.level();
            let is_abstract = self.rng.chance(20);
            let nested = self.rng.chance(40);
            self.classes.push(ClassDef {
                name: format!("C{k}"),
                parent,
                ifaces,
                is_abstract,
                nested,
                statics: Vec::new(),
                insts: Vec::new(),
                ctor_level,
                ctor_cost: 0,
                depth,
                members: Vec::new(),
                init_refs: Vec::new(),
            });
        }
        // A class with no concrete descendant still works: its values are null.
        for r in 0..self.size.records {
            let n = self.rng.range(1, 3) as usize;
            let comps = (0..n)
                .map(|c| {
                    let ty = match self.rng.weighted(&[4, 2, 2, 3, 1]) {
                        0 => Ty::Int,
                        1 => Ty::Long,
                        2 => Ty::Double,
                        3 => Ty::Str,
                        _ => {
                            if self.enums.is_empty() {
                                Ty::Int
                            } else {
                                Ty::Enum(0)
                            }
                        }
                    };
                    Field {
                        name: format!("c{c}"),
                        ty,
                    }
                })
                .collect();
            self.records.push(RecordDef {
                name: format!("R{r}"),
                comps,
            });
        }
        // Fields, now that every type exists.
        for k in 0..self.classes.len() {
            let ns = self.rng.range(1, 3);
            for _ in 0..ns {
                let ty = self.value_ty(true);
                let name = self.fresh("s");
                self.classes[k].statics.push(Field { name, ty });
            }
            let ni = self.rng.range(0, 2);
            for _ in 0..ni {
                let ty = self.value_ty(true);
                let name = self.fresh("f");
                self.classes[k].insts.push(Field { name, ty });
            }
        }
        for e in 0..self.enums.len() {
            let n = self.rng.range(0, 2);
            for _ in 0..n {
                let ty = match self.rng.below(3) {
                    0 => Ty::Int,
                    1 => Ty::Str,
                    _ => Ty::Long,
                };
                let name = self.fresh("s");
                self.enums[e].statics.push(Field { name, ty });
            }
        }
        for i in 0..self.ifaces.len() {
            if self.rng.chance(60) {
                let name = self.fresh("K");
                self.ifaces[i].consts.push(Field { name, ty: Ty::Int });
            }
        }
        for k in 0..self.classes.len() {
            let name = format!("h{}", self.classes[k].name);
            self.holders.push(Field {
                name,
                ty: Ty::Class(k),
            });
        }
        for i in 0..self.ifaces.len() {
            let name = format!("h{}", self.ifaces[i].name);
            self.holders.push(Field {
                name,
                ty: Ty::Iface(i),
            });
        }
        self.holders.push(Field {
            name: "hO".into(),
            ty: Ty::Obj,
        });
        self.holders.push(Field {
            name: "hS".into(),
            ty: Ty::Str,
        });

        // Every interface has one abstract method, so lambdas can implement it.
        for i in 0..self.ifaces.len() {
            let level = self.level();
            let name = self.fresh("m");
            self.slots.push(Slot {
                name,
                params: vec![Ty::Int],
                ret: Some(Ty::Int),
                level,
                cost: 0,
                root: Root::Iface(i),
                has_default: false,
                abstract_in_root: true,
                impls: Vec::new(),
                writes: Vec::new(),
            });
        }
        // Slots and static methods interleave so that levels mix.
        let mut todo: Vec<bool> = std::iter::repeat_n(true, self.size.slots)
            .chain(std::iter::repeat_n(false, self.size.static_methods))
            .collect();
        for i in (1..todo.len()).rev() {
            let j = self.rng.below(i + 1);
            todo.swap(i, j);
        }
        for is_slot in todo {
            let level = self.level();
            if is_slot && (!self.classes.is_empty() || !self.ifaces.is_empty()) {
                let iface_default = !self.ifaces.is_empty() && self.rng.chance(20);
                let root = if iface_default || self.classes.is_empty() {
                    Root::Iface(self.rng.below(self.ifaces.len()))
                } else {
                    Root::Class(self.rng.below(self.classes.len()))
                };
                let np = self.rng.range(0, 2) as usize;
                let params = (0..np).map(|_| self.param_ty()).collect();
                let ret = self.ret_ty();
                let abstract_in_root = match root {
                    Root::Class(r) => self.classes[r].is_abstract && self.rng.chance(50),
                    Root::Iface(_) => false,
                };
                let name = self.fresh("v");
                self.slots.push(Slot {
                    name,
                    params,
                    ret,
                    level,
                    cost: 0,
                    root,
                    has_default: matches!(root, Root::Iface(_)),
                    abstract_in_root,
                    impls: Vec::new(),
                    writes: Vec::new(),
                });
            } else {
                let owner = if !self.classes.is_empty() && self.rng.chance(35) {
                    Some(self.rng.below(self.classes.len()))
                } else {
                    None
                };
                let recursive = self.rng.chance(15);
                let (mut params, ret) = if recursive {
                    (vec![Ty::Int, Ty::Int], Some(Ty::Int))
                } else {
                    let np = self.rng.range(0, 3) as usize;
                    ((0..np).map(|_| self.param_ty()).collect(), self.ret_ty())
                };
                let varargs = !recursive && self.rng.chance(25);
                if varargs {
                    let el = match self.value_ty(false) {
                        Ty::IntOp | Ty::Sb => Ty::Int,
                        el => el,
                    };
                    params.push(Ty::Arr(Box::new(el)));
                }
                let name = self.fresh(if recursive { "r" } else { "s" });
                self.methods.push(Method {
                    owner,
                    name,
                    params,
                    ret,
                    level,
                    cost: 0,
                    recursive,
                    varargs,
                });
            }
        }
        self.decide_impls();
    }

    fn param_ty(&mut self) -> Ty {
        let ty = self.value_ty(true);
        if ty == Ty::IntOp { Ty::Int } else { ty }
    }

    /// Which classes implement which slots, so that every concrete class has an implementation
    /// of every abstract method it inherits.
    fn decide_impls(&mut self) {
        for s in 0..self.slots.len() {
            let root = self.slots[s].root;
            for k in 0..self.classes.len() {
                let applicable = match root {
                    Root::Class(r) => self.is_ancestor_or_self(r, k),
                    Root::Iface(i) => self.implements(k, i),
                };
                if !applicable {
                    continue;
                }
                let is_root = root == Root::Class(k);
                let wants = if is_root {
                    !self.slots[s].abstract_in_root
                } else {
                    self.rng.chance(45)
                };
                let inherited = self.inherits_impl(k, s);
                let needs =
                    !self.classes[k].is_abstract && !inherited && !self.slots[s].has_default;
                if wants || needs {
                    self.slots[s].impls.push(k);
                }
            }
        }
    }

    /// True if an ancestor of `k` (not `k` itself) implements slot `s`.
    fn inherits_impl(&self, k: usize, s: usize) -> bool {
        let mut c = self.classes[k].parent;
        while let Some(x) = c {
            if self.slots[s].impls.contains(&x) {
                return true;
            }
            c = self.classes[x].parent;
        }
        false
    }

    // ---- bodies ----

    fn bodies(&mut self, package: Option<&str>) -> NodeId {
        // Methods in level order, so that a body knows its callees' costs.
        enum Item {
            Ctor(usize),
            Slot(usize),
            Method(usize),
        }
        let mut items: Vec<(u32, Item)> = Vec::new();
        items.extend(
            self.classes
                .iter()
                .enumerate()
                .map(|(k, c)| (c.ctor_level, Item::Ctor(k))),
        );
        items.extend(
            self.slots
                .iter()
                .enumerate()
                .map(|(s, x)| (x.level, Item::Slot(s))),
        );
        items.extend(
            self.methods
                .iter()
                .enumerate()
                .map(|(m, x)| (x.level, Item::Method(m))),
        );
        items.sort_by_key(|(l, _)| *l);
        for (_, item) in items {
            match item {
                Item::Ctor(k) => self.gen_ctor(k),
                Item::Slot(s) => self.gen_slot(s),
                Item::Method(m) => self.gen_method(m),
            }
        }
        for k in 0..self.classes.len() {
            self.gen_class_statics(k);
            self.gen_to_string(k);
        }
        for i in 0..self.ifaces.len() {
            self.gen_iface_consts(i);
        }
        let enums: Vec<NodeId> = (0..self.enums.len()).map(|e| self.gen_enum(e)).collect();
        let records: Vec<NodeId> = (0..self.records.len())
            .map(|r| self.gen_record(r))
            .collect();
        let main = self.gen_main();
        self.main_members.push(main);
        self.generic_members();

        let mut top: Vec<Part> = Vec::new();
        if let Some(p) = package {
            top.extend(parts![format!("package {p};"), Part::Nl, Part::Nl]);
        }
        top.extend(parts![
            "import java.util.*;",
            Part::Nl,
            "import java.util.function.IntUnaryOperator;",
            Part::Nl
        ]);
        let mut nested: Vec<NodeId> = Vec::new();
        let mut toplevel: Vec<NodeId> = Vec::new();
        for x in self.exceptions.clone() {
            let simple = x
                .strip_prefix("Main.")
                .expect("exceptions are nested in Main");
            let n = self.t.member(
                Some(simple.to_owned()),
                parts![format!(
                    "static class {simple} extends RuntimeException {{}}"
                )],
            );
            nested.push(n);
        }
        for i in 0..self.ifaces.len() {
            let n = self.iface_decl(i);
            toplevel.push(n);
        }
        for k in 0..self.classes.len() {
            let n = self.class_decl(k);
            if self.classes[k].nested {
                self.tag("nested-class");
                nested.push(n);
            } else {
                toplevel.push(n);
            }
        }
        toplevel.extend(enums);
        toplevel.extend(records);

        let mut main_parts = parts!["public class Main {", Part::In];
        let helpers = MAIN_HELPERS
            .lines()
            .chain(generics::GENERIC_HELPERS.lines())
            .map(|l| self.t.plain(parts![Part::Nl, l]))
            .collect::<Vec<_>>();
        for h in helpers {
            main_parts.push(Part::Child(h));
        }
        for h in self.holders.clone() {
            let n = self.t.member(
                Some(h.name.clone()),
                parts![format!("static {} {};", self.jname(&h.ty), h.name)],
            );
            main_parts.push(Part::Child(n));
        }
        for n in nested {
            main_parts.push(Part::Child(n));
        }
        for n in self.main_members.clone() {
            main_parts.push(Part::Child(n));
        }
        main_parts.extend(parts![Part::Out, Part::Nl, "}"]);
        let main_class = self.t.plain(main_parts);
        top.push(Part::Child(main_class));
        for n in toplevel {
            top.push(Part::Nl);
            top.push(Part::Child(n));
        }
        self.t.plain(top)
    }

    fn class_decl(&mut self, k: usize) -> NodeId {
        let c = &self.classes[k];
        let mut head = String::new();
        if c.nested {
            head.push_str("static ");
        }
        if c.is_abstract {
            head.push_str("abstract ");
        }
        head.push_str(&format!("class {}", c.name));
        if let Some(p) = c.parent {
            head.push_str(&format!(" extends {}", self.cname(p)));
        }
        if !c.ifaces.is_empty() {
            let names: Vec<String> = c
                .ifaces
                .iter()
                .map(|i| self.ifaces[*i].name.clone())
                .collect();
            head.push_str(&format!(" implements {}", names.join(", ")));
        }
        head.push_str(" {");
        let mut p = parts![head, Part::In];
        for m in self.classes[k].members.clone() {
            p.push(Part::Child(m));
        }
        p.extend(parts![Part::Out, Part::Nl, "}"]);
        self.t.member(Some(self.classes[k].name.clone()), p)
    }

    fn iface_decl(&mut self, i: usize) -> NodeId {
        let mut p = parts![format!("interface {} {{", self.ifaces[i].name), Part::In];
        for m in self.ifaces[i].members.clone() {
            p.push(Part::Child(m));
        }
        p.extend(parts![Part::Out, Part::Nl, "}"]);
        self.t.member(Some(self.ifaces[i].name.clone()), p)
    }

    /// Parameters as locals, and their declaration text.
    fn params(&mut self, tys: &[Ty]) -> (Vec<Local>, String) {
        let mut locals = Vec::new();
        let mut decl = Vec::new();
        for ty in tys {
            let name = self.fresh("a");
            decl.push(format!("{} {}", self.jname(ty), name));
            locals.push(Local {
                name,
                ty: ty.clone(),
                mutable: true,
                boxed: false,
            });
        }
        (locals, decl.join(", "))
    }

    fn ret_text(&self, ret: &Option<Ty>) -> String {
        ret.as_ref().map_or("void".into(), |t| self.jname(t))
    }

    /// Statements of a body and its final `return`.
    fn body(&mut self, env: &mut Env, n: usize) -> Vec<Part> {
        let mut p = Vec::new();
        for _ in 0..n {
            // Half the statements are guarded, so most of a body runs; the rest let exceptions
            // leave the method.
            let s = if self.rng.chance(50) {
                self.guarded_stmt(env)
            } else {
                self.stmt(env)
            };
            p.push(Part::Child(s));
        }
        let pr = self.print_stmt();
        self.body_ends.push(self.next_print);
        p.push(Part::Child(pr));
        if let Some(ret) = env.ret.clone() {
            let e = self.expr(env, &ret, self.size.expr_depth);
            let r = if ret == Ty::Str {
                self.t.plain(parts!["return Main.cut(", e, ");"])
            } else {
                self.t.plain(parts!["return ", e, ";"])
            };
            let line = self.t.add(Kind::Plain, parts![Part::Nl, r]);
            p.push(Part::Child(line));
        }
        p
    }

    fn gen_ctor(&mut self, k: usize) {
        let level = self.classes[k].ctor_level;
        let budget = self.size.method_budget;
        self.fragile = self.rng.chance(15);
        // Instance field initializers run as part of the constructor.
        let mut fenv = Env::new(level, budget);
        fenv.this_ty = Some(Ty::Class(k));
        for f in self.classes[k].insts.clone() {
            let init = if self.rng.chance(if f.ty.is_ref() { 90 } else { 70 }) {
                let e = self.expr(&mut fenv, &f.ty, 2);
                parts![" = ", e]
            } else {
                Vec::new()
            };
            let mut p = parts![format!("public {} {}", self.jname(&f.ty), f.name)];
            p.extend(init);
            p.push(Part::from(";"));
            let n = self.t.member(Some(f.name.clone()), p);
            self.classes[k].members.push(n);
        }
        let (mut locals, decl) = self.params(&[Ty::Int]);
        let mut env = Env::new(level, budget);
        env.cost = fenv.cost;
        let mut p = parts![
            format!("public {}({decl}) {{", self.classes[k].name),
            Part::In
        ];
        if let Some(parent) = self.classes[k].parent {
            let mut senv = Env::new(level, budget);
            senv.locals = locals.clone();
            let e = self.expr(&mut senv, &Ty::Int, 2);
            let s = self.t.plain(parts!["super(", e, ");"]);
            p.extend(parts![Part::Nl, s]);
            env.cost += senv.cost + self.classes[parent].ctor_cost;
        }
        env.this_ty = Some(Ty::Class(k));
        env.locals.append(&mut locals);
        let n = self.rng.range(0, self.size.body_stmts as i64) as usize;
        for _ in 0..n {
            let s = self.init_stmt(&mut env);
            p.push(Part::Child(s));
        }
        p.extend(parts![Part::Out, Part::Nl, "}"]);
        let n = self.t.member(None, p);
        self.classes[k].members.push(n);
        self.classes[k].ctor_cost = env.cost.max(1);
    }

    fn gen_slot(&mut self, s: usize) {
        let slot_name = self.slots[s].name.clone();
        let params = self.slots[s].params.clone();
        let ret = self.slots[s].ret.clone();
        let level = self.slots[s].level;
        let mut cost = 1;
        match self.slots[s].root {
            Root::Iface(i) => {
                let (locals, decl) = self.params(&params);
                let head = format!("{} {}({decl})", self.ret_text(&ret), slot_name);
                if self.slots[s].has_default {
                    let mut env = Env::new(level, self.size.method_budget);
                    env.this_ty = Some(Ty::Iface(i));
                    env.locals = locals;
                    env.ret = ret.clone();
                    let n = self.rng.range(0, self.size.body_stmts as i64) as usize;
                    let mut p = parts![format!("default {head} {{"), Part::In];
                    p.extend(self.body(&mut env, n));
                    p.extend(parts![Part::Out, Part::Nl, "}"]);
                    let node = self.t.member(None, p);
                    self.ifaces[i].members.push(node);
                    cost = cost.max(env.cost);
                } else {
                    let node = self.t.member(None, parts![format!("{head};")]);
                    self.ifaces[i].members.push(node);
                }
            }
            Root::Class(r) => {
                if self.slots[s].abstract_in_root {
                    let (_, decl) = self.params(&params);
                    let node = self.t.member(
                        None,
                        parts![format!(
                            "public abstract {} {}({decl});",
                            self.ret_text(&ret),
                            slot_name
                        )],
                    );
                    self.classes[r].members.push(node);
                }
            }
        }
        for k in self.slots[s].impls.clone() {
            let (locals, decl) = self.params(&params);
            let mut env = Env::new(level, self.size.method_budget);
            env.this_ty = Some(Ty::Class(k));
            env.locals = locals;
            env.ret = ret.clone();
            if self.inherits_impl(k, s) {
                env.super_slot = Some(s);
            }
            let n = self.rng.range(0, self.size.body_stmts as i64) as usize;
            let mut p = parts![
                format!("public {} {}({decl}) {{", self.ret_text(&ret), slot_name),
                Part::In
            ];
            // A call through a slot often changes a field of its receiver, so callers that read
            // the field around the call see the change.
            // An instance method often reads a static of its own class, which needs the class
            // initialized even though an instance exists.
            let statics: Vec<Field> = self.classes[k]
                .statics
                .iter()
                .filter(|f| f.ty.mixable())
                .cloned()
                .collect();
            if !statics.is_empty() && self.rng.chance(30) {
                self.tag("field-static-read-own");
                let f = self.rng.pick(&statics).clone();
                let r = self
                    .t
                    .line(parts![format!("Main.mix({}.{});", self.cname(k), f.name)]);
                p.push(Part::Child(r));
            }
            // Integral fields only, half the time incremented, so the write is seen.
            let own: Vec<Field> = self
                .inst_fields(k)
                .into_iter()
                .filter(|f| f.ty.is_integral())
                .collect();
            if !own.is_empty() && self.rng.chance(50) {
                self.tag("field-write-own");
                let f = self.rng.pick(&own).clone();
                self.slots[s].writes.push((k, f.name.clone()));
                let w = if self.rng.chance(50) {
                    self.t.line(parts![format!("this.{}++;", f.name)])
                } else {
                    let e = self.expr(&mut env, &f.ty, 2);
                    self.t.line(parts![format!("this.{} = ", f.name), e, ";"])
                };
                p.push(Part::Child(w));
            }
            p.extend(self.body(&mut env, n));
            p.extend(parts![Part::Out, Part::Nl, "}"]);
            let node = self.t.member(None, p);
            self.classes[k].members.push(node);
            cost = cost.max(env.cost);
        }
        self.slots[s].cost = cost;
    }

    fn gen_method(&mut self, m: usize) {
        let params = self.methods[m].params.clone();
        let ret = self.methods[m].ret.clone();
        let (locals, mut decl) = self.params(&params);
        if self.methods[m].varargs {
            self.tag("varargs");
            // The last parameter's element type is not an array, so its `[]` is the last one.
            let at = decl
                .rfind("[] ")
                .expect("a varargs method ends in an array");
            decl.replace_range(at..at + 3, "... ");
        }
        let mut env = Env::new(self.methods[m].level, self.size.method_budget);
        env.ret = ret.clone();
        let mut p = parts![
            format!(
                "public static {} {}({decl}) {{",
                self.ret_text(&ret),
                self.methods[m].name
            ),
            Part::In
        ];
        if self.methods[m].recursive {
            self.tag("recursion");
            // The body may assign this parameter, so it is capturable only if the body's copy is.
            let x = Local {
                name: locals[1].name.clone(),
                ty: Ty::Int,
                mutable: locals[1].mutable,
                boxed: false,
            };
            env.locals = vec![x];
            let e = self.expr(&mut env, &Ty::Int, 2);
            let stop = self.t.plain(parts![
                format!("if ({} <= 0) return ", locals[0].name),
                e,
                ";"
            ]);
            p.extend(parts![Part::Nl, stop]);
            // Self-calls take `locals[0] - 1` as the depth, so the base case, whose only local
            // is the other parameter, makes none.
            env.rec = Some((m, 2));
            env.locals = locals.clone();
            env.locals[0].mutable = false;
        } else {
            env.locals = locals;
        }
        let n = self.rng.range(1, self.size.body_stmts as i64) as usize;
        p.extend(self.body(&mut env, n));
        p.extend(parts![Part::Out, Part::Nl, "}"]);
        let node = self.t.member(Some(self.methods[m].name.clone()), p);
        // Self-calls run up to 2^6 times.
        let cost = if self.methods[m].recursive {
            env.cost.max(1).saturating_mul(64)
        } else {
            env.cost.max(1)
        };
        self.methods[m].cost = cost;
        match self.methods[m].owner {
            Some(k) => self.classes[k].members.push(node),
            None => self.main_members.push(node),
        }
    }

    fn clinit_env(&self, k: Option<usize>) -> Env {
        let mut env = Env::new(u32::MAX, self.size.method_budget * 4);
        env.clinit_of = k;
        env.initializer = true;
        env
    }

    fn gen_class_statics(&mut self, k: usize) {
        let mut env = self.clinit_env(Some(k));
        self.fragile = self.rng.chance(8);
        for f in self.classes[k].statics.clone() {
            let head = format!("public static {} {}", self.jname(&f.ty), f.name);
            let n = if self.rng.chance(if f.ty.is_ref() { 90 } else { 60 }) {
                env.no_statics_of = Some(format!("{}.", self.cname(k)));
                let e = self.expr(&mut env, &f.ty, 2);
                env.no_statics_of = None;
                self.static_field(head, &f.name, e)
            } else {
                self.t.member(Some(f.name.clone()), parts![head, ";"])
            };
            self.classes[k].members.push(n);
        }
        if self.rng.chance(70) {
            let mut p = parts!["static {", Part::In];
            // A parent's initializer that reads a subclass's statics initializes the subclass
            // while the parent is still being initialized.
            let subs: Vec<usize> = (0..self.classes.len())
                .filter(|&j| j != k && self.is_ancestor_or_self(k, j))
                .collect();
            if !subs.is_empty() && self.rng.chance(50) {
                let j = *self.rng.pick(&subs);
                let f = self.classes[j].statics[0].clone();
                if f.ty.mixable() {
                    self.tag("init-reads-subclass");
                    self.classes[k].init_refs.push(j);
                    let s = self
                        .t
                        .line(parts![format!("Main.mix({}.{});", self.cname(j), f.name)]);
                    p.push(Part::Child(s));
                }
            }
            let n = self.rng.range(1, self.size.body_stmts as i64) as usize;
            for _ in 0..n {
                let s = self.init_stmt(&mut env);
                p.push(Part::Child(s));
            }
            let published = !self.classes[k].is_abstract && self.rng.chance(35);
            if published {
                self.tag("init-publishes-instance");
                let e = self.fresh("e");
                let s = self.t.line(parts![format!(
                    "try {{ Main.h{} = new {}(1); }} catch (Throwable {e}) {{ Main.ex({e}); }}",
                    self.classes[k].name,
                    self.cname(k)
                )]);
                p.push(Part::Child(s));
            }
            // An initializer that published an instance fails more often, so the instance outlives
            // a failed class.
            if self.rng.chance(if published { 30 } else { 4 }) {
                self.tag("init-throws");
                let thrown = self.thrown();
                let s = self
                    .t
                    .line(parts![format!("if (Main.yes()) throw {thrown};")]);
                p.push(Part::Child(s));
            }
            p.extend(parts![Part::Out, Part::Nl, "}"]);
            let n = self.t.member(None, p);
            self.classes[k].members.push(n);
        }
    }

    /// An interface constant that is not a constant expression, so reading it initializes the
    /// interface. Its initializer cannot fail: when a functional interface's initialization has
    /// failed, the JVM's lambda factory wraps the error in `InternalError`, which the JLS does not
    /// specify.
    fn gen_iface_consts(&mut self, i: usize) {
        for f in self.ifaces[i].consts.clone() {
            self.tag("interface-constant");
            let v = self.rng.range(-5, 99);
            let n = self.t.member(
                Some(f.name.clone()),
                parts![format!("int {} = Main.id({v});", f.name)],
            );
            self.ifaces[i].members.push(n);
        }
    }

    fn gen_to_string(&mut self, k: usize) {
        if self.classes[k].parent.is_some() && self.rng.chance(50) {
            return;
        }
        let name = self.classes[k].name.clone();
        let body = match self.classes[k].insts.first() {
            Some(f)
                if f.ty.mixable()
                    && f.ty != Ty::Obj
                    && !matches!(f.ty, Ty::Class(_) | Ty::Record(_)) =>
            {
                format!("return \"{name}:\" + this.{};", f.name)
            }
            _ => format!("return \"{name}\";"),
        };
        // A `toString` may return null, which string conversion and `String.valueOf` treat
        // differently.
        let body = if self.rng.chance(15) {
            self.tag("to-string-null");
            "return null;".to_string()
        } else {
            body
        };
        let n = self.t.member(
            None,
            parts![format!("public String toString() {{ {body} }}")],
        );
        self.classes[k].members.push(n);
    }

    fn gen_enum(&mut self, e: usize) -> NodeId {
        self.tag("enum");
        let name = self.enums[e].name.clone();
        let consts: Vec<String> = self.enums[e]
            .consts
            .iter()
            .enumerate()
            .map(|(i, c)| format!("{c}({})", i * 3 + 1))
            .collect();
        let mut p = parts![
            format!("enum {name} {{"),
            Part::In,
            Part::Nl,
            format!("{};", consts.join(", ")),
            Part::Nl,
            "final int w;",
            Part::Nl,
            format!("{name}(int w) {{ this.w = w; }}"),
        ];
        let mut env = self.clinit_env(None);
        self.fragile = self.rng.chance(8);
        for f in self.enums[e].statics.clone() {
            env.no_statics_of = Some(format!("{name}."));
            let ex = self.expr(&mut env, &f.ty, 2);
            env.no_statics_of = None;
            let head = format!("static {} {}", self.jname(&f.ty), f.name);
            let n = self.static_field(head, &f.name, ex);
            p.push(Part::Child(n));
        }
        if self.rng.chance(50) {
            let mut b = parts!["static {", Part::In];
            let s = self.init_stmt(&mut env);
            b.push(Part::Child(s));
            if self.rng.chance(3) {
                self.tag("init-throws");
                let thrown = self.thrown();
                let s = self
                    .t
                    .line(parts![format!("if (Main.yes()) throw {thrown};")]);
                b.push(Part::Child(s));
            }
            b.extend(parts![Part::Out, Part::Nl, "}"]);
            let n = self.t.member(None, b);
            p.push(Part::Child(n));
        }
        p.extend(parts![Part::Out, Part::Nl, "}"]);
        self.t.member(Some(name.clone()), p)
    }

    fn gen_record(&mut self, r: usize) -> NodeId {
        self.tag("record");
        let rec = &self.records[r];
        let comps: Vec<String> = rec
            .comps
            .iter()
            .map(|c| format!("{} {}", self.jname(&c.ty), c.name))
            .collect();
        let first = rec.comps[0].clone();
        let compact = match first.ty {
            Ty::Int | Ty::Long => format!(
                " {} {{ if ({f} < -5) {f} = -5; }}",
                rec.name,
                f = first.name
            ),
            _ => String::new(),
        };
        let line = format!("record {}({}) {{{} }}", rec.name, comps.join(", "), compact);
        self.t.member(Some(rec.name.clone()), parts![line])
    }

    fn gen_main(&mut self) -> NodeId {
        let mut env = Env::new(u32::MAX, self.size.main_budget);
        let mut p = parts!["public static void main(String[] args) {", Part::In];
        // Most holders get an object first, so code that reads them reaches past the read.
        for h in self.holders.clone() {
            if !self.rng.chance(70) {
                continue;
            }
            if matches!(h.ty, Ty::Str | Ty::Obj) {
                let v = self.expr(&mut env, &h.ty, 1);
                let s = self.t.line(parts![format!("Main.{} = ", h.name), v, ";"]);
                p.push(Part::Child(s));
                continue;
            }
            let concrete: Vec<usize> = match h.ty {
                Ty::Class(_) | Ty::Iface(_) => self
                    .concrete_of(&h.ty)
                    .into_iter()
                    .filter(|&j| env.can_afford(self.classes[j].ctor_cost))
                    .collect(),
                _ => continue,
            };
            if concrete.is_empty() {
                continue;
            }
            let j = *self.rng.pick(&concrete);
            env.charge(self.classes[j].ctor_cost);
            let e = self.fresh("e");
            let s = self.t.line(parts![format!(
                "try {{ Main.{} = new {}({}); }} catch (Throwable {e}) {{ Main.ex({e}); }}",
                h.name,
                self.cname(j),
                self.rng.range(-3, 9)
            )]);
            p.push(Part::Child(s));
        }
        // Top-level statements are guarded, so a program observes a lot before it ends. One
        // unguarded statement at the end may end it with an uncaught exception.
        for _ in 0..self.size.main_stmts {
            let s = self.guarded_stmt(&mut env);
            p.push(Part::Child(s));
            let pr = self.print_stmt();
            p.push(Part::Child(pr));
        }
        for s in self.driver_stmts(&mut env) {
            p.push(Part::Child(s));
        }
        let pr = self.print_stmt();
        p.push(Part::Child(pr));
        if self.rng.chance(15) {
            self.tag("unguarded-stmt");
            let s = self.stmt(&mut env);
            p.push(Part::Child(s));
        }
        let pr = self.print_stmt();
        p.push(Part::Child(pr));
        match self.rng.weighted(&[80, 12, 8]) {
            0 => {}
            1 => {
                self.tag("uncaught-end");
                let thrown = self.thrown();
                let s = self.t.line(parts![format!("throw {thrown};")]);
                p.push(Part::Child(s));
            }
            _ => {
                self.tag("exit-call");
                let s = self.t.line(parts!["System.exit((int) (Main.ck & 7));"]);
                p.push(Part::Child(s));
            }
        }
        p.extend(parts![Part::Out, Part::Nl, "}"]);
        {
            // `main` is never deleted.
            p.insert(0, Part::Nl);
            self.t.plain(p)
        }
    }

    /// A static field with an initializer. Outside a fragile initializer it runs guarded, in a
    /// static block at the field's place in the class, because an exception that escapes fails
    /// the class for the rest of the run and leaves its code unreached.
    fn static_field(&mut self, head: String, name: &str, e: NodeId) -> NodeId {
        if !self.fragile {
            let x = self.fresh("e");
            self.t.member(
                Some(name.to_string()),
                parts![
                    format!("{head}; static {{ try {{ {name} = "),
                    e,
                    format!("; }} catch (Throwable {x}) {{ Main.ex({x}); }} }}")
                ],
            )
        } else {
            self.t
                .member(Some(name.to_string()), parts![head, " = ", e, ";"])
        }
    }

    /// A statement of an initializer or constructor, guarded outside a fragile initializer. An
    /// exception that escapes a static initializer fails the class for the rest of the run, and
    /// one that escapes a constructor fails every creation.
    fn init_stmt(&mut self, env: &mut Env) -> NodeId {
        if !self.fragile {
            self.guarded_stmt(env)
        } else {
            self.stmt(env)
        }
    }

    /// `try { stmt } catch (Throwable e) { Main.ex(e); }`
    fn guarded_stmt(&mut self, env: &mut Env) -> NodeId {
        let was = env.in_try;
        let mark = env.locals.len();
        env.in_try = true;
        let s = self.stmt(env);
        env.in_try = was;
        env.locals.truncate(mark);
        let e = self.fresh("e");
        let body = self.t.plain(parts![s]);
        self.t.add(
            Kind::Wrap { bodies: vec![body] },
            parts![
                "try {",
                Part::In,
                s,
                Part::Out,
                Part::Nl,
                format!("}} catch (Throwable {e}) {{ Main.ex({e}); }}")
            ],
        )
    }

    fn thrown(&mut self) -> String {
        match self
            .rng
            .weighted(&[if self.exceptions.is_empty() { 0 } else { 5 }, 3, 1])
        {
            0 => format!("new {}()", self.rng.pick(&self.exceptions.clone())),
            1 => "new IllegalStateException()".into(),
            _ => "new AssertionError()".into(),
        }
    }

    fn print_stmt(&mut self) -> NodeId {
        self.next_print += 1;
        self.t.line(parts![format!("Main.p({});", self.next_print)])
    }

    // ---- statements ----

    fn stmt(&mut self, env: &mut Env) -> NodeId {
        env.charge(1);
        let deep = env.depth >= self.size.stmt_depth;
        let w = [
            10,                                              // 0 local
            8,                                               // 1 assign
            6,                                               // 2 mix
            if deep { 0 } else { 5 },                        // 3 if
            if deep || !env.can_afford(20) { 0 } else { 5 }, // 4 loop
            if deep { 0 } else { 3 },                        // 5 switch
            if deep { 0 } else { 5 },                        // 6 try
            4,                                               // 7 call
            2,                                               // 8 sb
            2,                                               // 9 throw
            if env.loops > 0 || !env.labels.is_empty() {
                2
            } else {
                0
            }, // 10 break/continue
            if env.ret.is_some() || env.leaf || env.initializer {
                0
            } else {
                1
            }, // 11 return
            if self.classes.is_empty() { 0 } else { 4 },     // 12 init touch
            if self.holders.is_empty() { 0 } else { 2 },     // 13 publish
            if deep { 0 } else { 2 },                        // 14 instanceof
            1,                                               // 15 print
            2,                                               // 16 array store
            if deep { 0 } else { 2 },                        // 17 guarded index
            if deep { 0 } else { 2 },                        // 18 diamond assignment
            if env.leaf { 0 } else { 3 },                    // 19 field around a call
            if deep { 0 } else { 1 },                        // 20 slot shuffle
            if deep { 0 } else { 2 },                        // 21 labeled block
            if deep { 0 } else { 2 },                        // 22 try-with-resources
            if env.leaf { 0 } else { 2 },                    // 23 local class
            self.size.collections,                           // 24 collection
            3,                                               // 25 generics and type facts
        ];
        match self.rng.weighted(&w) {
            0 => self.decl_stmt(env),
            1 => self.assign_stmt(env),
            2 => self.mix_stmt(env),
            3 => self.if_stmt(env),
            4 => self.loop_stmt(env),
            5 => self.switch_stmt(env),
            6 => self.try_stmt(env),
            7 => self.call_stmt(env),
            8 => self.sb_stmt(env),
            9 => {
                self.tag("throw");
                let c = self.expr(env, &Ty::Bool, 2);
                let thrown = self.thrown();
                self.t.line(parts!["if (", c, format!(") throw {thrown};")])
            }
            10 => {
                let c = self.expr(env, &Ty::Bool, 2);
                let jump = if !env.labels.is_empty() && (env.loops == 0 || self.rng.chance(50)) {
                    let l = self.rng.pick(&env.labels).clone();
                    let kw = if l.is_loop && self.rng.chance(50) {
                        self.tag("label-continue");
                        "continue"
                    } else {
                        self.tag("label-break");
                        "break"
                    };
                    if env.loops > l.loops {
                        self.tag("label-jump-out-of-loop");
                    }
                    format!("{kw} {}", l.name)
                } else if self.rng.chance(50) {
                    "break".to_owned()
                } else {
                    "continue".to_owned()
                };
                self.t.line(parts!["if (", c, format!(") {jump};")])
            }
            11 => {
                let c = self.expr(env, &Ty::Bool, 2);
                self.t.line(parts!["if (", c, ") return;"])
            }
            12 => self.init_touch_stmt(env),
            13 => self.publish_stmt(env),
            14 => self.instanceof_stmt(env),
            15 => self.print_stmt(),
            16 => self.array_store_stmt(env),
            17 => self.guarded_index_stmt(env),
            18 => self.diamond_assign_stmt(env),
            19 => self.field_around_call_stmt(env),
            20 => self.slot_shuffle_stmt(env),
            21 => self.labeled_block_stmt(env),
            22 => self.twr_stmt(env),
            23 => self.local_class_stmt(env),
            24 => self.coll_stmt(env),
            _ => self.generic_stmt(env),
        }
    }

    /// `L: { ... if (c) break L; ... }`: a block whose end joins the path that leaves it early.
    fn labeled_block_stmt(&mut self, env: &mut Env) -> NodeId {
        self.tag("label-block");
        let name = self.fresh("L");
        env.labels.push(Label {
            name: name.clone(),
            is_loop: false,
            loops: env.loops,
        });
        let n = self.rng.range(1, 2) as usize;
        let mut body = self.block(env, n);
        // Generated after the block, so it reads only locals declared before it.
        let c = self.expr(env, &Ty::Bool, 2);
        let leave = self.t.line(parts!["if (", c, format!(") break {name};")]);
        let at = self.rng.below(body.len() + 1);
        body.insert(at, Part::Child(leave));
        env.labels.pop();
        let body_node = self.t.plain(body);
        self.t.add(
            Kind::Wrap {
                bodies: vec![body_node],
            },
            parts![
                format!("{name}: {{"),
                Part::In,
                body_node,
                Part::Out,
                Part::Nl,
                "}"
            ],
        )
    }

    /// `if (c) { x = a; } else { x = b; }` on a mutable local, arrays preferred, so that a later
    /// use reads a value merged from two paths.
    fn diamond_assign_stmt(&mut self, env: &mut Env) -> NodeId {
        let mutable: Vec<Local> = env.locals.iter().filter(|l| l.mutable).cloned().collect();
        let arrays: Vec<Local> = mutable
            .iter()
            .filter(|l| matches!(l.ty, Ty::Arr(_)))
            .cloned()
            .collect();
        let x = if !arrays.is_empty() && self.rng.chance(60) {
            self.rng.pick(&arrays).clone()
        } else if !mutable.is_empty() {
            self.rng.pick(&mutable).clone()
        } else {
            return self.assign_stmt(env);
        };
        self.tag("assign-diamond");
        let c = self.expr(env, &Ty::Bool, 2);
        let mut sides = Vec::new();
        for _ in 0..2 {
            let e = self.value_for(env, &x);
            let rhs = if x.ty == Ty::Str {
                self.t.plain(parts!["Main.cut(", e, ")"])
            } else {
                e
            };
            sides.push(self.t.line(parts![format!("{} = ", x.name), rhs, ";"]));
        }
        self.t.add(
            Kind::Wrap {
                bodies: sides.clone(),
            },
            parts![
                "if (",
                c,
                ") {",
                Part::In,
                sides[0],
                Part::Out,
                Part::Nl,
                "} else {",
                Part::In,
                sides[1],
                Part::Out,
                Part::Nl,
                "}"
            ],
        )
    }

    /// Two array locals moved through diamonds and a copy, then a length test on one guarding an
    /// access through the other:
    ///
    /// ```text
    /// { T[] x; T[] y;
    ///   if (c) { x = a; y = x; } else { x = b; y = x; }
    ///   y = x;
    ///   if (d) { x = p; } else { x = q; }
    ///   { final int k = i; if (k >= 0 && k < y.length) { Main.mix(x[k]); } } }
    /// ```
    ///
    /// The copy, the pairing in the first diamond, and which local each step uses vary, so the
    /// test and the access may or may not read the same array.
    fn slot_shuffle_stmt(&mut self, env: &mut Env) -> NodeId {
        self.tag("local-slot-shuffle");
        let el = match self.rng.below(3) {
            0 => Ty::Long,
            1 => Ty::Str,
            _ => Ty::Int,
        };
        let ty = Ty::Arr(Box::new(el));
        let jn = self.jname(&ty);
        let (x, y) = (self.fresh("v"), self.fresh("v"));
        let mut lines = vec![self.t.line(parts![format!("{jn} {x}; {jn} {y};")])];
        let c = self.expr(env, &Ty::Bool, 1);
        let paired = self.rng.chance(70);
        let mut sides = Vec::new();
        for _ in 0..2 {
            let a = self.array_operand(env, &ty);
            let side = if paired {
                self.t
                    .line(parts![format!("{x} = "), a, format!("; {y} = {x};")])
            } else {
                let b = self.array_operand(env, &ty);
                self.t
                    .line(parts![format!("{x} = "), a, format!("; {y} = "), b, ";"])
            };
            sides.push(side);
        }
        lines.push(self.diamond(c, sides));
        if self.rng.chance(70) {
            lines.push(self.t.line(parts![format!("{y} = {x};")]));
        }
        let (moved, tested) = if self.rng.chance(80) {
            (&x, &y)
        } else {
            (&y, &x)
        };
        let d = self.expr(env, &Ty::Bool, 1);
        let mut sides = Vec::new();
        for _ in 0..2 {
            let a = self.array_operand(env, &ty);
            sides.push(self.t.line(parts![format!("{moved} = "), a, ";"]));
        }
        lines.push(self.diamond(d, sides));
        let i = if self.rng.chance(60) {
            let n = self.rng.range(0, 4);
            self.t.add(Kind::Num { min: 0 }, parts![n.to_string()])
        } else {
            self.expr(env, &Ty::Int, 1)
        };
        let k = self.fresh("k");
        let read = if self.rng.chance(80) { moved } else { tested };
        lines.push(self.t.line(parts![
            format!("{{ final int {k} = "),
            i,
            format!("; if ({k} >= 0 && {k} < {tested}.length) {{ Main.mix({read}[{k}]); }} }}")
        ]));
        let mut p = parts!["{", Part::In];
        p.extend(lines.iter().map(|&n| Part::Child(n)));
        p.extend(parts![Part::Out, Part::Nl, "}"]);
        self.t.add(Kind::Wrap { bodies: lines }, p)
    }

    /// `if (c) { a } else { b }`
    fn diamond(&mut self, c: NodeId, sides: Vec<NodeId>) -> NodeId {
        self.t.add(
            Kind::Wrap {
                bodies: sides.clone(),
            },
            parts![
                "if (",
                c,
                ") {",
                Part::In,
                sides[0],
                Part::Out,
                Part::Nl,
                "} else {",
                Part::In,
                sides[1],
                Part::Out,
                Part::Nl,
                "}"
            ],
        )
    }

    /// A value to assign to local `x`: for an array, another array local of its type half the
    /// time, so that two locals alias one array.
    fn value_for(&mut self, env: &mut Env, x: &Local) -> NodeId {
        let others: Vec<String> = env
            .locals
            .iter()
            .filter(|l| l.ty == x.ty && l.name != x.name)
            .map(|l| l.name.clone())
            .collect();
        if matches!(x.ty, Ty::Arr(_)) && !others.is_empty() && self.rng.chance(50) {
            self.tag("array-alias");
            let o = self.rng.pick(&others).clone();
            let lit = self.lit(&x.ty);
            return self.t.add(
                Kind::Expr {
                    ty: self.jname(&x.ty),
                    lit,
                },
                parts![o],
            );
        }
        match x.ty {
            Ty::IntOp => self.int_op(env),
            _ => self.expr(env, &x.ty, self.size.expr_depth),
        }
    }

    /// Reads a field on both sides of a virtual call on the same object, so a callee that
    /// writes the field must keep the second read. The receiver is `this` or a local whose class
    /// the compiler cannot know, so the call stays a call.
    fn field_around_call_stmt(&mut self, env: &mut Env) -> NodeId {
        if self.rng.chance(50)
            && let Some(n) = self.field_around_call_on_local(env)
        {
            return n;
        }
        let Some(Ty::Class(k)) = env.this_ty.clone() else {
            return self.mix_stmt(env);
        };
        let fields: Vec<Field> = self
            .inst_fields(k)
            .into_iter()
            .filter(|f| f.ty.mixable())
            .collect();
        let slots: Vec<usize> = (0..self.slots.len())
            .filter(|&s| {
                self.slots[s].level < env.level
                    && env.can_afford(self.slots[s].cost)
                    && self.has_slot(&Ty::Class(k), s)
            })
            .collect();
        if fields.is_empty() || slots.is_empty() {
            return self.mix_stmt(env);
        }
        self.tag("field-read-around-call");
        // Preferred: a slot that a subclass of `k` implements by writing the field.
        let strong: Vec<(usize, String)> = slots
            .iter()
            .flat_map(|&s| self.slots[s].writes.iter().map(move |w| (s, w.clone())))
            .filter(|(_, (j, f))| {
                *j != k && self.is_ancestor_or_self(k, *j) && fields.iter().any(|x| &x.name == f)
            })
            .map(|(s, (_, f))| (s, f))
            .collect();
        let (s, f) = if !strong.is_empty() && self.rng.chance(80) {
            self.rng.pick(&strong).clone()
        } else {
            (*self.rng.pick(&slots), self.rng.pick(&fields).name.clone())
        };
        let n = self.around_call("this", &f, s, env);
        self.t.line(parts![n])
    }

    /// `{ final C o = Main.yes() ? new A(..) : new B(..); <field around a call on o> }`, where
    /// `A`'s implementation of the slot writes the field and `B`'s is another one.
    fn field_around_call_on_local(&mut self, env: &mut Env) -> Option<NodeId> {
        let mut options: Vec<(usize, usize, usize, String)> = Vec::new();
        for s in 0..self.slots.len() {
            let Root::Class(r) = self.slots[s].root else {
                continue;
            };
            if self.slots[s].level >= env.level || !env.can_afford(self.slots[s].cost) {
                continue;
            }
            let concrete: Vec<usize> = self
                .concrete_of(&Ty::Class(r))
                .into_iter()
                .filter(|&j| {
                    self.classes[j].ctor_level < env.level
                        && env.can_afford(self.classes[j].ctor_cost)
                })
                .collect();
            let visible = self.inst_fields(r);
            for (w, f) in &self.slots[s].writes {
                if !visible.iter().any(|x| &x.name == f && x.ty.mixable()) {
                    continue;
                }
                for &a in &concrete {
                    if self.impl_for(s, a) != Some(*w) {
                        continue;
                    }
                    for &b in &concrete {
                        if self.impl_for(s, b) != Some(*w) {
                            options.push((s, a, b, f.clone()));
                        }
                    }
                }
            }
        }
        if options.is_empty() {
            return None;
        }
        let (s, a, b, f) = self.rng.pick(&options).clone();
        let Root::Class(r) = self.slots[s].root else {
            unreachable!("options hold class-rooted slots")
        };
        self.tag("field-read-around-call");
        self.seen.alloc = true;
        env.charge(self.classes[a].ctor_cost + self.classes[b].ctor_cost);
        let o = self.fresh("o");
        let head = format!(
            "{{ final {} {o} = Main.yes() ? new {}({}) : new {}({}); ",
            self.cname(r),
            self.cname(a),
            self.rng.range(-3, 9),
            self.cname(b),
            self.rng.range(-3, 9)
        );
        let body = self.around_call(&o, &f, s, env);
        Some(self.t.line(parts![head, body, " }"]))
    }

    /// The implementation of slot `s` that class `j` runs.
    fn impl_for(&self, s: usize, j: usize) -> Option<usize> {
        let mut at = Some(j);
        while let Some(c) = at {
            if self.slots[s].impls.contains(&c) {
                return Some(c);
            }
            at = self.classes[c].parent;
        }
        None
    }

    /// `Main.mix(o.f); o.s(..); Main.mix(o.f);`
    fn around_call(&mut self, o: &str, f: &str, s: usize, env: &mut Env) -> NodeId {
        env.charge(self.slots[s].cost);
        let mut call = parts![format!("{o}.{}(", self.slots[s].name)];
        call.extend(self.args(env, &self.slots[s].params.clone()));
        call.push(Part::from(")"));
        let mut p = parts![format!("Main.mix({o}.{f}); ")];
        if self.slots[s].ret.as_ref().is_some_and(Ty::mixable) {
            p.push(Part::from("Main.mix("));
            p.extend(call);
            p.push(Part::from(");"));
        } else {
            p.extend(call);
            p.push(Part::from(";"));
        }
        p.push(Part::from(format!(" Main.mix({o}.{f});")));
        self.t.plain(p)
    }

    fn block(&mut self, env: &mut Env, n: usize) -> Vec<Part> {
        let mark = env.locals.len();
        env.depth += 1;
        let mut p = Vec::new();
        for _ in 0..n {
            let s = self.stmt(env);
            p.push(Part::Child(s));
        }
        env.depth -= 1;
        env.locals.truncate(mark);
        p
    }

    fn decl_stmt(&mut self, env: &mut Env) -> NodeId {
        // With an array local in scope, a second local of its type is often declared as a copy
        // of it, so that two locals alias one array.
        let arrays: Vec<Local> = env
            .locals
            .iter()
            .filter(|l| matches!(l.ty, Ty::Arr(_)))
            .cloned()
            .collect();
        let copy_of =
            (!arrays.is_empty() && self.rng.chance(40)).then(|| self.rng.pick(&arrays).clone());
        let ty = match &copy_of {
            Some(l) => l.ty.clone(),
            None => self.value_ty(true),
        };
        let name = self.fresh("v");
        let mutable = copy_of.is_some() || self.rng.chance(70);
        let before = self.seen;
        self.seen = Seen::default();
        let e = match (&copy_of, &ty) {
            (Some(l), _) => {
                self.tag("array-alias");
                let lit = self.lit(&ty);
                self.t.add(
                    Kind::Expr {
                        ty: self.jname(&ty),
                        lit,
                    },
                    parts![l.name.clone()],
                )
            }
            (None, Ty::IntOp) => self.int_op(env),
            (None, Ty::Iface(i)) if self.rng.chance(50) => {
                let i = *i;
                self.iface_value(env, i)
            }
            (None, _) => self.expr(env, &ty, self.size.expr_depth),
        };
        if self.seen.alloc && !env.in_if && env.clinit_of.is_none() {
            self.tag("alloc-local");
        }
        self.seen = Seen {
            alloc: before.alloc || self.seen.alloc,
            call: before.call || self.seen.call,
            arith: before.arith || self.seen.arith,
        };
        let use_var = ty.is_numeric() && self.rng.chance(15);
        let head = if use_var {
            self.tag("var");
            format!("var {name} = ")
        } else if mutable {
            format!("{} {name} = ", self.jname(&ty))
        } else {
            format!("final {} {name} = ", self.jname(&ty))
        };
        let mix = if ty.mixable() && self.rng.chance(70) {
            format!(" Main.mix({name});")
        } else {
            String::new()
        };
        let rhs = if ty == Ty::Str {
            self.t.plain(parts!["Main.cut(", e, ")"])
        } else {
            e
        };
        let declared = name.clone();
        env.locals.push(Local {
            name,
            ty,
            mutable: mutable && !use_var,
            boxed: false,
        });
        self.t.line_declaring(declared, parts![head, rhs, ";", mix])
    }

    /// A place a value of `ty` can be stored, and whether it is a field.
    fn target(&mut self, env: &mut Env, ty: &Ty) -> Option<(Vec<Part>, bool)> {
        let mut options: Vec<(Vec<Part>, bool)> = Vec::new();
        for l in &env.locals {
            if l.mutable && &l.ty == ty {
                options.push((parts![l.name.clone()], false));
            }
        }
        for k in 0..self.classes.len() {
            for f in &self.classes[k].statics {
                if &f.ty == ty {
                    options.push((parts![format!("{}.{}", self.cname(k), f.name)], true));
                }
            }
        }
        for e in &self.enums {
            for f in &e.statics {
                if &f.ty == ty {
                    options.push((parts![format!("{}.{}", e.name, f.name)], true));
                }
            }
        }
        if let Some(Ty::Class(k)) = env.this_ty.clone() {
            for f in self.inst_fields(k) {
                if &f.ty == ty {
                    options.push((parts![format!("this.{}", f.name)], true));
                }
            }
        }
        for h in &self.holders {
            if &h.ty == ty {
                options.push((parts![format!("Main.{}", h.name)], true));
            }
        }
        // A field of another object.
        let owners: Vec<(usize, Field)> = (0..self.classes.len())
            .flat_map(|k| self.classes[k].insts.iter().map(move |f| (k, f.clone())))
            .filter(|(_, f)| &f.ty == ty)
            .collect();
        if !owners.is_empty() && self.rng.chance(30) {
            let (k, f) = self.rng.pick(&owners).clone();
            let recv = self.receiver(env, &Ty::Class(k), 1);
            options.push((parts!["(", recv, format!(").{}", f.name)], true));
        }
        if options.is_empty() {
            return None;
        }
        let i = self.rng.below(options.len());
        Some(options.swap_remove(i))
    }

    fn assign_stmt(&mut self, env: &mut Env) -> NodeId {
        // Array locals are reassigned too, so that two locals may alias one array.
        let arrays: Vec<Ty> = env
            .locals
            .iter()
            .filter(|l| l.mutable && matches!(l.ty, Ty::Arr(_)))
            .map(|l| l.ty.clone())
            .collect();
        let ty = if !arrays.is_empty() && self.rng.chance(20) {
            self.tag("array-reassign");
            self.rng.pick(&arrays).clone()
        } else {
            self.value_ty(false)
        };
        let Some((target, is_field)) = self.target(env, &ty) else {
            return self.mix_stmt(env);
        };
        if is_field {
            if env.loops > 0 {
                self.tag("field-write-in-loop");
            } else {
                self.tag("field-write");
            }
        }
        if ty.is_numeric() && self.rng.chance(35) {
            let ops: &[&str] = if ty.is_integral() {
                &[
                    "+=", "-=", "*=", "/=", "%=", "<<=", ">>=", ">>>=", "&=", "|=", "^=",
                ]
            } else {
                &["+=", "-=", "*=", "/=", "%="]
            };
            let op = *self.rng.pick(ops);
            if matches!(ty, Ty::Byte | Ty::Short | Ty::Char) {
                self.tag("narrowing");
            }
            let rhs_ty = if self.rng.chance(50) {
                Ty::Int
            } else {
                ty.clone()
            };
            let e = self.expr(env, &rhs_ty, 2);
            let mut p = target;
            p.extend(parts![format!(" {op} "), e, ";"]);
            return self.t.line(p);
        }
        if ty.is_integral() && ty != Ty::Char && self.rng.chance(15) {
            let mut p = target;
            p.push(Part::from(if self.rng.chance(50) { "++;" } else { "--;" }));
            return self.t.line(p);
        }
        let e = if matches!(ty, Ty::Arr(_)) && !is_field {
            let name = target_name(&target);
            let x = Local {
                name,
                ty: ty.clone(),
                mutable: true,
                boxed: false,
            };
            self.value_for(env, &x)
        } else {
            match ty {
                Ty::IntOp => self.int_op(env),
                _ => self.expr(env, &ty, self.size.expr_depth),
            }
        };
        if self.seen.alloc && is_field {
            if env.in_if {
                self.tag("escape-on-one-path");
            } else {
                self.tag("escape-store");
            }
        }
        let rhs = if ty == Ty::Str {
            self.t.plain(parts!["Main.cut(", e, ")"])
        } else {
            e
        };
        let mut p = target;
        p.extend(parts![" = ", rhs, ";"]);
        self.t.line(p)
    }

    fn mix_stmt(&mut self, env: &mut Env) -> NodeId {
        let ty = loop {
            let t = self.value_ty(false);
            if t.mixable() {
                break t;
            }
        };
        let e = self.expr(env, &ty, self.size.expr_depth);
        self.t.line(parts!["Main.mix(", e, ");"])
    }

    fn if_stmt(&mut self, env: &mut Env) -> NodeId {
        let c = self.expr(env, &Ty::Bool, 3);
        let was = env.in_if;
        env.in_if = true;
        let n = self.rng.range(1, 3) as usize;
        let then = self.block(env, n);
        let then_node = self.t.plain(then);
        let mut bodies = vec![then_node];
        let mut p = parts![
            "if (",
            c,
            ") {",
            Part::In,
            then_node,
            Part::Out,
            Part::Nl,
            "}"
        ];
        if self.rng.chance(45) {
            let n = self.rng.range(1, 2) as usize;
            let els = self.block(env, n);
            let els_node = self.t.plain(els);
            bodies.push(els_node);
            p.extend(parts![
                " else {",
                Part::In,
                els_node,
                Part::Out,
                Part::Nl,
                "}"
            ]);
        }
        env.in_if = was;
        self.t.add(Kind::Wrap { bodies }, p)
    }

    fn bound(&mut self, env: &Env) -> (NodeId, u64) {
        let max = if env.can_afford(80) { 8 } else { 3 };
        let b = self.rng.range(1, max);
        let n = self.t.add(Kind::Num { min: 1 }, parts![b.to_string()]);
        (n, b as u64)
    }

    fn loop_stmt(&mut self, env: &mut Env) -> NodeId {
        let (bound, b) = self.bound(env);
        let saved_mult = env.mult;
        env.mult = env.mult.saturating_mul(b);
        env.loops += 1;
        let kind = self.rng.weighted(&[6, 2, 2, 2]);
        let i = self.fresh("i");
        let n = self.rng.range(1, 3) as usize;
        // The label goes on the loop statement itself, inside the block that declares a `while`
        // or `do` counter, so that `continue` can name it.
        let label = if self.rng.chance(40) {
            self.tag("label-loop");
            let name = self.fresh("L");
            env.labels.push(Label {
                name: name.clone(),
                is_loop: true,
                loops: env.loops,
            });
            format!("{name}: ")
        } else {
            String::new()
        };
        let node = match kind {
            0 => {
                self.tag("loop-for");
                env.locals.push(Local {
                    name: i.clone(),
                    ty: Ty::Int,
                    mutable: false,
                    boxed: false,
                });
                let body = self.loop_body(env, n);
                env.locals.pop();
                let body_node = self.t.plain(body);
                self.t.add(
                    Kind::Wrap {
                        bodies: vec![body_node],
                    },
                    parts![
                        format!("{label}for (int {i} = 0; {i} < "),
                        bound,
                        format!("; {i}++) {{"),
                        Part::In,
                        body_node,
                        Part::Out,
                        Part::Nl,
                        "}"
                    ],
                )
            }
            1 => {
                self.tag("loop-while");
                let body = self.loop_body(env, n);
                let body_node = self.t.plain(body);
                self.t.add(
                    Kind::Wrap {
                        bodies: vec![body_node],
                    },
                    parts![
                        format!("{{ int {i} = 0; {label}while ({i} < "),
                        bound,
                        format!(") {{ {i}++;"),
                        Part::In,
                        body_node,
                        Part::Out,
                        Part::Nl,
                        "} }"
                    ],
                )
            }
            2 => {
                self.tag("loop-do");
                let body = self.loop_body(env, n);
                let body_node = self.t.plain(body);
                self.t.add(
                    Kind::Wrap {
                        bodies: vec![body_node],
                    },
                    parts![
                        format!("{{ int {i} = 0; {label}do {{ {i}++;"),
                        Part::In,
                        body_node,
                        Part::Out,
                        Part::Nl,
                        format!("}} while ({i} < "),
                        bound,
                        "); }"
                    ],
                )
            }
            _ => {
                self.tag("loop-foreach");
                let el = match self.rng.below(4) {
                    0 => Ty::Long,
                    1 => Ty::Str,
                    2 if !self.classes.is_empty() => Ty::Class(self.rng.below(self.classes.len())),
                    _ => Ty::Int,
                };
                let arr = self.expr(env, &Ty::Arr(Box::new(el.clone())), 2);
                env.locals.push(Local {
                    name: i.clone(),
                    ty: el.clone(),
                    mutable: false,
                    boxed: false,
                });
                let body = self.loop_body(env, n);
                env.locals.pop();
                let body_node = self.t.plain(body);
                // The bound node is unused here; arrays are at most 15 long.
                self.t.add(
                    Kind::Wrap {
                        bodies: vec![body_node],
                    },
                    parts![
                        format!("{label}for ({} {i} : ", self.jname(&el)),
                        arr,
                        ") {",
                        Part::In,
                        body_node,
                        Part::Out,
                        Part::Nl,
                        "}"
                    ],
                )
            }
        };
        if !label.is_empty() {
            env.labels.pop();
        }
        env.loops -= 1;
        env.mult = saved_mult;
        node
    }

    /// A loop's statements and, often, one jump to a label outside the loop: a `continue` of an
    /// outer loop, or a `break` out of an outer loop or block.
    fn loop_body(&mut self, env: &mut Env, n: usize) -> Vec<Part> {
        let mut body = self.block(env, n);
        let outer: Vec<Label> = env
            .labels
            .iter()
            .filter(|l| l.loops < env.loops)
            .cloned()
            .collect();
        if outer.is_empty() || !self.rng.chance(60) {
            return body;
        }
        // Outer loops are preferred, since only they take `continue`.
        let loops: Vec<Label> = outer.iter().filter(|l| l.is_loop).cloned().collect();
        let l = if !loops.is_empty() && self.rng.chance(75) {
            self.rng.pick(&loops).clone()
        } else {
            self.rng.pick(&outer).clone()
        };
        let kw = if l.is_loop && self.rng.chance(50) {
            self.tag("label-continue");
            "continue"
        } else {
            self.tag("label-break");
            "break"
        };
        self.tag("label-jump-out-of-loop");
        let c = self.expr(env, &Ty::Bool, 2);
        let jump = self
            .t
            .line(parts!["if (", c, format!(") {kw} {};", l.name)]);
        let at = self.rng.below(body.len() + 1);
        body.insert(at, Part::Child(jump));
        body
    }

    fn try_stmt(&mut self, env: &mut Env) -> NodeId {
        let saved = self.seen;
        self.seen = Seen::default();
        let was = env.in_try;
        if env.in_try {
            self.tag("try-nested");
        }
        env.in_try = true;
        let n = self.rng.range(1, 3) as usize;
        let body = self.block(env, n);
        env.in_try = was;
        let inside = self.seen;
        self.seen = Seen {
            alloc: saved.alloc || inside.alloc,
            call: saved.call || inside.call,
            arith: saved.arith || inside.arith,
        };
        self.tag("try");
        if inside.alloc {
            self.tag("try-around-alloc");
        }
        if inside.call {
            self.tag("try-around-call");
        }
        if inside.arith {
            self.tag("try-around-arith");
        }
        let body_node = self.t.plain(body);
        let mut p = parts!["try {", Part::In, body_node, Part::Out, Part::Nl, "}"];
        p.extend(self.handlers(env));
        self.t.add(
            Kind::Wrap {
                bodies: vec![body_node],
            },
            p,
        )
    }

    /// Catch clauses, a `finally`, or both: at least one of them.
    fn handlers(&mut self, env: &mut Env) -> Vec<Part> {
        let mut p = Vec::new();
        let mut catches = 0;
        if self.rng.chance(20) {
            self.tag("multi-catch");
            let (a, b) = *self.rng.pick(MULTI_CATCH);
            let e = self.fresh("e");
            p.push(Part::from(format!(
                " catch ({a} | {b} {e}) {{ Main.ex({e}); }}"
            )));
            catches += 1;
        } else {
            // A subsequence of CATCHABLE.
            let mut i = 0;
            while i < CATCHABLE.len() && catches < 3 {
                if self.rng.chance(18) {
                    let name = match CATCHABLE[i] {
                        Some(n) => n.to_owned(),
                        None if !self.exceptions.is_empty() => {
                            self.rng.pick(&self.exceptions.clone()).clone()
                        }
                        None => {
                            i += 1;
                            continue;
                        }
                    };
                    let e = self.fresh("e");
                    let rethrow = if self.rng.chance(10) {
                        self.tag("rethrow");
                        format!(" if (Main.yes()) throw {e};")
                    } else {
                        String::new()
                    };
                    p.push(Part::from(format!(
                        " catch ({name} {e}) {{ Main.ex({e});{rethrow} }}"
                    )));
                    catches += 1;
                }
                i += 1;
            }
        }
        if catches == 0 || self.rng.chance(30) {
            self.tag("finally");
            let fin = self.block(env, 1);
            let fin_node = self.t.plain(fin);
            p.extend(parts![
                " finally {",
                Part::In,
                fin_node,
                Part::Out,
                Part::Nl,
                "}"
            ]);
        }
        p
    }

    /// A local class or record declared in the body and used at once. A class keeps an `int`
    /// field that its method updates, may implement a generated interface, and reads captured
    /// locals; its method follows the leaf rules, so it calls no generated method.
    fn local_class_stmt(&mut self, env: &mut Env) -> NodeId {
        self.seen.alloc = true;
        if self.rng.chance(30) {
            self.tag("local-record");
            let name = self.fresh("Lr");
            let a = self.expr(env, &Ty::Int, 1);
            let b = self.expr(env, &Ty::Str, 1);
            let c = self.expr(env, &Ty::Int, 1);
            let d = self.expr(env, &Ty::Str, 1);
            let r = self.fresh("q");
            return self.t.line(parts![
                format!("record {name}(int a, String b) {{}} {name} {r} = new {name}("),
                a,
                ", ",
                b,
                format!("); Main.mix({r}); Main.mix({r}.equals(new {name}("),
                c,
                ", ",
                d,
                format!("))); Main.mix({r}.a());")
            ]);
        }
        self.tag("local-class");
        let name = self.fresh("Lc");
        let iface = if !self.ifaces.is_empty() && self.rng.chance(50) {
            self.tag("local-class-interface");
            Some(self.rng.below(self.ifaces.len()))
        } else {
            None
        };
        let (mname, header) = match iface {
            Some(i) => {
                let slot = self
                    .slots
                    .iter()
                    .position(|s| s.root == Root::Iface(i) && !s.has_default)
                    .expect("every interface has an abstract method");
                (
                    self.slots[slot].name.clone(),
                    format!("class {name} implements {} {{", self.ifaces[i].name),
                )
            }
            None => ("get".to_owned(), format!("class {name} {{")),
        };
        let mut lenv = env.leaf();
        if !lenv.locals.is_empty() {
            self.tag("local-class-captures");
        }
        let x = self.fresh("x");
        lenv.locals.push(Local {
            name: x.clone(),
            ty: Ty::Int,
            mutable: true,
            boxed: false,
        });
        lenv.locals.push(Local {
            name: "f".to_owned(),
            ty: Ty::Int,
            mutable: true,
            boxed: false,
        });
        let st = self.stmt_leaf(&mut lenv);
        let e = self.expr(&mut lenv, &Ty::Int, 2);
        let k = self.fresh("k");
        let a0 = self.rng.range(-3, 9);
        let a1 = self.rng.range(-3, 9);
        let arg0 = self.expr(env, &Ty::Int, 1);
        let arg1 = self.expr(env, &Ty::Int, 1);
        let holder = match iface {
            Some(i) => self.ifaces[i].name.clone(),
            None => name.clone(),
        };
        self.t.line(parts![
            format!(
                "{header} int f; {name}(int f) {{ this.f = f; }} public int {mname}(int {x}) {{ "
            ),
            st,
            format!(" f += {x}; return "),
            e,
            format!("; }} }} {holder} {k} = new {name}({a0}); Main.mix({k}.{mname}("),
            arg0,
            format!(")); Main.mix(new {name}({a1}).{mname}("),
            arg1,
            format!(")); Main.mix({k}.{mname}(1));")
        ])
    }

    /// `try` with one to three `Main.Res` resources, closed in reverse order. A resource may be
    /// null, fail to open, or fail to close, so a close can add a suppressed exception to the one
    /// the body threw. Catch clauses and `finally` are optional.
    fn twr_stmt(&mut self, env: &mut Env) -> NodeId {
        self.tag("twr");
        let n = self.rng.range(1, 3);
        if n > 1 {
            self.tag("twr-multi");
        }
        let mut before = String::new();
        let mut resources = Vec::new();
        let mut can_fail = false;
        for _ in 0..n {
            let id = self.rng.range(1, 9);
            let fail = self.rng.weighted(&[12, 2, 3, 3]);
            can_fail |= fail != 0;
            match fail {
                1 => self.tag("twr-open-throws"),
                2 | 3 => self.tag("twr-close-throws"),
                _ => {}
            }
            let new = format!("new Main.Res({id}, {fail})");
            let init = if self.rng.chance(15) {
                // Not a `new`, so javac tests the resource for null before closing it.
                self.tag("twr-maybe-null");
                if self.rng.chance(50) {
                    "null".to_owned()
                } else {
                    format!("Main.yes() ? {new} : null")
                }
            } else {
                new
            };
            let w = self.fresh("w");
            if self.rng.chance(15) {
                self.tag("twr-existing-variable");
                before.push_str(&format!("final Main.Res {w} = {init}; "));
                resources.push(w);
            } else {
                resources.push(format!("Main.Res {w} = {init}"));
            }
        }
        let was = env.in_try;
        env.in_try = true;
        let k = self.rng.range(1, 3) as usize;
        let body = self.block(env, k);
        env.in_try = was;
        let body_node = self.t.plain(body);
        // Most statements whose resources can fail catch the failure outside, so the rest of
        // the body still runs.
        let outer = if can_fail && self.rng.chance(80) {
            self.tag("twr-caught");
            Some(self.fresh("e"))
        } else {
            None
        };
        let mut p = parts![
            format!(
                "{}{{ {before}try ({}) {{",
                if outer.is_some() { "try " } else { "" },
                resources.join("; ")
            ),
            Part::In,
            body_node,
            Part::Out,
            Part::Nl,
            "}"
        ];
        if self.rng.chance(50) {
            p.extend(self.handlers(env));
        }
        p.push(Part::from(" }"));
        if let Some(e) = outer {
            p.push(Part::from(format!(
                " catch (IllegalStateException | IllegalArgumentException | UnsupportedOperationException {e}) {{ Main.ex({e}); }}"
            )));
        }
        self.t.add(
            Kind::Wrap {
                bodies: vec![body_node],
            },
            p,
        )
    }

    fn switch_stmt(&mut self, env: &mut Env) -> NodeId {
        let n_groups = self.rng.range(1, 3) as usize;
        match self
            .rng
            .weighted(&[3, 2, 2, if self.enums.is_empty() { 0 } else { 2 }, 3])
        {
            0 | 1 => {
                // On an int, old style with fall-through, or arrows.
                let arrow = self.rng.chance(45);
                self.tag(if arrow {
                    "switch-stmt-arrow"
                } else {
                    "switch-stmt-old"
                });
                let sel = self.expr(env, &Ty::Int, 2);
                let labels = self.distinct_ints(n_groups);
                let mut p = parts!["switch (", sel, ") {", Part::In];
                for l in labels
                    .iter()
                    .map(|l| format!("case {l}"))
                    .chain(std::iter::once("default".to_owned()))
                {
                    let n = self.rng.range(1, 2) as usize;
                    let body = self.block(env, n);
                    if arrow {
                        p.extend(parts![Part::Nl, format!("{l} -> {{"), Part::In]);
                        p.extend(body);
                        p.extend(parts![Part::Out, Part::Nl, "}"]);
                    } else {
                        p.extend(parts![Part::Nl, format!("{l}:"), Part::In]);
                        p.extend(body);
                        if self.rng.chance(70) {
                            p.extend(parts![Part::Nl, "break;"]);
                        }
                        p.push(Part::Out);
                    }
                }
                p.extend(parts![Part::Out, Part::Nl, "}"]);
                self.t.line(p)
            }
            2 => {
                self.tag("switch-string");
                let sel = self.expr(env, &Ty::Str, 2);
                let mut labels: Vec<&str> = Vec::new();
                for _ in 0..n_groups {
                    let l = *self.rng.pick(STR_LITS);
                    if !labels.contains(&l) {
                        labels.push(l);
                    }
                }
                let mut p = parts!["switch (", sel, ") {", Part::In];
                for l in labels
                    .iter()
                    .map(|l| format!("case {l}"))
                    .chain(std::iter::once("default".to_owned()))
                {
                    let body = self.block(env, 1);
                    p.extend(parts![Part::Nl, format!("{l} -> {{"), Part::In]);
                    p.extend(body);
                    p.extend(parts![Part::Out, Part::Nl, "}"]);
                }
                p.extend(parts![Part::Out, Part::Nl, "}"]);
                self.t.line(p)
            }
            3 => {
                self.tag("switch-enum");
                let e = self.rng.below(self.enums.len());
                let sel = self.expr(env, &Ty::Enum(e), 2);
                let consts = self.enums[e].consts.clone();
                let qualified = self.rng.chance(30);
                let mut p = parts!["switch (", sel, ") {", Part::In];
                for c in consts.iter().take(n_groups) {
                    let body = self.block(env, 1);
                    let label = if qualified {
                        format!("{}.{c}", self.enums[e].name)
                    } else {
                        (*c).to_owned()
                    };
                    p.extend(parts![Part::Nl, format!("case {label}:"), Part::In]);
                    p.extend(body);
                    p.extend(parts![Part::Nl, "break;", Part::Out]);
                }
                let body = self.block(env, 1);
                p.extend(parts![Part::Nl, "default:", Part::In]);
                p.extend(body);
                p.push(Part::Out);
                p.extend(parts![Part::Out, Part::Nl, "}"]);
                self.t.line(p)
            }
            _ => {
                self.tag("switch-pattern-stmt");
                let sel = self.expr(env, &Ty::Obj, 2);
                let arms = self.pattern_arms(env, None);
                let mut p = parts!["switch (", sel, ") {", Part::In];
                p.extend(arms);
                p.extend(parts![Part::Out, Part::Nl, "}"]);
                self.t.line(p)
            }
        }
    }

    fn distinct_ints(&mut self, n: usize) -> Vec<i64> {
        let mut out = Vec::new();
        while out.len() < n {
            let v = self.rng.range(-2, 9);
            if !out.contains(&v) {
                out.push(v);
            }
        }
        out
    }

    /// Arms of a pattern `switch` over an `Object`, ordered so that none is dominated. With
    /// `result`, each arm yields a value of that type; without, each arm is a block.
    fn pattern_arms(&mut self, env: &mut Env, result: Option<&Ty>) -> Vec<Part> {
        enum Arm {
            EnumConst(usize, &'static str),
            Guarded(Ty),
            Type(Ty),
            RecordPattern(usize),
        }
        let mut arms: Vec<Arm> = Vec::new();
        if !self.enums.is_empty() && self.rng.chance(50) {
            self.tag("switch-qualified-enum-label");
            let e = self.rng.below(self.enums.len());
            let c = *self.rng.pick(&self.enums[e].consts.clone());
            arms.push(Arm::EnumConst(e, c));
        }
        if self.rng.chance(50) {
            arms.push(Arm::Guarded(Ty::Int));
        }
        if !self.records.is_empty() && self.rng.chance(40) {
            self.tag("switch-record-pattern");
            arms.push(Arm::RecordPattern(self.rng.below(self.records.len())));
        }
        // Class patterns, deepest first, so that a subclass comes before its superclass.
        let mut classes: Vec<usize> = (0..self.classes.len())
            .filter(|_| self.rng.chance(30))
            .collect();
        classes.sort_by_key(|k| std::cmp::Reverse(self.classes[*k].depth));
        let mut types = vec![Ty::Int, Ty::Str];
        types.extend(classes.into_iter().map(Ty::Class));
        if !self.records.is_empty() && self.rng.chance(40) {
            types.push(Ty::Record(self.rng.below(self.records.len())));
        }
        if !self.enums.is_empty() && self.rng.chance(40) {
            types.push(Ty::Enum(self.rng.below(self.enums.len())));
        }
        for t in types {
            if self.rng.chance(60) {
                arms.push(Arm::Type(t));
            }
        }
        let mut p = Vec::new();
        for arm in arms {
            let mark = env.locals.len();
            let label = match arm {
                Arm::EnumConst(e, c) => format!("case {}.{c}", self.enums[e].name),
                Arm::Guarded(t) => {
                    let b = self.fresh("q");
                    env.locals.push(Local {
                        name: b.clone(),
                        ty: Ty::Int,
                        mutable: false,
                        boxed: true,
                    });
                    self.tag("switch-guard");
                    let boxed = if t == Ty::Int { "Integer" } else { "String" };
                    format!("case {boxed} {b} when {b} > {}", self.rng.range(-3, 5))
                }
                Arm::Type(t) => {
                    let b = self.fresh("q");
                    let name = match &t {
                        Ty::Int => "Integer".to_owned(),
                        other => self.jname(other),
                    };
                    let boxed = t == Ty::Int;
                    env.locals.push(Local {
                        name: b.clone(),
                        ty: t,
                        mutable: false,
                        boxed,
                    });
                    format!("case {name} {b}")
                }
                Arm::RecordPattern(r) => {
                    let comps = self.records[r].comps.clone();
                    let mut binds = Vec::new();
                    for c in comps {
                        let b = self.fresh("q");
                        binds.push(format!("var {b}"));
                        env.locals.push(Local {
                            name: b,
                            ty: c.ty,
                            mutable: false,
                            boxed: false,
                        });
                    }
                    format!("case {}({})", self.records[r].name, binds.join(", "))
                }
            };
            p.extend(self.arm(env, &label, result));
            env.locals.truncate(mark);
        }
        if self.rng.chance(40) {
            self.tag("switch-case-null");
            p.extend(self.arm(env, "case null, default", result));
        } else {
            p.extend(self.arm(env, "default", result));
        }
        p
    }

    fn arm(&mut self, env: &mut Env, label: &str, result: Option<&Ty>) -> Vec<Part> {
        match result {
            Some(ty) => {
                let e = self.expr(env, ty, 2);
                if self.rng.chance(25) {
                    // `yield (x)` would parse as a call, so the value goes through a local.
                    let m = self.expr(env, &Ty::Int, 1);
                    let y = self.fresh("y");
                    let tn = self.jname(ty);
                    parts![
                        Part::Nl,
                        format!("{label} -> {{ Main.mix("),
                        m,
                        format!("); {tn} {y} = "),
                        e,
                        format!("; yield {y}; }}")
                    ]
                } else {
                    parts![Part::Nl, format!("{label} -> "), e, ";"]
                }
            }
            None => {
                let body = self.block(env, 1);
                let mut p = parts![Part::Nl, format!("{label} -> {{"), Part::In];
                p.extend(body);
                p.extend(parts![Part::Out, Part::Nl, "}"]);
                p
            }
        }
    }

    fn call_stmt(&mut self, env: &mut Env) -> NodeId {
        match self.call_any(env, None) {
            Some(c) => self.t.line(parts![c, ";"]),
            None => self.mix_stmt(env),
        }
    }

    fn sb_stmt(&mut self, env: &mut Env) -> NodeId {
        self.tag("string-builder");
        let sb = self.expr(env, &Ty::Sb, 1);
        let op = match self.rng.below(5) {
            0 | 1 => {
                let t = loop {
                    let t = self.value_ty(false);
                    if t.mixable() && t != Ty::Sb {
                        break t;
                    }
                };
                let e = self.expr(env, &t, 2);
                parts![".append(", e, ")"]
            }
            2 => {
                let e = self.expr(env, &Ty::Str, 1);
                parts![".insert(0, ", e, ")"]
            }
            3 => parts![".reverse()"],
            _ => {
                let e = self.expr(env, &Ty::Int, 1);
                parts![".setLength(", e, " & 15)"]
            }
        };
        let mut p = parts!["{ StringBuilder b = ", sb, "; b"];
        p.extend(op);
        p.extend(parts!["; Main.cut(b); }"]);
        self.t.line(p)
    }

    fn init_touch_stmt(&mut self, env: &mut Env) -> NodeId {
        self.tag("init-use");
        let k = self.rng.below(self.classes.len());
        if let Some(c) = env.clinit_of
            && c != k
        {
            self.classes[c].init_refs.push(k);
        }
        let name = self.cname(k);
        let f = self.classes[k].statics[0].clone();
        let use_ = if f.ty.mixable() {
            format!("Main.mix({name}.{});", f.name)
        } else {
            format!("Main.mix({name}.{} == null);", f.name)
        };
        let e = self.fresh("e");
        self.t.line(parts![format!(
            "try {{ {use_} }} catch (Throwable {e}) {{ Main.ex({e}); }}"
        )])
    }

    fn publish_stmt(&mut self, env: &mut Env) -> NodeId {
        let h = self.rng.pick(&self.holders.clone()).clone();
        let e = if let (Some(this), true) = (env.this_ty.clone(), self.rng.chance(40)) {
            // In an interface's default method `this` may be a lambda or a class without
            // `toString`, which an `Object` holder would later print with its identity hash.
            if this == h.ty || (h.ty == Ty::Obj && this.mixable()) {
                self.tag("escape-this");
                self.t.plain(parts!["this"])
            } else {
                self.expr(env, &h.ty, 2)
            }
        } else {
            self.expr(env, &h.ty, 2)
        };
        if self.seen.alloc {
            self.tag(if env.in_if {
                "escape-on-one-path"
            } else {
                "escape-store"
            });
        }
        let rhs = if h.ty == Ty::Str {
            self.t.plain(parts!["Main.cut(", e, ")"])
        } else {
            e
        };
        self.t.line(parts![format!("Main.{} = ", h.name), rhs, ";"])
    }

    fn instanceof_stmt(&mut self, env: &mut Env) -> NodeId {
        self.tag("instanceof-pattern");
        let o = self.expr(env, &Ty::Obj, 2);
        let mut options = vec![Ty::Str, Ty::Int];
        options.extend((0..self.classes.len()).map(Ty::Class));
        options.extend((0..self.records.len()).map(Ty::Record));
        let t = self.rng.pick(&options).clone();
        let b = self.fresh("q");
        let tn = if t == Ty::Int {
            "Integer".to_owned()
        } else {
            self.jname(&t)
        };
        let boxed = t == Ty::Int;
        env.locals.push(Local {
            name: b.clone(),
            ty: t,
            mutable: false,
            boxed,
        });
        let body = self.block(env, 1);
        env.locals.pop();
        let body_node = self.t.plain(body);
        self.t.add(
            Kind::Wrap {
                bodies: vec![body_node],
            },
            parts![
                "if (",
                o,
                format!(" instanceof {tn} {b}) {{"),
                Part::In,
                body_node,
                Part::Out,
                Part::Nl,
                "}"
            ],
        )
    }

    fn array_store_stmt(&mut self, env: &mut Env) -> NodeId {
        // An `Object[]` may hold a subclass array, so a store may throw ArrayStoreException.
        self.tag("array-store");
        let el = self.value_ty(false);
        let el = if matches!(el, Ty::IntOp) { Ty::Int } else { el };
        let arr_ty = if el.is_numeric() || el == Ty::Bool || self.rng.chance(50) {
            Ty::Arr(Box::new(el.clone()))
        } else {
            self.tag("array-store-covariant");
            Ty::Arr(Box::new(Ty::Obj))
        };
        let elem_ty = match &arr_ty {
            Ty::Arr(e) => (**e).clone(),
            _ => unreachable!("an array type"),
        };
        let arr = self.expr(env, &arr_ty, 2);
        let idx = self.index(env);
        let v = self.expr(env, &elem_ty, 2);
        self.t.line(parts!["(", arr, ")[", idx, "] = ", v, ";"])
    }

    /// `if (i >= 0 && i < a.length) { ... b[i] ... }`, where `a` and `b` are arrays of one
    /// element type that may or may not be the same array.
    fn guarded_index_stmt(&mut self, env: &mut Env) -> NodeId {
        self.tag("array-guarded-index");
        // Locals are preferred, so the test and the access may read two locals that alias.
        let local_arrays: Vec<Ty> = env
            .locals
            .iter()
            .filter(|l| matches!(&l.ty, Ty::Arr(e) if matches!(**e, Ty::Long | Ty::Str | Ty::Int)))
            .map(|l| l.ty.clone())
            .collect();
        let arr_ty = if !local_arrays.is_empty() && self.rng.chance(70) {
            self.rng.pick(&local_arrays).clone()
        } else {
            let el = match self.rng.below(3) {
                0 => Ty::Long,
                1 => Ty::Str,
                _ => Ty::Int,
            };
            Ty::Arr(Box::new(el))
        };
        let names: Vec<String> = env
            .locals
            .iter()
            .filter(|l| l.ty == arr_ty)
            .map(|l| l.name.clone())
            .collect();
        let (guard, read) = if names.len() >= 2 && self.rng.chance(50) {
            // Two locals that may alias: the test reads one, the access the other.
            let a = self.rng.below(names.len());
            let b = (a + 1 + self.rng.below(names.len() - 1)) % names.len();
            let lit = self.lit(&arr_ty);
            let jn = self.jname(&arr_ty);
            let g = self.t.add(
                Kind::Expr {
                    ty: jn.clone(),
                    lit: lit.clone(),
                },
                parts![names[a].clone()],
            );
            let r = self
                .t
                .add(Kind::Expr { ty: jn, lit }, parts![names[b].clone()]);
            (g, r)
        } else {
            (
                self.array_operand(env, &arr_ty),
                self.array_operand(env, &arr_ty),
            )
        };
        let i = self.expr(env, &Ty::Int, 1);
        let k = self.fresh("k");
        env.locals.push(Local {
            name: k.clone(),
            ty: Ty::Int,
            mutable: false,
            boxed: false,
        });
        let mut body = parts![Part::Nl, "Main.mix((", read, format!(")[{k}]);")];
        body.extend(self.block(env, 1));
        env.locals.pop();
        let body_node = self.t.plain(body);
        self.t.add(
            Kind::Wrap {
                bodies: vec![body_node],
            },
            parts![
                format!("{{ final int {k} = "),
                i,
                format!("; if ({k} >= 0 && {k} < ("),
                guard,
                ").length) {",
                Part::In,
                body_node,
                Part::Out,
                Part::Nl,
                "} }"
            ],
        )
    }

    /// An array of type `ty`: an in-scope local of that type most of the time.
    fn array_operand(&mut self, env: &mut Env, ty: &Ty) -> NodeId {
        let names: Vec<String> = env
            .locals
            .iter()
            .filter(|l| &l.ty == ty)
            .map(|l| l.name.clone())
            .collect();
        if !names.is_empty() && self.rng.chance(60) {
            let n = self.rng.pick(&names).clone();
            let lit = self.lit(ty);
            return self.t.add(
                Kind::Expr {
                    ty: self.jname(ty),
                    lit,
                },
                parts![n],
            );
        }
        self.expr(env, ty, 1)
    }

    fn index(&mut self, env: &mut Env) -> NodeId {
        let i = self.expr(env, &Ty::Int, 1);
        if self.rng.chance(70) {
            let mask = self.rng.range(0, 3);
            self.t.add(
                Kind::Expr {
                    ty: "int".into(),
                    lit: "0".into(),
                },
                parts!["(", i, format!(" & {mask})")],
            )
        } else {
            self.tag("array-index-unmasked");
            i
        }
    }

    // ---- expressions ----

    fn expr(&mut self, env: &mut Env, ty: &Ty, depth: u32) -> NodeId {
        let p = if depth == 0 || self.rng.chance(30) {
            self.leaf(env, ty)
        } else {
            self.composite(env, ty, depth - 1)
        };
        self.t.add(
            Kind::Expr {
                ty: self.jname(ty),
                lit: self.lit(ty),
            },
            p,
        )
    }

    fn leaf(&mut self, env: &mut Env, ty: &Ty) -> Vec<Part> {
        let mut vars: Vec<String> = env
            .locals
            .iter()
            .filter(|l| &l.ty == ty)
            .map(Local::read)
            .collect();
        let mut owners: Vec<Option<usize>> = vec![None; vars.len()];
        if !env.leaf || self.rng.chance(50) {
            for k in 0..self.classes.len() {
                for f in &self.classes[k].statics {
                    if &f.ty == ty {
                        vars.push(format!("{}.{}", self.cname(k), f.name));
                        owners.push(Some(k));
                    }
                }
            }
            owners.resize(vars.len(), None);
            for e in &self.enums {
                for f in &e.statics {
                    if &f.ty == ty {
                        vars.push(format!("{}.{}", e.name, f.name));
                    }
                }
            }
            for i in &self.ifaces {
                for f in &i.consts {
                    if &f.ty == ty {
                        vars.push(format!("{}.{}", i.name, f.name));
                    }
                }
            }
            for h in &self.holders {
                if &h.ty == ty {
                    vars.push(format!("Main.{}", h.name));
                }
            }
        }
        if let Some(Ty::Class(k)) = env.this_ty.clone() {
            for f in self.inst_fields(k) {
                if &f.ty == ty {
                    vars.push(format!("this.{}", f.name));
                }
            }
        }
        owners.resize(vars.len(), None);
        if let Some(prefix) = &env.no_statics_of {
            let keep: Vec<bool> = vars
                .iter()
                .map(|v| !v.starts_with(prefix.as_str()))
                .collect();
            let mut i = 0;
            vars.retain(|_| {
                i += 1;
                keep[i - 1]
            });
            let mut j = 0;
            owners.retain(|_| {
                j += 1;
                keep[j - 1]
            });
        }
        if !vars.is_empty() && self.rng.chance(60) {
            let i = self.rng.below(vars.len());
            let v = vars[i].clone();
            if let (Some(c), Some(k)) = (env.clinit_of, owners[i])
                && c != k
            {
                self.classes[c].init_refs.push(k);
            }
            if v.contains('.') && !v.starts_with("this.") && !v.starts_with("Main.") {
                self.tag("field-static-read");
                if env.loops > 0 {
                    self.tag("field-read-in-loop");
                }
            }
            return parts![v];
        }
        self.literal(env, ty)
    }

    fn literal(&mut self, env: &mut Env, ty: &Ty) -> Vec<Part> {
        match ty {
            Ty::Bool => parts![if self.rng.chance(50) { "true" } else { "false" }],
            Ty::Int => {
                if self.rng.chance(50) {
                    self.tag("int-edge");
                    parts![*self.rng.pick(INT_LITS)]
                } else {
                    let v = self.rng.range(-10, 10);
                    parts![if v < 0 {
                        format!("({v})")
                    } else {
                        v.to_string()
                    }]
                }
            }
            Ty::Long => parts![*self.rng.pick(LONG_LITS)],
            Ty::Double => {
                self.tag("fp-edge");
                parts![*self.rng.pick(DOUBLE_LITS)]
            }
            Ty::Float => parts![*self.rng.pick(FLOAT_LITS)],
            Ty::Char => parts![*self.rng.pick(CHAR_LITS)],
            Ty::Byte => parts![format!("(byte) ({})", self.rng.range(-128, 127))],
            Ty::Short => parts![format!("(short) ({})", self.rng.range(-32768, 32767))],
            Ty::Str => parts![*self.rng.pick(STR_LITS)],
            Ty::Sb => {
                self.seen.alloc = true;
                parts![format!("new StringBuilder({})", self.rng.pick(STR_LITS))]
            }
            Ty::Obj => match self.rng.below(5) {
                0 => parts!["(Object) null"],
                1 => parts![format!("(Object) {}", self.rng.pick(STR_LITS))],
                2 if !self.enums.is_empty() => {
                    let e = self.rng.below(self.enums.len());
                    parts![format!(
                        "(Object) {}.{}",
                        self.enums[e].name, self.enums[e].consts[0]
                    )]
                }
                _ => parts![format!(
                    "(Object) Integer.valueOf({})",
                    self.rng.range(-5, 9)
                )],
            },
            Ty::Class(_) | Ty::Iface(_) => {
                // A constructor is a method with a level, like any other.
                let concrete: Vec<usize> = self
                    .concrete_of(ty)
                    .into_iter()
                    .filter(|&j| {
                        self.classes[j].ctor_level < env.level
                            && env.can_afford(self.classes[j].ctor_cost)
                    })
                    .collect();
                if concrete.is_empty() || self.rng.chance(4) || env.leaf {
                    parts![self.lit(ty)]
                } else {
                    self.seen.alloc = true;
                    let j = *self.rng.pick(&concrete);
                    env.charge(self.classes[j].ctor_cost);
                    parts![format!("new {}({})", self.cname(j), self.rng.range(-3, 9))]
                }
            }
            Ty::Enum(e) => {
                let c = *self.rng.pick(&self.enums[*e].consts.clone());
                parts![format!("{}.{c}", self.enums[*e].name)]
            }
            Ty::Record(r) => {
                self.seen.alloc = true;
                let comps = self.records[*r].comps.clone();
                let mut p = parts![format!("new {}(", self.records[*r].name)];
                for (i, c) in comps.iter().enumerate() {
                    if i > 0 {
                        p.push(Part::from(", "));
                    }
                    p.extend(self.literal(env, &c.ty));
                }
                p.push(Part::from(")"));
                p
            }
            Ty::Arr(el) => {
                self.seen.alloc = true;
                let n = self.rng.range(0, 3);
                let mut p = parts![format!("new {}[] {{", self.jname(el))];
                for i in 0..n {
                    if i > 0 {
                        p.push(Part::from(", "));
                    }
                    p.extend(self.literal(env, el));
                }
                p.push(Part::from("}"));
                p
            }
            Ty::IntOp => parts!["(IntUnaryOperator) Math::abs"],
            Ty::Coll(c) => {
                let c = (**c).clone();
                self.coll_literal(env, &c)
            }
        }
    }

    fn composite(&mut self, env: &mut Env, ty: &Ty, d: u32) -> Vec<Part> {
        // Calls, field reads through objects, ternaries and array reads work for every type.
        let r = self.rng.below(100);
        if r < 12
            && let Some(c) = self.call_any(env, Some(ty))
        {
            return parts![c];
        }
        if r < 18 {
            let c = self.expr(env, &Ty::Bool, d.min(1));
            let a = self.expr(env, ty, d);
            let b = self.expr(env, ty, d);
            return parts!["(", c, " ? ", a, " : ", b, ")"];
        }
        if r < 23 && !matches!(ty, Ty::Arr(_) | Ty::IntOp | Ty::Coll(_)) {
            let arr = self.expr(env, &Ty::Arr(Box::new(ty.clone())), d.min(1));
            let i = self.index(env);
            return parts!["(", arr, ")[", i, "]"];
        }
        if r < 28 {
            let owners: Vec<(usize, Field)> = (0..self.classes.len())
                .flat_map(|k| self.classes[k].insts.iter().map(move |f| (k, f.clone())))
                .filter(|(_, f)| &f.ty == ty)
                .collect();
            if !owners.is_empty() {
                let (k, f) = self.rng.pick(&owners).clone();
                self.tag("field-instance-read");
                let recv = self.receiver(env, &Ty::Class(k), d.min(1));
                return parts!["(", recv, format!(").{}", f.name)];
            }
        }
        if r < 32
            && matches!(ty, Ty::Int | Ty::Bool)
            && let Some(p) = self.coll_read(env, ty)
        {
            return p;
        }
        match ty {
            Ty::Int => self.int_expr(env, d),
            Ty::Long => self.long_expr(env, d),
            Ty::Double => self.double_expr(env, d),
            Ty::Float => self.float_expr(env, d),
            Ty::Bool => self.bool_expr(env, d),
            Ty::Char => self.char_expr(env, d),
            Ty::Byte | Ty::Short => {
                self.tag("narrowing");
                let from = if self.rng.chance(70) {
                    Ty::Int
                } else {
                    Ty::Long
                };
                let e = self.expr(env, &from, d);
                parts![format!("(({}) ", self.jname(ty)), e, ")"]
            }
            Ty::Str => self.str_expr(env, d),
            Ty::Sb => {
                self.seen.alloc = true;
                let e = self.expr(env, &Ty::Str, d);
                parts!["new StringBuilder(", e, ")"]
            }
            Ty::Obj => self.obj_expr(env, d),
            Ty::Class(k) => {
                if self.rng.chance(30) {
                    self.tag("cast");
                    let o = self.expr(env, &Ty::Obj, d);
                    parts![format!("(({}) ", self.cname(*k)), o, ")"]
                } else {
                    self.literal(env, ty)
                }
            }
            Ty::Iface(i) => self.iface_parts(env, *i),
            Ty::Enum(e) => {
                let e = *e;
                let name = self.enums[e].name.clone();
                if self.rng.chance(50) {
                    let i = self.index(env);
                    parts![format!("{name}.values()["), i, "]"]
                } else {
                    let s = if self.rng.chance(70) {
                        let c = *self.rng.pick(&self.enums[e].consts.clone());
                        format!("\"{c}\"")
                    } else {
                        (*self.rng.pick(STR_LITS)).to_owned()
                    };
                    parts![format!("{name}.valueOf({s})")]
                }
            }
            Ty::Record(r) => {
                self.seen.alloc = true;
                let comps = self.records[*r].comps.clone();
                let mut p = parts![format!("new {}(", self.records[*r].name)];
                for (i, c) in comps.iter().enumerate() {
                    if i > 0 {
                        p.push(Part::from(", "));
                    }
                    let e = self.expr(env, &c.ty, d);
                    p.push(Part::Child(e));
                }
                p.push(Part::from(")"));
                p
            }
            Ty::Arr(el) => {
                self.seen.alloc = true;
                let n = self.expr(env, &Ty::Int, d.min(1));
                if self.rng.chance(15) {
                    self.tag("array-negative-size");
                    parts![format!("new {}[(", self.jname(el)), n, " & 7) - 2]"]
                } else if **el == Ty::Int && self.rng.chance(15) {
                    self.tag("array-multi-dim");
                    let m = self.rng.range(1, 3);
                    parts!["(new int[", m.to_string(), "][(", n, " & 3)])[0]"]
                } else if **el == Ty::Obj && self.rng.chance(40) {
                    // An `Object[]` that holds a narrower array.
                    let actual = if self.classes.is_empty() || self.rng.chance(50) {
                        "String".to_owned()
                    } else {
                        let k = self.rng.below(self.classes.len());
                        self.cname(k)
                    };
                    parts![format!("((Object[]) new {actual}["), n, " & 15])"]
                } else {
                    parts![format!("new {}[", self.jname(el)), n, " & 15]"]
                }
            }
            Ty::IntOp => self.int_op_parts(env),
            Ty::Coll(c) => {
                let c = (**c).clone();
                self.coll_literal(env, &c)
            }
        }
    }

    fn binary(&mut self, env: &mut Env, ty: &Ty, d: u32, ops: &[&str]) -> Vec<Part> {
        let op = *self.rng.pick(ops);
        if matches!(op, "/" | "%") {
            self.seen.arith = true;
            self.tag(if op == "/" { "division" } else { "remainder" });
        }
        if matches!(op, "<<" | ">>" | ">>>") {
            self.tag("shift");
        }
        let a = self.expr(env, ty, d);
        let b = if matches!(op, "<<" | ">>" | ">>>") {
            self.expr(env, &Ty::Int, d)
        } else {
            self.expr(env, ty, d)
        };
        parts!["(", a, format!(" {op} "), b, ")"]
    }

    fn int_expr(&mut self, env: &mut Env, d: u32) -> Vec<Part> {
        match self.rng.below(16) {
            0..=4 => self.binary(
                env,
                &Ty::Int,
                d,
                &["+", "-", "*", "/", "%", "&", "|", "^", "<<", ">>", ">>>"],
            ),
            5 => {
                let a = self.expr(env, &Ty::Int, d);
                parts![if self.rng.chance(50) { "(-" } else { "(~" }, a, ")"]
            }
            6 => {
                self.tag("narrowing");
                let from = self.rng.pick(&[Ty::Long, Ty::Double, Ty::Float]).clone();
                let a = self.expr(env, &from, d);
                parts!["((int) ", a, ")"]
            }
            7 => {
                let from = self.rng.pick(&[Ty::Char, Ty::Short, Ty::Byte]).clone();
                let a = self.expr(env, &from, d);
                parts!["((int) ", a, ")"]
            }
            8 => {
                self.tag("string-methods");
                let s = self.expr(env, &Ty::Str, d);
                match self.rng.below(4) {
                    0 => parts!["(", s, ").length()"],
                    1 => {
                        let t = self.expr(env, &Ty::Str, d);
                        parts!["(", s, ").compareTo(", t, ")"]
                    }
                    2 => {
                        let c = self.expr(env, &Ty::Char, d);
                        parts!["(", s, ").indexOf(", c, ")"]
                    }
                    _ => parts!["(", s, ").hashCode()"],
                }
            }
            9 => {
                let a = self.expr(env, &Ty::Int, d);
                let b = self.expr(env, &Ty::Int, d);
                let f = *self.rng.pick(&["Math.min", "Math.max", "Integer.compare"]);
                parts![format!("{f}("), a, ", ", b, ")"]
            }
            10 => {
                let a = self.expr(env, &Ty::Int, d);
                parts!["Math.abs(", a, ")"]
            }
            11 if !self.enums.is_empty() => {
                let e = self.rng.below(self.enums.len());
                let v = self.expr(env, &Ty::Enum(e), d);
                if self.rng.chance(50) {
                    parts!["(", v, ").ordinal()"]
                } else {
                    parts!["(", v, ").w"]
                }
            }
            12 if self.rng.chance(50) => {
                self.tag("array-length");
                let el = self.rng.pick(&[Ty::Int, Ty::Long, Ty::Str]).clone();
                let a = self.expr(env, &Ty::Arr(Box::new(el)), d.min(1));
                parts!["(", a, ").length"]
            }
            12 => self.switch_expr(env, &Ty::Int, d),
            // Calling a function value is a call, which a leaf may not make: two static fields
            // whose lambdas call each other recurse forever.
            13 if !env.leaf => {
                self.tag("lambda-call");
                let f = self.expr(env, &Ty::IntOp, d.min(1));
                let a = self.expr(env, &Ty::Int, d);
                parts!["(", f, ").applyAsInt(", a, ")"]
            }
            // javac rejects a pattern binding under a constant-condition conditional in a static
            // field initializer when a constructor of the class returns early.
            14 if env.no_statics_of.is_none() => {
                // A pattern binding inside a conditional.
                self.tag("instanceof-pattern");
                let o = self.expr(env, &Ty::Obj, d.min(1));
                let b = self.fresh("q");
                env.locals.push(Local {
                    name: b.clone(),
                    ty: Ty::Int,
                    mutable: false,
                    boxed: true,
                });
                let then = self.expr(env, &Ty::Int, d.min(1));
                env.locals.pop();
                let els = self.expr(env, &Ty::Int, 0);
                parts![
                    "(",
                    o,
                    format!(" instanceof Integer {b} ? "),
                    then,
                    " : ",
                    els,
                    ")"
                ]
            }
            15 if !self.records.is_empty() => {
                let r = self.rng.below(self.records.len());
                let comps = self.records[r].comps.clone();
                match comps.iter().find(|c| c.ty == Ty::Int) {
                    Some(c) => {
                        let v = self.expr(env, &Ty::Record(r), d);
                        parts!["(", v, format!(").{}()", c.name)]
                    }
                    None => {
                        let v = self.expr(env, &Ty::Record(r), d);
                        let w = self.expr(env, &Ty::Record(r), d);
                        parts!["((", v, ").equals(", w, ") ? 1 : 0)"]
                    }
                }
            }
            _ => self.binary(env, &Ty::Int, d, &["+", "-", "*"]),
        }
    }

    fn long_expr(&mut self, env: &mut Env, d: u32) -> Vec<Part> {
        match self.rng.below(6) {
            0..=2 => self.binary(
                env,
                &Ty::Long,
                d,
                &["+", "-", "*", "/", "%", "&", "|", "^", "<<", ">>", ">>>"],
            ),
            3 => {
                let a = self.expr(env, &Ty::Int, d);
                parts!["((long) ", a, ")"]
            }
            4 => {
                self.tag("narrowing");
                let a = self.expr(env, &Ty::Double, d);
                parts!["((long) ", a, ")"]
            }
            _ => {
                let a = self.expr(env, &Ty::Long, d);
                parts!["Math.abs(", a, ")"]
            }
        }
    }

    fn double_expr(&mut self, env: &mut Env, d: u32) -> Vec<Part> {
        match self.rng.below(6) {
            0..=2 => self.binary(env, &Ty::Double, d, &["+", "-", "*", "/", "%"]),
            3 => {
                let from = self.rng.pick(&[Ty::Int, Ty::Long, Ty::Float]).clone();
                let a = self.expr(env, &from, d);
                parts!["((double) ", a, ")"]
            }
            4 => {
                let f = *self
                    .rng
                    .pick(&["Math.sqrt", "Math.floor", "Math.ceil", "Math.abs"]);
                let a = self.expr(env, &Ty::Double, d);
                parts![format!("{f}("), a, ")"]
            }
            _ => {
                let f = *self.rng.pick(&["Math.min", "Math.max"]);
                let a = self.expr(env, &Ty::Double, d);
                let b = self.expr(env, &Ty::Double, d);
                parts![format!("{f}("), a, ", ", b, ")"]
            }
        }
    }

    fn float_expr(&mut self, env: &mut Env, d: u32) -> Vec<Part> {
        match self.rng.below(4) {
            0..=1 => self.binary(env, &Ty::Float, d, &["+", "-", "*", "/", "%"]),
            2 => {
                self.tag("narrowing");
                let a = self.expr(env, &Ty::Double, d);
                parts!["((float) ", a, ")"]
            }
            _ => {
                let a = self.expr(env, &Ty::Int, d);
                parts!["((float) ", a, ")"]
            }
        }
    }

    fn bool_expr(&mut self, env: &mut Env, d: u32) -> Vec<Part> {
        match self.rng.below(9) {
            0..=2 => {
                let t = self
                    .rng
                    .pick(&[Ty::Int, Ty::Int, Ty::Long, Ty::Double, Ty::Char])
                    .clone();
                let op = *self.rng.pick(&["<", "<=", "==", "!=", ">", ">="]);
                let a = self.expr(env, &t, d);
                let b = self.expr(env, &t, d);
                parts!["(", a, format!(" {op} "), b, ")"]
            }
            3 => {
                let op = *self.rng.pick(&["&&", "||", "^", "&", "|"]);
                let a = self.expr(env, &Ty::Bool, d);
                let b = self.expr(env, &Ty::Bool, d);
                parts!["(", a, format!(" {op} "), b, ")"]
            }
            4 => {
                let a = self.expr(env, &Ty::Bool, d);
                parts!["(!", a, ")"]
            }
            5 => {
                self.tag("string-methods");
                let a = self.expr(env, &Ty::Str, d);
                let b = self.expr(env, &Ty::Str, d);
                parts!["(", a, ").equals(", b, ")"]
            }
            6 => {
                let o = self.expr(env, &Ty::Obj, d);
                let mut options = vec!["String".to_owned(), "Integer".to_owned()];
                options.extend((0..self.classes.len()).map(|k| self.cname(k)));
                let t = self.rng.pick(&options).clone();
                parts!["(", o, format!(" instanceof {t})")]
            }
            7 if !self.classes.is_empty() => {
                // Reference comparison is defined by identity, not by hash.
                let k = self.rng.below(self.classes.len());
                let a = self.expr(env, &Ty::Class(k), d);
                let b = self.expr(env, &Ty::Class(k), d);
                // Sibling classes are not comparable unless one side is widened.
                parts!["((Object) ", a, " == ", b, ")"]
            }
            _ => {
                let c = self.expr(env, &Ty::Char, d);
                let f = *self.rng.pick(&["Character.isDigit", "Character.isLetter"]);
                parts![format!("{f}("), c, ")"]
            }
        }
    }

    fn char_expr(&mut self, env: &mut Env, d: u32) -> Vec<Part> {
        match self.rng.below(3) {
            0 => {
                self.tag("string-methods");
                let s = self.expr(env, &Ty::Str, d);
                let i = self.expr(env, &Ty::Int, d.min(1));
                parts!["(", s, ").charAt(", i, ")"]
            }
            1 => {
                self.tag("narrowing");
                let a = self.expr(env, &Ty::Int, d);
                parts!["((char) ", a, ")"]
            }
            _ => {
                let a = self.expr(env, &Ty::Char, d);
                parts!["((char) (", a, " + 1))"]
            }
        }
    }

    fn str_expr(&mut self, env: &mut Env, d: u32) -> Vec<Part> {
        match self.rng.below(9) {
            0..=2 => {
                self.tag("string-concat");
                let t = loop {
                    let t = self.value_ty(false);
                    if t.mixable() {
                        break t;
                    }
                };
                let a = self.expr(env, &Ty::Str, d);
                let b = self.expr(env, &t, d);
                if self.rng.chance(50) {
                    parts!["(", a, " + ", b, ")"]
                } else {
                    parts!["(", b, " + ", a, ")"]
                }
            }
            // `String.valueOf(Object)` returns what `toString()` returns, null included.
            3 if !self.classes.is_empty() && self.rng.chance(30) => {
                self.tag("string-value-of-object");
                let k = self.rng.below(self.classes.len());
                let a = self.receiver(env, &Ty::Class(k), d.min(1));
                parts!["String.valueOf((Object) ", a, ")"]
            }
            3 => {
                let t = self
                    .rng
                    .pick(&[Ty::Int, Ty::Long, Ty::Double, Ty::Float, Ty::Char, Ty::Bool])
                    .clone();
                let a = self.expr(env, &t, d);
                parts!["String.valueOf(", a, ")"]
            }
            4 => {
                self.tag("string-methods");
                let s = self.expr(env, &Ty::Str, d);
                let i = self.expr(env, &Ty::Int, d.min(1));
                if self.rng.chance(50) {
                    parts!["(", s, ").substring(", i, ")"]
                } else {
                    let j = self.expr(env, &Ty::Int, d.min(1));
                    parts!["(", s, ").substring(", i, ", ", j, ")"]
                }
            }
            5 => {
                self.tag("string-builder");
                let sb = self.expr(env, &Ty::Sb, d.min(1));
                parts!["(", sb, ").toString()"]
            }
            6 => {
                self.tag("string-methods");
                let s = self.expr(env, &Ty::Str, d);
                match self.rng.below(4) {
                    0 => parts!["(", s, ").trim()"],
                    1 => {
                        let n = self.expr(env, &Ty::Int, 0);
                        parts!["(", s, ").repeat(", n, " & 3)"]
                    }
                    2 => parts!["(", s, ").replace('a', 'b')"],
                    _ => {
                        let t = self.expr(env, &Ty::Str, d);
                        parts!["(", s, ").concat(", t, ")"]
                    }
                }
            }
            7 if !self.enums.is_empty() => {
                let e = self.rng.below(self.enums.len());
                let v = self.expr(env, &Ty::Enum(e), d);
                parts!["(", v, ").name()"]
            }
            8 if !self.records.is_empty() => {
                let r = self.rng.below(self.records.len());
                let v = self.expr(env, &Ty::Record(r), d);
                parts!["(", v, ").toString()"]
            }
            _ => self.switch_expr(env, &Ty::Str, d),
        }
    }

    fn obj_expr(&mut self, env: &mut Env, d: u32) -> Vec<Part> {
        // Every `Object` expression has static type `Object`, so any pattern or cast applies.
        let t = match self.rng.below(7) {
            0 => Ty::Int,
            1 => Ty::Str,
            2 if !self.classes.is_empty() => Ty::Class(self.rng.below(self.classes.len())),
            3 if !self.records.is_empty() => Ty::Record(self.rng.below(self.records.len())),
            4 if !self.enums.is_empty() => Ty::Enum(self.rng.below(self.enums.len())),
            5 => Ty::Long,
            _ => Ty::Char,
        };
        let e = self.expr(env, &t, d);
        parts!["((Object) ", e, ")"]
    }

    fn switch_expr(&mut self, env: &mut Env, ty: &Ty, d: u32) -> Vec<Part> {
        let d = d.min(1);
        match self
            .rng
            .weighted(&[3, 2, if self.enums.is_empty() { 0 } else { 2 }, 3])
        {
            0 => {
                self.tag("switch-expr");
                let sel = self.expr(env, &Ty::Int, d);
                let n = self.rng.range(1, 3) as usize;
                let labels = self.distinct_ints(n);
                let mut p = parts!["(switch (", sel, ") {", Part::In];
                for l in labels {
                    p.extend(self.arm(env, &format!("case {l}"), Some(ty)));
                }
                p.extend(self.arm(env, "default", Some(ty)));
                p.extend(parts![Part::Out, Part::Nl, "})"]);
                p
            }
            1 => {
                self.tag("switch-expr");
                self.tag("switch-string");
                let sel = self.expr(env, &Ty::Str, d);
                let mut p = parts!["(switch (", sel, ") {", Part::In];
                let a = *self.rng.pick(STR_LITS);
                p.extend(self.arm(env, &format!("case {a}"), Some(ty)));
                p.extend(self.arm(env, "default", Some(ty)));
                p.extend(parts![Part::Out, Part::Nl, "})"]);
                p
            }
            2 => {
                self.tag("switch-expr");
                self.tag("switch-enum");
                let e = self.rng.below(self.enums.len());
                let sel = self.expr(env, &Ty::Enum(e), d);
                let mut p = parts!["(switch (", sel, ") {", Part::In];
                // Exhaustive without `default`, or with one.
                let consts = self.enums[e].consts.clone();
                let all = self.rng.chance(50);
                let take = if all { consts.len() } else { 1 };
                for c in consts.iter().take(take) {
                    p.extend(self.arm(env, &format!("case {c}"), Some(ty)));
                }
                if !all {
                    p.extend(self.arm(env, "default", Some(ty)));
                }
                p.extend(parts![Part::Out, Part::Nl, "})"]);
                p
            }
            _ => {
                self.tag("switch-pattern-expr");
                let sel = self.expr(env, &Ty::Obj, d);
                let mut p = parts!["(switch (", sel, ") {", Part::In];
                p.extend(self.pattern_arms(env, Some(ty)));
                p.extend(parts![Part::Out, Part::Nl, "})"]);
                p
            }
        }
    }

    /// A lambda, method reference or anonymous class implementing `IntUnaryOperator`.
    fn int_op(&mut self, env: &mut Env) -> NodeId {
        let p = self.int_op_parts(env);
        self.t.add(
            Kind::Expr {
                ty: "IntUnaryOperator".into(),
                lit: self.lit(&Ty::IntOp),
            },
            p,
        )
    }

    fn int_op_parts(&mut self, env: &mut Env) -> Vec<Part> {
        // `andThen` is left out: the library lacks `IntUnaryOperator`'s default methods.
        match self.rng.below(4) {
            0 => {
                self.tag("method-ref");
                parts![format!(
                    "(IntUnaryOperator) {}",
                    self.rng.pick(&[
                        "Math::abs",
                        "Integer::reverse",
                        "Integer::bitCount",
                        "Math::negateExact"
                    ])
                )]
            }
            _ => {
                self.tag("lambda");
                let mut lenv = env.leaf();
                let x = self.fresh("x");
                lenv.locals.push(Local {
                    name: x.clone(),
                    ty: Ty::Int,
                    mutable: false,
                    boxed: false,
                });
                let e = self.expr(&mut lenv, &Ty::Int, 2);
                parts![format!("(IntUnaryOperator) ({x} -> "), e, ")"]
            }
        }
    }

    fn iface_value(&mut self, env: &mut Env, i: usize) -> NodeId {
        let p = self.iface_parts(env, i);
        self.t.add(
            Kind::Expr {
                ty: self.ifaces[i].name.clone(),
                lit: self.lit(&Ty::Iface(i)),
            },
            p,
        )
    }

    /// A lambda, an anonymous class or an instance of a class implementing interface `i`.
    fn iface_parts(&mut self, env: &mut Env, i: usize) -> Vec<Part> {
        let slot = self
            .slots
            .iter()
            .position(|s| s.root == Root::Iface(i) && !s.has_default)
            .expect("every interface has an abstract method");
        let name = self.ifaces[i].name.clone();
        let mname = self.slots[slot].name.clone();
        match self.rng.below(4) {
            0 => {
                self.tag("lambda");
                let mut lenv = env.leaf();
                let x = self.fresh("x");
                lenv.locals.push(Local {
                    name: x.clone(),
                    ty: Ty::Int,
                    mutable: false,
                    boxed: false,
                });
                let e = self.expr(&mut lenv, &Ty::Int, 2);
                parts![format!("(({name}) ({x} -> "), e, "))"]
            }
            1 => {
                self.tag("anonymous-class");
                self.seen.alloc = true;
                let mut lenv = env.leaf();
                let x = self.fresh("x");
                lenv.locals.push(Local {
                    name: x.clone(),
                    ty: Ty::Int,
                    mutable: true,
                    boxed: false,
                });
                let s = self.stmt_leaf(&mut lenv);
                let e = self.expr(&mut lenv, &Ty::Int, 2);
                parts![
                    format!("new {name}() {{ public int {mname}(int {x}) {{ "),
                    s,
                    " return ",
                    e,
                    "; } }"
                ]
            }
            _ => self.literal(env, &Ty::Iface(i)),
        }
    }

    /// A statement for a leaf body: no calls, no loops.
    fn stmt_leaf(&mut self, env: &mut Env) -> NodeId {
        if self.rng.chance(50) {
            self.mix_stmt(env)
        } else {
            self.assign_stmt(env)
        }
    }

    /// A call returning `ret` (any type when `None`), or `None` if no callee fits.
    fn call_any(&mut self, env: &mut Env, ret: Option<&Ty>) -> Option<NodeId> {
        if env.leaf {
            return None;
        }
        enum Callee {
            Static(usize),
            Virtual(usize),
            Rec(usize),
            Super(usize),
        }
        let fits = |r: &Option<Ty>| match ret {
            None => true,
            Some(t) => r.as_ref() == Some(t),
        };
        let mut options: Vec<Callee> = Vec::new();
        for (m, meth) in self.methods.iter().enumerate() {
            if meth.level < env.level && fits(&meth.ret) && env.can_afford(meth.cost) {
                options.push(Callee::Static(m));
            }
        }
        for (s, slot) in self.slots.iter().enumerate() {
            if slot.level < env.level && fits(&slot.ret) && env.can_afford(slot.cost) {
                options.push(Callee::Virtual(s));
            }
        }
        // A self-call in a loop would run once per iteration, past the 2^6 the cost assumes.
        if let Some((m, left)) = env.rec
            && left > 0
            && env.mult == 1
            && fits(&Some(Ty::Int))
        {
            options.push(Callee::Rec(m));
        }
        if let Some(s) = env.super_slot
            && fits(&self.slots[s].ret)
        {
            options.push(Callee::Super(s));
        }
        if options.is_empty() {
            return None;
        }
        self.seen.call = true;
        let pick = self.rng.below(options.len());
        let p = match options.swap_remove(pick) {
            Callee::Static(m) => {
                self.tag("call-static");
                let cost = self.methods[m].cost;
                env.charge(cost);
                let owner = self.methods[m]
                    .owner
                    .map_or("Main".to_owned(), |k| self.cname(k));
                if self.methods[m].owner.is_some() {
                    self.tag("call-static-on-class");
                }
                let mut p = parts![format!("{owner}.{}(", self.methods[m].name)];
                p.extend(self.static_args(env, m));
                p.push(Part::from(")"));
                p
            }
            Callee::Rec(m) => {
                if let Some((_, left)) = env.rec.as_mut() {
                    *left -= 1;
                }
                let d = env.locals[0].name.clone();
                let x = self.expr(env, &Ty::Int, 1);
                parts![
                    format!("{}(", self.methods[m].name),
                    format!("{d} - 1, "),
                    x,
                    ")"
                ]
            }
            Callee::Super(s) => {
                self.tag("call-super");
                let mut p = parts![format!("super.{}(", self.slots[s].name)];
                p.extend(self.args(env, &self.slots[s].params.clone()));
                p.push(Part::from(")"));
                p
            }
            Callee::Virtual(s) => {
                let cost = self.slots[s].cost;
                env.charge(cost);
                let recv_ty = match self.slots[s].root {
                    Root::Iface(i) => {
                        self.tag("call-interface");
                        let impls = self.concrete_of(&Ty::Iface(i)).len();
                        self.tag(if impls > 1 {
                            "call-interface-multi"
                        } else {
                            "call-interface-mono"
                        });
                        if self.slots[s].has_default {
                            self.tag("call-default-method");
                        }
                        Ty::Iface(i)
                    }
                    Root::Class(r) => {
                        let subs: Vec<usize> = (0..self.classes.len())
                            .filter(|&j| self.is_ancestor_or_self(r, j))
                            .collect();
                        let k = *self.rng.pick(&subs);
                        self.tag(if self.slots[s].impls.len() > 1 {
                            "call-virtual-multi"
                        } else {
                            "call-virtual-mono"
                        });
                        Ty::Class(k)
                    }
                };
                let this_ok = env.this_ty.as_ref().is_some_and(|t| self.has_slot(t, s));
                let recv = if this_ok && self.rng.chance(40) {
                    self.t.plain(parts!["this"])
                } else {
                    self.receiver(env, &recv_ty, 1)
                };
                let mut p = parts!["(", recv, format!(").{}(", self.slots[s].name)];
                p.extend(self.args(env, &self.slots[s].params.clone()));
                p.push(Part::from(")"));
                p
            }
        };
        let ty_name = ret.map_or("void".to_owned(), |t| self.jname(t));
        let lit = ret.map_or(String::new(), |t| self.lit(t));
        if ret.is_some() {
            Some(self.t.add(Kind::Expr { ty: ty_name, lit }, p))
        } else {
            Some(self.t.plain(p))
        }
    }

    /// The object a field read or call goes through. Half the time it is a new object, so the
    /// access mostly succeeds; otherwise any expression, which may be null.
    fn receiver(&mut self, env: &mut Env, ty: &Ty, d: u32) -> NodeId {
        let concrete: Vec<usize> = self
            .concrete_of(ty)
            .into_iter()
            .filter(|&j| {
                self.classes[j].ctor_level < env.level && env.can_afford(self.classes[j].ctor_cost)
            })
            .collect();
        if env.leaf || concrete.is_empty() || self.rng.chance(50) {
            return self.expr(env, ty, d);
        }
        self.seen.alloc = true;
        let j = *self.rng.pick(&concrete);
        env.charge(self.classes[j].ctor_cost);
        let lit = self.lit(ty);
        self.t.add(
            Kind::Expr {
                ty: self.jname(ty),
                lit,
            },
            parts![format!("new {}({})", self.cname(j), self.rng.range(-3, 9))],
        )
    }

    fn static_args(&mut self, env: &mut Env, m: usize) -> Vec<Part> {
        if self.methods[m].recursive {
            let depth = self.rng.range(0, 5);
            let dn = self.t.add(Kind::Num { min: 0 }, parts![depth.to_string()]);
            let x = self.expr(env, &Ty::Int, 1);
            parts![dn, ", ", x]
        } else {
            self.call_args(env, m, false)
        }
    }

    /// Arguments to static method `m`, as literals when `literal`. A varargs method takes its
    /// trailing elements spread, none at all, or as one array.
    fn call_args(&mut self, env: &mut Env, m: usize, literal: bool) -> Vec<Part> {
        let mut params = self.methods[m].params.clone();
        if !self.methods[m].varargs {
            return self.some_args(env, &params, literal);
        }
        let Some(Ty::Arr(el)) = params.pop() else {
            unreachable!("a varargs method ends in an array")
        };
        let mut p = self.some_args(env, &params, literal);
        let sep = |p: &mut Vec<Part>| {
            if !p.is_empty() {
                p.push(Part::from(", "));
            }
        };
        if self.rng.chance(20) {
            self.tag("varargs-array");
            sep(&mut p);
            p.extend(self.some_args(env, &[Ty::Arr(el)], literal));
            return p;
        }
        let n = self.rng.range(0, 3);
        self.tag(if n == 0 {
            "varargs-empty"
        } else {
            "varargs-spread"
        });
        for _ in 0..n {
            sep(&mut p);
            let ty = if *el == Ty::Obj && self.rng.chance(60) {
                self.tag("varargs-boxing");
                self.rng
                    .pick(&[Ty::Int, Ty::Long, Ty::Double, Ty::Char, Ty::Bool])
                    .clone()
            } else {
                (*el).clone()
            };
            let e = self.some_args(env, &[ty], literal);
            // One reference argument could be read as the array itself, so it is cast.
            if n == 1 && el.is_ref() {
                p.push(Part::from(format!("({}) (", self.jname(&el))));
                p.extend(e);
                p.push(Part::from(")"));
            } else {
                p.extend(e);
            }
        }
        p
    }

    fn some_args(&mut self, env: &mut Env, params: &[Ty], literal: bool) -> Vec<Part> {
        if literal {
            self.driver_args(env, params)
        } else {
            self.args(env, params)
        }
    }

    /// Guarded calls from the end of `main`: one to each static method, and slots on a new object
    /// of each concrete class, as far as the budget goes. Random statements reach
    /// few methods, because a call only goes to a lower level.
    fn driver_stmts(&mut self, env: &mut Env) -> Vec<NodeId> {
        enum Call {
            Static(usize),
            Object(usize),
        }
        let mut calls: Vec<Call> = (0..self.methods.len()).map(Call::Static).collect();
        calls.extend(
            (0..self.classes.len())
                .filter(|&j| !self.classes[j].is_abstract)
                .map(Call::Object),
        );
        for i in (1..calls.len()).rev() {
            let j = self.rng.below(i + 1);
            calls.swap(i, j);
        }
        let mut out = Vec::new();
        for c in calls {
            let mut p = match c {
                Call::Static(m) => {
                    if !env.can_afford(self.methods[m].cost) {
                        continue;
                    }
                    env.charge(self.methods[m].cost);
                    let owner = self.methods[m]
                        .owner
                        .map_or("Main".to_owned(), |k| self.cname(k));
                    let mut call = parts![format!("{owner}.{}(", self.methods[m].name)];
                    if self.methods[m].recursive {
                        call.extend(self.static_args(env, m));
                    } else {
                        call.extend(self.call_args(env, m, true));
                    }
                    call.push(Part::from(")"));
                    self.mixed_call(call, self.methods[m].ret.clone())
                }
                Call::Object(j) => {
                    if !env.can_afford(self.classes[j].ctor_cost) {
                        continue;
                    }
                    env.charge(self.classes[j].ctor_cost);
                    let o = self.fresh("o");
                    let mut p = parts![format!(
                        "{} {o} = new {}({}); ",
                        self.cname(j),
                        self.cname(j),
                        self.rng.range(-3, 9)
                    )];
                    // Every slot the class implements itself, then one it inherits.
                    let mut chosen: Vec<usize> = (0..self.slots.len())
                        .filter(|&s| self.slots[s].impls.contains(&j))
                        .collect();
                    let inherited: Vec<usize> = (0..self.slots.len())
                        .filter(|&s| self.has_slot(&Ty::Class(j), s) && !chosen.contains(&s))
                        .collect();
                    if !inherited.is_empty() {
                        chosen.push(*self.rng.pick(&inherited));
                    }
                    for s in chosen {
                        if !env.can_afford(self.slots[s].cost) {
                            continue;
                        }
                        env.charge(self.slots[s].cost);
                        let mut call = parts![format!("{o}.{}(", self.slots[s].name)];
                        call.extend(self.driver_args(env, &self.slots[s].params.clone()));
                        call.push(Part::from(")"));
                        let e = self.fresh("e");
                        p.push(Part::from("try { "));
                        p.extend(self.mixed_call(call, self.slots[s].ret.clone()));
                        p.push(Part::from(format!(
                            " }} catch (Throwable {e}) {{ Main.ex({e}); }} "
                        )));
                    }
                    p
                }
            };
            let e = self.fresh("e");
            let mut line = parts!["try { "];
            line.append(&mut p);
            line.push(Part::from(format!(
                " }} catch (Throwable {e}) {{ Main.ex({e}); }}"
            )));
            out.push(self.t.line(line));
        }
        out
    }

    /// Literal arguments, so the call itself is what runs.
    fn driver_args(&mut self, env: &mut Env, params: &[Ty]) -> Vec<Part> {
        let mut p = Vec::new();
        for (i, ty) in params.iter().enumerate() {
            if i > 0 {
                p.push(Part::from(", "));
            }
            let lit = self.lit(ty);
            let v = self.literal(env, ty);
            let n = self.t.add(
                Kind::Expr {
                    ty: self.jname(ty),
                    lit,
                },
                v,
            );
            p.push(Part::Child(n));
        }
        p
    }

    /// `call;`, or `Main.mix(call);` when the result can be mixed.
    fn mixed_call(&mut self, call: Vec<Part>, ret: Option<Ty>) -> Vec<Part> {
        let mut p = Vec::new();
        if ret.as_ref().is_some_and(Ty::mixable) {
            p.push(Part::from("Main.mix("));
            p.extend(call);
            p.push(Part::from(");"));
        } else {
            p.extend(call);
            p.push(Part::from(";"));
        }
        p
    }

    fn args(&mut self, env: &mut Env, params: &[Ty]) -> Vec<Part> {
        let mut p = Vec::new();
        for (i, ty) in params.iter().enumerate() {
            if i > 0 {
                p.push(Part::from(", "));
            }
            let e = match ty {
                Ty::Iface(k) if self.rng.chance(30) => self.iface_value(env, *k),
                _ => self.expr(env, ty, 1),
            };
            p.push(Part::Child(e));
        }
        p
    }

    /// Tags classes whose static initializers reach each other in a cycle.
    fn tag_init_cycles(&mut self) {
        let n = self.classes.len();
        for start in 0..n {
            let mut seen = vec![false; n];
            let mut stack = self.classes[start].init_refs.clone();
            while let Some(k) = stack.pop() {
                if k == start {
                    self.tag("init-cycle");
                    break;
                }
                if !seen[k] {
                    seen[k] = true;
                    stack.extend(self.classes[k].init_refs.iter().copied());
                    // A subclass initializes its parent first.
                    if let Some(p) = self.classes[k].parent {
                        stack.push(p);
                    }
                }
            }
        }
    }
}

/// Members of `Main` that every program has.
const MAIN_HELPERS: &str = r#"static long ck;
static boolean yes() { return ck != 3; }
static int id(int v) { return v; }
static void mix(long v) { ck = ck * 31 + v; ck ^= ck >>> 17; }
static void mix(double v) { mix(Double.doubleToLongBits(v)); }
static void mix(boolean v) { mix(v ? 1L : 2L); }
static void mix(String s) { mix(s == null ? -1L : (long) s.hashCode()); }
static void mix(Object o) { mix(o == null ? "null" : o.toString()); }
static String cut(String s) { return s == null || s.length() <= 64 ? s : s.substring(0, 64); }
static void cut(StringBuilder b) { if (b.length() > 64) b.setLength(32); }
static void lib(RuntimeException e) { String n = e instanceof IndexOutOfBoundsException ? "IndexOutOfBoundsException" : e instanceof NullPointerException ? "NullPointerException" : e instanceof UnsupportedOperationException ? "UnsupportedOperationException" : "NoSuchElementException"; System.out.println("lib " + n); mix(n); }
static void p(int n) { System.out.println("p" + n + " " + ck); }
static void ex(Throwable e) { System.out.println("caught " + e.getClass().getName()); mix(e.getClass().getName()); for (Throwable s : e.getSuppressed()) { System.out.println("suppressed " + s.getClass().getName()); mix(s.getClass().getName()); } }
static final class Res implements AutoCloseable { final int id, fail; Res(int id, int fail) { this.id = id; this.fail = fail; System.out.println("open " + id); mix(id); if (fail == 1) throw new IllegalStateException(); } public void close() { System.out.println("close " + id); mix(-id); if (fail == 2) throw new IllegalArgumentException(); if (fail == 3) throw new UnsupportedOperationException(); } }"#;

/// The status-page row (`tests/status/features.toml`) each coverage tag's construct depends on.
/// `None` marks library calls, which the library parity suite covers rather than a language row.
pub const TAG_ROWS: &[(&str, Option<&str>)] = &[
    ("alloc-local", Some("Classes and objects")),
    (
        "anonymous-class",
        Some("Inner, local and anonymous classes"),
    ),
    ("array-alias", Some("Arrays")),
    ("array-guarded-index", Some("Arrays")),
    ("local-slot-shuffle", Some("Arrays")),
    ("array-index-unmasked", Some("Implicit runtime exceptions")),
    ("array-length", Some("Arrays")),
    ("array-multi-dim", Some("Arrays")),
    ("array-negative-size", Some("Implicit runtime exceptions")),
    ("array-reassign", Some("Arrays")),
    ("array-store", Some("Arrays")),
    ("array-store-covariant", Some("Implicit runtime exceptions")),
    ("assign-diamond", Some("Control flow")),
    ("call-default-method", Some("Interfaces")),
    ("call-interface", Some("Interfaces")),
    ("call-interface-mono", Some("Interfaces")),
    ("call-interface-multi", Some("Interfaces")),
    ("call-static", Some("Classes and objects")),
    ("call-static-on-class", Some("Classes and objects")),
    ("call-super", Some("Inheritance and virtual dispatch")),
    (
        "call-virtual-mono",
        Some("Inheritance and virtual dispatch"),
    ),
    (
        "call-virtual-multi",
        Some("Inheritance and virtual dispatch"),
    ),
    ("cast", Some("Implicit runtime exceptions")),
    ("division", Some("Integer arithmetic and conversions")),
    ("enum", Some("Enums")),
    ("escape-on-one-path", Some("Classes and objects")),
    ("escape-store", Some("Classes and objects")),
    ("escape-this", Some("Classes and objects")),
    ("exit-call", Some("Exit status")),
    ("field-instance-read", Some("Classes and objects")),
    ("field-read-around-call", Some("Classes and objects")),
    ("field-write-own", Some("Classes and objects")),
    ("field-static-read-own", Some("Classes and objects")),
    ("field-read-in-loop", Some("Classes and objects")),
    ("field-static-read", Some("Classes and objects")),
    ("field-write", Some("Classes and objects")),
    ("field-write-in-loop", Some("Classes and objects")),
    ("finally", Some("`try`, `catch` and `finally`")),
    ("fp-edge", Some("Floating-point arithmetic")),
    ("init-cycle", Some("Class initialization")),
    ("init-publishes-instance", Some("Class initialization")),
    ("init-reads-subclass", Some("Class initialization")),
    ("init-throws", Some("Class initialization")),
    ("init-use", Some("Class initialization")),
    ("instanceof-pattern", Some("`instanceof` patterns")),
    ("int-edge", Some("Integer arithmetic and conversions")),
    ("interface-constant", Some("Interfaces")),
    ("lambda", Some("Lambdas and method references")),
    ("lambda-call", Some("Lambdas and method references")),
    ("loop-do", Some("Control flow")),
    ("loop-for", Some("Control flow")),
    ("loop-foreach", Some("Enhanced `for`")),
    ("loop-while", Some("Control flow")),
    ("method-ref", Some("Lambdas and method references")),
    ("multi-catch", Some("Multi-catch")),
    ("narrowing", Some("Integer arithmetic and conversions")),
    ("nested-class", Some("Inner, local and anonymous classes")),
    ("record", Some("Records")),
    ("remainder", Some("Integer arithmetic and conversions")),
    ("recursion", Some("Control flow")),
    ("rethrow", Some("`try`, `catch` and `finally`")),
    ("shift", Some("Integer arithmetic and conversions")),
    ("string-builder", None),
    ("string-concat", Some("String concatenation")),
    ("string-value-of-object", Some("String concatenation")),
    ("to-string-null", Some("Classes and objects")),
    ("string-methods", None),
    ("switch-case-null", Some("Pattern `switch`")),
    ("switch-enum", Some("`switch` on enums without patterns")),
    ("switch-expr", Some("Control flow")),
    ("switch-guard", Some("Pattern `switch`")),
    ("switch-pattern-expr", Some("Pattern `switch`")),
    ("switch-pattern-stmt", Some("Pattern `switch`")),
    ("switch-qualified-enum-label", Some("Pattern `switch`")),
    ("switch-record-pattern", Some("Record patterns")),
    ("switch-stmt-arrow", Some("Control flow")),
    ("switch-stmt-old", Some("Control flow")),
    ("switch-string", Some("`switch` on strings")),
    ("throw", Some("Exceptions")),
    ("try", Some("`try`, `catch` and `finally`")),
    ("try-around-alloc", Some("`try`, `catch` and `finally`")),
    ("try-around-arith", Some("`try`, `catch` and `finally`")),
    ("try-around-call", Some("`try`, `catch` and `finally`")),
    ("try-nested", Some("`try`, `catch` and `finally`")),
    ("uncaught-end", Some("Uncaught exceptions")),
    ("unguarded-stmt", Some("Uncaught exceptions")),
    ("label-block", Some("Control flow")),
    ("label-break", Some("Control flow")),
    ("label-continue", Some("Control flow")),
    ("label-jump-out-of-loop", Some("Control flow")),
    ("label-loop", Some("Control flow")),
    ("local-class", Some("Inner, local and anonymous classes")),
    (
        "local-class-captures",
        Some("Inner, local and anonymous classes"),
    ),
    (
        "local-class-interface",
        Some("Inner, local and anonymous classes"),
    ),
    ("local-record", Some("Records")),
    ("twr", Some("`try`-with-resources")),
    ("twr-caught", Some("`try`-with-resources")),
    ("twr-close-throws", Some("`try`-with-resources")),
    ("twr-existing-variable", Some("`try`-with-resources")),
    ("twr-maybe-null", Some("`try`-with-resources")),
    ("twr-multi", Some("`try`-with-resources")),
    ("twr-open-throws", Some("`try`-with-resources")),
    ("var", Some("`var`")),
    ("gen-array-store-join", Some("Implicit runtime exceptions")),
    ("gen-boxed", Some("Boxing")),
    ("gen-boxed-identity", Some("Boxing")),
    ("gen-bounded", Some("Generics")),
    ("gen-box", Some("Generics")),
    ("gen-bridge", Some("Generics")),
    ("gen-comparable", Some("Generics")),
    ("gen-join-cast", Some("Implicit runtime exceptions")),
    ("gen-loop-carried", Some("Implicit runtime exceptions")),
    ("gen-null-edge", Some("Implicit runtime exceptions")),
    ("gen-pick", Some("Generics")),
    ("gen-pollution", Some("Generics")),
    ("gen-sibling-join", Some("Implicit runtime exceptions")),
    ("gen-wildcard", Some("Generics")),
    ("coll-deque", None),
    ("coll-field", None),
    ("coll-foreach", Some("Enhanced `for`")),
    ("coll-hash-sum", None),
    ("coll-iterator-remove", None),
    ("coll-lambda", Some("Lambdas and method references")),
    ("coll-list", None),
    ("coll-map", None),
    ("coll-read-in-expr", None),
    ("coll-reassign", None),
    ("coll-remove-index", None),
    ("coll-remove-object", None),
    ("coll-set", None),
    ("coll-sort", None),
    ("coll-to-string", None),
    ("coll-unbox", Some("Boxing")),
    ("coll-unmodifiable", None),
    ("coll-unordered", None),
    ("varargs", Some("Varargs")),
    ("varargs-array", Some("Varargs")),
    ("varargs-boxing", Some("Varargs")),
    ("varargs-empty", Some("Varargs")),
    ("varargs-spread", Some("Varargs")),
];

/// The name in a local's assignment target.
fn target_name(target: &[Part]) -> String {
    match target {
        [Part::Text(name)] => name.clone(),
        other => unreachable!("a local's target is its name, not {other:?}"),
    }
}

/// SHA-256 of the sources of seeds 0 to 9 at both sizes, for [`GENERATOR_VERSION`].
#[cfg(test)]
const GOLDEN: &str = "197662a01041a102baf76415e9509fa6bbc029f738f0ecd16debd2b903960c3a";

#[cfg(test)]
mod tests {
    use super::*;

    /// A change to any seed's program must come with a new [`GENERATOR_VERSION`], so that a
    /// failure report's `(version, seed)` names one program.
    /// Every construct the generator emits names a status row, and every named row exists and
    /// is `supported` or `partial`, so a row that changes cannot leave the generator emitting it
    /// unnoticed.
    #[test]
    fn constructs_name_supported_rows() {
        let features = include_str!("../../../tests/status/features.toml");
        let mut rows = BTreeMap::new();
        let mut name = None;
        for line in features.lines() {
            if let Some(v) = line.strip_prefix("name = ") {
                name = Some(v.trim_matches('"'));
            } else if let Some(v) = line.strip_prefix("status = ") {
                rows.insert(
                    name.take().expect("a status follows a name"),
                    v.trim_matches('"'),
                );
            }
        }
        let table: BTreeMap<&str, Option<&str>> = TAG_ROWS.iter().copied().collect();
        for (tag, row) in &table {
            if let Some(row) = row {
                let status = rows
                    .get(row)
                    .unwrap_or_else(|| panic!("tag {tag}: no status row {row:?}"));
                assert!(
                    matches!(*status, "supported" | "partial"),
                    "tag {tag}: row {row:?} is {status}"
                );
            }
        }
        let mut emitted = std::collections::BTreeSet::new();
        for size in [Size::small(), Size::full()] {
            for seed in 0..300 {
                for tag in generate(seed, &size, None).tags.keys() {
                    assert!(
                        table.contains_key(tag),
                        "seed {seed} emits tag {tag}, which TAG_ROWS lacks"
                    );
                    emitted.insert(*tag);
                }
            }
        }
        let unused: Vec<_> = table.keys().filter(|t| !emitted.contains(*t)).collect();
        assert!(
            unused.is_empty(),
            "TAG_ROWS names tags no program emits: {unused:?}"
        );
    }

    #[test]
    fn output_is_pinned_to_the_version() {
        use sha2::{Digest, Sha256};
        let mut h = Sha256::new();
        for size in [Size::small(), Size::full()] {
            for seed in 0..10 {
                h.update(generate(seed, &size, None).source().as_bytes());
            }
        }
        let got: String = h.finalize().iter().map(|b| format!("{b:02x}")).collect();
        assert_eq!(
            got, GOLDEN,
            "the generator's output changed: bump GENERATOR_VERSION and set GOLDEN to the new hash"
        );
    }

    /// An interface's default method never publishes `this` to the `Object` holder, which
    /// `Main.mix` prints: `this` may be a lambda or a class without `toString`, whose default
    /// `toString` carries an identity hash. Seeds 1005949 and 1045083 did so before.
    #[test]
    fn interfaces_publish_no_this_to_object() {
        let mut programs = vec![(1_005_949, Size::full()), (1_045_083, Size::full())];
        for seed in 0..300 {
            programs.push((seed, Size::small()));
            programs.push((seed, Size::full()));
        }
        let mut interfaces = 0;
        for (seed, size) in programs {
            let source = generate(seed, &size, None).source();
            let mut in_interface = false;
            for line in source.lines() {
                if line.starts_with("interface ") {
                    in_interface = true;
                    interfaces += 1;
                } else if line == "}" {
                    in_interface = false;
                }
                assert!(
                    !(in_interface && line.contains("Main.hO = this;")),
                    "seed {seed}: an interface publishes this to Main.hO: {line}"
                );
            }
        }
        assert!(interfaces > 0, "no program declared an interface");
    }

    #[test]
    fn same_seed_same_program() {
        let a = generate(7, &Size::full(), None).source();
        let b = generate(7, &Size::full(), None).source();
        assert_eq!(a, b);
        assert_ne!(a, generate(8, &Size::full(), None).source());
    }
}

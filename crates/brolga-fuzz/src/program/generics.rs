//! Generic code, and values whose class the compiler can only bound after a join.
//!
//! Type-fact statements send a value through a join whose edges carry different classes, a
//! loop-carried local, a null edge, or a boxed `valueOf` result, and then into a cast, an
//! `instanceof` or a reference array store. Generic statements reach the same operations
//! through erasure: the casts javac inserts after an erased call, bridge methods, bounded type
//! parameters, and heap pollution through a raw type, which fails at a cast the source does not
//! contain.
//!
//! Each statement sits in a `try` that catches `ClassCastException`, `ArrayStoreException` and
//! `NullPointerException`, whose class names `Main.ex` prints. Only classes, strings and boxed
//! numbers are mixed, since their `toString` is pinned. Two boxes are compared with `==` only
//! inside the range JLS 5.1.7 caches.

use super::*;

/// Generic helpers every program carries in `Main`.
pub(super) const GENERIC_HELPERS: &str = r#"static <T> T pick(boolean c, T a, T b) { return c ? a : b; }
static int tick;
static boolean flip() { return (++tick & 1) != 0; }
@SuppressWarnings("unchecked") static <T> T launder(Object o) { return (T) o; }
static <T extends Comparable<T>> T max(T a, T b) { return a.compareTo(b) >= 0 ? a : b; }
@SuppressWarnings({"unchecked", "rawtypes"}) static void pollute(Box b, Object o) { b.set(o); }
static long total(Box<? extends Number> b) { Number n = b.get(); return n == null ? 0 : n.longValue(); }
static void fill(Box<? super Integer> b, int v) { b.set(v); }
static final class Box<T> { T v; Box(T v) { this.v = v; } T get() { return v; } void set(T v) { this.v = v; } }
static class Cell<T> { T v; T get() { return v; } }
static final class IntCell extends Cell<Integer> { @Override Integer get() { return v == null ? -1 : v; } }
interface Src<T> { T get(); }"#;

const CATCH: &str =
    "catch (ClassCastException | ArrayStoreException | NullPointerException e) { Main.ex(e); }";

impl Gen {
    /// A class whose relatives make useful join edges, and the classes those edges may carry:
    /// itself, its ancestors, its siblings and its descendants.
    fn class_family(&mut self) -> Option<(usize, Vec<usize>)> {
        if self.classes.is_empty() {
            return None;
        }
        let k = self.rng.below(self.classes.len());
        let root = {
            let mut r = k;
            while let Some(p) = self.classes[r].parent {
                r = p;
            }
            r
        };
        let family: Vec<usize> = (0..self.classes.len())
            .filter(|&j| self.is_ancestor_or_self(root, j))
            .collect();
        Some((k, family))
    }

    /// An expression of static type `Object` for one join edge: a class instance, a string, a
    /// boxed number or null.
    fn edge(&mut self, env: &mut Env, family: &[usize]) -> Vec<Part> {
        match self.rng.weighted(&[6, 1, 2, 1]) {
            0 if !family.is_empty() => {
                let j = *self.rng.pick(family);
                let mut p = parts!["(Object) "];
                p.extend(self.literal(env, &Ty::Class(j)));
                p
            }
            1 => parts![format!("(Object) {}", self.rng.pick(STR_LITS))],
            2 => self.boxed_edge(env),
            _ => {
                self.tag("gen-null-edge");
                parts!["(Object) null"]
            }
        }
    }

    /// A boxed number as `Object`, often from the `valueOf` cache.
    fn boxed_edge(&mut self, env: &mut Env) -> Vec<Part> {
        self.tag("gen-boxed");
        match self.rng.below(4) {
            0 => parts![format!(
                "(Object) Integer.valueOf({})",
                self.rng.range(-128, 127)
            )],
            1 => {
                let e = self.expr(env, &Ty::Int, 1);
                parts!["(Object) Integer.valueOf(", e, ")"]
            }
            2 => parts![format!(
                "(Object) Long.valueOf({}L)",
                self.rng.range(-128, 127)
            )],
            _ => parts![format!(
                "(Object) Short.valueOf((short) {})",
                self.rng.range(-128, 127)
            )],
        }
    }

    /// A cast target for a value that came from `family`'s edges.
    fn cast_target(&mut self, family: &[usize]) -> String {
        match self.rng.weighted(&[6, 1, 2, 1]) {
            0 if !family.is_empty() => {
                let j = *self.rng.pick(family);
                self.cname(j)
            }
            1 => "String".into(),
            2 => (*self
                .rng
                .pick(&["Integer", "Number", "Long", "Comparable<?>"]))
            .into(),
            _ => "Object".into(),
        }
    }

    /// `Main.mix` of a value of static type `target`. A `Comparable<?>` is mixed by identity
    /// with null only, since its class is unknown.
    fn mix_as(&self, target: &str, v: &str) -> String {
        if target.starts_with("Comparable") {
            format!("Main.mix({v} == null);")
        } else {
            format!("Main.mix({v});")
        }
    }

    pub(super) fn generic_stmt(&mut self, env: &mut Env) -> NodeId {
        env.charge(6);
        let body = match self.rng.below(13) {
            0 | 1 => self.join_cast(env),
            11 | 12 => self.sibling_join(env),
            2 => self.loop_carried(env),
            3 => self.null_edge(env),
            4 => self.array_store_join(env),
            5 => self.boxed_identity(),
            6 => self.pick_call(env),
            7 => self.bounded_call(env),
            8 => self.box_pollution(env),
            9 => self.bridge_call(env),
            _ => self.comparable_call(env),
        };
        let mut p = parts!["try { "];
        p.extend(body);
        p.push(Part::from(format!(" }} {CATCH}")));
        self.t.line(p)
    }

    /// `Object o = c ? a : b;` and a cast or `instanceof` of `o`.
    fn join_cast(&mut self, env: &mut Env) -> Vec<Part> {
        self.tag("gen-join-cast");
        let family = self.class_family().map(|(_, f)| f).unwrap_or_default();
        let o = self.fresh("o");
        let c = self.expr(env, &Ty::Bool, 1);
        let a = self.edge(env, &family);
        let b = self.edge(env, &family);
        let mut p = parts![format!("Object {o} = ("), c, " ? "];
        p.extend(a);
        p.push(Part::from(" : "));
        p.extend(b);
        p.push(Part::from("); "));
        p.extend(self.use_value(&o, &family));
        p
    }

    /// A cast of `o`, or an `instanceof` pattern on it, and a mix of the result.
    fn use_value(&mut self, o: &str, family: &[usize]) -> Vec<Part> {
        let target = self.cast_target(family);
        self.use_as(o, &target)
    }

    /// A cast of `o` to `target`, or an `instanceof` pattern on it, and a mix of the result.
    fn use_as(&mut self, o: &str, target: &str) -> Vec<Part> {
        let t = self.fresh("t");
        if self.rng.chance(35) && !target.contains('<') {
            self.tag("instanceof-pattern");
            let mixed = self.mix_as(target, &t);
            parts![format!(
                "if ({o} instanceof {target} {t}) {mixed} else Main.mix({o} == null);"
            )]
        } else {
            self.tag("cast");
            let mixed = self.mix_as(target, &t);
            parts![format!("{target} {t} = ({target}) {o}; {mixed}")]
        }
    }

    /// Two concrete classes with the same superclass whose constructors `env` can call, and that
    /// superclass.
    fn sibling_pair(&mut self, env: &Env) -> Option<(usize, usize, usize)> {
        let callable = |c: &ClassDef| {
            !c.is_abstract && c.ctor_level < env.level && env.can_afford(c.ctor_cost)
        };
        let n = self.classes.len();
        let pairs: Vec<(usize, usize, usize)> = (0..n)
            .flat_map(|a| (0..n).map(move |b| (a, b)))
            .filter_map(|(a, b)| {
                let (ca, cb) = (&self.classes[a], &self.classes[b]);
                match (ca.parent, cb.parent) {
                    (Some(pa), Some(pb)) if a != b && pa == pb && callable(ca) && callable(cb) => {
                        Some((a, b, pa))
                    }
                    _ => None,
                }
            })
            .collect();
        (!pairs.is_empty()).then(|| *self.rng.pick(&pairs))
    }

    /// Instances of two sibling classes joined by a conditional or a loop-carried local, or one
    /// instance alone, then a cast or `instanceof` to one sibling or their superclass, or a store
    /// into an array of that type.
    fn sibling_join(&mut self, env: &mut Env) -> Vec<Part> {
        let Some((a, b, parent)) = self.sibling_pair(env) else {
            return self.join_cast(env);
        };
        self.tag("gen-sibling-join");
        let o = self.fresh("o");
        let decl = if self.rng.chance(50) {
            self.cname(parent)
        } else {
            "Object".to_owned()
        };
        self.seen.alloc = true;
        env.charge(self.classes[a].ctor_cost + self.classes[b].ctor_cost);
        let ea = parts![format!("new {}({})", self.cname(a), self.rng.range(-3, 9))];
        let eb = parts![format!("new {}({})", self.cname(b), self.rng.range(-3, 9))];
        let mut p = match self.rng.weighted(&[3, 3, 2]) {
            0 => {
                let mut p = parts![format!("{decl} {o} = Main.flip() ? ")];
                p.extend(ea);
                p.push(Part::from(" : "));
                p.extend(eb);
                p.push(Part::from("; "));
                p
            }
            1 => {
                self.tag("gen-loop-carried");
                let i = self.fresh("i");
                let n = self.rng.range(1, 4);
                let k = self.rng.range(0, 3);
                let mut p = parts![format!("{decl} {o} = ")];
                p.extend(ea);
                p.push(Part::from(format!(
                    "; for (int {i} = 0; {i} < {n}; {i}++) {{ if (({i} & 3) == {k}) {o} = "
                )));
                p.extend(eb);
                p.push(Part::from("; } "));
                p
            }
            _ => {
                let mut p = parts![format!("{decl} {o} = ")];
                p.extend(eb);
                p.push(Part::from("; "));
                p
            }
        };
        let k = *self.rng.pick(&[a, a, b, parent]);
        let target = self.cname(k);
        if self.rng.chance(30) {
            self.tag("gen-array-store-join");
            let arr = self.fresh("a");
            p.push(Part::from(format!(
                "Object[] {arr} = new {target}[1]; {arr}[0] = {o}; Main.mix({arr}[0] == null);"
            )));
        } else {
            p.extend(self.use_as(&o, &target));
        }
        p
    }

    /// A local that a loop may reassign to an object of another class before a cast.
    fn loop_carried(&mut self, env: &mut Env) -> Vec<Part> {
        self.tag("gen-loop-carried");
        let family = self.class_family().map(|(_, f)| f).unwrap_or_default();
        let o = self.fresh("o");
        let i = self.fresh("i");
        let first = self.edge(env, &family);
        let n = self.rng.range(1, 4);
        let k = self.rng.range(0, 3);
        let other = self.edge(env, &family);
        let mut p = parts![format!("Object {o} = ")];
        p.extend(first);
        p.push(Part::from(format!(
            "; for (int {i} = 0; {i} < {n}; {i}++) {{ if (({i} & 3) == {k}) {o} = "
        )));
        p.extend(other);
        p.push(Part::from("; } "));
        p.extend(self.use_value(&o, &family));
        p
    }

    /// A value that is null on one edge, tested and cast.
    fn null_edge(&mut self, env: &mut Env) -> Vec<Part> {
        self.tag("gen-null-edge");
        let family = self.class_family().map(|(_, f)| f).unwrap_or_default();
        let o = self.fresh("o");
        let c = self.expr(env, &Ty::Bool, 1);
        let a = self.edge(env, &family);
        let mut p = parts![format!("Object {o} = "), c, " ? null : "];
        p.extend(a);
        p.push(Part::from("; "));
        p.extend(self.use_value(&o, &family));
        p
    }

    /// A store of a join value into an array whose runtime component type depends on a join.
    fn array_store_join(&mut self, env: &mut Env) -> Vec<Part> {
        self.tag("gen-array-store-join");
        let (arr_ty, comps): (String, Vec<String>) = match self.class_family() {
            Some((k, family)) if self.rng.chance(60) => {
                let base = self.cname(k);
                let subs: Vec<String> = family
                    .iter()
                    .filter(|&&j| self.is_ancestor_or_self(k, j))
                    .map(|&j| self.cname(j))
                    .collect();
                (base, subs)
            }
            _ => (
                "Number".into(),
                vec!["Integer".into(), "Long".into(), "Number".into()],
            ),
        };
        let family = self.class_family().map(|(_, f)| f).unwrap_or_default();
        let a = self.fresh("a");
        let c = self.expr(env, &Ty::Bool, 1);
        let x = self.rng.pick(&comps).clone();
        let y = self.rng.pick(&comps).clone();
        let v = self.edge(env, &family);
        let idx = self.rng.range(0, 1);
        let as_object = self.rng.chance(40);
        let view = if as_object {
            "Object".to_owned()
        } else {
            arr_ty.clone()
        };
        let mut p = parts![
            format!("{view}[] {a} = "),
            c,
            format!(" ? new {x}[2] : new {y}[2]; ")
        ];
        if as_object {
            p.push(Part::from(format!("{a}[{idx}] = ")));
            p.extend(v);
        } else {
            p.push(Part::from(format!("{a}[{idx}] = ({arr_ty}) ")));
            p.extend(v);
        }
        p.push(Part::from(format!("; Main.mix({a}[{idx}]);")));
        p
    }

    /// `==` on two boxes from the cache JLS 5.1.7 pins.
    fn boxed_identity(&mut self) -> Vec<Part> {
        self.tag("gen-boxed-identity");
        let a = self.rng.range(-128, 127);
        let b = if self.rng.chance(50) {
            a
        } else {
            self.rng.range(-128, 127)
        };
        let (box_ty, suffix) = if self.rng.chance(70) {
            ("Integer", "")
        } else {
            ("Long", "L")
        };
        let x = self.fresh("x");
        let y = self.fresh("y");
        parts![format!(
            "{box_ty} {x} = {a}{suffix}; {box_ty} {y} = {b}{suffix}; Main.mix({x} == {y}); Main.mix((Object) {x} == (Object) {y});"
        )]
    }

    /// `Main.pick`, an erased generic call javac follows with a cast.
    fn pick_call(&mut self, env: &mut Env) -> Vec<Part> {
        self.tag("gen-pick");
        let Some((k, family)) = self.class_family() else {
            return self.boxed_identity();
        };
        let target = self.cname(k);
        let below: Vec<usize> = family
            .iter()
            .copied()
            .filter(|&j| self.is_ancestor_or_self(k, j))
            .collect();
        let c = self.expr(env, &Ty::Bool, 1);
        let ja = *self.rng.pick(&below);
        let jb = *self.rng.pick(&below);
        let a = self.literal(env, &Ty::Class(ja));
        let b = self.literal(env, &Ty::Class(jb));
        let t = self.fresh("t");
        let mut p = parts![format!("{target} {t} = Main.<{target}>pick("), c, ", "];
        p.extend(a);
        p.push(Part::from(", "));
        p.extend(b);
        p.push(Part::from(format!("); Main.mix({t});")));
        if self.rng.chance(40) {
            self.tag("gen-pollution");
            let o = self.fresh("o");
            let u = self.fresh("u");
            // An explicit type argument cannot be a wildcard.
            let w = match self.cast_target(&family) {
                w if w.contains('<') => "Object".to_owned(),
                w => w,
            };
            let mixed = self.mix_as(&w, &u);
            p.push(Part::from(format!(
                " Object {o} = {t}; {w} {u} = Main.<{w}>launder({o}); {mixed}"
            )));
        }
        p
    }

    /// A bounded generic method over a generated class, erased to that class.
    fn bounded_call(&mut self, env: &mut Env) -> Vec<Part> {
        self.tag("gen-bounded");
        let Some((k, family)) = self.class_family() else {
            return self.boxed_identity();
        };
        let name = match self.bounded.get(&k) {
            Some(n) => n.clone(),
            None => {
                let n = self.fresh("bnd");
                self.bounded.insert(k, n.clone());
                n
            }
        };
        let below: Vec<usize> = family
            .iter()
            .copied()
            .filter(|&j| self.is_ancestor_or_self(k, j))
            .collect();
        let j = *self.rng.pick(&below);
        let target = self.cname(j);
        let below_j: Vec<usize> = below
            .iter()
            .copied()
            .filter(|&x| self.is_ancestor_or_self(j, x))
            .collect();
        let c = self.expr(env, &Ty::Bool, 1);
        let ja = *self.rng.pick(&below_j);
        let jb = *self.rng.pick(&below_j);
        let a = self.literal(env, &Ty::Class(ja));
        let b = self.literal(env, &Ty::Class(jb));
        let t = self.fresh("t");
        let mut p = parts![format!("{target} {t} = Main.<{target}>{name}("), c, ", "];
        p.extend(a);
        p.push(Part::from(", "));
        p.extend(b);
        p.push(Part::from(format!("); Main.mix({t});")));
        p
    }

    /// A `Box` read back through javac's cast, after a store through a raw view or a wildcard.
    fn box_pollution(&mut self, env: &mut Env) -> Vec<Part> {
        self.tag("gen-box");
        let b = self.fresh("b");
        let x = self.fresh("x");
        if self.classes.is_empty() || self.rng.chance(30) {
            self.tag("gen-wildcard");
            let v = self.expr(env, &Ty::Int, 1);
            let mut p = parts![format!(
                "Main.Box<Integer> {b} = new Main.Box<Integer>(null); Main.fill({b}, "
            )];
            p.push(Part::Child(v));
            p.push(Part::from(format!("); Main.mix(Main.total({b}));")));
            if self.rng.chance(50) {
                self.tag("gen-pollution");
                let family = self.class_family().map(|(_, f)| f).unwrap_or_default();
                p.push(Part::from(format!(" Main.pollute({b}, ")));
                p.extend(self.edge(env, &family));
                p.push(Part::from(format!(
                    "); Integer {x} = {b}.get(); Main.mix({x});"
                )));
            }
            return p;
        }
        let (k, family) = self.class_family().expect("classes exist");
        let target = self.cname(k);
        let init = self.literal(env, &Ty::Class(k));
        let mut p = parts![format!("Main.Box<{target}> {b} = new Main.Box<{target}>(")];
        p.extend(init);
        p.push(Part::from("); "));
        if self.rng.chance(60) {
            self.tag("gen-pollution");
            p.push(Part::from(format!("Main.pollute({b}, ")));
            p.extend(self.edge(env, &family));
            p.push(Part::from("); "));
        }
        p.push(Part::from(format!(
            "{target} {x} = {b}.get(); Main.mix({x});"
        )));
        p
    }

    /// A call through a bridge method: `Src.get` on a class that narrows its return type, or
    /// `Cell.get` on `IntCell`.
    fn bridge_call(&mut self, env: &mut Env) -> Vec<Part> {
        self.tag("gen-bridge");
        let x = self.fresh("x");
        if self.classes.is_empty() || self.rng.chance(40) {
            let c = self.expr(env, &Ty::Bool, 1);
            let cell = self.fresh("c");
            let v = self.rng.range(-3, 9);
            return parts![
                format!("Main.Cell<Integer> {cell} = ("),
                c,
                format!(
                    " ? new Main.IntCell() : new Main.Cell<Integer>()); {cell}.v = Main.yes() ? {v} : null; Integer {x} = {cell}.get(); Main.mix({x});"
                )
            ];
        }
        let k = self.rng.below(self.classes.len());
        let name = match self.bridges.get(&k) {
            Some(n) => n.clone(),
            None => {
                let n = format!("G{}", self.fresh("g"));
                self.bridges.insert(k, n.clone());
                n
            }
        };
        let target = self.cname(k);
        let init = self.literal(env, &Ty::Class(k));
        let s = self.fresh("s");
        let mut p = parts![format!("Main.Src<{target}> {s} = new Main.{name}(")];
        p.extend(init);
        p.push(Part::from(format!(
            "); {target} {x} = {s}.get(); Main.mix({x});"
        )));
        if self.rng.chance(30) {
            self.tag("gen-pollution");
            let s2 = self.fresh("s");
            let x2 = self.fresh("x");
            p.push(Part::from(format!(
                " @SuppressWarnings({{\"unchecked\", \"rawtypes\"}}) Main.Src<String> {s2} = (Main.Src) {s}; String {x2} = {s2}.get(); Main.mix({x2});"
            )));
        }
        p
    }

    /// `Main.max`, bounded by `Comparable<T>`, over boxed numbers, strings or enum constants.
    fn comparable_call(&mut self, env: &mut Env) -> Vec<Part> {
        self.tag("gen-comparable");
        let x = self.fresh("x");
        match self.rng.below(3) {
            0 => {
                let a = self.expr(env, &Ty::Int, 1);
                let b = self.expr(env, &Ty::Int, 1);
                parts![
                    format!("Integer {x} = Main.max(Integer.valueOf("),
                    a,
                    "), Integer.valueOf(",
                    b,
                    format!(")); Main.mix({x});")
                ]
            }
            1 if !self.enums.is_empty() => {
                let e = self.rng.below(self.enums.len());
                let ea = self.literal(env, &Ty::Enum(e));
                let eb = self.literal(env, &Ty::Enum(e));
                let n = self.enums[e].name.clone();
                let mut p = parts![format!("{n} {x} = Main.max(")];
                p.extend(ea);
                p.push(Part::from(", "));
                p.extend(eb);
                p.push(Part::from(format!("); Main.mix({x}.ordinal());")));
                p
            }
            _ => {
                let a = *self.rng.pick(STR_LITS);
                let b = self.expr(env, &Ty::Str, 1);
                parts![
                    format!("String {x} = Main.max({a}, "),
                    b,
                    format!("); Main.mix({x});")
                ]
            }
        }
    }

    /// The bounded methods and bridge classes the statements used, as `Main` members.
    pub(super) fn generic_members(&mut self) {
        let bounded: Vec<(usize, String)> = self.bounded.clone().into_iter().collect();
        for (k, name) in bounded {
            let bound = self.cname(k);
            let n = self.t.member(
                Some(name.clone()),
                parts![format!(
                    "static <T extends {bound}> T {name}(boolean c, T a, T b) {{ return c ? a : b; }}"
                )],
            );
            self.main_members.push(n);
        }
        let bridges: Vec<(usize, String)> = self.bridges.clone().into_iter().collect();
        for (k, name) in bridges {
            let target = self.cname(k);
            let n = self.t.member(
                Some(name.clone()),
                parts![format!(
                    "static final class {name} implements Src<{target}> {{ final {target} v; {name}({target} v) {{ this.v = v; }} public {target} get() {{ return v; }} }}"
                )],
            );
            self.main_members.push(n);
        }
    }
}

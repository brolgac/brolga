//! `List`, `Deque`, `Set` and `Map` values, and the statements that use them.
//!
//! Output stays pinned by the API:
//! - a hashed collection is read only through its size, membership, lookups and the sum of its
//!   elements' hash codes, because its iteration order is unspecified. `Set.of` and `Map.of` count
//!   as hashed, since the JDK changes their order from run to run;
//! - hash sums cover only `Integer`, `Long` and `String`, so hashed collections hold only those;
//! - nothing modifies a collection while an enhanced `for` walks it, and every lambda handed to
//!   the library is a template that cannot throw, because the API leaves the state after a
//!   throwing predicate or comparator unspecified;
//! - an unmodifiable collection takes only reads and `add` or `put`, which always throw
//!   `UnsupportedOperationException`. The API lets removal that matches nothing either throw or not;
//! - no argument to a collection method is null, since the API lets some implementations reject a
//!   null query and others accept it;
//! - every collection call sits in a `try` that catches the documented exception types and prints
//!   the documented name, since an implementation may throw a subclass;
//! - a collection grows only while it holds fewer than 16 elements.

use super::*;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub(super) enum CollKind {
    List,
    Deque,
    Set,
    Map,
}

/// A collection type. `ordered` collections iterate in an order the API pins, `unmodifiable` ones
/// come from `List.of`, `Set.of`, `Map.of` or `Collections.unmodifiableList`, and `val` is the
/// value type of a map.
#[derive(Clone, PartialEq, Eq, Debug)]
pub(super) struct Coll {
    pub kind: CollKind,
    pub ordered: bool,
    pub unmodifiable: bool,
    pub el: Ty,
    pub val: Option<Ty>,
}

/// The exceptions a collection call is documented to throw here, caught together.
const LIB_CATCH: &str = "catch (IndexOutOfBoundsException | NullPointerException | \
                         UnsupportedOperationException | NoSuchElementException e) { Main.lib(e); }";

/// Most elements a statement lets a collection reach.
const ROOM: u32 = 16;

impl Coll {
    fn printable(ty: &Ty) -> bool {
        matches!(ty, Ty::Int | Ty::Long | Ty::Str | Ty::Enum(_))
    }

    /// `Main.mix` can print it through `toString`, which the API pins for ordered collections of
    /// these element types.
    pub(super) fn mixable(&self) -> bool {
        self.ordered && Self::printable(&self.el) && self.val.as_ref().is_none_or(Self::printable)
    }
}

fn comparable(ty: &Ty) -> bool {
    matches!(ty, Ty::Int | Ty::Long | Ty::Str | Ty::Enum(_))
}

impl Gen {
    /// A collection type for a field, local or parameter.
    pub(super) fn coll_ty(&mut self) -> Ty {
        let kind = match self.rng.weighted(&[4, 2, 2, 3]) {
            0 => CollKind::List,
            1 => CollKind::Deque,
            2 => CollKind::Set,
            _ => CollKind::Map,
        };
        let ordered = matches!(kind, CollKind::List | CollKind::Deque) || self.rng.chance(70);
        let unmodifiable = match kind {
            CollKind::List => self.rng.chance(25),
            CollKind::Deque => false,
            CollKind::Set | CollKind::Map => !ordered && self.rng.chance(40),
        };
        let el = self.coll_el(ordered);
        let val = (kind == CollKind::Map).then(|| self.coll_el(ordered));
        Ty::Coll(Box::new(Coll {
            kind,
            ordered,
            unmodifiable,
            el,
            val,
        }))
    }

    fn coll_el(&mut self, ordered: bool) -> Ty {
        if !ordered {
            return match self.rng.weighted(&[4, 2, 3]) {
                0 => Ty::Int,
                1 => Ty::Long,
                _ => Ty::Str,
            };
        }
        let w = [
            4,
            2,
            3,
            if self.enums.is_empty() { 0 } else { 2 },
            if self.records.is_empty() { 0 } else { 1 },
        ];
        match self.rng.weighted(&w) {
            0 => Ty::Int,
            1 => Ty::Long,
            2 => Ty::Str,
            3 => Ty::Enum(self.rng.below(self.enums.len())),
            _ => Ty::Record(self.rng.below(self.records.len())),
        }
    }

    /// The type argument for an element type.
    pub(super) fn boxed_name(&self, ty: &Ty) -> String {
        match ty {
            Ty::Int => "Integer".into(),
            Ty::Long => "Long".into(),
            _ => self.jname(ty),
        }
    }

    pub(super) fn coll_jname(&self, c: &Coll) -> String {
        let el = self.boxed_name(&c.el);
        match c.kind {
            CollKind::List => format!("List<{el}>"),
            CollKind::Deque => format!("Deque<{el}>"),
            CollKind::Set => format!("Set<{el}>"),
            CollKind::Map => format!(
                "Map<{el}, {}>",
                self.boxed_name(c.val.as_ref().expect("a map has a value type"))
            ),
        }
    }

    fn coll_kind_tag(&mut self, c: &Coll) {
        self.tag(match c.kind {
            CollKind::List => "coll-list",
            CollKind::Deque => "coll-deque",
            CollKind::Set => "coll-set",
            CollKind::Map => "coll-map",
        });
        if !c.ordered {
            self.tag("coll-unordered");
        }
        if c.unmodifiable {
            self.tag("coll-unmodifiable");
        }
    }

    /// `List.<E>of(...)` with up to three literal elements.
    fn list_of(&mut self, env: &mut Env, el: &Ty, max: i64) -> Vec<Part> {
        let n = self.rng.range(0, max);
        let mut p = parts![format!("List.<{}>of(", self.boxed_name(el))];
        for i in 0..n {
            if i > 0 {
                p.push(Part::from(", "));
            }
            p.extend(self.literal(env, el));
        }
        p.push(Part::from(")"));
        p
    }

    /// Distinct literals of a hashed element type, for `Set.of` and `Map.of`, which reject
    /// duplicates.
    fn distinct_lits(&mut self, el: &Ty, n: usize) -> Vec<String> {
        self.distinct_ints(n)
            .into_iter()
            .map(|v| match el {
                Ty::Int if v < 0 => format!("({v})"),
                Ty::Int => v.to_string(),
                Ty::Long if v < 0 => format!("({v}L)"),
                Ty::Long => format!("{v}L"),
                Ty::Str => format!("\"s{v}\""),
                other => unreachable!("hashed collections hold no {other:?}"),
            })
            .collect()
    }

    /// A new collection of type `c`.
    pub(super) fn coll_literal(&mut self, env: &mut Env, c: &Coll) -> Vec<Part> {
        self.seen.alloc = true;
        let el = self.boxed_name(&c.el);
        match (c.kind, c.ordered) {
            (CollKind::List, _) if c.unmodifiable => {
                if self.rng.chance(50) {
                    self.list_of(env, &c.el, 3)
                } else {
                    let of = self.list_of(env, &c.el, 3);
                    let mut p =
                        parts![format!("Collections.unmodifiableList(new ArrayList<{el}>(")];
                    p.extend(of);
                    p.push(Part::from("))"));
                    p
                }
            }
            (CollKind::List, _) => match self.rng.below(3) {
                0 => parts![format!("new ArrayList<{el}>()")],
                1 => {
                    let of = self.list_of(env, &c.el, 3);
                    let mut p = parts![format!("new ArrayList<{el}>(")];
                    p.extend(of);
                    p.push(Part::from(")"));
                    p
                }
                _ => {
                    let of = self.list_of(env, &c.el, 3);
                    let mut p = parts![format!("new LinkedList<{el}>(")];
                    p.extend(of);
                    p.push(Part::from(")"));
                    p
                }
            },
            (CollKind::Deque, _) => {
                let class = if self.rng.chance(60) {
                    "ArrayDeque"
                } else {
                    "LinkedList"
                };
                if self.rng.chance(40) {
                    parts![format!("new {class}<{el}>()")]
                } else {
                    let of = self.list_of(env, &c.el, 3);
                    let mut p = parts![format!("new {class}<{el}>(")];
                    p.extend(of);
                    p.push(Part::from(")"));
                    p
                }
            }
            (CollKind::Set, true) => {
                let class = if comparable(&c.el) && self.rng.chance(50) {
                    "TreeSet"
                } else {
                    "LinkedHashSet"
                };
                let of = self.list_of(env, &c.el, 3);
                let mut p = parts![format!("new {class}<{el}>(")];
                p.extend(of);
                p.push(Part::from(")"));
                p
            }
            (CollKind::Set, false) => {
                let n = self.rng.below(4);
                let lits = self.distinct_lits(&c.el, n).join(", ");
                if c.unmodifiable {
                    parts![format!("Set.<{el}>of({lits})")]
                } else {
                    parts![format!("new HashSet<{el}>(List.<{el}>of({lits}))")]
                }
            }
            (CollKind::Map, ordered) => {
                let val = c.val.clone().expect("a map has a value type");
                let v = self.boxed_name(&val);
                if ordered {
                    // A `LinkedHashMap` copied from `Map.of` would take its random order.
                    if comparable(&c.el) && self.rng.chance(50) {
                        if self.rng.chance(50) {
                            parts![format!("new TreeMap<{el}, {v}>()")]
                        } else {
                            let mut p =
                                parts![format!("new TreeMap<{el}, {v}>(Map.<{el}, {v}>of(")];
                            let n = self.rng.below(3);
                            let keys = self.ordered_keys(&c.el, n);
                            for (i, k) in keys.into_iter().enumerate() {
                                if i > 0 {
                                    p.push(Part::from(", "));
                                }
                                p.push(Part::from(k));
                                p.push(Part::from(", "));
                                p.extend(self.literal(env, &val));
                            }
                            p.push(Part::from("))"));
                            p
                        }
                    } else {
                        parts![format!("new LinkedHashMap<{el}, {v}>()")]
                    }
                } else {
                    let n = self.rng.below(3);
                    let keys = self.distinct_lits(&c.el, n);
                    let mut entries = Vec::new();
                    for k in keys {
                        entries.push(Part::from(format!("{k}, ")));
                        entries.extend(self.literal(env, &val));
                        entries.push(Part::from(", "));
                    }
                    entries.pop();
                    let unmodifiable = c.unmodifiable;
                    let mut p = if unmodifiable {
                        parts![format!("Map.<{el}, {v}>of(")]
                    } else {
                        parts![format!("new HashMap<{el}, {v}>(Map.<{el}, {v}>of(")]
                    };
                    p.extend(entries);
                    p.push(Part::from(if unmodifiable { ")" } else { "))" }));
                    p
                }
            }
        }
    }

    /// `n` distinct keys of a comparable type, for `Map.of`, which rejects duplicates.
    fn ordered_keys(&mut self, el: &Ty, n: usize) -> Vec<String> {
        match el {
            Ty::Enum(e) => {
                let mut consts = self.enums[*e].consts.clone();
                let name = self.enums[*e].name.clone();
                let mut out = Vec::new();
                while out.len() < n && !consts.is_empty() {
                    let c = consts.remove(self.rng.below(consts.len()));
                    out.push(format!("{name}.{c}"));
                }
                out
            }
            other => self.distinct_lits(other, n),
        }
    }

    /// A non-null value of element type `el`.
    fn el_arg(&mut self, env: &mut Env, el: &Ty) -> Vec<Part> {
        match el {
            Ty::Int | Ty::Long => parts![self.expr(env, el, 2)],
            Ty::Str => {
                if self.rng.chance(50) {
                    parts![*self.rng.pick(STR_LITS)]
                } else {
                    let i = self.expr(env, &Ty::Int, 1);
                    parts!["String.valueOf(", i, ")"]
                }
            }
            _ => self.literal(env, el),
        }
    }

    /// Mixes `p`, a value of element type `el` that may be null.
    fn mix_el(&mut self, env: &mut Env, el: &Ty, p: Vec<Part>) -> Vec<Part> {
        let mut out = match el {
            Ty::Int | Ty::Long => {
                self.tag("coll-unbox");
                parts!["Main.mix((long) "]
            }
            Ty::Str => parts!["Main.mix("],
            _ => parts!["Main.mix(Objects.equals("],
        };
        out.extend(p);
        if !matches!(el, Ty::Int | Ty::Long | Ty::Str) {
            out.push(Part::from(", "));
            out.extend(self.literal(env, el));
            out.push(Part::from(")"));
        }
        out.push(Part::from(");"));
        out
    }

    /// A predicate over element type `el` that cannot throw for a non-null argument.
    fn el_predicate(&mut self, env: &Env, el: &Ty, x: &str) -> String {
        let k = self.rng.range(-2, 9);
        let captured: Vec<String> = env
            .locals
            .iter()
            .filter(|l| l.ty == Ty::Int && l.capturable() && !l.boxed)
            .map(|l| l.name.clone())
            .collect();
        let bound = if !captured.is_empty() && self.rng.chance(30) {
            self.rng.pick(&captured).clone()
        } else {
            k.to_string()
        };
        match el {
            Ty::Int | Ty::Long => match self.rng.below(3) {
                0 => format!("{x} > {bound}"),
                1 => format!("({x} & 3) == {}", k.rem_euclid(4)),
                _ => format!("{x} % 3 == 0"),
            },
            Ty::Str => match self.rng.below(3) {
                0 => format!("{x}.length() > {}", k.rem_euclid(5)),
                1 => format!("{x}.isEmpty()"),
                _ => format!("{x}.startsWith(\"a\")"),
            },
            Ty::Enum(_) => format!("{x}.ordinal() == {}", k.rem_euclid(3)),
            _ => format!("{x}.equals({x})"),
        }
    }

    /// A comparator over element type `el` that cannot throw for non-null arguments.
    fn el_comparator(&mut self, el: &Ty) -> Option<String> {
        Some(match (el, self.rng.below(3)) {
            (Ty::Int | Ty::Long | Ty::Str | Ty::Enum(_), 0) => "null".into(),
            (Ty::Int | Ty::Long | Ty::Str | Ty::Enum(_), 1) => {
                format!("Comparator.<{}>reverseOrder()", self.boxed_name(el))
            }
            (Ty::Int, _) => "(a, b) -> Integer.compare(a & 3, b & 3)".into(),
            (Ty::Long, _) => "(a, b) -> Long.compare(a >> 2, b >> 2)".into(),
            (Ty::Str, _) => "Comparator.comparing(String::length)".into(),
            (Ty::Enum(_), _) => "(a, b) -> b.ordinal() - a.ordinal()".into(),
            _ => return None,
        })
    }

    /// A function combining two values of type `v` for `merge`, which cannot throw.
    fn merge_fn(&mut self, v: &Ty) -> String {
        match v {
            Ty::Int => "Integer::sum".into(),
            Ty::Long => "Long::sum".into(),
            Ty::Str => "(a, b) -> a.length() < 8 ? a + b : b".into(),
            _ => "(a, b) -> b".into(),
        }
    }

    /// Collections in scope, as the text that reads each one.
    fn colls_in_scope(&self, env: &Env) -> Vec<(String, Coll, bool)> {
        let mut out: Vec<(String, Coll, bool)> = env
            .locals
            .iter()
            .filter_map(|l| match &l.ty {
                Ty::Coll(c) => Some((l.name.clone(), (**c).clone(), l.mutable)),
                _ => None,
            })
            .collect();
        if env.leaf {
            return out;
        }
        for k in 0..self.classes.len() {
            if env.no_statics_of.as_deref() == Some(self.cname(k).as_str()) {
                continue;
            }
            for f in &self.classes[k].statics {
                if let Ty::Coll(c) = &f.ty {
                    out.push((
                        format!("{}.{}", self.cname(k), f.name),
                        (**c).clone(),
                        false,
                    ));
                }
            }
        }
        if let Some(Ty::Class(k)) = env.this_ty.clone() {
            for f in self.inst_fields(k) {
                if let Ty::Coll(c) = &f.ty {
                    out.push((format!("this.{}", f.name), (**c).clone(), false));
                }
            }
        }
        out
    }

    /// `c.size()`, `c.isEmpty()` or a membership test on a collection in scope, guarded so that a
    /// null collection does not throw and end the body. Each reading text has no side effects, so
    /// it is read twice.
    pub(super) fn coll_read(&mut self, env: &mut Env, ty: &Ty) -> Option<Vec<Part>> {
        let colls = self.colls_in_scope(env);
        if colls.is_empty() {
            return None;
        }
        let (recv, c, _) = self.rng.pick(&colls).clone();
        self.tag("coll-read-in-expr");
        if *ty == Ty::Int {
            return Some(parts![format!("({recv} == null ? -1 : {recv}.size())")]);
        }
        if self.rng.chance(40) {
            return Some(parts![format!("({recv} != null && {recv}.isEmpty())")]);
        }
        let m = if c.kind == CollKind::Map {
            "containsKey"
        } else {
            "contains"
        };
        let mut p = parts![format!("({recv} != null && {recv}.{m}(")];
        p.extend(self.el_arg(env, &c.el));
        p.push(Part::from("))"));
        Some(p)
    }

    /// One use of a collection, or the declaration of one when none is in scope.
    pub(super) fn coll_stmt(&mut self, env: &mut Env) -> NodeId {
        let colls = self.colls_in_scope(env);
        if colls.is_empty() || self.rng.chance(15) {
            return self.coll_decl(env);
        }
        let (recv, c, mutable) = self.rng.pick(&colls).clone();
        self.coll_kind_tag(&c);
        if recv.contains('.') {
            self.tag("coll-field");
        }
        env.charge(4);
        if mutable && self.rng.chance(10) {
            self.tag("coll-reassign");
            let ty = Ty::Coll(Box::new(c));
            let e = self.expr(env, &ty, 2);
            return self.t.line(parts![format!("{recv} = "), e, ";"]);
        }
        let body = match c.kind {
            _ if c.unmodifiable => self.unmodifiable_op(env, &recv, &c),
            CollKind::List => self.list_op(env, &recv, &c),
            CollKind::Deque => self.deque_op(env, &recv, &c),
            CollKind::Set => self.set_op(env, &recv, &c),
            CollKind::Map => self.map_op(env, &recv, &c),
        };
        let mut p = parts!["try { "];
        p.extend(body);
        p.push(Part::from(format!(" }} {LIB_CATCH}")));
        self.t.line(p)
    }

    fn coll_decl(&mut self, env: &mut Env) -> NodeId {
        let ty = self.coll_ty();
        let Ty::Coll(c) = &ty else {
            unreachable!("coll_ty makes a collection type")
        };
        self.coll_kind_tag(c);
        let name = self.fresh("v");
        let e = self.expr(env, &ty, 2);
        let head = format!("{} {name} = ", self.jname(&ty));
        let mix = if ty.mixable() && self.rng.chance(50) {
            self.tag("coll-to-string");
            format!(" Main.mix({name});")
        } else {
            String::new()
        };
        env.locals.push(Local {
            name: name.clone(),
            ty,
            mutable: true,
            boxed: false,
        });
        self.t.line_declaring(name, parts![head, e, ";", mix])
    }

    /// `if (c.size() < 16) <grow>`.
    fn grow(&mut self, recv: &str, grow: Vec<Part>) -> Vec<Part> {
        let mut p = parts![format!("if ({recv}.size() < {ROOM}) ")];
        p.extend(grow);
        p
    }

    /// Walks an ordered collection, mixing each element and maybe stopping early, or sums the
    /// hash codes of an unordered one.
    fn walk(&mut self, env: &mut Env, recv: &str, iterable: &str, c: &Coll, el: &Ty) -> Vec<Part> {
        env.charge(4 * u64::from(ROOM));
        let x = self.fresh("x");
        let t = self.boxed_name(el);
        if !c.ordered {
            self.tag("coll-hash-sum");
            let h = self.fresh("h");
            return parts![format!(
                "long {h} = 0; for ({t} {x} : {recv}{iterable}) {h} += {x}.hashCode(); Main.mix({h});"
            )];
        }
        self.tag("coll-foreach");
        let mixed = self.mix_el(env, el, parts![x.clone()]);
        let mut p = parts![format!("for ({t} {x} : {recv}{iterable}) {{ ")];
        p.extend(mixed);
        if self.rng.chance(40) {
            let pred = self.el_predicate(env, el, &x);
            p.push(Part::from(format!(" if ({pred}) break;")));
        }
        p.push(Part::from(" }"));
        p
    }

    /// Removes through an iterator the elements a template predicate accepts.
    fn iterator_remove(
        &mut self,
        env: &mut Env,
        recv: &str,
        iterable: &str,
        c: &Coll,
        el: &Ty,
    ) -> Vec<Part> {
        self.tag("coll-iterator-remove");
        env.charge(4 * u64::from(ROOM));
        let it = self.fresh("it");
        let x = self.fresh("x");
        let t = self.boxed_name(el);
        let pred = self.el_predicate(env, el, &x);
        let mut p = parts![format!(
            "for (Iterator<{t}> {it} = {recv}{iterable}.iterator(); {it}.hasNext(); ) {{ {t} {x} = {it}.next(); "
        )];
        if c.ordered {
            p.extend(self.mix_el(env, el, parts![x.clone()]));
            p.push(Part::from(" "));
        }
        p.push(Part::from(format!(
            "if ({pred}) {it}.remove(); }} Main.mix({recv}.size());"
        )));
        p
    }

    fn remove_if(&mut self, env: &mut Env, recv: &str, iterable: &str, el: &Ty) -> Vec<Part> {
        self.tag("coll-lambda");
        let x = self.fresh("x");
        let pred = self.el_predicate(env, el, &x);
        parts![format!(
            "Main.mix({recv}{iterable}.removeIf({x} -> {pred}));"
        )]
    }

    /// Reads, or an `add` or `put` that throws `UnsupportedOperationException`.
    fn unmodifiable_op(&mut self, env: &mut Env, recv: &str, c: &Coll) -> Vec<Part> {
        let el = c.el.clone();
        match self.rng.below(5) {
            0 => {
                let e = self.el_arg(env, &el);
                let mut p = match &c.val {
                    Some(val) => {
                        let v = self.el_arg(env, &val.clone());
                        let mut p = parts![format!("{recv}.put(")];
                        p.extend(e);
                        p.push(Part::from(", "));
                        p.extend(v);
                        p
                    }
                    None => {
                        let mut p = parts![format!("{recv}.add(")];
                        p.extend(e);
                        p
                    }
                };
                p.push(Part::from(");"));
                p
            }
            1 => parts![format!("Main.mix({recv}.size());")],
            2 => {
                let e = self.el_arg(env, &el);
                let m = if c.kind == CollKind::Map {
                    "containsKey"
                } else {
                    "contains"
                };
                let mut p = parts![format!("Main.mix({recv}.{m}(")];
                p.extend(e);
                p.push(Part::from("));"));
                p
            }
            3 => match (&c.kind, c.val.clone()) {
                (CollKind::Map, Some(val)) => {
                    let k = self.el_arg(env, &el);
                    let mut get = parts![format!("{recv}.get(")];
                    get.extend(k);
                    get.push(Part::from(")"));
                    self.mix_el(env, &val, get)
                }
                (CollKind::List, _) => {
                    let i = self.index(env);
                    self.mix_el(env, &el, parts![format!("{recv}.get("), i, ")"])
                }
                _ => parts![format!("Main.mix({recv}.isEmpty());")],
            },
            _ => match c.kind {
                CollKind::Map => self.walk(env, recv, ".keySet()", c, &el),
                _ => self.walk(env, recv, "", c, &el),
            },
        }
    }

    fn list_op(&mut self, env: &mut Env, recv: &str, c: &Coll) -> Vec<Part> {
        let el = c.el.clone();
        match self.rng.below(12) {
            0 | 1 => {
                let e = self.el_arg(env, &el);
                let mut add = parts![format!("{recv}.add(")];
                add.extend(e);
                add.push(Part::from(");"));
                self.grow(recv, add)
            }
            2 => {
                let i = self.index(env);
                let e = self.el_arg(env, &el);
                let mut add = parts![format!("{recv}.add("), i, ", "];
                add.extend(e);
                add.push(Part::from(");"));
                self.grow(recv, add)
            }
            3 => {
                let i = self.index(env);
                let e = self.el_arg(env, &el);
                let mut set = parts![format!("{recv}.set("), i, ", "];
                set.extend(e);
                set.push(Part::from(")"));
                self.mix_el(env, &el, set)
            }
            4 => {
                let i = self.index(env);
                self.mix_el(env, &el, parts![format!("{recv}.get("), i, ")"])
            }
            5 => {
                self.tag("coll-remove-index");
                let i = self.index(env);
                self.mix_el(env, &el, parts![format!("{recv}.remove("), i, ")"])
            }
            6 => {
                self.tag("coll-remove-object");
                let e = self.el_arg(env, &el);
                let mut p = parts![format!("Main.mix({recv}.remove(")];
                if el == Ty::Int {
                    p.push(Part::from("Integer.valueOf("));
                    p.extend(e);
                    p.push(Part::from(")"));
                } else {
                    p.extend(e);
                }
                p.push(Part::from("));"));
                p
            }
            7 => {
                let e = self.el_arg(env, &el);
                let m = if self.rng.chance(50) {
                    "contains"
                } else {
                    "indexOf"
                };
                let mut p = parts![format!("Main.mix({recv}.{m}(")];
                p.extend(e);
                p.push(Part::from("));"));
                p
            }
            8 => match self.el_comparator(&el) {
                Some(cmp) => {
                    self.tag("coll-sort");
                    if cmp != "null" {
                        self.tag("coll-lambda");
                    }
                    parts![format!("{recv}.sort({cmp});")]
                }
                None => self.remove_if(env, recv, "", &el),
            },
            9 => self.remove_if(env, recv, "", &el),
            10 => self.walk(env, recv, "", c, &el),
            _ => self.iterator_remove(env, recv, "", c, &el),
        }
    }

    fn deque_op(&mut self, env: &mut Env, recv: &str, c: &Coll) -> Vec<Part> {
        let el = c.el.clone();
        match self.rng.below(9) {
            0..=2 => {
                let m = *self.rng.pick(&["addFirst", "addLast", "push", "offerLast"]);
                let e = self.el_arg(env, &el);
                let mut add = parts![format!("{recv}.{m}(")];
                add.extend(e);
                add.push(Part::from(");"));
                self.grow(recv, add)
            }
            3 | 4 => {
                let m = *self
                    .rng
                    .pick(&["pollFirst", "pollLast", "peekFirst", "peekLast"]);
                self.mix_el(env, &el, parts![format!("{recv}.{m}()")])
            }
            5 => {
                let m = *self.rng.pick(&["removeFirst", "pop", "getLast"]);
                self.mix_el(env, &el, parts![format!("{recv}.{m}()")])
            }
            6 => {
                let e = self.el_arg(env, &el);
                let mut p = parts![format!("Main.mix({recv}.contains(")];
                p.extend(e);
                p.push(Part::from("));"));
                p
            }
            7 => self.walk(env, recv, "", c, &el),
            _ => self.iterator_remove(env, recv, "", c, &el),
        }
    }

    fn set_op(&mut self, env: &mut Env, recv: &str, c: &Coll) -> Vec<Part> {
        let el = c.el.clone();
        match self.rng.below(8) {
            0..=2 => {
                let e = self.el_arg(env, &el);
                let mut add = parts![format!("Main.mix({recv}.add(")];
                add.extend(e);
                add.push(Part::from("));"));
                self.grow(recv, add)
            }
            3 => {
                let e = self.el_arg(env, &el);
                let m = if self.rng.chance(50) {
                    "contains"
                } else {
                    "remove"
                };
                let mut p = parts![format!("Main.mix({recv}.{m}(")];
                p.extend(e);
                p.push(Part::from("));"));
                p
            }
            4 => parts![format!("Main.mix({recv}.size());")],
            5 => self.remove_if(env, recv, "", &el),
            6 => self.walk(env, recv, "", c, &el),
            _ => self.iterator_remove(env, recv, "", c, &el),
        }
    }

    fn map_op(&mut self, env: &mut Env, recv: &str, c: &Coll) -> Vec<Part> {
        let key = c.el.clone();
        let val = c.val.clone().expect("a map has a value type");
        match self.rng.below(11) {
            0 | 1 => {
                let k = self.el_arg(env, &key);
                let v = self.el_arg(env, &val);
                let mut put = parts![format!("{recv}.put(")];
                put.extend(k);
                put.push(Part::from(", "));
                put.extend(v);
                put.push(Part::from(")"));
                let mixed = self.mix_el(env, &val, put);
                self.grow(recv, mixed)
            }
            2 => {
                let k = self.el_arg(env, &key);
                let mut get = parts![format!("{recv}.get(")];
                get.extend(k);
                get.push(Part::from(")"));
                self.mix_el(env, &val, get)
            }
            3 => {
                let k = self.el_arg(env, &key);
                let d = self.el_arg(env, &val);
                let mut get = parts![format!("{recv}.getOrDefault(")];
                get.extend(k);
                get.push(Part::from(", "));
                get.extend(d);
                get.push(Part::from(")"));
                self.mix_el(env, &val, get)
            }
            4 => {
                let k = self.el_arg(env, &key);
                let m = if self.rng.chance(50) {
                    "containsKey"
                } else {
                    "remove"
                };
                if m == "remove" {
                    let mut p = parts![format!("{recv}.remove(")];
                    p.extend(k);
                    p.push(Part::from(")"));
                    self.mix_el(env, &val, p)
                } else {
                    let mut p = parts![format!("Main.mix({recv}.containsKey(")];
                    p.extend(k);
                    p.push(Part::from("));"));
                    p
                }
            }
            5 => {
                self.tag("coll-lambda");
                let k = self.el_arg(env, &key);
                let v = self.el_arg(env, &val);
                let f = self.merge_fn(&val);
                let mut p = parts![format!("{recv}.merge(")];
                p.extend(k);
                p.push(Part::from(", "));
                p.extend(v);
                p.push(Part::from(format!(", {f})")));
                let mixed = self.mix_el(env, &val, p);
                self.grow(recv, mixed)
            }
            6 => {
                self.tag("coll-lambda");
                let k = self.el_arg(env, &key);
                let kk = self.fresh("k");
                let v = self.literal(env, &val);
                let mut p = parts![format!("{recv}.computeIfAbsent(")];
                p.extend(k);
                p.push(Part::from(format!(", {kk} -> ")));
                p.extend(v);
                p.push(Part::from(")"));
                let mixed = self.mix_el(env, &val, p);
                self.grow(recv, mixed)
            }
            7 => parts![format!("Main.mix({recv}.size());")],
            8 => self.walk(env, recv, ".keySet()", c, &key),
            9 => self.walk(env, recv, ".values()", c, &val),
            _ if !c.ordered => parts![format!("Main.mix({recv}.isEmpty());")],
            _ => {
                if self.rng.chance(50) {
                    self.remove_if(env, recv, ".values()", &val)
                } else {
                    self.iterator_remove(env, recv, ".keySet()", c, &key)
                }
            }
        }
    }
}

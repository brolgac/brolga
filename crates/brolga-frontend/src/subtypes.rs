//! Each class's supertypes and each type's concrete subtypes, computed once per program.
//!
//! The index answers what walking the hierarchy by name answers, for every class the metadata
//! holds. `ProgramMetadata` builds it on the first subtype query, and the `*_by_walk` methods
//! there keep the walks it is checked against.

use rustc_hash::{FxHashMap, FxHashSet};

use crate::hierarchy::ProgramMetadata;

#[derive(Debug, Clone)]
pub struct SubtypeIndex {
    /// The number of classes in the metadata the index was built from.
    pub(crate) class_count: usize,
    /// Every class name and every superclass or interface name a class declares, by id.
    names: Vec<String>,
    ids: FxHashMap<String, u32>,
    /// For each class, by metadata index: the names on its superclass chain, itself first,
    /// ending at a class with no superclass or at a superclass the metadata lacks. Sorted ids.
    chains: Vec<Vec<u32>>,
    /// For each class, by metadata index: every interface it implements or extends, itself
    /// included when it is an interface. Sorted ids.
    interfaces: Vec<Vec<u32>>,
    /// For each type id, the concrete classes that are its subtypes, by metadata index, in
    /// metadata order.
    concrete: FxHashMap<u32, Vec<usize>>,
    /// Every concrete class, by metadata index, in metadata order: the concrete subtypes of
    /// `Object`.
    all_concrete: Vec<usize>,
}

impl SubtypeIndex {
    pub(crate) fn build(meta: &ProgramMetadata) -> Self {
        let mut names = Vec::new();
        let mut ids = FxHashMap::default();
        let mut intern = |name: &str| -> u32 {
            if let Some(&id) = ids.get(name) {
                return id;
            }
            let id = u32::try_from(names.len()).expect("fewer than 2^32 type names");
            names.push(name.to_owned());
            ids.insert(name.to_owned(), id);
            id
        };
        for class in &meta.classes {
            intern(&class.name);
            if let Some(sup) = &class.super_name {
                intern(sup);
            }
            for iface in &class.interfaces {
                intern(iface);
            }
        }

        let chains: Vec<Vec<u32>> = meta
            .classes
            .iter()
            .map(|class| {
                let mut chain = vec![ids[&class.name]];
                let mut cur = class.super_name.as_deref();
                while let Some(name) = cur {
                    chain.push(ids[name]);
                    cur = meta.get(name).and_then(|c| c.super_name.as_deref());
                }
                chain.sort_unstable();
                chain.dedup();
                chain
            })
            .collect();

        let interfaces: Vec<Vec<u32>> = (0..meta.classes.len())
            .map(|start| {
                let mut found = Vec::new();
                let mut visited = FxHashSet::default();
                let mut stack = vec![start];
                while let Some(idx) = stack.pop() {
                    if !visited.insert(idx) {
                        continue;
                    }
                    let info = &meta.classes[idx];
                    if info.is_interface {
                        found.push(ids[&info.name]);
                    }
                    for iface in &info.interfaces {
                        found.push(ids[iface]);
                        if let Some(&i) = meta.class_index.get(iface) {
                            stack.push(i);
                        }
                    }
                    if let Some(&s) = info
                        .super_name
                        .as_ref()
                        .and_then(|s| meta.class_index.get(s))
                    {
                        stack.push(s);
                    }
                }
                found.sort_unstable();
                found.dedup();
                found
            })
            .collect();

        let mut concrete: FxHashMap<u32, Vec<usize>> = FxHashMap::default();
        let mut all_concrete = Vec::new();
        for (idx, class) in meta.classes.iter().enumerate() {
            if class.is_interface || class.is_abstract {
                continue;
            }
            all_concrete.push(idx);
            for &id in &chains[idx] {
                if !meta.is_interface(&names[id as usize]) {
                    concrete.entry(id).or_default().push(idx);
                }
            }
            for &id in &interfaces[idx] {
                if meta.is_interface(&names[id as usize]) {
                    concrete.entry(id).or_default().push(idx);
                }
            }
        }

        Self {
            class_count: meta.classes.len(),
            names,
            ids,
            chains,
            interfaces,
            concrete,
            all_concrete,
        }
    }

    /// Whether the class at metadata index `sub` has `sup` on its superclass chain.
    pub(crate) fn chain_contains(&self, sub: usize, sup: &str) -> bool {
        self.ids
            .get(sup)
            .is_some_and(|id| self.chains[sub].binary_search(id).is_ok())
    }

    /// Whether the class at metadata index `sub` implements or extends the interface `sup`.
    pub(crate) fn implements(&self, sub: usize, sup: &str) -> bool {
        self.ids
            .get(sup)
            .is_some_and(|id| self.interfaces[sub].binary_search(id).is_ok())
    }

    /// The names of every interface the class at metadata index `class` implements or extends,
    /// sorted.
    pub(crate) fn interface_names(&self, class: usize) -> Vec<String> {
        let mut names: Vec<String> = self.interfaces[class]
            .iter()
            .map(|&id| self.names[id as usize].clone())
            .collect();
        names.sort_unstable();
        names
    }

    /// The concrete subtypes of the class or interface `target`, by metadata index, in
    /// metadata order.
    pub(crate) fn concrete_subtypes(&self, target: &str) -> &[usize] {
        if target == "java/lang/Object" {
            return &self.all_concrete;
        }
        self.ids
            .get(target)
            .and_then(|id| self.concrete.get(id))
            .map_or(&[], Vec::as_slice)
    }
}

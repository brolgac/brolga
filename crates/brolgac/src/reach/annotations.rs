//! An annotation table registration needs a live owner and a usable key. Visit each
//! registration once for each of its keys, once for its owner and once per lookup mode.
use std::sync::LazyLock;

use super::{Analysis, EdgeKind, RawNode};
use brolga_frontend::{
    ProgramMetadata,
    annotations::{HELPER, TABLE},
    mangle_method_symbol,
};
use rustc_hash::{FxHashMap, FxHashSet};

pub(super) static INSTALL: LazyLock<String> =
    LazyLock::new(|| mangle_method_symbol(TABLE, "install", "()V"));
static ENUMERATE: LazyLock<String> = LazyLock::new(|| {
    mangle_method_symbol(
        HELPER,
        "getDeclaredAnnotations",
        "(Ljava/lang/Class;)[Ljava/lang/annotation/Annotation;",
    )
});
static BY_TYPE: LazyLock<String> = LazyLock::new(|| {
    mangle_method_symbol(
        HELPER,
        "getDeclaredAnnotationsByType",
        "(Ljava/lang/Class;Ljava/lang/Class;)[Ljava/lang/annotation/Annotation;",
    )
});

#[derive(Default)]
pub(super) struct Pending {
    active: bool,
    enumerate: bool,
    by_type: bool,
    classes: FxHashSet<String>,
    waiting: FxHashMap<String, Vec<usize>>,
    reached: FxHashSet<usize>,
}

impl Pending {
    pub(super) fn new(metadata: &ProgramMetadata) -> Self {
        let mut result = Self::default();
        for (i, row) in metadata.annotations.iter().enumerate() {
            for key in [&row.owner, &row.annotation]
                .into_iter()
                .chain(&row.repeated)
            {
                result.waiting.entry(key.clone()).or_default().push(i);
            }
        }
        result
    }
}

impl Analysis<'_> {
    pub(super) fn annotation_class(&mut self, class: &str) {
        if self.metadata.annotations.is_empty() || self.annotations.classes.contains(class) {
            return;
        }
        let mut stack = vec![class.to_owned()];
        while let Some(name) = stack.pop() {
            if !self.annotations.classes.insert(name.clone()) {
                continue;
            }
            crate::program_facts::class_relations(self.metadata, &name, &mut stack);
            if let Some(indices) = self.annotations.waiting.remove(&name) {
                for i in indices {
                    self.annotation_row(i);
                }
            }
        }
    }

    pub(super) fn annotation_method(&mut self, symbol: &str) {
        if self.metadata.annotations.is_empty() {
            return;
        }
        if symbol == *INSTALL {
            self.annotations.active = true;
        } else if symbol == *ENUMERATE {
            self.annotations.enumerate = true;
        } else if symbol == *BY_TYPE {
            self.annotations.by_type = true;
        } else {
            return;
        }
        if self.annotations.active {
            for i in 0..self.metadata.annotations.len() {
                self.annotation_row(i);
            }
        }
    }

    fn annotation_row(&mut self, index: usize) {
        let pending = &mut self.annotations;
        let row = &self.metadata.annotations[index];
        if pending.active
            && pending.classes.contains(&row.owner)
            && (pending.enumerate
                || pending.classes.contains(&row.annotation)
                || (pending.by_type
                    && row
                        .repeated
                        .as_ref()
                        .is_some_and(|r| pending.classes.contains(r))))
            && pending.reached.insert(index)
        {
            let before =
                self.set_cause(|| RawNode::Method(INSTALL.clone()), EdgeKind::Registration);
            self.reach(&mangle_method_symbol(TABLE, &format!("add{index}"), "()V"));
            self.restore_cause(before);
        }
    }
}

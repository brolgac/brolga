//! The classes the compiler defines itself, without class files, and which calls to their
//! members compile. Lowering's own call classification decides, so this has no table of its own.

use brolga_frontend::{ClassOrigin, ProgramMetadata, hierarchy::build_program_metadata};
use rustc_hash::FxHashSet;

use crate::{
    layout::ProgramLayout,
    lowering::calls::{
        CallTarget, CallableFuncs, classify_special, classify_static, classify_virtual,
    },
};

/// The compiler's built-in classes and the layout lowering would give them.
pub struct Builtins {
    metadata: ProgramMetadata,
    layout: ProgramLayout,
}

impl Default for Builtins {
    fn default() -> Self {
        let metadata = build_program_metadata(Vec::new(), &[], None)
            .expect("built-in class metadata is well formed");
        let layout = ProgramLayout::build(&metadata, &Default::default());
        Self { metadata, layout }
    }
}

impl Builtins {
    /// Internal names of the classes the compiler defines itself, sorted.
    pub fn classes(&self) -> Vec<&str> {
        let mut names: Vec<&str> = self
            .metadata
            .classes
            .iter()
            .filter(|c| {
                matches!(
                    c.origin,
                    ClassOrigin::BuiltinCore | ClassOrigin::BuiltinEmitted
                )
            })
            .map(|c| c.name.as_str())
            .collect();
        names.sort_unstable();
        names
    }

    /// Whether a call to this member of a built-in class compiles. Constructors are `<init>`.
    pub fn call_compiles(
        &self,
        owner: &str,
        name: &str,
        descriptor: &str,
        is_static: bool,
    ) -> bool {
        let none: FxHashSet<String> = FxHashSet::default();
        let funcs = CallableFuncs {
            defined: &none,
            removed: &none,
        };
        let target = if name == "<init>" {
            classify_special(&self.metadata, &funcs, owner, name, descriptor)
        } else if is_static {
            classify_static(&self.metadata, &funcs, owner, name, descriptor)
        } else {
            classify_virtual(
                &self.metadata,
                self.layout.view(&self.metadata),
                &funcs,
                owner,
                name,
                descriptor,
            )
        };
        !matches!(target, CallTarget::Unresolved(_))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn builtin_members_follow_call_classification() {
        let builtins = Builtins::default();
        let classes = builtins.classes();
        for class in ["java/lang/Object", "java/lang/Class", "java/lang/Throwable"] {
            assert!(classes.contains(&class), "{class} is built in");
        }
        assert!(builtins.call_compiles("java/lang/Object", "hashCode", "()I", false));
        assert!(builtins.call_compiles(
            "java/lang/Exception",
            "getMessage",
            "()Ljava/lang/String;",
            false
        ));
        assert!(builtins.call_compiles(
            "java/lang/RuntimeException",
            "<init>",
            "(Ljava/lang/String;)V",
            false
        ));
        assert!(!builtins.call_compiles("java/lang/Object", "wait", "()V", false));
        assert!(builtins.call_compiles("java/lang/Exception", "printStackTrace", "()V", false));
        assert!(builtins.call_compiles("java/lang/Class", "desiredAssertionStatus", "()Z", false));
        assert!(!builtins.call_compiles(
            "java/lang/Class",
            "getMethods",
            "()[Ljava/lang/reflect/Method;",
            false
        ));
    }
}

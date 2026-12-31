//! The `main` method a program starts at, chosen as the JDK 25 launcher chooses it (JLS
//! 12.1.4), and the method synthesized to call it when it is not a `static void main(String[])`.

use pliron::{
    builtin::{op_interfaces::OneResultInterface, ops::FuncOp, types::FunctionType},
    context::{Context, Ptr},
    linked_list::ContainsLinkedList,
    op::Op,
    operation::Operation,
};
use rustc_hash::FxHashMap;

use crate::{
    FrontendError,
    descriptor::JvmType,
    finding::{BytecodeSite, Finding, FindingLocation, LoadFailure, MethodId},
    hierarchy::{ClassInfo, MethodInfo, ProgramMetadata, Visibility},
    java_dialect::{
        JavaInitClassOp, JavaInvokeSpecialOp, JavaInvokeStaticOp, JavaNewOp, JavaReturnOp,
        jvm_type_to_pliron,
    },
    lifter::make_ident,
    mangle_method_symbol,
};

const MAIN: &str = "main";
const WITH_ARGS: &str = "([Ljava/lang/String;)V";
const NO_ARGS: &str = "()V";
/// The synthesized method's name. No class file can declare it, because of the `<`.
const LAUNCHER: &str = "<launch>";

/// The `main` that launching `class` runs.
#[derive(Debug, Clone)]
pub(crate) struct Launch {
    class: String,
    /// The class or interface that declares the method.
    owner: String,
    descriptor: &'static str,
    is_static: bool,
    /// Whether the JVM could load `class`.
    loadable: bool,
}

impl Launch {
    /// A `main(String[])` is preferred to a `main()`, whether either is static or inherited. The
    /// preferred method is the only one tried: if it cannot be called, the launch fails.
    pub(crate) fn of(metadata: &ProgramMetadata, class: &str) -> Result<Self, FrontendError> {
        let missing = || match metadata.load_failure_of(class) {
            Some(failure) => unloadable(class, failure),
            None => FrontendError::MissingMain(class.replace('/', ".")),
        };
        let info = metadata
            .get(class)
            .ok_or_else(|| FrontendError::MissingMainClass(class.replace('/', ".")))?;
        let (owner, method, descriptor) = [WITH_ARGS, NO_ARGS]
            .into_iter()
            .find_map(|descriptor| {
                let (owner, method) = main_method(metadata, info, descriptor)?;
                Some((owner, method, descriptor))
            })
            .ok_or_else(missing)?;
        let mut launch = Self {
            class: class.to_owned(),
            owner: owner.name.clone(),
            descriptor,
            is_static: method.is_static,
            loadable: true,
        };
        if let Some(failure) = metadata.load_failure_of(class) {
            // When `main`'s own class cannot be loaded either, the program starts at `main`,
            // which is refused like any method of that class, so that a check can report it.
            if metadata.load_failure_of(&owner.name).is_none() {
                return Err(unloadable(class, failure));
            }
            launch.loadable = false;
            return Ok(launch);
        }
        if !method.is_static {
            if info.is_abstract || info.is_interface {
                return Err(FrontendError::AbstractMain(class.replace('/', ".")));
            }
            let constructs = info.methods.iter().any(|m| {
                m.name == "<init>" && m.descriptor == NO_ARGS && m.visibility != Visibility::Private
            });
            if !constructs {
                return Err(FrontendError::NoMainConstructor(class.replace('/', ".")));
            }
        }
        if method.is_abstract || method.is_native {
            return Err(missing());
        }
        Ok(launch)
    }

    /// Whether the program's startup code cannot call the method itself.
    pub(crate) fn needs_launcher(&self) -> bool {
        self.loadable && !(self.is_static && self.descriptor == WITH_ARGS)
    }

    /// The symbol the program starts at. In a program that can be built, it takes the argument
    /// array.
    pub(crate) fn entry_symbol(&self) -> String {
        if self.needs_launcher() {
            mangle_method_symbol(&self.class, LAUNCHER, WITH_ARGS)
        } else {
            mangle_method_symbol(&self.owner, MAIN, self.descriptor)
        }
    }

    /// Adds the launcher to the launched class's methods, after those of its class file.
    pub(crate) fn declare_launcher(&self, metadata: &mut ProgramMetadata) {
        let class = metadata.class_index[&self.class];
        metadata.classes[class].methods.push(MethodInfo {
            name: LAUNCHER.to_owned(),
            descriptor: WITH_ARGS.to_owned(),
            symbol: self.entry_symbol(),
            visibility: Visibility::Private,
            is_static: true,
            is_abstract: false,
            is_final: false,
            is_native: false,
            is_synthetic: true,
            is_bridge: false,
            is_synchronized: false,
            is_runtime: false,
            declared_exceptions: Vec::new(),
        });
    }

    pub(crate) fn launcher_id(&self) -> MethodId {
        MethodId {
            class: self.class.clone(),
            name: LAUNCHER.to_owned(),
            descriptor: WITH_ARGS.to_owned(),
        }
    }

    pub(crate) fn main_id(&self) -> MethodId {
        MethodId {
            class: self.owner.clone(),
            name: MAIN.to_owned(),
            descriptor: self.descriptor.to_owned(),
        }
    }

    /// Builds the launcher: for an instance method it constructs the class with its constructor
    /// without parameters, then it calls `main`, passing the argument array if `main` takes one.
    pub(crate) fn emit_launcher(
        &self,
        ctx: &mut Context,
        metadata: &ProgramMetadata,
        op_locations: &mut FxHashMap<Ptr<Operation>, BytecodeSite>,
    ) -> FuncOp {
        let site = BytecodeSite {
            bytecode_offset: 0,
            line: None,
        };
        let args_ty =
            jvm_type_to_pliron(ctx, &JvmType::Reference("[Ljava/lang/String;".to_owned()));
        let func_ty = FunctionType::get(ctx, vec![args_ty], vec![]);
        let func = FuncOp::new(ctx, make_ident(&self.entry_symbol()), func_ty);
        let bb = func.get_entry_block(ctx);
        let args = bb.deref(ctx).get_argument(0);

        let target = if self.is_static {
            &self.owner
        } else {
            &self.class
        };
        if metadata.needs_init(target) {
            JavaInitClassOp::new(ctx, target.clone())
                .get_operation()
                .insert_at_back(bb, ctx);
        }
        let mut operands = Vec::new();
        if !self.is_static {
            let new = JavaNewOp::new(ctx, self.class.clone());
            new.get_operation().insert_at_back(bb, ctx);
            let object = new.get_result(ctx);
            let init = JavaInvokeSpecialOp::new(
                ctx,
                self.class.clone(),
                "<init>",
                NO_ARGS,
                vec![object],
                None,
            );
            init.get_operation().insert_at_back(bb, ctx);
            operands.push(object);
        }
        if self.descriptor == WITH_ARGS {
            operands.push(args);
        }
        // The new object's class is exactly the launched one, so the method found for that
        // class is the one that runs and no dispatch is needed.
        let call = if self.is_static {
            JavaInvokeStaticOp::new(
                ctx,
                self.owner.clone(),
                MAIN,
                self.descriptor,
                operands,
                None,
            )
            .get_operation()
        } else {
            JavaInvokeSpecialOp::new(
                ctx,
                self.owner.clone(),
                MAIN,
                self.descriptor,
                operands,
                None,
            )
            .get_operation()
        };
        call.insert_at_back(bb, ctx);
        JavaReturnOp::new(ctx, None)
            .get_operation()
            .insert_at_back(bb, ctx);
        for op in bb.deref(ctx).iter(ctx) {
            op_locations.insert(op, site);
        }
        func
    }
}

/// The refusal of a launched class that the JVM could not load.
fn unloadable(class: &str, failure: &LoadFailure) -> FrontendError {
    let main = MethodId {
        class: class.to_owned(),
        name: MAIN.to_owned(),
        descriptor: WITH_ARGS.to_owned(),
    };
    FrontendError::Unsupported(Box::new(Finding::unsupported(
        failure.clone().into(),
        FindingLocation::from_method_site(&main, None),
    )))
}

/// The method `main` with `descriptor` that is not private and that `class` declares, takes from
/// a superclass or else takes from an interface as a default method.
///
/// The launcher also finds a package-private method of a superclass in another package, which
/// `class` does not inherit in the language's sense.
fn main_method<'m>(
    metadata: &'m ProgramMetadata,
    class: &'m ClassInfo,
    descriptor: &str,
) -> Option<(&'m ClassInfo, &'m MethodInfo)> {
    let declared = |info: &'m ClassInfo| {
        info.methods.iter().find(|m| {
            m.name == MAIN && m.descriptor == descriptor && m.visibility != Visibility::Private
        })
    };
    let mut current = Some(class);
    while let Some(info) = current {
        if let Some(method) = declared(info) {
            return Some((info, method));
        }
        current = info.super_name.as_deref().and_then(|s| metadata.get(s));
    }
    let defaults: Vec<(&ClassInfo, &MethodInfo)> = metadata
        .transitive_interfaces_by_walk(&class.name)
        .iter()
        .filter(|name| **name != class.name)
        .filter_map(|name| metadata.get(name))
        .filter_map(|info| declared(info).map(|method| (info, method)))
        .filter(|(_, method)| !method.is_static && !method.is_abstract)
        .collect();
    // The most specific one: no other declaring interface extends its interface.
    defaults.iter().copied().find(|(info, _)| {
        !defaults.iter().any(|(other, _)| {
            other.name != info.name && metadata.is_subtype_by_walk(&other.name, &info.name)
        })
    })
}

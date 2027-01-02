//! Class resolution at the instruction that needs it (JVMS 5.4.3 and 6.5).

use super::*;
use crate::finding::LoadFailure;

pub(super) struct Dependencies {
    set_aside: FxHashSet<String>,
    required: bool,
    /// Verification resolves catch types even in methods that are never called.
    pub(super) verification: FxHashMap<String, FindingKind>,
}

impl Dependencies {
    pub(super) fn new(
        metadata: &ProgramMetadata,
        files: &[ClassFile],
        set_aside: FxHashSet<String>,
        required: bool,
    ) -> Result<Self, FrontendError> {
        let mut result = Self {
            set_aside,
            required,
            verification: FxHashMap::default(),
        };
        for file in files {
            let class = file.class_name()?.to_str_lossy();
            if is_library_class(&class) {
                continue;
            }
            let cp = &file.constant_pool;
            let catches = file
                .methods
                .iter()
                .flat_map(|m| &m.attributes)
                .filter_map(|a| match a {
                    Attribute::Code {
                        exception_table, ..
                    } => Some(exception_table),
                    _ => None,
                })
                .flatten()
                .filter(|entry| entry.catch_type != 0);
            for entry in catches {
                let name = cp.try_get_class(entry.catch_type)?.to_str_lossy();
                if let Some(kind) = result.missing(metadata, &name) {
                    result.verification.insert(class.into_owned(), kind);
                    break;
                }
            }
        }
        if !result.verification.is_empty() {
            // Linking precedes initialization (JVMS 5.4). OpenJDK verifies the superclass
            // and all direct interfaces, even those with no default method, before the
            // class itself. The layout already puts each supertype before its subtypes.
            for class in &metadata.classes {
                if let Some(kind) = class
                    .super_name
                    .iter()
                    .chain(&class.interfaces)
                    .find_map(|parent| result.verification.get(parent))
                {
                    result.verification.insert(class.name.clone(), kind.clone());
                }
            }
        }
        Ok(result)
    }

    pub(super) fn missing(&self, metadata: &ProgramMetadata, name: &str) -> Option<FindingKind> {
        let class = element_class(name)?;
        let missing = |name: &str| crate::hierarchy::optional_dependency(name, &self.set_aside);
        if !metadata.unloadable.is_empty()
            && let Some(LoadFailure::MissingSupertype(reason)) = metadata.unloadable.get(class)
        {
            return missing(&reason.supertype)
                .then(|| FindingKind::MissingSupertype(reason.clone()));
        }
        (metadata.get(class).is_none() && missing(class)).then(|| FindingKind::UnresolvedClass {
            class: class.to_owned(),
            annotation: None,
        })
    }

    /// The finding for a missing dependency, which `missing-dependencies` makes a warning or
    /// an error.
    pub(super) fn finding(&self, kind: FindingKind, location: FindingLocation) -> Finding {
        if self.required {
            Finding::unsupported(kind, location)
        } else {
            Finding::ignored(kind, location)
        }
    }
}

impl MethodLifter<'_> {
    pub(super) fn missing_dependency(
        &self,
        class: &str,
        instr: &Instruction,
    ) -> Result<Option<FindingKind>, FrontendError> {
        let Some(kind) = self.dependencies.missing(self.metadata, class) else {
            return Ok(None);
        };
        let FindingKind::UnresolvedClass { class: missing, .. } = kind else {
            return Ok(Some(kind));
        };
        let kind = match instr {
            Instruction::Getfield(index)
            | Instruction::Putfield(index)
            | Instruction::Getstatic(index)
            | Instruction::Putstatic(index) => {
                let (name, descriptor) = self.member_name(*self.cp.try_get_field_ref(*index)?.1)?;
                FindingKind::UnresolvedField {
                    owner: class.to_owned(),
                    name: name.into_owned(),
                    descriptor: descriptor.into_owned(),
                    is_static: matches!(
                        instr,
                        Instruction::Getstatic(_) | Instruction::Putstatic(_)
                    ),
                    missing_class: Some(missing),
                }
            }
            Instruction::Invokevirtual(index)
            | Instruction::Invokespecial(index)
            | Instruction::Invokestatic(index)
            | Instruction::Invokeinterface(index, _) => {
                let (name, descriptor) = self.member_name(self.either_method_ref(*index)?.1)?;
                let call_kind = match instr {
                    Instruction::Invokevirtual(_) => CallKind::Virtual,
                    Instruction::Invokespecial(_) => CallKind::Special,
                    Instruction::Invokestatic(_) => CallKind::Static,
                    _ => CallKind::Interface,
                };
                FindingKind::UnresolvedMethod {
                    call_kind,
                    owner: class.to_owned(),
                    name: name.into_owned(),
                    descriptor: descriptor.into_owned(),
                    missing_class: Some(missing),
                }
            }
            _ => FindingKind::UnresolvedClass {
                class: missing,
                annotation: None,
            },
        };
        Ok(Some(kind))
    }

    pub(super) fn lift_missing(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        stack: &mut Vec<Value>,
        pc: usize,
        instr: &Instruction,
        kind: FindingKind,
    ) -> Result<StepOutcome, FrontendError> {
        let class = kind
            .missing_class()
            .expect("a resolution failure names the missing class");
        // An unresolved array constant names the array. A missing ancestor names itself.
        let array = if matches!(kind, FindingKind::UnresolvedClass { .. }) {
            self.classes_named(pc, instr)?
                .into_iter()
                .find(|name| name.starts_with('[') && element_class(name) == Some(class))
        } else {
            None
        };
        let message = array.as_deref().unwrap_or(class);
        let result = if matches!(
            instr,
            Instruction::Instanceof(_) | Instruction::Checkcast(_)
        ) {
            // Null needs no resolution. The successful path can only produce null or false.
            let object = pop(stack, "type test")?;
            let null = JavaConstNullOp::new(self.ctx);
            null.get_operation().insert_at_back(*bb, self.ctx);
            let test =
                JavaRefCmpOp::new(self.ctx, JavaCmpPred::Eq, object, null.get_result(self.ctx));
            test.get_operation().insert_at_back(*bb, self.ctx);
            let ok = BasicBlock::new(self.ctx, None, vec![]);
            let mut fail = BasicBlock::new(self.ctx, None, vec![]);
            ok.insert_at_back(self.func_region, self.ctx);
            fail.insert_at_back(self.func_region, self.ctx);
            let branch = JavaCondBrOp::new(
                self.ctx,
                test.get_result(self.ctx),
                ok,
                vec![],
                fail,
                vec![],
            );
            branch.get_operation().insert_at_back(*bb, self.ctx);
            self.throw_missing(&mut fail, pc, message, class)?;
            *bb = ok;
            if matches!(instr, Instruction::Instanceof(_)) {
                let zero = JavaConstIntOp::new(self.ctx, 0);
                zero.get_operation().insert_at_back(ok, self.ctx);
                stack.push(zero.get_result(self.ctx));
            } else {
                stack.push(null.get_result(self.ctx));
            }
            StepOutcome::Continue
        } else {
            self.throw_missing(bb, pc, message, class)?
        };
        self.report_missing(pc, kind);
        Ok(result)
    }

    /// OpenJDK wraps a verification failure while defining the closure class
    /// (as distinct from resolving its bootstrap arguments) in InternalError.
    pub(super) fn lift_missing_closure(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        pc: usize,
        kind: FindingKind,
    ) -> Result<StepOutcome, FrontendError> {
        let class = kind
            .missing_class()
            .expect("verification names a missing class");
        let cause = self.missing_error(bb, pc, class, class)?;
        let message = format!("java.lang.NoClassDefFoundError: {class}");
        let error = self.new_exception(bb, "java/lang/InternalError", &message, pc)?;
        self.set_cause(bb, pc, error, cause)?;
        self.report_missing(pc, kind);
        self.emit_throw(*bb, error, pc)
    }

    fn report_missing(&mut self, pc: usize, mut kind: FindingKind) {
        let mut location = self.location_for_pc(pc);
        if let Some(id) = crate::annotations::factory_index(self.class_name)
            && let FindingKind::UnresolvedClass { annotation, .. } = &mut kind
        {
            let registration = self
                .metadata
                .annotations
                .get(id)
                .expect("a generated factory belongs to a registration");
            *annotation = Some(registration.annotation.clone());
            location = FindingLocation {
                class: registration.owner.clone(),
                method_name: String::new(),
                method_descriptor: String::new(),
                bytecode_offset: None,
                line: None,
            };
        }
        let finding = self.dependencies.finding(kind, location);
        self.findings.push(finding);
    }

    fn throw_missing(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        pc: usize,
        message: &str,
        class: &str,
    ) -> Result<StepOutcome, FrontendError> {
        let error = self.missing_error(bb, pc, message, class)?;
        self.emit_throw(*bb, error, pc)
    }

    fn missing_error(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        pc: usize,
        message: &str,
        class: &str,
    ) -> Result<Value, FrontendError> {
        let error = self.new_exception(bb, "java/lang/NoClassDefFoundError", message, pc)?;
        let cause = self.new_exception(
            bb,
            "java/lang/ClassNotFoundException",
            &class.replace('/', "."),
            pc,
        )?;
        self.set_cause(bb, pc, error, cause)?;
        Ok(error)
    }

    fn set_cause(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        pc: usize,
        error: Value,
        cause: Value,
    ) -> Result<(), FrontendError> {
        let throwable = jvm_type_to_pliron(
            self.ctx,
            &JvmType::Reference("java/lang/Throwable".to_owned()),
        );
        // The fresh error has this exact implementation of initCause.
        let set = JavaInvokeSpecialOp::new(
            self.ctx,
            "java/lang/Throwable",
            "initCause",
            "(Ljava/lang/Throwable;)Ljava/lang/Throwable;",
            vec![error, cause],
            Some(throwable),
        );
        set.get_operation().insert_at_back(*bb, self.ctx);
        self.emit_exception_check_if_guarded(bb, pc)
    }
}

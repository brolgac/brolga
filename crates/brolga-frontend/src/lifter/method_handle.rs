//! `MethodHandle.invokeExact`. The class file gives each site its type, so the site becomes a
//! check that the handle has that type, the checks of each segment it passes, and one call to C
//! whose signature follows from the site's Java types. The only handles are downcall handles.
//!
//! The order of the checks is the JVM's: the type, then the function's address, then each
//! argument. Nothing between the checks and the call runs code of the program.

use pliron::{
    basic_block::BasicBlock, builtin::op_interfaces::OneResultInterface, context::Ptr, op::Op,
    r#type::TypeHandle, value::Value,
};

use super::{MethodLifter, ResolvedCallSite, StepOutcome};
use crate::{
    FrontendError,
    descriptor::{JvmType, parse_field_descriptor, parse_method_descriptor},
    java_dialect::{
        CSignature, CType, JavaBrOp, JavaCCallOp, JavaCondBrOp, JavaConstDoubleOp,
        JavaConstFloatOp, JavaConstIntOp, JavaConstLongOp, JavaConstNullOp, JavaConstStringOp,
        JavaInvokeStaticOp, JavaInvokeVirtualOp, JavaUpcastOp, jvm_type_to_pliron,
    },
};

pub(super) const METHOD_HANDLE: &str = "java/lang/invoke/MethodHandle";
pub(super) const INVOKE_EXACT: &str = "invokeExact";

const DOWNCALL_HANDLE: &str = "java/lang/invoke/DowncallHandle";
const REGION: &str = "brolga/internal/foreign/Region";
const MEMORY_SEGMENT: &str = "java/lang/foreign/MemorySegment";

/// What one `invokeExact` passes to C and gets back.
struct CShape {
    signature: CSignature,
    /// Whether each parameter is a segment, whose address is what C gets.
    segments: Vec<bool>,
    returns_segment: bool,
}

/// The C type that stands for `ty`, and whether it is a segment. `None` for a type no layout
/// carries, which no handle has.
fn carried(ty: &JvmType) -> Option<(CType, bool)> {
    Some(match ty {
        JvmType::Boolean => (CType::Bool, false),
        JvmType::Byte => (CType::I8, false),
        JvmType::Char => (CType::U16, false),
        JvmType::Short => (CType::I16, false),
        JvmType::Int => (CType::I32, false),
        JvmType::Long => (CType::I64, false),
        JvmType::Float => (CType::F32, false),
        JvmType::Double => (CType::F64, false),
        JvmType::Reference(name) if name == MEMORY_SEGMENT => (CType::I64, true),
        JvmType::Reference(_) => return None,
    })
}

fn c_shape(params: &[JvmType], returned: Option<&JvmType>) -> Option<CShape> {
    let params: Vec<_> = params.iter().map(carried).collect::<Option<_>>()?;
    let result = match returned {
        Some(ty) => Some(carried(ty)?),
        None => None,
    };
    Some(CShape {
        segments: params.iter().map(|&(_, segment)| segment).collect(),
        returns_segment: result.is_some_and(|(_, segment)| segment),
        signature: CSignature {
            params: params.iter().map(|&(ty, _)| ty).collect(),
            result: result.map(|(ty, _)| ty),
        },
    })
}

impl<'a> MethodLifter<'a> {
    /// Lifts `handle.invokeExact(...)`, with the handle as the first of the site's arguments.
    pub(super) fn lift_invoke_exact(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        stack: &mut Vec<Value>,
        pc: usize,
        site: ResolvedCallSite<'a>,
    ) -> Result<StepOutcome, FrontendError> {
        let descriptor = parse_method_descriptor(&site.descriptor)?;
        let (&handle, args) = site.args.split_first().expect("invokeExact has a receiver");
        let shape = c_shape(&descriptor.params, descriptor.return_type.as_ref());

        let key = self.emit_text(*bb, &site.descriptor);
        let found = self.written_type(&descriptor.params, descriptor.return_type.as_ref());
        let found = self.emit_text(*bb, &found);
        let call_ty = format!("L{DOWNCALL_HANDLE};");
        let enter = format!("(L{METHOD_HANDLE};Ljava/lang/String;Ljava/lang/String;){call_ty}");
        let call = self
            .emit_static(
                bb,
                pc,
                DOWNCALL_HANDLE,
                "enter",
                &enter,
                vec![handle, key, found],
            )?
            .expect("enter returns the handle");

        let Some(shape) = shape else {
            // No handle has this type, so `enter` has thrown. The code that follows still needs
            // a value of the right type to type-check.
            if let Some(ty) = &descriptor.return_type {
                let value = self.emit_zero(*bb, ty);
                stack.push(value);
            }
            return Ok(StepOutcome::Continue);
        };

        // A first segment argument is the function itself for a handle that holds no address.
        let raw = if shape.segments.first() == Some(&true) {
            self.emit_either_call(bb, pc, call, args, &shape)?
        } else {
            self.emit_held_call(bb, pc, call, args, &shape, 0)?
        };

        match raw {
            Some(raw) if shape.returns_segment => {
                let returned = self
                    .emit_virtual(
                        bb,
                        pc,
                        "returned",
                        &format!("(J)L{MEMORY_SEGMENT};"),
                        vec![call, raw],
                    )?
                    .expect("returned gives a segment");
                stack.push(returned);
            }
            Some(raw) => stack.push(raw),
            None => {}
        }
        Ok(StepOutcome::Continue)
    }

    /// The call of a site whose first argument is a segment: the handle may hold its function,
    /// or take it from that argument.
    fn emit_either_call(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        pc: usize,
        call: Value,
        args: &[Value],
        shape: &CShape,
    ) -> Result<Option<Value>, FrontendError> {
        let takes = self
            .emit_virtual(bb, pc, "takesFunction", "()Z", vec![call])?
            .expect("takesFunction answers");
        let result = shape.signature.result.map(|c| self.c_value_type(c));
        let passed_bb = BasicBlock::new(self.ctx, None, vec![]);
        let held_bb = BasicBlock::new(self.ctx, None, vec![]);
        let join_bb = BasicBlock::new(self.ctx, None, result.into_iter().collect());
        for block in [passed_bb, held_bb, join_bb] {
            block.insert_at_back(self.func_region, self.ctx);
        }
        let branch = JavaCondBrOp::new(self.ctx, takes, passed_bb, vec![], held_bb, vec![]);
        branch.get_operation().insert_at_back(*bb, self.ctx);

        let mut cur = passed_bb;
        let function = self
            .emit_static(
                &mut cur,
                pc,
                DOWNCALL_HANDLE,
                "passedFunction",
                &format!("(L{MEMORY_SEGMENT};)J"),
                vec![args[0]],
            )?
            .expect("passedFunction gives an address");
        let value = self.emit_c_call(&mut cur, pc, function, args, shape, 1)?;
        let out = JavaBrOp::new(self.ctx, join_bb, value.into_iter().collect());
        out.get_operation().insert_at_back(cur, self.ctx);

        let mut cur = held_bb;
        let value = self.emit_held_call(&mut cur, pc, call, args, shape, 0)?;
        let out = JavaBrOp::new(self.ctx, join_bb, value.into_iter().collect());
        out.get_operation().insert_at_back(cur, self.ctx);

        *bb = join_bb;
        Ok(result.map(|_| join_bb.deref(self.ctx).get_argument(0)))
    }

    /// The call of the function the handle holds.
    fn emit_held_call(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        pc: usize,
        call: Value,
        args: &[Value],
        shape: &CShape,
        first: usize,
    ) -> Result<Option<Value>, FrontendError> {
        let function = self
            .emit_virtual(bb, pc, "function", "()J", vec![call])?
            .expect("function gives an address");
        self.emit_c_call(bb, pc, function, args, shape, first)
    }

    /// Calls C at `function` with the site's arguments from `first` on, each segment checked and
    /// turned into its address in that order.
    fn emit_c_call(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        pc: usize,
        function: Value,
        args: &[Value],
        shape: &CShape,
        first: usize,
    ) -> Result<Option<Value>, FrontendError> {
        let mut passed = Vec::with_capacity(args.len() - first);
        for (&arg, &segment) in args.iter().zip(&shape.segments).skip(first) {
            passed.push(if segment {
                self.emit_static(
                    bb,
                    pc,
                    REGION,
                    "argument",
                    &format!("(L{MEMORY_SEGMENT};)J"),
                    vec![arg],
                )?
                .expect("argument gives an address")
            } else {
                arg
            });
        }
        let signature = CSignature {
            params: shape.signature.params[first..].to_vec(),
            result: shape.signature.result,
        };
        let result = signature.result.map(|c| self.c_value_type(c));
        let op = JavaCCallOp::new(self.ctx, &signature, function, passed, result);
        op.get_operation().insert_at_back(*bb, self.ctx);
        Ok(result.map(|_| op.get_operation().deref(self.ctx).get_result(0)))
    }

    /// The type of the Java value that stands for `ty`.
    fn c_value_type(&mut self, ty: CType) -> TypeHandle {
        let java = match ty {
            CType::Bool | CType::I8 | CType::U16 | CType::I16 | CType::I32 => JvmType::Int,
            CType::I64 => JvmType::Long,
            CType::F32 => JvmType::Float,
            CType::F64 => JvmType::Double,
        };
        jvm_type_to_pliron(self.ctx, &java)
    }

    fn emit_static(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        pc: usize,
        owner: &str,
        name: &str,
        descriptor: &str,
        args: Vec<Value>,
    ) -> Result<Option<Value>, FrontendError> {
        let result = self.returned_type(descriptor)?;
        let op = JavaInvokeStaticOp::new(self.ctx, owner, name, descriptor, args, result);
        op.get_operation().insert_at_back(*bb, self.ctx);
        let value = result.map(|_| op.get_operation().deref(self.ctx).get_result(0));
        self.emit_exception_check_if_guarded(bb, pc)?;
        Ok(value)
    }

    /// A call of a method of the downcall handle that is the first of `args`.
    fn emit_virtual(
        &mut self,
        bb: &mut Ptr<BasicBlock>,
        pc: usize,
        name: &str,
        descriptor: &str,
        args: Vec<Value>,
    ) -> Result<Option<Value>, FrontendError> {
        let result = self.returned_type(descriptor)?;
        let op =
            JavaInvokeVirtualOp::new(self.ctx, DOWNCALL_HANDLE, name, descriptor, args, result);
        op.get_operation().insert_at_back(*bb, self.ctx);
        let value = result.map(|_| op.get_operation().deref(self.ctx).get_result(0));
        self.emit_exception_check_if_guarded(bb, pc)?;
        Ok(value)
    }

    fn returned_type(&mut self, descriptor: &str) -> Result<Option<TypeHandle>, FrontendError> {
        let signature = parse_method_descriptor(descriptor)?;
        Ok(signature
            .return_type
            .as_ref()
            .map(|ty| jvm_type_to_pliron(self.ctx, ty)))
    }

    fn emit_text(&mut self, bb: Ptr<BasicBlock>, text: &str) -> Value {
        let op = JavaConstStringOp::new(self.ctx, text.encode_utf16().collect());
        op.get_operation().insert_at_back(bb, self.ctx);
        op.get_result(self.ctx)
    }

    /// The zero of `ty`, or null of that reference type.
    fn emit_zero(&mut self, bb: Ptr<BasicBlock>, ty: &JvmType) -> Value {
        let (op, value) = match ty {
            JvmType::Long => {
                let op = JavaConstLongOp::new(self.ctx, 0);
                (op.get_operation(), op.get_result(self.ctx))
            }
            JvmType::Float => {
                let op = JavaConstFloatOp::new(self.ctx, 0.0);
                (op.get_operation(), op.get_result(self.ctx))
            }
            JvmType::Double => {
                let op = JavaConstDoubleOp::new(self.ctx, 0.0);
                (op.get_operation(), op.get_result(self.ctx))
            }
            JvmType::Reference(_) => {
                let null = JavaConstNullOp::new(self.ctx);
                null.get_operation().insert_at_back(bb, self.ctx);
                let null = null.get_result(self.ctx);
                let ty = jvm_type_to_pliron(self.ctx, ty);
                let op = JavaUpcastOp::new(self.ctx, null, ty);
                (
                    op.get_operation(),
                    op.get_operation().deref(self.ctx).get_result(0),
                )
            }
            _ => {
                let op = JavaConstIntOp::new(self.ctx, 0);
                (op.get_operation(), op.get_result(self.ctx))
            }
        };
        op.insert_at_back(bb, self.ctx);
        value
    }

    /// A method type as `MethodType.toString` writes it: each class by its simple name.
    fn written_type(&self, params: &[JvmType], returned: Option<&JvmType>) -> String {
        let params: Vec<_> = params.iter().map(|ty| self.written(ty)).collect();
        let returned = returned.map_or_else(|| "void".to_owned(), |ty| self.written(ty));
        format!("({}){returned}", params.join(","))
    }

    fn written(&self, ty: &JvmType) -> String {
        let name = match ty {
            JvmType::Boolean => "boolean",
            JvmType::Byte => "byte",
            JvmType::Char => "char",
            JvmType::Short => "short",
            JvmType::Int => "int",
            JvmType::Long => "long",
            JvmType::Float => "float",
            JvmType::Double => "double",
            JvmType::Reference(name) if name.starts_with('[') => {
                let element = parse_field_descriptor(&name[1..])
                    .expect("an array descriptor names its element type");
                return self.written(&element) + "[]";
            }
            JvmType::Reference(name) => {
                return match self.metadata.get(name) {
                    Some(class) => class.declared_names.simple.clone(),
                    None => name
                        .rsplit_once('/')
                        .map_or(name.as_str(), |(_, s)| s)
                        .to_owned(),
                };
            }
        };
        name.to_owned()
    }
}

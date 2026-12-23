//! The JIT module every `--run` defines into, and the rules that keep its relocations in reach.
//!
//! x86-64 compiles position-independent code, so a symbol's address is loaded from a slot that
//! `cranelift-jit` places behind the loading function. No load depends on how far apart two
//! allocations are.

use cranelift_codegen::{
    CodegenError, Context,
    binemit::Reloc,
    control::ControlPlane,
    ir::{Function, GlobalValueData, Signature},
    isa::TargetIsa,
};
use cranelift_jit::JITModule;
use cranelift_module::{
    DataDescription, DataId, FuncId, Linkage, Module, ModuleDeclarations, ModuleError, ModuleReloc,
    ModuleResult,
};
use target_lexicon::Architecture;

/// The bytes `cranelift-jit` reserves behind a function for each branch relocation.
const VENEER_BYTES: usize = 16;

/// The bytes it reserves for each address slot.
const SLOT_BYTES: usize = 8;

/// The longest allocation a signed 32-bit displacement spans.
const DISPLACEMENT_REACH: usize = i32::MAX as usize;

/// The longest allocation an aarch64 `bl` spans, whose signed offset counts 2^25 instructions of
/// 4 bytes each way.
const ARM64_CALL_REACH: usize = 1 << 27;

/// A [`JITModule`] that checks every function it is given before the relocations are applied.
pub struct JitModule {
    inner: JITModule,
}

impl JitModule {
    pub(super) fn new(inner: JITModule) -> Self {
        Self { inner }
    }

    #[allow(
        clippy::result_large_err,
        reason = "The error `JITModule` returns, passed on."
    )]
    pub(crate) fn finalize_definitions(&mut self) -> ModuleResult<()> {
        self.inner.finalize_definitions()
    }

    pub(crate) fn get_finalized_function(&self, id: FuncId) -> *const u8 {
        self.inner.get_finalized_function(id)
    }

    /// # Safety
    /// As [`JITModule::free_memory`].
    pub(crate) unsafe fn free_memory(self) {
        // SAFETY: the caller upholds the contract of `JITModule::free_memory`.
        unsafe { self.inner.free_memory() }
    }
}

/// Panics when `func` takes the address of a symbol plus an offset, which the backend adds with
/// an instruction whose immediate holds 32 bits.
pub(super) fn assert_symbols_unoffset(func: &Function) {
    for data in func.global_values.values() {
        if let GlobalValueData::Symbol { offset, .. } = data {
            assert_eq!(offset.bits(), 0, "a symbol is referenced at offset 0");
        }
    }
}

/// Checks the relocations of a function of `code_bytes` bytes.
///
/// The veneers and slots follow the code in one allocation, so the whole allocation has to stay
/// within the shortest reach among the relocations.
///
/// # Panics
/// On a relocation kind not known to hold at any distance. A kind that a `cranelift` upgrade
/// brings in is refused until it is listed here.
#[allow(
    clippy::result_large_err,
    reason = "The error the `Module` methods return."
)]
fn check_reach(
    architecture: Architecture,
    code_bytes: usize,
    relocs: impl Iterator<Item = Reloc>,
) -> ModuleResult<()> {
    let aarch64 = matches!(architecture, Architecture::Aarch64(_));
    let mut reach = DISPLACEMENT_REACH;
    let mut reserved = 0usize;
    for kind in relocs {
        let bytes = match kind {
            Reloc::X86CallPCRel4 | Reloc::X86CallPLTRel4 => VENEER_BYTES,
            Reloc::X86GOTPCRel4 => SLOT_BYTES,
            Reloc::Abs8 => continue,
            Reloc::Arm64Call if aarch64 => {
                reach = ARM64_CALL_REACH;
                VENEER_BYTES
            }
            // The one arena of an aarch64 run holds its other kinds in reach.
            _ if aarch64 && kind != Reloc::X86PCRel4 => continue,
            _ => panic!("a JIT function holds an {kind:?} relocation"),
        };
        reserved = reserved.saturating_add(bytes);
    }
    if code_bytes.saturating_add(reserved) > reach {
        return Err(ModuleError::Compilation(CodegenError::CodeTooLarge));
    }
    Ok(())
}

impl Module for JitModule {
    fn isa(&self) -> &dyn TargetIsa {
        self.inner.isa()
    }

    fn declarations(&self) -> &ModuleDeclarations {
        self.inner.declarations()
    }

    fn declare_function(
        &mut self,
        name: &str,
        linkage: Linkage,
        signature: &Signature,
    ) -> ModuleResult<FuncId> {
        self.inner.declare_function(name, linkage, signature)
    }

    fn declare_anonymous_function(&mut self, signature: &Signature) -> ModuleResult<FuncId> {
        self.inner.declare_anonymous_function(signature)
    }

    fn declare_data(
        &mut self,
        name: &str,
        linkage: Linkage,
        writable: bool,
        tls: bool,
    ) -> ModuleResult<DataId> {
        self.inner.declare_data(name, linkage, writable, tls)
    }

    fn declare_anonymous_data(&mut self, writable: bool, tls: bool) -> ModuleResult<DataId> {
        self.inner.declare_anonymous_data(writable, tls)
    }

    fn define_function_with_control_plane(
        &mut self,
        id: FuncId,
        ctx: &mut Context,
        ctrl_plane: &mut ControlPlane,
    ) -> ModuleResult<()> {
        assert_symbols_unoffset(&ctx.func);
        self.inner
            .define_function_with_control_plane(id, ctx, ctrl_plane)?;
        let buffer = &ctx
            .compiled_code()
            .expect("a defined function leaves its compiled code in the context")
            .buffer;
        check_reach(
            self.inner.isa().triple().architecture,
            buffer.data().len(),
            buffer.relocs().iter().map(|r| r.kind),
        )
    }

    fn define_function_bytes(
        &mut self,
        id: FuncId,
        alignment: u64,
        bytes: &[u8],
        relocs: &[ModuleReloc],
    ) -> ModuleResult<()> {
        check_reach(
            self.inner.isa().triple().architecture,
            bytes.len(),
            relocs.iter().map(|r| r.kind),
        )?;
        self.inner
            .define_function_bytes(id, alignment, bytes, relocs)
    }

    fn define_data(&mut self, id: DataId, data: &DataDescription) -> ModuleResult<()> {
        self.inner.define_data(id, data)
    }
}

#[cfg(test)]
mod tests {
    use cranelift_codegen::{
        ir::{InstBuilder, types},
        settings::{self, Configurable},
    };
    use cranelift_frontend::{FunctionBuilder, FunctionBuilderContext};
    use cranelift_jit::JITBuilder;
    use cranelift_module::ModuleRelocTarget;
    use target_lexicon::Aarch64Architecture;

    use super::*;

    fn module(is_pic: bool) -> JitModule {
        let mut flags = settings::builder();
        flags
            .set("is_pic", if is_pic { "true" } else { "false" })
            .unwrap();
        flags.set("use_colocated_libcalls", "false").unwrap();
        let isa = cranelift_native::builder()
            .unwrap()
            .finish(settings::Flags::new(flags))
            .unwrap();
        JitModule::new(JITModule::new(JITBuilder::with_isa(
            isa,
            cranelift_module::default_libcall_names(),
        )))
    }

    fn declare(module: &mut JitModule, name: &str) -> FuncId {
        let signature = module.make_signature();
        module
            .declare_function(name, Linkage::Local, &signature)
            .unwrap()
    }

    /// A function that loads the address of a local datum, `offset` bytes past its start.
    #[expect(
        clippy::disallowed_methods,
        reason = "the test sets an offset on the reference it declares"
    )]
    fn address_load(module: &mut JitModule, offset: i64) -> (FuncId, Context) {
        let data = module
            .declare_data("datum", Linkage::Local, false, false)
            .unwrap();
        let mut description = DataDescription::new();
        description.define_zeroinit(16);
        module.define_data(data, &description).unwrap();

        let mut ctx = module.make_context();
        ctx.func
            .signature
            .returns
            .push(cranelift_codegen::ir::AbiParam::new(types::I64));
        let id = module
            .declare_function("load", Linkage::Local, &ctx.func.signature)
            .unwrap();
        let mut frontend = FunctionBuilderContext::new();
        let mut builder = FunctionBuilder::new(&mut ctx.func, &mut frontend);
        let block = builder.create_block();
        builder.switch_to_block(block);
        builder.seal_block(block);
        let gv = module.declare_data_in_func(data, builder.func);
        if let GlobalValueData::Symbol { offset: at, .. } = &mut builder.func.global_values[gv] {
            *at = offset.into();
        }
        let address = builder.ins().symbol_value(types::I64, gv);
        builder.ins().return_(&[address]);
        builder.finalize(module.isa().frontend_config());
        (id, ctx)
    }

    fn reloc(kind: Reloc, id: FuncId) -> ModuleReloc {
        ModuleReloc {
            offset: 0,
            kind,
            name: ModuleRelocTarget::from(id),
            addend: -4,
        }
    }

    #[test]
    #[should_panic(expected = "a JIT function holds an X86PCRel4 relocation")]
    fn bytes_with_a_direct_address_relocation_are_refused() {
        let mut module = module(cfg!(target_arch = "x86_64"));
        let id = declare(&mut module, "planted");
        let _ = module.define_function_bytes(id, 16, &[0; 8], &[reloc(Reloc::X86PCRel4, id)]);
    }

    #[cfg(target_arch = "x86_64")]
    #[test]
    #[should_panic(expected = "a JIT function holds an Abs4 relocation")]
    fn bytes_with_an_unlisted_relocation_are_refused() {
        let mut module = module(true);
        let id = declare(&mut module, "planted");
        let _ = module.define_function_bytes(id, 16, &[0; 8], &[reloc(Reloc::Abs4, id)]);
    }

    #[cfg(target_arch = "x86_64")]
    #[test]
    #[should_panic(expected = "a JIT function holds an X86PCRel4 relocation")]
    fn a_compiled_direct_address_load_is_refused() {
        let mut module = module(false);
        let (id, mut ctx) = address_load(&mut module, 0);
        let _ = module.define_function(id, &mut ctx);
    }

    #[test]
    #[should_panic(expected = "a symbol is referenced at offset 0")]
    fn a_symbol_offset_is_refused() {
        let mut module = module(cfg!(target_arch = "x86_64"));
        let (id, mut ctx) = address_load(&mut module, 8);
        let _ = module.define_function(id, &mut ctx);
    }

    #[test]
    fn an_allocation_past_the_shortest_reach_of_its_relocations_is_an_error() {
        let x86_64 = Architecture::X86_64;
        let aarch64 = Architecture::Aarch64(Aarch64Architecture::Aarch64);
        let two_gib = (1 << 31) - 1;
        let bl = 128 << 20;
        for (architecture, kinds, reserved, reach) in [
            (x86_64, &[Reloc::X86GOTPCRel4][..], SLOT_BYTES, two_gib),
            (x86_64, &[Reloc::X86CallPCRel4], VENEER_BYTES, two_gib),
            (aarch64, &[Reloc::Aarch64AdrPrelPgHi21], 0, two_gib),
            (aarch64, &[Reloc::Arm64Call], VENEER_BYTES, bl),
            (
                aarch64,
                &[Reloc::Arm64Call, Reloc::Abs8, Reloc::Arm64Call],
                2 * VENEER_BYTES,
                bl,
            ),
        ] {
            let refused =
                |code_bytes| match check_reach(architecture, code_bytes, kinds.iter().copied()) {
                    Ok(()) => false,
                    Err(ModuleError::Compilation(CodegenError::CodeTooLarge)) => true,
                    Err(error) => panic!("{error}"),
                };
            assert!(!refused(reach - reserved), "{kinds:?}");
            assert!(refused(reach - reserved + 1), "{kinds:?}");
        }
    }

    #[test]
    #[should_panic(expected = "a JIT function holds an Arm64Call relocation")]
    fn an_aarch64_call_in_an_x86_64_function_is_refused() {
        let _ = check_reach(Architecture::X86_64, 4, [Reloc::Arm64Call].into_iter());
    }
}

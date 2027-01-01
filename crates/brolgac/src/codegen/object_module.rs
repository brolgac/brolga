//! The object module every build defines into, which writes the relocations of an aarch64 object
//! for Windows that `cranelift-object` has no COFF form for.
//!
//! Position-dependent aarch64 code takes the address of a symbol of its own object with an
//! `adrp` and an `add`. COFF has a relocation for each, and `cranelift-object` refuses both. So
//! this module keeps those two kinds back from it and adds them to the finished object itself.
//!
//! Such an object is linked into one image with everything it names, the runtime included. So
//! this module also says of every symbol that it lies near the code, and a function reaches the
//! runtime as it reaches its own object: by a call the linker may route through a veneer, and by
//! an `adrp` and an `add`. Without that, the address of each runtime symbol would be a word in
//! the code that the loader moves with the program.
//!
//! For an object for Linux, this module keeps the data back until the end, to pack the addresses
//! in it (`packed_addresses.rs`).

use cranelift_codegen::{
    Context,
    binemit::Reloc,
    control::ControlPlane,
    ir::{self, Signature},
    isa::TargetIsa,
};
use cranelift_module::{
    DataDescription, DataId, FuncId, Linkage, Module, ModuleDeclarations, ModuleReloc,
    ModuleRelocTarget, ModuleResult,
};
use cranelift_object::{
    ObjectModule, ObjectProduct,
    object::{
        self, BinaryFormat,
        pe::RelocationType,
        write::{Relocation, RelocationFlags},
    },
};
use target_lexicon::Architecture;

use super::packed_addresses::PackedAddresses;
use crate::CompilerError;

/// A relocation kept back from `cranelift-object`.
struct PageReloc {
    /// The function that holds the instruction.
    function: FuncId,
    /// Where the instruction lies in that function.
    offset: u32,
    coff_type: RelocationType,
    target: ModuleRelocTarget,
}

/// An [`ObjectModule`] that also takes the page-relative relocations of aarch64 code into a COFF
/// object.
pub(super) struct ObjectFile {
    inner: ObjectModule,
    /// The relocations kept back, or `None` for a target whose relocations all go to
    /// `cranelift-object`.
    page_relocs: Option<Vec<PageReloc>>,
    /// The addresses to pack, or `None` for a target whose loader has a packed form already.
    addresses: Option<PackedAddresses>,
}

/// The COFF type of a relocation kind that `cranelift-object` does not write to a COFF object.
fn coff_arm64_type(kind: Reloc) -> Option<RelocationType> {
    match kind {
        Reloc::Aarch64AdrPrelPgHi21 => Some(object::pe::IMAGE_REL_ARM64_PAGEBASE_REL21),
        Reloc::Aarch64AddAbsLo12Nc => Some(object::pe::IMAGE_REL_ARM64_PAGEOFFSET_12A),
        _ => None,
    }
}

impl ObjectFile {
    pub(super) fn new(inner: ObjectModule) -> Self {
        let triple = inner.isa().triple();
        let keeps_back = matches!(triple.architecture, Architecture::Aarch64(_))
            && triple.binary_format == target_lexicon::BinaryFormat::Coff;
        let elf = triple.binary_format == target_lexicon::BinaryFormat::Elf;
        Self {
            inner,
            page_relocs: keeps_back.then(Vec::new),
            addresses: elf.then(PackedAddresses::default),
        }
    }

    /// The finished object, with every relocation that was kept back. The addresses that come
    /// with it are packed by [`PackedAddresses::store_distances`] once the object is written.
    pub(super) fn finish(
        mut self,
    ) -> Result<(ObjectProduct, Option<PackedAddresses>), CompilerError> {
        if let Some(addresses) = &mut self.addresses {
            addresses.define_data(&mut self.inner)?;
        }
        let mut product = self.inner.finish();
        assert!(
            self.page_relocs.is_none() || product.object.format() == BinaryFormat::Coff,
            "relocations are kept back from a COFF object alone"
        );
        for reloc in self.page_relocs.into_iter().flatten() {
            let function = product
                .object
                .symbol(product.function_symbol(reloc.function));
            let section = function
                .section
                .id()
                .expect("a defined function lies in a section");
            let offset = function.value + u64::from(reloc.offset);
            let symbol = if ModuleDeclarations::is_function(&reloc.target) {
                product.function_symbol(FuncId::from_name(&reloc.target))
            } else {
                product.data_symbol(DataId::from_name(&reloc.target))
            };
            product
                .object
                .add_relocation(
                    section,
                    Relocation {
                        offset,
                        symbol,
                        addend: 0,
                        flags: RelocationFlags::Coff {
                            typ: reloc.coff_type,
                        },
                    },
                )
                .expect("a COFF object takes a relocation by its own type");
        }
        if let Some(addresses) = &self.addresses {
            addresses.define(&mut product);
        }
        Ok((product, self.addresses))
    }
}

impl Module for ObjectFile {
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
        if self.page_relocs.is_none() {
            self.inner
                .define_function_with_control_plane(id, ctx, ctrl_plane)?;
            if let Some(addresses) = &mut self.addresses {
                let compiled = ctx
                    .compiled_code()
                    .expect("a compiled function leaves its code in the context");
                let relocs = compiled.buffer.relocs().iter();
                let relocs: Vec<ModuleReloc> = relocs
                    .map(|reloc| ModuleReloc::from_mach_reloc(reloc, &ctx.func, id))
                    .collect();
                addresses.add_function(id, relocs.iter().map(|reloc| &reloc.name));
            }
            return Ok(());
        }
        ctx.compile(self.inner.isa(), ctrl_plane)?;
        let compiled = ctx
            .compiled_code()
            .expect("a compiled function leaves its code in the context");
        assert!(
            compiled.constants.is_none(),
            "the constant pool lies in the function"
        );
        let relocs: Vec<ModuleReloc> = compiled
            .buffer
            .relocs()
            .iter()
            .map(|reloc| ModuleReloc::from_mach_reloc(reloc, &ctx.func, id))
            .collect();
        let alignment = u64::from(compiled.buffer.min_alignment);
        let bytes = compiled.buffer.data().to_vec();
        self.define_function_bytes(id, alignment, &bytes, &relocs)
    }

    fn define_function_bytes(
        &mut self,
        id: FuncId,
        alignment: u64,
        bytes: &[u8],
        relocs: &[ModuleReloc],
    ) -> ModuleResult<()> {
        if let Some(addresses) = &mut self.addresses {
            addresses.add_function(id, relocs.iter().map(|reloc| &reloc.name));
        }
        let Some(page_relocs) = &mut self.page_relocs else {
            return self
                .inner
                .define_function_bytes(id, alignment, bytes, relocs);
        };
        let mut passed_on = Vec::with_capacity(relocs.len());
        for reloc in relocs {
            match coff_arm64_type(reloc.kind) {
                Some(coff_type) => {
                    // COFF keeps the addend of either kind in the instruction, which has none.
                    assert_eq!(reloc.addend, 0, "a symbol is referenced at offset 0");
                    page_relocs.push(PageReloc {
                        function: id,
                        offset: reloc.offset,
                        coff_type,
                        target: reloc.name.clone(),
                    });
                }
                None => passed_on.push(reloc.clone()),
            }
        }
        self.inner
            .define_function_bytes(id, alignment, bytes, &passed_on)
    }

    fn define_data(&mut self, id: DataId, data: &DataDescription) -> ModuleResult<()> {
        if let Some(addresses) = &mut self.addresses {
            addresses.add_data(id, data);
            return Ok(());
        }
        self.inner.define_data(id, data)
    }

    fn declare_func_in_func(&mut self, id: FuncId, function: &mut ir::Function) -> ir::FuncRef {
        let reference = self.inner.declare_func_in_func(id, function);
        if self.page_relocs.is_some() {
            function.dfg.ext_funcs[reference].colocated = true;
        }
        reference
    }

    #[expect(
        clippy::disallowed_methods,
        reason = "This is the module's own declaration, which the one caller of it reaches."
    )]
    fn declare_data_in_func(&self, id: DataId, function: &mut ir::Function) -> ir::GlobalValue {
        let value = self.inner.declare_data_in_func(id, function);
        if self.page_relocs.is_some() {
            let ir::GlobalValueData::Symbol { colocated, .. } = &mut function.global_values[value]
            else {
                panic!("a data object is referenced as a symbol");
            };
            *colocated = true;
        }
        value
    }
}

#[cfg(test)]
mod tests {
    use cranelift_codegen::{
        binemit::Reloc,
        ir::{AbiParam, types},
        isa,
        settings::{self, Configurable},
    };
    use cranelift_module::{DataDescription, Linkage, Module, ModuleReloc};
    use cranelift_object::{
        ObjectBuilder, ObjectModule,
        object::{self, Object, ObjectSection, ObjectSymbol, RelocationFlags, RelocationTarget},
    };

    use super::ObjectFile;

    /// `adrp x1, 0`, `add x1, x1, #0` and `ret`.
    const CODE: [u32; 3] = [0x9000_0001, 0x9100_0021, 0xd65f_03c0];

    fn module(triple: &str) -> ObjectFile {
        let mut flags = settings::builder();
        flags.set("is_pic", "false").unwrap();
        let isa = isa::lookup_by_name(triple)
            .unwrap()
            .finish(settings::Flags::new(flags))
            .unwrap();
        let builder =
            ObjectBuilder::new(isa, "test", cranelift_module::default_libcall_names()).unwrap();
        ObjectFile::new(ObjectModule::new(builder))
    }

    /// The types and targets of the relocations of an object with one function, which takes the
    /// address of a data object and of itself.
    fn relocations_of(triple: &str) -> Vec<(RelocationFlags, String)> {
        let mut module = module(triple);
        let data = module
            .declare_data("table", Linkage::Local, false, false)
            .unwrap();
        let mut description = DataDescription::new();
        description.define(Box::new([1, 2, 3, 4]));
        module.define_data(data, &description).unwrap();
        let mut signature = module.make_signature();
        signature.returns.push(AbiParam::new(types::I64));
        let function = module
            .declare_function("reader", Linkage::Export, &signature)
            .unwrap();
        let bytes: Vec<u8> = CODE.iter().flat_map(|word| word.to_le_bytes()).collect();
        let reloc = |offset, kind| ModuleReloc {
            offset,
            kind,
            name: data.into(),
            addend: 0,
        };
        let relocs = [
            reloc(0, Reloc::Aarch64AdrPrelPgHi21),
            reloc(4, Reloc::Aarch64AddAbsLo12Nc),
        ];
        module
            .define_function_bytes(function, 4, &bytes, &relocs)
            .unwrap();
        let written = module.finish().unwrap().0.emit().unwrap();
        let file = object::File::parse(&*written).unwrap();
        let mut found = Vec::new();
        for section in file.sections() {
            for (_, relocation) in section.relocations() {
                let RelocationTarget::Symbol(symbol) = relocation.target() else {
                    panic!("a relocation names a symbol");
                };
                let name = file.symbol_by_index(symbol).unwrap().name().unwrap();
                found.push((relocation.flags(), name.to_owned()));
            }
        }
        found
    }

    #[test]
    fn a_coff_object_for_aarch64_holds_both_page_relocations() {
        assert_eq!(
            relocations_of("aarch64-pc-windows-gnullvm"),
            [
                (
                    RelocationFlags::Coff {
                        typ: object::pe::IMAGE_REL_ARM64_PAGEBASE_REL21
                    },
                    "table".to_owned()
                ),
                (
                    RelocationFlags::Coff {
                        typ: object::pe::IMAGE_REL_ARM64_PAGEOFFSET_12A
                    },
                    "table".to_owned()
                ),
            ]
        );
    }

    #[test]
    fn an_elf_object_for_aarch64_gets_its_relocations_from_the_object_writer() {
        let kinds: Vec<RelocationFlags> = relocations_of("aarch64-unknown-linux-gnu")
            .into_iter()
            .map(|(flags, _)| flags)
            .collect();
        assert_eq!(
            kinds,
            [
                RelocationFlags::Elf {
                    r_type: object::elf::R_AARCH64_ADR_PREL_PG_HI21
                },
                RelocationFlags::Elf {
                    r_type: object::elf::R_AARCH64_ADD_ABS_LO12_NC
                },
            ]
        );
    }
}

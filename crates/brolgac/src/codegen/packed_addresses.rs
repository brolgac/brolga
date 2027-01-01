//! The addresses in the read-only tables of a Linux executable, in a form that takes one bit each.
//!
//! A table that points at functions and other tables holds addresses, which depend on where the
//! system loads the program. The usual way is an entry of 24 bytes for each one in the
//! executable, which the system's loader applies. A packed form exists too, but it needs
//! glibc 2.36 on the system that runs the program.
//!
//! So the linker stores the distance from each address's own place to its target here, which it
//! knows without the loader. All these tables lie in one block, and a map has a bit for each
//! 8 bytes of it that hold a distance. `jrt_add_load_address` turns the distances into addresses
//! when the program starts.
//!
//! The linker drops a section that nothing refers to, and the block is one section. So this
//! module follows the references from what is exported, as the linker does, and only what they
//! reach shares a section. Each other data object gets its own, with plain addresses, and the
//! linker drops it.

use cranelift_module::{
    DataDescription, DataId, FuncId, Init, Linkage, ModuleDeclarations, ModuleRelocTarget,
};
use cranelift_object::{
    ObjectModule, ObjectProduct,
    object::{
        self, Object as _, ObjectSection as _,
        elf::{R_AARCH64_ABS64, R_AARCH64_PREL64, R_X86_64_64, R_X86_64_PC64},
        write::{StandardSection, SymbolScope},
    },
};
use rustc_hash::{FxHashMap, FxHashSet};

use crate::CompilerError;

/// The block and its map. `main` declares both as imports, and [`PackedAddresses::define`]
/// defines them.
pub(super) const BLOCK: &str = "jaddresses_block";
pub(super) const MAP: &str = "jaddresses_map";

/// The size of an `Elf64_Rela`, and where its type lies in it on a little-endian system.
const ENTRY: usize = 24;
const TYPE: std::ops::Range<usize> = 8..12;

/// A function or a data object.
#[derive(Clone, Copy, PartialEq, Eq, Hash)]
enum Part {
    Function(FuncId),
    Data(DataId),
}

impl Part {
    /// What `target` names in this object. A library call names nothing in it.
    fn of(target: &ModuleRelocTarget) -> Option<Self> {
        match target {
            ModuleRelocTarget::User { .. } if ModuleDeclarations::is_function(target) => {
                Some(Self::Function(FuncId::from_name(target)))
            }
            ModuleRelocTarget::User { .. } => Some(Self::Data(DataId::from_name(target))),
            ModuleRelocTarget::FunctionOffset(function, _) => Some(Self::Function(*function)),
            ModuleRelocTarget::LibCall(_) | ModuleRelocTarget::KnownSymbol(_) => None,
        }
    }
}

/// The data of an object, kept back until all of its functions are known, and where the
/// addresses in it lie.
#[derive(Default)]
pub(super) struct PackedAddresses {
    data: Vec<(DataId, DataDescription)>,
    /// What each function and data object refers to.
    references: FxHashMap<Part, Vec<Part>>,
    /// Each data object of the block that holds addresses, with their offsets in it.
    tables: Vec<(DataId, Vec<u32>)>,
}

impl PackedAddresses {
    /// Notes what the code of `function` refers to.
    pub(super) fn add_function<'a>(
        &mut self,
        function: FuncId,
        targets: impl Iterator<Item = &'a ModuleRelocTarget>,
    ) {
        let targets = targets.filter_map(Part::of).collect();
        self.references.insert(Part::Function(function), targets);
    }

    /// Keeps a data object back for [`Self::define_data`].
    pub(super) fn add_data(&mut self, id: DataId, data: &DataDescription) {
        let targets = data.function_decls.values().chain(data.data_decls.values());
        let targets = targets.filter_map(Part::of).collect();
        self.references.insert(Part::Data(id), targets);
        self.data.push((id, data.clone()));
    }

    /// Everything that the exported functions and data objects lead to.
    fn reached(&self, declarations: &ModuleDeclarations) -> FxHashSet<Part> {
        let exported = |part: &Part| match *part {
            Part::Function(id) => declarations.get_function_decl(id).linkage == Linkage::Export,
            Part::Data(id) => declarations.get_data_decl(id).linkage == Linkage::Export,
        };
        let mut left: Vec<Part> = self.references.keys().copied().filter(exported).collect();
        let mut reached: FxHashSet<Part> = left.iter().copied().collect();
        while let Some(part) = left.pop() {
            for &target in self.references.get(&part).into_iter().flatten() {
                if reached.insert(target) {
                    left.push(target);
                }
            }
        }
        reached
    }

    /// Defines the data that was kept back.
    pub(super) fn define_data(&mut self, module: &mut ObjectModule) -> Result<(), CompilerError> {
        use cranelift_module::Module as _;

        let reached = self.reached(module.declarations());
        for (id, mut data) in std::mem::take(&mut self.data) {
            let writable = module.declarations().get_data_decl(id).writable;
            let functions = data.function_relocs.iter().map(|&(at, _)| at);
            let tables = data.data_relocs.iter().map(|&(at, _, _)| at);
            let offsets: Vec<u32> = functions.chain(tables).collect();
            if data.custom_section.is_none() {
                if !reached.contains(&Part::Data(id)) {
                    if let Init::Zeros { size } = data.init {
                        data.init = Init::Bytes {
                            contents: vec![0; size].into(),
                        };
                    }
                    data.set_custom_section(match (writable, offsets.is_empty()) {
                        (true, _) => ".data.unreached",
                        (false, true) => ".rodata.unreached",
                        (false, false) => ".data.rel.ro.unreached",
                    });
                } else if !writable && !offsets.is_empty() {
                    self.tables.push((id, offsets));
                }
            }
            module
                .define_data(id, &data)
                .map_err(|e| CompilerError::Codegen(e.to_string()))?;
        }
        Ok(())
    }

    /// Defines the block and its map in the finished object.
    pub(super) fn define(&self, product: &mut ObjectProduct) {
        let Some(block) = product.object.symbol_id(BLOCK.as_bytes()) else {
            assert!(
                self.tables.is_empty(),
                "`main` turns distances into addresses"
            );
            return;
        };
        let section = product
            .object
            .section_id(StandardSection::ReadOnlyDataWithRel);
        let mut map: Vec<u64> = Vec::new();
        for (id, offsets) in &self.tables {
            let symbol = product.object.symbol(product.data_symbol(*id));
            assert_eq!(
                symbol.section.id(),
                Some(section),
                "the tables share a section"
            );
            for &offset in offsets {
                let at = symbol.value + u64::from(offset);
                assert!(at.is_multiple_of(8), "an address is aligned");
                let slot = usize::try_from(at / 8).expect("an object fits in memory");
                if map.len() <= slot / 64 {
                    map.resize(slot / 64 + 1, 0);
                }
                map[slot / 64] |= 1 << (slot % 64);
            }
        }
        let count = u64::try_from(map.len()).expect("a length fits in 64 bits");
        let bytes: Vec<u8> = std::iter::once(count)
            .chain(map)
            .flat_map(u64::to_le_bytes)
            .collect();
        let object = &mut product.object;
        let map = object
            .symbol_id(MAP.as_bytes())
            .expect("the block and its map are declared together");
        for symbol in [block, map] {
            object.symbol_mut(symbol).scope = SymbolScope::Compilation;
        }
        object.set_symbol_data(block, section, 0, 0);
        let constants = object.section_id(StandardSection::ReadOnlyData);
        object.add_symbol_data(map, constants, &bytes, 8);
    }

    /// Makes the linker store a distance for each address of the block. `object` is the whole
    /// object file, where only the types of these relocations change.
    pub(super) fn store_distances(&self, object: &mut [u8]) {
        let count: usize = self.tables.iter().map(|(_, offsets)| offsets.len()).sum();
        if count == 0 {
            return;
        }
        let file = object::File::parse(&*object).expect("an object just written parses");
        let (address, distance) = match file.architecture() {
            object::Architecture::X86_64 => (R_X86_64_64, R_X86_64_PC64),
            object::Architecture::Aarch64 => (R_AARCH64_ABS64, R_AARCH64_PREL64),
            other => panic!("no executable for Linux is built for {other:?}"),
        };
        let (start, size) = file
            .section_by_name(".rela.data.rel.ro")
            .and_then(|section| section.file_range())
            .expect("the block has relocations");
        let range = usize::try_from(start).expect("an object fits in memory")..;
        let entries =
            &mut object[range][..usize::try_from(size).expect("an object fits in memory")];
        assert_eq!(
            entries.len(),
            count * ENTRY,
            "every relocation is an address"
        );
        for entry in entries.as_chunks_mut::<ENTRY>().0 {
            let kind = &mut entry[TYPE];
            assert_eq!(
                kind,
                address.0.to_le_bytes(),
                "every relocation is an address"
            );
            kind.copy_from_slice(&distance.0.to_le_bytes());
        }
    }
}

#[cfg(test)]
mod tests {
    use cranelift_codegen::{
        ir::types,
        isa,
        settings::{self, Configurable},
    };
    use cranelift_module::{DataDescription, Linkage, Module};
    use cranelift_object::{
        ObjectBuilder, ObjectModule,
        object::{
            self, Object, ObjectSection, ObjectSymbol, RelocationFlags,
            elf::{R_AARCH64_ABS64, R_AARCH64_PREL64, R_X86_64_64, R_X86_64_PC64},
        },
    };

    use super::{super::object_module::ObjectFile, BLOCK, MAP};

    /// An object with a table of 70 words, whose first, third and last hold addresses, a table
    /// without addresses, a writable one with an address, and a table that nothing refers to.
    fn object(triple: &str) -> Vec<u8> {
        let mut flags = settings::builder();
        flags.set("is_pic", "true").unwrap();
        let isa = isa::lookup_by_name(triple)
            .unwrap()
            .finish(settings::Flags::new(flags))
            .unwrap();
        let builder =
            ObjectBuilder::new(isa, "test", cranelift_module::default_libcall_names()).unwrap();
        let mut module = ObjectFile::new(ObjectModule::new(builder));
        let mut signature = module.make_signature();
        signature
            .returns
            .push(cranelift_codegen::ir::AbiParam::new(types::I64));
        let function = module
            .declare_function("target", Linkage::Export, &signature)
            .unwrap();
        module
            .define_function_bytes(function, 16, &[0; 16], &[])
            .unwrap();
        let mut define = |name, linkage, writable, words: usize, addresses: &[u32]| {
            let id = module.declare_data(name, linkage, writable, false).unwrap();
            let mut data = DataDescription::new();
            data.set_align(8);
            data.define(vec![0; words * 8].into());
            let target = module.declare_func_in_data(function, &mut data);
            for &word in addresses {
                data.write_function_addr(word * 8, target);
            }
            module.define_data(id, &data).unwrap();
        };
        define("unused", Linkage::Local, false, 1, &[0]);
        define("addresses", Linkage::Export, false, 70, &[0, 2, 69]);
        define("constants", Linkage::Export, false, 2, &[]);
        define("state", Linkage::Export, true, 1, &[0]);
        for name in [BLOCK, MAP] {
            module
                .declare_data(name, Linkage::Import, false, false)
                .unwrap();
        }
        let (product, addresses) = module.finish().unwrap();
        let mut bytes = product.emit().unwrap();
        addresses
            .expect("an ELF object")
            .store_distances(&mut bytes);
        bytes
    }

    #[test]
    fn read_only_tables_hold_distances_and_a_map_of_them() {
        for (triple, distance, address) in [
            ("x86_64-unknown-linux-gnu", R_X86_64_PC64, R_X86_64_64),
            (
                "aarch64-unknown-linux-gnu",
                R_AARCH64_PREL64,
                R_AARCH64_ABS64,
            ),
        ] {
            let bytes = object(triple);
            let file = object::File::parse(&*bytes).unwrap();
            let relocations = |section: &str| -> Vec<_> {
                file.section_by_name(section)
                    .unwrap()
                    .relocations()
                    .map(|(at, reloc)| (at, reloc.flags()))
                    .collect()
            };
            let elf = |r_type| RelocationFlags::Elf { r_type };
            assert_eq!(
                relocations(".data.rel.ro"),
                [0, 16, 552].map(|at| (at, elf(distance))),
                "{triple}"
            );
            for other in [".data", ".data.rel.ro.unreached"] {
                assert_eq!(relocations(other), [(0, elf(address))], "{triple} {other}");
            }

            let symbol = |name| file.symbol_by_name(name).unwrap();
            assert_eq!(symbol(BLOCK).address(), 0, "{triple}");
            let map = symbol(MAP);
            let section = file.section_by_index(map.section_index().unwrap()).unwrap();
            let map = section
                .data_range(map.address(), map.size())
                .unwrap()
                .unwrap();
            let words: Vec<u64> = map
                .as_chunks::<8>()
                .0
                .iter()
                .map(|&word| u64::from_le_bytes(word))
                .collect();
            assert_eq!(words, [2, 0b101, 1 << 5], "{triple}");
        }
    }
}

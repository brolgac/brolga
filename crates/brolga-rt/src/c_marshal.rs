//! The call to C of a handle that needs more than a plain call: a struct or union by value,
//! variable arguments, or `errno` captured.
//!
//! [`jrt_c_plan`] sorts a signature once, with the rules of [`crate::c_abi`]. Each call then
//! fills a block of native memory from that plan ([`jrt_c_prepare`]), and compiled code calls the
//! routine at [`jrt_c_entry`] with the block, as it calls any C function. The routine loads the
//! registers and the stack from the block, calls the function, reads `errno` if the call captures
//! it, and keeps the result registers in the block.
//!
//! The block holds only copies, so C is given no address in the Java heap.

use std::{
    collections::HashMap,
    sync::{LazyLock, Mutex},
};

use crate::c_abi::{self, Convention, Place, Returned, Scalar, Sorted, Step, Value};
use crate::gc::{ARRAY_PAYLOAD_OFFSET, JrtArrayHeader, JrtObjectHeader};

/// The convention of the machine the program is built for.
const HOST: Convention = if cfg!(all(windows, target_arch = "x86_64")) {
    Convention::Windows
} else if cfg!(target_arch = "x86_64") {
    Convention::SystemV
} else if cfg!(target_os = "macos") {
    Convention::Apple
} else if cfg!(windows) {
    Convention::WindowsArm64
} else {
    Convention::Aapcs64
};

// The words of a block. The routine and `jrt_c_prepare` are the only readers of this layout.
const FUNCTION: usize = 0;
const STACK_WORDS: usize = 1;
/// The number of vector registers that carry arguments, which System V passes in `%al`.
const VECTORS: usize = 2;
/// Where this thread's `errno` is, or 0 when the call does not capture it.
const ERRNO: usize = 3;
const CAPTURE: usize = 4;
const GENERAL: usize = 5;
const VECTOR: usize = GENERAL + 8;
const RESULT_ADDRESS: usize = VECTOR + 8;
const RESULT_GENERAL: usize = RESULT_ADDRESS + 1;
const RESULT_VECTOR: usize = RESULT_GENERAL + 2;
/// The words of the stack arguments, and after them the copies of arguments passed by address.
const STACK: usize = RESULT_VECTOR + 4;
// `calloc` aligns a block to 16 bytes, which the copies need on Windows.
const _: () = assert!(STACK.is_multiple_of(2));

/// What the Java side asks of one call, sorted.
struct Plan {
    sorted: Sorted,
    /// Whether each argument is a struct or union, whose value is its address.
    aggregates: Vec<bool>,
    /// The argument slots a JVM counts for the call, which limits them.
    slots: u64,
}

/// The plans of the signatures the program has asked for, by their encoding.
static PLANS: LazyLock<Mutex<HashMap<Vec<i32>, &'static Plan>>> = LazyLock::new(Mutex::default);

/// Reads a signature as the Java side writes it: the index of the first variable argument or -1,
/// whether `errno` is captured, the result, the number of arguments and the arguments. A value is
/// 0 for none, 1 or 2 and a size for an integer or a floating-point number, or 3, a size, a
/// number of members and for each its offset, whether it is floating-point, and its size. An
/// integer of size 0 after them stands for arrays without elements.
struct Reader<'a>(std::slice::Iter<'a, i32>);

impl Reader<'_> {
    fn next(&mut self) -> usize {
        usize::try_from(*self.0.next().expect("the encoding is complete"))
            .expect("every number after the first is at least 0")
    }

    fn scalar(&mut self, floating: bool) -> Scalar {
        let size = u8::try_from(self.next()).expect("a scalar has at most 8 bytes");
        if floating {
            Scalar::Float(size)
        } else {
            Scalar::Integer(size)
        }
    }

    fn value(&mut self) -> Option<Value> {
        Some(match self.next() {
            0 => return None,
            1 => Value::Scalar(self.scalar(false)),
            2 => Value::Scalar(self.scalar(true)),
            3 => {
                let size = self.next();
                let members = (0..self.next())
                    .map(|_| {
                        let offset = self.next();
                        let floating = self.next() != 0;
                        (offset, self.scalar(floating))
                    })
                    .collect();
                Value::Aggregate { size, members }
            }
            _ => panic!("the encoding has a known value kind"),
        })
    }
}

/// The slots of one argument: each eight bytes of it counts two, or one when four bytes or fewer
/// are left. One that C takes by its address counts as an address. `variable` says that the
/// function takes variable arguments.
fn slots(convention: Convention, value: &Value, variable: bool) -> u64 {
    let size = match value {
        Value::Aggregate { size, members }
            if c_abi::by_address(convention, *size, members, variable) =>
        {
            8
        }
        &Value::Scalar(Scalar::Integer(size) | Scalar::Float(size)) => u64::from(size),
        Value::Aggregate { size, .. } => *size as u64,
    };
    let rest = size % 8;
    size / 8 * 2
        + match rest {
            0 => 0,
            1..=4 => 1,
            _ => 2,
        }
}

impl Plan {
    fn new(encoded: &[i32]) -> Plan {
        let (&variadic, rest) = encoded.split_first().expect("the encoding is complete");
        let variadic = usize::try_from(variadic).ok();
        let mut reader = Reader(rest.iter());
        let captures = reader.next() != 0;
        let result = reader.value();
        let arguments: Vec<Value> = (0..reader.next())
            .map(|_| reader.value().expect("an argument has a type"))
            .collect();
        let is_struct = |value: &Value| matches!(value, Value::Aggregate { .. });
        let sorted = c_abi::sort(HOST, &arguments, result.as_ref(), variadic);
        // Two for the function's address, and two more for each thing a call passes besides the
        // arguments.
        // Multiple result registers count the same two linkage slots as a memory result.
        let result_slots = match &sorted.returned {
            Returned::Nothing => false,
            Returned::Registers(moves) => moves.len() > 1,
            Returned::Memory(_) => true,
        };
        let hidden = [
            result_slots,
            captures,
            variadic.is_some() && HOST == Convention::SystemV,
        ];
        let slots = arguments
            .iter()
            .map(|argument| slots(HOST, argument, variadic.is_some()))
            .sum::<u64>()
            + 2
            + 2 * hidden.iter().filter(|&&passed| passed).count() as u64;
        Plan {
            aggregates: arguments.iter().map(is_struct).collect(),
            sorted,
            slots,
        }
    }
}

/// The elements of an array, which may not be aligned for `T`.
///
/// # Safety
/// `array` must be a live array of `T`.
unsafe fn elements<T: Copy>(array: *mut JrtObjectHeader) -> Vec<T> {
    // SAFETY: The caller guarantees a live array, so its header is readable.
    let len = unsafe { (*(array as *const JrtArrayHeader)).length } as usize;
    // SAFETY: The payload follows the header.
    let first = unsafe { array.cast::<u8>().add(ARRAY_PAYLOAD_OFFSET) }.cast::<T>();
    (0..len)
        // SAFETY: `i` is below the array's length.
        .map(|i| unsafe { first.add(i).read_unaligned() })
        .collect()
}

/// # Safety
/// `plan` must be what [`jrt_c_plan`] returned.
unsafe fn plan_at(plan: i64) -> &'static Plan {
    // SAFETY: The caller's: a plan is never freed.
    unsafe { &*(plan as usize as *const Plan) }
}

/// The plan of the signature that `shape` encodes.
///
/// # Safety
/// `shape` must be a live `int[]` in the encoding [`Reader`] describes.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_c_plan(shape: *mut JrtObjectHeader) -> i64 {
    // SAFETY: The caller guarantees the array.
    let encoded: Vec<i32> = unsafe { elements(shape) };
    let mut plans = PLANS.lock().expect("no plan panics halfway");
    let plan = match plans.get(&encoded) {
        Some(plan) => plan,
        None => {
            let plan: &'static Plan = Box::leak(Box::new(Plan::new(&encoded)));
            plans.entry(encoded).or_insert(plan)
        }
    };
    std::ptr::from_ref::<Plan>(plan) as i64
}

/// The argument slots a JVM counts for a call of this plan.
///
/// # Safety
/// `plan` must be what [`jrt_c_plan`] returned.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_c_plan_slots(plan: i64) -> i64 {
    // SAFETY: The caller's.
    let slots = unsafe { plan_at(plan) }.slots;
    i64::try_from(slots).unwrap_or(i64::MAX)
}

/// Not 0 when C writes the result to memory that the caller passes, and 2 when that memory's address
/// travels as an argument does.
///
/// # Safety
/// `plan` must be what [`jrt_c_plan`] returned.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_c_result_in_memory(plan: i64) -> i32 {
    // SAFETY: The caller's.
    let returned = &unsafe { plan_at(plan) }.sorted.returned;
    match returned {
        Returned::Memory(Place::ResultAddress) => 1,
        Returned::Memory(_) => 2,
        Returned::Nothing | Returned::Registers(_) => 0,
    }
}

/// A block of native memory for one call.
struct Block(*mut u64);

impl Block {
    fn new(words: usize) -> Block {
        // SAFETY: `calloc` has no preconditions.
        let memory = unsafe { libc::calloc(words, size_of::<u64>()) };
        Block(memory.cast())
    }

    fn set(&mut self, word: usize, value: u64) {
        // SAFETY: Every word named here is below `STACK`, and a block is at least that long.
        unsafe { self.0.add(word).write(value) };
    }

    /// The byte of the block that stands for `place`, where `stack` is the arguments' first.
    fn at(&mut self, place: Place) -> *mut u8 {
        let word = match place {
            Place::General(n) => GENERAL + usize::from(n),
            Place::Vector(n) => VECTOR + usize::from(n),
            Place::ResultAddress => RESULT_ADDRESS,
            // SAFETY: The block was made with room for every stack byte of its plan.
            Place::Stack(at) => return unsafe { self.0.add(STACK).cast::<u8>().add(at) },
        };
        // SAFETY: A register word is below `STACK`.
        unsafe { self.0.add(word).cast() }
    }
}

/// A block that holds one call: the function, the value of each argument in `values` (the bits of
/// a number or an address, or the address of a struct or union), the address to write `errno` to
/// or 0, and the address of a result that C writes to memory or 0.
///
/// # Safety
/// `plan` must be what [`jrt_c_plan`] returned, `values` a live `long[]` with a value for each
/// of its arguments, and each address of a struct or union readable for that type's size.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_c_prepare(
    plan: i64,
    values: *mut JrtObjectHeader,
    function: i64,
    capture: i64,
    result: i64,
) -> i64 {
    // SAFETY: The caller's.
    let plan = unsafe { plan_at(plan) };
    // SAFETY: The caller guarantees the array.
    let values: Vec<u64> = unsafe { elements(values) };
    let words = plan.sorted.stack / 8;
    let mut block = Block::new(STACK + words + plan.sorted.copies / 8);
    if block.0.is_null() {
        return 0;
    }
    block.set(FUNCTION, function as u64);
    block.set(STACK_WORDS, words as u64);
    block.set(VECTORS, u64::from(plan.sorted.vectors));
    if capture != 0 {
        // SAFETY: Asking where `errno` is has no preconditions.
        let errno = unsafe { crate::platform::errno_location() };
        block.set(ERRNO, errno as u64);
        block.set(CAPTURE, capture as u64);
    }
    if let Returned::Memory(place) = plan.sorted.returned {
        // SAFETY: A register of the block holds eight bytes.
        unsafe { block.at(place).cast::<u64>().write_unaligned(result as u64) };
    }
    for &step in &plan.sorted.steps {
        match step {
            Step::Copy { arg, from, len, to } => {
                let bits = values[arg].to_le_bytes();
                let source = if plan.aggregates[arg] {
                    values[arg] as usize as *const u8
                } else {
                    bits.as_ptr()
                };
                // SAFETY: The argument has `len` bytes from `from`: a scalar's eight, or those
                // of the caller's struct. The block has room for them at `to`.
                unsafe { block.at(to).copy_from_nonoverlapping(source.add(from), len) };
            }
            Step::ByPointer { arg, len, at, to } => {
                let copy = block.at(Place::Stack(plan.sorted.stack + at));
                // SAFETY: The struct has `len` bytes, the copy area has room at `at`, and `to`
                // is a register or a stack slot of eight bytes.
                unsafe {
                    copy.copy_from_nonoverlapping(values[arg] as usize as *const u8, len);
                    block.at(to).cast::<u64>().write_unaligned(copy as u64);
                }
            }
        }
    }
    block.0 as i64
}

/// The address of the routine that makes the call a block describes. It takes the block.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_c_entry() -> i64 {
    trampoline as *const () as i64
}

/// The scalar result: the first vector register, or the first general one.
///
/// # Safety
/// `block` must be what [`jrt_c_prepare`] returned, after its call.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_c_result(block: i64, vector: i32) -> i64 {
    let word = if vector != 0 {
        RESULT_VECTOR
    } else {
        RESULT_GENERAL
    };
    // SAFETY: The caller's: every block has these words.
    unsafe { (block as usize as *const i64).add(word).read() }
}

/// Writes the first `size` bytes of a struct or union that came back in registers to `to`. It does
/// nothing for one that C wrote to memory itself.
///
/// # Safety
/// `plan` and `block` are those of one call that has been made, and `to` is writable for `size`
/// bytes.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_c_store(plan: i64, block: i64, to: i64, size: i64) {
    // SAFETY: The caller's.
    let Returned::Registers(moves) = &unsafe { plan_at(plan) }.sorted.returned else {
        return;
    };
    // SAFETY: The caller's: every block has its result words.
    unsafe {
        store_registers(
            moves,
            block as usize as *const u64,
            to as usize as *mut u8,
            size as usize,
        );
    }
}

/// Copies the part of each register that lies in the first `size` bytes of the struct.
///
/// # Safety
/// `block` has the result words that `moves` names, and `to` is writable for `size` bytes.
unsafe fn store_registers(
    moves: &[(usize, usize, Place)],
    block: *const u64,
    to: *mut u8,
    size: usize,
) {
    for &(from, len, place) in moves {
        // A program's allocator can give a segment that is too small, and `to` plus an offset past
        // its end is not even a pointer.
        if from >= size {
            continue;
        }
        let word = match place {
            Place::General(n) => RESULT_GENERAL + usize::from(n),
            Place::Vector(n) => RESULT_VECTOR + usize::from(n),
            Place::Stack(_) | Place::ResultAddress => unreachable!("a result register"),
        };
        // SAFETY: The caller's, and `from` is below `size`.
        unsafe {
            to.add(from)
                .copy_from_nonoverlapping(block.add(word).cast(), len.min(size - from));
        }
    }
}

/// # Safety
/// `block` must be what [`jrt_c_prepare`] returned, and is not used again.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_c_release(block: i64) {
    // SAFETY: The caller's: `calloc` made it.
    unsafe { libc::free(block as usize as *mut libc::c_void) };
}

// The routine. `errno` is read by the instructions that follow the call, with nothing between
// that could change it. The frame has unwind information, so a stop signal that finds C running
// can walk to the caller.

#[cfg(all(target_arch = "x86_64", not(windows)))]
#[unsafe(naked)]
unsafe extern "C" fn trampoline(block: *mut u64) {
    std::arch::naked_asm!(
        ".cfi_startproc",
        "push rbp",
        ".cfi_def_cfa_offset 16",
        ".cfi_offset rbp, -16",
        "mov rbp, rsp",
        ".cfi_def_cfa_register rbp",
        "push rbx",
        ".cfi_offset rbx, -24",
        "sub rsp, 8",
        "mov rbx, rdi",
        // The stack arguments, below a stack pointer that stays aligned to 16.
        "mov rcx, [rbx + {words}]",
        "lea rax, [rcx*8 + 15]",
        "and rax, -16",
        "sub rsp, rax",
        "2:",
        "sub rcx, 1",
        "jc 3f",
        "mov rax, [rbx + rcx*8 + {stack}]",
        "mov [rsp + rcx*8], rax",
        "jmp 2b",
        "3:",
        "movq xmm0, [rbx + {vector}]",
        "movq xmm1, [rbx + {vector} + 8]",
        "movq xmm2, [rbx + {vector} + 16]",
        "movq xmm3, [rbx + {vector} + 24]",
        "movq xmm4, [rbx + {vector} + 32]",
        "movq xmm5, [rbx + {vector} + 40]",
        "movq xmm6, [rbx + {vector} + 48]",
        "movq xmm7, [rbx + {vector} + 56]",
        "mov rdi, [rbx + {general}]",
        "mov rsi, [rbx + {general} + 8]",
        "mov rdx, [rbx + {general} + 16]",
        "mov rcx, [rbx + {general} + 24]",
        "mov r8, [rbx + {general} + 32]",
        "mov r9, [rbx + {general} + 40]",
        "mov eax, [rbx + {vectors}]",
        "call qword ptr [rbx + {function}]",
        "mov rcx, [rbx + {errno}]",
        "test rcx, rcx",
        "jz 4f",
        "mov ecx, [rcx]",
        "mov rsi, [rbx + {capture}]",
        "mov [rsi], ecx",
        "4:",
        "mov [rbx + {result_general}], rax",
        "mov [rbx + {result_general} + 8], rdx",
        "movq [rbx + {result_vector}], xmm0",
        "movq [rbx + {result_vector} + 8], xmm1",
        "mov rbx, [rbp - 8]",
        ".cfi_restore rbx",
        "mov rsp, rbp",
        "pop rbp",
        ".cfi_def_cfa rsp, 8",
        "ret",
        ".cfi_endproc",
        function = const FUNCTION * 8,
        words = const STACK_WORDS * 8,
        vectors = const VECTORS * 8,
        errno = const ERRNO * 8,
        capture = const CAPTURE * 8,
        general = const GENERAL * 8,
        vector = const VECTOR * 8,
        result_general = const RESULT_GENERAL * 8,
        result_vector = const RESULT_VECTOR * 8,
        stack = const STACK * 8,
    )
}

/// For Windows, whose stop signals arrive on a thread of their own. So the program never walks this
/// frame, and it has no unwind information.
#[cfg(all(target_arch = "x86_64", windows))]
#[unsafe(naked)]
unsafe extern "C" fn trampoline(block: *mut u64) {
    std::arch::naked_asm!(
        "push rbp",
        "mov rbp, rsp",
        "push rbx",
        "sub rsp, 8",
        "mov rbx, rcx",
        // The stack arguments and the shadow store under them, below a stack pointer that stays
        // aligned to 16. A JVM's limit on arguments keeps them within a page.
        "mov rcx, [rbx + {words}]",
        "lea rax, [rcx*8 + 15]",
        "and rax, -16",
        "sub rsp, rax",
        "2:",
        "sub rcx, 1",
        "jc 3f",
        "mov rax, [rbx + rcx*8 + {stack}]",
        "mov [rsp + rcx*8], rax",
        "jmp 2b",
        "3:",
        "movq xmm0, [rbx + {vector}]",
        "movq xmm1, [rbx + {vector} + 8]",
        "movq xmm2, [rbx + {vector} + 16]",
        "movq xmm3, [rbx + {vector} + 24]",
        "mov rcx, [rbx + {general}]",
        "mov rdx, [rbx + {general} + 8]",
        "mov r8, [rbx + {general} + 16]",
        "mov r9, [rbx + {general} + 24]",
        "call qword ptr [rbx + {function}]",
        "mov rcx, [rbx + {errno}]",
        "test rcx, rcx",
        "jz 4f",
        "mov ecx, [rcx]",
        "mov rdx, [rbx + {capture}]",
        "mov [rdx], ecx",
        "4:",
        "mov [rbx + {result_general}], rax",
        "movq [rbx + {result_vector}], xmm0",
        "mov rbx, [rbp - 8]",
        "mov rsp, rbp",
        "pop rbp",
        "ret",
        function = const FUNCTION * 8,
        words = const STACK_WORDS * 8,
        errno = const ERRNO * 8,
        capture = const CAPTURE * 8,
        general = const GENERAL * 8,
        vector = const VECTOR * 8,
        result_general = const RESULT_GENERAL * 8,
        result_vector = const RESULT_VECTOR * 8,
        stack = const STACK * 8,
    )
}

#[cfg(target_arch = "aarch64")]
#[unsafe(naked)]
unsafe extern "C" fn trampoline(block: *mut u64) {
    std::arch::naked_asm!(
        ".cfi_startproc",
        "stp x29, x30, [sp, #-32]!",
        ".cfi_def_cfa_offset 32",
        ".cfi_offset x29, -32",
        ".cfi_offset x30, -24",
        "mov x29, sp",
        ".cfi_def_cfa_register x29",
        "str x19, [sp, #16]",
        ".cfi_offset x19, -16",
        "mov x19, x0",
        // The stack arguments, an even number of words so that sp stays aligned to 16.
        "ldr x9, [x19, #{words}]",
        "add x10, x9, #1",
        "and x10, x10, #-2",
        "sub sp, sp, x10, lsl #3",
        "add x11, x19, #{stack}",
        "2:",
        "cbz x9, 3f",
        "sub x9, x9, #1",
        "ldr x12, [x11, x9, lsl #3]",
        "str x12, [sp, x9, lsl #3]",
        "b 2b",
        "3:",
        "ldp d0, d1, [x19, #{vector}]",
        "ldp d2, d3, [x19, #{vector} + 16]",
        "ldp d4, d5, [x19, #{vector} + 32]",
        "ldp d6, d7, [x19, #{vector} + 48]",
        "ldr x8, [x19, #{result_address}]",
        "ldp x0, x1, [x19, #{general}]",
        "ldp x2, x3, [x19, #{general} + 16]",
        "ldp x4, x5, [x19, #{general} + 32]",
        "ldp x6, x7, [x19, #{general} + 48]",
        "ldr x16, [x19, #{function}]",
        "blr x16",
        "ldr x9, [x19, #{errno}]",
        "cbz x9, 4f",
        "ldr w9, [x9]",
        "ldr x10, [x19, #{capture}]",
        "str w9, [x10]",
        "4:",
        "stp x0, x1, [x19, #{result_general}]",
        "stp d0, d1, [x19, #{result_vector}]",
        "stp d2, d3, [x19, #{result_vector} + 16]",
        "mov sp, x29",
        ".cfi_def_cfa_register sp",
        "ldr x19, [sp, #16]",
        ".cfi_restore x19",
        "ldp x29, x30, [sp], #32",
        ".cfi_def_cfa_offset 0",
        ".cfi_restore x29",
        ".cfi_restore x30",
        "ret",
        ".cfi_endproc",
        function = const FUNCTION * 8,
        words = const STACK_WORDS * 8,
        errno = const ERRNO * 8,
        capture = const CAPTURE * 8,
        general = const GENERAL * 8,
        vector = const VECTOR * 8,
        result_address = const RESULT_ADDRESS * 8,
        result_general = const RESULT_GENERAL * 8,
        result_vector = const RESULT_VECTOR * 8,
        stack = const STACK * 8,
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The slots a JVM names when it refuses a call, or one below the limit it links.
    #[test]
    fn a_call_counts_the_slots_a_jvm_counts() {
        let slots = |encoded: &[i32]| Plan::new(encoded).slots;
        // `void(struct { char c[9]; })`: a long's two and a byte's one, or an address's two.
        let nine_bytes = if HOST == Convention::Windows { 2 } else { 3 };
        assert_eq!(slots(&[-1, 0, 0, 1, 3, 9, 0]), 2 + nine_bytes);
        // `void(int, long)` with `errno` captured.
        assert_eq!(slots(&[-1, 1, 0, 2, 1, 4, 1, 8]), 7);
        // A mixed sixteen-byte result uses more than one register, or memory.
        assert_eq!(slots(&[-1, 0, 3, 16, 2, 0, 0, 8, 8, 1, 8, 0]), 4);
    }

    /// `struct { double a, b, c, d; }` travels in four vector registers on Windows on aarch64, and
    /// as the address of a copy when the function takes variable arguments.
    #[test]
    fn windows_on_aarch64_counts_a_struct_of_doubles_in_a_variable_call_as_an_address() {
        let doubles = Value::Aggregate {
            size: 32,
            members: (0..4).map(|n| (8 * n, Scalar::Float(8))).collect(),
        };
        assert_eq!(slots(Convention::WindowsArm64, &doubles, false), 8);
        assert_eq!(slots(Convention::WindowsArm64, &doubles, true), 2);
        assert_eq!(slots(Convention::Aapcs64, &doubles, true), 8);
    }

    /// Four doubles come back in four registers on AArch64. An allocator's segment that holds only
    /// part of them gets that part, and nothing is written behind it.
    #[test]
    fn a_segment_that_is_too_small_gets_what_fits() {
        let doubles = [1u8, 2, 3, 4].map(|n| u64::from_ne_bytes([n; 8]));
        let mut block = vec![0u64; STACK];
        block[RESULT_VECTOR..][..4].copy_from_slice(&doubles);
        let moves: Vec<_> = (0..4u8)
            .map(|n| (usize::from(n) * 8, 8, Place::Vector(n)))
            .collect();
        let whole: Vec<u8> = doubles.iter().flat_map(|d| d.to_ne_bytes()).collect();
        for size in [0, 5, 8, 12, 32] {
            let mut to = vec![0u8; size];
            // SAFETY: The block has every word a plan can name, and `to` has `size` bytes.
            unsafe { store_registers(&moves, block.as_ptr(), to.as_mut_ptr(), size) };
            assert_eq!(to, whole[..size]);
        }
    }
}

//! How each platform's C calling convention sorts a call's arguments and result into registers and
//! stack bytes. Nothing here depends on the platform it runs on, so every convention is tested on
//! any machine.
//!
//! The rules are those of the System V x86-64 psABI ("Parameter Passing", "Returning of Values"),
//! of the Procedure Call Standard for the Arm 64-bit Architecture ("Parameter passing", "Result
//! return", whose stage and rule numbers appear below), of Apple's "Writing ARM64 code for Apple
//! platforms", and of Microsoft's "x64 calling convention" and "Overview of ARM64 ABI
//! conventions". `java.lang.foreign` allows no packed struct and nothing aligned to more than
//! eight bytes, so no rule for those is here.

/// A platform's C calling convention.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Convention {
    SystemV,
    Aapcs64,
    Apple,
    /// Windows on x86-64.
    Windows,
    /// Windows on aarch64: AAPCS64, but for a function that takes variable arguments.
    WindowsArm64,
}

impl Convention {
    /// How many general-purpose registers carry arguments.
    const fn general_registers(self) -> u8 {
        match self {
            Convention::SystemV => 6,
            Convention::Aapcs64 | Convention::Apple | Convention::WindowsArm64 => 8,
            Convention::Windows => 4,
        }
    }

    /// The alignment of the copy of an argument that travels by its address.
    const fn copy_alignment(self) -> usize {
        match self {
            Convention::SystemV
            | Convention::Aapcs64
            | Convention::Apple
            | Convention::WindowsArm64 => 8,
            // "the caller-allocated temporary memory must be 16-byte aligned"
            Convention::Windows => 16,
        }
    }
}

/// How many vector registers carry arguments, in every convention but Windows's.
const VECTOR_REGISTERS: u8 = 8;

/// The stack below the arguments of a call on Windows. "The caller must always allocate sufficient
/// space to store four register parameters, even if the callee doesn't take that many parameters."
const WINDOWS_SHADOW: usize = 32;

/// The most members a homogeneous floating-point aggregate has.
const MOST_HFA_MEMBERS: usize = 4;

/// The largest aggregate that any rule looks into the members of: four `double`s.
pub const LARGEST_SORTED_BY_MEMBERS: usize = 32;

/// A C type of one value, by what the rules ask of it.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Scalar {
    /// An integer or a pointer of this many bytes.
    Integer(u8),
    /// A `float` or a `double`.
    Float(u8),
}

impl Scalar {
    fn size(self) -> usize {
        match self {
            Scalar::Integer(size) | Scalar::Float(size) => usize::from(size),
        }
    }
}

/// The type of an argument or a result.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Value {
    Scalar(Scalar),
    /// A struct or union: its size, and the offset and type of every scalar in it, those of
    /// nested aggregates and array elements included, and an integer of size 0 when it has arrays
    /// without elements. One larger than
    /// [`LARGEST_SORTED_BY_MEMBERS`] bytes may leave its members out.
    Aggregate {
        size: usize,
        members: Vec<(usize, Scalar)>,
    },
}

/// Where bytes of an argument or a result travel.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Place {
    /// The argument or result register of this number among the general-purpose ones.
    General(u8),
    /// The same among the vector registers.
    Vector(u8),
    /// This many bytes above the stack pointer at the call.
    Stack(usize),
    /// The register that holds only the address of a result in memory (`x8`).
    ResultAddress,
}

/// One move of an argument's bytes.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Step {
    /// `len` bytes of argument `arg`, from its byte `from`, go to `to`. A move to the stack may
    /// be longer than a register. A scalar is first extended to `len` bytes: eight when it has a
    /// register or a slot of its own, and its own size where Apple packs it.
    Copy {
        arg: usize,
        from: usize,
        len: usize,
        to: Place,
    },
    /// Argument `arg` is copied to memory of the caller, at `at` in an area of its own, and the
    /// address of the copy goes to `to`.
    ByPointer {
        arg: usize,
        len: usize,
        at: usize,
        to: Place,
    },
}

/// How the result comes back.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Returned {
    Nothing,
    /// The bytes from each offset of the result are in the register.
    Registers(Vec<(usize, usize, Place)>),
    /// The callee writes the result at an address the caller passes in this place.
    Memory(Place),
}

/// Where everything of one call travels.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Sorted {
    pub steps: Vec<Step>,
    pub returned: Returned,
    /// The bytes of stack the arguments take.
    pub stack: usize,
    /// How many vector registers carry arguments. A System V callee with variable arguments is
    /// told this in `%al`.
    pub vectors: u8,
    /// The size of the area for the copies of [`Step::ByPointer`].
    pub copies: usize,
}

/// The class of one eightbyte under System V.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Class {
    /// Only padding.
    None,
    Integer,
    Sse,
}

struct Sorter {
    convention: Convention,
    /// The next general-purpose register (NGRN). On Windows it counts the arguments of
    /// both kinds and the address of a result, because the register follows from the position.
    general: u8,
    /// The next vector register (NSRN).
    vector: u8,
    /// The next free byte of the stack (NSAA).
    stack: usize,
    copies: usize,
    steps: Vec<Step>,
}

impl Sorter {
    fn stack_slot(&mut self, size: usize, align: usize) -> Place {
        let at = self.stack.next_multiple_of(align);
        self.stack = at + size;
        Place::Stack(at)
    }

    fn copy(&mut self, arg: usize, from: usize, len: usize, to: Place) {
        self.steps.push(Step::Copy { arg, from, len, to });
    }

    /// The next general register, or `None` when they are used up.
    fn take_general(&mut self) -> Option<Place> {
        (self.general < self.convention.general_registers()).then(|| {
            self.general += 1;
            Place::General(self.general - 1)
        })
    }

    fn take_vector(&mut self) -> Option<Place> {
        (self.vector < VECTOR_REGISTERS).then(|| {
            self.vector += 1;
            Place::Vector(self.vector - 1)
        })
    }

    fn system_v(&mut self, arg: usize, value: &Value) {
        match value {
            &Value::Scalar(scalar) => {
                let register = match scalar {
                    Scalar::Integer(_) => self.take_general(),
                    Scalar::Float(_) => self.take_vector(),
                };
                // "The size of each argument gets rounded up to eightbytes."
                let to = register.unwrap_or_else(|| self.stack_slot(8, 8));
                self.copy(arg, 0, 8, to);
            }
            Value::Aggregate { size, members } => {
                let size = *size;
                if size == 0 {
                    return;
                }
                if let Some(classes) = eightbytes(size, members) {
                    let needs = |class| classes.iter().filter(|&&c| c == class).count();
                    let general = usize::from(self.convention.general_registers() - self.general);
                    let vector = usize::from(VECTOR_REGISTERS - self.vector);
                    // "If there are no registers available for any eightbyte of an argument, the
                    // whole argument is passed on the stack."
                    if needs(Class::Integer) <= general && needs(Class::Sse) <= vector {
                        for (i, class) in classes.into_iter().enumerate() {
                            let register = match class {
                                Class::None => continue,
                                Class::Integer => self.take_general(),
                                Class::Sse => self.take_vector(),
                            };
                            let to = register.expect("the registers were counted");
                            self.copy(arg, 8 * i, (size - 8 * i).min(8), to);
                        }
                        return;
                    }
                }
                let to = self.stack_slot(size.next_multiple_of(8), 8);
                self.copy(arg, 0, size, to);
            }
        }
    }

    /// AAPCS64 and Apple's variant of it, for an argument that is not variable under Apple's.
    fn aarch64(&mut self, arg: usize, value: &Value) {
        let apple = self.convention == Convention::Apple;
        match value {
            &Value::Scalar(scalar) => {
                // C.1 and C.9.
                let register = match scalar {
                    Scalar::Integer(_) => self.take_general(),
                    Scalar::Float(_) => self.take_vector(),
                };
                let (to, width) = match register {
                    Some(to) => (to, 8),
                    // "Function arguments may consume slots on the stack that are not multiples
                    // of 8 bytes."
                    None if apple => (self.stack_slot(scalar.size(), scalar.size()), scalar.size()),
                    // C.5, C.14, C.16.
                    None => (self.stack_slot(8, 8), 8),
                };
                self.copy(arg, 0, width, to);
            }
            Value::Aggregate { size, members } => {
                let size = *size;
                if let Some((count, element)) = homogeneous(size, members) {
                    // C.2: one register for each member.
                    if usize::from(self.vector) + count <= usize::from(VECTOR_REGISTERS) {
                        for i in 0..count {
                            let to = self.take_vector().expect("the registers were counted");
                            self.copy(arg, i * element, element, to);
                        }
                        return;
                    }
                    // C.3, C.4, C.6. Apple "doesn't add unused bytes to the stack".
                    self.vector = VECTOR_REGISTERS;
                    let to = if apple {
                        self.stack_slot(size, element)
                    } else {
                        self.stack_slot(size.next_multiple_of(8), 8)
                    };
                    self.copy(arg, 0, size, to);
                } else if size > 16 {
                    self.by_pointer(arg, size);
                } else {
                    // B.5, C.12.
                    let words = size.div_ceil(8);
                    let free = usize::from(self.convention.general_registers() - self.general);
                    if words <= free {
                        for i in 0..words {
                            let to = self.take_general().expect("the registers were counted");
                            self.copy(arg, 8 * i, (size - 8 * i).min(8), to);
                        }
                    } else {
                        // C.13, C.14, C.15.
                        self.general = self.convention.general_registers();
                        let to = self.stack_slot(8 * words, 8);
                        self.copy(arg, 0, size, to);
                    }
                }
            }
        }
    }

    /// Windows on aarch64, for every argument of a function that takes variable ones, the named
    /// ones included: "All composites are treated alike", and "SIMD and floating-point registers
    /// aren't used. Effectively, it's the same as following rules C.12–C.15 to allocate arguments
    /// to an imaginary stack, where the first 64 bytes of the stack are loaded into x0-x7". So an
    /// argument may lie partly in registers and partly on the stack.
    fn windows_arm64_variable(&mut self, arg: usize, value: &Value) {
        let size = match value {
            Value::Scalar(_) => 8,
            // B.4, with no homogeneous aggregate to except.
            Value::Aggregate { size, .. } if *size > 16 => return self.by_pointer(arg, *size),
            Value::Aggregate { size, .. } => *size,
        };
        for word in 0..size.div_ceil(8) {
            let to = self.take_general();
            let to = to.unwrap_or_else(|| self.stack_slot(8, 8));
            self.copy(arg, 8 * word, (size - 8 * word).min(8), to);
        }
    }

    /// B.4: the address of a copy, which travels as any pointer does.
    fn by_pointer(&mut self, arg: usize, len: usize) {
        let to = self.take_general();
        let to = to.unwrap_or_else(|| self.stack_slot(8, 8));
        self.pointer_to_copy(arg, len, to);
    }

    fn pointer_to_copy(&mut self, arg: usize, len: usize, to: Place) {
        let at = self.copies;
        self.copies += len.next_multiple_of(self.convention.copy_alignment());
        self.steps.push(Step::ByPointer { arg, len, at, to });
    }

    /// "Any argument that doesn't fit in 8 bytes, or isn't 1, 2, 4, or 8 bytes, must be passed by
    /// reference. A single argument is never spread across multiple registers."
    fn windows(&mut self, arg: usize, value: &Value, variable: bool) {
        let register = self.take_general();
        let floating = matches!(value, Value::Scalar(Scalar::Float(_)));
        let to = match register {
            Some(Place::General(n)) if floating => {
                // "For floating-point values only, both the integer register and the
                // floating-point register must contain the value".
                if variable {
                    self.copy(arg, 0, 8, Place::General(n));
                }
                Place::Vector(n)
            }
            Some(to) => to,
            None => self.stack_slot(8, 8),
        };
        match value {
            Value::Scalar(_) => self.copy(arg, 0, 8, to),
            Value::Aggregate { size, .. } if in_one_word(*size) => self.copy(arg, 0, *size, to),
            Value::Aggregate { size, .. } => self.pointer_to_copy(arg, *size, to),
        }
    }

    /// Apple: "Assign the variadic argument to the appropriate number of 8-byte stack slots",
    /// after the stages that pad it and that make a large composite a pointer.
    fn apple_variable(&mut self, arg: usize, value: &Value) {
        let (size, by_pointer) = match value {
            Value::Scalar(_) => (8, false),
            Value::Aggregate { size, members } => {
                (*size, *size > 16 && homogeneous(*size, members).is_none())
            }
        };
        if size == 0 {
            return;
        }
        if by_pointer {
            let to = self.stack_slot(8, 8);
            self.pointer_to_copy(arg, size, to);
        } else {
            let to = self.stack_slot(size.next_multiple_of(8), 8);
            self.copy(arg, 0, size, to);
        }
    }
}

/// Whether Windows passes and returns an aggregate of this size as an integer of the same size.
fn in_one_word(size: usize) -> bool {
    matches!(size, 1 | 2 | 4 | 8)
}

/// The class of each eightbyte of an aggregate, or `None` when it travels in memory.
fn eightbytes(size: usize, members: &[(usize, Scalar)]) -> Option<Vec<Class>> {
    // Larger than two eightbytes, and no type here is a vector that could make an exception.
    if size > 16 {
        return None;
    }
    let mut classes = vec![Class::None; size.div_ceil(8)];
    // An array without elements has no class.
    for &(offset, scalar) in members.iter().filter(|(_, scalar)| scalar.size() > 0) {
        let class = &mut classes[offset / 8];
        // "If one of the classes is INTEGER, the result is the INTEGER." "Otherwise class SSE
        // is used."
        *class = match scalar {
            Scalar::Integer(_) => Class::Integer,
            Scalar::Float(_) if *class == Class::Integer => Class::Integer,
            Scalar::Float(_) => Class::Sse,
        };
    }
    Some(classes)
}

/// The number and size of the members of a homogeneous floating-point aggregate: one to four
/// uniquely addressable members of one floating-point type, which make up its whole size. An array
/// without elements isn't standard C. The standard says nothing about it, and gcc and clang don't
/// take an aggregate that has one for homogeneous.
fn homogeneous(size: usize, members: &[(usize, Scalar)]) -> Option<(usize, usize)> {
    if size > LARGEST_SORTED_BY_MEMBERS {
        return None;
    }
    let &(_, base @ Scalar::Float(element)) = members.first()? else {
        return None;
    };
    if members.iter().any(|&(_, scalar)| scalar != base) {
        return None;
    }
    let mut offsets: Vec<usize> = members.iter().map(|&(offset, _)| offset).collect();
    offsets.sort_unstable();
    offsets.dedup();
    let (count, element) = (offsets.len(), usize::from(element));
    (count <= MOST_HFA_MEMBERS && size == count * element).then_some((count, element))
}

/// Whether an aggregate argument travels as the address of a copy. `variable` says that the
/// function takes variable arguments.
pub fn by_address(
    convention: Convention,
    size: usize,
    members: &[(usize, Scalar)],
    variable: bool,
) -> bool {
    match convention {
        Convention::SystemV => false,
        // No aggregate is homogeneous there.
        Convention::WindowsArm64 if variable => size > 16,
        Convention::Aapcs64 | Convention::Apple | Convention::WindowsArm64 => {
            size > 16 && homogeneous(size, members).is_none()
        }
        Convention::Windows => !in_one_word(size),
    }
}

/// Sorts a call whose arguments from `variadic` on are variable ones.
pub fn sort(
    convention: Convention,
    arguments: &[Value],
    result: Option<&Value>,
    variadic: Option<usize>,
) -> Sorted {
    let mut sorter = Sorter {
        convention,
        general: 0,
        vector: 0,
        stack: match convention {
            Convention::Windows => WINDOWS_SHADOW,
            Convention::SystemV
            | Convention::Aapcs64
            | Convention::Apple
            | Convention::WindowsArm64 => 0,
        },
        copies: 0,
        steps: Vec::new(),
    };
    // The result comes first: under System V and on Windows its address takes the first register.
    let returned = sorter.returned(result);
    for (i, argument) in arguments.iter().enumerate() {
        let variable = variadic.is_some_and(|first| i >= first);
        match convention {
            Convention::SystemV => sorter.system_v(i, argument),
            Convention::Windows => sorter.windows(i, argument, variable),
            Convention::Apple if variable => sorter.apple_variable(i, argument),
            Convention::WindowsArm64 if variadic.is_some() => {
                sorter.windows_arm64_variable(i, argument);
            }
            Convention::Aapcs64 | Convention::Apple | Convention::WindowsArm64 => {
                sorter.aarch64(i, argument);
            }
        }
    }
    Sorted {
        steps: sorter.steps,
        returned,
        // Apple: "insert padding on the stack to maintain the 8-byte alignment requirements". The
        // copies follow the arguments, so they need theirs too.
        stack: sorter.stack.next_multiple_of(convention.copy_alignment()),
        vectors: sorter.vector,
        copies: sorter.copies,
    }
}

impl Sorter {
    fn returned(&mut self, result: Option<&Value>) -> Returned {
        let Some(result) = result else {
            return Returned::Nothing;
        };
        match result {
            &Value::Scalar(scalar) => {
                let register = match scalar {
                    Scalar::Integer(_) => Place::General(0),
                    Scalar::Float(_) => Place::Vector(0),
                };
                Returned::Registers(vec![(0, scalar.size(), register)])
            }
            Value::Aggregate { size, members } => match self.convention {
                Convention::SystemV => self.system_v_returned(*size, members),
                Convention::Aapcs64 | Convention::Apple | Convention::WindowsArm64 => {
                    aarch64_returned(*size, members)
                }
                Convention::Windows if in_one_word(*size) => {
                    Returned::Registers(vec![(0, *size, Place::General(0))])
                }
                // "Otherwise, the caller must allocate memory for the return value and pass a
                // pointer to it as the first argument."
                Convention::Windows => {
                    Returned::Memory(self.take_general().expect("no argument has a register yet"))
                }
            },
        }
    }

    fn system_v_returned(&mut self, size: usize, members: &[(usize, Scalar)]) -> Returned {
        let Some(classes) = eightbytes(size, members) else {
            // "the caller provides space for the return value and passes the address of this
            // storage in %rdi as if it were the first argument"
            let to = self.take_general().expect("no argument has a register yet");
            return Returned::Memory(to);
        };
        let (mut general, mut vector) = (0, 0);
        let mut moves = Vec::new();
        for (i, class) in classes.into_iter().enumerate() {
            let (next, register): (&mut u8, fn(u8) -> Place) = match class {
                Class::None => continue,
                Class::Integer => (&mut general, Place::General),
                Class::Sse => (&mut vector, Place::Vector),
            };
            moves.push((8 * i, (size - 8 * i).min(8), register(*next)));
            *next += 1;
        }
        Returned::Registers(moves)
    }
}

/// "If ... `void func(T arg)` would require that arg be passed as a value in a register (or set of
/// registers) ... then the result is returned in the same registers", and in memory otherwise.
fn aarch64_returned(size: usize, members: &[(usize, Scalar)]) -> Returned {
    if let Some((count, element)) = homogeneous(size, members) {
        let moves = (0..count)
            .zip(0..)
            .map(|(i, register)| (i * element, element, Place::Vector(register)));
        Returned::Registers(moves.collect())
    } else if size <= 16 {
        let moves = (0..size.div_ceil(8))
            .zip(0..)
            .map(|(i, register)| (8 * i, (size - 8 * i).min(8), Place::General(register)));
        Returned::Registers(moves.collect())
    } else {
        Returned::Memory(Place::ResultAddress)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const BYTE: Scalar = Scalar::Integer(1);
    const INT: Scalar = Scalar::Integer(4);
    const LONG: Scalar = Scalar::Integer(8);
    const FLOAT: Scalar = Scalar::Float(4);
    const DOUBLE: Scalar = Scalar::Float(8);

    /// Those with a standard that knows empty structs.
    const EVERY: [Convention; 4] = [
        Convention::SystemV,
        Convention::Aapcs64,
        Convention::Apple,
        Convention::WindowsArm64,
    ];
    const AARCH64: [Convention; 3] = [
        Convention::Aapcs64,
        Convention::Apple,
        Convention::WindowsArm64,
    ];

    fn scalar(scalar: Scalar) -> Value {
        Value::Scalar(scalar)
    }

    /// A struct of these members, each at its natural alignment.
    fn structure(members: &[Scalar]) -> Value {
        let (mut size, mut widest) = (0, 1);
        let members = members
            .iter()
            .map(|&member| {
                let at = usize::next_multiple_of(size, member.size());
                size = at + member.size();
                widest = widest.max(member.size());
                (at, member)
            })
            .collect();
        Value::Aggregate {
            size: size.next_multiple_of(widest),
            members,
        }
    }

    fn copy(arg: usize, from: usize, len: usize, to: Place) -> Step {
        Step::Copy { arg, from, len, to }
    }

    fn arguments(convention: Convention, arguments: &[Value]) -> Vec<Step> {
        sort(convention, arguments, None, None).steps
    }

    /// The places of the steps of argument `arg`.
    fn places(sorted: &Sorted, arg: usize) -> Vec<Place> {
        sorted
            .steps
            .iter()
            .filter_map(|step| match *step {
                Step::Copy { arg: a, to, .. } | Step::ByPointer { arg: a, to, .. } => {
                    (a == arg).then_some(to)
                }
            })
            .collect()
    }

    use Place::{General, ResultAddress, Stack, Vector};

    /// `n` scalars of one type, which fill registers.
    fn filled(n: usize, of: Scalar) -> Vec<Value> {
        vec![scalar(of); n]
    }

    #[test]
    fn the_system_v_example_takes_the_registers_the_document_names() {
        // The psABI's "Parameter Passing Example", without its `long double` and wide vectors:
        // e, f, s {int a, b; double d}, g, h, m, n, i, j, k.
        let s = structure(&[INT, INT, DOUBLE]);
        let call = [
            scalar(INT),
            scalar(INT),
            s,
            scalar(INT),
            scalar(INT),
            scalar(DOUBLE),
            scalar(DOUBLE),
            scalar(INT),
            scalar(INT),
            scalar(INT),
        ];
        let sorted = sort(Convention::SystemV, &call, None, None);
        let expected: [&[Place]; 10] = [
            &[General(0)],
            &[General(1)],
            &[General(2), Vector(0)],
            &[General(3)],
            &[General(4)],
            &[Vector(1)],
            &[Vector(2)],
            &[General(5)],
            &[Stack(0)],
            &[Stack(8)],
        ];
        for (arg, expected) in expected.into_iter().enumerate() {
            assert_eq!(places(&sorted, arg), expected, "argument {arg}");
        }
        assert_eq!((sorted.stack, sorted.vectors), (16, 3));
    }

    #[test]
    fn system_v_classes_each_eightbyte() {
        let sorted = |value: Value| places(&sort(Convention::SystemV, &[value], None, None), 0);
        assert_eq!(sorted(structure(&[FLOAT, FLOAT])), [Vector(0)]);
        assert_eq!(sorted(structure(&[FLOAT, INT])), [General(0)]);
        assert_eq!(
            sorted(structure(&[FLOAT, FLOAT, FLOAT])),
            [Vector(0), Vector(1)]
        );
        assert_eq!(
            sorted(structure(&[FLOAT, FLOAT, INT])),
            [Vector(0), General(0)]
        );
        assert_eq!(sorted(structure(&[LONG, DOUBLE])), [General(0), Vector(0)]);
        // A union of a float and an int is an integer.
        let union = Value::Aggregate {
            size: 4,
            members: vec![(0, FLOAT), (0, INT)],
        };
        assert_eq!(sorted(union), [General(0)]);
        // More than two eightbytes travel in memory, whatever they hold.
        assert_eq!(sorted(structure(&[DOUBLE, DOUBLE, DOUBLE])), [Stack(0)]);
    }

    #[test]
    fn system_v_gives_back_the_registers_of_an_argument_that_does_not_fit() {
        let mut call = filled(5, LONG);
        call.push(structure(&[LONG, LONG]));
        call.push(scalar(INT));
        let sorted = sort(Convention::SystemV, &call, None, None);
        assert_eq!(places(&sorted, 5), [Stack(0)]);
        assert_eq!(places(&sorted, 6), [General(5)]);
        assert_eq!(sorted.stack, 16);

        // The same for vector registers, and for a mixed aggregate with a free general one.
        let mut call = filled(8, DOUBLE);
        call.push(structure(&[LONG, DOUBLE]));
        call.push(scalar(INT));
        let sorted = sort(Convention::SystemV, &call, None, None);
        assert_eq!(places(&sorted, 8), [Stack(0)]);
        assert_eq!(places(&sorted, 9), [General(0)]);
    }

    #[test]
    fn system_v_returns_a_large_struct_through_a_first_argument() {
        let large = structure(&[LONG, LONG, LONG]);
        let sorted = sort(Convention::SystemV, &[scalar(INT)], Some(&large), None);
        assert_eq!(sorted.returned, Returned::Memory(General(0)));
        assert_eq!(places(&sorted, 0), [General(1)]);

        let mixed = structure(&[DOUBLE, LONG]);
        let sorted = sort(Convention::SystemV, &[], Some(&mixed), None);
        assert_eq!(
            sorted.returned,
            Returned::Registers(vec![(0, 8, Vector(0)), (8, 8, General(0))])
        );
        let pair = structure(&[FLOAT, FLOAT, FLOAT]);
        let sorted = sort(Convention::SystemV, &[], Some(&pair), None);
        assert_eq!(
            sorted.returned,
            Returned::Registers(vec![(0, 8, Vector(0)), (8, 4, Vector(1))])
        );
    }

    #[test]
    fn a_homogeneous_aggregate_takes_a_vector_register_for_each_member() {
        for convention in AARCH64 {
            let sorted = |value: Value| arguments(convention, &[value]);
            assert_eq!(
                sorted(structure(&[FLOAT, FLOAT, FLOAT])),
                [
                    copy(0, 0, 4, Vector(0)),
                    copy(0, 4, 4, Vector(1)),
                    copy(0, 8, 4, Vector(2)),
                ]
            );
            // Four doubles are 32 bytes, and still travel in registers.
            assert_eq!(sorted(structure(&[DOUBLE; 4])).len(), 4);
            // A union of a float and three floats has three uniquely addressable members.
            let union = Value::Aggregate {
                size: 12,
                members: vec![(0, FLOAT), (0, FLOAT), (4, FLOAT), (8, FLOAT)],
            };
            assert_eq!(sorted(union).len(), 3);
            // Two types, or five members, are not homogeneous.
            assert_eq!(
                sorted(structure(&[FLOAT, INT])),
                [copy(0, 0, 8, General(0))]
            );
            assert_eq!(
                sorted(structure(&[DOUBLE, FLOAT])),
                [copy(0, 0, 8, General(0)), copy(0, 8, 8, General(1))]
            );
            assert!(matches!(
                sorted(structure(&[FLOAT; 5]))[..],
                [Step::ByPointer { len: 20, .. }]
            ));
        }
    }

    #[test]
    fn aarch64_passes_a_large_composite_as_the_address_of_a_copy() {
        for convention in AARCH64 {
            let large = structure(&[LONG, LONG, BYTE]);
            let sorted = sort(convention, &[large.clone(), scalar(INT), large], None, None);
            assert_eq!(
                sorted.steps,
                [
                    Step::ByPointer {
                        arg: 0,
                        len: 24,
                        at: 0,
                        to: General(0),
                    },
                    copy(1, 0, 8, General(1)),
                    Step::ByPointer {
                        arg: 2,
                        len: 24,
                        at: 24,
                        to: General(2),
                    },
                ]
            );
            assert_eq!(sorted.copies, 48);
        }
    }

    #[test]
    fn aarch64_never_splits_an_argument_between_registers_and_stack() {
        for convention in AARCH64 {
            // C.13: after a composite that does not fit, no integer takes a register.
            let mut call = filled(7, LONG);
            call.push(structure(&[LONG, LONG]));
            call.push(scalar(LONG));
            let sorted = sort(convention, &call, None, None);
            assert_eq!(places(&sorted, 7), [Stack(0)]);
            assert_eq!(places(&sorted, 8), [Stack(16)]);
            // C.3: the same for the vector registers.
            let mut call = filled(6, DOUBLE);
            call.push(structure(&[FLOAT, FLOAT, FLOAT]));
            call.push(scalar(DOUBLE));
            let sorted = sort(convention, &call, None, None);
            assert_eq!(places(&sorted, 6), [Stack(0)]);
            assert!(matches!(places(&sorted, 7)[..], [Stack(at)] if at >= 12));
        }
    }

    #[test]
    fn apple_packs_named_stack_arguments() {
        // Apple's example: `two_stack_args(char w0 .. w7, char s0, char s1)`, where s0 takes a
        // byte at sp and s1 one at sp+1.
        let call = filled(10, BYTE);
        let apple = sort(Convention::Apple, &call, None, None);
        assert_eq!(apple.steps[8], copy(8, 0, 1, Stack(0)));
        assert_eq!(apple.steps[7], copy(7, 0, 8, General(7)));
        assert_eq!(places(&apple, 8), [Stack(0)]);
        assert_eq!(places(&apple, 9), [Stack(1)]);
        assert_eq!(apple.stack, 8);
        // AAPCS64 gives each a slot of eight bytes (C.16).
        let standard = sort(Convention::Aapcs64, &call, None, None);
        assert_eq!(places(&standard, 9), [Stack(8)]);
        assert_eq!(standard.stack, 16);

        // A homogeneous aggregate keeps its own size and its element's alignment under Apple's.
        let mut call = filled(8, DOUBLE);
        call.extend(filled(8, LONG));
        call.push(structure(&[FLOAT, FLOAT, FLOAT]));
        call.push(scalar(BYTE));
        call.push(structure(&[FLOAT]));
        let apple = sort(Convention::Apple, &call, None, None);
        assert_eq!(places(&apple, 16), [Stack(0)]);
        assert_eq!(places(&apple, 17), [Stack(12)]);
        assert_eq!(places(&apple, 18), [Stack(16)]);
        let standard = sort(Convention::Aapcs64, &call, None, None);
        assert_eq!(places(&standard, 17), [Stack(16)]);
        assert_eq!(places(&standard, 18), [Stack(24)]);
    }

    #[test]
    fn apple_puts_every_variable_argument_on_the_stack() {
        let call = [
            scalar(LONG),
            scalar(INT),
            scalar(DOUBLE),
            structure(&[DOUBLE; 4]),
            structure(&[LONG, LONG, LONG]),
            structure(&[BYTE, BYTE, BYTE]),
        ];
        let apple = sort(Convention::Apple, &call, None, Some(1));
        assert_eq!(places(&apple, 0), [General(0)]);
        assert_eq!(places(&apple, 1), [Stack(0)]);
        assert_eq!(places(&apple, 2), [Stack(8)]);
        // A homogeneous aggregate is copied whole (B.3), a large composite is a pointer (B.4).
        assert_eq!(places(&apple, 3), [Stack(16)]);
        assert!(matches!(
            apple.steps[4],
            Step::ByPointer {
                arg: 4,
                to: Stack(48),
                ..
            }
        ));
        assert_eq!(places(&apple, 5), [Stack(56)]);
        assert_eq!(apple.stack, 64);
    }

    #[test]
    fn windows_on_aarch64_sorts_a_call_without_variable_arguments_as_aapcs64() {
        let call = [
            scalar(LONG),
            scalar(DOUBLE),
            structure(&[DOUBLE, DOUBLE]),
            structure(&[LONG, LONG, LONG]),
            structure(&[INT, INT]),
        ];
        assert_eq!(
            sort(Convention::WindowsArm64, &call, Some(&call[2]), None),
            sort(Convention::Aapcs64, &call, Some(&call[2]), None)
        );
    }

    #[test]
    fn windows_on_aarch64_passes_no_argument_of_a_variable_call_in_a_vector_register() {
        // `f(double, ...)` called with a `double`, a struct of two `double`s and one of four.
        let call = [
            scalar(DOUBLE),
            scalar(DOUBLE),
            structure(&[DOUBLE, DOUBLE]),
            structure(&[DOUBLE, DOUBLE, DOUBLE, DOUBLE]),
        ];
        let sorted = sort(Convention::WindowsArm64, &call, Some(&call[0]), Some(1));
        assert_eq!(places(&sorted, 0), [General(0)]);
        assert_eq!(places(&sorted, 1), [General(1)]);
        assert_eq!(places(&sorted, 2), [General(2), General(3)]);
        // Four `double`s are more than 16 bytes, and no homogeneous aggregate is excepted.
        assert!(sorted.steps.contains(&Step::ByPointer {
            arg: 3,
            len: 32,
            at: 0,
            to: General(4)
        }));
        assert_eq!((sorted.stack, sorted.vectors), (0, 0));
        // The result still comes back in a vector register.
        assert_eq!(
            sorted.returned,
            sort(Convention::Aapcs64, &call, Some(&call[0]), None).returned
        );
    }

    #[test]
    fn windows_on_aarch64_splits_a_variable_call_s_argument_between_registers_and_stack() {
        let mut call = filled(7, LONG);
        call.push(structure(&[LONG, LONG]));
        call.push(scalar(DOUBLE));
        let sorted = sort(Convention::WindowsArm64, &call, None, Some(1));
        assert_eq!(places(&sorted, 7), [General(7), Stack(0)]);
        assert_eq!(places(&sorted, 8), [Stack(8)]);
        assert_eq!(sorted.stack, 16);
    }

    #[test]
    fn variable_arguments_use_registers_outside_apple() {
        let call = [scalar(LONG), scalar(DOUBLE), structure(&[INT, INT])];
        for convention in [Convention::SystemV, Convention::Aapcs64] {
            let sorted = sort(convention, &call, None, Some(1));
            assert_eq!(sorted, sort(convention, &call, None, None));
            assert_eq!((sorted.stack, sorted.vectors), (0, 1));
        }
    }

    #[test]
    fn aarch64_returns_in_the_registers_an_argument_would_take() {
        for convention in AARCH64 {
            let returned = |value: &Value| sort(convention, &[], Some(value), None).returned;
            assert_eq!(
                returned(&structure(&[DOUBLE; 3])),
                Returned::Registers(vec![
                    (0, 8, Vector(0)),
                    (8, 8, Vector(1)),
                    (16, 8, Vector(2)),
                ])
            );
            assert_eq!(
                returned(&structure(&[LONG, INT])),
                Returned::Registers(vec![(0, 8, General(0)), (8, 8, General(1))])
            );
            // In memory, at an address in a register that carries no argument.
            let large = structure(&[LONG, LONG, LONG]);
            let sorted = sort(convention, &[scalar(INT)], Some(&large), None);
            assert_eq!(sorted.returned, Returned::Memory(ResultAddress));
            assert_eq!(places(&sorted, 0), [General(0)]);
        }
    }

    #[test]
    fn an_empty_struct_takes_nothing() {
        let empty = Value::Aggregate {
            size: 0,
            members: Vec::new(),
        };
        for convention in EVERY {
            let sorted = sort(
                convention,
                &[empty.clone(), scalar(INT)],
                Some(&empty),
                None,
            );
            assert_eq!(sorted.steps, [copy(1, 0, 8, General(0))]);
            assert_eq!(sorted.returned, Returned::Registers(Vec::new()));
        }
    }

    /// The examples of "x64 calling convention", with its own register names in the comments.
    #[test]
    fn a_windows_argument_takes_the_register_of_its_position() {
        // "a in RCX, b in XMM1, c in R8, d in XMM3, f then e passed on stack"
        let mixed = [INT, DOUBLE, INT, FLOAT, INT, FLOAT].map(scalar);
        let sorted = sort(Convention::Windows, &mixed, None, None);
        let expected = [
            General(0),
            Vector(1),
            General(2),
            Vector(3),
            Stack(32),
            Stack(40),
        ];
        for (arg, place) in expected.into_iter().enumerate() {
            assert_eq!(places(&sorted, arg), [place]);
        }
        assert_eq!(sorted.stack, 48);
        // The room for four registers is there without any argument.
        assert_eq!(sort(Convention::Windows, &[], None, None).stack, 32);
    }

    #[test]
    fn a_windows_struct_is_an_integer_or_the_address_of_an_aligned_copy() {
        for (members, size) in [
            (vec![BYTE], 1),
            (vec![BYTE, BYTE], 2),
            (vec![FLOAT], 4),
            (vec![DOUBLE], 8),
            (vec![FLOAT, FLOAT], 8),
        ] {
            let sorted = sort(
                Convention::Windows,
                &[structure(&members)],
                Some(&structure(&members)),
                None,
            );
            assert_eq!(sorted.steps, [copy(0, 0, size, General(0))]);
            assert_eq!(
                sorted.returned,
                Returned::Registers(vec![(0, size, General(0))])
            );
        }
        // The document has no empty struct. Its size is one of the "other sizes", and gcc and clang
        // give it a register.
        let others = [vec![], vec![BYTE; 3], vec![INT; 3], vec![LONG, LONG]];
        let call: Vec<Value> = others
            .iter()
            .chain([&vec![DOUBLE; 4]])
            .map(|m| structure(m))
            .collect();
        let sorted = sort(Convention::Windows, &call, None, None);
        let by_pointer = |arg, len, at, to| Step::ByPointer { arg, len, at, to };
        assert_eq!(
            sorted.steps,
            [
                by_pointer(0, 0, 0, General(0)),
                by_pointer(1, 3, 0, General(1)),
                by_pointer(2, 12, 16, General(2)),
                by_pointer(3, 16, 32, General(3)),
                by_pointer(4, 32, 48, Stack(32)),
            ]
        );
        assert_eq!((sorted.stack, sorted.copies), (48, 80));
        for members in others {
            // "pass a pointer to it as the first argument. The remaining arguments are then
            // shifted one argument to the right."
            let sorted = sort(
                Convention::Windows,
                &[scalar(INT), scalar(DOUBLE)],
                Some(&structure(&members)),
                None,
            );
            assert_eq!(sorted.returned, Returned::Memory(General(0)));
            assert_eq!(places(&sorted, 0), [General(1)]);
            assert_eq!(places(&sorted, 1), [Vector(2)]);
        }
    }

    #[test]
    fn a_windows_variable_number_has_both_registers() {
        let call = [LONG, DOUBLE, DOUBLE, INT, DOUBLE].map(scalar);
        let sorted = sort(Convention::Windows, &call, None, Some(2));
        assert_eq!(places(&sorted, 1), [Vector(1)]);
        assert_eq!(places(&sorted, 2), [General(2), Vector(2)]);
        assert_eq!(places(&sorted, 3), [General(3)]);
        assert_eq!(places(&sorted, 4), [Stack(32)]);
    }
}

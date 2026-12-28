//! Calls to C with random structs, unions and variable arguments, from a seed: the C side is
//! compiled by `cc`, and the program has to print what it prints on the JVM.
//!
//! Java fills each struct with random bytes. C folds every byte of every field it receives into a
//! number, and fills its result from that number, so one value in a wrong register or stack word
//! changes what the program prints.

use std::fmt::Write as _;

/// An xorshift64 generator.
struct Random(u64);

impl Random {
    fn next(&mut self) -> u64 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        self.0
    }

    fn below(&mut self, bound: usize) -> usize {
        usize::try_from(self.next() % bound as u64).expect("below a usize")
    }

    fn one_in(&mut self, n: usize) -> bool {
        self.below(n) == 0
    }
}

#[derive(Clone, Copy, PartialEq)]
struct Kind {
    c: &'static str,
    java: &'static str,
    layout: &'static str,
    size: usize,
}

const fn kind(c: &'static str, java: &'static str, layout: &'static str, size: usize) -> Kind {
    Kind {
        c,
        java,
        layout,
        size,
    }
}

const BOOL: Kind = kind("_Bool", "boolean", "JAVA_BOOLEAN", 1);
const BYTE: Kind = kind("int8_t", "byte", "JAVA_BYTE", 1);
const CHAR: Kind = kind("uint16_t", "char", "JAVA_CHAR", 2);
const SHORT: Kind = kind("int16_t", "short", "JAVA_SHORT", 2);
const INT: Kind = kind("int32_t", "int", "JAVA_INT", 4);
const LONG: Kind = kind("int64_t", "long", "JAVA_LONG", 8);
const FLOAT: Kind = kind("float", "float", "JAVA_FLOAT", 4);
const DOUBLE: Kind = kind("double", "double", "JAVA_DOUBLE", 8);
const POINTER: Kind = kind("void *", "MemorySegment", "ADDRESS", 8);
const KINDS: [Kind; 9] = [BOOL, BYTE, CHAR, SHORT, INT, LONG, FLOAT, DOUBLE, POINTER];
/// The types that C passes as they are among variable arguments.
const PROMOTED: [Kind; 4] = [INT, LONG, DOUBLE, POINTER];

#[derive(Clone)]
enum Shape {
    Value(Kind),
    Struct(Vec<Shape>),
    Union(Vec<Shape>),
    Array(Box<Shape>, usize),
}

impl Shape {
    fn align(&self) -> usize {
        match self {
            Shape::Value(kind) => kind.size,
            Shape::Struct(members) | Shape::Union(members) => {
                members.iter().map(Shape::align).max().unwrap_or(1)
            }
            Shape::Array(element, _) => element.align(),
        }
    }

    fn size(&self) -> usize {
        match self {
            Shape::Value(kind) => kind.size,
            Shape::Struct(members) => members
                .iter()
                .fold(0, |end: usize, member| {
                    end.next_multiple_of(member.align()) + member.size()
                })
                .next_multiple_of(self.align()),
            Shape::Union(members) => members
                .iter()
                .map(Shape::size)
                .max()
                .unwrap_or(0)
                .next_multiple_of(self.align()),
            Shape::Array(element, count) => element.size() * count,
        }
    }

    /// The offset and type of every value in the shape.
    fn leaves(&self, at: usize, found: &mut Vec<(usize, Kind)>) {
        match self {
            Shape::Value(kind) => found.push((at, *kind)),
            Shape::Struct(members) => {
                let mut end = at;
                for member in members {
                    end = end.next_multiple_of(member.align());
                    member.leaves(end, found);
                    end += member.size();
                }
            }
            Shape::Union(members) => members.iter().for_each(|m| m.leaves(at, found)),
            Shape::Array(element, count) => {
                (0..*count).for_each(|i| element.leaves(at + i * element.size(), found));
            }
        }
    }

    /// A C declaration of `name` with this type.
    fn c(&self, name: &str) -> String {
        let group = |keyword: &str, members: &[Shape]| {
            let mut text = format!("{keyword} {{ ");
            for (i, member) in members.iter().enumerate() {
                let _ = write!(text, "{}; ", member.c(&format!("m{i}")));
            }
            format!("{text}}} {name}")
        };
        match self {
            Shape::Value(kind) => format!("{} {name}", kind.c),
            Shape::Struct(members) => group("struct", members),
            Shape::Union(members) => group("union", members),
            Shape::Array(element, count) => element.c(&format!("{name}[{count}]")),
        }
    }

    /// The layout, with the padding C's rules ask for.
    fn java(&self) -> String {
        match self {
            Shape::Value(kind) => kind.layout.to_owned(),
            Shape::Struct(members) => {
                let mut parts = Vec::new();
                let mut end: usize = 0;
                for member in members {
                    let at = end.next_multiple_of(member.align());
                    if at > end {
                        parts.push(format!("paddingLayout({})", at - end));
                    }
                    parts.push(member.java());
                    end = at + member.size();
                }
                if self.size() > end {
                    parts.push(format!("paddingLayout({})", self.size() - end));
                }
                format!("structLayout({})", parts.join(", "))
            }
            Shape::Union(members) => {
                let mut parts: Vec<String> = members.iter().map(Shape::java).collect();
                if members.iter().all(|member| member.size() < self.size()) {
                    parts.push(format!("paddingLayout({})", self.size()));
                }
                format!("unionLayout({})", parts.join(", "))
            }
            Shape::Array(element, count) => {
                format!("sequenceLayout({count}, {})", element.java())
            }
        }
    }
}

fn value(random: &mut Random, kinds: &[Kind]) -> Shape {
    Shape::Value(kinds[random.below(kinds.len())])
}

/// A struct or union. `in_union` keeps out `_Bool`, whose byte other members would overwrite.
fn aggregate(random: &mut Random, depth: usize, in_union: bool) -> Shape {
    match random.below(8) {
        // Homogeneous floating-point aggregates, and the ones just past them.
        0 => {
            let element = if random.one_in(2) { FLOAT } else { DOUBLE };
            let count = 1 + random.below(5);
            let mut members = Vec::new();
            let mut left = count;
            while left > 0 {
                let take = 1 + random.below(left);
                let one = Shape::Value(element);
                members.push(match random.below(3) {
                    0 => Shape::Array(Box::new(one), take),
                    1 => Shape::Struct(vec![one; take]),
                    _ if take > 1 => {
                        Shape::Union(vec![Shape::Array(Box::new(one.clone()), take), one])
                    }
                    _ => one,
                });
                left -= members.last().map_or(0, |m| m.size() / element.size);
            }
            Shape::Struct(members)
        }
        1 if depth < 2 => {
            let count = 1 + random.below(3);
            let members = (0..count)
                .map(|_| member(random, depth + 1, true))
                .collect();
            Shape::Union(members)
        }
        // Floats beside integers, around one, two and four eightbytes.
        mode => {
            let limit = [8, 8, 16, 16, 32, 40][mode.saturating_sub(2)];
            let mut members = Vec::new();
            loop {
                members.push(member(random, depth + 1, in_union));
                if Shape::Struct(members.clone()).size() >= limit || random.one_in(5) {
                    break;
                }
            }
            // An empty tail, which can add padding.
            if random.one_in(12) {
                let element = value(random, &[BYTE, SHORT, INT, DOUBLE, FLOAT]);
                if tail_has_one_place(&members, &element, depth) {
                    members.push(Shape::Array(Box::new(element), 0));
                }
            }
            Shape::Struct(members)
        }
    }
}

/// Whether a struct with this empty array at its end has one place under the psABI's text and in
/// `gcc`. The psABI's classification of fields finds nothing in an array with no element. `gcc`
/// has such arrays as an extension of C, and counts one of integers that starts inside an
/// eightbyte as an integer in it.
fn tail_has_one_place(members: &[Shape], element: &Shape, depth: usize) -> bool {
    let Shape::Value(kind) = element else {
        return false;
    };
    if *kind == FLOAT || *kind == DOUBLE {
        return true;
    }
    let end = members.iter().fold(0, |end: usize, member| {
        end.next_multiple_of(member.align()) + member.size()
    });
    // Nested, the struct can start inside an eightbyte itself.
    depth == 0 && end.next_multiple_of(kind.size).is_multiple_of(8)
}

fn member(random: &mut Random, depth: usize, in_union: bool) -> Shape {
    let kinds: &[Kind] = if in_union { &KINDS[1..] } else { &KINDS };
    match random.below(10) {
        0 if depth < 3 => aggregate(random, depth, in_union),
        1 => {
            let element = if depth < 2 && random.one_in(3) {
                aggregate(random, depth + 1, in_union)
            } else {
                value(random, kinds)
            };
            Shape::Array(Box::new(element), 1 + random.below(5))
        }
        2 => value(random, &[FLOAT, DOUBLE]),
        _ => value(random, kinds),
    }
}

struct Signature {
    params: Vec<Shape>,
    result: Option<Shape>,
    variadic: Option<usize>,
    captures: bool,
}

/// The slots a JVM counts for an argument, which limits a call to 254.
fn slots(shape: &Shape) -> usize {
    shape.size().div_ceil(8) * 2
}

/// The named cases: more of one class than it has registers, narrow values on the stack, and a
/// struct that does not fit in what is left.
fn chosen() -> Vec<Signature> {
    let value = Shape::Value;
    let of = |kinds: &[Kind]| Shape::Struct(kinds.iter().map(|&k| Shape::Value(k)).collect());
    let filled = |kind: Kind, n: usize| vec![Shape::Value(kind); n];
    let plain = |params: Vec<Shape>, result: Option<Shape>| Signature {
        params,
        result,
        variadic: None,
        captures: false,
    };
    let mut all = Vec::new();
    for shape in [
        of(&[INT, INT]),
        of(&[LONG, LONG]),
        of(&[DOUBLE, LONG]),
        of(&[FLOAT, FLOAT, FLOAT]),
        of(&[DOUBLE; 4]),
        of(&[BYTE, BYTE, BYTE]),
        of(&[LONG, LONG, LONG]),
        of(&[FLOAT, INT, FLOAT]),
        Shape::Struct(vec![
            Shape::Union(vec![of(&[DOUBLE, DOUBLE]), of(&[LONG, INT])]),
            Shape::Array(Box::new(of(&[FLOAT, INT])), 3),
        ]),
        Shape::Union(vec![
            Shape::Union(vec![of(&[FLOAT, FLOAT]), of(&[LONG])]),
            Shape::Array(Box::new(value(BYTE)), 16),
        ]),
        Shape::Struct(vec![Shape::Array(Box::new(value(BYTE)), 17)]),
        // Empty tails.
        Shape::Struct(vec![value(DOUBLE), Shape::Array(Box::new(value(INT)), 0)]),
        Shape::Struct(vec![
            value(FLOAT),
            value(FLOAT),
            Shape::Array(Box::new(value(INT)), 0),
        ]),
    ] {
        for before in [0, 5, 6, 7, 8, 9] {
            let mut params = filled(LONG, before);
            params.extend(filled(DOUBLE, before));
            params.extend([shape.clone(), value(BYTE), shape.clone(), value(FLOAT)]);
            params.extend([value(SHORT), value(LONG), value(DOUBLE)]);
            all.push(plain(params, Some(shape.clone())));
        }
        for (fixed, captures) in [(1, false), (7, true), (9, false)] {
            let mut params = filled(LONG, fixed);
            params.extend([value(INT), value(DOUBLE), shape.clone(), value(LONG)]);
            params.extend(filled(DOUBLE, 9));
            params.extend([shape.clone(), value(INT)]);
            all.push(Signature {
                params,
                result: Some(shape.clone()),
                variadic: Some(fixed),
                captures,
            });
        }
    }
    all
}

fn random_signature(random: &mut Random) -> Signature {
    let count = random.below(16);
    let shape = |random: &mut Random| {
        if random.below(10) < 6 {
            aggregate(random, 0, false)
        } else {
            value(random, &KINDS)
        }
    };
    let mut params: Vec<Shape> = Vec::new();
    for _ in 0..count {
        let next = shape(random);
        // A JVM refuses an empty argument, and a call of more than 254 slots.
        if next.size() > 0 && params.iter().map(slots).sum::<usize>() + slots(&next) <= 240 {
            params.push(next);
        }
    }
    let result = (!random.one_in(8))
        .then(|| shape(random))
        .filter(|result| result.size() > 0);
    // The named parameter before the variable ones has to be one C does not promote.
    let mut variadic = None;
    if random.one_in(4) && !params.is_empty() {
        let first = 1 + random.below(params.len());
        let named = match &params[first - 1] {
            Shape::Value(kind) => PROMOTED.contains(kind),
            _ => true,
        };
        if named {
            for param in &mut params[first..] {
                if let Shape::Value(kind) = param
                    && !PROMOTED.contains(kind)
                {
                    *param = value(random, &PROMOTED);
                }
            }
            variadic = Some(first);
        }
    }
    Signature {
        params,
        result,
        variadic,
        captures: random.one_in(5),
    }
}

/// The leaves of an aggregate as `(offset, size)` pairs, and the offsets that hold a `_Bool`.
fn places(shape: &Shape) -> (Vec<(usize, usize)>, Vec<usize>) {
    let mut leaves = Vec::new();
    shape.leaves(0, &mut leaves);
    let bools = leaves
        .iter()
        .filter(|&&(_, kind)| kind == BOOL)
        .map(|&(at, _)| at)
        .collect();
    let places = leaves.iter().map(|&(at, kind)| (at, kind.size)).collect();
    (places, bools)
}

fn longs(numbers: impl Iterator<Item = usize>) -> String {
    let all: Vec<String> = numbers.map(|n| n.to_string()).collect();
    format!("new long[] {{{}}}", all.join(", "))
}

const C_HEAD: &str = "#include <errno.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>
static uint64_t last;
uint64_t last_received(void) { return last; }
void *as_pointer(uint64_t value) { return (void *) (uintptr_t) value; }
static uint64_t mix(uint64_t h, uint64_t v) { return (h ^ v) * 0x100000001b3u; }
static uint64_t bytes(uint64_t h, const void *p, size_t at, size_t n) {
    for (size_t i = 0; i < n; i++) h = mix(h, ((const unsigned char *) p)[at + i]);
    return h;
}
static void fill(void *p, size_t n, uint64_t s) {
    s |= 1;
    for (size_t i = 0; i < n; i++) {
        s ^= s << 13; s ^= s >> 7; s ^= s << 17;
        ((unsigned char *) p)[i] = (unsigned char) s;
    }
}
";

const JAVA_HEAD: &str = "import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import static java.lang.foreign.MemoryLayout.*;
import static java.lang.foreign.ValueLayout.*;

public class ForeignShapes {
    static final Linker LINKER = Linker.nativeLinker();
    static final SymbolLookup LIB = SymbolLookup.libraryLookup(
            Path.of(System.getenv(\"FOREIGN_LIB\")), Arena.global());
    static final MethodHandle LAST = LINKER.downcallHandle(
            LIB.findOrThrow(\"last_received\"), FunctionDescriptor.of(JAVA_LONG));
    static final MethodHandle AS_POINTER = LINKER.downcallHandle(
            LIB.findOrThrow(\"as_pointer\"), FunctionDescriptor.of(ADDRESS, JAVA_LONG));
    static long state = 0x5eed;

    static MemorySegment at(long value) throws Throwable {
        return (MemorySegment) AS_POINTER.invokeExact(value);
    }

    static long next() {
        state ^= state << 13;
        state ^= state >>> 7;
        state ^= state << 17;
        return state;
    }

    static MemorySegment filled(Arena arena, MemoryLayout layout, long[] bools) {
        MemorySegment segment = arena.allocate(layout);
        for (long i = 0; i < segment.byteSize(); i++) {
            segment.set(JAVA_BYTE, i, (byte) next());
        }
        for (long at : bools) {
            segment.set(JAVA_BYTE, at, (byte) (segment.get(JAVA_BYTE, at) & 1));
        }
        return segment;
    }

    static String hash(MemorySegment segment, long[] places) {
        long h = 0xcbf29ce484222325L;
        for (int p = 0; p < places.length; p += 2) {
            for (long i = 0; i < places[p + 1]; i++) {
                h = (h ^ (segment.get(JAVA_BYTE, places[p] + i) & 0xff)) * 0x100000001b3L;
            }
        }
        return Long.toHexString(h);
    }

    // What C should compute: the hash of every argument in turn, as its function does.
    static final long EMPTY = 0xcbf29ce484222325L;
    static long expected;
    static int wrong;

    static void mix(long value) {
        expected = (expected ^ value) * 0x100000001b3L;
    }

    static void mixBytes(long value, int count) {
        for (int i = 0; i < count; i++) {
            mix(value >>> 8 * i & 0xff);
        }
    }

    static boolean given(boolean value) { mix(value ? 1 : 0); return value; }
    static byte given(byte value) { mix(value); return value; }
    static char given(char value) { mix(value); return value; }
    static short given(short value) { mix(value); return value; }
    static int given(int value) { mix(value); return value; }
    static long given(long value) { mix(value); return value; }
    static float given(float value) { mixBytes(Float.floatToRawIntBits(value), 4); return value; }
    static double given(double value) { mixBytes(Double.doubleToRawLongBits(value), 8); return value; }
    static MemorySegment given(MemorySegment value) { mix(value.address()); return value; }

    static MemorySegment given(MemorySegment value, long[] places) {
        for (int p = 0; p < places.length; p += 2) {
            for (long i = 0; i < places[p + 1]; i++) {
                mix(value.get(JAVA_BYTE, places[p] + i) & 0xff);
            }
        }
        return value;
    }

    /** Whether {@code result} holds what the function filled it with. */
    static boolean filledBy(MemorySegment result, long[] places, long[] bools) {
        byte[] made = new byte[(int) result.byteSize()];
        long s = expected | 1;
        for (int i = 0; i < made.length; i++) {
            s ^= s << 13;
            s ^= s >>> 7;
            s ^= s << 17;
            made[i] = (byte) s;
        }
        for (long at : bools) {
            made[(int) at] &= 1;
        }
        for (int p = 0; p < places.length; p += 2) {
            for (long i = 0; i < places[p + 1]; i++) {
                if (result.get(JAVA_BYTE, places[p] + i) != made[(int) (places[p] + i)]) {
                    return false;
                }
            }
        }
        return true;
    }

    static String verdict(boolean result) throws Throwable {
        if (result && (long) LAST.invokeExact() == expected) {
            return \" right\";
        }
        wrong++;
        return \" WRONG\";
    }
";

/// Writes the C function `s{number}` and the Java method that calls it.
fn write(
    number: usize,
    signature: &Signature,
    random: &mut Random,
    c: &mut String,
    methods: &mut String,
) {
    let Signature {
        params,
        result,
        variadic,
        captures,
    } = signature;
    for (i, param) in params.iter().enumerate() {
        let _ = writeln!(c, "typedef {};", param.c(&format!("P{number}_{i}")));
    }
    let result_c = match result {
        None => "void".to_owned(),
        Some(shape) => {
            let _ = writeln!(c, "typedef {};", shape.c(&format!("R{number}")));
            format!("R{number}")
        }
    };
    let named = variadic.unwrap_or(params.len());
    let mut declared: Vec<String> = (0..named).map(|i| format!("P{number}_{i} a{i}")).collect();
    if variadic.is_some() {
        declared.push("...".to_owned());
    } else if declared.is_empty() {
        declared.push("void".to_owned());
    }
    let _ = writeln!(c, "{result_c} s{number}({}) {{", declared.join(", "));
    if variadic.is_some() {
        let _ = writeln!(c, "    va_list ap;\n    va_start(ap, a{});", named - 1);
        for i in named..params.len() {
            let _ = writeln!(c, "    P{number}_{i} a{i} = va_arg(ap, P{number}_{i});");
        }
        c.push_str("    va_end(ap);\n");
    }
    c.push_str("    uint64_t h = 0xcbf29ce484222325u;\n");
    let mut passed = Vec::new();
    let mut layouts = Vec::new();
    for (i, param) in params.iter().enumerate() {
        layouts.push(param.java());
        if let Shape::Value(kind) = param {
            let folded = match kind.java {
                "float" | "double" => format!("bytes(h, &a{i}, 0, {})", kind.size),
                "MemorySegment" => format!("mix(h, (uint64_t) (uintptr_t) a{i})"),
                _ => format!("mix(h, (uint64_t) (int64_t) a{i})"),
            };
            let _ = writeln!(c, "    h = {folded};");
            let bits = random.next();
            let value = match kind.java {
                "boolean" => (bits & 1 == 1).to_string(),
                "byte" => format!("(byte) {}", bits as i8),
                "char" => format!("(char) {}", bits as u16),
                "short" => format!("(short) {}", bits as i16),
                "int" => (bits as i32).to_string(),
                "long" => format!("{}L", bits as i64),
                "float" => format!("{:?}f", f64::from(bits as i32 >> 8) / 64.0),
                "double" => format!("{:?}", (bits as i64 >> 22) as f64 / 1024.0),
                _ => format!("at({}L)", bits >> 20),
            };
            passed.push(format!("given({value})"));
        } else {
            let (places, bools) = places(param);
            for (at, size) in &places {
                let _ = writeln!(c, "    h = bytes(h, &a{i}, {at}, {size});");
            }
            passed.push(format!(
                "given(filled(arena, {}, {}), {})",
                param.java(),
                longs(bools.into_iter()),
                longs(places.into_iter().flat_map(|(at, size)| [at, size]))
            ));
        }
    }
    c.push_str("    last = h;\n");
    if *captures {
        c.push_str("    errno = (int) (h >> 49);\n");
    }
    let (result_layout, printed, cast, right) = match result {
        None => (None, "\"\"".to_owned(), None, "true".to_owned()),
        Some(Shape::Value(kind)) => {
            let value = match kind.java {
                "boolean" => "(h >> 40) & 1",
                "long" => "(int64_t) h",
                "float" => "(float) (h >> 44) / 16.0f",
                "double" => "(double) (h >> 14) / 8.0",
                "MemorySegment" => "(void *) (uintptr_t) (h >> 32)",
                _ => "(h >> 32)",
            };
            let _ = writeln!(c, "    return {value};");
            let printed = if kind.java == "MemorySegment" {
                "r.address()"
            } else {
                "r"
            };
            let right = match kind.java {
                "boolean" => "r == ((expected >>> 40 & 1) == 1)".to_owned(),
                "long" => "r == expected".to_owned(),
                "float" => "r == (float) (expected >>> 44) / 16.0f".to_owned(),
                "double" => "r == (double) (expected >>> 14) / 8.0".to_owned(),
                "MemorySegment" => "r.address() == expected >>> 32".to_owned(),
                java => format!("r == ({java}) (expected >>> 32)"),
            };
            (
                Some(kind.layout.to_owned()),
                printed.to_owned(),
                Some(kind.java),
                right,
            )
        }
        Some(shape) => {
            let (places, bools) = places(shape);
            let _ = writeln!(c, "    R{number} r;\n    fill(&r, sizeof r, h);");
            for at in &bools {
                let _ = writeln!(c, "    ((unsigned char *) &r)[{at}] &= 1;");
            }
            c.push_str("    return r;\n");
            let places = longs(places.into_iter().flat_map(|(at, size)| [at, size]));
            let printed = format!("hash(r, {places})");
            let right = format!("filledBy(r, {places}, {})", longs(bools.into_iter()));
            passed.insert(0, "(SegmentAllocator) arena".to_owned());
            (Some(shape.java()), printed, Some("MemorySegment"), right)
        }
    };
    c.push_str("}\n");

    let descriptor = match result_layout {
        None => format!("FunctionDescriptor.ofVoid({})", layouts.join(", ")),
        Some(result) => {
            layouts.insert(0, result);
            format!("FunctionDescriptor.of({})", layouts.join(", "))
        }
    };
    let mut options = Vec::new();
    if let Some(first) = variadic {
        options.push(format!("Linker.Option.firstVariadicArg({first})"));
    }
    if *captures {
        options.push("Linker.Option.captureCallState(\"errno\")".to_owned());
        // It follows the allocator.
        let at = usize::from(matches!(
            result,
            Some(Shape::Struct(_) | Shape::Union(_) | Shape::Array(..))
        ));
        passed.insert(at, "errno".to_owned());
    }
    if random.one_in(6) {
        options.push("Linker.Option.critical(false)".to_owned());
    }
    let options: String = options.iter().map(|o| format!(", {o}")).collect();
    // Every other function is passed to the call instead of bound into the handle.
    let handle = if number.is_multiple_of(2) {
        format!("LINKER.downcallHandle(LIB.findOrThrow(\"s{number}\"), {descriptor}{options})")
    } else {
        passed.insert(0, format!("LIB.findOrThrow(\"s{number}\")"));
        format!("LINKER.downcallHandle({descriptor}{options})")
    };
    let call = format!("f.invokeExact({})", passed.join(",\n                "));
    let call = match cast {
        None => call,
        Some(java) => format!("{java} r = ({java}) {call}"),
    };
    let (state, captured, right) = if *captures {
        (
            "        MemorySegment errno = arena.allocate(Linker.Option.captureStateLayout());\n",
            " + \" \" + errno.get(JAVA_INT, 0)",
            format!("{right} && errno.get(JAVA_INT, 0) == (int) (expected >>> 49)"),
        )
    } else {
        ("", "", right)
    };
    let _ = write!(
        methods,
        "    static void s{number}() throws Throwable {{\n    \
         try (Arena arena = Arena.ofConfined()) {{\n{state}        \
         MethodHandle f = {handle};\n        expected = EMPTY;\n        {call};\n        \
         System.out.println(\"s{number} \" + {printed}{captured} + \" \" + (long) LAST.invokeExact()\n                + verdict({right}));\n    \
         }}\n    }}\n"
    );
}

/// A C file and a Java program, `ForeignShapes`, that calls each of its functions. The program
/// knows what the C compiler's code must have received and returned, and says so. With
/// `named_cases` it has the chosen signatures before `random_signatures` random ones.
pub(super) fn program(
    seed: u64,
    named_cases: bool,
    random_signatures: usize,
) -> (String, String, usize) {
    // A state of 0 would stay 0.
    let mut random = Random(seed.wrapping_mul(0x9e37_79b9_7f4a_7c15) | 1);
    let mut signatures = if named_cases { chosen() } else { Vec::new() };
    signatures.extend((0..random_signatures).map(|_| random_signature(&mut random)));
    let mut c = C_HEAD.to_owned();
    let mut methods = String::new();
    let mut calls = String::new();
    for (number, signature) in signatures.iter().enumerate() {
        write(number, signature, &mut random, &mut c, &mut methods);
        let _ = writeln!(calls, "        s{number}();");
    }
    let java = format!(
        "{JAVA_HEAD}\n{methods}    \
         public static void main(String[] args) throws Throwable {{\n{calls}        \
         if (wrong > 0) throw new AssertionError(wrong + \" calls went wrong\");\n    }}\n}}\n"
    );
    (c, java, signatures.len())
}

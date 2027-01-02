//! The frame table's encoding, written by the compiler and read by the runtime on first use.
//!
//! The table is one byte stream of unsigned LEB128 numbers and raw string bytes, in this order:
//!
//! - the string count, then each string as its byte length and its UTF-8 bytes
//! - the method count, then each method as its class, name and file + 1 (0 for none), which
//!   index the strings, and its flags
//! - the frame count, then each frame as the signed change in method index (from 0 for the
//!   first), line + 1 (0 for none) and distance back to its caller (0 for none)
//! - the message count, then each distinct null message as what the instruction was doing (a
//!   `NULL_*`), the string it names, a `SOURCE_*` and, unless that is `SOURCE_NONE`, the string
//!   naming where the null came from
//! - the report count, then for each frame that reports a null reference, in frame order, its
//!   distance from the previous one (from 0 for the first) and its message
//! - the function count, then each function's site count and its sites, each as the distance
//!   of its return offset from the previous site's (from 0 for the first) and the signed
//!   change in frame index (from 0 at the start of each function)
//!
//! Function addresses are relocations, so they live outside the stream: one pointer per
//! function, in stream order.

/// Method flag: the class belongs to the standard library.
pub const METHOD_LIBRARY: u32 = 1;
/// Method flag: the method's frames never appear in a trace.
pub const METHOD_HIDDEN: u32 = 2;
/// Method flag: the class is a `System.Logger`, so a log record's source is never its frame.
pub const METHOD_LOGGER: u32 = 4;

/// `Cannot invoke "<name>"`.
pub const NULL_INVOKE: u32 = 0;
/// `Cannot read field "<name>"`.
pub const NULL_READ_FIELD: u32 = 1;
/// `Cannot assign field "<name>"`.
pub const NULL_ASSIGN_FIELD: u32 = 2;
/// The name is the whole text of the action.
pub const NULL_FIXED: u32 = 3;

/// The message does not say where the null came from.
pub const SOURCE_NONE: u32 = 0;
/// `because "<source>" is null`.
pub const SOURCE_EXPRESSION: u32 = 1;
/// `because the return value of "<source>" is null`.
pub const SOURCE_RESULT: u32 = 2;

/// The frame table a compiled program registers. Field layout is part of the ABI contract with
/// `brolgac/src/codegen/frame_table.rs`.
#[repr(C)]
pub struct FrameTable {
    pub stream: *const u8,
    pub stream_len: usize,
    pub funcs: *const *const u8,
    pub funcs_len: usize,
}

pub fn write(out: &mut Vec<u8>, mut value: u32) {
    loop {
        let byte = (value & 0x7f) as u8;
        value >>= 7;
        if value == 0 {
            out.push(byte);
            return;
        }
        out.push(byte | 0x80);
    }
}

/// Zigzag maps small changes in either direction to small unsigned numbers.
/// Arithmetic wraps so every pair of u32 indices is representable.
pub fn write_delta(out: &mut Vec<u8>, previous: u32, value: u32) {
    let change = value.wrapping_sub(previous);
    write(
        out,
        (change << 1) ^ (change.cast_signed() >> 31).cast_unsigned(),
    );
}

/// Callers precede the frames inlined into them. Zero means no caller.
pub fn write_caller(out: &mut Vec<u8>, index: u32, caller: Option<u32>) {
    write(
        out,
        caller.map_or(0, |c| {
            assert!(c < index, "a caller precedes its callee");
            index - c
        }),
    );
}

pub fn write_optional(out: &mut Vec<u8>, value: Option<u32>) {
    write(out, value.map_or(0, |v| v + 1));
}

pub struct Reader<'a> {
    bytes: &'a [u8],
    at: usize,
}

impl<'a> Reader<'a> {
    pub fn new(bytes: &'a [u8]) -> Self {
        Self { bytes, at: 0 }
    }

    pub fn number(&mut self) -> u32 {
        let mut value = 0u32;
        let mut shift = 0;
        loop {
            let byte = self.bytes[self.at];
            self.at += 1;
            debug_assert!(shift < 28 || byte <= 15, "an encoded number fits in u32");
            value |= u32::from(byte & 0x7f) << shift;
            if byte & 0x80 == 0 {
                return value;
            }
            shift += 7;
        }
    }

    pub fn delta(&mut self, previous: u32) -> u32 {
        let encoded = self.number();
        previous.wrapping_add((encoded >> 1) ^ (encoded & 1).wrapping_neg())
    }

    pub fn caller(&mut self, index: u32) -> Option<u32> {
        let distance = self.number();
        debug_assert!(distance <= index, "a caller precedes its callee");
        (distance != 0).then(|| index - distance)
    }

    pub fn optional(&mut self) -> Option<u32> {
        self.number().checked_sub(1)
    }

    pub fn bytes(&mut self, len: usize) -> &'a [u8] {
        let bytes = &self.bytes[self.at..self.at + len];
        self.at += len;
        bytes
    }

    pub fn is_at_end(&self) -> bool {
        self.at == self.bytes.len()
    }
}

/// The dispatch failure table holds byte lengths for the payload and its text pool,
/// then length-prefixed strings and triples of offsets (class, method, descriptor).
#[derive(Default)]
pub struct RemovedNames {
    text: Vec<u8>,
    entries: Vec<u8>,
}

impl RemovedNames {
    pub fn text(&mut self, part: &str) -> u32 {
        let offset = Self::len_u32(&self.text);
        write(&mut self.text, Self::len_u32(part.as_bytes()));
        self.text.extend_from_slice(part.as_bytes());
        offset
    }

    pub fn entry(&mut self, parts: [u32; 3]) -> u32 {
        let offset = Self::len_u32(&self.entries);
        for part in parts {
            write(&mut self.entries, part);
        }
        offset
    }

    fn len_u32(bytes: &[u8]) -> u32 {
        u32::try_from(bytes.len()).expect("the removed names fit in 4 GiB")
    }

    pub fn finish(self) -> Vec<u8> {
        let len = size_of::<u32>() + self.text.len() + self.entries.len();
        let mut table = Vec::with_capacity(size_of::<u32>() + len);
        table.extend(
            u32::try_from(len)
                .expect("the removed names fit in 4 GiB")
                .to_le_bytes(),
        );
        table.extend(Self::len_u32(&self.text).to_le_bytes());
        table.extend(self.text);
        table.extend(self.entries);
        table
    }

    /// Read entries starting at a stub's byte offset, or zero to read them all.
    pub fn read(data: &[u8], offset: u32) -> impl Iterator<Item = [&str; 3]> {
        let (len, payload) = data
            .split_first_chunk::<4>()
            .expect("the name pool has a length");
        let (text, entries) = payload.split_at(u32::from_le_bytes(*len) as usize);
        let mut parts = Reader::new(&entries[offset as usize..]);
        std::iter::from_fn(move || {
            if parts.is_at_end() {
                return None;
            }
            Some(std::array::from_fn(|_| {
                let mut part = Reader::new(&text[parts.number() as usize..]);
                let len = part.number() as usize;
                std::str::from_utf8(part.bytes(len)).expect("removed name text is UTF-8")
            }))
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn index_deltas_round_trip_in_both_directions() {
        let values = [0, 1, 63, 64, 127, 128, 1 << 31, u32::MAX];
        for a in values {
            for b in values {
                let mut bytes = Vec::new();
                write_delta(&mut bytes, a, b);
                let mut r = Reader::new(&bytes);
                assert_eq!(r.delta(a), b);
                assert!(r.is_at_end());
            }
        }
    }

    #[test]
    fn removed_name_parts_use_full_width_indices() {
        let mut table = RemovedNames::default();
        assert_eq!(table.entry([0, u32::MAX, 128]), 0);
        let mut r = Reader::new(&table.entries);
        assert_eq!([r.number(), r.number(), r.number()], [0, u32::MAX, 128]);
        assert!(r.is_at_end());
    }

    #[test]
    #[should_panic]
    fn removed_name_cannot_point_past_the_text_pool() {
        let _ = RemovedNames::read(&[0, 0, 0, 0, 1, 0, 0], 0).next();
    }

    #[test]
    fn caller_distances_distinguish_frame_zero_from_no_caller() {
        let mut out = Vec::new();
        write_caller(&mut out, 0, None);
        write_caller(&mut out, 1, Some(0));
        write_caller(&mut out, u32::MAX, Some(0));
        let mut r = Reader::new(&out);
        assert_eq!(r.caller(0), None);
        assert_eq!(r.caller(1), Some(0));
        assert_eq!(r.caller(u32::MAX), Some(0));
        assert!(r.is_at_end());
    }

    #[test]
    fn numbers_round_trip() {
        let values = [0, 1, 127, 128, 300, 65_535, u32::MAX - 1];
        let mut out = Vec::new();
        for &v in &values {
            write(&mut out, v);
            write_optional(&mut out, Some(v));
        }
        write_optional(&mut out, None);
        let mut r = Reader::new(&out);
        for &v in &values {
            assert_eq!(r.number(), v);
            assert_eq!(r.optional(), Some(v));
        }
        assert_eq!(r.optional(), None);
        assert!(r.is_at_end());
    }
}

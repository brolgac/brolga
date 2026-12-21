//! The declared names of a class, which its binary name cannot give because `$` may be part of
//! a declared name.
//!
//! A program that reports simple or canonical names has the bytes of [`encode`] after the
//! binary name in each class's name data, and `CLASS_FLAG_DECLARED_NAMES` set in its record. A
//! program that does not has neither.

use crate::gc::{CLASS_FLAG_DECLARED_NAMES, ClassMeta};

/// The canonical-name length that stands for a class with no canonical name.
const NO_CANONICAL: u32 = u32::MAX;

/// The names a class declares.
pub struct DeclaredNames {
    pub simple: &'static str,
    pub canonical: Option<&'static str>,
}

/// The bytes that follow a class's binary name in its name data: the byte length of the simple
/// name and of the canonical name (`u32::MAX` for none), both little-endian, then the two names.
pub fn encode(simple: &str, canonical: Option<&str>) -> Vec<u8> {
    let length =
        |text: &str| u32::try_from(text.len()).expect("a class name is shorter than 4 GiB");
    let mut bytes = Vec::new();
    bytes.extend_from_slice(&length(simple).to_le_bytes());
    bytes.extend_from_slice(&canonical.map_or(NO_CANONICAL, length).to_le_bytes());
    bytes.extend_from_slice(simple.as_bytes());
    bytes.extend_from_slice(canonical.unwrap_or_default().as_bytes());
    bytes
}

/// The names the record `meta` declares, or `None` for a record that carries none.
///
/// # Safety
/// `meta` must point to a valid static `ClassMeta`. When `CLASS_FLAG_DECLARED_NAMES` is set,
/// its name data must hold [`encode`]'s bytes after its binary name.
pub unsafe fn declared(meta: *const ClassMeta) -> Option<DeclaredNames> {
    // SAFETY: Caller guarantees a valid record.
    let (flags, name_ptr, name_len) =
        unsafe { ((*meta).flags, (*meta).name_ptr, (*meta).name_len) };
    if flags & CLASS_FLAG_DECLARED_NAMES == 0 {
        return None;
    }
    // SAFETY: Caller guarantees the record's name data holds the encoded names after the name.
    let tail = unsafe { name_ptr.add(name_len) };
    let word = |at: usize| {
        // SAFETY: The two lengths come first, as four bytes each.
        u32::from_le_bytes(unsafe { std::ptr::read_unaligned(tail.add(at) as *const [u8; 4]) })
    };
    let simple_len = word(0) as usize;
    let canonical_len = word(4);
    let text = |at: usize, len: usize| {
        // SAFETY: The two names follow the lengths, as `encode` lays them out.
        let bytes = unsafe { std::slice::from_raw_parts(tail.add(at), len) };
        std::str::from_utf8(bytes).expect("class names are UTF-8")
    };
    Some(DeclaredNames {
        simple: text(8, simple_len),
        canonical: (canonical_len != NO_CANONICAL)
            .then(|| text(8 + simple_len, canonical_len as usize)),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn declared_in(name: &str, simple: &str, canonical: Option<&str>) -> (String, Option<String>) {
        let mut data = name.as_bytes().to_vec();
        data.extend(encode(simple, canonical));
        let meta = ClassMeta {
            name_ptr: data.as_ptr(),
            name_len: name.len(),
            flags: CLASS_FLAG_DECLARED_NAMES,
            ..crate::gc::TEST_STRING_META
        };
        // SAFETY: The record is valid and its name data holds the encoded names.
        let names = unsafe { declared(&meta) }.expect("the record carries names");
        (names.simple.to_owned(), names.canonical.map(str::to_owned))
    }

    #[test]
    fn encoded_names_read_back() {
        assert_eq!(
            declared_in("p/A$B$C", "C", Some("p.A.B.C")),
            ("C".to_owned(), Some("p.A.B.C".to_owned()))
        );
        assert_eq!(declared_in("p/A$1", "", None), (String::new(), None));
        assert_eq!(
            declared_in("A$b$$", "$", Some("A.b.$")),
            ("$".to_owned(), Some("A.b.$".to_owned()))
        );
    }

    #[test]
    fn a_record_without_the_flag_carries_no_names() {
        let meta = ClassMeta {
            flags: 0,
            ..crate::gc::TEST_STRING_META
        };
        // SAFETY: The record is valid.
        assert!(unsafe { declared(&meta) }.is_none());
    }
}

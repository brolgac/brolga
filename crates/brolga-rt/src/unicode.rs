//! Unicode character properties for `java.lang.Character` and `String` case mapping, read from
//! the tables `scripts/unicode_tables.py` generates from the Unicode Character Database.

use crate::gc::{JrtObjectHeader, string_utf16_slice};
use crate::unicode_tables::{
    BLOCK_NAMES, BLOCK_RANGES, COMBINING_KIND, COMBINING_STARTS, RECORDS, SCRIPT_NAMES,
    SCRIPT_OF_RUN, SCRIPT_STARTS, SHIFT, SPECIAL_LOWER, SPECIAL_UPPER, STAGE1, STAGE2,
};

/// The properties of one code point.
pub struct CharRecord {
    /// `Character.getType` value.
    pub category: u8,
    /// `Character.getDirectionality` value.
    pub bidi: i8,
    /// `flag` bits.
    pub flags: u16,
    /// Simple lowercase mapping, as an offset from the code point.
    pub lower: i32,
    /// Simple uppercase mapping, as an offset from the code point.
    pub upper: i32,
    /// Simple titlecase mapping, as an offset from the code point.
    pub title: i32,
    /// `Character.getNumericValue` value.
    pub numeric: i32,
}

/// A full case mapping to more than one code point, or to a different one than the simple
/// mapping gives.
pub struct SpecialCasing {
    pub code_point: u32,
    pub len: u8,
    pub mapping: [u32; 3],
}

/// Bits of `CharRecord::flags`, in the order `scripts/unicode_tables.py` assigns them.
pub mod flag {
    pub const MIRRORED: u16 = 1 << 0;
    pub const UPPERCASE: u16 = 1 << 1;
    pub const LOWERCASE: u16 = 1 << 2;
    pub const ALPHABETIC: u16 = 1 << 3;
    pub const IDEOGRAPHIC: u16 = 1 << 4;
    pub const OTHER_ID_START: u16 = 1 << 5;
    pub const OTHER_ID_CONTINUE: u16 = 1 << 6;
    pub const EMOJI: u16 = 1 << 7;
    pub const EMOJI_PRESENTATION: u16 = 1 << 8;
    pub const EMOJI_MODIFIER: u16 = 1 << 9;
    pub const EMOJI_MODIFIER_BASE: u16 = 1 << 10;
    pub const EMOJI_COMPONENT: u16 = 1 << 11;
    pub const EXTENDED_PICTOGRAPHIC: u16 = 1 << 12;
    pub const CASED: u16 = 1 << 13;
    pub const CASE_IGNORABLE: u16 = 1 << 14;
    pub const CANONICAL_DECOMPOSITION: u16 = 1 << 15;
}

/// The record of an unassigned code point, which also answers for values outside the
/// code point range.
static UNASSIGNED: CharRecord = CharRecord {
    category: 0,
    bidi: -1,
    flags: 0,
    lower: 0,
    upper: 0,
    title: 0,
    numeric: -1,
};

const MAX_CODE_POINT: i32 = 0x10FFFF;

pub fn record(code_point: i32) -> &'static CharRecord {
    if !(0..=MAX_CODE_POINT).contains(&code_point) {
        return &UNASSIGNED;
    }
    let cp = code_point as usize;
    let block = STAGE1[cp >> SHIFT] as usize;
    &RECORDS[STAGE2[(block << SHIFT) | (cp & ((1 << SHIFT) - 1))] as usize]
}

pub fn has_flag(code_point: i32, bit: u16) -> bool {
    record(code_point).flags & bit != 0
}

pub fn to_lower(code_point: i32) -> i32 {
    code_point + record(code_point).lower
}

pub fn to_upper(code_point: i32) -> i32 {
    code_point + record(code_point).upper
}

pub fn to_title(code_point: i32) -> i32 {
    code_point + record(code_point).title
}

/// The case fold `equalsIgnoreCase` and `compareToIgnoreCase` compare:
/// `toLowerCase(toUpperCase(cp))`.
pub fn fold_case(code_point: i32) -> i32 {
    to_lower(to_upper(code_point))
}

fn special(table: &'static [SpecialCasing], code_point: i32) -> Option<&'static [u32]> {
    table
        .binary_search_by_key(&(code_point as u32), |s| s.code_point)
        .ok()
        .map(|i| &table[i].mapping[..usize::from(table[i].len)])
}

/// The full lowercase mapping of `code_point` outside any special context.
pub fn special_lower(code_point: i32) -> Option<&'static [u32]> {
    special(&SPECIAL_LOWER, code_point)
}

/// The full uppercase mapping of `code_point`.
pub fn special_upper(code_point: i32) -> Option<&'static [u32]> {
    special(&SPECIAL_UPPER, code_point)
}

/// What the locale-specific case rules need to know about a combining class.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum CombiningKind {
    /// Class 0.
    Starter,
    /// Class 230, a mark above its base.
    Above,
    /// Any other class.
    Other,
}

/// The combining class of `code_point`, reduced to the three kinds the case rules tell apart.
pub fn combining_kind(code_point: i32) -> CombiningKind {
    let run = COMBINING_STARTS.partition_point(|&start| start <= code_point as u32) - 1;
    match COMBINING_KIND[run] {
        0 => CombiningKind::Starter,
        1 => CombiningKind::Above,
        2 => CombiningKind::Other,
        kind => panic!("the generated combining kinds are 0, 1 and 2, found {kind}"),
    }
}

/// `Character.getType(int)`.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_char_type(code_point: i32) -> i32 {
    i32::from(record(code_point).category)
}

/// `Character.getDirectionality(int)`.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_char_directionality(code_point: i32) -> i32 {
    i32::from(record(code_point).bidi)
}

/// `Character.getNumericValue(int)`.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_char_numeric_value(code_point: i32) -> i32 {
    record(code_point).numeric
}

/// `Character.toLowerCase(int)`: the simple lowercase mapping.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_char_to_lower_case(code_point: i32) -> i32 {
    to_lower(code_point)
}

/// `Character.toUpperCase(int)`: the simple uppercase mapping.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_char_to_upper_case(code_point: i32) -> i32 {
    to_upper(code_point)
}

/// `Character.toTitleCase(int)`: the simple titlecase mapping.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_char_to_title_case(code_point: i32) -> i32 {
    to_title(code_point)
}

/// The script of `code_point`, numbered as `SCRIPT_NAMES` numbers them.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_char_script(code_point: i32) -> i32 {
    let run = SCRIPT_STARTS.partition_point(|&start| start <= code_point as u32) - 1;
    i32::from(SCRIPT_OF_RUN[run])
}

/// The Unicode block of `code_point`, numbered as `BLOCK_NAMES` numbers them, or -1 outside
/// every block.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_char_block(code_point: i32) -> i32 {
    let cp = code_point as u32;
    let next = BLOCK_RANGES.partition_point(|&(first, _)| first <= cp);
    match next.checked_sub(1) {
        Some(i) if cp <= BLOCK_RANGES[i].1 => i as i32,
        _ => -1,
    }
}

/// Looks `name` up in a sorted name table, or -1 when it is not there.
///
/// # Safety
/// `name` must point to a valid `JrtStringHeader`.
unsafe fn lookup_name(table: &[(&str, u16)], name: *const JrtObjectHeader) -> i32 {
    // SAFETY: Forwarded caller guarantee.
    let units = unsafe { string_utf16_slice(name) };
    let name = String::from_utf16_lossy(units);
    match table.binary_search_by(|&(entry, _)| entry.cmp(name.as_str())) {
        Ok(i) => i32::from(table[i].1),
        Err(_) => -1,
    }
}

/// The script an uppercased script name or ISO 15924 code names, or -1.
///
/// # Safety
/// `name` must point to a valid `JrtStringHeader`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_unicode_script_named(name: *const JrtObjectHeader) -> i32 {
    // SAFETY: Forwarded caller guarantee.
    unsafe { lookup_name(&SCRIPT_NAMES, name) }
}

/// The block an uppercased block name names, or -1.
///
/// # Safety
/// `name` must point to a valid `JrtStringHeader`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_unicode_block_named(name: *const JrtObjectHeader) -> i32 {
    // SAFETY: Forwarded caller guarantee.
    unsafe { lookup_name(&BLOCK_NAMES, name) }
}

macro_rules! flag_natives {
    ($($(#[$doc:meta])* $name:ident => $bit:ident;)*) => {
        $(
            $(#[$doc])*
            #[unsafe(no_mangle)]
            pub extern "C" fn $name(code_point: i32) -> i32 {
                i32::from(has_flag(code_point, flag::$bit))
            }
        )*
    };
}

flag_natives! {
    /// `Character.isMirrored(int)`: the Bidi_Mirrored property.
    jrt_char_is_mirrored => MIRRORED;
    /// Whether the code point has a canonical decomposition, so NFD changes it.
    jrt_char_decomposes => CANONICAL_DECOMPOSITION;
    /// `Character.isUpperCase(int)`: category Lu or Other_Uppercase.
    jrt_char_is_upper_case => UPPERCASE;
    /// `Character.isLowerCase(int)`: category Ll or Other_Lowercase.
    jrt_char_is_lower_case => LOWERCASE;
    /// `Character.isAlphabetic(int)`: the Alphabetic property.
    jrt_char_is_alphabetic => ALPHABETIC;
    /// `Character.isIdeographic(int)`: the Ideographic property.
    jrt_char_is_ideographic => IDEOGRAPHIC;
    /// The Other_ID_Start property, which Unicode identifiers admit as a start.
    jrt_char_is_other_id_start => OTHER_ID_START;
    /// The Other_ID_Continue property, which Unicode identifiers admit as a part.
    jrt_char_is_other_id_continue => OTHER_ID_CONTINUE;
    /// `Character.isEmoji(int)`.
    jrt_char_is_emoji => EMOJI;
    /// `Character.isEmojiPresentation(int)`.
    jrt_char_is_emoji_presentation => EMOJI_PRESENTATION;
    /// `Character.isEmojiModifier(int)`.
    jrt_char_is_emoji_modifier => EMOJI_MODIFIER;
    /// `Character.isEmojiModifierBase(int)`.
    jrt_char_is_emoji_modifier_base => EMOJI_MODIFIER_BASE;
    /// `Character.isEmojiComponent(int)`.
    jrt_char_is_emoji_component => EMOJI_COMPONENT;
    /// `Character.isExtendedPictographic(int)`.
    jrt_char_is_extended_pictographic => EXTENDED_PICTOGRAPHIC;
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn records_match_known_characters() {
        assert_eq!(record('A' as i32).category, 1);
        assert_eq!(to_lower('A' as i32), 'a' as i32);
        assert_eq!(to_upper(0xDF), 0xDF);
        assert_eq!(special_upper(0xDF), Some(&[0x53, 0x53][..]));
        assert_eq!(record(0xD800).category, 19);
        assert_eq!(record(0x1CC00).category, 28);
        assert_eq!(record(-1).category, 0);
        assert_eq!(record(0x110000).bidi, -1);
        assert_eq!(record('z' as i32).numeric, 35);
        assert_eq!(record(0xBD).numeric, -2);
        assert!(has_flag(0x1F600, flag::EMOJI_PRESENTATION));
    }
}

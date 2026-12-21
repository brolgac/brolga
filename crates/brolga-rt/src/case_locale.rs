//! The locale-specific case mapping rules (Turkish, Azeri and Lithuanian) and the class of the
//! default locale, which the no-argument `toLowerCase` and `toUpperCase` follow.

use std::sync::atomic::{AtomicU8, Ordering};

use crate::{
    code_point_around,
    gc::{JrtObjectHeader, string_utf16_slice},
    locale,
    unicode::{self, CombiningKind},
};

/// The case mapping rules a locale selects.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum CaseLocale {
    Root = 0,
    /// Turkish and Azeri: dotted and dotless i.
    Turkic = 1,
    /// Lithuanian: the dot above stays on a lowercase i that carries another mark.
    Lithuanian = 2,
}

impl CaseLocale {
    /// The rules of the locale with this language code, which may be empty.
    pub(crate) fn of_language<T: Copy + Into<u32>>(language: &[T]) -> Self {
        let mut letters = language.iter().map(|&c| -> u32 { c.into() });
        match (letters.next(), letters.next(), letters.next()) {
            (Some(0x74), Some(0x72), None) | (Some(0x61), Some(0x7A), None) => Self::Turkic,
            (Some(0x6C), Some(0x74), None) => Self::Lithuanian,
            _ => Self::Root,
        }
    }

    fn from_code(code: u8) -> Self {
        match code {
            0 => Self::Root,
            1 => Self::Turkic,
            2 => Self::Lithuanian,
            _ => panic!("a stored case locale is 0, 1 or 2, found {code}"),
        }
    }

    /// Whether the ASCII letter `u` has a locale rule, so the plain ASCII mapping would be wrong.
    pub(crate) fn has_ascii_rule(self, upper: bool, u: u16) -> bool {
        match self {
            Self::Root => false,
            Self::Turkic => u == u16::from(if upper { b'i' } else { b'I' }),
            Self::Lithuanian => !upper && (u == u16::from(b'I') || u == u16::from(b'J')),
        }
    }
}

const NOT_READ: u8 = 3;

/// The rules of the default locale, or `NOT_READ` until the first no-argument mapping or
/// `Locale.setDefault` decides.
static DEFAULT: AtomicU8 = AtomicU8::new(NOT_READ);

pub(crate) fn reset() {
    DEFAULT.store(NOT_READ, Ordering::Relaxed);
}

/// Fixes the default's rules, so a test does not read the environment.
#[cfg(test)]
pub(crate) fn pin(locale: CaseLocale) {
    DEFAULT.store(locale as u8, Ordering::Relaxed);
}

/// The rules of the default locale. Until the program sets one, it is the locale the
/// environment selects, which is also what `Locale.getDefault()` starts with.
#[inline]
pub(crate) fn default() -> CaseLocale {
    match DEFAULT.load(Ordering::Relaxed) {
        0 => CaseLocale::Root,
        NOT_READ => read_default_from_environment(),
        code => CaseLocale::from_code(code),
    }
}

#[cold]
#[inline(never)]
fn read_default_from_environment() -> CaseLocale {
    let read = CaseLocale::of_language(&locale::environment_default_language());
    match DEFAULT.compare_exchange(NOT_READ, read as u8, Ordering::Relaxed, Ordering::Relaxed) {
        Ok(_) => read,
        Err(set_meanwhile) => CaseLocale::from_code(set_meanwhile),
    }
}

/// Records the language of the default locale the program set.
///
/// # Safety
/// `language` must point to a valid `String`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn jrt_set_default_case_language(language: *const JrtObjectHeader) {
    // SAFETY: The caller guarantees `language` is a valid `String`.
    let units = unsafe { string_utf16_slice(language) };
    DEFAULT.store(CaseLocale::of_language(units) as u8, Ordering::Relaxed);
}

/// Letters whose dot a following U+0307 repeats, so uppercasing drops the mark (Lithuanian).
fn is_soft_dotted(cp: i32) -> bool {
    matches!(
        cp,
        0x69 | 0x6A | 0x12F | 0x268 | 0x456 | 0x458 | 0x1E2D | 0x1ECB
    )
}

/// Whether the text from `from` on reaches a code point `wanted` accepts through marks that
/// are neither starters nor above their base.
fn reaches_through_marks(units: &[u16], mut from: usize, wanted: impl Fn(i32) -> bool) -> bool {
    while from < units.len() {
        let (cp, pair) = code_point_around(units, from);
        if wanted(cp) {
            return true;
        }
        if unicode::combining_kind(cp) != CombiningKind::Other {
            return false;
        }
        from += if pair { 2 } else { 1 };
    }
    false
}

/// Whether the first starter or above-mark before `before`, looking back through marks that are
/// neither, is a code point `wanted` accepts.
fn follows_through_marks(units: &[u16], mut before: usize, wanted: impl Fn(i32) -> bool) -> bool {
    while before > 0 {
        before -= 1;
        let (cp, _) = code_point_around(units, before);
        if cp >= 0x10000 {
            before -= 1;
        }
        if unicode::combining_kind(cp) != CombiningKind::Other {
            return wanted(cp);
        }
    }
    false
}

/// Whether a mark above the base follows `from`, as the Lithuanian rule for a capital with a dot
/// requires.
fn more_above(units: &[u16], from: usize) -> bool {
    reaches_through_marks(units, from, |cp| {
        unicode::combining_kind(cp) == CombiningKind::Above
    })
}

/// The mapping `locale` gives the code point `cp` at `units[k..k + width]`, an empty one when the
/// code point is dropped, or `None` when the root mapping applies. Only called for a locale that
/// is not the root.
#[inline(never)]
pub(crate) fn rule(
    locale: CaseLocale,
    units: &[u16],
    k: usize,
    cp: i32,
    width: usize,
    upper: bool,
) -> Option<&'static [u32]> {
    let after = k + width;
    match (locale, upper, cp) {
        (CaseLocale::Turkic, true, 0x69) => Some(&[0x130]),
        (CaseLocale::Turkic, false, 0x49) => {
            if reaches_through_marks(units, after, |next| next == 0x307) {
                Some(&[0x69])
            } else {
                Some(&[0x131])
            }
        }
        (CaseLocale::Turkic, false, 0x130) => Some(&[0x69]),
        (CaseLocale::Turkic, false, 0x307)
            if follows_through_marks(units, k, |base| base == 0x49) =>
        {
            Some(&[])
        }
        (CaseLocale::Lithuanian, true, 0x307)
            if follows_through_marks(units, k, is_soft_dotted) =>
        {
            Some(&[])
        }
        (CaseLocale::Lithuanian, false, 0x49) if more_above(units, after) => Some(&[0x69, 0x307]),
        (CaseLocale::Lithuanian, false, 0x4A) if more_above(units, after) => Some(&[0x6A, 0x307]),
        (CaseLocale::Lithuanian, false, 0x12E) if more_above(units, after) => Some(&[0x12F, 0x307]),
        (CaseLocale::Lithuanian, false, 0xCC) => Some(&[0x69, 0x307, 0x300]),
        (CaseLocale::Lithuanian, false, 0xCD) => Some(&[0x69, 0x307, 0x301]),
        (CaseLocale::Lithuanian, false, 0x128) => Some(&[0x69, 0x307, 0x303]),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn utf16(text: &str) -> Vec<u16> {
        text.encode_utf16().collect()
    }

    fn mapped(text: &str, upper: bool, locale: CaseLocale) -> String {
        let units = utf16(text);
        match crate::map_case(&units, upper, locale).expect("a short text maps") {
            Some(out) => String::from_utf16(&out).expect("a mapping of valid text is valid"),
            None => text.to_owned(),
        }
    }

    #[test]
    fn a_language_code_selects_its_rules() {
        assert_eq!(CaseLocale::of_language(&utf16("tr")), CaseLocale::Turkic);
        assert_eq!(CaseLocale::of_language(&utf16("az")), CaseLocale::Turkic);
        assert_eq!(
            CaseLocale::of_language(&utf16("lt")),
            CaseLocale::Lithuanian
        );
        for other in ["", "en", "tur", "t", "trr", "TR"] {
            assert_eq!(CaseLocale::of_language(&utf16(other)), CaseLocale::Root);
        }
        assert_eq!(CaseLocale::of_language(b"tr"), CaseLocale::Turkic);
    }

    #[test]
    fn combining_classes_reduce_to_starter_above_and_other() {
        assert_eq!(unicode::combining_kind('a' as i32), CombiningKind::Starter);
        assert_eq!(unicode::combining_kind(0x300), CombiningKind::Above);
        assert_eq!(unicode::combining_kind(0x323), CombiningKind::Other);
        assert_eq!(unicode::combining_kind(0x315), CombiningKind::Other);
        assert_eq!(unicode::combining_kind(0x10A0F), CombiningKind::Above);
        assert_eq!(unicode::combining_kind(0x1D165), CombiningKind::Other);
        assert_eq!(unicode::combining_kind(0x10FFFF), CombiningKind::Starter);
    }

    #[test]
    fn turkic_rules_map_the_dotted_and_dotless_i() {
        let turkic = CaseLocale::Turkic;
        assert_eq!(mapped("title", true, turkic), "T\u{130}TLE");
        assert_eq!(mapped("TITLE", false, turkic), "t\u{131}tle");
        assert_eq!(mapped("\u{130}", false, turkic), "i");
        assert_eq!(mapped("I\u{307}", false, turkic), "i");
        assert_eq!(mapped("I\u{323}\u{307}", false, turkic), "i\u{323}");
        assert_eq!(
            mapped("I\u{300}\u{307}", false, turkic),
            "\u{131}\u{300}\u{307}"
        );
        assert_eq!(mapped("i", false, turkic), "i");
    }

    #[test]
    fn lithuanian_rules_keep_the_dot_and_drop_the_repeated_one() {
        let lithuanian = CaseLocale::Lithuanian;
        assert_eq!(mapped("I\u{300}", false, lithuanian), "i\u{307}\u{300}");
        assert_eq!(mapped("I\u{323}", false, lithuanian), "i\u{323}");
        assert_eq!(mapped("\u{CC}", false, lithuanian), "i\u{307}\u{300}");
        assert_eq!(mapped("i\u{307}", true, lithuanian), "I");
        assert_eq!(
            mapped("i\u{300}\u{307}", true, lithuanian),
            "I\u{300}\u{307}"
        );
        assert_eq!(mapped("i\u{323}\u{307}", true, lithuanian), "I\u{323}");
    }

    #[test]
    fn the_root_rules_ignore_the_locale_letters() {
        assert_eq!(mapped("title", true, CaseLocale::Root), "TITLE");
        assert_eq!(mapped("TITLE", false, CaseLocale::Root), "title");
        assert_eq!(mapped("\u{130}", false, CaseLocale::Root), "i\u{307}");
    }
}

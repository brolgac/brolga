//! Names the lifter and the library share for `MessageFormat` patterns. A constructor,
//! `applyPattern` or static `format` call whose pattern is a constant with no date or time
//! element goes to a library entry that builds no date subformats, so a program whose patterns
//! are all such constants links no date formatting. Every other call keeps the JDK entry, which
//! links it.

pub const MESSAGE_FORMAT: &str = "java/text/MessageFormat";

/// The constructors that take a pattern first, each with the date-free constructor it becomes:
/// the same parameters and a trailing `Void`, passed `null`.
pub const CONSTRUCTORS: [(&str, &str); 2] = [
    (
        "(Ljava/lang/String;)V",
        "(Ljava/lang/String;Ljava/lang/Void;)V",
    ),
    (
        "(Ljava/lang/String;Ljava/util/Locale;)V",
        "(Ljava/lang/String;Ljava/util/Locale;Ljava/lang/Void;)V",
    ),
];

pub const APPLY_PATTERN: &str = "applyPattern";
pub const APPLY_PATTERN_DESCRIPTOR: &str = "(Ljava/lang/String;)V";
/// The date-free `applyPattern`, with the same descriptor.
pub const DATE_FREE_APPLY_PATTERN: &str = "__jrtApplyPattern";

pub const FORMAT: &str = "format";
pub const FORMAT_DESCRIPTOR: &str = "(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;";
/// The date-free static `format`, with the same descriptor.
pub const DATE_FREE_FORMAT: &str = "__jrtFormat";

/// Whether a pattern may build a date or time subformat, at any depth of nested choice patterns.
///
/// The library reads an element's type as the text between the element's first two top-level
/// commas, or between its first comma and its closing brace, trimmed of characters up to
/// U+0020 and lower-cased in the root locale. Lower-casing in the root locale gives `date` or
/// `time` only from those letters in either ASCII case. A choice result's nested pattern is
/// text of the pattern with quotes removed. So a pattern that builds such a subformat contains,
/// once its quotes are removed, a comma, then characters up to U+0020, then `date` or `time` in
/// either case, then characters up to U+0020, then a comma or a closing brace. Removing quotes
/// keeps every such run intact, since the run holds no quote. A pattern without one is date-free;
/// a pattern with one may still be, and then only costs size.
pub fn may_need_dates(pattern: &[u16]) -> bool {
    let units: Vec<u16> = pattern
        .iter()
        .copied()
        .filter(|&u| u != u16::from(b'\''))
        .collect();
    let blank = |u: u16| u <= 0x20;
    (0..units.len()).any(|start| {
        if units[start] != u16::from(b',') {
            return false;
        }
        let mut i = start + 1;
        while i < units.len() && blank(units[i]) {
            i += 1;
        }
        let word = ["date", "time"].iter().any(|word| {
            units.len() >= i + 4
                && units[i..i + 4]
                    .iter()
                    .zip(word.bytes())
                    .all(|(&u, b)| u8::try_from(u).is_ok_and(|u| u.eq_ignore_ascii_case(&b)))
        });
        if !word {
            return false;
        }
        i += 4;
        while i < units.len() && blank(units[i]) {
            i += 1;
        }
        i < units.len() && (units[i] == u16::from(b',') || units[i] == u16::from(b'}'))
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn needs(pattern: &str) -> bool {
        may_need_dates(&pattern.encode_utf16().collect::<Vec<_>>())
    }

    #[test]
    fn date_and_time_elements_need_dates() {
        assert!(needs("{0,date}"));
        assert!(needs("{0,time,short}"));
        assert!(needs("at {1, DATE ,yyyy}"));
        assert!(needs("{0,\tTime\n}"));
        assert!(needs("{0,choice,0#none|1#{1,date}}"));
        assert!(needs("{0,choice,1#{1,d'a'te}}"));
        assert!(needs("{0,'date'}"));
    }

    #[test]
    fn other_patterns_are_date_free() {
        assert!(!needs("{0} has {1,number} items"));
        assert!(!needs("{0,choice,0#none|1#one}"));
        assert!(!needs("time: {0}, date: {1}"));
        assert!(!needs("{0,dates}"));
        assert!(!needs("{0,daté}"));
        assert!(!needs(""));
    }

    #[test]
    fn text_that_reads_as_an_element_counts_conservatively() {
        assert!(needs("hours,time}"));
        assert!(needs("{0,number,date}"));
    }
}

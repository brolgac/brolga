//! Names the lifter and the library share so that a program that logs links no `java.time`.
//!
//! - `%tZ`, `%tc` and the time under a conversion other than `%t` in
//!   `java.util.logging.SimpleFormatter`'s format need `java.time`'s zones, which the library
//!   reaches through `brolga.internal.LogZone` only once a program can have set such a
//!   format. So a `System.setProperty` call whose key is the format property as a constant and
//!   whose value may be such a format goes to `LogZone`'s method of the same name and descriptor,
//!   which switches to those zones first. A format set any other way, such as with a key the
//!   compiler cannot read, `System.setProperties` or a `-D` option, does not link them, and the
//!   formatter prints records in its default format with one notice on standard error.
//! - A `LogRecord` keeps its time as numbers, and `SimpleFormatter` reads them without an
//!   `Instant`. When a class overrides `LogRecord.getInstant`, the formatter must ask it, so its
//!   two calls go to the forms that call `getInstant`.

pub const SYSTEM: &str = "java/lang/System";
/// The class that holds the zone the formatter uses, and the calls the lifter sends to it.
pub const LOG_ZONE: &str = "brolga/internal/LogZone";

pub const SET_PROPERTY: &str = "setProperty";
pub const SET_PROPERTY_DESCRIPTOR: &str =
    "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;";

pub const LOG_RECORD: &str = "java/util/logging/LogRecord";
pub const GET_INSTANT: &str = "getInstant";
pub const GET_INSTANT_DESCRIPTOR: &str = "()Ljava/time/Instant;";
/// The `LogRecord` methods the formatter reads the time with, each with the method of the same
/// descriptor that reads it through `getInstant`.
pub const RECORD_TIME: [(&str, &str); 2] = [
    ("__jrtEpochSecond", "__jrtInstantEpochSecond"),
    ("__jrtNano", "__jrtInstantNano"),
];

/// The system property that holds the format.
pub const FORMAT_PROPERTY: &str = "java.util.logging.SimpleFormatter.format";

/// Whether a format may ask for the time zone's name or the time as an object: whether a
/// specifier of argument 1 is `%tZ`, `%tc` (either case) or any conversion other than `%t`.
///
/// This reads specifiers as `SimpleFormatter.render` does: `%`, then an index written as digits
/// and `$` or a `<` for the previous argument, then flags, width and precision, then the
/// conversion, and for `t` or `T` one more character. `%%` and `%n` take no argument. A digit
/// there is any character `Character.isDigit` accepts, so a character outside ASCII where a digit
/// may stand, or a format that ends inside a specifier, counts as needing the zone. A wrong answer
/// of yes only costs size.
pub fn may_need_zone(format: &[u16]) -> bool {
    let is = |u: u16, c: u8| u == u16::from(c);
    let ascii_digit = |u: u16| (u16::from(b'0')..=u16::from(b'9')).contains(&u);
    let layout = |u: u16| u8::try_from(u).is_ok_and(|c| b"-#+ 0,(.0123456789".contains(&c));
    let n = format.len();
    let mut ordinary = 0u64;
    let mut last = 0u64;
    let mut i = 0;
    while i < n {
        if !is(format[i], b'%') {
            i += 1;
            continue;
        }
        i += 1;
        let mut index = 0u64;
        let mut relative = false;
        let mut digits = i;
        while digits < n && ascii_digit(format[digits]) {
            digits += 1;
        }
        if digits < n && format[digits] >= 0x80 {
            return true;
        }
        if digits > i && digits < n && is(format[digits], b'$') {
            for &u in &format[i..digits] {
                index = index
                    .saturating_mul(10)
                    .saturating_add(u64::from(u - u16::from(b'0')));
            }
            i = digits + 1;
        } else if i < n && is(format[i], b'<') {
            relative = true;
            i += 1;
        }
        while i < n && layout(format[i]) {
            i += 1;
        }
        if i >= n {
            return true;
        }
        let conversion = format[i];
        let dated = is(conversion, b't') || is(conversion, b'T');
        if dated {
            i += 1;
            if i >= n {
                return true;
            }
        }
        let field = format[i];
        i += 1;
        if !dated && (is(conversion, b'%') || is(conversion, b'n')) {
            continue;
        }
        let arg = if index > 0 {
            index
        } else if relative {
            last
        } else {
            ordinary += 1;
            ordinary
        };
        last = arg;
        if arg == 1 && (!dated || is(field, b'Z') || is(field, b'c')) {
            return true;
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;

    fn needs(format: &str) -> bool {
        may_need_zone(&format.encode_utf16().collect::<Vec<_>>())
    }

    #[test]
    fn zone_free_formats_are_recognized() {
        for format in [
            "%1$tb %1$td, %1$tY %1$tl:%1$tM:%1$tS %1$Tp %2$s%n%4$s: %5$s%6$s%n",
            "[%1$tF %1$tT] [%4$-7s] %5$s %n",
            "%1$tY %<6tm|%5$s",
            "%tY %2$s %s %<s",
            "%1$tz %1$TB %% %n %4$s",
            "no specifiers",
            "",
            "%2$s %3$tZ %4$S",
        ] {
            assert!(!needs(format), "{format}");
        }
    }

    #[test]
    fn formats_that_name_the_zone_or_print_the_time_as_an_object_need_it() {
        for format in [
            "[%1$tc] %5$s%n",
            "[%1$tZ] %5$s%n",
            "%1$TZ",
            "%1$Tc",
            "time=%1$s message=%5$s%n",
            "%s",
            "%1$-30S|",
            "%1$h",
            "%1$d",
            "%1$tY %<s",
            "%1$tY %<tZ",
            "%tc",
            "%01$s",
            "%1$tY %1",
            "%1$t",
            "%\u{661}$s",
            "%1\u{661}$s",
        ] {
            assert!(needs(format), "{format}");
        }
    }

    #[test]
    fn an_index_too_large_for_an_int_is_not_argument_one() {
        assert!(!needs("%99999999999999999999999$s"));
    }
}

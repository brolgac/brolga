//! Text of a known small size, formatted without the Rust heap.

use std::fmt;

/// Up to `N` bytes of UTF-8 held on the stack.
///
/// A `write!` that does not fit returns an error, so a caller that sized the buffer to its
/// largest text can `expect` the write to succeed.
pub(crate) struct StackText<const N: usize> {
    bytes: [u8; N],
    len: usize,
}

impl<const N: usize> StackText<N> {
    pub(crate) const fn new() -> Self {
        Self {
            bytes: [0; N],
            len: 0,
        }
    }

    pub(crate) fn as_str(&self) -> &str {
        std::str::from_utf8(&self.bytes[..self.len]).expect("text written as UTF-8 stays UTF-8")
    }

    pub(crate) fn len(&self) -> usize {
        self.len
    }

    /// Removes the last character, which must be ASCII.
    pub(crate) fn pop(&mut self) {
        assert!(
            self.len > 0 && self.bytes[self.len - 1].is_ascii(),
            "only an ASCII character is popped"
        );
        self.len -= 1;
    }
}

impl<const N: usize> fmt::Write for StackText<N> {
    fn write_str(&mut self, text: &str) -> fmt::Result {
        let end = self.len + text.len();
        if end > N {
            return Err(fmt::Error);
        }
        self.bytes[self.len..end].copy_from_slice(text.as_bytes());
        self.len = end;
        Ok(())
    }
}

/// The longest decimal an `i64` has: 19 digits and a sign.
pub(crate) type IntegerText = StackText<20>;

/// The longest text `Double.toString` gives, and room for the digits Rust prints before it.
pub(crate) type NumberText = StackText<48>;

/// The decimal digits of `value`.
pub(crate) fn integer_text(value: i64) -> IntegerText {
    use fmt::Write;
    let mut text = IntegerText::new();
    write!(text, "{value}").expect("an i64 fits 20 bytes");
    text
}

#[cfg(test)]
mod tests {
    use std::fmt::Write;

    use super::*;

    #[test]
    fn integers_print_in_full() {
        assert_eq!(integer_text(i64::MIN).as_str(), "-9223372036854775808");
        assert_eq!(integer_text(i64::MAX).as_str(), "9223372036854775807");
        assert_eq!(integer_text(0).as_str(), "0");
    }

    #[test]
    fn a_write_that_does_not_fit_fails_and_leaves_the_text() {
        let mut text = StackText::<4>::new();
        write!(text, "abc").unwrap();
        assert!(write!(text, "de").is_err());
        assert_eq!(text.as_str(), "abc");
        text.pop();
        assert_eq!(text.as_str(), "ab");
    }
}

//! The newest class file version the compiler reads.

use ristretto_classfile::ClassFile;

use crate::{Finding, FindingKind, FindingLocation, FrontendError, is_library_class};

/// The major version `javac` writes for Java 25, the newest the compiler accepts. The parser
/// reads further than this.
pub const MAX_CLASS_FILE_MAJOR: u16 = 69;

/// The Java release that writes class files of major version `major`, for Java 5 and later.
pub const fn java_release(major: u16) -> u16 {
    major - 44
}

/// The finding for a class file newer than [`MAX_CLASS_FILE_MAJOR`]. Any other bytes give
/// `None` and are for the parser to judge. `fallback` names a class whose name cannot be read.
pub fn newer_class_finding(bytes: &[u8], fallback: &str) -> Option<Finding> {
    // magic (u4), minor_version (u2), major_version (u2), JVMS 4.1.
    let &[
        0xca,
        0xfe,
        0xba,
        0xbe,
        minor_high,
        minor_low,
        major_high,
        major_low,
        ..,
    ] = bytes
    else {
        return None;
    };
    let major = u16::from_be_bytes([major_high, major_low]);
    if major <= MAX_CLASS_FILE_MAJOR {
        return None;
    }
    let class = declared_name(bytes).unwrap_or_else(|| fallback.to_owned());
    Some(Finding::unsupported(
        FindingKind::NewerClassFile {
            class: class.clone(),
            major,
            minor: u16::from_be_bytes([minor_high, minor_low]),
            source: None,
        },
        FindingLocation {
            class,
            method_name: String::new(),
            method_descriptor: String::new(),
            bytecode_offset: None,
            line: None,
        },
    ))
}

/// The name a newer class file declares, read with its version lowered to one the parser knows.
/// `None` when the file holds something that version cannot.
fn declared_name(bytes: &[u8]) -> Option<String> {
    let mut lowered = bytes.to_vec();
    let [high, low] = MAX_CLASS_FILE_MAJOR.to_be_bytes();
    lowered[4..8].copy_from_slice(&[0, 0, high, low]);
    let class = ClassFile::from_slice(&lowered).ok()?;
    Some(class.class_name().ok()?.to_rust_string())
}

/// Parses a class file given to the compiler, refusing one that is too new.
///
/// A library class is let through, because some callers pass the standard library's files beside
/// the program's, and the `javac` that built the library sets their version.
pub(crate) fn parse_program_class(bytes: &[u8]) -> Result<ClassFile<'_>, FrontendError> {
    if let Some(finding) = newer_class_finding(bytes, "a class with an unreadable name")
        && !is_library_class(&finding.location.class)
    {
        return Err(FrontendError::Unsupported(Box::new(finding)));
    }
    Ok(ClassFile::from_slice(bytes)?)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn header(major: u16) -> Vec<u8> {
        let mut bytes = vec![0xca, 0xfe, 0xba, 0xbe, 0, 0];
        bytes.extend(major.to_be_bytes());
        bytes
    }

    #[test]
    fn only_a_version_above_the_maximum_is_a_finding() {
        assert_eq!(newer_class_finding(&header(45), "X"), None);
        assert_eq!(
            newer_class_finding(&header(MAX_CLASS_FILE_MAJOR), "X"),
            None
        );
        assert_eq!(newer_class_finding(b"not a class file", "X"), None);
        for major in [MAX_CLASS_FILE_MAJOR + 1, u16::MAX] {
            let finding = newer_class_finding(&header(major), "X").expect("a finding");
            assert_eq!(
                finding.kind,
                FindingKind::NewerClassFile {
                    class: "X".to_owned(),
                    major,
                    minor: 0,
                    source: None,
                }
            );
        }
    }
}

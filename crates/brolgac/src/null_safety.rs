//! What `--check` says of a program's JSpecify null annotations.

use std::fmt::Write as _;

use brolga_frontend::NullTables;
use serde::Serialize;

/// Which classes are the project's own: those of `packages` and the packages below them, or
/// without `packages`, of the package of `main` and below. A `main` in the default package gives
/// that package alone, since every package is below it. `None` when neither says.
pub(crate) fn project_classes(
    main: Option<&str>,
    packages: Option<&[String]>,
) -> Option<impl Fn(&str) -> bool + use<>> {
    let package = |class: &str| {
        class
            .rsplit_once('/')
            .map_or(String::new(), |(package, _)| package.to_owned())
    };
    let own: Vec<String> = match packages {
        Some(packages) => packages.iter().map(|p| p.replace('.', "/")).collect(),
        None => vec![package(&main?.replace('.', "/"))],
    };
    Some(move |class: &str| {
        let of_class = package(class);
        own.iter().any(|own| {
            of_class == *own
                || (!own.is_empty()
                    && of_class
                        .strip_prefix(own.as_str())
                        .is_some_and(|below| below.starts_with('/')))
        })
    })
}

/// How the methods of a program with null annotations are taken.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(tag = "status", rename_all = "snake_case")]
pub enum NullSafetySection {
    Counted {
        checked_methods: usize,
        declared_methods: usize,
        unmarked_methods: usize,
    },
    /// No entry class and no `packages` say which classes are the project's.
    NoProject,
}

impl NullSafetySection {
    pub(crate) fn count(tables: &NullTables) -> Self {
        let of = |status| {
            tables
                .classes
                .values()
                .flat_map(|class| class.methods.values())
                .filter(|method| method.counted && method.code == status)
                .count()
        };
        Self::Counted {
            checked_methods: of(brolga_frontend::CodeStatus::Checked),
            declared_methods: of(brolga_frontend::CodeStatus::Declared),
            unmarked_methods: of(brolga_frontend::CodeStatus::Unspecified),
        }
    }

    pub(crate) fn format_text(&self, out: &mut String) {
        out.push_str("\nNull safety (methods):\n");
        match self {
            Self::Counted {
                checked_methods,
                declared_methods,
                unmarked_methods,
            } => {
                let _ = writeln!(out, "  checked: {checked_methods}");
                let _ = writeln!(out, "  declared by libraries: {declared_methods}");
                let _ = writeln!(out, "  unmarked: {unmarked_methods}");
            }
            Self::NoProject => out.push_str("  not counted without --main\n"),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::project_classes;

    #[test]
    fn the_project_is_the_main_package_and_below() {
        let own = project_classes(Some("com/acme/app/Main"), None).expect("a main class");
        assert!(own("com/acme/app/Main"));
        assert!(own("com/acme/app/web/Page"));
        assert!(!own("com/acme/Other"));
        assert!(!own("com/acme/application/Other"));
        assert!(!own("Top"));
    }

    #[test]
    fn a_main_in_the_default_package_gives_that_package_alone() {
        let own = project_classes(Some("Main"), None).expect("a main class");
        assert!(own("Main$Inner"));
        assert!(!own("com/acme/Other"));
    }

    #[test]
    fn listed_packages_replace_the_main_package() {
        let packages = ["com.acme.web".to_owned(), "org.other".to_owned()];
        let own = project_classes(Some("com/acme/app/Main"), Some(&packages)).expect("packages");
        assert!(own("com/acme/web/Page"));
        assert!(own("org/other/deep/Page"));
        assert!(!own("com/acme/app/Main"));
        assert!(project_classes(None, None).is_none());
    }
}

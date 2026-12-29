//! What `--check` says of a program's JSpecify null annotations.

/// Which classes are the project's own: those of `packages` and the packages below them, or
/// without `packages`, of the package of `main` and below. A `main` in the default package gives
/// that package alone. Without either, all input classes belong to the project.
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
        None => main
            .map(|main| vec![package(&main.replace('.', "/"))])
            .unwrap_or_default(),
    };
    let all = main.is_none() && packages.is_none();
    Some(move |class: &str| {
        let of_class = package(class);
        all || own.iter().any(|own| {
            of_class == *own
                || (!own.is_empty()
                    && of_class
                        .strip_prefix(own.as_str())
                        .is_some_and(|below| below.starts_with('/')))
        })
    })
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
        assert!(project_classes(None, None).expect("whole input")(
            "any/Library"
        ));
    }
}

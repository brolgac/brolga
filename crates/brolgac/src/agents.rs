//! What `--agents.md` prints: a short table of contents for a coding agent. An entry is a
//! question with the command or document that answers it.

use crate::install;

const TEMPLATE: &str = include_str!("agents.md");

/// Where the documents of this version are.
pub enum Documents<'a> {
    /// A release: the repository at the commit the release was built from.
    Release { commit: &'a str },
    /// A development build: the source checkout it was built from.
    Checkout { root: &'a str },
}

impl Documents<'_> {
    fn name(&self, path: &str) -> String {
        match self {
            Documents::Release { commit } => {
                // A build from a tree with changes has no commit of its own to link to.
                let commit = commit.strip_suffix("-dirty").unwrap_or(commit);
                format!("https://github.com/brolgac/brolga/blob/{commit}/{path}")
            }
            Documents::Checkout { .. } => format!("`{path}`"),
        }
    }

    fn preamble(&self) -> String {
        match self {
            Documents::Release { .. } => String::new(),
            Documents::Checkout { root } => format!(
                "This is a development build: the files named below are in its source checkout, \
                 `{root}`.\n"
            ),
        }
    }
}

/// The guide of the version `version`, naming its documents as `documents` says.
pub fn guide(version: &str, documents: &Documents) -> String {
    TEMPLATE
        .replace("{version}", version)
        .replace("{checkout}", &documents.preamble())
        .replace("{findings}", &documents.name("docs/findings-json.md"))
        .replace("{run-time-gaps}", &documents.name("INSTALL.md#locales"))
        .replace("{features}", &documents.name("tests/status/features.toml"))
}

/// The guide of this compiler.
#[cfg(feature = "dist")]
pub fn installed_guide() -> String {
    let commit = env!("BROLGAC_COMMIT");
    guide(install::VERSION, &Documents::Release { commit })
}

/// The guide of this compiler.
#[cfg(not(feature = "dist"))]
pub fn installed_guide() -> String {
    let root = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
        .ancestors()
        .nth(2)
        .expect("the compiler's crate is two folders below its checkout")
        .display()
        .to_string();
    guide(install::VERSION, &Documents::Checkout { root: &root })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::Path;

    /// The limits that keep the guide a table of contents.
    const MAX_LINES: usize = 30;
    const MAX_BYTES: usize = 2500;

    const COMMIT: &str = "0123456789abcdef0123456789abcdef01234567";

    fn release() -> String {
        // A release's version holds its commit too.
        guide(
            &format!("10.10.10+{COMMIT}"),
            &Documents::Release { commit: COMMIT },
        )
    }

    fn checkout() -> String {
        guide("10.10.10", &Documents::Checkout { root: "" })
    }

    #[test]
    fn the_guide_is_short() {
        for guide in [release(), checkout()] {
            let (lines, bytes) = (guide.lines().count(), guide.len());
            assert!(lines <= MAX_LINES, "{lines} lines:\n{guide}");
            assert!(bytes <= MAX_BYTES, "{bytes} bytes:\n{guide}");
        }
    }

    #[test]
    fn every_placeholder_is_filled() {
        for guide in [release(), checkout()] {
            assert!(!guide.contains(['{', '}']), "{guide}");
        }
    }

    /// The path and anchor of each document a release's guide links, all at its commit.
    fn linked(guide: &str) -> Vec<String> {
        let prefix = format!("https://github.com/brolgac/brolga/blob/{COMMIT}/");
        guide
            .split_whitespace()
            .filter(|word| word.contains("://"))
            .map(|link| {
                link.strip_prefix(&prefix)
                    .unwrap_or_else(|| panic!("{link} is not at the release's commit"))
                    .to_owned()
            })
            .collect()
    }

    #[test]
    fn every_document_exists() {
        let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../..");
        let documents = linked(&release());
        assert!(!documents.is_empty());
        for document in &documents {
            let (path, anchor) = match document.split_once('#') {
                Some((path, anchor)) => (path, Some(anchor)),
                None => (document.as_str(), None),
            };
            let text =
                std::fs::read_to_string(root.join(path)).unwrap_or_else(|e| panic!("{path}: {e}"));
            if let Some(anchor) = anchor {
                let heading = text.lines().any(|line| {
                    line.starts_with('#')
                        && line
                            .trim_start_matches('#')
                            .trim()
                            .to_lowercase()
                            .replace(' ', "-")
                            == anchor
                });
                assert!(heading, "{path} has no heading `{anchor}`");
            }
            // A development build names the same files.
            assert!(
                checkout().contains(&format!("`{document}`")),
                "{document} is not in a development build's guide"
            );
        }
    }

    #[test]
    fn a_tree_with_changes_links_its_commit() {
        let dirty = format!("{COMMIT}-dirty");
        let guide = guide("10.10.10", &Documents::Release { commit: &dirty });
        assert!(!linked(&guide).is_empty(), "{guide}");
    }
}

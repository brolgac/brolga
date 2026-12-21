//! A program as a tree of text fragments. The generator builds it, the printer turns it into
//! Java source, and the shrinker removes or replaces nodes.

#[derive(Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Debug, Hash)]
pub struct NodeId(pub u32);

#[derive(Clone, Debug)]
pub enum Part {
    Text(String),
    Child(NodeId),
    /// Starts a new line at the current indentation.
    Nl,
    /// Indents the lines that follow by one more level.
    In,
    /// Undoes one `In`.
    Out,
}

impl From<&str> for Part {
    fn from(s: &str) -> Self {
        Part::Text(s.to_owned())
    }
}

impl From<String> for Part {
    fn from(s: String) -> Self {
        Part::Text(s)
    }
}

impl From<&String> for Part {
    fn from(s: &String) -> Self {
        Part::Text(s.clone())
    }
}

impl From<NodeId> for Part {
    fn from(n: NodeId) -> Self {
        Part::Child(n)
    }
}

/// Builds a `Vec<Part>` from text and child nodes.
#[macro_export]
macro_rules! parts {
    ($($p:expr),* $(,)?) => { vec![$($crate::tree::Part::from($p)),*] };
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Kind {
    /// Printed as is; the shrinker leaves it alone.
    Plain,
    /// A statement. It starts on its own line and the shrinker may delete it. `declares` names
    /// the local it declares, if any.
    Line { declares: Option<String> },
    /// A type declaration or a member, printed like a statement. The shrinker deletes members
    /// after statements, since statements are what reference them. `declares` names what it
    /// declares, if any.
    Member { declares: Option<String> },
    /// An expression of Java type `ty`; `lit` is a literal of that type.
    Expr { ty: String, lit: String },
    /// An integer constant the shrinker may lower to `min`, such as a loop bound.
    Num { min: i64 },
    /// A statement that the shrinker may replace with one of `bodies`, such as an `if` with its
    /// branch. Starts on its own line.
    Wrap { bodies: Vec<NodeId> },
}

#[derive(Clone, Debug)]
pub struct Node {
    pub kind: Kind,
    pub parts: Vec<Part>,
}

#[derive(Clone, Debug, Default)]
pub struct Tree {
    pub nodes: Vec<Node>,
    pub root: Option<NodeId>,
}

impl Tree {
    pub fn add(&mut self, kind: Kind, parts: Vec<Part>) -> NodeId {
        let id = NodeId(self.nodes.len() as u32);
        self.nodes.push(Node { kind, parts });
        id
    }

    pub fn plain(&mut self, parts: Vec<Part>) -> NodeId {
        self.add(Kind::Plain, parts)
    }

    pub fn line(&mut self, parts: Vec<Part>) -> NodeId {
        self.add(Kind::Line { declares: None }, parts)
    }

    pub fn line_declaring(&mut self, name: String, parts: Vec<Part>) -> NodeId {
        self.add(
            Kind::Line {
                declares: Some(name),
            },
            parts,
        )
    }

    pub fn member(&mut self, declares: Option<String>, parts: Vec<Part>) -> NodeId {
        self.add(Kind::Member { declares }, parts)
    }

    pub fn node(&self, id: NodeId) -> &Node {
        &self.nodes[id.0 as usize]
    }

    pub fn node_mut(&mut self, id: NodeId) -> &mut Node {
        &mut self.nodes[id.0 as usize]
    }

    /// The nodes reachable from the root, parents before children.
    pub fn live(&self) -> Vec<NodeId> {
        let mut out = Vec::new();
        let mut stack = vec![self.root.expect("a tree has a root")];
        while let Some(id) = stack.pop() {
            out.push(id);
            for part in self.node(id).parts.iter().rev() {
                if let Part::Child(c) = part {
                    stack.push(*c);
                }
            }
        }
        out
    }

    pub fn print(&self) -> String {
        let mut out = String::new();
        let mut indent = 0usize;
        self.print_node(self.root.expect("a tree has a root"), &mut out, &mut indent);
        out.push('\n');
        out
    }

    fn print_node(&self, id: NodeId, out: &mut String, indent: &mut usize) {
        let node = self.node(id);
        if matches!(
            node.kind,
            Kind::Line { .. } | Kind::Member { .. } | Kind::Wrap { .. }
        ) {
            newline(out, *indent);
        }
        for part in &node.parts {
            match part {
                Part::Text(s) => out.push_str(s),
                Part::Child(c) => self.print_node(*c, out, indent),
                Part::Nl => newline(out, *indent),
                Part::In => *indent += 1,
                Part::Out => *indent -= 1,
            }
        }
    }
}

fn newline(out: &mut String, indent: usize) {
    if !out.is_empty() {
        out.push('\n');
    }
    for _ in 0..indent {
        out.push_str("    ");
    }
}

/// Counts lines of Java, for reports.
pub fn line_count(source: &str) -> usize {
    source.lines().filter(|l| !l.trim().is_empty()).count()
}

impl std::fmt::Display for Tree {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.print())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fmt::Write;

    #[test]
    fn prints_lines_and_indentation() {
        let mut t = Tree::default();
        let e = t.add(
            Kind::Expr {
                ty: "int".into(),
                lit: "0".into(),
            },
            parts!["1 + 2"],
        );
        let s = t.line(parts!["int x = ", e, ";"]);
        let root = t.plain(parts!["class A {", Part::In, s, Part::Out, Part::Nl, "}"]);
        t.root = Some(root);
        let mut expected = String::new();
        write!(expected, "class A {{\n    int x = 1 + 2;\n}}\n").unwrap();
        assert_eq!(t.print(), expected);
        assert_eq!(t.live().len(), 3);
    }
}

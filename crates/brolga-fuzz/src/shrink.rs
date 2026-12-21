//! Reduces a failing program to a smaller one that fails the same way.
//!
//! Passes over the tree, repeated until none changes it:
//! 1. delete a statement;
//! 2. replace a statement with one of its bodies (`if`, loop, `try`);
//! 3. delete a type declaration or member;
//! 4. replace an expression with one of its subexpressions of the same type;
//! 5. replace an expression with a literal of its type;
//! 6. lower a loop bound or recursion depth to its minimum.
//!
//! A deletion is not tried while the rest of the program still names what the node declares,
//! since javac would reject it.
//!
//! Each pass is delta debugging over its edits, largest subtree first: it applies a whole chunk
//! of edits at once, keeps the first chunk whose result still fails, and halves the chunk size
//! when none does, down to single edits. Chunks are tested in groups of `jobs` in parallel. The
//! search stops after `max_evals` tests or at `deadline`.

use std::time::Instant;

use crate::tree::{Kind, NodeId, Part, Tree};

#[derive(Clone, Debug)]
enum Edit {
    Delete(NodeId),
    Unwrap(NodeId, NodeId),
    Sub(NodeId, NodeId),
    Lit(NodeId),
    Lower(NodeId),
}

#[derive(Clone, Copy, Debug, Default)]
pub struct ShrinkStats {
    pub evaluations: usize,
    pub accepted: usize,
    pub rounds: usize,
}

pub fn shrink<F>(
    tree: &Tree,
    max_evals: usize,
    deadline: Instant,
    jobs: usize,
    still_fails: F,
) -> (Tree, ShrinkStats)
where
    F: Fn(&str) -> bool + Sync,
{
    let mut best = tree.clone();
    let mut stats = ShrinkStats::default();
    let jobs = jobs.max(1);
    loop {
        stats.rounds += 1;
        let mut changed = false;
        for pass in 0..6 {
            let mut chunks = 2usize;
            loop {
                if stats.evaluations >= max_evals || Instant::now() >= deadline {
                    return (best, stats);
                }
                let edits = candidates(&best, pass);
                if edits.is_empty() {
                    break;
                }
                let chunks_now = chunks.min(edits.len());
                let size = edits.len().div_ceil(chunks_now);
                let current = best.print();
                let mut tried: Vec<(Tree, String)> = Vec::new();
                for chunk in edits.chunks(size) {
                    let mut t = best.clone();
                    for e in chunk {
                        apply(&mut t, e);
                    }
                    let src = t.print();
                    if src != current {
                        tried.push((t, src));
                    }
                }
                let mut hit = None;
                for group in tried.chunks(jobs) {
                    if stats.evaluations >= max_evals || Instant::now() >= deadline {
                        return (best, stats);
                    }
                    stats.evaluations += group.len();
                    let results: Vec<bool> = std::thread::scope(|scope| {
                        let handles: Vec<_> = group
                            .iter()
                            .map(|(_, src)| scope.spawn(|| still_fails(src)))
                            .collect();
                        handles
                            .into_iter()
                            .map(|h| h.join().expect("a shrink test thread panicked"))
                            .collect()
                    });
                    if let Some(k) = results.iter().position(|r| *r) {
                        hit = Some(group[k].0.clone());
                        break;
                    }
                }
                match hit {
                    Some(t) => {
                        best = t;
                        stats.accepted += 1;
                        changed = true;
                        chunks = (chunks_now - 1).max(2);
                    }
                    None if size == 1 => break,
                    None => chunks = chunks_now * 2,
                }
            }
        }
        if !changed {
            return (best, stats);
        }
    }
}

/// True if the program without node `id` still names `name` as a whole word.
fn still_named(t: &Tree, id: NodeId, name: &str) -> bool {
    let mut without = t.clone();
    apply(&mut without, &Edit::Delete(id));
    let src = without.print();
    let word = |c: char| c.is_ascii_alphanumeric() || c == '_' || c == '$';
    src.match_indices(name).any(|(i, _)| {
        let before = src[..i].chars().next_back();
        let after = src[i + name.len()..].chars().next();
        !before.is_some_and(word) && !after.is_some_and(word)
    })
}

fn subtree_sizes(t: &Tree) -> Vec<usize> {
    let mut size = vec![0usize; t.nodes.len()];
    for id in t.live().into_iter().rev() {
        let mut n = 1;
        for p in &t.node(id).parts {
            if let Part::Child(c) = p {
                n += size[c.0 as usize];
            }
        }
        size[id.0 as usize] = n;
    }
    size
}

fn candidates(t: &Tree, pass: usize) -> Vec<Edit> {
    let size = subtree_sizes(t);
    let live = t.live();
    let mut edits: Vec<(usize, Edit)> = Vec::new();
    for &id in &live {
        let node = t.node(id);
        let sz = size[id.0 as usize];
        match (&node.kind, pass) {
            (Kind::Line { declares } | Kind::Member { declares }, 0 | 2)
                if !node.parts.is_empty()
                    && (pass == 0) == matches!(node.kind, Kind::Line { .. }) =>
            {
                if declares
                    .as_ref()
                    .is_none_or(|name| !still_named(t, id, name))
                {
                    edits.push((sz, Edit::Delete(id)));
                }
            }
            (Kind::Wrap { .. }, 0) if !node.parts.is_empty() => {
                edits.push((sz, Edit::Delete(id)));
            }
            (Kind::Wrap { bodies }, 1) => {
                for b in bodies {
                    edits.push((sz, Edit::Unwrap(id, *b)));
                }
            }
            (Kind::Expr { ty, .. }, 3) => {
                for sub in same_typed_descendants(t, id, ty) {
                    edits.push((sz, Edit::Sub(id, sub)));
                }
            }
            (Kind::Expr { lit, .. }, 4) => {
                let is_lit = matches!(node.parts.as_slice(), [Part::Text(s)] if s == lit);
                if !is_lit {
                    edits.push((sz, Edit::Lit(id)));
                }
            }
            (Kind::Num { min }, 5) => {
                let is_min =
                    matches!(node.parts.as_slice(), [Part::Text(s)] if *s == min.to_string());
                if !is_min {
                    edits.push((sz, Edit::Lower(id)));
                }
            }
            _ => {}
        }
    }
    // Largest first; the sort is stable, so ties keep source order. One edit per node, so the
    // edits of a chunk never undo each other.
    edits.sort_by_key(|(sz, _)| std::cmp::Reverse(*sz));
    let mut seen = std::collections::HashSet::new();
    edits
        .into_iter()
        .map(|(_, e)| e)
        .filter(|e| seen.insert(target(e)))
        .collect()
}

/// The nearest expressions of type `ty` below `id`, at most three.
fn same_typed_descendants(t: &Tree, id: NodeId, ty: &str) -> Vec<NodeId> {
    let mut out = Vec::new();
    let mut stack: Vec<NodeId> = children(t, id);
    stack.reverse();
    while let Some(c) = stack.pop() {
        if out.len() >= 3 {
            break;
        }
        match &t.node(c).kind {
            Kind::Expr { ty: cty, .. } if cty == ty => out.push(c),
            _ => {
                let mut more = children(t, c);
                more.reverse();
                stack.extend(more);
            }
        }
    }
    out
}

fn children(t: &Tree, id: NodeId) -> Vec<NodeId> {
    t.node(id)
        .parts
        .iter()
        .filter_map(|p| match p {
            Part::Child(c) => Some(*c),
            _ => None,
        })
        .collect()
}

fn target(edit: &Edit) -> NodeId {
    match edit {
        Edit::Delete(id)
        | Edit::Unwrap(id, _)
        | Edit::Sub(id, _)
        | Edit::Lit(id)
        | Edit::Lower(id) => *id,
    }
}

fn apply(t: &mut Tree, edit: &Edit) {
    match edit {
        Edit::Delete(id) => {
            let n = t.node_mut(*id);
            n.kind = Kind::Plain;
            n.parts.clear();
        }
        Edit::Unwrap(id, body) => {
            let n = t.node_mut(*id);
            n.kind = Kind::Plain;
            n.parts = vec![Part::Child(*body)];
        }
        Edit::Sub(id, sub) => {
            t.node_mut(*id).parts = vec![Part::Child(*sub)];
        }
        Edit::Lit(id) => {
            let lit = match &t.node(*id).kind {
                Kind::Expr { lit, .. } => lit.clone(),
                other => unreachable!("Lit applies to expressions, not {other:?}"),
            };
            t.node_mut(*id).parts = vec![Part::Text(lit)];
        }
        Edit::Lower(id) => {
            let min = match &t.node(*id).kind {
                Kind::Num { min } => *min,
                other => unreachable!("Lower applies to numbers, not {other:?}"),
            };
            t.node_mut(*id).parts = vec![Part::Text(min.to_string())];
        }
    }
}

/// Every statement, member and wrapper the deletion passes would try to delete in `t`.
#[cfg(test)]
fn deletions(t: &Tree) -> Vec<NodeId> {
    (0..6)
        .flat_map(|pass| candidates(t, pass))
        .filter_map(|edit| match edit {
            Edit::Delete(id) => Some(id),
            _ => None,
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use std::time::{Duration, Instant};

    use super::{Edit, apply, deletions, shrink};
    use crate::{Size, ThreadSize, generate, generate_threads};

    /// A predicate that holds while one marker survives shrinks the program to little more than
    /// the marker's statement.
    #[test]
    fn shrinks_to_what_the_predicate_needs() {
        let p = generate(3, &Size::small(), None);
        let src = p.source();
        let marker = "Main.p(1);";
        assert!(src.contains(marker));
        let (small, stats) = shrink(
            &p.tree,
            2_000,
            Instant::now() + Duration::from_secs(60),
            4,
            |s| s.contains(marker),
        );
        let out = small.print();
        assert!(out.contains(marker));
        assert!(
            out.len() * 4 < src.len(),
            "{} of {} bytes left",
            out.len(),
            src.len()
        );
        assert!(stats.accepted > 0);
    }

    /// The mutex and rwlock units count mismatches between two fields that every section writes.
    /// With one write gone the count depends on the schedule, so deleting every statement the
    /// shrinker may delete leaves both writes of each pair in the program.
    #[test]
    fn witness_pairs_survive_every_deletion() {
        let pairs = [("px", "py"), ("x", "y")];
        let mut seen = [0usize; 2];
        for seed in 0..400 {
            for size in [ThreadSize::small(), ThreadSize::full()] {
                let p = generate_threads(seed, &size, None);
                let src = p.source();
                let mut t = p.tree.clone();
                for id in deletions(&t) {
                    apply(&mut t, &Edit::Delete(id));
                }
                let left = t.print();
                for (n, (a, b)) in pairs.iter().enumerate() {
                    for u in 0..8 {
                        let writes = [format!(" {a}{u} = "), format!(" {b}{u} = ")];
                        let before: Vec<bool> =
                            writes.iter().map(|w| src.contains(w.as_str())).collect();
                        let after: Vec<bool> =
                            writes.iter().map(|w| left.contains(w.as_str())).collect();
                        assert_eq!(
                            before, after,
                            "seed {seed}: a deletion removes a write of {a}{u}/{b}{u}"
                        );
                        seen[n] += usize::from(before[0] && before[1]);
                    }
                }
            }
        }
        assert!(seen[0] > 50 && seen[1] > 50, "pairs exercised: {seen:?}");
    }
}

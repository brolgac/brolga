//! Structured locking, in the shape `javac` emits. A method's `monitorenter` and `monitorexit`
//! are accepted only when each held lock can be followed to the local that holds it:
//!
//! - an enter takes the object it just stored to a local (`dup; astore L; monitorenter`) or just
//!   read from one (`aload L; monitorenter`);
//! - an exit reads the local of the innermost held lock (`aload L; monitorexit`);
//! - no path stores to a local while it holds that local's lock;
//! - every path, exceptional ones included, leaves the method holding nothing, and paths that
//!   meet hold the same locks.
//!
//! A program that switches tasks relies on this. A held lock's object stays reachable from its
//! local until the exit, so the collector never frees a locked object, and every exit releases
//! what its path took.

use std::collections::BTreeSet;

use ristretto_classfile::attributes::Instruction;
use serde::Serialize;

/// Why a method's locking is not structured.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize)]
#[cfg_attr(test, derive(serde::Deserialize))]
pub enum LockingFault {
    /// A `monitorenter` whose object was not just stored to a local or read from one.
    EnterNotFromLocal,
    /// A `monitorexit` whose object was not just read from a local.
    ExitNotFromLocal,
    /// A `monitorexit` on a path that holds no lock.
    ExitWithoutLock,
    /// A `monitorexit` of a local other than the innermost held lock's.
    ExitOutOfOrder,
    /// A store to a local whose lock the path still holds.
    HeldLocalOverwritten,
    /// A return while a lock is held.
    ReturnWhileHeld,
    /// An instruction that can throw while a lock is held, with no catch-all handler over it.
    ThrowWhileHeld,
    /// Two paths reach one instruction holding different locks.
    PathsDisagree,
    /// A subroutine (`jsr`, `ret`) in a method that locks.
    Subroutine,
}

impl LockingFault {
    pub fn describe(self) -> &'static str {
        match self {
            Self::EnterNotFromLocal => "monitorenter takes an object not held in a local",
            Self::ExitNotFromLocal => "monitorexit takes an object not read from a local",
            Self::ExitWithoutLock => "monitorexit on a path that holds no lock",
            Self::ExitOutOfOrder => "monitorexit of a lock other than the innermost one held",
            Self::HeldLocalOverwritten => "a store overwrites the local of a lock still held",
            Self::ReturnWhileHeld => "a return while a lock is held",
            Self::ThrowWhileHeld => "an exception can leave the method while a lock is held",
            Self::PathsDisagree => "two paths meet holding different locks",
            Self::Subroutine => "a subroutine in a method that locks",
        }
    }
}

/// An exception handler's range and target, as instruction indices.
pub(crate) struct Handler {
    pub start: usize,
    pub end: usize,
    pub target: usize,
    /// Whether it catches every exception (`catch_type` 0).
    pub catch_all: bool,
}

/// Checks a method's locking. `targets[i]` lists the branch targets of instruction `i`, and
/// `leaders` every instruction another path can reach directly: a branch target, a handler, or
/// the start. Returns the first fault with the index of the instruction that shows it.
pub(crate) fn check(
    code: &[Instruction],
    handlers: &[Handler],
    targets: &[Vec<usize>],
    leaders: &BTreeSet<usize>,
) -> Result<(), (usize, LockingFault)> {
    let mut paths = Paths {
        held: vec![None; code.len()],
        work: Vec::new(),
    };
    if !code.is_empty() {
        paths.flow(0, &[], 0)?;
    }
    while let Some(i) = paths.work.pop() {
        let before = paths.held[i]
            .clone()
            .expect("a queued instruction has its locks");
        let mut after = before.clone();
        let instruction = &code[i];
        let fault = |fault| Err((i, fault));
        let follows =
            |pattern: usize| i >= pattern && (i + 1 - pattern..=i).all(|j| !leaders.contains(&j));
        match instruction {
            Instruction::Monitorenter => {
                let local = if follows(1)
                    && let Some(local) = loaded_local(&code[i - 1])
                {
                    local
                } else if follows(2)
                    && matches!(code[i - 2], Instruction::Dup)
                    && let Some((local, _)) = stored_reference(&code[i - 1])
                {
                    local
                } else {
                    return fault(LockingFault::EnterNotFromLocal);
                };
                after.push(local);
            }
            Instruction::Monitorexit => {
                let Some(local) = follows(1).then(|| loaded_local(&code[i - 1])).flatten() else {
                    return fault(LockingFault::ExitNotFromLocal);
                };
                match after.last() {
                    None => return fault(LockingFault::ExitWithoutLock),
                    Some(&innermost) if innermost != local => {
                        return fault(LockingFault::ExitOutOfOrder);
                    }
                    Some(_) => {
                        after.pop();
                    }
                }
            }
            Instruction::Jsr(_)
            | Instruction::Jsr_w(_)
            | Instruction::Ret(_)
            | Instruction::Ret_w(_) => {
                return fault(LockingFault::Subroutine);
            }
            _ => {
                if let Some((slot, wide)) = stored_local(instruction)
                    && before
                        .iter()
                        .any(|&l| l == slot || (wide && Some(l) == slot.checked_add(1)))
                {
                    return fault(LockingFault::HeldLocalOverwritten);
                }
            }
        }
        if is_return(instruction) && !before.is_empty() {
            return fault(LockingFault::ReturnWhileHeld);
        }
        // An exit that matched its innermost lock cannot throw.
        if !cannot_throw(instruction) && !matches!(instruction, Instruction::Monitorexit) {
            // Handlers are tried in table order, and none after the first catch-all is reached.
            let mut caught = false;
            for handler in handlers.iter().filter(|h| (h.start..h.end).contains(&i)) {
                paths.flow(handler.target, &before, i)?;
                if handler.catch_all {
                    caught = true;
                    break;
                }
            }
            if !caught && !before.is_empty() {
                return fault(LockingFault::ThrowWhileHeld);
            }
        }
        for &target in &targets[i] {
            paths.flow(target, &after, i)?;
        }
        if falls_through(instruction) && i + 1 < code.len() {
            paths.flow(i + 1, &after, i)?;
        }
    }
    Ok(())
}

/// The locals whose locks each instruction's paths hold, innermost last, and the instructions
/// still to visit.
struct Paths {
    held: Vec<Option<Vec<u16>>>,
    work: Vec<usize>,
}

impl Paths {
    /// Records that a path from `from` reaches `to` holding `locks`.
    fn flow(&mut self, to: usize, locks: &[u16], from: usize) -> Result<(), (usize, LockingFault)> {
        match &self.held[to] {
            Some(known) if known.as_slice() == locks => Ok(()),
            Some(_) => Err((from, LockingFault::PathsDisagree)),
            None => {
                self.held[to] = Some(locks.to_vec());
                self.work.push(to);
                Ok(())
            }
        }
    }
}

/// The local a reference load reads.
fn loaded_local(instruction: &Instruction) -> Option<u16> {
    match *instruction {
        Instruction::Aload_0 => Some(0),
        Instruction::Aload_1 => Some(1),
        Instruction::Aload_2 => Some(2),
        Instruction::Aload_3 => Some(3),
        Instruction::Aload(slot) => Some(u16::from(slot)),
        Instruction::Aload_w(slot) => Some(slot),
        _ => None,
    }
}

/// The local a reference store writes.
fn stored_reference(instruction: &Instruction) -> Option<(u16, bool)> {
    match *instruction {
        Instruction::Astore_0 => Some((0, false)),
        Instruction::Astore_1 => Some((1, false)),
        Instruction::Astore_2 => Some((2, false)),
        Instruction::Astore_3 => Some((3, false)),
        Instruction::Astore(slot) => Some((u16::from(slot), false)),
        Instruction::Astore_w(slot) => Some((slot, false)),
        _ => None,
    }
}

/// The first local a store writes, and whether it writes the next one too (`long`, `double`).
fn stored_local(instruction: &Instruction) -> Option<(u16, bool)> {
    use Instruction as I;
    let narrow = |slot: u16| Some((slot, false));
    let wide = |slot: u16| Some((slot, true));
    match *instruction {
        I::Istore_0 | I::Fstore_0 => narrow(0),
        I::Istore_1 | I::Fstore_1 => narrow(1),
        I::Istore_2 | I::Fstore_2 => narrow(2),
        I::Istore_3 | I::Fstore_3 => narrow(3),
        I::Istore(slot) | I::Fstore(slot) => narrow(u16::from(slot)),
        I::Istore_w(slot) | I::Fstore_w(slot) => narrow(slot),
        I::Lstore_0 | I::Dstore_0 => wide(0),
        I::Lstore_1 | I::Dstore_1 => wide(1),
        I::Lstore_2 | I::Dstore_2 => wide(2),
        I::Lstore_3 | I::Dstore_3 => wide(3),
        I::Lstore(slot) | I::Dstore(slot) => wide(u16::from(slot)),
        I::Lstore_w(slot) | I::Dstore_w(slot) => wide(slot),
        _ => stored_reference(instruction),
    }
}

fn is_return(instruction: &Instruction) -> bool {
    matches!(
        instruction,
        Instruction::Return
            | Instruction::Ireturn
            | Instruction::Lreturn
            | Instruction::Freturn
            | Instruction::Dreturn
            | Instruction::Areturn
    )
}

fn falls_through(instruction: &Instruction) -> bool {
    !is_return(instruction)
        && !matches!(
            instruction,
            Instruction::Athrow
                | Instruction::Goto(_)
                | Instruction::Goto_w(_)
                | Instruction::Tableswitch(_)
                | Instruction::Lookupswitch(_)
        )
}

/// Whether the instruction can never throw. A return is listed because a return with a lock held
/// is a fault of its own.
fn cannot_throw(instruction: &Instruction) -> bool {
    use Instruction as I;
    loaded_local(instruction).is_some()
        || stored_local(instruction).is_some()
        || is_return(instruction)
        || instruction.branch_offsets().next().is_some()
        || matches!(
            instruction,
            I::Nop
                | I::Aconst_null
                | I::Iconst_m1
                | I::Iconst_0
                | I::Iconst_1
                | I::Iconst_2
                | I::Iconst_3
                | I::Iconst_4
                | I::Iconst_5
                | I::Lconst_0
                | I::Lconst_1
                | I::Fconst_0
                | I::Fconst_1
                | I::Fconst_2
                | I::Dconst_0
                | I::Dconst_1
                | I::Bipush(_)
                | I::Sipush(_)
                | I::Iload(_)
                | I::Lload(_)
                | I::Fload(_)
                | I::Dload(_)
                | I::Iload_0
                | I::Iload_1
                | I::Iload_2
                | I::Iload_3
                | I::Lload_0
                | I::Lload_1
                | I::Lload_2
                | I::Lload_3
                | I::Fload_0
                | I::Fload_1
                | I::Fload_2
                | I::Fload_3
                | I::Dload_0
                | I::Dload_1
                | I::Dload_2
                | I::Dload_3
                | I::Iload_w(_)
                | I::Lload_w(_)
                | I::Fload_w(_)
                | I::Dload_w(_)
                | I::Pop
                | I::Pop2
                | I::Dup
                | I::Dup_x1
                | I::Dup_x2
                | I::Dup2
                | I::Dup2_x1
                | I::Dup2_x2
                | I::Swap
                | I::Iadd
                | I::Ladd
                | I::Fadd
                | I::Dadd
                | I::Isub
                | I::Lsub
                | I::Fsub
                | I::Dsub
                | I::Imul
                | I::Lmul
                | I::Fmul
                | I::Dmul
                | I::Fdiv
                | I::Ddiv
                | I::Frem
                | I::Drem
                | I::Ineg
                | I::Lneg
                | I::Fneg
                | I::Dneg
                | I::Ishl
                | I::Lshl
                | I::Ishr
                | I::Lshr
                | I::Iushr
                | I::Lushr
                | I::Iand
                | I::Land
                | I::Ior
                | I::Lor
                | I::Ixor
                | I::Lxor
                | I::Iinc(..)
                | I::Iinc_w(..)
                | I::I2l
                | I::I2f
                | I::I2d
                | I::L2i
                | I::L2f
                | I::L2d
                | I::F2i
                | I::F2l
                | I::F2d
                | I::D2i
                | I::D2l
                | I::D2f
                | I::I2b
                | I::I2c
                | I::I2s
                | I::Lcmp
                | I::Fcmpl
                | I::Fcmpg
                | I::Dcmpl
                | I::Dcmpg
        )
}

#[cfg(test)]
mod tests {
    use super::*;
    use Instruction as I;

    /// Checks `code` with `branches` given as (instruction, target) index pairs and handlers as
    /// (start, end, target, catch-all).
    fn run(
        code: &[Instruction],
        branches: &[(usize, usize)],
        handlers: &[(usize, usize, usize, bool)],
    ) -> Result<(), (usize, LockingFault)> {
        let mut targets = vec![Vec::new(); code.len()];
        let mut leaders = BTreeSet::from([0]);
        for &(from, to) in branches {
            targets[from].push(to);
            leaders.insert(to);
            leaders.insert(from + 1);
        }
        for (i, instruction) in code.iter().enumerate() {
            if !falls_through(instruction) {
                leaders.insert(i + 1);
            }
        }
        let handlers: Vec<Handler> = handlers
            .iter()
            .map(|&(start, end, target, catch_all)| {
                leaders.insert(target);
                Handler {
                    start,
                    end,
                    target,
                    catch_all,
                }
            })
            .collect();
        check(code, &handlers, &targets, &leaders)
    }

    /// `synchronized (this) { f(); }` as javac emits it, with `body` in place of `f()`.
    fn javac_block(body: Instruction) -> (Vec<Instruction>, Vec<(usize, usize)>) {
        let code = vec![
            I::Aload_0,
            I::Dup,
            I::Astore_1,
            I::Monitorenter,
            body,
            I::Aload_1,
            I::Monitorexit,
            I::Goto(0),
            I::Astore_2,
            I::Aload_1,
            I::Monitorexit,
            I::Aload_2,
            I::Athrow,
            I::Return,
        ];
        (code, vec![(7, 13)])
    }

    const JAVAC_HANDLERS: [(usize, usize, usize, bool); 2] = [(4, 7, 8, true), (8, 11, 8, true)];

    #[test]
    fn javac_s_synchronized_block_is_structured() {
        let (code, branches) = javac_block(I::Invokestatic(1));
        assert_eq!(run(&code, &branches, &JAVAC_HANDLERS), Ok(()));
    }

    #[test]
    fn nested_blocks_exit_innermost_first() {
        let code = [
            I::Aload_0,
            I::Astore_1,
            I::Aload_1,
            I::Monitorenter,
            I::Aload_0,
            I::Dup,
            I::Astore_2,
            I::Monitorenter,
            I::Aload_2,
            I::Monitorexit,
            I::Aload_1,
            I::Monitorexit,
            I::Return,
            I::Astore_3,
            I::Aload_1,
            I::Monitorexit,
            I::Aload_3,
            I::Athrow,
        ];
        let handlers = [(4, 12, 13, true)];
        assert_eq!(run(&code, &[], &handlers), Ok(()));
        let mut swapped = code.clone();
        swapped[8] = I::Aload_1;
        assert_eq!(
            run(&swapped, &[], &handlers),
            Err((9, LockingFault::ExitOutOfOrder))
        );
    }

    #[test]
    fn a_return_with_the_lock_held_is_refused() {
        let code = [I::Aload_0, I::Monitorenter, I::Return];
        assert_eq!(
            run(&code, &[], &[]),
            Err((2, LockingFault::ReturnWhileHeld))
        );
    }

    #[test]
    fn an_exit_without_an_enter_is_refused() {
        let code = [I::Aload_0, I::Monitorexit, I::Return];
        assert_eq!(
            run(&code, &[], &[]),
            Err((1, LockingFault::ExitWithoutLock))
        );
    }

    #[test]
    fn an_enter_on_a_value_not_in_a_local_is_refused() {
        let code = [I::Getstatic(1), I::Monitorenter, I::Return];
        assert_eq!(
            run(&code, &[], &[]),
            Err((1, LockingFault::EnterNotFromLocal))
        );
        let exit = [
            I::Aload_0,
            I::Monitorenter,
            I::Aconst_null,
            I::Monitorexit,
            I::Return,
        ];
        assert_eq!(
            run(&exit, &[], &[]),
            Err((3, LockingFault::ExitNotFromLocal))
        );
    }

    #[test]
    fn a_branch_into_the_middle_of_an_enter_breaks_the_pattern() {
        let code = [
            I::Aload_0,
            I::Ifeq(0),
            I::Aload_1,
            I::Monitorenter,
            I::Aload_1,
            I::Monitorexit,
            I::Return,
        ];
        assert_eq!(
            run(&code, &[(1, 3)], &[]),
            Err((3, LockingFault::EnterNotFromLocal))
        );
    }

    #[test]
    fn overwriting_a_held_lock_s_local_is_refused() {
        let code = [
            I::Aload_0,
            I::Astore_1,
            I::Aload_1,
            I::Monitorenter,
            I::Aconst_null,
            I::Astore_1,
            I::Aload_1,
            I::Monitorexit,
            I::Return,
        ];
        assert_eq!(
            run(&code, &[], &[]),
            Err((5, LockingFault::HeldLocalOverwritten))
        );
        let wide = [
            I::Aload_0,
            I::Astore_2,
            I::Aload_2,
            I::Monitorenter,
            I::Lconst_0,
            I::Lstore_1,
            I::Aload_2,
            I::Monitorexit,
            I::Return,
        ];
        assert_eq!(
            run(&wide, &[], &[]),
            Err((5, LockingFault::HeldLocalOverwritten))
        );
    }

    #[test]
    fn an_exception_that_can_leave_with_the_lock_held_is_refused() {
        let (code, branches) = javac_block(I::Invokestatic(1));
        assert_eq!(
            run(&code, &branches, &[(8, 11, 8, true)]),
            Err((4, LockingFault::ThrowWhileHeld))
        );
        assert_eq!(
            run(&code, &branches, &[(4, 7, 8, false), (8, 11, 8, true)]),
            Err((4, LockingFault::ThrowWhileHeld))
        );
    }

    #[test]
    fn a_body_that_cannot_throw_needs_no_handler() {
        let code = [
            I::Aload_0,
            I::Dup,
            I::Astore_1,
            I::Monitorenter,
            I::Iconst_0,
            I::Pop,
            I::Aload_1,
            I::Monitorexit,
            I::Return,
        ];
        assert_eq!(run(&code, &[], &[]), Ok(()));
        let mut calls = code;
        calls[4] = I::Invokestatic(1);
        assert_eq!(
            run(&calls, &[], &[]),
            Err((4, LockingFault::ThrowWhileHeld))
        );
    }

    #[test]
    fn paths_that_meet_holding_different_locks_are_refused() {
        let code = [
            I::Iload_1,
            I::Ifeq(0),
            I::Aload_0,
            I::Monitorenter,
            I::Aload_0,
            I::Monitorexit,
            I::Return,
        ];
        assert_eq!(
            run(&code, &[(1, 4)], &[]),
            Err((3, LockingFault::PathsDisagree))
        );
    }

    #[test]
    fn a_subroutine_in_a_locking_method_is_refused() {
        let code = [I::Aload_0, I::Monitorenter, I::Jsr(0)];
        assert_eq!(run(&code, &[], &[]), Err((2, LockingFault::Subroutine)));
    }
}

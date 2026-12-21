//! The key two worlds share when they behave alike.
//!
//! The model's structs derive `Hash`, so every field is in the key without being named here.
//! A copy of the world is rewritten first, to drop what only counts up: generations, timer
//! sequences, the time and hash values. A rewrite that misses a place splits states that could
//! have merged, and never merges two that differ.

use std::hash::{Hash, Hasher};

use super::{
    super::{Block, LockWord, State, TaskRef, timer_is_live},
    World,
};

/// A hasher that keeps what it is given, so that equal keys mean equal states.
struct Bytes(Vec<u8>);

impl Hasher for Bytes {
    fn write(&mut self, bytes: &[u8]) {
        self.0.extend_from_slice(bytes);
    }

    fn finish(&self) -> u64 {
        unreachable!("the bytes are the key")
    }
}

pub(super) fn of(world: &World) -> Box<[u8]> {
    let mut world = world.clone();
    canonicalize(&mut world);
    let mut bytes = Bytes(Vec::with_capacity(512));
    let World { h, expected, over } = &world;
    h.s.hash(&mut bytes);
    h.words.hash(&mut bytes);
    h.last_hash.hash(&mut bytes);
    expected.hash(&mut bytes);
    over.hash(&mut bytes);
    bytes.0.into_boxed_slice()
}

fn canonicalize(world: &mut World) {
    let now = world.h.now();
    let s = &mut world.h.s;
    let generations: Vec<(u32, u64)> = s
        .tasks
        .iter()
        .map(|(id, task)| (id, task.generation))
        .collect();
    // A reference to a live task becomes generation 0, and one to an ended task generation 1.
    let canon = |task: TaskRef| TaskRef {
        id: task.id,
        generation: u64::from(!generations.contains(&(task.id, task.generation))),
    };

    let nobody = TaskRef {
        id: 0,
        generation: 1,
    };
    let tasks = &s.tasks;
    let sequences = s.timers.canonicalize(now, nobody, |entry| {
        timer_is_live(tasks, entry).then(|| canon(entry.task))
    });
    for task in s.tasks.values_mut() {
        task.generation = 0;
        if let Some(old) = task.timer {
            task.timer = Some(
                sequences
                    .iter()
                    .find(|&&(was, _)| was == old)
                    .map_or(old, |&(_, new)| new),
            );
        }
        if let State::Blocked(Block::Join(target)) = &mut task.state {
            *target = canon(*target);
        }
    }
    for monitor in s.monitors.values_mut() {
        monitor.owner = monitor.owner.map(canon);
        monitor.hash = u32::from(monitor.hash != 0);
    }
    for entry in s.inits.values_mut() {
        entry.owner = canon(entry.owner);
    }
    s.running = s.running.map(canon);
    s.main = canon(s.main);
    s.next_generation = 0;

    for word in &mut world.h.words {
        if let LockWord::Hashed(_) = LockWord::decode(*word) {
            *word = LockWord::Hashed(1).encode();
        }
    }
    world.h.last_hash = 0;
    world.expected.canonicalize(now, canon);
}

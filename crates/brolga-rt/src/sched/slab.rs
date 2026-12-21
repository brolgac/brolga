//! A table of values indexed by small integers.
//!
//! A new value takes the lowest free index, so indices stay dense. When the highest values
//! leave, the table shrinks, so its length follows the values that are live and not how many
//! were ever inserted.

use std::{
    collections::BTreeSet,
    ops::{Index, IndexMut},
};

#[cfg_attr(test, derive(Clone, Hash))]
pub(super) struct Slab<T> {
    slots: Vec<Option<T>>,
    /// The empty slots below the last live one.
    free: BTreeSet<u32>,
    /// One past the highest index the table may hand out.
    limit: u32,
}

impl<T> Slab<T> {
    pub(super) fn new(limit: u32) -> Self {
        Self {
            slots: Vec::new(),
            free: BTreeSet::new(),
            limit,
        }
    }

    /// Stores `value` at the lowest free index, or returns `None` when every index below the
    /// limit is in use.
    pub(super) fn insert(&mut self, value: T) -> Option<u32> {
        if let Some(index) = self.free.pop_first() {
            self.slots[index as usize] = Some(value);
            return Some(index);
        }
        let index = u32::try_from(self.slots.len())
            .ok()
            .filter(|&index| index < self.limit)?;
        self.slots.push(Some(value));
        Some(index)
    }

    pub(super) fn remove(&mut self, index: u32) -> T {
        let value = self.slots[index as usize]
            .take()
            .expect("a removed slot is live");
        self.free.insert(index);
        while let Some(None) = self.slots.last() {
            self.slots.pop();
            let top = u32::try_from(self.slots.len()).expect("a slab index fits in 32 bits");
            assert!(
                self.free.remove(&top),
                "every empty slot is on the free list"
            );
        }
        if self.slots.capacity() > 64 && self.slots.capacity() > 4 * self.slots.len() {
            self.slots.shrink_to(2 * self.slots.len());
        }
        value
    }

    pub(super) fn get(&self, index: u32) -> Option<&T> {
        self.slots.get(index as usize).and_then(Option::as_ref)
    }

    pub(super) fn iter(&self) -> impl Iterator<Item = (u32, &T)> {
        self.slots.iter().enumerate().filter_map(|(index, value)| {
            let index = u32::try_from(index).expect("a slab index fits in 32 bits");
            value.as_ref().map(|value| (index, value))
        })
    }

    /// How many values are stored.
    #[cfg_attr(
        not(test),
        expect(dead_code, reason = "only the invariant checks read the slab's size")
    )]
    pub(super) fn live(&self) -> usize {
        self.slots.len() - self.free.len()
    }

    /// One past the highest live index.
    #[cfg_attr(
        not(test),
        expect(dead_code, reason = "only the invariant checks read the slab's size")
    )]
    pub(super) fn span(&self) -> usize {
        self.slots.len()
    }

    #[cfg(test)]
    pub(super) fn values_mut(&mut self) -> impl Iterator<Item = &mut T> {
        self.slots.iter_mut().flatten()
    }

    /// Changes one field, for the test that every field reaches the explorer's key.
    #[cfg(test)]
    pub(super) fn perturb(&mut self, field: &str) {
        match field {
            "slots" => self.slots.push(None),
            "free" => assert!(self.free.insert(u32::MAX)),
            "limit" => self.limit -= 1,
            other => panic!("Slab has no field {other}"),
        }
    }

    /// Checks that the free list names exactly the empty slots and that the last slot is live.
    #[cfg(test)]
    pub(super) fn check(&self) {
        assert!(self.slots.len() <= self.limit as usize);
        assert!(
            !matches!(self.slots.last(), Some(None)),
            "the table ends at a live slot"
        );
        let empty: BTreeSet<u32> = self
            .slots
            .iter()
            .enumerate()
            .filter(|(_, value)| value.is_none())
            .map(|(index, _)| u32::try_from(index).expect("a slab index fits in 32 bits"))
            .collect();
        assert_eq!(
            empty, self.free,
            "the free list names exactly the empty slots"
        );
    }
}

impl<T> Index<u32> for Slab<T> {
    type Output = T;

    fn index(&self, index: u32) -> &T {
        self.get(index)
            .unwrap_or_else(|| panic!("slot {index} is live"))
    }
}

impl<T> IndexMut<u32> for Slab<T> {
    fn index_mut(&mut self, index: u32) -> &mut T {
        self.slots
            .get_mut(index as usize)
            .and_then(Option::as_mut)
            .unwrap_or_else(|| panic!("slot {index} is live"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn insert_takes_the_lowest_free_index_and_stops_at_the_limit() {
        let mut slab = Slab::new(3);
        assert_eq!(slab.insert('a'), Some(0));
        assert_eq!(slab.insert('b'), Some(1));
        assert_eq!(slab.insert('c'), Some(2));
        assert_eq!(slab.insert('d'), None);
        assert_eq!(slab.remove(1), 'b');
        slab.check();
        assert_eq!(slab.insert('e'), Some(1));
        assert_eq!(slab[1], 'e');
        slab.check();
    }

    #[test]
    fn removing_the_highest_values_shrinks_the_table() {
        let mut slab = Slab::new(100);
        for value in 0..10 {
            slab.insert(value);
        }
        for index in [3, 5, 9, 8, 7, 6] {
            slab.remove(index);
            slab.check();
        }
        assert_eq!(slab.span(), 5);
        assert_eq!(slab.live(), 4);
        slab.remove(4);
        slab.check();
        assert_eq!(
            slab.span(),
            3,
            "slot 3 was already free, so the table ends at 2"
        );
        assert_eq!(slab.iter().map(|(i, _)| i).collect::<Vec<_>>(), [0, 1, 2]);
    }
}

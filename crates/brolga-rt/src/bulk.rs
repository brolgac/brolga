//! Comparing and converting runs of elements a block at a time, inside the slices only.

use std::mem::MaybeUninit;

/// Bytes compared by one `memcmp`, which the C library vectorizes.
const BLOCK: usize = 128;

/// Bytes compared in place, with the CPU's baseline vectors.
const STEP: usize = 16;

/// The index of the first byte at which `a` and `b`, of one length, differ.
pub(crate) fn first_difference(a: &[u8], b: &[u8]) -> Option<usize> {
    assert_eq!(a.len(), b.len());
    let len = a.len();
    let mut at = 0;
    while len - at >= BLOCK && a[at..at + BLOCK] == b[at..at + BLOCK] {
        at += BLOCK;
    }
    while len - at >= STEP && a[at..at + STEP] == b[at..at + STEP] {
        at += STEP;
    }
    while len - at >= 8 {
        let difference = word(a, at) ^ word(b, at);
        if difference != 0 {
            return Some(at + difference.trailing_zeros() as usize / 8);
        }
        at += 8;
    }
    if at == len {
        return None;
    }
    if len >= 8 {
        // The last word overlaps bytes already found equal.
        let difference = word(a, len - 8) ^ word(b, len - 8);
        return (difference != 0).then(|| len - 8 + difference.trailing_zeros() as usize / 8);
    }
    (at..len).find(|&i| a[i] != b[i])
}

/// The eight bytes at `at`, the first in the lowest bits.
fn word(bytes: &[u8], at: usize) -> u64 {
    let eight = bytes[at..at + 8].try_into().expect("a slice of 8 bytes");
    u64::from_le_bytes(eight)
}

/// Units or bytes looked at together, so that the compiler vectorizes the loop over them.
const LANES: usize = 16;

/// Writes the leading units of `src` that are below `limit`, a power of two, to the front of
/// `dst` as one byte each, and returns how many there are.
pub(crate) fn narrow_prefix(src: &[u16], dst: &mut [u8], limit: u16) -> usize {
    assert!(limit.is_power_of_two() && limit <= 0x100 && dst.len() >= src.len());
    let high = !(limit - 1);
    let mut done = 0;
    let (runs, _) = src.as_chunks::<LANES>();
    for (from, to) in runs.iter().zip(dst.as_chunks_mut::<LANES>().0) {
        if from.iter().fold(0, |any, &unit| any | unit) & high != 0 {
            break;
        }
        for (out, &unit) in to.iter_mut().zip(from) {
            *out = unit as u8;
        }
        done += LANES;
    }
    for (out, &unit) in dst[done..].iter_mut().zip(&src[done..]) {
        if unit >= limit {
            break;
        }
        *out = unit as u8;
        done += 1;
    }
    done
}

/// Writes each byte of `src` to `dst`, of the same length, as the unit of its value.
/// Afterwards all of `dst` is initialized.
pub(crate) fn widen(src: &[u8], dst: &mut [MaybeUninit<u16>]) {
    assert_eq!(src.len(), dst.len());
    for (out, &byte) in dst.iter_mut().zip(src) {
        out.write(u16::from(byte));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Every length to 70 and past two blocks, at every offset within 16, with a difference at
    /// every position. Miri takes fewer offsets.
    #[test]
    fn the_first_difference_is_found_at_every_offset_and_length() {
        let offsets: &[usize] = if cfg!(miri) {
            &[0, 1, 7, 8, 15]
        } else {
            &[0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15]
        };
        for len in (0..=70).chain([127, 128, 129, 255, 256, 257, 300]) {
            for &offset in offsets {
                // Each buffer ends where its text does, so a read past it is out of bounds.
                let a: Box<[u8]> = (0..offset + len).map(|i| i as u8).collect();
                let mut b = a.clone();
                assert_eq!(first_difference(&a[offset..], &b[offset..]), None);
                let step = if cfg!(miri) && len > 16 { 11 } else { 1 };
                for at in (0..len).step_by(step).chain(len.checked_sub(1)) {
                    b[offset + at] ^= 0x80;
                    assert_eq!(first_difference(&a[offset..], &b[offset..]), Some(at));
                    // A later difference does not move the answer.
                    b[offset + len - 1] ^= 1;
                    let first = if at == len - 1 && b[offset + at] == a[offset + at] {
                        None
                    } else {
                        Some(at)
                    };
                    assert_eq!(first_difference(&a[offset..], &b[offset..]), first);
                    b.copy_from_slice(&a);
                }
            }
        }
    }

    #[test]
    fn narrowing_stops_at_the_first_unit_out_of_range() {
        for len in 0..=70usize {
            for limit in [0x80u16, 0x100] {
                for stop in (0..len).chain([usize::MAX]) {
                    for big in [limit, 0x0100, 0x8000, 0xD800, 0xFFFF] {
                        let mut src: Box<[u16]> =
                            (0..len).map(|i| (i as u16 * 7) % limit).collect();
                        if stop < len {
                            src[stop] = big;
                        }
                        let mut dst = vec![0xAAu8; len].into_boxed_slice();
                        let done = narrow_prefix(&src, &mut dst, limit);
                        assert_eq!(done, stop.min(len));
                        for i in 0..done {
                            assert_eq!(u16::from(dst[i]), src[i]);
                        }
                        assert!(dst[done..].iter().all(|&b| b == 0xAA));
                        if cfg!(miri) {
                            break;
                        }
                    }
                }
            }
        }
    }

    #[test]
    fn widening_keeps_each_byte_s_value() {
        for len in 0..=70usize {
            let src: Box<[u8]> = (0..len).map(|i| 250u8.wrapping_add(i as u8)).collect();
            let mut dst = Box::new_uninit_slice(len);
            widen(&src, &mut dst);
            // SAFETY: `widen` initializes every unit.
            let dst = unsafe { dst.assume_init() };
            assert!(src.iter().zip(&dst).all(|(&s, &d)| u16::from(s) == d));
        }
    }
}

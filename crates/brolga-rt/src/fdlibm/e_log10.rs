/* @(#)e_log10.c 1.3 95/01/18 */
/*
 * ====================================================
 * Copyright (C) 1993 by Sun Microsystems, Inc. All rights reserved.
 *
 * Developed at SunSoft, a Sun Microsystems, Inc. business.
 * Permission to use, copy, modify, and distribute this
 * software is freely granted, provided that this notice
 * is preserved.
 * ====================================================
 */

use super::e_log::log;
use super::{hi, lo, with_hi};

const TWO54: f64 = 1.80143985094819840000e+16;
const IVLN10: f64 = 4.34294481903251816668e-01;
const LOG10_2HI: f64 = 3.01029995663611771306e-01;
const LOG10_2LO: f64 = 3.69423907715893078616e-13;
const ZERO: f64 = 0.0;

/// `__ieee754_log10(x)`.
pub fn log10(mut x: f64) -> f64 {
    let mut hx = hi(x);
    let lx = lo(x) as i32;
    let mut k = 0;
    if hx < 0x00100000 {
        if ((hx & 0x7fffffff) | lx) == 0 {
            return -TWO54 / ZERO;
        }
        if hx < 0 {
            return (x - x) / ZERO;
        }
        k -= 54;
        x *= TWO54;
        hx = hi(x);
    }
    if hx >= 0x7ff00000 {
        return x + x;
    }
    k += (hx >> 20) - 1023;
    let i = ((k as u32 & 0x80000000) >> 31) as i32;
    hx = (hx & 0x000fffff) | ((0x3ff - i) << 20);
    let y = f64::from(k + i);
    x = with_hi(x, hx);
    let z = y * LOG10_2LO + IVLN10 * log(x);
    z + y * LOG10_2HI
}

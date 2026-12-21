/* @(#)s_scalbn.c 1.3 95/01/18 */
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

use super::{hi, lo, with_hi};

const TWO54: f64 = 1.80143985094819840000e+16;
const TWOM54: f64 = 5.55111512312578270212e-17;
const HUGE: f64 = 1.0e+300;
const TINY: f64 = 1.0e-300;

/// `scalbn(x, n)`: x * 2^n, computed on the exponent field.
pub(super) fn scalbn(mut x: f64, n: i32) -> f64 {
    let mut hx = hi(x);
    let lx = lo(x) as i32;
    let mut k = (hx & 0x7ff00000) >> 20;
    if k == 0 {
        if (lx | (hx & 0x7fffffff)) == 0 {
            return x;
        }
        x *= TWO54;
        hx = hi(x);
        k = ((hx & 0x7ff00000) >> 20) - 54;
        if n < -50000 {
            return TINY * x;
        }
    }
    if k == 0x7ff {
        return x + x;
    }
    k += n;
    if k > 0x7fe {
        return HUGE * HUGE.copysign(x);
    }
    if k > 0 {
        return with_hi(x, (hx & 0x800fffffu32 as i32) | (k << 20));
    }
    if k <= -54 {
        return if n > 50000 {
            HUGE * HUGE.copysign(x)
        } else {
            TINY * TINY.copysign(x)
        };
    }
    k += 54;
    with_hi(x, (hx & 0x800fffffu32 as i32) | (k << 20)) * TWOM54
}

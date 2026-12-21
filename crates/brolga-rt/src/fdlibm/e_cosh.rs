/* @(#)e_cosh.c 1.3 95/01/18 */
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

use super::e_exp::exp;
use super::s_expm1::expm1;
use super::{hi, lo};

const ONE: f64 = 1.0;
const HALF: f64 = 0.5;
const HUGE: f64 = 1.0e300;

/// `__ieee754_cosh(x)`.
pub fn cosh(x: f64) -> f64 {
    let ix = hi(x) & 0x7fffffff;
    if ix >= 0x7ff00000 {
        return x * x;
    }
    if ix < 0x3fd62e43 {
        let t = expm1(x.abs());
        let w = ONE + t;
        if ix < 0x3c800000 {
            return w;
        }
        return ONE + (t * t) / (w + w);
    }
    if ix < 0x40360000 {
        let t = exp(x.abs());
        return HALF * t + HALF / t;
    }
    if ix < 0x40862E42 {
        return HALF * exp(x.abs());
    }
    let lx = lo(x);
    if ix < 0x408633CE || (ix == 0x408633ce && lx <= 0x8fb9f87d) {
        let w = exp(HALF * x.abs());
        let t = HALF * w;
        return t * w;
    }
    HUGE * HUGE
}

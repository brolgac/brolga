/* @(#)e_sinh.c 1.3 95/01/18 */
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
const SHUGE: f64 = 1.0e307;

/// `__ieee754_sinh(x)`.
pub fn sinh(x: f64) -> f64 {
    let jx = hi(x);
    let ix = jx & 0x7fffffff;
    if ix >= 0x7ff00000 {
        return x + x;
    }
    let h = if jx < 0 { -0.5 } else { 0.5 };
    if ix < 0x40360000 {
        // `shuge + x > one` always holds here; fdlibm tests it to raise inexact.
        if ix < 0x3e300000 {
            return x;
        }
        let t = expm1(x.abs());
        if ix < 0x3ff00000 {
            return h * (2.0 * t - t * t / (t + ONE));
        }
        return h * (t + t / (t + ONE));
    }
    if ix < 0x40862E42 {
        return h * exp(x.abs());
    }
    let lx = lo(x);
    if ix < 0x408633CE || (ix == 0x408633ce && lx <= 0x8fb9f87d) {
        let w = exp(0.5 * x.abs());
        let t = h * w;
        return t * w;
    }
    x * SHUGE
}

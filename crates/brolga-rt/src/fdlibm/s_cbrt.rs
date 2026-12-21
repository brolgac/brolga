/* @(#)s_cbrt.c 1.3 95/01/18 */
/*
 * ====================================================
 * Copyright (C) 1993 by Sun Microsystems, Inc. All rights reserved.
 *
 * Developed at SunSoft, a Sun Microsystems, Inc. business.
 * Permission to use, copy, modify, and distribute this
 * software is freely granted, provided that this notice
 * is preserved.
 * ====================================================
 *
 */

use super::{from_hi, hi, lo, with_hi, with_lo};

const B1: u32 = 715094163;
const B2: u32 = 696219795;
const C: f64 = 5.42857142857142815906e-01;
const D: f64 = -7.05306122448979611050e-01;
const E: f64 = 1.41428571428571436819e+00;
const F: f64 = 1.60714285714285720630e+00;
const G: f64 = 3.57142857142857150787e-01;

/// `cbrt(x)`.
pub fn cbrt(mut x: f64) -> f64 {
    let mut hx = hi(x);
    let sign = hx as u32 & 0x80000000;
    hx ^= sign as i32;
    if hx >= 0x7ff00000 {
        return x + x;
    }
    if (hx as u32 | lo(x)) == 0 {
        return x;
    }
    x = with_hi(x, hx);
    // Rough cbrt to 5 bits.
    let mut t = if hx < 0x00100000 {
        let t = from_hi(0x43500000) * x;
        with_hi(t, (hi(t) / 3) + B2 as i32)
    } else {
        from_hi(hx / 3 + B1 as i32)
    };
    // New cbrt to 23 bits.
    let mut r = t * t / x;
    let mut s = C + r * t;
    t *= G + F / (s + E + D / s);
    // Chopped to 20 bits and made larger than cbrt(x).
    t = with_lo(t, 0);
    t = with_hi(t, hi(t) + 1);
    // One Newton step to 53 bits.
    s = t * t;
    r = x / s;
    let w = t + t;
    r = (r - t) / (w + r);
    t += t * r;
    with_hi(t, (hi(t) as u32 | sign) as i32)
}

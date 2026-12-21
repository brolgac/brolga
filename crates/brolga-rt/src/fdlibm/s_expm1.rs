/* @(#)s_expm1.c 1.5 04/04/22 */
/*
 * ====================================================
 * Copyright (C) 2004 by Sun Microsystems, Inc. All rights reserved.
 *
 * Permission to use, copy, modify, and distribute this
 * software is freely granted, provided that this notice
 * is preserved.
 * ====================================================
 */

use super::{from_hi, hi, lo, with_hi};

const ONE: f64 = 1.0;
const HUGE: f64 = 1.0e+300;
const TINY: f64 = 1.0e-300;
const O_THRESHOLD: f64 = 7.09782712893383973096e+02;
const LN2_HI: f64 = 6.93147180369123816490e-01;
const LN2_LO: f64 = 1.90821492927058770002e-10;
const INVLN2: f64 = 1.44269504088896338700e+00;
const Q1: f64 = -3.33333333333331316428e-02;
const Q2: f64 = 1.58730158725481460165e-03;
const Q3: f64 = -7.93650757867487942473e-05;
const Q4: f64 = 4.00821782732936239552e-06;
const Q5: f64 = -2.01099218183624371326e-07;

/// `expm1(x)`.
pub(super) fn expm1(mut x: f64) -> f64 {
    let mut hx = hi(x) as u32;
    let xsb = hx & 0x80000000;
    hx &= 0x7fffffff;

    if hx >= 0x4043687A {
        if hx >= 0x40862E42 {
            if hx >= 0x7ff00000 {
                if ((hx & 0xfffff) | lo(x)) != 0 {
                    return x + x;
                }
                return if xsb == 0 { x } else { -1.0 };
            }
            if x > O_THRESHOLD {
                return HUGE * HUGE;
            }
        }
        // `x + tiny < 0` always holds here; fdlibm tests it to raise inexact.
        if xsb != 0 {
            return TINY - ONE;
        }
    }

    let k: i32;
    let mut c = 0.0;
    if hx > 0x3fd62e42 {
        let (hi_, lo_);
        if hx < 0x3FF0A2B2 {
            if xsb == 0 {
                hi_ = x - LN2_HI;
                lo_ = LN2_LO;
                k = 1;
            } else {
                hi_ = x + LN2_HI;
                lo_ = -LN2_LO;
                k = -1;
            }
        } else {
            k = (INVLN2 * x + if xsb == 0 { 0.5 } else { -0.5 }) as i32;
            let t = f64::from(k);
            hi_ = x - t * LN2_HI;
            lo_ = t * LN2_LO;
        }
        x = hi_ - lo_;
        c = (hi_ - x) - lo_;
    } else if hx < 0x3c900000 {
        let t = HUGE + x;
        return x - (t - (HUGE + x));
    } else {
        k = 0;
    }

    let hfx = 0.5 * x;
    let hxs = x * hfx;
    let r1 = ONE + hxs * (Q1 + hxs * (Q2 + hxs * (Q3 + hxs * (Q4 + hxs * Q5))));
    let mut t = 3.0 - r1 * hfx;
    let mut e = hxs * ((r1 - t) / (6.0 - x * t));
    if k == 0 {
        return x - (x * e - hxs);
    }
    e = x * (e - c) - c;
    e -= hxs;
    if k == -1 {
        return 0.5 * (x - e) - 0.5;
    }
    if k == 1 {
        return if x < -0.25 {
            -2.0 * (e - (x + 0.5))
        } else {
            ONE + 2.0 * (x - e)
        };
    }
    if k <= -2 || k > 56 {
        let y = ONE - (e - x);
        let y = with_hi(y, hi(y).wrapping_add(k << 20));
        return y - ONE;
    }
    let y = if k < 20 {
        t = from_hi(0x3ff00000 - (0x200000 >> k));
        t - (e - x)
    } else {
        t = from_hi((0x3ff - k) << 20);
        let y = x - (e + t);
        y + ONE
    };
    with_hi(y, hi(y).wrapping_add(k << 20))
}

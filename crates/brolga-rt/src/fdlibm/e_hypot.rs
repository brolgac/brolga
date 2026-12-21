/* @(#)e_hypot.c 1.3 95/01/18 */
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

use super::{from_hi, hi, lo, with_hi};

/// `__ieee754_hypot(x, y)`.
pub fn hypot(x: f64, y: f64) -> f64 {
    let mut ha = hi(x) & 0x7fffffff;
    let mut hb = hi(y) & 0x7fffffff;
    let (mut a, mut b) = if hb > ha {
        std::mem::swap(&mut ha, &mut hb);
        (y, x)
    } else {
        (x, y)
    };
    a = with_hi(a, ha);
    b = with_hi(b, hb);
    if (ha - hb) > 0x3c00000 {
        return a + b;
    }
    let mut k = 0;
    if ha > 0x5f300000 {
        if ha >= 0x7ff00000 {
            let mut w = a + b;
            if ((ha & 0xfffff) as u32 | lo(a)) == 0 {
                w = a;
            }
            if ((hb ^ 0x7ff00000) as u32 | lo(b)) == 0 {
                w = b;
            }
            return w;
        }
        ha -= 0x25800000;
        hb -= 0x25800000;
        k += 600;
        a = with_hi(a, ha);
        b = with_hi(b, hb);
    }
    if hb < 0x20b00000 {
        if hb <= 0x000fffff {
            if (hb as u32 | lo(b)) == 0 {
                return a;
            }
            let t1 = from_hi(0x7fd00000);
            b *= t1;
            a *= t1;
            k -= 1022;
        } else {
            ha += 0x25800000;
            hb += 0x25800000;
            k -= 600;
            a = with_hi(a, ha);
            b = with_hi(b, hb);
        }
    }
    let mut w = a - b;
    if w > b {
        let t1 = from_hi(ha);
        let t2 = a - t1;
        w = (t1 * t1 - (b * (-b) - t2 * (a + t1))).sqrt();
    } else {
        a += a;
        let y1 = from_hi(hb);
        let y2 = b - y1;
        let t1 = from_hi(ha + 0x00100000);
        let t2 = a - t1;
        w = (t1 * y1 - (w * (-w) - (t1 * y2 + t2 * b))).sqrt();
    }
    if k != 0 {
        let t1 = 1.0f64;
        with_hi(t1, hi(t1) + (k << 20)) * w
    } else {
        w
    }
}

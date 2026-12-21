//! A Rust port of fdlibm 5.3 from netlib (`https://www.netlib.org/fdlibm/`), for the
//! `StrictMath` functions whose results the Java API pins to fdlibm's.
//!
//! Each file ports the C file of the same name and keeps its Sun Microsystems notice at the top.
//! The port follows the C operation by operation, including the order of every floating-point
//! operation, so results match fdlibm bit for bit. `LICENSE-FDLIBM` in this crate records the
//! origin and the notices.

#![allow(
    clippy::excessive_precision,
    clippy::approx_constant,
    clippy::eq_op,
    reason = "The constants keep fdlibm's decimal spellings, which round to the intended bits, and `x - x` is fdlibm's way to produce a NaN from an infinity or NaN."
)]

mod e_atan2;
mod e_cosh;
mod e_exp;
mod e_hypot;
mod e_log;
mod e_log10;
mod e_rem_pio2;
mod e_sinh;
mod k_cos;
mod k_rem_pio2;
mod k_sin;
mod k_tan;
mod s_atan;
mod s_cbrt;
mod s_cos;
mod s_expm1;
mod s_log1p;
mod s_scalbn;
mod s_sin;
mod s_tan;
mod s_tanh;

pub use e_atan2::atan2;
pub use e_cosh::cosh;
pub use e_hypot::hypot;
pub use e_log::log;
pub use e_log10::log10;
pub use e_sinh::sinh;
pub use s_cbrt::cbrt;
pub use s_cos::cos;
pub use s_log1p::log1p;
pub use s_sin::sin;
pub use s_tan::tan;
pub use s_tanh::tanh;

/// The high word of `x`, as C's `__HI(x)` reads it.
fn hi(x: f64) -> i32 {
    (x.to_bits() >> 32) as i32
}

/// The low word of `x`, as C's `__LO(x)` reads it.
fn lo(x: f64) -> u32 {
    x.to_bits() as u32
}

/// `x` with its high word replaced, as C's `__HI(x) = h` writes it.
fn with_hi(x: f64, h: i32) -> f64 {
    f64::from_bits((u64::from(h as u32) << 32) | (x.to_bits() & 0xffff_ffff))
}

/// `x` with its low word replaced, as C's `__LO(x) = l` writes it.
fn with_lo(x: f64, l: u32) -> f64 {
    f64::from_bits((x.to_bits() & 0xffff_ffff_0000_0000) | u64::from(l))
}

/// A double whose high word is `h` and whose low word is 0.
fn from_hi(h: i32) -> f64 {
    f64::from_bits(u64::from(h as u32) << 32)
}

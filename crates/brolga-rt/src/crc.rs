//! The CRC of `java.util.zip.CRC32` and `CRC32C` with the processor's instructions, where it has
//! them (x86-64 Linux). `ReflectedCrc.java` holds the definition and does the rest with tables.
//!
//! - Whole 16-byte blocks are folded with carry-less multiplication, for both CRCs. The method is
//!   that of Gopal and others, "Fast CRC Computation for Generic Polynomials Using PCLMULQDQ
//!   Instruction" (Intel, 2009).
//! - SSE4.2 has an instruction that takes the next eight bytes into a register of CRC32C, and of no
//!   other CRC. It does short input, what the folding leaves, and the end of the folding.
//!
//! # Derivation
//!
//! The register is a polynomial over GF(2) of degree below 32, and so is a message, its first
//! bit the highest power. P is the CRC's polynomial, of degree 32. After a message M of n bits, a
//! register R holds `(R·x^n + M·x^32) mod P`. That is `M'·x^32 mod P`, where M' is M with R added
//! to its first 32 bits.
//!
//! Both CRCs are bit-reflected: bit 0 of a value holds its highest power. A 16-byte block loaded
//! into a vector register therefore has bit `i` for x^(127-i). So the low half H holds the high
//! powers, and the block is `A = H·x^64 + L`.
//!
//! **Folding.** Only `M' mod P` matters, so a block that stands D bits before another may be
//! replaced by anything congruent to `A·x^D` and added to the other:
//! `A·x^D ≡ H·(x^(D+64) mod P) + L·(x^D mod P)`. Both products have degree below 96 and fit in one
//! block. A carry-less multiplication of two reflected 64-bit values puts the coefficient of
//! x^(126-k) in bit k, and bit k of a block stands for x^(127-k). The result therefore reads as
//! the product times x, and each constant is taken one power lower to make up for it.
//!
//! **Reduction.** What is left is one block A, and the register is `A·x^32 mod P`, which is
//! `H·(x^96 mod P) + L·x^32`, of degree below 96. Its powers from x^64 up, fewer than 32 of
//! them, are folded once more by `x^64 mod P`, which leaves U of degree below 64.
//!
//! **Barrett reduction.** Let `μ = x^64 div P`, so `x^64 = μ·P + e` with e of degree below 32,
//! and let `Uh = U div x^32`. Then `q = (Uh·μ) div x^32` is `U div P`: with s the remainder of
//! that last division, `q·P = Uh·x^32 + (Uh·e + s·P) div x^32`, and the last term has degree
//! below 32. So `U + q·P` has degree below 32 and is `U mod P`.
//!
//! **CRC32C** needs neither. `A·x^32 mod P` is the register after the 16 bytes of A when it held
//! zero before, which two of its instructions give.

/// The polynomial of `CRC32` (RFC 1952), reflected, without its x^32 term.
const CRC32: u32 = 0xedb8_8320;
/// The polynomial of `CRC32C` (RFC 3720), in the same form.
const CRC32C: u32 = 0x82f6_3b78;

/// Bytes in a block, the least that is folded.
const BLOCK: usize = 16;

/// From this many bytes on, folding is faster for CRC32C than its own instruction.
#[cfg(all(target_arch = "x86_64", target_os = "linux"))]
const LONG_FOR_CRC32C: usize = 128;

/// What the multiplications need for one polynomial. A remainder of degree below 32 sits in the
/// upper half of its 64-bit operand.
#[cfg(all(target_arch = "x86_64", target_os = "linux"))]
struct Constants {
    /// Folds a block 64 bytes ahead: for its low half, then for its high half.
    by_four: [u64; 2],
    /// Folds a block 16 bytes ahead.
    by_one: [u64; 2],
    /// x^96 and x^64 mod P, for the reduction.
    x96: u64,
    x64: u64,
    /// μ and P with all 33 coefficients, bit 0 for x^32.
    mu: u64,
    p: u64,
}

/// `x^n mod P`, reflected. One step multiplies by x: the shift moves every power up, and a power
/// that reaches x^32 is replaced by the rest of P.
#[cfg(all(target_arch = "x86_64", target_os = "linux"))]
const fn power_of_x(n: u32, polynomial: u32) -> u64 {
    // Bit 31 is x^0.
    let mut register: u32 = 1 << 31;
    let mut step = 0;
    while step < n {
        let out = register & 1 != 0;
        register >>= 1;
        if out {
            register ^= polynomial;
        }
        step += 1;
    }
    (register as u64) << 32
}

/// `x^64 div P`, bit 0 for x^32. It is long division by the steps of [`power_of_x`]: P is
/// taken away at step t when a power reaches x^32, which puts x^(64-t) in the quotient.
#[cfg(all(target_arch = "x86_64", target_os = "linux"))]
const fn quotient_of_x64(polynomial: u32) -> u64 {
    let mut register: u32 = 1 << 31;
    let mut quotient = 0u64;
    let mut step = 1;
    while step <= 64 {
        let out = register & 1 != 0;
        register >>= 1;
        if out {
            register ^= polynomial;
            quotient |= 1 << (step - 32);
        }
        step += 1;
    }
    quotient
}

#[cfg(all(target_arch = "x86_64", target_os = "linux"))]
const fn constants(polynomial: u32) -> Constants {
    // `A·x^D` takes x^(D+64) for the low half and x^D for the high half, each one power lower.
    Constants {
        by_four: [
            power_of_x(512 + 64 - 1, polynomial),
            power_of_x(512 - 1, polynomial),
        ],
        by_one: [
            power_of_x(128 + 64 - 1, polynomial),
            power_of_x(128 - 1, polynomial),
        ],
        x96: power_of_x(96 - 1, polynomial),
        x64: power_of_x(64 - 1, polynomial),
        mu: quotient_of_x64(polynomial),
        p: (polynomial as u64) << 1 | 1,
    }
}

#[cfg(all(target_arch = "x86_64", target_os = "linux"))]
mod instructions {
    use std::arch::x86_64::{
        __cpuid, __m128i, _mm_clmulepi64_si128, _mm_crc32_u8, _mm_crc32_u64, _mm_cvtsi32_si128,
        _mm_cvtsi128_si32, _mm_cvtsi128_si64, _mm_loadu_si128, _mm_set_epi64x, _mm_slli_epi64,
        _mm_slli_si128, _mm_srli_si128, _mm_xor_si128,
    };

    use std::{
        hint::black_box,
        sync::atomic::{AtomicU8, Ordering},
    };

    use super::{BLOCK, Constants, LONG_FOR_CRC32C};

    /// Whether the processor has PCLMULQDQ and SSE4.2. The first call asks, and the answer is kept.
    ///
    /// The processor is asked here because `is_x86_feature_detected!` looks up every feature,
    /// which adds 2 KB to a program.
    pub(super) fn usable() -> bool {
        const UNKNOWN: u8 = 0;
        const NO: u8 = 1;
        const YES: u8 = 2;
        static ANSWER: AtomicU8 = AtomicU8::new(UNKNOWN);
        match ANSWER.load(Ordering::Relaxed) {
            UNKNOWN => {
                // Leaf 1 of CPUID has PCLMULQDQ in bit 1 of ECX and SSE4.2 in bit 20. Miri cannot
                // ask, and has the instructions when it is told that the target does.
                let yes = if cfg!(miri) {
                    cfg!(all(target_feature = "pclmulqdq", target_feature = "sse4.2"))
                } else {
                    const BOTH: u32 = 1 << 1 | 1 << 20;
                    __cpuid(1).ecx & BOTH == BOTH
                };
                // A test build can be told to act as on a processor without them.
                #[cfg(debug_assertions)]
                let yes =
                    yes && crate::privilege::own_variable("JRT_NO_CRC_INSTRUCTIONS").is_none();
                ANSWER.store(if yes { YES } else { NO }, Ordering::Relaxed);
                yes
            }
            answer => answer == YES,
        }
    }

    #[inline(always)]
    fn load(block: &[u8; BLOCK]) -> __m128i {
        // SAFETY: Every x86-64 CPU has SSE2. `block` is 16 readable bytes, and this load needs
        // no alignment.
        unsafe { _mm_loadu_si128(block.as_ptr().cast()) }
    }

    #[inline]
    #[target_feature(enable = "pclmulqdq")]
    fn pair(values: [u64; 2]) -> __m128i {
        _mm_set_epi64x(values[1].cast_signed(), values[0].cast_signed())
    }

    /// The block `a`, carried forward by the distance of `by` and added to `next`.
    #[inline]
    #[target_feature(enable = "pclmulqdq")]
    fn fold(a: __m128i, by: __m128i, next: __m128i) -> __m128i {
        let low = _mm_clmulepi64_si128::<0x00>(a, by);
        let high = _mm_clmulepi64_si128::<0x11>(a, by);
        _mm_xor_si128(_mm_xor_si128(low, high), next)
    }

    // Both functions hide from the compiler which constants they get. It would copy those it knows
    // into a section that the linker keeps whole, also in a program without checksums.

    /// The register of any of the CRCs after `first` and then `rest`.
    #[target_feature(enable = "pclmulqdq")]
    pub(super) fn after_blocks(
        constants: &Constants,
        register: u32,
        first: &[u8; BLOCK],
        rest: &[[u8; BLOCK]],
    ) -> u32 {
        let constants = black_box(constants);
        reduce(constants, folded(constants, register, first, rest))
    }

    /// The register of CRC32C after `bytes`.
    #[target_feature(enable = "pclmulqdq,sse4.2")]
    pub(super) fn after_crc32c(constants: &Constants, register: u32, bytes: &[u8]) -> u32 {
        let mut register = u64::from(register);
        let mut rest = bytes;
        let (blocks, tail) = bytes.as_chunks::<BLOCK>();
        if bytes.len() >= LONG_FOR_CRC32C
            && let Some((first, others)) = blocks.split_first()
        {
            let a = folded(black_box(constants), register as u32, first, others);
            register = _mm_crc32_u64(0, _mm_cvtsi128_si64(a).cast_unsigned());
            let high = _mm_cvtsi128_si64(_mm_srli_si128::<8>(a)).cast_unsigned();
            register = _mm_crc32_u64(register, high);
            rest = tail;
        }
        let (words, bytes) = rest.as_chunks::<8>();
        for word in words {
            register = _mm_crc32_u64(register, u64::from_le_bytes(*word));
        }
        // The instruction leaves the upper half zero.
        let mut register = register as u32;
        for byte in bytes {
            register = _mm_crc32_u8(register, *byte);
        }
        register
    }

    /// One block that is congruent to `first` and then `rest`, with `register` added to them.
    #[target_feature(enable = "pclmulqdq")]
    fn folded(
        constants: &Constants,
        register: u32,
        first: &[u8; BLOCK],
        rest: &[[u8; BLOCK]],
    ) -> __m128i {
        let by_one = pair(constants.by_one);
        let start = _mm_cvtsi32_si128(register.cast_signed());
        let mut a = _mm_xor_si128(load(first), start);
        let mut rest = rest;
        // Four blocks side by side, each carried to the one 64 bytes on, so that the
        // multiplications do not wait for one another.
        if let Some((head, tail)) = rest.split_first_chunk::<3>() {
            let by_four = pair(constants.by_four);
            let mut lanes = [a, load(&head[0]), load(&head[1]), load(&head[2])];
            let (groups, left) = tail.as_chunks::<4>();
            for group in groups {
                for (lane, block) in lanes.iter_mut().zip(group) {
                    *lane = fold(*lane, by_four, load(block));
                }
            }
            a = lanes[0];
            for lane in &lanes[1..] {
                a = fold(a, by_one, *lane);
            }
            rest = left;
        }
        for block in rest {
            a = fold(a, by_one, load(block));
        }
        a
    }

    /// `A·x^32 mod P` (see the module's derivation).
    #[inline]
    #[target_feature(enable = "pclmulqdq")]
    fn reduce(constants: &Constants, a: __m128i) -> u32 {
        // H·(x^96 mod P) + L·x^32. L moves down to the low half and then up by 32 bits.
        let low_times = _mm_slli_si128::<4>(_mm_srli_si128::<8>(a));
        let t = _mm_xor_si128(
            _mm_clmulepi64_si128::<0x00>(a, pair([constants.x96, 0])),
            low_times,
        );
        // The powers from x^64 up are in the low half of `t`, and U in the high half of the sum.
        let u = _mm_xor_si128(_mm_clmulepi64_si128::<0x00>(t, pair([constants.x64, 0])), t);
        let u = _mm_srli_si128::<8>(u);
        // Uh is the low half of U. Here bit i of an operand of degree below 32 is x^(31-i) and
        // bit i of μ and P is x^(32-i), so bit k of a product is x^(63-k), as in U. An operand
        // moved up by 32 bits moves the product up with it, which does without masks: a mask
        // would be a constant in every program.
        let uh = _mm_slli_epi64::<32>(u);
        // The low half of this is q, moved up by 32 bits.
        let q = _mm_clmulepi64_si128::<0x00>(uh, pair([constants.mu, 0]));
        // The powers below x^32 of q·P are the low 32 bits of the high half of this.
        let qp = _mm_clmulepi64_si128::<0x00>(q, pair([constants.p, 0]));
        let low_powers = _mm_xor_si128(_mm_srli_si128::<8>(qp), _mm_srli_si128::<4>(u));
        _mm_cvtsi128_si32(low_powers).cast_unsigned()
    }
}

/// The register after the leading bytes that the instructions take, and how many those are: all of
/// them for CRC32C, and whole blocks of [`BLOCK`] bytes otherwise. It takes none without the
/// instructions.
pub(crate) fn fold(register: u32, polynomial: u32, bytes: &[u8]) -> (u32, usize) {
    // No panic here or below in a release build: its location would be in every program.
    debug_assert!(
        matches!(polynomial, CRC32 | CRC32C),
        "the library has two CRCs"
    );
    #[cfg(all(target_arch = "x86_64", target_os = "linux"))]
    {
        static FOR_CRC32: Constants = constants(CRC32);
        static FOR_CRC32C: Constants = constants(CRC32C);
        if instructions::usable() {
            if polynomial == CRC32C {
                // SAFETY: The processor has PCLMULQDQ and SSE4.2.
                let register = unsafe { instructions::after_crc32c(&FOR_CRC32C, register, bytes) };
                return (register, bytes.len());
            }
            let (blocks, _) = bytes.as_chunks::<BLOCK>();
            if let Some((first, rest)) = blocks.split_first() {
                // SAFETY: The processor has PCLMULQDQ.
                let register =
                    unsafe { instructions::after_blocks(&FOR_CRC32, register, first, rest) };
                return (register, blocks.len() * BLOCK);
            }
        }
    }
    #[cfg(not(all(target_arch = "x86_64", target_os = "linux")))]
    let _ = (polynomial, bytes, BLOCK);
    (register, 0)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The definition, one bit at a time.
    fn by_bits(mut register: u32, polynomial: u32, bytes: &[u8]) -> u32 {
        for &byte in bytes {
            register ^= u32::from(byte);
            for _ in 0..8 {
                let out = register & 1 != 0;
                register >>= 1;
                if out {
                    register ^= polynomial;
                }
            }
        }
        register
    }

    fn folds(polynomial: u32) {
        #[cfg(all(target_arch = "x86_64", target_os = "linux"))]
        let taking = instructions::usable();
        #[cfg(not(all(target_arch = "x86_64", target_os = "linux")))]
        let taking = false;
        // Miri takes the lengths and offsets on both sides of each boundary.
        let lengths = (0..=600).filter(|n: &usize| {
            !cfg!(miri) || [0, 1, 7, 8, 15, 16, 17, 63, 64, 65, 127, 128, 129, 143, 600].contains(n)
        });
        for len in lengths {
            for offset in (0..16).filter(|o| !cfg!(miri) || [0, 1, 15].contains(o)) {
                // The range ends where its allocation does.
                let buffer: Box<[u8]> = (0..offset + len)
                    .map(|i| (i.wrapping_mul(2_654_435_761) >> 11) as u8)
                    .collect();
                let bytes = &buffer[offset..];
                let starts = [u32::MAX, 0x1234_5678, 0, 1, 0x8000_0000];
                let starts = &starts[..if cfg!(miri) { 2 } else { starts.len() }];
                for &start in starts {
                    let (register, taken) = fold(start, polynomial, bytes);
                    let expected = match polynomial {
                        _ if !taking => 0,
                        CRC32C => len,
                        _ => len / 16 * 16,
                    };
                    assert_eq!(taken, expected, "length {len} offset {offset}");
                    assert_eq!(
                        register,
                        by_bits(start, polynomial, &bytes[..taken]),
                        "length {len} offset {offset} start {start:#x}"
                    );
                }
            }
        }
    }

    /// The variable is cached on first use, so it is set for a process of its own.
    #[cfg(debug_assertions)]
    #[test]
    #[cfg_attr(miri, ignore = "starts a process")]
    fn a_test_build_can_be_told_to_take_nothing() {
        const CHILD: &str = "BROLGA_TEST_NO_CRC_INSTRUCTIONS_CHILD";
        if std::env::var_os(CHILD).is_some() {
            assert_eq!(fold(7, CRC32, &[1; 64]), (7, 0));
            assert_eq!(fold(7, CRC32C, &[1; 64]), (7, 0));
            std::process::exit(0);
        }
        let status = std::process::Command::new(std::env::current_exe().expect("a test binary"))
            .args([
                "--exact",
                "crc::tests::a_test_build_can_be_told_to_take_nothing",
            ])
            .env(CHILD, "1")
            .env("JRT_NO_CRC_INSTRUCTIONS", "1")
            .status()
            .expect("the test binary starts");
        assert!(status.success());
    }

    /// Asks the standard library, which only a test may link.
    #[cfg(all(target_arch = "x86_64", target_os = "linux"))]
    #[test]
    #[cfg_attr(miri, ignore = "Miri has no CPUID")]
    fn the_processor_is_asked_for_the_right_instructions() {
        assert_eq!(
            instructions::usable(),
            std::arch::is_x86_feature_detected!("pclmulqdq")
                && std::arch::is_x86_feature_detected!("sse4.2")
        );
    }

    #[test]
    fn the_instructions_give_the_crc32_of_the_definition() {
        folds(CRC32);
    }

    #[test]
    fn the_instructions_give_the_crc32c_of_the_definition() {
        folds(CRC32C);
    }
}

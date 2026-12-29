//! A differential fuzzer: generated Java programs, run on the JVM and through brolgac.

pub mod driver;
pub mod program;
pub mod progress;
pub mod rng;
pub mod shrink;
pub mod threads;
pub mod tree;

pub use program::{Coverage, GENERATOR_VERSION, Program, Size, generate};
pub use threads::{THREADS_VERSION, ThreadSize, generate_threads};

pub mod nullflow;

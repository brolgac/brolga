//! `brolga-fuzz run --brolgac BIN --stdlib DIR [--out DIR] [--from S] [--seeds N] [--jobs J]
//!                  [--minutes M] [--small] [--shrink] [--shrink-evals N] [--shrink-minutes M]
//!                  [--brolgac-arg ARG]... [--threads] [--gc-stress N]`
//!   runs seeds on the JVM and through brolgac with the optimizer on and off. Under the output
//!   folder it writes `summary.txt` after every batch, `findings.tsv` with a line per failing
//!   seed, and `failures/<seed>/`. Run again with the same folder, it skips finished seeds. A
//!   folder only resumes with the same compiler binary and standard library folder.
//!   `--minutes` stops starting batches after that many minutes. A failing seed's runs repeat
//!   once; a side whose second run differs makes it `nondeterministic`, still a finding.
//!
//!   `--threads` runs programs with threads (see `threads.rs`) with their own seeds, version and
//!   folder identity. Each runs five times on the JVM, which must print one output every time,
//!   and the compiled program gets a 16 MB heap against the JVM's 64 MB. `--gc-stress N` sets
//!   `JRT_GC_STRESS=N` for the compiled program.
//!
//! `brolga-fuzz emit [--out DIR] [--from S] [--seeds N] [--small] [--threads]` writes the
//! programs only.
//!
//! `brolga-fuzz jvmcheck [--out DIR] [--from S] [--seeds N] [--jobs J] [--small] [--threads]`
//!   compiles the programs with javac and runs each on the JVM as `run` would, with no compiled
//!   program. It prints the seeds whose runs differ and exits 1 if there are any.
//!
//! `brolga-fuzz emit --null-safety [--safe]` emits marked programs for the null checker.
//! With `--safe`, every use is guarded and every program must be accepted.
//!
//! `brolga-fuzz version` prints the generator version.
//!
//! The output folder defaults to `reports/fuzz/seeds-<from>-<n>`.

use std::path::PathBuf;
use std::time::Duration;

use brolga_fuzz::driver::{Config, Mode, jvm_check, run_seeds};
use brolga_fuzz::{
    GENERATOR_VERSION, Size, THREADS_VERSION, ThreadSize, generate, generate_threads,
};

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let value = |name: &str| -> Option<String> {
        args.iter().position(|a| a == name).map(|i| {
            args.get(i + 1)
                .unwrap_or_else(|| panic!("{name} needs a value"))
                .clone()
        })
    };
    let flag = |name: &str| args.iter().any(|a| a == name);
    let num = |name: &str, default: u64| -> u64 {
        value(name).map_or(default, |v| {
            v.parse()
                .unwrap_or_else(|_| panic!("{name} takes a number"))
        })
    };
    let from = num("--from", 0);
    let count = num("--seeds", num("--count", 10));
    let out = value("--out").map_or_else(
        || PathBuf::from(format!("reports/fuzz/seeds-{from}-{count}")),
        PathBuf::from,
    );
    let small = flag("--small");
    if flag("--null-safety") {
        assert_eq!(
            args.first().map(String::as_str),
            Some("emit"),
            "--null-safety currently emits programs for the acceptance oracle"
        );
        for seed in from..from.checked_add(count).expect("seed range fits") {
            let dir = out.join(format!("f{seed}"));
            std::fs::create_dir_all(&dir).expect("create a program folder");
            std::fs::write(
                dir.join("Main.java"),
                if flag("--safe") {
                    brolga_fuzz::nullflow::generate_safe(seed)
                } else {
                    brolga_fuzz::nullflow::generate(seed)
                },
            )
            .expect("write a program");
            for (name, text) in brolga_fuzz::nullflow::SUPPORT {
                let path = dir.join(name);
                std::fs::create_dir_all(path.parent().expect("a package folder"))
                    .expect("create a package folder");
                std::fs::write(path, text).expect("write a support class");
            }
        }
        return;
    }
    let mode = if flag("--threads") {
        Mode::Threads
    } else {
        Mode::Single
    };
    match args.first().map(String::as_str) {
        Some("version") => match mode {
            Mode::Single => println!("{GENERATOR_VERSION}"),
            Mode::Threads => println!("threads {THREADS_VERSION}"),
        },
        Some("emit") => {
            let end = from
                .checked_add(count)
                .expect("--from and --seeds run past u64::MAX");
            for seed in from..end {
                let pkg = format!("f{seed}");
                let p = match mode {
                    Mode::Single => generate(
                        seed,
                        &if small { Size::small() } else { Size::full() },
                        Some(&pkg),
                    ),
                    Mode::Threads => generate_threads(
                        seed,
                        &if small {
                            ThreadSize::small()
                        } else {
                            ThreadSize::full()
                        },
                        Some(&pkg),
                    ),
                };
                let dir = out.join(&pkg);
                std::fs::create_dir_all(&dir).expect("create a program folder");
                std::fs::write(dir.join("Main.java"), p.source()).expect("write a program");
            }
        }
        Some("run" | "jvmcheck") => {
            let is_check = args.first().map(String::as_str) == Some("jvmcheck");
            let cfg = Config {
                brolgac: value("--brolgac").map_or_else(
                    || {
                        assert!(is_check, "--brolgac is required");
                        PathBuf::new()
                    },
                    PathBuf::from,
                ),
                stdlib: value("--stdlib").map_or_else(
                    || {
                        assert!(is_check, "--stdlib is required");
                        PathBuf::new()
                    },
                    PathBuf::from,
                ),
                out: out.clone(),
                from,
                count,
                jobs: num("--jobs", 4) as usize,
                small,
                deadline: value("--minutes").map(|m| {
                    let m: f64 = m.parse().expect("--minutes takes a number");
                    Duration::from_secs_f64(60.0 * m)
                }),
                shrink: flag("--shrink"),
                shrink_evals: num("--shrink-evals", 400) as usize,
                shrink_time: Duration::from_secs(60 * num("--shrink-minutes", 10)),
                run_timeout: Duration::from_secs(10),
                compile_timeout: Duration::from_secs(120),
                memory: 4 << 30,
                mode,
                gc_stress: value("--gc-stress").map(|v| {
                    v.parse()
                        .unwrap_or_else(|_| panic!("--gc-stress takes a number"))
                }),
                brolgac_args: args
                    .iter()
                    .enumerate()
                    .filter(|(_, a)| *a == "--brolgac-arg")
                    .map(|(i, _)| {
                        args.get(i + 1)
                            .expect("--brolgac-arg needs a value")
                            .clone()
                    })
                    .collect(),
            };
            if is_check {
                let bad = jvm_check(&cfg);
                for (seed, failures) in &bad {
                    let labels: Vec<String> = failures.iter().map(|f| f.label()).collect();
                    println!("{seed} {}", labels.join("; "));
                }
                println!(
                    "{} of {count} seeds from {from} fail the JVM check",
                    bad.len()
                );
                std::process::exit(i32::from(!bad.is_empty()));
            }
            let r = run_seeds(&cfg);
            let stop = if r.stopped_at_deadline {
                ", stopped at the deadline"
            } else {
                ""
            };
            println!(
                "generator {}: {} programs now{stop}; {} in the folder, {} failing; {}",
                match mode {
                    Mode::Single => GENERATOR_VERSION.to_string(),
                    Mode::Threads => format!("threads {THREADS_VERSION}"),
                },
                r.programs_now,
                r.total.programs,
                r.total.failing_seeds.len(),
                out.join("summary.txt").display()
            );
        }
        _ => {
            eprintln!("usage: brolga-fuzz run|emit ... (see the source's header)");
            std::process::exit(2);
        }
    }
}

//! What a run has finished, kept on disk so that a killed or stopped run resumes where it left
//! off. Under the output folder:
//!
//! - `run.txt` names the generator, the program size, the brolgac arguments and a digest of the
//!   compiler and its standard library. A resumed run must match it, so one folder never mixes
//!   two kinds of run.
//! - `batches/<first>-<end>.txt` holds the totals of one finished batch. A restart skips its seeds.
//! - `findings.tsv` has one line per failing seed, appended as each one finishes.
//! - `.lock` keeps a second driver out of the folder.

use std::collections::BTreeMap;
use std::fmt::Write as _;
use std::fs;
use std::io::Write as _;
use std::os::fd::AsRawFd;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

const FINDINGS_HEADER: &str = "seed\tgenerator\tsize\tlabels\n";

/// Totals over finished batches.
#[derive(Default, Debug, PartialEq)]
pub struct Summary {
    pub programs: u64,
    /// Seconds the workers spent on these batches.
    pub seconds: f64,
    /// Finished seeds as sorted ranges `first..end`.
    pub seeds: Vec<(u64, u64)>,
    pub failures: BTreeMap<String, u64>,
    /// For each tag, the programs that contain it and its occurrences.
    pub tags: BTreeMap<String, (u64, u64)>,
    pub failing_seeds: Vec<(u64, String)>,
}

impl Summary {
    /// Adds `other`'s totals and seed ranges.
    pub fn add(&mut self, other: Summary) {
        self.programs += other.programs;
        self.seconds += other.seconds;
        self.seeds.extend(other.seeds);
        self.seeds.sort_unstable();
        for (kind, n) in other.failures {
            *self.failures.entry(kind).or_insert(0) += n;
        }
        for (tag, (p, n)) in other.tags {
            let e = self.tags.entry(tag).or_insert((0, 0));
            e.0 += p;
            e.1 += n;
        }
        self.failing_seeds.extend(other.failing_seeds);
        self.failing_seeds.sort();
    }

    /// The finished seeds with adjacent ranges joined.
    pub fn joined_seeds(&self) -> Vec<(u64, u64)> {
        let mut joined: Vec<(u64, u64)> = Vec::new();
        for &(first, end) in &self.seeds {
            match joined.last_mut() {
                Some(last) if last.1 == first => last.1 = end,
                _ => joined.push((first, end)),
            }
        }
        joined
    }

    /// The batch file text for a batch's totals.
    fn to_record(&self) -> String {
        let [(first, end)] = self.seeds[..] else {
            panic!("a batch is one seed range: {:?}", self.seeds);
        };
        let mut t = String::new();
        writeln!(t, "seeds {first} {end}").expect("a String accepts writes");
        writeln!(t, "seconds {}", self.seconds).expect("a String accepts writes");
        writeln!(t, "programs {}", self.programs).expect("a String accepts writes");
        for (kind, n) in &self.failures {
            writeln!(t, "failure {kind} {n}").expect("a String accepts writes");
        }
        for (tag, (p, n)) in &self.tags {
            writeln!(t, "tag {tag} {p} {n}").expect("a String accepts writes");
        }
        for (seed, labels) in &self.failing_seeds {
            writeln!(t, "failing {seed} {labels}").expect("a String accepts writes");
        }
        t
    }

    /// Reads what [`Summary::to_record`] wrote. The driver writes these files, so anything else
    /// in one is a broken folder.
    fn from_record(text: &str, path: &Path) -> Summary {
        let bad = |line: &str| -> ! { panic!("{}: unreadable line {line:?}", path.display()) };
        let num = |s: Option<&str>, line: &str| -> u64 {
            s.and_then(|s| s.parse().ok()).unwrap_or_else(|| bad(line))
        };
        let mut s = Summary::default();
        for line in text.lines() {
            let mut words = line.splitn(2, ' ');
            let key = words.next().unwrap_or_else(|| bad(line));
            let rest = words.next().unwrap_or_else(|| bad(line));
            let mut parts = rest.split(' ');
            match key {
                "seeds" => s
                    .seeds
                    .push((num(parts.next(), line), num(parts.next(), line))),
                "seconds" => s.seconds = rest.parse().unwrap_or_else(|_| bad(line)),
                "programs" => s.programs = num(Some(rest), line),
                "failure" => {
                    let kind = parts.next().unwrap_or_else(|| bad(line)).to_owned();
                    s.failures.insert(kind, num(parts.next(), line));
                }
                "tag" => {
                    let tag = parts.next().unwrap_or_else(|| bad(line)).to_owned();
                    let p = num(parts.next(), line);
                    s.tags.insert(tag, (p, num(parts.next(), line)));
                }
                "failing" => {
                    let (seed, labels) = rest.split_once(' ').unwrap_or_else(|| bad(line));
                    s.failing_seeds
                        .push((num(Some(seed), line), labels.to_owned()));
                }
                _ => bad(line),
            }
        }
        if s.seeds.len() != 1 {
            bad("seeds");
        }
        s
    }

    fn contains(&self, seed: u64) -> bool {
        self.seeds
            .iter()
            .any(|&(first, end)| first <= seed && seed < end)
    }
}

/// The next batch to run at or after `start` and before `end`: at most `batch` seeds in a row,
/// none of them in `done`, which is sorted.
pub fn next_batch(start: u64, end: u64, batch: u64, done: &[(u64, u64)]) -> Option<(u64, u64)> {
    let mut first = start;
    for &(a, b) in done {
        if a <= first && first < b {
            first = b;
        }
    }
    if first >= end {
        return None;
    }
    let mut last = first.saturating_add(batch).min(end);
    if let Some(&(a, _)) = done.iter().find(|&&(a, _)| a > first) {
        last = last.min(a);
    }
    Some((first, last))
}

/// The exclusive `flock` on a folder's lock file.
///
/// The lock belongs to the open file, which a forked child shares until it calls `exec`, so
/// closing our descriptor alone could leave the folder locked. Dropping this unlocks it. A
/// killed driver runs no drop, and its lock goes when the last descriptor closes.
struct Lock(fs::File);

impl Lock {
    /// `None` when another driver holds the lock.
    fn take(file: fs::File) -> Option<Lock> {
        // SAFETY: `flock` reads only the descriptor, which `file` keeps open.
        let locked = unsafe { libc::flock(file.as_raw_fd(), libc::LOCK_EX | libc::LOCK_NB) };
        (locked == 0).then(|| Lock(file))
    }
}

impl Drop for Lock {
    fn drop(&mut self) {
        // SAFETY: `flock` reads only the descriptor, which `self.0` keeps open.
        let unlocked = unsafe { libc::flock(self.0.as_raw_fd(), libc::LOCK_UN) };
        assert_eq!(unlocked, 0, "unlocking a held lock file succeeds");
    }
}

/// An output folder held by this driver.
pub struct Folder {
    out: PathBuf,
    /// Held for the folder's lifetime.
    _lock: Lock,
    findings: Mutex<fs::File>,
    generator: u32,
    size: &'static str,
}

impl Folder {
    /// Takes the folder, checks that `identity` matches the run that started it, and returns
    /// the totals of the batches it finished. `findings.tsv` keeps only seeds of finished
    /// batches, because the others run again. The work folder of a killed run is removed.
    pub fn open(out: &Path, identity: &str, generator: u32, size: &'static str) -> (Self, Summary) {
        fs::create_dir_all(out.join("batches")).expect("create the batches folder");
        let file = fs::File::create(out.join(".lock")).expect("create the lock file");
        let lock = Lock::take(file)
            .unwrap_or_else(|| panic!("another brolga-fuzz is running in {}", out.display()));

        let run = out.join("run.txt");
        match fs::read_to_string(&run) {
            Ok(text) => assert!(
                text == identity,
                "{} was started by another kind of run; use a new --out.\nfolder:\n{text}this run:\n{identity}",
                out.display()
            ),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => {
                fs::write(&run, identity).expect("write run.txt");
            }
            Err(e) => panic!("read {}: {e}", run.display()),
        }

        let mut done = Summary::default();
        for entry in fs::read_dir(out.join("batches")).expect("read the batches folder") {
            let path = entry.expect("read a batch entry").path();
            if path.extension().is_some_and(|e| e == "txt") {
                let text = fs::read_to_string(&path).expect("read a batch file");
                done.add(Summary::from_record(&text, &path));
            }
        }

        let findings_path = out.join("findings.tsv");
        let kept: String = match fs::read_to_string(&findings_path) {
            Ok(text) => text
                .lines()
                .skip(1)
                .filter(|line| {
                    let seed = line.split('\t').next().and_then(|s| s.parse().ok());
                    seed.is_some_and(|seed| done.contains(seed))
                })
                .map(|line| format!("{line}\n"))
                .collect(),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => String::new(),
            Err(e) => panic!("read {}: {e}", findings_path.display()),
        };
        fs::write(&findings_path, format!("{FINDINGS_HEADER}{kept}")).expect("write findings.tsv");
        let findings = fs::OpenOptions::new()
            .append(true)
            .open(&findings_path)
            .expect("open findings.tsv");

        let work = out.join("work");
        if work.exists() {
            fs::remove_dir_all(&work).expect("remove the work folder of an earlier run");
        }
        fs::create_dir_all(&work).expect("create the work folder");

        let folder = Folder {
            out: out.to_owned(),
            _lock: lock,
            findings: Mutex::new(findings),
            generator,
            size,
        };
        (folder, done)
    }

    /// Appends a failing seed to `findings.tsv`.
    pub fn finding(&self, seed: u64, labels: &[String]) {
        // A compiler message is outside text; a tab or newline in it would break the columns.
        let labels: Vec<String> = labels
            .iter()
            .map(|l| l.replace(['\t', '\n', '\r'], " "))
            .collect();
        let line = format!(
            "{seed}\t{}\t{}\t{}\n",
            self.generator,
            self.size,
            labels.join("; ")
        );
        let mut file = self.findings.lock().expect("findings lock");
        file.write_all(line.as_bytes())
            .expect("append to findings.tsv");
        file.flush().expect("flush findings.tsv");
    }

    /// Records a finished batch. The file appears whole or not at all, so a kill never leaves
    /// a batch half recorded.
    pub fn finish_batch(&self, batch: &Summary) {
        let [(first, end)] = batch.seeds[..] else {
            panic!("a batch is one seed range: {:?}", batch.seeds);
        };
        let dir = self.out.join("batches");
        let tmp = dir.join(format!("{first}-{end}.tmp"));
        fs::write(&tmp, batch.to_record()).expect("write a batch file");
        fs::rename(&tmp, dir.join(format!("{first}-{end}.txt"))).expect("rename a batch file");
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn batch(first: u64, end: u64, failing: &[(u64, &str)]) -> Summary {
        Summary {
            programs: end - first,
            seconds: 1.5,
            seeds: vec![(first, end)],
            failures: failing.iter().map(|_| ("differs".to_owned(), 1)).collect(),
            tags: [("gen-a".to_owned(), (end - first, 7))].into(),
            failing_seeds: failing.iter().map(|&(s, l)| (s, l.to_owned())).collect(),
        }
    }

    #[test]
    fn a_batch_record_reads_back() {
        let b = batch(64, 128, &[(70, "trapped-on: cast in jm_f x; differs-off")]);
        assert_eq!(Summary::from_record(&b.to_record(), Path::new("b")), b);
    }

    #[test]
    fn batches_skip_finished_seeds() {
        let done = [(0, 64), (100, 110)];
        assert_eq!(next_batch(0, 200, 64, &done), Some((64, 100)));
        assert_eq!(next_batch(100, 200, 64, &done), Some((110, 174)));
        assert_eq!(next_batch(0, 64, 64, &done), None);
        assert_eq!(next_batch(0, 105, 64, &done), Some((64, 100)));
        assert_eq!(
            next_batch(64, 105, 64, &[(0, 64), (64, 100), (100, 110)]),
            None
        );
    }

    #[test]
    fn batches_near_the_top_of_the_seed_range_do_not_overflow() {
        assert_eq!(
            next_batch(u64::MAX - 10, u64::MAX, 64, &[]),
            Some((u64::MAX - 10, u64::MAX))
        );
    }

    #[test]
    fn a_restart_keeps_finished_batches_and_their_findings_only() {
        let dir = tempfile::tempdir().unwrap();
        let out = dir.path();
        {
            let (folder, done) = Folder::open(out, "generator 11\n", 11, "full");
            assert_eq!(done, Summary::default());
            folder.finish_batch(&batch(0, 64, &[(3, "differs-on")]));
            folder.finding(3, &["differs-on".to_owned()]);
            folder.finding(70, &["panic-on at x.rs:1:1\twith a tab".to_owned()]);
            fs::create_dir_all(out.join("work/batch-64")).unwrap();
        }
        let (folder, done) = Folder::open(out, "generator 11\n", 11, "full");
        assert_eq!(done.programs, 64);
        assert_eq!(done.joined_seeds(), [(0, 64)]);
        assert_eq!(
            fs::read_to_string(out.join("findings.tsv")).unwrap(),
            format!("{FINDINGS_HEADER}3\t11\tfull\tdiffers-on\n")
        );
        assert!(!out.join("work/batch-64").exists());
        folder.finding(70, &["a\tb".to_owned()]);
        assert!(
            fs::read_to_string(out.join("findings.tsv"))
                .unwrap()
                .ends_with("70\t11\tfull\ta b\n")
        );
    }

    #[test]
    #[should_panic(expected = "another kind of run")]
    fn a_folder_refuses_another_kind_of_run() {
        let dir = tempfile::tempdir().unwrap();
        drop(Folder::open(dir.path(), "generator 10\n", 10, "full"));
        drop(Folder::open(dir.path(), "generator 11\n", 11, "full"));
    }

    #[test]
    #[should_panic(expected = "another brolga-fuzz is running")]
    fn a_folder_takes_one_driver() {
        let dir = tempfile::tempdir().unwrap();
        let _first = Folder::open(dir.path(), "generator 11\n", 11, "full");
        drop(Folder::open(dir.path(), "generator 11\n", 11, "full"));
    }

    #[test]
    fn a_dropped_folder_is_free_while_a_child_still_holds_its_descriptor() {
        let dir = tempfile::tempdir().unwrap();
        let (folder, _) = Folder::open(dir.path(), "generator 11\n", 11, "full");
        // A forked child that has not reached `exec` holds a duplicate like this one.
        let _inherited = folder._lock.0.try_clone().unwrap();
        drop(folder);
        drop(Folder::open(dir.path(), "generator 11\n", 11, "full"));
    }

    #[test]
    fn adjacent_ranges_join() {
        let mut s = Summary::default();
        s.add(batch(64, 128, &[]));
        s.add(batch(0, 64, &[]));
        s.add(batch(200, 264, &[]));
        assert_eq!(s.joined_seeds(), [(0, 128), (200, 264)]);
        assert_eq!(s.programs, 192);
        assert_eq!(s.tags["gen-a"], (192, 21));
    }
}

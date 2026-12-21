//! The processor count that `Runtime.availableProcessors` reports.
//!
//! It is the number of processors in the affinity mask, or fewer when a cgroup v2 `cpu.max`
//! quota allows less time than that. A quota counts rounded up, and the tightest one on the
//! process's cgroup or any above it applies.

use std::{fs, path::Path, sync::OnceLock};

/// Where the cgroup v2 hierarchy is mounted.
const CGROUP_ROOT: &str = "/sys/fs/cgroup";

/// At least 1. Read at the first call.
#[unsafe(no_mangle)]
pub extern "C" fn jrt_available_processors() -> i32 {
    static COUNT: OnceLock<i32> = OnceLock::new();
    *COUNT.get_or_init(count)
}

#[cfg(not(miri))]
fn count() -> i32 {
    let allowed = affinity();
    let quota = fs::read_to_string("/proc/self/cgroup")
        .ok()
        .and_then(|groups| {
            let group = groups.lines().find_map(|line| line.strip_prefix("0::"))?;
            cgroup_quota(group, |file| fs::read_to_string(file).ok())
        });
    let count = quota.map_or(allowed, |quota| allowed.min(quota)).max(1);
    i32::try_from(count).expect("a processor count fits in an int")
}

/// Miri has no affinity mask and no cgroup.
#[cfg(miri)]
fn count() -> i32 {
    1
}

/// The processors this thread may run on.
#[cfg(not(miri))]
fn affinity() -> u64 {
    // SAFETY: `cpu_set_t` is an array of integers, for which all zeroes is a value.
    let mut set: libc::cpu_set_t = unsafe { std::mem::zeroed() };
    // SAFETY: `set` is writable for the size passed, and 0 names the calling thread.
    let read = unsafe { libc::sched_getaffinity(0, size_of::<libc::cpu_set_t>(), &mut set) };
    let count = if read == 0 {
        // SAFETY: The call above filled `set`.
        i64::from(unsafe { libc::CPU_COUNT(&set) })
    } else {
        // The mask does not fit in a `cpu_set_t` on a machine with more than 1024 processors.
        // SAFETY: `sysconf` takes no pointers.
        unsafe { libc::sysconf(libc::_SC_NPROCESSORS_ONLN) }
    };
    u64::try_from(count).unwrap_or(1)
}

/// The tightest quota on the cgroup `group` and those above it, in processors.
fn cgroup_quota(group: &str, read: impl Fn(&Path) -> Option<String>) -> Option<u64> {
    Path::new(CGROUP_ROOT)
        .join(group.trim_start_matches('/'))
        .ancestors()
        .take_while(|folder| folder.starts_with(CGROUP_ROOT))
        .filter_map(|folder| quota(&read(&folder.join("cpu.max"))?))
        .min()
}

/// The processors a `cpu.max` file allows, or `None` when it sets no quota. The file holds the
/// quota, or `max`, then the period.
fn quota(cpu_max: &str) -> Option<u64> {
    let (quota, period) = cpu_max.trim().split_once(' ')?;
    let quota: u64 = quota.parse().ok()?;
    let period: u64 = period.parse().ok().filter(|&period| period > 0)?;
    Some(quota.div_ceil(period))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_quota_counts_rounded_up() {
        assert_eq!(quota("50000 100000\n"), Some(1));
        assert_eq!(quota("100000 100000\n"), Some(1));
        assert_eq!(quota("250000 100000\n"), Some(3));
        assert_eq!(quota("301000 100000\n"), Some(4));
        assert_eq!(quota("max 100000\n"), None);
        assert_eq!(quota("100000 0\n"), None);
        assert_eq!(quota(""), None);
    }

    #[test]
    fn the_tightest_quota_up_to_the_root_applies() {
        let files = [
            ("/sys/fs/cgroup/cpu.max", "800000 100000"),
            ("/sys/fs/cgroup/a/cpu.max", "200000 100000"),
            ("/sys/fs/cgroup/a/b/cpu.max", "max 100000"),
            ("/sys/fs/cgroup/a/b/c/cpu.max", "500000 100000"),
            // Above the mount, so never read.
            ("/sys/fs/cpu.max", "100000 100000"),
        ];
        let read = |file: &Path| {
            let found = files.iter().find(|(path, _)| Path::new(path) == file)?;
            Some(found.1.to_string())
        };
        assert_eq!(cgroup_quota("/a/b/c", read), Some(2));
        assert_eq!(cgroup_quota("/", read), Some(8));
        // A folder without the file, as when the cpu controller is not enabled there.
        assert_eq!(cgroup_quota("/missing/child", read), Some(8));
        assert_eq!(cgroup_quota("/a", |_| None), None);
    }
}

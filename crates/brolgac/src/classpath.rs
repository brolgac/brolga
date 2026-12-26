//! The class path: directories and jar files searched in order, as `java -cp` searches them.
//!
//! The first entry that defines a class wins and later definitions are shadowed. A jar's
//! manifest `Class-Path` entries are searched right after the jar. In a multi-release jar the
//! newest `META-INF/versions/N/` entry with `N <= 25` replaces the base entry, as on JDK 25.
//! A `module-info.class` defines no class and changes nothing, because a class path program runs
//! in the unnamed module. Its `provides` are read only to warn about them.
//!
//! A jar is input from outside the compiler. An archive that is malformed, names an entry
//! outside the archive root, holds two entries with one name, uses a compression method other
//! than stored or deflated, is encrypted, or decompresses past [`Limits`] is refused whole with a
//! [`Problem`]. What the compiler reads but does not act on, such as a signature, is reported as a
//! warning [`Problem`] instead of being skipped silently.

use rustc_hash::{FxHashMap, FxHashSet};
use std::{
    collections::BTreeMap,
    fmt, fs,
    io::{self, Read},
    path::{Path, PathBuf},
};

use brolga_frontend::{MAX_CLASS_FILE_MAJOR, java_release};
use ristretto_classfile::{ClassFile, Constant, attributes::Attribute};
use serde::Serialize;
use zip::{CompressionMethod, ZipArchive};

use crate::{resources::ResourceError, unloadable::Unreadable};

/// The Java feature release the compiler targets; multi-release entries above it are ignored.
const JAVA_RELEASE: u32 = java_release(MAX_CLASS_FILE_MAJOR) as u32;

/// Caps on what the class path may expand to. `max_entries` and `max_total_bytes` cover the
/// whole class path, every jar and directory together; `max_entry_bytes` caps one file;
/// `max_depth` caps folder nesting inside a class path directory and the length of a chain of
/// manifest `Class-Path` references. Sizes count the bytes actually decompressed, so an entry
/// whose header understates its size is still stopped. The first cap exceeded stops loading.
///
/// One cost comes before these checks: opening a jar, the zip crate reads its whole central
/// directory into memory. It bounds the entry count by the directory's size over 46 bytes, the
/// smallest header, so the cost grows with the jar's file size, which is capped at
/// `max_total_bytes` before the jar is opened.
#[derive(Clone, Copy, Debug)]
pub struct Limits {
    pub max_entries: usize,
    pub max_entry_bytes: u64,
    pub max_total_bytes: u64,
    pub max_depth: usize,
}

impl Default for Limits {
    fn default() -> Self {
        Self {
            max_entries: 1 << 17,
            max_entry_bytes: 1 << 28,
            max_total_bytes: 1 << 30,
            max_depth: 64,
        }
    }
}

/// Something about one class path entry that the compiler refused, or read but did not act on.
#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct Problem {
    /// The directory or jar.
    pub source: PathBuf,
    /// The entry inside a jar, or the file inside a directory, when one entry is at fault.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub entry: Option<String>,
    pub kind: ProblemKind,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
#[serde(tag = "type")]
pub enum ProblemKind {
    /// The archive cannot be read as a zip file.
    Malformed { detail: String },
    /// A file in a class path directory cannot be read.
    Unreadable { detail: String },
    /// An entry name is absolute, contains `..`, `\` or NUL, or is not UTF-8.
    UnsafeEntryName,
    /// Two entries share one name, so which one the JVM would read is unclear.
    DuplicateEntry,
    /// The archive or one entry decompresses past a [`Limits`] cap.
    TooLarge { limit: String },
    /// An entry uses a compression method other than stored or deflated.
    UnsupportedCompression { method: String },
    /// An entry is encrypted.
    Encrypted,
    /// The jar is signed; the compiler does not verify signatures as the JVM does.
    SignatureNotVerified,
    /// A class path entry, or a manifest `Class-Path` entry, that does not exist. The JVM skips
    /// these silently.
    MissingEntry,
    /// A class path entry that is neither a regular file nor a directory, such as a FIFO or a
    /// device.
    NotFileOrDirectory,
    /// A symbolic link in a class path directory whose target lies outside that directory. It is
    /// not followed, so nothing outside the directory is read or embedded.
    LinkOutsideRoot,
    /// A manifest `Class-Path` entry that resolves outside the folder of the jar naming it. The
    /// JVM follows these; the compiler does not, because it reads them at build time.
    ManifestEntryOutsideJarFolder,
    /// A manifest `Class-Path` entry whose `%` escapes do not decode to a UTF-8 path.
    MalformedManifestEntry,
}

impl ProblemKind {
    /// Whether the whole archive is refused rather than read.
    pub fn refuses_archive(&self) -> bool {
        matches!(
            self,
            Self::Malformed { .. }
                | Self::Unreadable { .. }
                | Self::UnsafeEntryName
                | Self::DuplicateEntry
                | Self::TooLarge { .. }
                | Self::UnsupportedCompression { .. }
                | Self::Encrypted
                | Self::NotFileOrDirectory
                | Self::ManifestEntryOutsideJarFolder
                | Self::MalformedManifestEntry
        )
    }
}

impl fmt::Display for Problem {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{}", self.source.display())?;
        if let Some(entry) = &self.entry {
            write!(f, "!{entry}")?;
        }
        let message = match &self.kind {
            ProblemKind::Malformed { detail } => format!("not a readable zip archive: {detail}"),
            ProblemKind::Unreadable { detail } => format!("cannot be read: {detail}"),
            ProblemKind::UnsafeEntryName => "entry name escapes the archive root".to_owned(),
            ProblemKind::DuplicateEntry => "two entries have this name".to_owned(),
            ProblemKind::TooLarge { limit } => format!("decompresses past the {limit} limit"),
            ProblemKind::UnsupportedCompression { method } => {
                format!("compression method {method} is not supported")
            }
            ProblemKind::Encrypted => "entry is encrypted".to_owned(),
            ProblemKind::SignatureNotVerified => {
                "signed jar: the signature is not verified".to_owned()
            }
            ProblemKind::MissingEntry => "does not exist".to_owned(),
            ProblemKind::NotFileOrDirectory => "not a regular file or a directory".to_owned(),
            ProblemKind::LinkOutsideRoot => {
                "symbolic link points outside its class path directory; not followed".to_owned()
            }
            ProblemKind::ManifestEntryOutsideJarFolder => "manifest Class-Path entry resolves \
                 outside the jar's folder and is not followed; put it on -cp to use it"
                .to_owned(),
            ProblemKind::MalformedManifestEntry => {
                "manifest Class-Path entry has a malformed % escape".to_owned()
            }
        };
        let severity = if self.kind.refuses_archive() {
            "refused"
        } else {
            "warning"
        };
        write!(f, ": {severity}: {message}")
    }
}

/// A class found on the class path, named by its path (`pkg/Name`).
#[derive(Debug)]
pub struct ClassEntry {
    pub name: String,
    pub bytes: Vec<u8>,
    /// The directory or jar it came from.
    pub source: PathBuf,
    /// The `N` of the `META-INF/versions/N/` entry of a multi-release jar that was read.
    pub version: Option<u32>,
}

/// A non-class file found on the class path, named by its path (`pkg/data.txt`). Its bytes are
/// read only when a compile embeds it.
#[derive(Debug)]
pub struct Resource {
    pub name: String,
    /// The size when the class path was read; a later read must find the same size.
    pub size: u64,
    /// Whether the name, or the real path of the file inside its directory, has a component
    /// starting with `.`.
    pub hidden: bool,
    origin: Origin,
}

impl Resource {
    /// Where the bytes come from, as `dir/file` or `jar!entry`.
    pub fn origin(&self) -> String {
        match &self.origin {
            Origin::File(path) => path.display().to_string(),
            Origin::JarEntry { jar, entry } => format!("{}!{entry}", jar.display()),
        }
    }
}

#[derive(Debug, Clone)]
enum Origin {
    File(PathBuf),
    JarEntry { jar: PathBuf, entry: String },
}

/// Everything the class path defines, after shadowing.
#[derive(Debug, Default)]
pub struct Classpath {
    pub classes: Vec<ClassEntry>,
    pub resources: Vec<Resource>,
    pub problems: Vec<Problem>,
    /// `Main-Class` from the manifest when the class path is a single jar, as `pkg/Name`.
    pub main_class: Option<String>,
    /// Every manifest `Class-Path` entry that was followed, resolved against its jar's folder.
    pub followed_manifest_entries: Vec<PathBuf>,
    limits: Limits,
    /// Bytes counted so far against [`Limits::max_total_bytes`].
    total_bytes: u64,
    /// Entries counted so far against [`Limits::max_entries`].
    total_entries: usize,
    /// Set when a cap was exceeded; nothing more is loaded.
    exhausted: bool,
    /// `Main-Class` of the last jar named directly on the class path that was accepted.
    named_jar_main_class: Option<String>,
    seen_classes: FxHashSet<String>,
    /// The classes whose bytes could not be read, in class path order.
    unreadable: Unreadable,
    /// Each resource name, with its index in `resources`.
    resource_index: FxHashMap<String, usize>,
    /// Every file in `META-INF/services`, in class path order, shadowed copies included. They
    /// are read only for the services a program loads.
    service_files: Vec<Resource>,
    /// Every `module-info.class`, in class path order.
    module_infos: Vec<ModuleInfo>,
}

#[derive(Debug)]
struct ModuleInfo {
    /// The directory or jar it came from.
    source: PathBuf,
    bytes: Vec<u8>,
}

/// The folder of service configuration files, as a resource name prefix.
const SERVICES: &str = "META-INF/services/";

/// Splits a class path string on `:`. An empty element names the current directory, as it does
/// for `java -cp`.
pub fn split(path: impl AsRef<std::ffi::OsStr>) -> Vec<PathBuf> {
    use std::os::unix::ffi::OsStrExt;

    path.as_ref()
        .as_bytes()
        .split(|b| *b == b':')
        .map(|p| {
            PathBuf::from(if p.is_empty() {
                std::ffi::OsStr::new(".")
            } else {
                std::ffi::OsStr::from_bytes(p)
            })
        })
        .collect()
}

impl Classpath {
    pub fn load(entries: &[PathBuf]) -> Self {
        Self::load_with_limits(entries, Limits::default())
    }

    pub fn load_with_limits(entries: &[PathBuf], limits: Limits) -> Self {
        let mut cp = Classpath {
            limits,
            ..Classpath::default()
        };
        let mut visited = FxHashSet::default();
        for entry in entries {
            cp.add_entry(entry, &mut visited, 0);
        }
        if let [_] = entries {
            cp.main_class = cp.named_jar_main_class.take();
        }
        cp
    }

    /// Whether any problem refused an archive.
    pub fn refused(&self) -> bool {
        self.problems.iter().any(|p| p.kind.refuses_archive())
    }

    /// The bytes of `resources`, in the order given, read again from their directories and
    /// jars. Each jar is opened once and closed before the next is opened. A size other than the
    /// one listed when the class path was read means the file changed, which is an error.
    fn read(&self, resources: &[&Resource]) -> Result<Vec<Vec<u8>>, ResourceError> {
        let mut out: Vec<Option<Vec<u8>>> = vec![None; resources.len()];
        let mut by_jar: BTreeMap<&Path, Vec<(usize, &str)>> = BTreeMap::new();
        for (index, resource) in resources.iter().enumerate() {
            match &resource.origin {
                Origin::File(path) => {
                    let mut bytes = Vec::new();
                    fs::File::open(path)
                        .and_then(|file| {
                            file.take(resource.size.saturating_add(1))
                                .read_to_end(&mut bytes)
                        })
                        .map_err(|source| ResourceError {
                            origin: resource.origin(),
                            source,
                        })?;
                    out[index] = Some(bytes);
                }
                Origin::JarEntry { jar, entry } => {
                    by_jar.entry(jar).or_default().push((index, entry));
                }
            }
        }
        for (jar, wanted) in by_jar {
            let mut archive = fs::File::open(jar)
                .and_then(|file| ZipArchive::new(file).map_err(io::Error::other))
                .map_err(|source| ResourceError {
                    origin: jar.display().to_string(),
                    source,
                })?;
            for (index, entry) in wanted {
                let mut bytes = Vec::new();
                archive
                    .by_name(entry)
                    .map_err(io::Error::other)
                    .and_then(|file| {
                        file.take(resources[index].size.saturating_add(1))
                            .read_to_end(&mut bytes)
                    })
                    .map_err(|source| ResourceError {
                        origin: resources[index].origin(),
                        source,
                    })?;
                out[index] = Some(bytes);
            }
        }
        resources
            .iter()
            .zip(out)
            .map(|(resource, bytes)| {
                let bytes = bytes.expect("every resource was read");
                if bytes.len() as u64 == resource.size {
                    Ok(bytes)
                } else {
                    Err(ResourceError {
                        origin: resource.origin(),
                        source: io::Error::other("it changed size since the class path was read"),
                    })
                }
            })
            .collect()
    }

    fn problem(&mut self, source: &Path, entry: Option<&str>, kind: ProblemKind) {
        self.problems.push(Problem {
            source: source.to_path_buf(),
            entry: entry.map(str::to_owned),
            kind,
        });
    }

    /// A [`ProblemKind::TooLarge`] for `limit`, which also stops all further loading.
    fn exceeded(&mut self, source: &Path, entry: Option<&str>, limit: String) {
        self.exhausted = true;
        self.problem(source, entry, ProblemKind::TooLarge { limit });
    }

    /// The entries the class path may still hold.
    fn entries_left(&self) -> usize {
        self.limits
            .max_entries
            .checked_sub(self.total_entries)
            .expect("loading stops once the entry cap is passed")
    }

    /// The bytes the class path may still hold.
    fn bytes_left(&self) -> u64 {
        self.limits
            .max_total_bytes
            .checked_sub(self.total_bytes)
            .expect("loading stops once the byte cap is passed")
    }

    /// `depth` counts the manifest `Class-Path` references that led to `path`.
    fn add_entry(&mut self, path: &Path, visited: &mut FxHashSet<PathBuf>, depth: usize) {
        if self.exhausted {
            return;
        }
        let key = fs::canonicalize(path).unwrap_or_else(|_| path.to_path_buf());
        if !visited.insert(key) {
            return;
        }
        match fs::metadata(path) {
            Err(_) => self.problem(path, None, ProblemKind::MissingEntry),
            Ok(meta) if meta.is_dir() => self.add_directory(path),
            Ok(meta) if meta.is_file() => self.add_jar(path, meta.len(), visited, depth),
            Ok(_) => self.problem(path, None, ProblemKind::NotFileOrDirectory),
        }
    }

    /// Shadowing is by path, as the JVM looks a class up by the path its name maps to.
    fn add_class(&mut self, source: &Path, version: Option<u32>, name: String, bytes: Vec<u8>) {
        if name == "module-info" {
            self.module_infos.push(ModuleInfo {
                source: source.to_path_buf(),
                bytes,
            });
        } else if self.seen_classes.insert(name.clone()) {
            self.classes.push(ClassEntry {
                name,
                bytes,
                source: source.to_path_buf(),
                version,
            });
        }
    }

    /// A class whose file cannot be read. It shadows later files of its name, as a JVM stops
    /// at the first file it finds.
    fn add_unreadable(
        &mut self,
        source: &Path,
        version: Option<u32>,
        name: String,
        detail: String,
    ) {
        if name != "module-info" && self.seen_classes.insert(name.clone()) {
            self.unreadable
                .push((name, source.to_path_buf(), version, detail));
        }
    }

    pub(crate) fn take_unreadable(&mut self) -> Unreadable {
        std::mem::take(&mut self.unreadable)
    }

    fn add_resource(&mut self, name: String, size: u64, hidden: bool, origin: Origin) {
        if name
            .strip_prefix(SERVICES)
            .is_some_and(|file| !file.contains('/'))
        {
            self.service_files.push(Resource {
                name: name.clone(),
                size,
                hidden,
                origin: origin.clone(),
            });
        }
        if !self.resource_index.contains_key(&name) {
            self.resource_index
                .insert(name.clone(), self.resources.len());
            let hidden = hidden || has_hidden_component(&name);
            self.resources.push(Resource {
                name,
                size,
                hidden,
                origin,
            });
        }
    }

    /// Every regular file under `root`, in name order. Symbolic links to directories are not
    /// followed, so a link cycle cannot loop; a link to a file is followed only when its target
    /// lies inside `root`. A directory past a [`Limits`] cap is refused as a whole.
    fn add_directory(&mut self, root: &Path) {
        let canonical_root = match fs::canonicalize(root) {
            Ok(path) => path,
            Err(e) => {
                let detail = e.to_string();
                self.problem(root, None, ProblemKind::Unreadable { detail });
                return;
            }
        };
        let mut walk = Walk {
            root: &canonical_root,
            files: Vec::new(),
            outside: Vec::new(),
            max_files: self.entries_left(),
            max_depth: self.limits.max_depth,
        };
        match walk.dir(root, 0) {
            Ok(()) => {}
            Err(WalkStop::Entries) => {
                let limit = format!("{} entries", self.limits.max_entries);
                return self.exceeded(root, None, limit);
            }
            Err(WalkStop::Depth) => {
                let limit = format!("{}-deep folder", self.limits.max_depth);
                return self.exceeded(root, None, limit);
            }
        }
        let Walk {
            mut files,
            mut outside,
            ..
        } = walk;
        files.sort();
        outside.sort();
        let name_of = |file: &Path| {
            file.strip_prefix(root)
                .ok()
                .and_then(Path::to_str)
                .map(str::to_owned)
        };
        for link in outside {
            if let Some(name) = name_of(&link) {
                self.problem(root, Some(&name), ProblemKind::LinkOutsideRoot);
            }
        }
        self.total_entries += files.len();
        let mut total = 0u64;
        let mut accepted = Vec::new();
        for file in files {
            let Some(name) = name_of(&file) else {
                continue;
            };
            let read = |e: io::Error| ProblemKind::Unreadable {
                detail: e.to_string(),
            };
            let size = match fs::metadata(&file) {
                Ok(meta) => meta.len(),
                Err(e) => {
                    self.problem(root, Some(&name), read(e));
                    continue;
                }
            };
            if size > self.limits.max_entry_bytes {
                let limit = format!("{}-byte entry", self.limits.max_entry_bytes);
                return self.exceeded(root, Some(&name), limit);
            }
            match total.checked_add(size) {
                Some(sum) if sum <= self.bytes_left() => total = sum,
                _ => {
                    let limit = format!("{}-byte class path", self.limits.max_total_bytes);
                    return self.exceeded(root, Some(&name), limit);
                }
            }
            accepted.push((name, size, file));
        }
        self.total_bytes += total;
        for (name, size, file) in accepted {
            match name.strip_suffix(".class").filter(|_| !name_is_meta(&name)) {
                Some(class) => {
                    let mut bytes = Vec::new();
                    match fs::File::open(&file)
                        .and_then(|f| f.take(size.saturating_add(1)).read_to_end(&mut bytes))
                    {
                        Ok(_) if bytes.len() as u64 == size => {
                            self.add_class(root, None, class.to_owned(), bytes);
                        }
                        Ok(_) => self.problem(
                            root,
                            Some(&name),
                            ProblemKind::Unreadable {
                                detail: "changed size while it was read".to_owned(),
                            },
                        ),
                        Err(e) => self.add_unreadable(root, None, class.to_owned(), e.to_string()),
                    }
                }
                None => {
                    // A link's target is what gets read, so its real path decides hiddenness.
                    let hidden = fs::canonicalize(&file).map_or(true, |real| {
                        real.strip_prefix(&canonical_root)
                            .map_or(true, |inner| has_hidden_component(&inner.to_string_lossy()))
                    });
                    self.add_resource(name, size, hidden, Origin::File(file));
                }
            }
        }
    }

    fn add_jar(
        &mut self,
        jar: &Path,
        file_len: u64,
        visited: &mut FxHashSet<PathBuf>,
        depth: usize,
    ) {
        if file_len > self.limits.max_total_bytes {
            let limit = format!("{}-byte class path", self.limits.max_total_bytes);
            return self.exceeded(jar, None, limit);
        }
        let budget = Budget {
            entries: self.entries_left(),
            bytes: self.bytes_left(),
        };
        let contents = match read_jar(jar, self.limits, budget) {
            Ok(contents) => contents,
            Err((entry, kind)) => {
                if matches!(kind, ProblemKind::TooLarge { .. }) {
                    self.exhausted = true;
                }
                self.problem(jar, entry.as_deref(), kind);
                return;
            }
        };
        self.total_entries += contents.entries;
        if depth == 0 {
            self.named_jar_main_class = contents.main_class;
        }
        if contents.signed {
            self.problem(jar, None, ProblemKind::SignatureNotVerified);
        }
        for (name, version, bytes) in contents.classes {
            match bytes {
                Ok(bytes) => self.add_class(jar, version, name, bytes),
                Err(detail) => self.add_unreadable(jar, version, name, detail),
            }
        }
        self.total_bytes += contents.total_bytes;
        for (name, size, entry) in contents.resources {
            self.add_resource(
                name,
                size,
                false,
                Origin::JarEntry {
                    jar: jar.to_path_buf(),
                    entry,
                },
            );
        }
        if !contents.manifest_class_path.is_empty() && depth >= self.limits.max_depth {
            let limit = format!("{}-deep manifest Class-Path chain", self.limits.max_depth);
            return self.exceeded(jar, None, limit);
        }
        let base = jar_folder(jar);
        for dependency in contents.manifest_class_path {
            let Some(decoded) = percent_decode(&dependency) else {
                self.problem(jar, Some(&dependency), ProblemKind::MalformedManifestEntry);
                continue;
            };
            match inside_folder(base, &decoded) {
                Some(path) => {
                    self.followed_manifest_entries.push(path.clone());
                    self.add_entry(&path, visited, depth + 1);
                }
                None => self.problem(
                    jar,
                    Some(&dependency),
                    ProblemKind::ManifestEntryOutsideJarFolder,
                ),
            }
        }
    }
}

/// The folder a jar's manifest `Class-Path` entries resolve against; `.` for a bare file name.
fn jar_folder(jar: &Path) -> &Path {
    match jar.parent() {
        Some(parent) if !parent.as_os_str().is_empty() => parent,
        _ => Path::new("."),
    }
}

/// Whether a `/`-separated name has a component starting with `.`.
fn has_hidden_component(name: &str) -> bool {
    name.split('/').any(|c| c.starts_with('.'))
}

/// A manifest `Class-Path` entry, a relative URL, with its `%XX` escapes decoded; `None` when an
/// escape is malformed or the result is not UTF-8 or holds NUL.
fn percent_decode(entry: &str) -> Option<String> {
    let bytes = entry.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' {
            let digits = bytes.get(i + 1..i + 3)?;
            if !digits.iter().all(u8::is_ascii_hexdigit) {
                return None;
            }
            let hex = std::str::from_utf8(digits).expect("hex digits are ASCII");
            out.push(u8::from_str_radix(hex, 16).expect("two hex digits"));
            i += 3;
        } else {
            out.push(bytes[i]);
            i += 1;
        }
    }
    String::from_utf8(out).ok().filter(|s| !s.contains('\0'))
}

/// `base/entry` when it stays inside `base`: a relative entry with no URL scheme and no `..`
/// components whose target, if it exists, does not leave `base` through a symbolic link. A
/// `base` that cannot be resolved contains nothing.
fn inside_folder(base: &Path, entry: &str) -> Option<PathBuf> {
    let has_scheme = entry.split_once(':').is_some_and(|(scheme, _)| {
        scheme.starts_with(|c: char| c.is_ascii_alphabetic())
            && scheme
                .chars()
                .all(|c| c.is_ascii_alphanumeric() || matches!(c, '+' | '-' | '.'))
    });
    if has_scheme {
        return None;
    }
    let relative = Path::new(entry);
    let plain = relative.components().all(|c| {
        matches!(
            c,
            std::path::Component::Normal(_) | std::path::Component::CurDir
        )
    });
    if !plain {
        return None;
    }
    let canonical_base = fs::canonicalize(base).ok()?;
    let path = base.join(relative);
    match fs::canonicalize(&path) {
        Ok(target) if target.starts_with(&canonical_base) => Some(path),
        Ok(_) => None,
        // A missing target is reported as missing when it is opened.
        Err(e) if e.kind() == io::ErrorKind::NotFound => Some(path),
        Err(_) => None,
    }
}

/// Why a directory walk stopped early.
enum WalkStop {
    Entries,
    Depth,
}

/// Collects the regular files under a class path directory, and the symbolic links whose target
/// lies outside it, stopping once either exceeds its cap.
struct Walk<'a> {
    root: &'a Path,
    files: Vec<PathBuf>,
    outside: Vec<PathBuf>,
    max_files: usize,
    max_depth: usize,
}

impl Walk<'_> {
    fn dir(&mut self, dir: &Path, depth: usize) -> Result<(), WalkStop> {
        let Ok(entries) = fs::read_dir(dir) else {
            return Ok(());
        };
        for entry in entries.flatten() {
            let path = entry.path();
            match entry.file_type() {
                Ok(t) if t.is_dir() => {
                    if depth >= self.max_depth {
                        return Err(WalkStop::Depth);
                    }
                    self.dir(&path, depth + 1)?;
                }
                Ok(t) if t.is_file() => self.files.push(path),
                Ok(t) if t.is_symlink() => match fs::canonicalize(&path) {
                    Ok(target) if !target.starts_with(self.root) => self.outside.push(path),
                    Ok(target) if target.is_file() => self.files.push(path),
                    _ => {}
                },
                _ => {}
            }
            if self.files.len() + self.outside.len() > self.max_files {
                return Err(WalkStop::Entries);
            }
        }
        Ok(())
    }
}

#[derive(Default)]
struct Manifest {
    main_class: Option<String>,
    multi_release: bool,
    class_path: Vec<String>,
}

/// The main section of a manifest. A line that starts with a space continues the line before.
fn parse_manifest(text: &str) -> Manifest {
    let mut lines: Vec<String> = Vec::new();
    for line in text.lines() {
        if line.is_empty() {
            break;
        }
        match (line.strip_prefix(' '), lines.last_mut()) {
            (Some(rest), Some(last)) => last.push_str(rest),
            _ => lines.push(line.to_owned()),
        }
    }
    let mut manifest = Manifest::default();
    for line in lines {
        let Some((key, value)) = line.split_once(':') else {
            continue;
        };
        let value = value.trim();
        match key.trim().to_ascii_lowercase().as_str() {
            "main-class" => manifest.main_class = Some(value.replace('.', "/")),
            "multi-release" => manifest.multi_release = value.eq_ignore_ascii_case("true"),
            "class-path" => {
                manifest.class_path = value.split_whitespace().map(str::to_owned).collect();
            }
            _ => {}
        }
    }
    manifest
}

/// A class of a jar: the name its path gives, the version folder its entry is in, and its bytes
/// or why they cannot be read.
type JarClass = (String, Option<u32>, Result<Vec<u8>, String>);

struct JarContents {
    /// Every entry in the central directory, counted against [`Limits::max_entries`].
    entries: usize,
    classes: Vec<JarClass>,
    /// Resource name, size and the entry that holds it.
    resources: Vec<(String, u64, String)>,
    manifest_class_path: Vec<String>,
    /// `Main-Class` from the manifest, as `pkg/Name`.
    main_class: Option<String>,
    signed: bool,
    total_bytes: u64,
}

type JarError = (Option<String>, ProblemKind);

/// What the class path still allows.
struct Budget {
    entries: usize,
    bytes: u64,
}

/// The most one read of an entry unpacks.
const UNPACK_CHUNK: usize = 8 << 10;

/// Appends what `entry` unpacks to `into`, which keeps what came before a failure. `chunk` is
/// the room for one read.
fn unpack(
    entry: &mut impl Read,
    chunk: &mut [u8; UNPACK_CHUNK],
    into: &mut Vec<u8>,
) -> io::Result<()> {
    loop {
        match entry.read(chunk) {
            Ok(0) => return Ok(()),
            Ok(read) => into.extend_from_slice(&chunk[..read]),
            Err(e) if e.kind() == io::ErrorKind::Interrupted => {}
            Err(e) => return Err(e),
        }
    }
}

/// Reads a jar within `budget`.
fn read_jar(jar: &Path, limits: Limits, budget: Budget) -> Result<JarContents, JarError> {
    let malformed = |e: &dyn fmt::Display| {
        (
            None,
            ProblemKind::Malformed {
                detail: e.to_string(),
            },
        )
    };
    let file = fs::File::open(jar).map_err(|e| malformed(&e))?;
    let mut archive = ZipArchive::new(file).map_err(|e| malformed(&e))?;
    if archive.len() > budget.entries {
        return Err((
            None,
            ProblemKind::TooLarge {
                limit: format!("{} entries", limits.max_entries),
            },
        ));
    }
    // The archive keys entries by name, so only the fact of a duplicate survives, not which.
    if archive.has_duplicate_names() {
        return Err((None, ProblemKind::DuplicateEntry));
    }

    let mut manifest = Manifest::default();
    let mut signed = false;
    let mut entries = Vec::new();
    let mut total = 0u64;
    let mut chunk = [0; UNPACK_CHUNK];
    for index in 0..archive.len() {
        // The header is checked before anything is decompressed.
        let name = {
            let raw = archive.by_index_raw(index).map_err(|e| malformed(&e))?;
            let Ok(name) = String::from_utf8(raw.name_raw().to_vec()) else {
                return Err((None, ProblemKind::UnsafeEntryName));
            };
            if !safe_entry_name(&name) {
                return Err((Some(name), ProblemKind::UnsafeEntryName));
            }
            if raw.is_dir() {
                continue;
            }
            if raw.encrypted() {
                return Err((Some(name), ProblemKind::Encrypted));
            }
            let method = raw.compression();
            if method != CompressionMethod::Stored && method != CompressionMethod::Deflated {
                return Err((
                    Some(name),
                    ProblemKind::UnsupportedCompression {
                        method: format!("{method:?}"),
                    },
                ));
            }
            name
        };
        let mut file = archive.by_index(index).map_err(|e| malformed(&e))?;
        let too_large = |limit: String| (Some(name.clone()), ProblemKind::TooLarge { limit });
        let upper = name.to_ascii_uppercase();
        let is_manifest = upper == "META-INF/MANIFEST.MF";
        if let Some(file_name) = upper.strip_prefix("META-INF/")
            && !file_name.contains('/')
            && [".SF", ".RSA", ".DSA", ".EC"]
                .iter()
                .any(|s| file_name.ends_with(s))
        {
            signed = true;
        }
        let logical = versioned_name(&name).1;
        let is_class = logical.ends_with(".class") && !name_is_meta(logical);
        // Class bytes and the manifest are read now, other entries only when embedded. Either
        // way the size counted is what decompression produced, or the header's for unread ones.
        let mut unpacked = None;
        let bytes = if is_class || is_manifest {
            // No further than one byte past what the limits still allow, whatever the header says.
            let allowed = limits.max_entry_bytes.min(budget.bytes - total);
            let mut bytes = Vec::new();
            let read = unpack(
                &mut file.by_ref().take(allowed.saturating_add(1)),
                &mut chunk,
                &mut bytes,
            );
            match read {
                Ok(()) => {
                    unpacked = Some(bytes.len() as u64);
                    Some(Ok(bytes))
                }
                // A damaged class entry matters only to a program that asks for the class. The
                // read that failed may have unpacked up to a chunk that it did not hand over.
                Err(e) if is_class => {
                    unpacked = Some(bytes.len() as u64 + UNPACK_CHUNK as u64);
                    Some(Err(e.to_string()))
                }
                Err(e) => {
                    let detail = e.to_string();
                    return Err((Some(name.clone()), ProblemKind::Malformed { detail }));
                }
            }
        } else {
            None
        };
        let size = unpacked.unwrap_or_else(|| file.size());
        if size > limits.max_entry_bytes {
            return Err(too_large(format!("{}-byte entry", limits.max_entry_bytes)));
        }
        match total.checked_add(size) {
            Some(sum) if sum <= budget.bytes => total = sum,
            _ => {
                return Err(too_large(format!(
                    "{}-byte class path",
                    limits.max_total_bytes
                )));
            }
        }
        if is_manifest && let Some(Ok(bytes)) = &bytes {
            manifest = parse_manifest(&String::from_utf8_lossy(bytes));
        }
        entries.push((name, size, bytes));
    }

    // In a multi-release jar the newest versioned entry replaces the base one; in any other jar
    // versioned entries are ordinary resources under META-INF.
    let mut chosen: FxHashMap<String, (u32, usize)> = FxHashMap::default();
    let mut order = Vec::new();
    for (index, (name, _, _)) in entries.iter().enumerate() {
        let (version, logical) = if manifest.multi_release {
            versioned_name(name)
        } else {
            (0, name.as_str())
        };
        match chosen.get(logical) {
            Some((v, _)) if *v >= version => {}
            Some(_) => {
                chosen.insert(logical.to_owned(), (version, index));
            }
            None => {
                order.push(logical.to_owned());
                chosen.insert(logical.to_owned(), (version, index));
            }
        }
    }
    let mut classes = Vec::new();
    let mut resources = Vec::new();
    for logical in order {
        let (version, index) = chosen[&logical];
        let (entry, size, bytes) = &mut entries[index];
        match logical.strip_suffix(".class") {
            Some(class) if !name_is_meta(&logical) => {
                let version = (version > 0).then_some(version);
                let bytes = bytes.take().expect("class bytes read");
                classes.push((class.to_owned(), version, bytes));
            }
            _ => resources.push((logical, *size, entry.clone())),
        }
    }
    Ok(JarContents {
        entries: archive.len(),
        classes,
        resources,
        manifest_class_path: manifest.class_path,
        main_class: manifest.main_class,
        signed,
        total_bytes: total,
    })
}

fn name_is_meta(name: &str) -> bool {
    name.starts_with("META-INF/")
}

/// For `META-INF/versions/N/rest` with `9 <= N <= 25` written without leading zeros or a sign,
/// `(N, rest)`; otherwise `(0, name)`.
fn versioned_name(name: &str) -> (u32, &str) {
    let Some(rest) = name.strip_prefix("META-INF/versions/") else {
        return (0, name);
    };
    let Some((number, rest)) = rest.split_once('/') else {
        return (0, name);
    };
    let canonical = !number.starts_with('0') && number.bytes().all(|b| b.is_ascii_digit());
    match number.parse::<u32>() {
        Ok(n) if canonical && (9..=JAVA_RELEASE).contains(&n) && !rest.is_empty() => (n, rest),
        _ => (0, name),
    }
}

/// A relative name with no `.`, `..` or empty components, no backslash and no NUL.
fn safe_entry_name(name: &str) -> bool {
    let name = name.strip_suffix('/').unwrap_or(name);
    !name.is_empty()
        && !name.contains(['\\', '\0'])
        && name
            .split('/')
            .all(|c| !c.is_empty() && c != "." && c != "..")
}

impl crate::resources::ResourceProvider for Classpath {
    fn listing(&self) -> Vec<crate::resources::ResourceListing> {
        self.resources
            .iter()
            .map(|r| crate::resources::ResourceListing {
                name: r.name.clone(),
                size: r.size,
                origin: r.origin(),
                hidden: r.hidden,
            })
            .collect()
    }

    fn read_resources(&self, names: &[String]) -> Result<Vec<Vec<u8>>, ResourceError> {
        let resources: Vec<&Resource> = names
            .iter()
            .map(|name| {
                let index = self.resource_index[name.as_str()];
                &self.resources[index]
            })
            .collect();
        self.read(&resources)
    }

    fn service_files(
        &self,
        services: &[String],
    ) -> Result<Vec<Vec<crate::resources::ServiceFile>>, ResourceError> {
        let wanted: FxHashMap<&str, usize> = services
            .iter()
            .enumerate()
            .map(|(i, service)| (service.as_str(), i))
            .collect();
        let (slots, files): (Vec<usize>, Vec<&Resource>) = self
            .service_files
            .iter()
            .filter_map(|file| {
                let service = file.name.strip_prefix(SERVICES).expect("a service file");
                wanted.get(service).map(|&slot| (slot, file))
            })
            .unzip();
        let mut out = vec![Vec::new(); services.len()];
        for ((slot, file), bytes) in slots.into_iter().zip(&files).zip(self.read(&files)?) {
            out[slot].push(crate::resources::ServiceFile {
                origin: file.origin(),
                bytes,
            });
        }
        Ok(out)
    }

    fn module_provides(&self) -> Vec<crate::resources::ModuleProvides> {
        self.module_infos
            .iter()
            .flat_map(declared_provides)
            .collect()
    }
}

/// The providers a module descriptor declares. A descriptor that does not parse declares
/// nothing, since `java -cp` never reads it.
fn declared_provides(info: &ModuleInfo) -> Vec<crate::resources::ModuleProvides> {
    let Ok(class) = ClassFile::from_slice(&info.bytes) else {
        return Vec::new();
    };
    let pool = &class.constant_pool;
    let text = |index| {
        let name = pool.try_get_utf8(index).ok()?;
        Some(name.to_str_lossy().into_owned())
    };
    let class_name = |index| match pool.try_get(index) {
        Ok(Constant::Class(name)) => text(*name),
        _ => None,
    };
    let mut out = Vec::new();
    for attribute in &class.attributes {
        let Attribute::Module { module, .. } = attribute else {
            continue;
        };
        let Ok(Constant::Module(name)) = pool.try_get(module.module_name_index) else {
            continue;
        };
        let Some(module_name) = text(*name) else {
            continue;
        };
        for provides in &module.provides {
            let Some(service) = class_name(provides.index) else {
                continue;
            };
            for provider in provides.with_index.iter().filter_map(|&i| class_name(i)) {
                out.push(crate::resources::ModuleProvides {
                    source: info.source.display().to_string(),
                    module: module_name.clone(),
                    service: service.clone(),
                    provider,
                });
            }
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use std::io::Write;

    use zip::{ZipWriter, write::SimpleFileOptions};

    use super::*;

    fn write_jar(path: &Path, entries: &[(&str, &[u8])], method: CompressionMethod) {
        let mut writer = ZipWriter::new(fs::File::create(path).unwrap());
        let options = SimpleFileOptions::default().compression_method(method);
        for (name, bytes) in entries {
            writer.start_file(*name, options).unwrap();
            writer.write_all(bytes).unwrap();
        }
        writer.finish().unwrap();
    }

    /// Replaces every occurrence of `from` with `to`, which has the same length, in both the
    /// local and the central headers.
    fn patch(path: &Path, from: &[u8], to: &[u8]) {
        assert_eq!(from.len(), to.len());
        let mut bytes = fs::read(path).unwrap();
        let mut found = 0;
        for i in 0..=bytes.len() - from.len() {
            if &bytes[i..i + from.len()] == from {
                bytes[i..i + from.len()].copy_from_slice(to);
                found += 1;
            }
        }
        assert!(found >= 2, "expected {from:?} in both headers");
        fs::write(path, bytes).unwrap();
    }

    /// Sets a 16-bit field at `local` bytes into each local header and `central` bytes into
    /// each central directory header.
    fn patch_header_field(path: &Path, local: usize, central: usize, value: u16) {
        let mut bytes = fs::read(path).unwrap();
        for i in 0..bytes.len() - 4 {
            let offset = match &bytes[i..i + 4] {
                [0x50, 0x4b, 0x03, 0x04] => local,
                [0x50, 0x4b, 0x01, 0x02] => central,
                _ => continue,
            };
            bytes[i + offset..i + offset + 2].copy_from_slice(&value.to_le_bytes());
        }
        fs::write(path, bytes).unwrap();
    }

    fn class_bytes<'a>(cp: &'a Classpath, name: &str) -> Option<&'a [u8]> {
        cp.classes
            .iter()
            .find(|c| c.name == name)
            .map(|c| c.bytes.as_slice())
    }

    fn only_problem(cp: &Classpath) -> &ProblemKind {
        let [problem] = cp.problems.as_slice() else {
            panic!("expected one problem, got {:?}", cp.problems);
        };
        &problem.kind
    }

    #[test]
    fn split_reads_an_empty_element_as_the_current_directory() {
        assert_eq!(
            split("a::b.jar"),
            vec![
                PathBuf::from("a"),
                PathBuf::from("."),
                PathBuf::from("b.jar")
            ]
        );
    }

    #[test]
    fn first_definition_wins_across_directories_and_jars() {
        let tmp = tempfile::tempdir().unwrap();
        let dir = tmp.path().join("dir");
        fs::create_dir_all(dir.join("p")).unwrap();
        fs::write(dir.join("p/A.class"), b"dir A").unwrap();
        fs::write(dir.join("p/data.txt"), b"dir data").unwrap();
        let jar = tmp.path().join("lib.jar");
        write_jar(
            &jar,
            &[
                ("p/A.class", b"jar A"),
                ("p/B.class", b"jar B"),
                ("p/data.txt", b"jar data"),
                ("module-info.class", b"module"),
            ],
            CompressionMethod::Deflated,
        );
        let cp = Classpath::load(&[dir.clone(), jar.clone()]);
        assert!(cp.problems.is_empty(), "{:?}", cp.problems);
        assert_eq!(class_bytes(&cp, "p/A"), Some(&b"dir A"[..]));
        assert_eq!(class_bytes(&cp, "p/B"), Some(&b"jar B"[..]));
        assert!(class_bytes(&cp, "module-info").is_none());
        let [data] = cp.resources.as_slice() else {
            panic!("{:?}", cp.resources)
        };
        assert_eq!(cp.read(&[data]).unwrap(), [b"dir data"]);

        let reversed = Classpath::load(&[jar, dir]);
        assert_eq!(class_bytes(&reversed, "p/A"), Some(&b"jar A"[..]));
        assert_eq!(
            reversed.read(&[&reversed.resources[0]]).unwrap(),
            [b"jar data"]
        );
    }

    #[test]
    fn manifest_names_the_main_class_and_more_jars() {
        let tmp = tempfile::tempdir().unwrap();
        fs::create_dir(tmp.path().join("lib")).unwrap();
        write_jar(
            &tmp.path().join("lib/dep.jar"),
            &[("d/D.class", b"D")],
            CompressionMethod::Stored,
        );
        let app = tmp.path().join("app.jar");
        write_jar(
            &app,
            &[
                (
                    "META-INF/MANIFEST.MF",
                    b"Manifest-Version: 1.0\r\nMain-Class: app.Ma\r\n in\r\nClass-Path: lib/dep.jar lib/gone.jar\r\n\r\n",
                ),
                ("app/Main.class", b"main"),
            ],
            CompressionMethod::Deflated,
        );
        let cp = Classpath::load(std::slice::from_ref(&app));
        assert_eq!(cp.main_class.as_deref(), Some("app/Main"));
        assert_eq!(class_bytes(&cp, "d/D"), Some(&b"D"[..]));
        assert_eq!(only_problem(&cp), &ProblemKind::MissingEntry);
        assert!(!cp.refused());

        // Main-Class is a default only when the class path is that one jar.
        let two = Classpath::load(&[app, tmp.path().join("lib/dep.jar")]);
        assert_eq!(two.main_class, None);
    }

    #[test]
    fn multi_release_jar_takes_the_newest_version_up_to_25() {
        let tmp = tempfile::tempdir().unwrap();
        let entries = |manifest: &'static [u8]| -> Vec<(&'static str, &'static [u8])> {
            vec![
                ("META-INF/MANIFEST.MF", manifest),
                ("X.class", b"base"),
                ("META-INF/versions/11/X.class", b"v11"),
                ("META-INF/versions/17/X.class", b"v17"),
                ("META-INF/versions/99/X.class", b"v99"),
            ]
        };
        let multi = tmp.path().join("multi.jar");
        write_jar(
            &multi,
            &entries(b"Multi-Release: true\n"),
            CompressionMethod::Deflated,
        );
        let cp = Classpath::load(&[multi]);
        assert_eq!(class_bytes(&cp, "X"), Some(&b"v17"[..]));
        assert_eq!(cp.classes.len(), 1);

        let plain = tmp.path().join("plain.jar");
        write_jar(
            &plain,
            &entries(b"Manifest-Version: 1.0\n"),
            CompressionMethod::Deflated,
        );
        let cp = Classpath::load(&[plain]);
        assert_eq!(class_bytes(&cp, "X"), Some(&b"base"[..]));
        assert_eq!(cp.classes.len(), 1);
        assert!(
            cp.resources
                .iter()
                .any(|r| r.name == "META-INF/versions/17/X.class")
        );
    }

    #[test]
    fn signed_jar_is_read_with_a_warning() {
        let tmp = tempfile::tempdir().unwrap();
        let jar = tmp.path().join("signed.jar");
        write_jar(
            &jar,
            &[("META-INF/SIGNER.SF", b"sig"), ("A.class", b"A")],
            CompressionMethod::Deflated,
        );
        let cp = Classpath::load(&[jar]);
        assert_eq!(only_problem(&cp), &ProblemKind::SignatureNotVerified);
        assert!(!cp.refused());
        assert!(class_bytes(&cp, "A").is_some());
    }

    #[test]
    fn entry_outside_the_archive_root_refuses_the_jar() {
        let tmp = tempfile::tempdir().unwrap();
        let jar = tmp.path().join("evil.jar");
        write_jar(
            &jar,
            &[("A.class", b"A"), ("xx/evil.class", b"evil")],
            CompressionMethod::Deflated,
        );
        patch(&jar, b"xx/evil", b"../evil");
        let cp = Classpath::load(&[jar]);
        assert_eq!(only_problem(&cp), &ProblemKind::UnsafeEntryName);
        assert!(cp.refused());
        assert!(cp.classes.is_empty());
    }

    #[test]
    fn duplicate_entries_refuse_the_jar() {
        let tmp = tempfile::tempdir().unwrap();
        let jar = tmp.path().join("dup.jar");
        write_jar(
            &jar,
            &[("A.class", b"one"), ("B.class", b"two")],
            CompressionMethod::Stored,
        );
        patch(&jar, b"B.class", b"A.class");
        let cp = Classpath::load(&[jar]);
        assert_eq!(only_problem(&cp), &ProblemKind::DuplicateEntry);
        assert!(cp.classes.is_empty());
    }

    #[test]
    fn zip_bomb_stops_at_the_limits() {
        let tmp = tempfile::tempdir().unwrap();
        let zeros = vec![0u8; 4 << 20];
        let limits = Limits {
            max_entries: 16,
            max_entry_bytes: 1 << 20,
            max_total_bytes: 3 << 19,
            ..Limits::default()
        };
        let one = tmp.path().join("one.jar");
        write_jar(&one, &[("Big.class", &zeros)], CompressionMethod::Deflated);
        assert!(fs::metadata(&one).unwrap().len() < 64 << 10);
        let cp = Classpath::load_with_limits(&[one], limits);
        assert!(
            matches!(only_problem(&cp), ProblemKind::TooLarge { limit } if limit.contains("entry"))
        );

        let many = tmp.path().join("many.jar");
        let piece = vec![0u8; 900 << 10];
        write_jar(
            &many,
            &[("A.class", &piece), ("B.class", &piece)],
            CompressionMethod::Deflated,
        );
        let cp = Classpath::load_with_limits(&[many], limits);
        assert!(
            matches!(only_problem(&cp), ProblemKind::TooLarge { limit } if limit.contains("class path"))
        );

        let wide = tmp.path().join("wide.jar");
        let names: Vec<String> = (0..17).map(|i| format!("C{i}.class")).collect();
        let entries: Vec<(&str, &[u8])> = names.iter().map(|n| (n.as_str(), &b"c"[..])).collect();
        write_jar(&wide, &entries, CompressionMethod::Stored);
        let cp = Classpath::load_with_limits(&[wide], limits);
        assert!(
            matches!(only_problem(&cp), ProblemKind::TooLarge { limit } if limit.contains("entries"))
        );
    }

    #[test]
    fn a_damaged_entry_counts_what_it_unpacked() {
        let tmp = tempfile::tempdir().unwrap();
        let zeros = vec![0u8; 900 << 10];
        let limits = Limits {
            max_entry_bytes: 1 << 20,
            max_total_bytes: 3 << 19,
            ..Limits::default()
        };
        // A wrong checksum fails the read at its end; `claimed` is the size the headers give.
        let jar = |name: &str, entries: &[&str], claimed: u32| {
            let path = tmp.path().join(name);
            let entries: Vec<(&str, &[u8])> = entries.iter().map(|&e| (e, &zeros[..])).collect();
            write_jar(&path, &entries, CompressionMethod::Deflated);
            let mut crc = flate2::Crc::new();
            crc.update(&zeros);
            patch(&path, &crc.sum().to_le_bytes(), &[1, 2, 3, 4]);
            let size = u32::try_from(zeros.len()).unwrap();
            patch(&path, &size.to_le_bytes(), &claimed.to_le_bytes());
            Classpath::load_with_limits(&[path], limits)
        };
        let honest = u32::try_from(zeros.len()).unwrap();

        let cp = jar("one.jar", &["A.class"], honest);
        assert!(cp.problems.is_empty(), "{:?}", cp.problems);
        assert!(cp.classes.is_empty() && cp.unreadable.len() == 1);
        assert!(cp.total_bytes >= zeros.len() as u64);

        let cp = jar("many.jar", &["A.class", "B.class"], honest);
        assert!(
            matches!(only_problem(&cp), ProblemKind::TooLarge { limit } if limit.contains("class path"))
        );

        // An entry is stopped where it passes what its header claims, and what it unpacked is
        // counted, not the claim.
        for claimed in [1, 1 << 30] {
            let cp = jar(&format!("{claimed}.jar"), &["A.class"], claimed);
            assert!(cp.problems.is_empty(), "{claimed}: {:?}", cp.problems);
            assert!(cp.total_bytes >= UNPACK_CHUNK as u64);
            assert!(cp.total_bytes <= (zeros.len() + UNPACK_CHUNK) as u64);
        }
    }

    #[test]
    fn malformed_archive_is_refused() {
        let tmp = tempfile::tempdir().unwrap();
        let jar = tmp.path().join("junk.jar");
        fs::write(&jar, b"PK\x03\x04 this is not a zip archive").unwrap();
        let cp = Classpath::load(&[jar]);
        assert!(matches!(only_problem(&cp), ProblemKind::Malformed { .. }));
    }

    #[test]
    fn unsupported_compression_and_encryption_refuse_the_jar() {
        let tmp = tempfile::tempdir().unwrap();
        let bzip = tmp.path().join("bzip.jar");
        write_jar(&bzip, &[("A.class", b"A")], CompressionMethod::Stored);
        // Compression method: offset 8 in a local header, 10 in a central one; 12 is bzip2.
        patch_header_field(&bzip, 8, 10, 12);
        let cp = Classpath::load(&[bzip]);
        assert!(matches!(
            only_problem(&cp),
            ProblemKind::UnsupportedCompression { .. }
        ));

        let locked = tmp.path().join("locked.jar");
        write_jar(&locked, &[("A.class", b"A")], CompressionMethod::Stored);
        // General purpose flags: offset 6 locally, 8 centrally; bit 0 marks encryption.
        patch_header_field(&locked, 6, 8, 1);
        let cp = Classpath::load(&[locked]);
        assert_eq!(only_problem(&cp), &ProblemKind::Encrypted);
    }

    #[test]
    fn missing_entry_is_a_warning() {
        let cp = Classpath::load(&[PathBuf::from("/nonexistent/brolgac/classes")]);
        assert_eq!(only_problem(&cp), &ProblemKind::MissingEntry);
        assert!(!cp.refused());
    }

    #[test]
    fn a_symlink_out_of_its_root_is_not_followed() {
        let tmp = tempfile::TempDir::new().unwrap();
        let root = tmp.path().join("root");
        fs::create_dir_all(root.join("pkg")).unwrap();
        fs::write(tmp.path().join("secret.env"), b"KEY=1").unwrap();
        fs::write(root.join("pkg/inside.txt"), b"in").unwrap();
        std::os::unix::fs::symlink(tmp.path().join("secret.env"), root.join("pkg/.env")).unwrap();
        std::os::unix::fs::symlink(root.join("pkg/inside.txt"), root.join("pkg/alias.txt"))
            .unwrap();
        let cp = Classpath::load(std::slice::from_ref(&root));
        let names: Vec<_> = cp.resources.iter().map(|r| r.name.as_str()).collect();
        assert_eq!(names, ["pkg/alias.txt", "pkg/inside.txt"]);
        assert_eq!(only_problem(&cp), &ProblemKind::LinkOutsideRoot);
        assert_eq!(cp.problems[0].entry.as_deref(), Some("pkg/.env"));
        assert!(!cp.refused());
    }

    #[test]
    fn a_manifest_entry_outside_the_jar_folder_is_refused() {
        let tmp = tempfile::TempDir::new().unwrap();
        let lib = tmp.path().join("lib");
        let outside = tmp.path().join("outside");
        fs::create_dir_all(lib.join("deps")).unwrap();
        fs::create_dir_all(&outside).unwrap();
        fs::write(outside.join("Evil.class"), b"x").unwrap();
        fs::write(lib.join("deps/Dep.class"), b"d").unwrap();
        for (entry, followed) in [
            ("../outside/", false),
            (outside.to_str().unwrap(), false),
            ("deps/", true),
        ] {
            let jar = lib.join("app.jar");
            let manifest = format!("Manifest-Version: 1.0\r\nClass-Path: {entry}\r\n\r\n");
            write_jar(
                &jar,
                &[("META-INF/MANIFEST.MF", manifest.as_bytes())],
                CompressionMethod::Stored,
            );
            let cp = Classpath::load(std::slice::from_ref(&jar));
            assert!(class_bytes(&cp, "Evil").is_none(), "{entry}");
            if followed {
                assert_eq!(class_bytes(&cp, "Dep"), Some(&b"d"[..]));
                assert!(cp.problems.is_empty(), "{:?}", cp.problems);
                assert_eq!(cp.followed_manifest_entries, [lib.join("deps/")]);
            } else {
                assert!(
                    matches!(
                        only_problem(&cp),
                        ProblemKind::ManifestEntryOutsideJarFolder
                    ),
                    "{entry}: {:?}",
                    cp.problems
                );
                assert_eq!(cp.problems[0].entry.as_deref(), Some(entry));
                assert!(cp.refused());
                assert!(cp.followed_manifest_entries.is_empty());
            }
        }
    }

    #[test]
    fn only_files_and_directories_are_opened() {
        let tmp = tempfile::TempDir::new().unwrap();
        let fifo = tmp.path().join("pipe.jar");
        let status = std::process::Command::new("mkfifo")
            .arg(&fifo)
            .status()
            .unwrap();
        assert!(status.success());
        let cp = Classpath::load(std::slice::from_ref(&fifo));
        assert_eq!(only_problem(&cp), &ProblemKind::NotFileOrDirectory);
    }

    #[test]
    fn directory_classes_count_toward_the_limits() {
        let tmp = tempfile::TempDir::new().unwrap();
        let (a, b) = (tmp.path().join("a"), tmp.path().join("b"));
        fs::create_dir_all(&a).unwrap();
        fs::create_dir_all(&b).unwrap();
        fs::write(a.join("Big.class"), vec![0u8; 200]).unwrap();
        fs::write(a.join("One.class"), vec![0u8; 60]).unwrap();
        fs::write(b.join("Two.class"), vec![0u8; 60]).unwrap();
        let limits = Limits {
            max_entries: 100,
            max_entry_bytes: 100,
            max_total_bytes: 100,
            ..Limits::default()
        };
        let cp = Classpath::load_with_limits(std::slice::from_ref(&a), limits);
        assert!(
            matches!(only_problem(&cp), ProblemKind::TooLarge { .. }),
            "{:?}",
            cp.problems
        );
        fs::remove_file(a.join("Big.class")).unwrap();
        // Each folder is under the total; together they are over it.
        let cp = Classpath::load_with_limits(&[a, b], limits);
        assert!(
            matches!(only_problem(&cp), ProblemKind::TooLarge { .. }),
            "{:?}",
            cp.problems
        );
    }

    #[test]
    fn version_folders_must_be_canonical_numbers() {
        let tmp = tempfile::TempDir::new().unwrap();
        let jar = tmp.path().join("mr.jar");
        write_jar(
            &jar,
            &[
                (
                    "META-INF/MANIFEST.MF",
                    b"Manifest-Version: 1.0\r\nMulti-Release: true\r\n\r\n",
                ),
                ("A.class", b"base"),
                ("META-INF/versions/09/A.class", b"zero-nine"),
                ("META-INF/versions/9/A.class", b"nine"),
            ],
            CompressionMethod::Stored,
        );
        let cp = Classpath::load(std::slice::from_ref(&jar));
        assert_eq!(class_bytes(&cp, "A"), Some(&b"nine"[..]));
    }

    #[test]
    fn a_refused_folder_stops_loading_without_underflow() {
        let tmp = tempfile::tempdir().unwrap();
        let dir = tmp.path().join("dir");
        fs::create_dir(&dir).unwrap();
        fs::write(dir.join("A.class"), vec![0u8; 60]).unwrap();
        fs::write(dir.join("B.class"), vec![0u8; 60]).unwrap();
        let jar = tmp.path().join("lib.jar");
        write_jar(&jar, &[("C.class", b"c")], CompressionMethod::Stored);
        let limits = Limits {
            max_total_bytes: 100,
            ..Limits::default()
        };
        let cp = Classpath::load_with_limits(&[dir, jar], limits);
        assert!(
            matches!(only_problem(&cp), ProblemKind::TooLarge { .. }),
            "{:?}",
            cp.problems
        );
        assert!(cp.classes.is_empty(), "loading stops at the first limit");
    }

    #[test]
    fn the_entry_budget_covers_the_whole_class_path() {
        let tmp = tempfile::tempdir().unwrap();
        let (a, b) = (tmp.path().join("a"), tmp.path().join("b"));
        fs::create_dir(&a).unwrap();
        fs::create_dir(&b).unwrap();
        for name in ["A1.class", "A2.class", "A3.class"] {
            fs::write(a.join(name), b"x").unwrap();
        }
        let jar = tmp.path().join("lib.jar");
        write_jar(
            &jar,
            &[("B1.class", b"x"), ("B2.class", b"x"), ("B3.class", b"x")],
            CompressionMethod::Stored,
        );
        for name in ["B1.class", "B2.class", "B3.class"] {
            fs::write(b.join(name), b"x").unwrap();
        }
        let limits = Limits {
            max_entries: 5,
            ..Limits::default()
        };
        for second in [b, jar] {
            let cp = Classpath::load_with_limits(&[a.clone(), second], limits);
            assert!(
                matches!(only_problem(&cp), ProblemKind::TooLarge { limit } if limit.contains("entries")),
                "{:?}",
                cp.problems
            );
        }
    }

    #[test]
    fn deep_folders_and_manifest_chains_are_bounded() {
        let tmp = tempfile::tempdir().unwrap();
        let limits = Limits {
            max_depth: 4,
            ..Limits::default()
        };
        let root = tmp.path().join("deep");
        fs::create_dir_all(root.join("a/b/c/d/e/f")).unwrap();
        fs::write(root.join("a/b/c/d/e/f/X.class"), b"x").unwrap();
        let cp = Classpath::load_with_limits(std::slice::from_ref(&root), limits);
        assert!(
            matches!(only_problem(&cp), ProblemKind::TooLarge { limit } if limit.contains("deep")),
            "{:?}",
            cp.problems
        );

        let chain = tmp.path().join("chain");
        fs::create_dir(&chain).unwrap();
        for i in 0..8 {
            let manifest = format!(
                "Manifest-Version: 1.0\r\nClass-Path: j{}.jar\r\n\r\n",
                i + 1
            );
            write_jar(
                &chain.join(format!("j{i}.jar")),
                &[("META-INF/MANIFEST.MF", manifest.as_bytes())],
                CompressionMethod::Stored,
            );
        }
        let cp = Classpath::load_with_limits(&[chain.join("j0.jar")], limits);
        assert!(
            cp.problems.iter().any(|p| matches!(&p.kind,
                ProblemKind::TooLarge { limit } if limit.contains("manifest"))),
            "{:?}",
            cp.problems
        );
    }

    #[test]
    fn manifest_entries_are_decoded_before_containment() {
        let tmp = tempfile::tempdir().unwrap();
        let lib = tmp.path().join("lib");
        fs::create_dir(&lib).unwrap();
        write_jar(
            &lib.join("my lib.jar"),
            &[("A.class", b"a")],
            CompressionMethod::Stored,
        );
        write_jar(
            &tmp.path().join("out.jar"),
            &[("B.class", b"b")],
            CompressionMethod::Stored,
        );
        write_jar(
            &lib.join("app.jar"),
            &[(
                "META-INF/MANIFEST.MF",
                b"Manifest-Version: 1.0\r\nClass-Path: my%20lib.jar %2E%2E/out.jar \
                  file:/etc/x.jar bad%zz.jar bad%+1.jar\r\n\r\n",
            )],
            CompressionMethod::Stored,
        );
        let cp = Classpath::load(&[lib.join("app.jar")]);
        assert_eq!(class_bytes(&cp, "A"), Some(&b"a"[..]));
        assert!(class_bytes(&cp, "B").is_none());
        let refused: Vec<_> = cp
            .problems
            .iter()
            .map(|p| (p.entry.clone().unwrap_or_default(), p.kind.clone()))
            .collect();
        assert_eq!(
            refused,
            [
                (
                    "%2E%2E/out.jar".to_owned(),
                    ProblemKind::ManifestEntryOutsideJarFolder
                ),
                (
                    "file:/etc/x.jar".to_owned(),
                    ProblemKind::ManifestEntryOutsideJarFolder
                ),
                ("bad%zz.jar".to_owned(), ProblemKind::MalformedManifestEntry),
                ("bad%+1.jar".to_owned(), ProblemKind::MalformedManifestEntry),
            ]
        );
    }

    #[test]
    fn the_jar_folder_of_a_bare_name_is_the_current_directory() {
        assert_eq!(jar_folder(Path::new("app.jar")), Path::new("."));
        assert_eq!(jar_folder(Path::new("./app.jar")), Path::new("."));
        assert_eq!(jar_folder(Path::new("lib/app.jar")), Path::new("lib"));
        // A folder that cannot be resolved contains nothing.
        assert_eq!(
            inside_folder(Path::new("/nonexistent-brolgac-folder"), "a.jar"),
            None
        );
    }

    #[test]
    fn hidden_names_and_hidden_link_targets_are_marked() {
        let tmp = tempfile::tempdir().unwrap();
        let dir = tmp.path().join("dir");
        fs::create_dir_all(dir.join(".git")).unwrap();
        fs::write(dir.join(".git/config"), b"secret").unwrap();
        fs::write(dir.join(".env"), b"secret").unwrap();
        fs::write(dir.join("plain.txt"), b"plain").unwrap();
        std::os::unix::fs::symlink(".git/config", dir.join("config.txt")).unwrap();
        let cp = Classpath::load(std::slice::from_ref(&dir));
        let mut hidden: Vec<_> = cp
            .resources
            .iter()
            .map(|r| (r.name.as_str(), r.hidden))
            .collect();
        hidden.sort();
        assert_eq!(
            hidden,
            [
                (".env", true),
                (".git/config", true),
                ("config.txt", true),
                ("plain.txt", false)
            ]
        );
    }

    #[test]
    fn resources_are_read_by_name_in_the_order_asked() {
        use crate::resources::ResourceProvider;
        let tmp = tempfile::tempdir().unwrap();
        let jar = tmp.path().join("lib.jar");
        write_jar(
            &jar,
            &[("a.txt", b"A"), ("b.txt", b"BB")],
            CompressionMethod::Deflated,
        );
        let other = tmp.path().join("other.jar");
        write_jar(&other, &[("c.txt", b"CCC")], CompressionMethod::Stored);
        let dir = tmp.path().join("dir");
        fs::create_dir(&dir).unwrap();
        fs::write(dir.join("d.txt"), "DDDD").unwrap();
        let cp = Classpath::load(&[jar, dir, other]);
        let names = ["c.txt", "b.txt", "d.txt", "a.txt"].map(str::to_owned);
        assert_eq!(
            cp.read_resources(&names).unwrap(),
            [
                b"CCC".to_vec(),
                b"BB".to_vec(),
                b"DDDD".to_vec(),
                b"A".to_vec()
            ]
        );
    }

    #[test]
    fn a_failed_read_names_the_file_or_jar() {
        use crate::resources::ResourceProvider;
        let tmp = tempfile::tempdir().unwrap();
        let jar = tmp.path().join("lib.jar");
        write_jar(&jar, &[("a.txt", b"A")], CompressionMethod::Stored);
        let dir = tmp.path().join("dir");
        fs::create_dir(&dir).unwrap();
        let removed = dir.join("removed.txt");
        let grown = dir.join("grown.txt");
        fs::write(&removed, "R").unwrap();
        fs::write(&grown, "G").unwrap();
        let cp = Classpath::load(&[jar.clone(), dir]);
        fs::remove_file(&jar).unwrap();
        fs::remove_file(&removed).unwrap();
        fs::write(&grown, "GG").unwrap();
        for (name, origin) in [
            ("a.txt", &jar),
            ("removed.txt", &removed),
            ("grown.txt", &grown),
        ] {
            let error = cp.read_resources(&[name.to_owned()]).unwrap_err();
            assert_eq!(error.origin, origin.display().to_string(), "{error}");
        }
    }

    #[test]
    fn main_class_comes_from_the_accepted_jar_under_any_limits() {
        let tmp = tempfile::tempdir().unwrap();
        let jar = tmp.path().join("app.jar");
        write_jar(
            &jar,
            &[
                ("META-INF/MANIFEST.MF", b"Main-Class: app.Main\r\n\r\n"),
                ("app/Main.class", b"m"),
                ("r.txt", b"r"),
            ],
            CompressionMethod::Stored,
        );
        let refusing = Limits {
            max_entries: 2,
            ..Limits::default()
        };
        let cp = Classpath::load_with_limits(std::slice::from_ref(&jar), refusing);
        assert!(cp.refused());
        assert_eq!(cp.main_class, None);

        let unbounded = Limits {
            max_entries: usize::MAX,
            max_entry_bytes: u64::MAX,
            max_total_bytes: u64::MAX,
            max_depth: usize::MAX,
        };
        let dir = tmp.path().join("dir");
        fs::create_dir(&dir).unwrap();
        fs::write(dir.join("d.txt"), "d").unwrap();
        let cp = Classpath::load_with_limits(std::slice::from_ref(&jar), unbounded);
        assert_eq!(cp.main_class.as_deref(), Some("app/Main"));
        let cp = Classpath::load_with_limits(&[dir, jar], unbounded);
        assert!(cp.problems.is_empty(), "{:?}", cp.problems);
        assert_eq!(cp.main_class, None);
    }
}

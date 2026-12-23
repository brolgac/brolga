//! The language and region of the system settings, which macOS keeps in the user's preferences.
//!
//! CoreFoundation answers, and it reads `-AppleLanguages` and `-AppleLocale` in the program's
//! arguments first, on the JVM too. It is loaded when the default locale is first needed, so that a
//! program that never asks loads and links nothing for it.

use std::{
    ffi::{CStr, c_char, c_long, c_void},
    mem, ptr,
    sync::OnceLock,
};

/// What the settings say, both as CoreFoundation spells them.
#[derive(Debug, Default)]
pub(super) struct Settings {
    /// The first preferred language, such as `de`, `de-CH` or `zh-Hant-TW`. Empty when there is none.
    pub(super) language: Vec<u8>,
    /// The locale of the formats, such as `de_CH` or `en_US@rg=dezzzz`.
    pub(super) formats: Vec<u8>,
}

/// The settings when the program first asked, as the JVM reads them once.
pub(super) fn settings() -> &'static Settings {
    static SETTINGS: OnceLock<Settings> = OnceLock::new();
    SETTINGS.get_or_init(on_a_thread_of_its_own)
}

/// Reads the settings on a new thread, since the calls need more stack than a Java thread may have
/// left. With every signal blocked there, no handler runs on it. A program that is refused the thread
/// ends, since going on would give it another locale without a word.
fn on_a_thread_of_its_own() -> Settings {
    extern "C" fn read_into(settings: *mut c_void) -> *mut c_void {
        // SAFETY: The thread that waits for this one passed a `Settings` that nothing else uses.
        unsafe { *settings.cast::<Settings>() = read() };
        ptr::null_mut()
    }

    let mut settings = Settings::default();
    let mut thread: libc::pthread_t = 0;
    // SAFETY: A zeroed set is a valid one to fill or overwrite, and every pointer is to a live
    // local. `settings` outlives the thread, which is joined here.
    unsafe {
        let mut all: libc::sigset_t = mem::zeroed();
        let mut before: libc::sigset_t = mem::zeroed();
        libc::sigfillset(&mut all);
        assert_eq!(
            libc::pthread_sigmask(libc::SIG_SETMASK, &all, &mut before),
            0
        );
        let argument = (&raw mut settings).cast();
        let made = libc::pthread_create(&mut thread, ptr::null(), read_into, argument);
        assert_eq!(
            libc::pthread_sigmask(libc::SIG_SETMASK, &before, ptr::null_mut()),
            0
        );
        if made != 0 {
            crate::report(format_args!(
                "Error: cannot start the thread that reads the language settings: \
                 pthread_create: {}",
                std::io::Error::from_raw_os_error(made)
            ));
            std::process::exit(1);
        }
        assert_eq!(libc::pthread_join(thread, ptr::null_mut()), 0);
    }
    settings
}

type Object = *const c_void;

/// `kCFStringEncodingUTF8`.
const UTF_8: u32 = 0x0800_0100;

/// The calls used here, by the names and types of the framework's headers.
struct CoreFoundation {
    preferred_languages: unsafe extern "C" fn() -> Object,
    count: unsafe extern "C" fn(Object) -> c_long,
    value_at: unsafe extern "C" fn(Object, c_long) -> Object,
    current_locale: unsafe extern "C" fn() -> Object,
    identifier: unsafe extern "C" fn(Object) -> Object,
    text: unsafe extern "C" fn(Object, *mut c_char, c_long, u32) -> u8,
    release: unsafe extern "C" fn(Object),
}

impl CoreFoundation {
    /// Loads the framework, which then stays. None when it or one of the names is missing.
    fn load() -> Option<Self> {
        let path = c"/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation";
        // SAFETY: The path is a C string, and the framework's initializers have no conditions.
        let library = unsafe { libc::dlopen(path.as_ptr(), libc::RTLD_LAZY | libc::RTLD_LOCAL) };
        if library.is_null() {
            return None;
        }
        let find = |name: &CStr| {
            // SAFETY: `library` is open and the name is a C string.
            let found = unsafe { libc::dlsym(library, name.as_ptr()) };
            (!found.is_null()).then_some(found)
        };
        // SAFETY: Each name is a function of the type its field has.
        unsafe {
            Some(Self {
                preferred_languages: mem::transmute::<*mut c_void, unsafe extern "C" fn() -> Object>(
                    find(c"CFLocaleCopyPreferredLanguages")?,
                ),
                count: mem::transmute::<*mut c_void, unsafe extern "C" fn(Object) -> c_long>(find(
                    c"CFArrayGetCount",
                )?),
                value_at: mem::transmute::<
                    *mut c_void,
                    unsafe extern "C" fn(Object, c_long) -> Object,
                >(find(c"CFArrayGetValueAtIndex")?),
                current_locale: mem::transmute::<*mut c_void, unsafe extern "C" fn() -> Object>(
                    find(c"CFLocaleCopyCurrent")?,
                ),
                identifier: mem::transmute::<*mut c_void, unsafe extern "C" fn(Object) -> Object>(
                    find(c"CFLocaleGetIdentifier")?,
                ),
                text: mem::transmute::<
                    *mut c_void,
                    unsafe extern "C" fn(Object, *mut c_char, c_long, u32) -> u8,
                >(find(c"CFStringGetCString")?),
                release: mem::transmute::<*mut c_void, unsafe extern "C" fn(Object)>(find(
                    c"CFRelease",
                )?),
            })
        }
    }

    /// The characters of a `CFString`. Empty for null and for one longer than any locale's name.
    ///
    /// # Safety
    /// `string` must be null or a live `CFString`.
    unsafe fn bytes_of(&self, string: Object) -> Vec<u8> {
        let mut buffer = [0 as c_char; 256];
        let room = c_long::try_from(buffer.len()).expect("a small length");
        // SAFETY: The caller's promise, and `buffer` has the room it is said to have.
        if string.is_null() || unsafe { (self.text)(string, buffer.as_mut_ptr(), room, UTF_8) } == 0
        {
            return Vec::new();
        }
        // SAFETY: The call succeeded, so it ended the text with a NUL.
        unsafe { CStr::from_ptr(buffer.as_ptr()) }
            .to_bytes()
            .to_vec()
    }
}

fn read() -> Settings {
    let library = CoreFoundation::load().expect("every macOS has CoreFoundation and these calls");
    let mut settings = Settings::default();
    // SAFETY: A copied object is live until it is released here, once, and what is got from it is
    // live for as long. The list holds strings, and an identifier is one.
    unsafe {
        let languages = (library.preferred_languages)();
        if !languages.is_null() {
            if (library.count)(languages) > 0 {
                settings.language = library.bytes_of((library.value_at)(languages, 0));
            }
            (library.release)(languages);
        }
        let locale = (library.current_locale)();
        if !locale.is_null() {
            settings.formats = library.bytes_of((library.identifier)(locale));
            (library.release)(locale);
        }
    }
    settings
}

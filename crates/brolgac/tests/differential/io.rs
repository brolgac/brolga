//! Files, descriptors, byte and character streams, standard input and scanners.

use std::{
    ffi::CString,
    fs,
    io::{BufRead, BufReader, Read, Write},
    net::{TcpListener, TcpStream},
    os::unix::ffi::OsStringExt,
    path::{Path, PathBuf},
    process::{Command, Stdio},
    sync::mpsc,
    thread,
    time::Duration,
};

use brolgac::OptConfig;
use tempfile::TempDir;

use super::common::{
    ISO_8859_15_LOCALE, Invocation, IrText, apply_trace_rule, assert_class_dir_parity_all_modes,
    assert_class_dir_parity_in, assert_fixture_merged_streams_parity,
    assert_fixture_parity_all_modes, assert_fixture_parity_keeping_ir,
    assert_fixture_parity_with_args, assert_fixture_parity_with_stdin,
    assert_native_output_all_modes, assert_native_output_all_modes_with, assert_same_output,
    build_fixture_natively, check_natively_in_all_modes_within, collect_files_with_ext,
    compile_and_run_classpath, compile_java_stages, compile_program_to_executable_with_opts,
    fixtures_dir, iso_8859_15_locale_is_installed, java_classpath, javac_with_stdlib,
    jit_arguments, join_rethrowing, optimizer_runs, run_fixture_natively, run_tool,
    runtime_staticlib, stdlib_classes, under_asan, under_gc_stress, workspace_root,
};
use crate::{
    oracle,
    platform::on_linux,
    test_program::{self, RunLimits, TestProgram},
};

#[path = "io/deadline.rs"]
mod deadline;

#[path = "io/relay.rs"]
mod relay;

#[path = "io/tls.rs"]
mod tls;

/// The environment for a fixture that counts its open descriptors.
fn descriptor_environment() -> &'static [(&'static str, &'static str)] {
    if on_linux("needs a macOS port: open descriptors are listed through `/proc/self/fd`") {
        &[]
    } else {
        &[("NO_DESCRIPTOR_LIST", "1")]
    }
}

/// Runs the single-file fixture in all three modes, each run in a fresh working directory that
/// `setup` fills first.
fn assert_fixture_parity_in_scratch_dir(class_name: &str, env: &[(&str, &str)], setup: fn(&Path)) {
    let workdir = TempDir::new().expect("failed to create temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join(format!("{class_name}.java"))]],
        workdir.path(),
    );
    assert_class_dir_parity_in(
        workdir.path(),
        class_name,
        &[Invocation {
            env,
            ..Default::default()
        }],
        Default::default(),
        Some(setup),
        IrText::Drop,
    );
}

/// The environment of the URI fixtures, which print text outside US-ASCII and name files by it.
const UTF_8_LOCALE: &[(&str, &str)] = &[("LC_ALL", "C.UTF-8")];

/// Runs a URI fixture with all of its generated cases, or one in fifty under GC stress and ASan.
fn assert_uri_fixture_parity(class_name: &str) {
    let step = if under_gc_stress() || under_asan() {
        "50"
    } else {
        "1"
    };
    assert_fixture_parity_all_modes(class_name, &[("LC_ALL", "C.UTF-8"), ("URI_STEP", step)]);
}

#[test]
fn a_uri_reads_the_same_parts_from_a_string_as_on_the_jvm() {
    assert_uri_fixture_parity("UriParsing");
}

#[test]
fn uri_constructors_and_operations_match_the_jvm() {
    assert_uri_fixture_parity("UriOperations");
}

#[test]
fn a_file_takes_and_refuses_the_uris_the_jvm_does() {
    assert_fixture_parity_all_modes("UriConversions", UTF_8_LOCALE);
}

#[test]
fn files_available_and_ready_answer_as_on_the_jvm() {
    if !on_linux("needs a macOS port: reads fifos, `/proc` and `/sys`") {
        return;
    }
    assert_fixture_parity_in_scratch_dir("FilesAvailable", &[], |workdir| {
        let made = Command::new("mkfifo")
            .args(["nio", "fis"])
            .current_dir(workdir)
            .status()
            .expect("failed to run mkfifo");
        assert!(made.success(), "mkfifo failed");
    });
}

#[test]
fn readers_and_writers_end_close_and_fail_as_on_the_jvm() {
    assert_fixture_parity_all_modes("ReadersAndWriters", &[]);
}

/// A range that does not fit throws the JVM's class of exception from each writer.
#[test]
fn writers_refuse_a_range_as_on_the_jvm() {
    assert_fixture_parity_all_modes("WriterRanges", &[]);
}

#[test]
fn url_encoding_and_decoding_match_the_jvm() {
    assert_uri_fixture_parity("UrlCoding");
}

#[test]
fn files_and_paths_convert_to_and_from_file_uris_as_on_the_jvm() {
    assert_fixture_parity_in_scratch_dir("UriFiles", UTF_8_LOCALE, |dir| {
        use std::os::unix::{ffi::OsStrExt, fs::symlink};
        fs::create_dir_all(dir.join("folder/inner")).expect("create folders");
        for name in [
            "plain.txt",
            "with space",
            "a%b",
            "a#b",
            "a?b",
            "a[1]",
            "a:b",
            "back\\slash",
            "\u{e9} \u{fc}",
            "\u{65e5}\u{672c}",
            "emoji \u{1f600}",
            "e\u{301}",
            "new\nline",
        ] {
            fs::write(dir.join(name), name).expect("create file");
        }
        // Linux names are bytes; these two are not UTF-8.
        if on_linux("needs a macOS port: a name that is not UTF-8 cannot be created") {
            let raw = std::ffi::OsStr::from_bytes;
            fs::write(dir.join(raw(b"bad-\xff")), "bytes").expect("create file");
            fs::create_dir(dir.join(raw(b"dir-\xfe"))).expect("create folder");
        }
        symlink("folder", dir.join("link-to-folder")).expect("link a folder");
        symlink("plain.txt", dir.join("link-to-file")).expect("link a file");
        symlink("nowhere", dir.join("dangling")).expect("link nothing");
    });
}

/// On macOS `java.io.File` composes the names it finds, and `java.nio.file` does not.
#[test]
fn decomposed_file_names_are_given_in_the_form_the_jvm_gives() {
    assert_fixture_parity_in_scratch_dir("DecomposedNames", UTF_8_LOCALE, |_| {});
}

/// On macOS the JVM lists this name as another one, which no file there has.
#[test]
fn a_listed_name_with_a_mark_outside_the_bmp_is_the_files() {
    let (workdir, exe) = build_fixture_natively("ListedNamesExist");
    let out = Command::new(exe)
        .current_dir(workdir.path())
        .envs(UTF_8_LOCALE.iter().copied())
        .test_output("ListedNamesExist");
    assert!(out.status.success(), "{out:?}");
    assert_eq!(
        String::from_utf8_lossy(&out.stdout),
        "true\ntrue true\ntrue true\n"
    );
}

#[test]
fn a_path_uri_escapes_each_byte_of_a_name_as_on_the_jvm() {
    if !iso_8859_15_locale_is_installed() {
        eprintln!("SKIP locale: {ISO_8859_15_LOCALE} is not installed");
        return;
    }
    assert_fixture_parity_all_modes(
        "UriFiles",
        &[("LC_ALL", ISO_8859_15_LOCALE), ("URI_BYTES", "1")],
    );
}

#[test]
fn a_path_uri_escape_is_read_in_the_charset_of_file_names_as_on_the_jvm() {
    if !iso_8859_15_locale_is_installed() {
        eprintln!("SKIP locale: {ISO_8859_15_LOCALE} is not installed");
        return;
    }
    assert_fixture_parity_all_modes("PathFromUriBytes", &[("LC_ALL", ISO_8859_15_LOCALE)]);
}

/// A path holds text, so `Path.of(URI)` refuses escaped bytes that are none, where a JVM keeps
/// them.
#[test]
fn a_path_uri_that_is_not_text_is_refused() {
    let forms = |uri: &str, result: &str| {
        ["Path.of", "Paths.get", "File"].map(|call| format!("{call} {uri} {result}"))
    };
    let replaced = "file:///no/%EF%BF%BD";
    let mut locales = vec![("C.UTF-8", "UTF-8")];
    if on_linux("needs a macOS expectation: file names there are UTF-8 in every locale") {
        locales.push(("C", "US-ASCII"));
    }
    for (locale, charset) in locales {
        let ascii = charset == "US-ASCII";
        let refused = format!(
            "IllegalArgumentException: Escaped bytes are not {charset} text, \
             so a path cannot hold them"
        );
        // `File` decodes as `URI` does, and US-ASCII has no U+FFFD to hold the result.
        let decoded = if ascii {
            "InvalidPathException"
        } else {
            replaced
        };
        let kept = |uri: &'static str| if ascii { refused.as_str() } else { uri };
        let mut expected = Vec::new();
        for uri in [
            "file:///no/%FF",
            "file:///no/%FE",
            "file:///no/%E9",
            "file:///no/%ED%A0%80",
            "file:///no/%C0%AF",
            "file:///no/%FF/",
            "file:////no/%FF",
        ] {
            let file = if uri == "file:///no/%C0%AF" && !ascii {
                "file:///no/%EF%BF%BD%EF%BF%BD"
            } else {
                decoded
            };
            let [path, paths, _] = forms(uri, &refused);
            let [.., of_file] = forms(uri, file);
            expected.extend([path, paths, of_file]);
        }
        let nul = "file:///%FF/%00";
        let [path, paths, _] = forms(nul, "IllegalArgumentException: Nul character not allowed");
        let [.., of_file] = forms(nul, "InvalidPathException");
        expected.extend([path, paths, of_file]);
        for (uri, text) in [
            ("file:///no/%C3%A9", "file:///no/%C3%A9"),
            ("file:///no/%EF%BF%BD", replaced),
        ] {
            let [path, paths, _] = forms(uri, kept(text));
            let [.., of_file] = forms(uri, if ascii { "InvalidPathException" } else { text });
            expected.extend([path, paths, of_file]);
        }
        expected.extend(forms("file:///no/a+%41", "file:///no/a+A"));
        expected.extend(forms("file:/no/%FF", decoded));
        expected.extend(forms("FILE:///no/%FF", decoded));
        assert_eq!(
            run_fixture_natively("PathFromUriNotText", &[("LC_ALL", locale)], &[]).trim_end(),
            expected.join("\n"),
            "{locale}"
        );
    }
}

/// `File` and `Path` convert to and from `URI`, and a program that uses neither conversion links
/// none of `java.net`.
#[test]
fn url_parsing_matches_openjdk() {
    assert_fixture_parity_all_modes("UrlParsing", &[("LC_ALL", "C.UTF-8")]);
}

#[test]
fn url_operations_match_openjdk() {
    assert_fixture_parity_all_modes("UrlOperations", &[("LC_ALL", "C.UTF-8")]);
}

/// What a subclass of `URLConnection` is asked, and its flags, properties and refusals.
#[test]
fn url_connection_state_matches_openjdk() {
    assert_fixture_parity_all_modes("UrlConnectionState", &URL_ENV);
}

#[test]
fn file_urls_read_files_and_folders_as_openjdk_does() {
    assert_fixture_parity_all_modes("UrlFile", &URL_ENV);
}

#[test]
fn content_types_are_guessed_as_openjdk_guesses_them() {
    assert_fixture_parity_all_modes("UrlContentTypes", &URL_ENV);
}

#[test]
fn content_types_are_read_from_first_bytes_as_openjdk_reads_them() {
    assert_fixture_parity_all_modes("UrlContentStarts", &URL_ENV);
}

#[test]
fn a_programs_own_url_handler_opens_connections_as_on_openjdk() {
    assert_fixture_parity_all_modes("UrlOwnHandler", &URL_ENV);
}

#[test]
fn url_content_comes_from_the_handler_openjdk_picks() {
    assert_fixture_parity_all_modes("UrlContent", &URL_ENV);
}

#[test]
fn a_content_handler_factory_set_late_is_not_asked_about_earlier_types() {
    assert_fixture_parity_all_modes("UrlContentLateFactory", &URL_ENV);
}

#[test]
fn url_connections_differ_from_openjdk_where_intended() {
    assert_native_output_all_modes(
        "UrlConnectionDifferences",
        include_str!("../../../../tests/fixtures/UrlConnectionDifferences.expected"),
    );
}

#[test]
fn http_url_requests_and_answer_heads_match_openjdk() {
    assert_fixture_parity_all_modes("UrlHttpHeaders", &URL_ENV);
}

#[test]
fn http_url_errors_and_state_checks_match_openjdk() {
    assert_fixture_parity_all_modes("UrlHttpErrors", &URL_ENV);
}

#[test]
fn http_url_connections_are_kept_and_ended_as_on_openjdk() {
    assert_fixture_parity_all_modes("UrlHttpConnections", &URL_ENV);
}

#[test]
fn http_url_request_bodies_match_openjdk() {
    assert_fixture_parity_all_modes("UrlHttpBodies", &URL_ENV);
}

#[test]
fn http_url_waits_for_continue_as_on_openjdk() {
    assert_fixture_parity_all_modes("UrlHttpContinue", &URL_ENV);
}

#[test]
fn url_request_fields_are_sent_and_redirected_as_on_openjdk() {
    assert_fixture_parity_all_modes("UrlRequestFields", &URL_ENV);
}

#[test]
fn file_url_hosts_are_local_as_on_openjdk() {
    assert_fixture_parity_all_modes("UrlFileHosts", &URL_ENV);
}

#[test]
fn http_url_limits_are_as_on_openjdk() {
    assert_fixture_parity_all_modes("UrlHttpLimits", &URL_ENV);
}

#[test]
fn http_url_redirects_are_followed_as_on_openjdk() {
    assert_fixture_parity_all_modes("UrlHttpRedirects", &URL_ENV);
}

#[test]
fn http_url_cookies_go_through_the_handler_as_on_openjdk() {
    assert_fixture_parity_all_modes("UrlHttpCookies", &URL_ENV);
}

#[test]
fn http_url_cookies_are_the_same_when_a_request_is_sent_again() {
    assert_fixture_parity_all_modes("UrlHttpCookiesResent", &URL_ENV);
}

#[test]
fn http_url_basic_authentication_matches_openjdk() {
    assert_fixture_parity_all_modes("UrlHttpAuth", &URL_ENV);
}

#[test]
fn http_url_connections_take_an_authenticator_when_openjdk_does() {
    assert_fixture_parity_all_modes("UrlHttpSetAuthenticator", &URL_ENV);
}

#[test]
fn http_url_connections_keep_nothing_of_a_dropped_authenticator() {
    assert_native_output_all_modes(
        "UrlHttpAuthenticators",
        include_str!("../../../../tests/fixtures/UrlHttpAuthenticators.expected"),
    );
}

#[test]
fn http_url_content_keeps_nothing_of_a_type_without_a_handler() {
    assert_native_output_all_modes(
        "UrlHttpContentTypes",
        include_str!("../../../../tests/fixtures/UrlHttpContentTypes.expected"),
    );
}

#[test]
fn http_url_proxies_and_properties_match_openjdk() {
    assert_fixture_parity_all_modes("UrlHttpProxy", &URL_ENV);
}

#[test]
fn status_lines_of_a_programs_own_connection_are_read_as_on_openjdk() {
    assert_fixture_parity_all_modes("UrlStatusLines", UTF_8_LOCALE);
}

#[test]
fn header_dates_of_a_programs_own_connection_are_read_as_on_openjdk() {
    assert_fixture_parity_all_modes("UrlHeaderDates", &[]);
}

#[test]
fn http_urls_refuse_ambiguous_answers_and_unsafe_requests() {
    assert_native_output_all_modes(
        "UrlHttpStrict",
        include_str!("../../../../tests/fixtures/UrlHttpStrict.expected"),
    );
}

#[test]
fn url_connections_for_jar_ftp_and_jrt_fail_when_they_are_opened() {
    assert_native_output_all_modes(
        "UrlOtherProtocols",
        include_str!("../../../../tests/fixtures/UrlOtherProtocols.expected"),
    );
}

/// The providers of URL handlers and content handlers that service files list.
#[test]
fn listed_url_and_content_handler_providers_are_asked_as_on_openjdk() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    let sources = fixtures_dir().join("urlproviders");
    compile_java_stages(&[vec![sources.join("UrlProviders.java")]], workdir.path());
    let services = workdir.path().join("META-INF/services");
    fs::create_dir_all(&services).expect("services folder");
    for service in [
        "java.net.ContentHandlerFactory",
        "java.net.spi.URLStreamHandlerProvider",
    ] {
        fs::copy(sources.join(service), services.join(service)).expect("copy a service file");
    }
    // The compiler reads service files from the class path it is given, as the binary does.
    assert_eq!(
        compile_and_run_classpath(workdir.path(), ".", Some("UrlProviders")),
        java_classpath(workdir.path(), ".", "UrlProviders"),
    );
}

/// Without a way to set a factory, the listed ones are still asked once for each type.
#[test]
fn listed_content_handler_factories_that_decline_are_asked_once_for_a_type() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    let source = fixtures_dir().join("urlproviders/UrlDeclinedTypes.java");
    compile_java_stages(&[vec![source]], workdir.path());
    let services = workdir.path().join("META-INF/services");
    fs::create_dir_all(&services).expect("services folder");
    fs::write(
        services.join("java.net.ContentHandlerFactory"),
        "UrlDeclinedTypes$First\nUrlDeclinedTypes$Second\n",
    )
    .expect("write a service file");
    assert_eq!(
        compile_and_run_classpath(workdir.path(), ".", Some("UrlDeclinedTypes")),
        java_classpath(workdir.path(), ".", "UrlDeclinedTypes"),
    );
}

/// A factory the program sets is asked about an image or sound type; a listed one is not.
#[test]
fn listed_content_handler_factories_are_not_asked_about_image_and_sound_types() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    let source = fixtures_dir().join("urlproviders/UrlListedMediaTypes.java");
    compile_java_stages(&[vec![source]], workdir.path());
    let services = workdir.path().join("META-INF/services");
    fs::create_dir_all(&services).expect("services folder");
    fs::write(
        services.join("java.net.ContentHandlerFactory"),
        "UrlListedMediaTypes$Listed\n",
    )
    .expect("write a service file");
    assert_eq!(
        compile_and_run_classpath(workdir.path(), ".", Some("UrlListedMediaTypes")),
        java_classpath(workdir.path(), ".", "UrlListedMediaTypes"),
    );
}

const URL_ENV: [(&str, &str); 2] = [("LC_ALL", "C.UTF-8"), ("TZ", "Europe/Berlin")];

/// The whole names of `java.net.IDN`: every dot, flag and length, the ACE prefix, and names far
/// longer than a label.
#[test]
fn idn_names_match_openjdk() {
    // Shorter under GC stress and ASan, where every allocation costs a collection or a check.
    let length = if under_gc_stress() || under_asan() {
        "2000"
    } else {
        "100000"
    };
    assert_fixture_parity_with_args("IdnNames", &[length]);
}

/// Each step of ToASCII, ToUnicode and Nameprep that can fail, with the exception and its cause.
#[test]
fn idn_failures_match_openjdk() {
    assert_fixture_parity_all_modes("IdnErrors", &[]);
}

/// Every table of RFC 3454 at the ends of its ranges.
#[test]
fn idn_tables_match_openjdk() {
    assert_fixture_parity_all_modes("IdnTables", &[]);
}

/// A label can hold a dot or a space after its conversion.
#[test]
fn idn_dots_inside_a_label_match_openjdk() {
    assert_fixture_parity_all_modes("IdnDots", &[]);
}

/// The sample strings of RFC 3492.
#[test]
fn idn_punycode_samples_match_openjdk() {
    assert_fixture_parity_all_modes("IdnPunycode", &[]);
}

/// 100,000 random names, to ASCII and back.
#[test]
fn idn_round_trips_match_openjdk() {
    // One name in a hundred under GC stress and ASan.
    let names = if under_gc_stress() || under_asan() {
        "1000"
    } else {
        "100000"
    };
    assert_fixture_parity_with_args("IdnRoundTrips", &[names]);
}

/// Where `IDN` follows RFC 3454 and its own documentation and OpenJDK 25 does not: direction is
/// that of Unicode 3.2 (tables D.1 and D.2), a surrogate on its own is prohibited (table C.5), and
/// a long label gets the documented exception. The fixture's JVM output differs on every line.
#[test]
fn idn_differs_from_openjdk_where_intended() {
    let bidi = "IllegalArgumentException: java.text.ParseException: The input does not conform to \
                the rules for BiDi code points.";
    let long = "IllegalArgumentException: The label in the input is too long";
    let expected = [
        "braille between Hebrew: xn--4dba963x".to_string(),
        format!("Khmer vowel between Hebrew: {bidi}"),
        "unassigned after Latin: xn--a-dec".to_string(),
        "later Arabic after Latin: xn--a-5nd".to_string(),
        "later digit between Hebrew: xn--4dba323d".to_string(),
        format!("later Arabic last: {bidi}"),
        "surrogates around a soft hyphen: IllegalArgumentException: java.text.ParseException: A \
         prohibited code point was found in the input"
            .to_string(),
        format!("257 units: {long}"),
        format!("1001 units: {long}"),
        format!("100000 units: {long}"),
    ];
    assert_eq!(
        run_fixture_natively("IdnDifferences", &[], &[]).trim_end(),
        expected.join("\n")
    );
}

#[test]
fn a_program_using_files_without_uris_links_no_uri_code() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join("UriUnused.java")]],
        workdir.path(),
    );
    let (unopt, opt) = assert_class_dir_parity_in(
        workdir.path(),
        "UriUnused",
        &[Invocation::default()],
        Default::default(),
        Some(|_| {}),
        IrText::Keep,
    );
    for artifacts in [unopt, opt] {
        let ir = artifacts.java_ir_before_opt();
        for prefix in [
            "jm_java_net_",
            "jm_brolga_internal_FileUris_",
            "jm_brolga_internal_Normalization",
        ] {
            assert!(!ir.contains(prefix), "{prefix}");
        }
    }
}

/// Which monitor each public method of the print, buffered and character streams takes, and
/// whether its callbacks into the stream below run under it, row for row against the JVM's lock
/// map.
#[test]
fn streams_lock_what_the_jvm_locks() {
    assert_fixture_parity_all_modes("LockMapStreams", &[]);
}

#[test]
fn utf8_encoding_and_line_counting_match_openjdk_at_every_boundary() {
    assert_fixture_parity_all_modes("TextLoops", &[]);
}

#[test]
fn small_library_methods_behave_as_on_the_jvm() {
    assert_fixture_parity_all_modes("FlaggedMethods", &[]);
}

#[test]
fn rewritten_library_callbacks_match_openjdk() {
    assert_fixture_parity_all_modes("Rewrite464Callbacks", &[]);
}

/// What `Files.copy` from a stream refuses first, calls on the stream and the options, leaves at
/// the target and returns.
#[test]
fn files_copy_from_a_stream_matches_openjdk() {
    assert_fixture_parity_all_modes("FilesCopyStream", &[]);
}

#[test]
fn checksum_values_match_openjdk() {
    assert_fixture_parity_all_modes("ChecksumValues", &[]);
}

/// Long CRC input goes to the runtime where the processor has carry-less multiplication, and
/// stays with the tables where it has not, which a test build of the runtime can be told.
#[test]
fn crcs_match_openjdk_with_and_without_the_processors_instructions() {
    assert_fixture_parity_all_modes("CrcFolds", &[]);
    assert_fixture_parity_all_modes("CrcFolds", &[("JRT_NO_CRC_INSTRUCTIONS", "1")]);
}

/// Heap buffers of each kind, the calls that reach a program's `Checksum` or subclass, and what
/// wrong arguments throw.
#[test]
fn checksums_over_buffers_match_openjdk() {
    assert_fixture_parity_all_modes("ChecksumBuffers", &[]);
}

/// Each call of Deflater in usual and unusual orders, and the bytes made over levels, strategies,
/// flushes, dictionaries and seeded call sequences.
#[test]
fn deflater_calls_match_openjdk() {
    assert_fixture_parity_all_modes("DeflaterCalls", &[]);
}

/// The compressing streams and InflaterOutputStream: their calls, their output and their failures.
#[test]
fn deflater_streams_match_openjdk() {
    assert_fixture_parity_all_modes("DeflaterStreams", &[]);
}

#[test]
fn inflater_stream_calls_preserve_decoder_contracts() {
    assert_fixture_parity_all_modes("InflaterStreamContracts", &[]);
}

/// The compressing streams after a finish or a close that failed, and on a compressor the program
/// drove into its last block: every call returns, and data that cannot be taken is refused.
#[test]
fn deflater_streams_refuse_data_past_the_last_block() {
    assert_native_output_all_modes(
        "DeflaterStreamsEnded",
        include_str!("../../../../tests/fixtures/DeflaterStreamsEnded.expected"),
    );
}

/// After a failed write in `GZIPOutputStream.finish()`, only an `IOException` ends the compressor.
#[test]
fn gzip_finish_ends_its_compressor_only_after_an_io_exception() {
    assert_fixture_parity_all_modes("GzipFinishFailures", &[]);
}

/// How `GZIPOutputStream.finish()` splits its last bytes and the trailer into writes.
#[test]
fn gzip_last_writes_match_openjdk() {
    assert_fixture_parity_all_modes("GzipLastWrites", &[]);
}

/// `GZIPOutputStream.finish` on a compressor the program finished or drained itself.
#[test]
fn gzip_finish_after_the_program_finished_the_compressor_matches_openjdk() {
    assert_fixture_parity_all_modes("GzipOtherFinish", &[]);
}

#[test]
fn inflater_calls_match_openjdk() {
    assert_fixture_parity_all_modes("InflaterCalls", &[]);
}

/// Headers, trailers and members, and the calls each stream makes on the one below it.
#[test]
fn gzip_and_inflater_streams_match_openjdk() {
    assert_fixture_parity_all_modes("GzipStreams", &[]);
}

#[test]
fn inflater_stream_skip_matches_openjdk() {
    assert_fixture_parity_all_modes("InflaterSkip", &[]);
}

/// Each way to read, meeting damaged data, and every call after it.
#[test]
fn inflater_streams_answer_after_damage_as_openjdk_does() {
    assert_fixture_parity_all_modes("InflaterDamage", &[]);
}

#[test]
fn closing_an_inflater_stream_that_fails_matches_openjdk() {
    assert_fixture_parity_all_modes("InflaterClose", &[]);
}

/// Streams written bit by bit: each error message, the limits of codes and distances, copies that
/// wrap the window, and random streams.
#[test]
fn crafted_deflate_streams_decode_as_openjdk_does() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    let folder = fixtures_dir().join("packages/inflate");
    compile_java_stages(
        &[vec![
            folder.join("InflateStreams.java"),
            folder.join("deflate/Bits.java"),
        ]],
        workdir.path(),
    );
    assert_class_dir_parity_all_modes(workdir.path(), "InflateStreams", &[], None);
}

/// One of the zip walks, compiled with the class that writes their archives byte by byte.
fn zip_fixture_matches_openjdk(class_name: &str, env: &[(&str, &str)]) {
    let workdir = TempDir::new().expect("failed to create temp dir");
    let folder = fixtures_dir().join("packages/zip");
    compile_java_stages(
        &[vec![
            folder.join(format!("{class_name}.java")),
            folder.join("ZipBytes.java"),
        ]],
        workdir.path(),
    );
    assert_class_dir_parity_all_modes(workdir.path(), class_name, env, None);
}

/// Every member of ZipEntry, and the times in headers and extra fields.
#[test]
fn zip_entries_match_openjdk() {
    zip_fixture_matches_openjdk("ZipEntryWalk", &[]);
}

/// Every method of ZipInputStream on each kind of local header.
#[test]
fn zip_input_streams_match_openjdk() {
    zip_fixture_matches_openjdk("ZipInputStreamWalk", &[]);
}

/// Every method of ZipFile on each shape of archive, its streams read in turns and from threads.
#[test]
fn zip_files_match_openjdk() {
    let env: &[(&str, &str)] = if under_gc_stress() {
        &[("ZIP_SMALL", "1")]
    } else {
        &[]
    };
    zip_fixture_matches_openjdk("ZipFileWalk", env);
}

/// Two faults in one header, in every combination: the same one is reported.
#[test]
fn zip_headers_with_two_faults_report_the_same_one_as_openjdk() {
    zip_fixture_matches_openjdk("ZipFaultPairs", &[]);
}

/// A subclass is asked for the entry once its name is read, also where the header is then refused.
#[test]
fn zip_headers_are_refused_after_the_entry_is_made_as_on_openjdk() {
    zip_fixture_matches_openjdk("ZipHeaderOrder", &[]);
}

/// The bytes ZipOutputStream writes for each kind of entry, read back by both readers.
#[test]
fn zip_archives_are_written_byte_for_byte_as_on_openjdk() {
    zip_fixture_matches_openjdk("ZipWriteBytes", &[]);
}

/// Every order of calls on a ZipOutputStream that can go wrong, and an output that fails.
#[test]
fn zip_output_stream_calls_match_openjdk() {
    zip_fixture_matches_openjdk("ZipWriteCalls", &[]);
}

/// One read of a stored entry that follows a deflated one.
#[test]
fn zip_stored_entries_are_read_in_the_same_pieces_as_on_openjdk() {
    zip_fixture_matches_openjdk("ZipStoredReads", &[]);
}

/// Every header field zeroed, maxed and cut out, and the archives cut at every length.
#[test]
fn damaged_zip_archives_end_as_on_openjdk() {
    zip_fixture_matches_openjdk("ZipDamage", &[]);
}

/// Negative and overflowing sizes, offsets and lengths, which end by ZipFile's, ZipInputStream's
/// and ZipEntry's own rules.
#[test]
fn zip_sizes_and_positions_past_their_types_are_refused() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    let folder = fixtures_dir().join("packages/zip");
    compile_java_stages(
        &[vec![
            folder.join("ZipRefused.java"),
            folder.join("ZipBytes.java"),
        ]],
        workdir.path(),
    );
    let mut expected = include_str!("../../../../tests/fixtures/packages/zip/ZipRefused.expected");
    // The extra field that is too long is an array of 2 GiB, which takes address space but, being
    // all zeros that nothing reads, next to no memory.
    let limits = RunLimits {
        address_space_mib: 8192,
        ..RunLimits::DEFAULT
    };
    let mut env: &[(&str, &str)] = &[];
    // GC stress fills what it frees, so the array would take all of its 2 GiB. It is the last case.
    if under_gc_stress() {
        env = &[("ZIP_SMALL", "1")];
        expected = expected
            .split_once("huge extra")
            .expect("the last case is the huge extra field")
            .0;
    }
    check_natively_in_all_modes_within(
        workdir.path(),
        "ZipRefused",
        env,
        Some(limits),
        |label, run| {
            assert_eq!(
                String::from_utf8_lossy(&run.stdout),
                expected,
                "{label}: {}",
                String::from_utf8_lossy(&run.stderr)
            );
        },
    );
}

/// Where a failed call leaves less behind than on the JVM, at each place the output can fail.
#[test]
fn zip_archives_hold_nothing_of_a_failed_call() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    let folder = fixtures_dir().join("packages/zip");
    compile_java_stages(
        &[vec![
            folder.join("ZipWriteRefused.java"),
            folder.join("ZipBytes.java"),
        ]],
        workdir.path(),
    );
    let expected = include_str!("../../../../tests/fixtures/packages/zip/ZipWriteRefused.expected");
    check_natively_in_all_modes_within(
        workdir.path(),
        "ZipWriteRefused",
        &[],
        None,
        |label, run| {
            assert_eq!(
                String::from_utf8_lossy(&run.stdout),
                expected,
                "{label}: {}",
                String::from_utf8_lossy(&run.stderr)
            );
        },
    );
}

#[test]
fn checked_streams_match_openjdk() {
    assert_fixture_parity_all_modes("CheckedStreams", &[]);
}

#[test]
fn stream_tokenizer_matches_openjdk() {
    assert_fixture_parity_all_modes("StreamTokenizerCases", &[]);
}

/// Threads printing through a `PrintStream`, `PrintWriter` or `BufferedWriter` whose target yields
/// mid-write each get whole lines, because the stream holds its lock for a whole print.
#[test]
fn printed_lines_stay_whole_when_the_target_yields() {
    assert_fixture_parity_all_modes("PrintWhole", &[]);
}

/// What a `PrintWriter` asks of the writer it wraps and of its own overridable methods, under
/// which monitor, and what `checkError` says after failures, after `close` and over another
/// `PrintWriter` or a `PrintStream`.
#[test]
fn print_writer_calls_what_the_jvm_calls() {
    assert_fixture_parity_all_modes("PrintWriterCalls", &[]);
}

#[test]
fn stream_tokenizer_range_bounds_match_jvm() {
    assert_fixture_parity_all_modes("TokenEdges", &[]);
}

#[test]
fn standard_streams_encode_in_the_locale_charset() {
    assert_fixture_parity_all_modes("IoStandardStreams", &[]);
    assert_fixture_parity_all_modes("IoStandardStreams", &[("LC_ALL", "C")]);
    assert_fixture_parity_all_modes("IoStandardStreams", &[("LC_ALL", "C.UTF-8")]);
    assert_fixture_merged_streams_parity("IoStandardStreams", &[]);
}

/// Arguments reach `main` as `java MainArgs args` delivers them in every mode, the JIT's
/// included: none, empty ones, spaces, text that looks like an option of the compiler, and a
/// second `--`.
#[test]
fn program_arguments_reach_main_in_every_mode() {
    assert_fixture_parity_with_args("MainArgs", &[]);
    assert_fixture_parity_with_args("MainArgs", &["one"]);
    assert_fixture_parity_with_args(
        "MainArgs",
        &[
            "",
            "two words",
            "--run",
            "-o",
            "--main=X",
            "--",
            "a=b",
            "--check",
        ],
    );
}

#[test]
fn io_readln_reads_lines_as_the_jvm_does() {
    let stdin: &[u8] = b"Xunix\ndos\r\nmac\rnext\n\n\r\ncaf\xc3\xa9 \xf0\x9f\x98\x80\n\
        bad \xff\xc3( end\nlast no newline";
    for env in [
        &[("LC_ALL", "C.UTF-8")][..],
        &[("LC_ALL", "C")],
        &[("LC_ALL", "C.UTF-8"), ("READLN_CHARSET", "ISO-8859-1")],
        &[("LC_ALL", "C.UTF-8"), ("READLN_CHARSET", "no-such-charset")],
        &[("LC_ALL", "C.UTF-8"), ("READLN_CHARSET", "not a name")],
    ] {
        assert_fixture_parity_with_stdin("IoReadln", env, Some(stdin));
    }
    assert_fixture_parity_with_stdin("IoReadln", &[], Some(b""));
    assert_fixture_parity_all_modes("IoReadlnReplaced", &[]);
}

#[test]
fn system_in_reads_the_given_bytes() {
    let stdin: &[u8] = b"ABCDEFGHIJKLMNOPQRST rest of first\nsecond caf\xc3\xa9 \xe2\x82\xac\r\n\
        bad \xff\xc3( end\n\nlast no newline \xf0\x9f\x98\x80";
    assert_fixture_parity_with_stdin("IoStdin", &[], Some(stdin));
}

/// The locale for Scanner fixtures: the JVM's default is then `en`, whose number forms are the
/// library's, and every test machine has it.
const SCANNER_ENV: &[(&str, &str)] = &[("LC_ALL", "C.UTF-8")];

#[test]
fn scanner_number_forms_match_openjdk() {
    assert_fixture_parity_all_modes("ScannerNumbers", SCANNER_ENV);
}

#[test]
fn scanner_tokens_and_lines_match_openjdk() {
    assert_fixture_parity_all_modes("ScannerTokens", SCANNER_ENV);
}

/// A delimiter that can match the empty string once returned empty tokens at end of input
/// forever, and the fixture's token loop grew until the machine ran out of memory.
#[test]
fn scanner_token_loops_end_with_empty_matching_delimiters() {
    assert_fixture_parity_all_modes("ScannerEndOfInput", SCANNER_ENV);
}

#[test]
fn scanner_match_results_match_openjdk() {
    assert_fixture_parity_all_modes("ScannerMatch", SCANNER_ENV);
}

#[test]
fn scanner_match_result_methods_match_openjdk() {
    assert_fixture_parity_all_modes("ScannerMatchResult", SCANNER_ENV);
}

#[test]
fn scanner_searches_match_openjdk() {
    assert_fixture_parity_all_modes("ScannerFind", SCANNER_ENV);
}

#[test]
fn scanner_radixes_and_big_numbers_match_openjdk() {
    assert_fixture_parity_all_modes("ScannerRadix", SCANNER_ENV);
}

#[test]
fn scanner_streams_and_failing_readers_match_openjdk() {
    assert_fixture_parity_all_modes("ScannerStreams", SCANNER_ENV);
}

#[test]
fn scanner_reads_files_paths_and_channels() {
    assert_fixture_parity_all_modes("ScannerSources", SCANNER_ENV);
}

/// The inputs are typed one line per prompt, so a search that waits for more than the JVM does
/// stops the script.
#[test]
fn scanner_searches_wait_only_for_what_they_need() {
    let scripts: [&[&str]; 1] = [&[
        "to Ada Lovelace",
        "no match here",
        "yyy",
        "abcd 12",
        "n 123 m",
        "abc",
        ">> go",
        "k=v tail",
        "hello world",
        "word 2",
        "12345678901234567890 t",
        "-1.50 u",
        "abc",
    ]];
    assert_fixture_interactive_parity(&["ScannerWaits"], "ScannerWaits", &[], &scripts);
}

#[test]
fn scanner_big_numbers_link_no_regex_engine() {
    let (_, opt) = assert_fixture_parity_keeping_ir("ScannerBigNumbers");
    if !optimizer_runs() {
        return;
    }
    let ir = opt.jrt_ir();
    assert!(ir.contains("jm_java_util_Scanner__nextBigInteger"), "{ir}");
    assert!(!ir.contains("jm_java_util_regex_"), "{ir}");
}

#[test]
fn scanner_stands_at_a_rejected_token_as_openjdk_does() {
    assert_fixture_parity_all_modes("ScannerFailedRead", SCANNER_ENV);
}

#[test]
fn scanner_input_in_pieces_matches_openjdk() {
    assert_fixture_parity_all_modes("ScannerChunks", SCANNER_ENV);
}

#[test]
fn scanner_returns_what_has_next_accepted_as_openjdk_does() {
    assert_fixture_parity_all_modes("ScannerRemembered", SCANNER_ENV);
}

#[test]
fn scanner_streams_read_in_part_match_openjdk() {
    assert_fixture_parity_all_modes("ScannerStreamUse", SCANNER_ENV);
}

#[test]
fn scanner_reads_system_in() {
    let inputs: [&[u8]; 6] = [
        b"hello world\n 1 2 x 3.5 0 tail of line\n\n  -7 9999999999 1,000\n",
        b"a\n12 b",
        b"",
        b"x\r\n5\r\nabc\r\n",
        b"  \n \n",
        b"caf\xc3\xa9 \xd9\xa1\xd9\xa2\n",
    ];
    for stdin in inputs {
        assert_fixture_parity_with_stdin("ScannerStdin", SCANNER_ENV, Some(stdin));
    }
}

#[test]
fn scanner_prompts_appear_before_input_is_read() {
    let scripts: [&[&str]; 4] = [
        &[
            "Ada Lovelace",
            "36",
            "5",
            "7",
            "0 and more",
            "word rest",
            "a whole line",
        ],
        &["Bob", "old", "3", "x 7", "solo", "last line"],
        &["Cy", "40", "1"],
        &["  spaced  "],
    ];
    assert_fixture_interactive_parity(&["ScannerPrompt"], "ScannerPrompt", &[], &scripts);
}

/// Seed 2026 gives secrets 100, 51, 98, 31; seed 7 gives 37, 65. The scripts are inputs, not
/// expected output: each run's transcript is compared with the JVM's.
#[test]
fn guessing_game_matches_openjdk() {
    let sources = ["GuessingGame"];
    let seeded: [&[&str]; 5] = [
        // A win on the third guess, then quit with an empty answer.
        &["50", "75", "100", ""],
        // A loss, play again, a win, then quit with "n".
        &["1", "2", "3", "4", "5", "Y", "51", "n"],
        // Invalid input does not use a guess: words, decimals, out of range, empty, two numbers.
        &[
            "fifty", "50.5", "0", "101", "", "1 2", " +99 ", "100", "y", "51", "N",
        ],
        // End of input in the middle of a round.
        &["10", "20"],
        // End of input at the play-again prompt.
        &["100"],
    ];
    assert_fixture_interactive_parity(&sources, "GuessingGame$Seeded", &[], &seeded);
    let with_argument: [&[&str]; 2] = [&["37", "y", "65", "yes"], &["50", "25", "37"]];
    assert_fixture_interactive_parity(&sources, "GuessingGame", &["7"], &with_argument);

    // The whole script at once from a file, which the stream reads ahead of the scanner.
    let workdir = TempDir::new().expect("failed to create temp dir");
    let paths: Vec<PathBuf> = sources
        .iter()
        .map(|s| fixtures_dir().join(format!("{s}.java")))
        .collect();
    compile_java_stages(&[paths], workdir.path());
    let stdin = workdir.path().join("stdin.txt");
    fs::write(&stdin, "x\n50\n75\n100\ny\n1\n2\n3\n4\n5\ny\n51\n").expect("failed to write stdin");
    assert_class_dir_parity_all_modes(workdir.path(), "GuessingGame$Seeded", &[], Some(&stdin));
}

/// How long the pipe driver waits for a prompt, or for the program to end after its input does.
/// JVM start-up and JIT compilation fall inside it; a held-back prompt waits it out and fails.
const PROMPT_TIMEOUT: std::time::Duration = std::time::Duration::from_secs(120);

/// Output that ends with one of these is a prompt waiting for a line.
const PROMPT_ENDINGS: [&str; 3] = [": ", "> ", "] "];

/// Runs `entry` from the fixtures `sources` on pipes, once per script, on OpenJDK, as unoptimized
/// and optimized native binaries and under the JIT, and compares the transcripts. The JIT takes
/// no program arguments, so it runs only when `args` is empty.
fn assert_fixture_interactive_parity(
    sources: &[&str],
    entry: &str,
    args: &[&str],
    scripts: &[&[&str]],
) {
    let workdir = TempDir::new().expect("failed to create temp dir");
    let paths: Vec<PathBuf> = sources
        .iter()
        .map(|s| fixtures_dir().join(format!("{s}.java")))
        .collect();
    compile_java_stages(&[paths], workdir.path());
    let mut app_classes = Vec::new();
    collect_files_with_ext(workdir.path(), "class", &mut app_classes);
    app_classes.sort();
    let mut class_binaries: Vec<Vec<u8>> = stdlib_classes().to_vec();
    for p in &app_classes {
        class_binaries.push(fs::read(p).expect("failed to read .class file"));
    }
    let exe_dir = TempDir::new().expect("failed to create temp dir");
    let jit_inputs = jit_arguments(app_classes);
    let exes: Vec<(&str, PathBuf)> = [
        ("AOT unoptimized", OptConfig::disabled()),
        ("AOT optimized", OptConfig::all_enabled()),
    ]
    .into_iter()
    .enumerate()
    .map(|(idx, (label, config))| {
        let exe = exe_dir.path().join(format!("{entry}-{idx}"));
        compile_program_to_executable_with_opts(
            &class_binaries,
            entry,
            runtime_staticlib(),
            &exe,
            config,
        )
        .unwrap_or_else(|e| panic!("{label} compilation of {entry} failed: {e}"));
        (label, exe)
    })
    .collect();

    for script in scripts {
        let what = |label: &str| format!("{entry} {label} with input {script:?}");
        let jvm = run_on_pipes(
            oracle::java()
                .arg("-cp")
                .arg(workdir.path())
                .arg(entry)
                .args(args),
            script,
            &what("JVM"),
        );
        std::thread::scope(|scope| {
            let mut runs = Vec::new();
            for (label, exe) in &exes {
                let what = what(label);
                runs.push(scope.spawn(move || {
                    let mut cmd = Command::new(exe);
                    cmd.args(args);
                    let run = run_compiled_on_pipes(&mut cmd, script, &what);
                    (what, run)
                }));
            }
            if args.is_empty() {
                let what = what("JIT");
                let jit_inputs = &jit_inputs;
                runs.push(scope.spawn(move || {
                    let mut cmd = Command::new(env!("CARGO_BIN_EXE_brolgac"));
                    cmd.args(jit_inputs).arg("--main").arg(entry).arg("--run");
                    let run = run_compiled_on_pipes(&mut cmd, script, &what);
                    (what, run)
                }));
            }
            for run in runs {
                let (what, actual) = join_rethrowing(run);
                assert_eq!(actual.code, jvm.code, "{what}: exit code differs");
                assert_eq!(
                    actual.transcript, jvm.transcript,
                    "{what}: transcript differs"
                );
                let (actual_err, jvm_err) = apply_trace_rule(&actual.stderr, &jvm.stderr);
                assert_eq!(actual_err, jvm_err, "{what}: stderr differs");
            }
        });
    }
}

/// What a run on pipes produced: the transcript of output with each input line written into it
/// where it was sent, as `«line»`, then the exit code and stderr.
struct PipeRun {
    transcript: String,
    code: Option<i32>,
    stderr: Vec<u8>,
}

/// Runs `cmd` with its standard streams on pipes and with `SCANNER_ENV`. Each line of `script`
/// is written only once the output since the last write ends with a prompt; after the last line
/// the program's input is closed. A program that blocks on input without showing its prompt, or
/// does not answer a line until more arrives, fails after [`PROMPT_TIMEOUT`].
fn run_on_pipes(cmd: &mut oracle::Java, script: &[&str], what: &str) -> PipeRun {
    use std::io::Read;

    let mut child = cmd
        .envs(SCANNER_ENV.iter().copied())
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .unwrap_or_else(|e| panic!("{what}: failed to start: {e}"));
    let stdout = child.stdout.take().expect("stdout is piped");
    let mut stderr = child.stderr.take().expect("stderr is piped");
    let err_reader = std::thread::spawn(move || {
        let mut bytes = Vec::new();
        stderr
            .read_to_end(&mut bytes)
            .expect("failed to read stderr");
        bytes
    });
    let stdin = child.stdin.take().expect("stdin is piped");
    let transcript = pipe_transcript(stdout, stdin, script, what, || {
        child.kill().expect("failed to stop the program");
    });
    let status = child.wait().expect("failed to wait for the program");
    PipeRun {
        transcript,
        code: status.code(),
        stderr: err_reader.join().expect("stderr reader panicked"),
    }
}

fn run_compiled_on_pipes(cmd: &mut Command, script: &[&str], what: &str) -> PipeRun {
    let (transcript, out) = test_program::interactive_output(
        cmd.envs(SCANNER_ENV.iter().copied()),
        what,
        |stdout, stdin, stop| pipe_transcript(stdout, stdin, script, what, stop),
    );
    PipeRun {
        transcript,
        code: out.status.code(),
        stderr: out.stderr,
    }
}

fn pipe_transcript(
    mut stdout: impl std::io::Read + Send + 'static,
    mut stdin: impl Write,
    script: &[&str],
    what: &str,
    mut stop: impl FnMut(),
) -> String {
    use std::sync::mpsc::{self, RecvTimeoutError};
    use std::time::Instant;

    let (tx, rx) = mpsc::sync_channel::<Vec<u8>>(16);
    let out_reader = std::thread::spawn(move || {
        let mut buf = [0u8; 4096];
        loop {
            match stdout.read(&mut buf) {
                Ok(0) | Err(_) => break,
                Ok(n) => {
                    if tx.send(buf[..n].to_vec()).is_err() {
                        break;
                    }
                }
            }
        }
    });
    let mut transcript: Vec<u8> = Vec::new();
    let mut pending: Vec<u8> = Vec::new();
    let mut ended = false;
    for line in script {
        let deadline = Instant::now() + PROMPT_TIMEOUT;
        while !PROMPT_ENDINGS
            .iter()
            .any(|p| pending.ends_with(p.as_bytes()))
        {
            match rx.recv_timeout(deadline.saturating_duration_since(Instant::now())) {
                Ok(chunk) => pending.extend(chunk),
                Err(RecvTimeoutError::Disconnected) => {
                    ended = true;
                    break;
                }
                Err(RecvTimeoutError::Timeout) => {
                    stop();
                    transcript.extend(&pending);
                    panic!(
                        "{what}: no prompt within {PROMPT_TIMEOUT:?} before the line {line:?}; \
                         output so far:\n{}",
                        String::from_utf8_lossy(&transcript)
                    );
                }
            }
        }
        transcript.append(&mut pending);
        if ended {
            break;
        }
        transcript.extend(format!("«{line}»").as_bytes());
        stdin
            .write_all(format!("{line}\n").as_bytes())
            .unwrap_or_else(|e| panic!("{what}: failed to write {line:?}: {e}"));
    }
    drop(stdin);
    let deadline = Instant::now() + PROMPT_TIMEOUT;
    loop {
        match rx.recv_timeout(deadline.saturating_duration_since(Instant::now())) {
            Ok(chunk) => transcript.extend(chunk),
            Err(RecvTimeoutError::Disconnected) => break,
            Err(RecvTimeoutError::Timeout) => {
                stop();
                panic!(
                    "{what}: still running {PROMPT_TIMEOUT:?} after its input ended; output:\n{}",
                    String::from_utf8_lossy(&transcript)
                );
            }
        }
    }
    out_reader.join().expect("stdout reader panicked");
    String::from_utf8_lossy(&transcript).into_owned()
}

#[test]
fn most_used_io_members_match_openjdk() {
    assert_fixture_parity_all_modes("MembersIo", &[]);
}

#[test]
fn io_streams_match_openjdk() {
    assert_fixture_parity_all_modes("IoStreams", &[]);
}

#[test]
fn stream_subclasses_see_the_changing_calls_openjdk_makes() {
    assert_fixture_parity_all_modes("OverridesStreams", &[]);
}

#[test]
fn stream_reads_and_rotations_make_the_calls_openjdk_makes() {
    assert_fixture_parity_all_modes("ReadAndRotateCalls", &[]);
}

#[test]
fn failing_and_short_reads_match_openjdk() {
    assert_fixture_parity_all_modes("ByteStreamFailures", &[]);
}

/// `PushbackReader.unread` refuses an array as the JVM does.
#[test]
fn io_pushback_range_matches_openjdk() {
    assert_fixture_parity_all_modes("IoPushbackRange", &[]);
}

/// The file streams and `RandomAccessFile` with no open descriptor fail as on the JVM.
#[test]
fn file_stream_skip_closed_matches_openjdk() {
    assert_fixture_parity_all_modes("FileStreamSkipClosed", &[]);
    // One run for each standard descriptor, because each run closes it.
    let (workdir, program) = build_fixture_natively("FileStreamSkipClosed");
    for descriptor in ["in", "out", "err"] {
        let args = [descriptor];
        let native = Command::new(&program)
            .args(args)
            .test_output("FileStreamSkipClosed");
        let jvm = oracle::java()
            .arg("-cp")
            .arg(workdir.path())
            .arg("FileStreamSkipClosed")
            .args(args)
            .output()
            .expect("run JVM");
        assert_eq!(
            (native.status.code(), native.stdout, native.stderr),
            (jvm.status.code(), jvm.stdout, jvm.stderr),
            "FileStreamSkipClosed {descriptor}"
        );
    }
}

#[test]
fn file_gap_members_match_openjdk() {
    assert_fixture_parity_all_modes("FileGaps415", &[]);
}

#[test]
fn default_file_system_members_match_openjdk() {
    assert_fixture_parity_all_modes("DefaultFileSystem412", &[]);
}

#[test]
fn file_time_units_match_openjdk() {
    assert_fixture_parity_all_modes("FileTime412", &[]);
}

#[test]
fn content_types_match_host_database() {
    assert_fixture_parity_all_modes("ContentType412", &[]);
    assert_fixture_parity_all_modes("CommonContentTypes412", &[]);
}

#[test]
fn file_store_matches_openjdk() {
    assert_fixture_parity_all_modes("FileStore412", &[]);
}

#[test]
fn directory_stream_releases_its_descriptor() {
    assert_fixture_parity_all_modes("DirectoryStream412", descriptor_environment());
}

#[test]
fn directory_stream_and_secure_directory_state_match_jvm() {
    assert_fixture_parity_in_scratch_dir("DirectoryCases", &[], |_| {});
}

#[test]
fn digest_stream_state_after_errors_matches_jvm() {
    assert_fixture_parity_in_scratch_dir("DigestState", &[], |_| {});
}

#[test]
fn basic_attributes_are_not_posix_attributes() {
    assert_fixture_parity_all_modes("AttributeTypes", &[]);
}

#[test]
fn a_path_of_another_class_is_refused_by_the_default_file_system() {
    assert_fixture_parity_all_modes("ForeignPaths", &[]);
}

#[test]
fn secure_directory_stream_stays_on_open_folders() {
    let env = descriptor_environment();
    assert_fixture_parity_all_modes("SecureDirectoryStream466", env);
    assert_fixture_parity_all_modes("SecureDirectoryEdges466", env);
    assert_fixture_parity_all_modes("SecureDirectorySwap466", env);
    if on_linux("needs a macOS port: a second file system is `/dev/shm`") {
        assert_fixture_parity_all_modes("SecureDirectoryCrossDevice466", &[]);
    }
}

#[test]
fn closing_secure_stream_during_permission_iteration_does_not_use_its_descriptor() {
    let name = "SecureClosingSet466";
    let workdir = TempDir::new().expect("secure stream test directory");
    compile_java_stages(
        &[vec![fixtures_dir().join(format!("{name}.java"))]],
        workdir.path(),
    );
    let mut binaries = stdlib_classes().to_vec();
    let mut paths = Vec::new();
    collect_files_with_ext(workdir.path(), "class", &mut paths);
    for path in paths {
        binaries.push(fs::read(path).expect("secure stream fixture class"));
    }
    let exe = workdir.path().join(name);
    compile_program_to_executable_with_opts(
        &binaries,
        name,
        runtime_staticlib(),
        &exe,
        OptConfig::all_enabled(),
    )
    .expect("compile secure stream close regression");
    let output = Command::new(&exe).test_output(name);
    assert!(output.status.success(), "{output:?}");
    assert_eq!(output.stdout, b"closed\n");
}

/// `Reader.of`, `Reader.nullReader` and `Writer.nullWriter`: what each answers open and closed,
/// which calls a sequence gets, and what a call back into the reader leaves behind.
#[test]
fn empty_streams_and_sequence_readers_match_openjdk() {
    assert_fixture_parity_all_modes("EmptyStreamsAndCursors", &[]);
}

/// A `StreamHandler` whose formatter publishes, closes or switches streams, and which of its
/// calls run under its lock; what `SimpleFormatter` asks a record and a level.
#[test]
fn handler_callbacks_match_openjdk() {
    assert_fixture_parity_all_modes("HandlerCallbacks", &[]);
}

#[test]
fn glob_generated_errors_match_openjdk() {
    assert_fixture_parity_all_modes("GlobRandom412", &[]);
    assert_fixture_parity_all_modes("GlobClasses412", &[]);
    assert_fixture_parity_all_modes("GlobEscapes", &[]);
    if on_linux("Linux only: the JVM's exception names both forms of the letter on macOS") {
        assert_fixture_parity_all_modes("GlobAccentError", UTF_8_LOCALE);
    }
}

/// `Files.move` and `Files.copy` with two faults at once report the one the JVM looks at first.
/// Each kind of source meets each kind of target, with each option, inside one file system and
/// between two.
#[test]
fn moves_and_copies_with_two_faults_report_the_same_one_as_openjdk() {
    if on_linux("needs a macOS port: a second file system is `/dev/shm`") {
        assert_fixture_parity_all_modes("FileMoveChecks", &[]);
    }
}

/// On macOS a glob and a name match in either Unicode form.
#[test]
fn globs_match_names_in_either_unicode_form_as_on_the_jvm() {
    assert_fixture_parity_in_scratch_dir("GlobForms", UTF_8_LOCALE, |_| {});
}

/// On macOS a glob compares both sides in Normalization Form C, and a regular expression compares
/// the chars as they are. The JVM there uses rules of its own for both. It composes a bracket
/// expression as a whole, so `a-e` and an accent matches `f`, and it refuses some ranges.
#[test]
fn unicode_forms_in_globs_differ_from_openjdk_where_intended() {
    let composes = !on_linux("Linux only: a glob compares the chars as they are");
    let expected = [
        (
            "a letter and a star match the letter with an accent",
            !composes,
        ),
        ("an omega matches the ohm sign", composes),
        ("two question marks match three jamo", false),
        (
            "two question marks match two marks that do not compose",
            composes,
        ),
        ("a regular expression matches the other form", false),
        ("a range from the Kelvin sign matches a K", composes),
        ("a range after a decomposed letter matches", true),
        (
            "a letter that stays two chars matches itself in brackets",
            !composes,
        ),
        (
            "a negated letter and accent match the accented letter",
            !composes,
        ),
        ("a negated letter and accent match the letter", false),
        ("a negated letter and accent match the accent", false),
        (
            "a decomposed letter in brackets matches the composed one",
            composes,
        ),
        (
            "a decomposed letter in brackets matches the letter alone",
            true,
        ),
        ("three jamo in brackets match their syllable", composes),
        (
            "a range with a backslash before the Kelvin sign matches a K",
            true,
        ),
        ("a backslash and the Kelvin sign match a K", composes),
        ("a negated range matches the Kelvin sign in it", composes),
    ]
    .map(|(what, answer)| format!("{what}: {answer}"));
    // The same on both systems.
    let brackets = "\
[a-e<301>]: a b e <301>
[a-e<323><301>]: a b e <301> <323>
[a-<301><323>]: a b e f z <e9> <301> <323>
[!a-e<301>]: B L f z <e9> <302> <323> <915> <93c> <ff21> <1d157> <1d165> <1f600>
[e<301>-<302>]: e <301> <302>
[<301><323>-<330>]: <301> <323>
[!e<301>-<302>]: B L a b f z <e9> <323> <915> <93c> <ff21> <1d157> <1d165> <1f600>
[A-<212a>]: B L a b e f z <e9> <301> <302> <323> <915> <93c>
[a-<212a>]: a b e f z <e9> <301> <302> <323> <915> <93c>
[!a-<212a>]: B L <ff21> <1d157> <1d165> <1f600>
[<212a>-<212b>]:
[<958>]:
[!<958>]: B L a b e f z <e9> <301> <302> <323> <915> <93c> <ff21> <1d157> <1d165> <1f600>
[<958>-<960>]:
[<1d15e>]:
[!<1d15e>]: B L a b e f z <e9> <301> <302> <323> <915> <93c> <ff21> <1d157> <1d165> <1f600>
[!<212a>-<1f600>]: B L a b e f z <e9> <301> <302> <323> <915> <93c>
[A-\\<212a>]: B L a b e f z <e9> <301> <302> <323> <915> <93c>
[A-\\e<301>] is refused: ^[[^/]&&[A-\\e<301>]]$";
    assert_eq!(
        run_fixture_natively("GlobFormDifferences", UTF_8_LOCALE, &[]).trim_end(),
        format!("{}\n{brackets}", expected.join("\n"))
    );
}

/// A bracket expression and its negation never agree on a name of one character, whatever its list
/// composes to.
#[test]
fn a_bracket_and_its_negation_never_agree() {
    // Every list, or one in seven under GC stress and ASan.
    let (step, expected) = if under_gc_stress() || under_asan() {
        ("7", "26616 checks, 94 lists refused, 0 wrong")
    } else {
        ("1", "186288 checks, 658 lists refused, 0 wrong")
    };
    let env = [UTF_8_LOCALE, &[("GLOB_STEP", step)]].concat();
    let printed = run_fixture_natively("GlobComplements", &env, &[]);
    assert_eq!(printed.trim_end(), expected);
}

#[test]
fn glob_bracket_expressions_match_openjdk() {
    assert_fixture_parity_all_modes("GlobBrackets", &[]);
}

#[test]
fn file_time_fractional_units_match_openjdk() {
    assert_fixture_parity_all_modes("FileTimeRandom412", &[]);
}

#[test]
fn creation_times_and_changes_in_an_open_folder_match_openjdk() {
    assert_fixture_parity_all_modes("FileAttributes548", &[]);
}

#[test]
fn times_that_a_program_sets_match_openjdk() {
    assert_fixture_parity_all_modes("FileTimesSet548", &[]);
}

/// The JVM on macOS passes on the two numbers that mean "now" and "leave it", and can answer with
/// another name of the same file.
#[test]
fn a_file_gets_the_time_asked_for_and_keeps_its_name() {
    let out = run_fixture_natively("FileDifferences548", &[], &[]);
    assert_eq!(out, "ok\nok\nok\nZeta\nBeta\nAlpha\nMid\n");
}

#[test]
fn real_paths_have_the_names_that_are_stored() {
    assert_fixture_parity_all_modes("RealNames548", &[]);
}

#[test]
fn directory_stream_keeps_a_queued_entry_after_close() {
    assert_fixture_parity_all_modes("ClosedElement412", &[]);
}

#[test]
fn delete_on_exit_runs_after_hooks_and_not_after_halt() {
    let tmp = TempDir::new().expect("temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join("FileDeleteOnExit.java")]],
        tmp.path(),
    );
    let mut binaries = stdlib_classes().to_vec();
    binaries.push(fs::read(tmp.path().join("FileDeleteOnExit.class")).expect("class file"));
    let exe = tmp.path().join("delete-on-exit");
    compile_program_to_executable_with_opts(
        &binaries,
        "FileDeleteOnExit",
        runtime_staticlib(),
        &exe,
        OptConfig::all_enabled(),
    )
    .expect("compile deletion fixture");
    for mode in ["plain", "return", "exit", "halt"] {
        let jvm_dir = TempDir::new().expect("JVM dir");
        let native_dir = TempDir::new().expect("native dir");
        let jvm = oracle::java()
            .current_dir(jvm_dir.path())
            .arg("-cp")
            .arg(tmp.path())
            .arg("FileDeleteOnExit")
            .arg(mode)
            .output()
            .expect("run JVM");
        let native = Command::new(&exe)
            .current_dir(native_dir.path())
            .arg(mode)
            .test_output("FileDeleteOnExit");
        assert_same_output(&format!("FileDeleteOnExit {mode}"), &native, &jvm);
        let snapshot = |dir: &Path| {
            let root = dir.join("root");
            let child = root.join("child");
            (
                root.exists(),
                child.exists(),
                fs::read(&child).ok(),
                dir.join("late").exists(),
            )
        };
        assert_eq!(
            snapshot(native_dir.path()),
            snapshot(jvm_dir.path()),
            "{mode} files"
        );
    }

    compile_java_stages(
        &[vec![fixtures_dir().join("FileDeletePlain.java")]],
        tmp.path(),
    );
    let mut plain_binaries = stdlib_classes().to_vec();
    plain_binaries.push(fs::read(tmp.path().join("FileDeletePlain.class")).expect("class file"));
    let plain_exe = tmp.path().join("delete-plain");
    compile_program_to_executable_with_opts(
        &plain_binaries,
        "FileDeletePlain",
        runtime_staticlib(),
        &plain_exe,
        OptConfig::all_enabled(),
    )
    .expect("compile deletion without hooks");
    let jvm_dir = TempDir::new().expect("JVM dir");
    let native_dir = TempDir::new().expect("native dir");
    let jvm = oracle::java()
        .current_dir(jvm_dir.path())
        .arg("-cp")
        .arg(tmp.path())
        .arg("FileDeletePlain")
        .output()
        .expect("run JVM");
    let native = Command::new(&plain_exe)
        .current_dir(native_dir.path())
        .test_output("FileDeletePlain");
    assert_same_output("FileDeletePlain", &native, &jvm);
    assert_eq!(
        native_dir.path().join("gone").exists(),
        jvm_dir.path().join("gone").exists(),
        "deletion without an application hook"
    );
}

#[test]
fn text_streams_write_what_and_when_the_jvm_does() {
    assert_fixture_parity_all_modes("IoText", &[]);
}

/// What a block read asks of its source, and what it leaves behind when the source throws.
#[test]
fn a_buffered_block_read_calls_its_source_as_openjdks_does() {
    assert_fixture_parity_all_modes("BufferedReaderBlockReads", &[]);
}

#[test]
fn charsets_match_openjdk() {
    assert_fixture_parity_all_modes("Charsets", &[]);
}

#[test]
fn coder_results_are_one_object_for_each_kind_and_length() {
    assert_fixture_parity_all_modes("CoderResults", &[]);
}

/// What a program that only prints a constant string does not hold: the maps of `java.util`,
/// which `CoderResult`'s factories have no use for, and the UTF-16 charsets, which no locale
/// selects.
#[test]
fn printing_links_no_hash_map_and_no_utf_16() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    compile_java_stages(
        &[vec![workspace_root().join("tests/budget/Hello.java")]],
        workdir.path(),
    );
    let (unopt, opt) = assert_class_dir_parity_in(
        workdir.path(),
        "Hello",
        &[Invocation::default()],
        Default::default(),
        None,
        IrText::Keep,
    );
    for artifacts in [&unopt, &opt] {
        let ir = artifacts.java_ir_before_opt();
        assert!(ir.contains("jm_java_io_PrintStream__println"), "{ir}");
        for held in [
            "jm_java_util_HashMap",
            "jm_java_util_AbstractMap",
            "jm_java_nio_charset_Utf16Charset",
        ] {
            assert!(!ir.contains(held), "Hello holds {held}");
        }
    }
}

#[test]
fn iso_8859_15_charset_matches_openjdk() {
    assert_fixture_parity_all_modes("Latin9Charset", &[]);
}

/// UTF-32, UTF-32BE and UTF-32LE: names and aliases, every encode and decode route, byte order
/// marks, errors under each action, and coders driven a piece at a time.
#[test]
fn utf_32_charsets_match_openjdk() {
    fixture_links_utf_32("Utf32", &[]);
}

/// Runs a UTF-32 fixture in all three modes against the JVM, which must end with status 0, since
/// a program that failed the same way on both sides would compare equal. Returns whether the
/// program links any method of the UTF-32 charsets, with and without the Java optimizer alike.
fn fixture_links_utf_32(class_name: &str, args: &[&str]) -> bool {
    let workdir = TempDir::new().expect("failed to create temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join(format!("{class_name}.java"))]],
        workdir.path(),
    );
    let jvm = oracle::java()
        .arg("-cp")
        .arg(workdir.path())
        .arg(class_name)
        .args(args)
        .stdin(Stdio::null())
        .output()
        .expect("failed to run java");
    assert_eq!(
        jvm.status.code(),
        Some(0),
        "{class_name} fails on the JVM\n--- jvm stderr ---\n{}",
        String::from_utf8_lossy(&jvm.stderr),
    );
    let (unopt, opt) = assert_class_dir_parity_in(
        workdir.path(),
        class_name,
        &[Invocation {
            args,
            ..Default::default()
        }],
        Default::default(),
        None,
        IrText::Keep,
    );
    let links = |artifacts: &brolgac::CompileArtifacts| {
        artifacts
            .java_ir_before_opt()
            .contains("jm_java_nio_charset_Utf32Charset")
    };
    assert_eq!(links(&unopt), links(&opt), "{class_name}");
    links(&opt)
}

/// A program that reads none of `StandardCharsets`' UTF-32 constants and looks no charset up by
/// name links no UTF-32 code, also when it encodes and decodes in the default charset and the
/// other constants through strings, coders, streams, scanners, files and properties. Reading a
/// constant links it, and so does a lookup by name, which finds the three charsets under names
/// the program does not spell.
#[test]
fn only_a_program_that_reads_a_utf_32_constant_or_looks_a_charset_up_by_name_links_utf_32() {
    assert!(!fixture_links_utf_32("Utf32Unnamed", &[]));
    assert!(fixture_links_utf_32("Utf32Constant", &[]));
    assert!(fixture_links_utf_32(
        "Utf32ByName",
        &["UTF-32", "utf_32le", "X-UTF-32BE"]
    ));
}

/// `file.encoding` and `stdin.encoding` do not select UTF-32, where the JVM lets them: the
/// default charset and `IO.readln` stay with UTF-8. The fixture's comments give the JVM's output.
#[test]
fn a_system_property_that_names_utf_32_does_not_select_it() {
    let name = "Utf32Differences";
    let workdir = TempDir::new().expect("failed to create temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join(format!("{name}.java"))]],
        workdir.path(),
    );
    let mut class_binaries: Vec<Vec<u8>> = stdlib_classes().to_vec();
    let mut class_paths = Vec::new();
    collect_files_with_ext(workdir.path(), "class", &mut class_paths);
    for path in &class_paths {
        class_binaries.push(fs::read(path).expect("read fixture class"));
    }
    let exe = workdir.path().join(name);
    compile_program_to_executable_with_opts(
        &class_binaries,
        name,
        runtime_staticlib(),
        &exe,
        OptConfig::all_enabled(),
    )
    .unwrap_or_else(|e| panic!("{name} compilation failed: {e}"));
    let stdin = workdir.path().join("stdin.bin");
    fs::write(&stdin, b"\0\0\0A\0\0\0\n").expect("write the input");
    let out = Command::new(&exe)
        .env(
            "JAVA_TOOL_OPTIONS",
            "-Dfile.encoding=UTF-32 -Dstdin.encoding=UTF-32",
        )
        .test_output_with_input(
            name,
            Stdio::from(fs::File::open(&stdin).expect("open the input")),
        );
    assert!(out.status.success(), "{name} failed: {out:?}");
    assert_eq!(
        String::from_utf8(out.stdout).expect("UTF-8 output"),
        "UTF-32 UTF-8 1\nUTF-32 7 0 0 0 41 0 0 0\nUTF-32 4\n"
    );
}

/// A locale whose codeset is ISO-8859-15 sets the encoding of the standard streams and of file
/// names. Without that locale on the machine both runs fall back to the C locale, so the test
/// says so and stops there.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: the locale is looked up and named as glibc spells it"
)]
fn iso_8859_15_locale_encodes_streams_and_file_names_as_openjdk_does() {
    if !iso_8859_15_locale_is_installed() {
        eprintln!("SKIP locale: en_US.ISO-8859-15 is not installed");
        return;
    }
    assert_fixture_parity_all_modes("Latin9Locale", &[("LC_ALL", ISO_8859_15_LOCALE)]);
}

#[test]
fn nio_buffers_match_openjdk() {
    assert_fixture_parity_all_modes("NioBuffers", &[]);
}

/// Fills a file fixture's scratch directory. `locked` is a file and `lockeddir` a directory, both
/// with mode 000, so opening them fails with `EACCES` for a user other than root. `loop` is a
/// symbolic link to itself, so following it fails with `ELOOP`.
fn locked_files(dir: &Path) {
    use std::os::unix::fs::PermissionsExt;
    let file = dir.join("locked");
    fs::write(&file, b"secret").expect("write locked file");
    fs::set_permissions(&file, fs::Permissions::from_mode(0o000)).expect("chmod locked file");
    let sub = dir.join("lockeddir");
    fs::create_dir(&sub).expect("create locked dir");
    fs::set_permissions(&sub, fs::Permissions::from_mode(0o000)).expect("chmod locked dir");
    std::os::unix::fs::symlink("loop", dir.join("loop")).expect("create symlink loop");
}

#[test]
fn java_io_files_match_openjdk() {
    assert_fixture_parity_in_scratch_dir("JavaIoFiles", &[], locked_files);
}

#[test]
fn a_file_output_stream_subclass_sees_the_calls_it_sees_on_openjdk() {
    assert_fixture_parity_in_scratch_dir("FileOutputCalls", &[], |_| {});
}

#[test]
fn closed_standard_streams_behave_as_on_openjdk() {
    assert_fixture_parity_in_scratch_dir("StandardStreamsClosed", &[], |_| {});
}

#[test]
fn standard_output_closed_with_a_full_descriptor_table_keeps_its_number() {
    let (tmp, binaries) = javac_with_stdlib(&[fixtures_dir().join("FullDescriptorTable.java")]);
    let run_dir = TempDir::new().expect("scratch dir");
    let limited = |command: &Command| {
        let mut shell = Command::new("sh");
        shell
            .current_dir(run_dir.path())
            .args(["-c", "ulimit -n 256 && exec \"$@\"", "sh"])
            .arg(command.get_program())
            .args(command.get_args());
        shell
    };
    let mut java = oracle::java();
    java.arg("-cp").arg(tmp.path()).arg("FullDescriptorTable");
    let jvm = oracle::Java::wrap(limited(&java.into_command()))
        .output()
        .expect("run the JVM");
    assert!(String::from_utf8_lossy(&jvm.stderr).contains("1 is taken: true"));
    let exe = tmp.path().join("full");
    compile_program_to_executable_with_opts(
        &binaries,
        "FullDescriptorTable",
        runtime_staticlib(),
        &exe,
        OptConfig::all_enabled(),
    )
    .expect("brolgac compilation failed");
    let native = limited(&Command::new(&exe)).test_output("FullDescriptorTable");
    assert_same_output("FullDescriptorTable", &native, &jvm);
    assert_eq!(native.stderr, jvm.stderr);
}

#[test]
fn print_file_constructors_match_openjdk() {
    assert_fixture_parity_in_scratch_dir("PrintFileConstructors", &[], |_| {});
}

#[test]
fn random_access_file_matches_openjdk() {
    assert_fixture_parity_in_scratch_dir("FileRandomAccess", &[], |dir| {
        locked_files(dir);
        std::os::unix::fs::symlink("f.bin", dir.join("lnk")).expect("create symlink lnk");
    });
}

/// The folder `FilePathResolution` documents: real folders, links that resolve, dangle or loop,
/// and a folder nobody may enter.
fn link_tree(dir: &Path) {
    use std::os::unix::fs::{PermissionsExt, symlink};
    fs::create_dir_all(dir.join("real/sub")).expect("create real/sub");
    fs::create_dir(dir.join("other")).expect("create other");
    fs::write(dir.join("real/f.txt"), b"hello").expect("write real/f.txt");
    let real = fs::canonicalize(dir).expect("canonicalize the scratch folder");
    for (target, link) in [
        ("real", "ln"),
        ("ln", "ln2"),
        ("real/sub", "ln3"),
        ("real/sub/..", "up"),
        ("../..", "real/sub/up"),
        ("nowhere", "dangling"),
        ("dangling", "tonowhere"),
        ("loop2", "loop1"),
        ("loop1", "loop2"),
        ("self", "self"),
    ] {
        symlink(target, dir.join(link)).expect("create a symbolic link");
    }
    symlink(real.join("real"), dir.join("abs")).expect("create an absolute symbolic link");
    let noexec = dir.join("noexec");
    fs::create_dir(&noexec).expect("create noexec");
    fs::set_permissions(&noexec, fs::Permissions::from_mode(0o000)).expect("chmod noexec");
}

#[test]
fn canonical_and_real_paths_and_rename_match_openjdk() {
    assert_fixture_parity_in_scratch_dir("FilePathResolution", &[], link_tree);
}

#[test]
fn nio_files_match_openjdk() {
    assert_fixture_parity_in_scratch_dir("NioFiles", &[], locked_files);
}

/// Every combination of open options on every `Files` method that opens a file, on a missing and
/// an existing file. A write stream must always open for writing and a read stream must never
/// create or truncate.
#[test]
fn nio_open_options_match_openjdk() {
    assert_fixture_parity_in_scratch_dir("NioOpenOptions", &[], |_| {});
}

/// DELETE_ON_CLOSE on a symbolic link and on a name replaced while open, arguments that must
/// fail before a file is created or truncated, the order in which input options are rejected,
/// and null directory filters, as the JVM handles them.
#[test]
fn nio_file_safety_matches_openjdk() {
    assert_fixture_parity_in_scratch_dir("NioFileSafety", &[], |dir| {
        fs::write(dir.join("file"), "keep").expect("write file");
        std::os::unix::fs::symlink("file", dir.join("link")).expect("symlink");
    });
}

/// The corpus container sets no locale, so file names are ASCII there; a path with other
/// characters is an `InvalidPathException`, as on the JVM.
#[test]
fn nio_files_match_openjdk_in_the_c_locale() {
    assert_fixture_parity_in_scratch_dir("NioFiles", &[("LC_ALL", "C")], locked_files);
}

/// File operations hold paths and buffers across native calls; collecting at every allocation
/// finds any reference the compiled code fails to keep alive.
#[test]
fn file_fixtures_under_gc_stress_match_openjdk() {
    for fixture in ["JavaIoFiles", "NioFiles"] {
        assert_fixture_parity_in_scratch_dir(fixture, &[("JRT_GC_STRESS", "1")], locked_files);
    }
}

/// Every file operation closes the descriptors it opens: the fixture opens files thousands of
/// times while the native binaries may hold only 64 descriptors at once. Under GC stress and ASan
/// it runs 100 of its 3000 rounds, which still open about 1200 files, and every round runs the
/// same operations.
#[test]
fn file_descriptors_are_released() {
    let rounds = if under_gc_stress() || under_asan() {
        "100"
    } else {
        "3000"
    };
    let tmp = TempDir::new().expect("temp dir");
    let source = fixtures_dir().join("FileDescriptorReuse.java");
    run_tool(
        tmp.path(),
        "javac",
        &["-d", ".", source.to_str().expect("UTF-8 path")],
    );
    let failing_copy: &[(&str, &str)] = if on_linux(
        "needs a macOS port: `/proc/self/mem` makes a copy fail after it opens both files",
    ) {
        &[]
    } else {
        &[("NO_SELF_MEM", "1")]
    };
    let jvm_dir = TempDir::new().expect("scratch dir");
    let jvm = oracle::java()
        .current_dir(jvm_dir.path())
        .arg("-cp")
        .arg(tmp.path())
        .arg("FileDescriptorReuse")
        .env("FDREUSE_ROUNDS", rounds)
        .envs(failing_copy.iter().copied())
        .output()
        .expect("failed to run java");
    let mut binaries = stdlib_classes().to_vec();
    binaries.push(fs::read(tmp.path().join("FileDescriptorReuse.class")).expect("class file"));
    for (label, config) in [
        ("unopt", OptConfig::disabled()),
        ("opt", OptConfig::all_enabled()),
    ] {
        let exe = tmp.path().join(format!("fd-{label}"));
        compile_program_to_executable_with_opts(
            &binaries,
            "FileDescriptorReuse",
            runtime_staticlib(),
            &exe,
            config,
        )
        .expect("brolgac compilation failed");
        let run_dir = TempDir::new().expect("scratch dir");
        let native = Command::new("sh")
            .current_dir(run_dir.path())
            .args(["-c", "ulimit -n 64 && exec \"$0\""])
            .arg(&exe)
            .env("FDREUSE_ROUNDS", rounds)
            .envs(failing_copy.iter().copied())
            .test_output("FileDescriptorReuse");
        assert_same_output(
            &format!("FileDescriptorReuse {label} with 64 descriptors"),
            &native,
            &jvm,
        );
    }
}

/// The queue folder and the outputs of `read` that the status page fixture works on: one running
/// and several waiting jobs, names with markup and non-ASCII text, and files that are empty, half
/// written, malformed or not UTF-8. The sources are a fresh read, an empty queue, a stale one
/// and a torn output, and one that is not there. Six more outputs sit either side of the
/// America/New_York changes of 2026 (the clocks go back on 1 November at 06:00 UTC and forward
/// on 8 March at 07:00 UTC), so one page shows the same wall-clock hour at two offsets. Reservation
/// files cover a plain reason, an empty file, markup, a reason of several lines, one that is cut at
/// 200 characters in the middle of a pair of surrogates, a file of only a newline, one that is not
/// UTF-8 and one with control characters; the outputs add reserved hosts, with and without jobs,
/// and records a foreign writer could produce.
fn queue_status_setup(dir: &Path) {
    let queue = dir.join("queue");
    fs::create_dir_all(queue.join("subfolder")).expect("the queue folder is creatable");
    let jobs: [(&str, &[u8]); 13] = [
        ("100", b"build one\ttime\trunning\t1797081817\t300\n"),
        (
            "106",
            b"nightly\twhole\trunning\t1797081700\t1800\tverify <b>\n",
        ),
        (
            "107",
            b"merge train\twhole\trunning\t1797081800\t\tpreparing\n",
        ),
        ("101", b"verify <b>&\"x\" 'y'\tcount\twaiting\t1797081634\n"),
        ("102", b"later\ttime\twaiting\t1797081730\tbad"),
        (
            "103",
            "caf\u{e9} \u{65e5}\u{672c} \u{1f600}\ttime\twaiting\t1797081700\n".as_bytes(),
        ),
        ("104", b"same time, after\tcount\twaiting\t1797081730\n"),
        ("200", b""),
        ("201", b"half\ttime\n"),
        ("202", b"bad kind\tdaily\twaiting\t5\n"),
        ("203", b"not a number\ttime\twaiting\tabc\n"),
        ("204", b"two\ttime\twaiting\t1\nlines\ttime\twaiting\t2\n"),
        ("205", b"\xff\xfe\ttime\twaiting\t1\n"),
    ];
    for (name, content) in jobs {
        fs::write(queue.join(name), content).expect("a job file is writable");
    }
    let mut estimates = String::from("queue-status\t1\t1797081895\n");
    for seconds in [
        "12", "19", "20", "24", "25", "39", "54", "55", "59", "60", "90", "900", "1199", "1200",
        "1499", "1500", "3299", "3300", "3599", "3600", "5400", "bad", "-1", "0", "",
    ] {
        estimates.push_str(&format!(
            "job\twaiting\ttime\trun {seconds}\t1797081800\t{seconds}\n"
        ));
    }
    estimates.push_str("job\trunning\tcount\tactive\t1797081800\t300\nskipped\t0\nend\n");
    fs::write(dir.join("estimates.txt"), estimates).expect("an output file is writable");
    let long_reason = format!("{}{}", "a".repeat(198), "\u{1f600}".repeat(5));
    let reservations: [(&str, Vec<u8>); 8] = [
        (
            "reserved.txt",
            b"fuzz run in progress, back at noon\n".to_vec(),
        ),
        ("reserved-empty.txt", Vec::new()),
        (
            "reserved-markup.txt",
            b"<script>alert(1)</script> & \"q\" 'r'\nsecond line is dropped\n".to_vec(),
        ),
        (
            "reserved-lines.txt",
            b"\n\nthe first line is empty, so no reason\n".to_vec(),
        ),
        (
            "reserved-long.txt",
            format!("{long_reason}\nmore\n").into_bytes(),
        ),
        ("reserved-newline.txt", b"\n".to_vec()),
        ("reserved-binary.txt", b"bad \xff\xfe bytes".to_vec()),
        (
            "reserved-control.txt",
            b"\ttab\x01ctl\x1b[31m\x7fend\r\nnext\n".to_vec(),
        ),
    ];
    for (name, content) in &reservations {
        fs::write(dir.join(name), content).expect("a reservation file is writable");
    }
    let outputs: [(&str, &str); 16] = [
        (
            "whole.txt",
            "queue-status\t1\t1797081899\njob\trunning\twhole\tnightly\t1797081700\t1800\tverify <b>\n\
             job\trunning\ttime\tother job\t1797081800\t300\nskipped\t0\nend\n",
        ),
        (
            "fresh.txt",
            "queue-status\t1\t1797081895\njob\trunning\ttime\tone <i>\t1797081800\n\
             job\twaiting\tcount\ttwo\t1797081850\nskipped\t1\nend\n",
        ),
        (
            "empty.txt",
            "queue-status\t1\t1797081899\nskipped\t0\nend\n",
        ),
        (
            "stale.txt",
            "queue-status\t1\t1797080000\njob\trunning\ttime\told\t1797079000\nskipped\t0\nend\n",
        ),
        (
            "torn.txt",
            "queue-status\t1\t1797081899\njob\trunning\ttime\tcut off\t17970",
        ),
        (
            "fall-before.txt",
            "queue-status\t1\t1793511000\njob\trunning\ttime\tbefore\t1793510000\nskipped\t0\nend\n",
        ),
        (
            "fall-after.txt",
            "queue-status\t1\t1793514000\njob\trunning\ttime\tafter\t1793513000\nskipped\t0\nend\n",
        ),
        (
            "fall-old.txt",
            "queue-status\t1\t1793487600\nskipped\t0\nend\n",
        ),
        (
            "spring-before.txt",
            "queue-status\t1\t1772952600\njob\trunning\ttime\tbefore\t1772952000\nskipped\t0\nend\n",
        ),
        (
            "spring-after.txt",
            "queue-status\t1\t1772953800\njob\trunning\ttime\tafter\t1772953000\nskipped\t0\nend\n",
        ),
        (
            "reserved-empty-queue.txt",
            "queue-status\t1\t1797081899\nreserved\tfuzz run <b>in</b> progress\nskipped\t0\nend\n",
        ),
        (
            "reserved-jobs.txt",
            "queue-status\t1\t1797081899\nreserved\tcount jobs only\n\
             job\trunning\tcount\tbudget\t1797081800\njob\twaiting\tcount\tsecond\t1797081850\n\
             skipped\t0\nend\n",
        ),
        (
            "reserved-blank.txt",
            "queue-status\t1\t1797081899\nreserved\t\nskipped\t0\nend\n",
        ),
        (
            "reserved-foreign.txt",
            "queue-status\t1\t1797081899\nreserved\ttabs\tand\x01controls <i>x</i>\nskipped\t0\nend\n",
        ),
        (
            "reserved-late.txt",
            "queue-status\t1\t1797081899\njob\trunning\ttime\tone\t1797081800\nreserved\tlate\n\
             skipped\t0\nend\n",
        ),
        (
            "reserved-twice.txt",
            "queue-status\t1\t1797081899\nreserved\tone\nreserved\ttwo\nskipped\t0\nend\n",
        ),
    ];
    for (name, content) in outputs {
        fs::write(dir.join(name), content).expect("an output file is writable");
    }
}

/// The queue status fixture, in every mode and with its usage errors, on made-up data. Every run
/// that gives a clock gets a fixed one, and the environment's zone is New_York, so a run without
/// `--zone` shows the default zone and the result does not depend on the machine's zone. The
/// default clock has no run here, because its output differs from one run to the next. The
/// program compiles once and every run takes its own arguments, in the JVM, both ahead-of-time
/// builds and the JIT.
#[test]
fn queue_status_matches_openjdk() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join("QueueStatus.java")]],
        workdir.path(),
    );
    let sources = [
        "whole=whole.txt",
        "fresh=fresh.txt",
        "empty=empty.txt",
        "--sleeps",
        "awake=estimates.txt",
        "--sleeps",
        "idle=stale.txt",
        "--sleeps",
        "absent=missing.txt",
        "--sleeps",
        "--failed",
        "sleeping=fresh.txt",
        "--failed",
        "offline=fresh.txt",
        "stale=stale.txt",
        "torn=torn.txt",
        "gone=missing.txt",
    ];
    let page = |head: &[&'static str], sources: &[&'static str]| [head, sources].concat();
    let runs: Vec<Vec<&str>> = vec![
        vec!["read", "--now", "1797081900", "queue"],
        vec!["read", "--now", "1797081900", "missing-folder"],
        // Reservation files, with a queue and with an empty folder, and a file that is not there.
        vec!["read", "--now", "1797081900", "queue", "reserved.txt"],
        vec!["read", "--now", "1797081900", "queue", "reserved-empty.txt"],
        vec!["read", "--now", "1797081900", "queue", "no-such-file.txt"],
        vec![
            "read",
            "--now",
            "1797081900",
            "queue",
            "reserved-markup.txt",
        ],
        vec!["read", "--now", "1797081900", "queue", "reserved-lines.txt"],
        vec!["read", "--now", "1797081900", "queue", "reserved-long.txt"],
        vec![
            "read",
            "--now",
            "1797081900",
            "queue",
            "reserved-newline.txt",
        ],
        vec![
            "read",
            "--now",
            "1797081900",
            "queue",
            "reserved-binary.txt",
        ],
        vec![
            "read",
            "--now",
            "1797081900",
            "queue",
            "reserved-control.txt",
        ],
        vec!["read", "--now", "1797081900", "queue", "queue/subfolder"],
        vec![
            "read",
            "--now",
            "1797081900",
            "queue",
            "reserved.txt",
            "extra",
        ],
        vec![
            "read",
            "--now",
            "1797081900",
            "missing-folder",
            "reserved.txt",
        ],
        // The two zone-free reads also stand for the host's zone not mattering to `read`.
        page(
            &["page", "--now", "1797081900", "--zone", "UTC", "-", "30"],
            &sources,
        ),
        page(
            &[
                "page",
                "--now",
                "1797081900",
                "--zone",
                "UTC",
                "page.html",
                "30",
            ],
            &sources[..2],
        ),
        // The environment's zone, with no override.
        page(&["page", "--now", "1797081900", "-", "30"], &sources[..2]),
        // The clocks go back at 06:00 UTC: the read before it is 01:30 at -04:00, the one after
        // it 01:20 at -05:00, and the page is written at 01:30 at -05:00. The zone is the
        // environment's.
        page(
            &["page", "--now", "1793514600", "-", "1800"],
            &[
                "before=fall-before.txt",
                "after=fall-after.txt",
                "old=fall-old.txt",
            ],
        ),
        // The clocks go forward at 07:00 UTC: 01:50 at -05:00 is followed by 03:10 at -04:00.
        page(
            &[
                "page",
                "--zone",
                "America/New_York",
                "--now",
                "1772955000",
                "-",
                "1800",
            ],
            &["before=spring-before.txt", "after=spring-after.txt"],
        ),
        page(
            &[
                "page",
                "--now",
                "1797081900",
                "--zone",
                "Asia/Kolkata",
                "-",
                "30",
            ],
            &sources[..2],
        ),
        // Reserved hosts beside an unreserved one, an output from an older `read` (fresh.txt has no
        // reservation record) and one that is not there.
        page(
            &["page", "--now", "1797081900", "--zone", "UTC", "-", "30"],
            &[
                "empty-queue=reserved-empty-queue.txt",
                "jobs=reserved-jobs.txt",
                "blank=reserved-blank.txt",
                "foreign=reserved-foreign.txt",
                "plain=empty.txt",
                "older=fresh.txt",
                "gone=missing.txt",
            ],
        ),
        // A record out of place or repeated makes the output malformed.
        page(
            &["page", "--now", "1797081900", "--zone", "UTC", "-", "30"],
            &["late=reserved-late.txt", "twice=reserved-twice.txt"],
        ),
        vec![
            "page",
            "--now",
            "1797081900",
            "--zone",
            "Not/AZone",
            "-",
            "30",
            "a=fresh.txt",
        ],
        vec!["page", "--now", "1797081900", "-", "0", "a=fresh.txt"],
        vec!["page", "--now", "1797081900", "-", "30", "no-separator"],
        vec!["page", "--now", "1797081900", "--now", "5", "-", "30"],
        vec!["page", "--now", "abc", "-", "30"],
        vec!["page", "--bogus", "1", "-", "30"],
        vec!["page", "--now"],
        vec!["page", "-"],
        vec!["read", "--zone", "UTC", "queue"],
        vec!["read"],
        vec![],
    ];
    let invocations: Vec<Invocation> = runs
        .iter()
        .map(|args| Invocation {
            env: &[("TZ", "America/New_York")],
            args,
            ..Default::default()
        })
        .collect();
    assert_class_dir_parity_in(
        workdir.path(),
        "QueueStatus",
        &invocations,
        Default::default(),
        Some(queue_status_setup),
        IrText::Drop,
    );
}

/// An `InputStreamReader` keeps the bytes of an unfinished char when its stream's read fails.
#[test]
fn a_failed_read_keeps_an_unfinished_character() {
    assert_fixture_parity_all_modes("FailedReadDecoding", &[]);
}

/// An `InputStreamReader` reads its stream again after the stream's end.
#[test]
fn a_reader_reads_on_after_an_end_of_input() {
    assert_fixture_parity_all_modes("ReadAfterEnd", &[]);
}

/// A `BufferedReader` gives what OpenJDK's does after its reader fails, and still skips the `\n`
/// of a line that ended with `\r`.
#[test]
fn a_failed_read_leaves_a_buffered_reader_as_on_openjdk() {
    assert_fixture_parity_all_modes("FailedReadBuffering", &[]);
}

/// Reads literals and bytes, classifies and compares addresses, with no socket.
#[test]
fn socket_addresses_are_read_and_compared_as_on_openjdk() {
    assert_fixture_parity_all_modes("SocketAddresses", &[]);
}

/// Lookups that the system's own resolver answers: a name it has and names it cannot have.
#[test]
fn a_local_name_and_an_unknown_one_are_looked_up_as_on_openjdk() {
    assert_fixture_parity_all_modes("SocketLocalNames", &[]);
}

/// The machine's own interfaces, which say more on a machine with several.
#[test]
fn network_interfaces_are_listed_as_on_openjdk() {
    assert_fixture_parity_all_modes("NetworkInterfaces", &[]);
}

/// A machine with aliases, broadcast addresses, a tunnel, interfaces that are down and one with no
/// address, listed also for IPv4 alone and in the last run with an interface that goes.
#[test]
fn several_interfaces_are_listed_in_order_and_one_that_goes_as_on_openjdk() {
    if on_linux("needs a macOS port: the interfaces are stood in for with `LD_PRELOAD`") {
        assert_preload_parity(
            "NetworkInterfaces",
            include_str!("interfaces.c"),
            &[&["order"], &["order", "ipv4"], &["order", "gone"]],
            &[],
            |_| {},
        );
    }
}

#[test]
fn addresses_are_reachable_as_on_openjdk() {
    let at_once = on_linux(
        "needs a macOS expectation: OpenJDK's answer within 0 ms changes from call to call",
    );
    let env: &[_] = if at_once {
        &[]
    } else {
        &[("REACH_WITH_TIME", "1")]
    };
    assert_fixture_parity_all_modes("InterfaceReach", env);
    if on_linux("needs a macOS port: the interfaces are stood in for with `LD_PRELOAD`") {
        assert_preload_parity(
            "InterfaceReach",
            include_str!("interfaces.c"),
            &[&[]],
            &[],
            |_| {},
        );
    }
}

/// Waits for a host that answers nothing, beside a thread that keeps running and interrupts.
#[test]
fn a_reachability_test_keeps_its_time_limit_as_on_openjdk() {
    if on_linux("needs a macOS port: the echo port is stalled with `LD_PRELOAD`") {
        assert_preload_parity(
            "InterfaceReachWaits",
            include_str!("stalled_echo.c"),
            &[&[]],
            &[],
            |_| {},
        );
    }
}

/// Builds the library of `source` in `dir`, and returns the environment that puts it in front of
/// the system.
fn preload_environment(dir: &Path, source: &str) -> Vec<(&'static str, String)> {
    fs::write(dir.join("preload.c"), source).expect("write the library's source");
    run_tool(
        dir,
        "cc",
        &["-shared", "-fPIC", "-o", "preload.so", "preload.c", "-ldl"],
    );
    let library = dir.join("preload.so");
    let library = library.to_str().expect("a UTF-8 temp dir").to_owned();
    let mut environment = vec![("LD_PRELOAD", library)];
    if under_asan() {
        let asan = match std::env::var("ASAN_OPTIONS") {
            Ok(options) => format!("{options}:verify_asan_link_order=0"),
            Err(_) => "verify_asan_link_order=0".to_owned(),
        };
        environment.push(("ASAN_OPTIONS", asan));
    }
    environment
}

/// Runs a fixture with the library built from `source` in front of the system, in a fresh working
/// directory that `setup` fills, once for each of `invocations`.
fn assert_preload_parity(
    class: &str,
    source: &str,
    invocations: &[&[&str]],
    env: &[(&str, &str)],
    setup: fn(&Path),
) {
    let workdir = TempDir::new().expect("failed to create temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join(format!("{class}.java"))]],
        workdir.path(),
    );
    let preload = preload_environment(workdir.path(), source);
    let mut all: Vec<_> = preload.iter().map(|(k, v)| (*k, v.as_str())).collect();
    all.extend_from_slice(env);
    let invocations: Vec<_> = invocations
        .iter()
        .map(|&args| Invocation {
            env: &all,
            args,
            ..Default::default()
        })
        .collect();
    assert_class_dir_parity_in(
        workdir.path(),
        class,
        &invocations,
        Default::default(),
        Some(setup),
        IrText::Drop,
    );
}

/// [`assert_preload_parity`] with `resolver.c`, in a folder with the FIFOs its lookups wait on,
/// on a machine named `hostname`.
fn assert_resolver_parity(
    class: &str,
    hostname: &str,
    invocations: &[&[&str]],
    env: &[(&str, &str)],
) {
    let mut all = vec![("RESOLVER_DIR", "."), ("RESOLVER_HOSTNAME", hostname)];
    all.extend_from_slice(env);
    assert_preload_parity(
        class,
        include_str!("resolver.c"),
        invocations,
        &all,
        resolver_fifos,
    );
}

fn resolver_fifos(dir: &Path) {
    for name in ["a", "av", "f", "fv", "c", "cv", "reverse"] {
        let path = CString::new(dir.join(name).into_os_string().into_vec()).expect("no NUL");
        // SAFETY: The path is a C string.
        assert_eq!(unsafe { libc::mkfifo(path.as_ptr(), 0o600) }, 0, "{name}");
    }
}

/// Names, literals, scopes, reverse lookups and the sockets made from names, with the calls that
/// reach the resolver counted by what it logs.
#[test]
fn names_are_looked_up_as_on_openjdk() {
    if on_linux("needs a macOS port: the resolver is stood in for with `LD_PRELOAD`") {
        assert_resolver_parity(
            "SocketNames",
            "two.invalid",
            &[&[], &["ipv6"]],
            // One name has a letter that not every locale can write.
            &[("RESOLVER_LOG", "1"), ("LC_ALL", "C.UTF-8")],
        );
    }
}

/// The cache times of `networkaddress.cache.*`, each set in a run of its own.
#[test]
fn security_properties_set_how_long_a_name_is_kept() {
    if on_linux("needs a macOS port: the resolver is stood in for with `LD_PRELOAD`") {
        assert_resolver_parity(
            "SecurityNameCache",
            "two.invalid",
            &[
                &["none"],
                &["unreadable"],
                &["late"],
                &["localFirst"],
                &["stale"],
                &["waiting"],
            ],
            &[],
        );
        assert_resolver_parity("SecurityNameCache", "once-h.invalid", &[&["local"]], &[]);
    }
}

/// A name with a letter that the locale cannot write still reaches the resolver as the program gave
/// it. OpenJDK asks for `?.invalid`, which is another host.
#[test]
fn a_name_outside_the_locale_is_looked_up_as_given() {
    if on_linux("needs a macOS port: the resolver is stood in for with `LD_PRELOAD`") {
        let (workdir, exe) = build_fixture_natively("SocketNameOutsideLocale");
        let preload = preload_environment(workdir.path(), include_str!("resolver.c"));
        let mut env: Vec<_> = preload.iter().map(|(k, v)| (*k, v.as_str())).collect();
        env.extend([("RESOLVER_DIR", "."), ("RESOLVER_HOSTNAME", "two.invalid")]);
        env.extend([("RESOLVER_LOG", "1"), ("LC_ALL", "C")]);
        let jvm = oracle::java()
            .args(["-cp", ".", "SocketNameOutsideLocale"])
            .current_dir(workdir.path())
            .envs(env.iter().copied())
            .output()
            .expect("run java");
        let native = Command::new(exe)
            .current_dir(workdir.path())
            .envs(env.iter().copied())
            .test_output("SocketNameOutsideLocale");
        for (out, asked) in [(jvm, "?"), (native, "é")] {
            assert_eq!(String::from_utf8_lossy(&out.stdout), "unknown host\n");
            let log = String::from_utf8_lossy(&out.stderr);
            assert_eq!(log, format!("resolver: lookup {asked}.invalid\n"));
        }
    }
}

/// A connect to `0.0.0.0` or `::` goes to the address of the machine's name, on machines whose name
/// resolves as it does here, to another address than loopback's, and not at all.
#[test]
fn a_connect_to_the_wildcard_address_goes_where_it_does_on_openjdk() {
    assert_fixture_parity_all_modes("SocketWildcard", &[]);
    if on_linux("needs a macOS port: the resolver is stood in for with `LD_PRELOAD`") {
        assert_resolver_parity("SocketWildcard", "two.invalid", &[&[]], &[]);
        assert_resolver_parity("SocketWildcard", "nosuch.invalid", &[&[]], &[]);
        // The lookup is kept a while, so each of these has a run of its own.
        assert_resolver_parity(
            "SocketWildcard",
            "hold-a.invalid",
            &[
                &["wait", "platform"],
                &["wait", "virtual"],
                &["timeout", "platform"],
                &["timeout", "virtual"],
                &["close", "platform"],
                &["close", "virtual"],
                &["interrupt", "platform"],
                &["interrupt", "virtual"],
            ],
            &[],
        );
    }
}

#[test]
fn a_lookup_holds_only_the_threads_that_want_its_answer_as_on_openjdk() {
    if on_linux("needs a macOS port: the resolver is stood in for with `LD_PRELOAD`") {
        assert_resolver_parity("SocketLookups", "two.invalid", &[&[]], &[]);
        assert_resolver_parity(
            "SocketLookups",
            "two.invalid",
            &[&[]],
            &[("JRT_GC_STRESS", "1")],
        );
    }
}

#[test]
fn socket_options_read_back_as_on_openjdk() {
    assert_fixture_parity_all_modes("SocketOptionValues", &[]);
}

/// OpenJDK takes a linger time as hundredths of a second on macOS, where it is documented in
/// seconds and with the system's longest time for a longer one.
#[test]
fn a_linger_time_is_in_seconds_up_to_the_systems_longest() {
    if on_linux("Linux only: on macOS OpenJDK takes the seconds for hundredths of one") {
        assert_fixture_parity_all_modes("SocketLinger", &[]);
    } else {
        assert_eq!(
            run_fixture_natively("SocketLinger", &[], &[]),
            "1: 1 1\n327: 327 327\n328: 327 327\n5000: 327 327\n65535: 327 327\n\
             100000: 327 327\nwaited a second: true\n"
        );
    }
}

#[test]
fn an_option_the_system_refuses_throws_as_on_openjdk() {
    if on_linux("needs a macOS port: options are refused with `LD_PRELOAD`") {
        assert_preload_parity(
            "SocketRefused",
            include_str!("refused_options.c"),
            &[&[]],
            &[("REFUSE_OPTIONS", "1")],
            |_| {},
        );
    }
}

#[test]
fn shut_down_streams_and_urgent_data_behave_as_on_openjdk() {
    assert_fixture_parity_all_modes("SocketShutdown", &[]);
    assert_fixture_parity_all_modes("SocketShutdown", &[("JRT_GC_STRESS", "1")]);
}

/// A program with no threads makes plain blocking calls.
#[test]
fn one_thread_talks_to_itself_over_loopback_as_on_openjdk() {
    assert_fixture_parity_all_modes("SocketLoopback", &[]);
}

#[test]
fn socket_calls_that_cannot_be_made_throw_as_on_openjdk() {
    assert_fixture_parity_all_modes("SocketErrors", &[]);
}

/// Waits for connections, bytes and room, beside a thread that keeps running.
#[test]
fn threads_wait_on_sockets_beside_running_threads_as_on_openjdk() {
    assert_fixture_parity_all_modes("SocketThreads", &[]);
}

#[test]
fn a_close_an_interrupt_and_a_time_limit_end_socket_calls_as_on_openjdk() {
    assert_fixture_parity_all_modes("SocketEnds", &[]);
}

/// Plain and scheduler accept paths, default and IPv4-only sockets, with and without a deadline.
#[test]
fn reset_peers_leave_socket_accept_usable_as_on_openjdk() {
    let work = TempDir::new().expect("a fixture folder");
    compile_java_stages(
        &[vec![fixtures_dir().join("SocketAcceptResets.java")]],
        work.path(),
    );
    for entry in ["SocketAcceptResets", "SocketAcceptResetThreads"] {
        assert_class_dir_parity_in(
            work.path(),
            entry,
            &[
                Invocation::default(),
                Invocation {
                    args: &["ipv4"],
                    ..Default::default()
                },
            ],
            Default::default(),
            None,
            IrText::Drop,
        );
    }
}

/// The first connect is observed in Linux's TCP tables before a second is queued.
#[test]
#[cfg_attr(
    not(target_os = "linux"),
    ignore = "needs a macOS port: a pending connect is observed in `/proc/net/tcp` and `/proc/net/tcp6`"
)]
fn a_second_socket_connect_waits_for_the_first_as_on_openjdk() {
    assert_fixture_parity_all_modes("SocketSecondConnect", &[]);
}

/// A fault-injected library closes accepted handles before and after constructor adoption.
#[test]
fn failed_socket_accept_construction_closes_its_handle_once() {
    use super::common::{assert_class_dir_parity_with_library, javac_command, stdlib_dir};
    use crate::CachedJavac;
    use ristretto_classfile::ClassFile;

    let source = TempDir::new().expect("fault-injected sources");
    let patch = TempDir::new().expect("fault-injected library classes");
    let app = TempDir::new().expect("ownership fixture classes");
    let faults = fixtures_dir().join("library/brolga/internal/AcceptFaults.java");
    let mut sources = Vec::new();
    for name in ["Socket", "ServerSocket", "SocketHandle"] {
        let mut text =
            fs::read_to_string(workspace_root().join(format!("jstdlib/java/net/{name}.java")))
                .expect("socket source");
        if name == "SocketHandle" {
            for (needle, injected) in [
                (
                    "    static InetAddress address(byte[] bytes, int[] out) {",
                    "brolga.internal.AcceptFaults.address();",
                ),
                (
                    "    void localName(byte[] address, int[] out) throws SocketException {",
                    "brolga.internal.AcceptFaults.localName();",
                ),
                (
                    "            int result = NativeSockets.close(handle);",
                    "brolga.internal.AcceptFaults.closed();",
                ),
            ] {
                assert_eq!(text.matches(needle).count(), 1, "one fault injection point");
                text = text.replacen(needle, &format!("{needle}\n        {injected}"), 1);
            }
        }
        let path = source.path().join(format!("{name}.java"));
        fs::write(&path, text).expect("injected source");
        sources.push(path);
    }
    let compiled = javac_command()
        .args(["-proc:none", "-g", "--patch-module"])
        .arg(format!(
            "java.base={}:{}",
            stdlib_dir().display(),
            source.path().display()
        ))
        .arg("-d")
        .arg(patch.path())
        .args(&sources)
        .arg(&faults)
        .cached_output()
        .expect("compile injected library");
    assert!(
        compiled.status.success(),
        "{}",
        String::from_utf8_lossy(&compiled.stderr)
    );
    fs::create_dir_all(app.path().join("brolga/internal")).expect("fixture package");
    let mut library = stdlib_classes().to_vec();
    let mut replacements = Vec::new();
    collect_files_with_ext(patch.path(), "class", &mut replacements);
    replacements.sort();
    let mut replaced = 0;
    for path in replacements {
        let bytes = fs::read(&path).expect("injected class");
        let class = ClassFile::from_bytes(&bytes).expect("class file");
        let name = class.class_name().expect("class name").to_rust_string();
        if name.starts_with("brolga/internal/AcceptFault") {
            fs::write(app.path().join(format!("{name}.class")), bytes).expect("fixture class");
        } else {
            let old = library
                .iter_mut()
                .find(|old| {
                    ClassFile::from_bytes(old)
                        .expect("library class")
                        .class_name()
                        .expect("library class name")
                        .to_rust_string()
                        == name
                })
                .expect("replacement has a library original");
            *old = bytes;
            replaced += 1;
        }
    }
    assert!(replaced >= 3, "all three socket classes are replaced");
    for entry in [
        "brolga/internal/AcceptFaults",
        "brolga/internal/AcceptFaultThreads",
    ] {
        assert_class_dir_parity_with_library(
            app.path(),
            entry,
            &[
                Invocation {
                    jvm_options: &["-Daccept.oracle=true"],
                    ..Default::default()
                },
                Invocation {
                    args: &["ipv4"],
                    jvm_options: &["-Daccept.oracle=true"],
                    ..Default::default()
                },
            ],
            &library,
        );
    }
}

/// A collection moves nothing and frees nothing that a waiting call uses.
#[test]
fn a_collection_beside_waiting_socket_calls_leaves_their_arrays() {
    assert_fixture_parity_all_modes("SocketCollect", &[]);
    assert_fixture_parity_all_modes("SocketCollect", &[("JRT_GC_STRESS", "1")]);
}

#[test]
fn a_byte_array_stream_takes_its_own_buffer_as_openjdk_does() {
    assert_fixture_parity_all_modes("ByteArrayOutputWrite", &[]);
}

#[test]
fn pushback_bounds_and_closed_standard_input_match_openjdk() {
    for fixture in ["PushbackBounds", "StandardInputClosed"] {
        assert_fixture_parity_all_modes(fixture, &[]);
    }
}

#[test]
fn line_number_marks_match_openjdk() {
    assert_fixture_parity_all_modes("LineNumberMarks", &[]);
}

#[test]
fn device_skips_and_malformed_strings_match_openjdk() {
    assert_fixture_parity_all_modes("FileStreamDevices", &[]);
}

#[test]
fn a_request_sent_again_by_another_route_carries_that_routes_head() {
    assert_native_output_all_modes(
        "UrlHttpResent",
        include_str!("../../../../tests/fixtures/UrlHttpResent.expected"),
    );
}

/// Reads one request, with its body, and returns it as text, or `None` at the connection's end.
fn read_request(from: &mut BufReader<TcpStream>) -> Option<String> {
    let mut request = String::new();
    while !request.ends_with("\r\n\r\n") {
        if from.read_line(&mut request).expect("read a request's head") == 0 {
            return None;
        }
    }
    let lower = request.to_ascii_lowercase();
    let mut body = Vec::new();
    if lower.contains("transfer-encoding: chunked") {
        while !body.ends_with(b"0\r\n\r\n") {
            let read = from.read_until(b'\n', &mut body).expect("read a chunk");
            assert!(read > 0, "the body ended early");
        }
    } else if let Some((_, rest)) = lower.split_once("content-length: ") {
        let length = rest.split("\r\n").next().expect("a split has a first part");
        body.resize(length.parse().expect("a body's length"), 0);
        from.read_exact(&mut body).expect("read a body");
    }
    request.push_str(&String::from_utf8_lossy(&body));
    Some(request)
}

/// The peers are here because the proxy's end has to arrive while no thread of the program's runs.
#[test]
fn a_streamed_body_sent_by_another_route_carries_that_routes_head() {
    let (_folder, program) = build_fixture_natively("UrlHttpStaleUpload");
    for mode in ["fixed", "chunked"] {
        let listen = || TcpListener::bind("127.0.0.1:0").expect("listen on the loopback");
        let (proxy, origin) = (listen(), listen());
        let port = |of: &TcpListener| of.local_addr().expect("a bound address").port();
        let ports = [port(&proxy), port(&origin)].map(|port| port.to_string());
        // Forwards one request that has a login, then sends a stray byte and is gone.
        thread::spawn(move || {
            for socket in proxy.incoming() {
                let mut from = BufReader::new(socket.expect("accept at the proxy"));
                while let Some(request) = read_request(&mut from) {
                    let signed = request.contains("Proxy-authorization: ");
                    let answer: &[u8] = if signed {
                        b"HTTP/1.1 200 OK\r\nContent-Length: 7\r\n\r\nthrough"
                    } else {
                        b"HTTP/1.1 407 Who\r\nProxy-Authenticate: Basic realm=\"p\"\r\n\
                          Content-Length: 0\r\n\r\n"
                    };
                    from.get_mut()
                        .write_all(answer)
                        .expect("answer at the proxy");
                    if signed {
                        drop(proxy);
                        thread::sleep(Duration::from_millis(100));
                        from.get_mut().write_all(b"x").expect("send a stray byte");
                        return;
                    }
                }
            }
        });
        let (seen, arrived) = mpsc::channel();
        thread::spawn(move || {
            for socket in origin.incoming() {
                let mut from = BufReader::new(socket.expect("accept at the origin"));
                while let Some(request) = read_request(&mut from) {
                    seen.send(request).expect("the test waits for the request");
                    from.get_mut()
                        .write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 6\r\n\r\ndirect")
                        .expect("answer at the origin");
                }
            }
        });
        let run = Command::new(&program)
            .arg(mode)
            .args(ports)
            .test_output(&format!("UrlHttpStaleUpload {mode}"));
        assert_eq!(
            String::from_utf8_lossy(&run.stdout),
            "200 through\nconnectFailed /two\n200 direct\n",
            "{mode}: {}",
            String::from_utf8_lossy(&run.stderr)
        );
        let request = arrived.recv().expect("a request reached the origin");
        assert!(request.starts_with("POST /two HTTP/1.1\r\n"), "{request}");
        assert!(
            !request.to_ascii_lowercase().contains("proxy-"),
            "{request}"
        );
        assert!(
            request.contains("\r\nConnection: keep-alive\r\n"),
            "{request}"
        );
    }
}

#[test]
fn a_disabled_scheme_is_not_used_with_a_proxy_as_on_openjdk() {
    let runs: &[&[&str]] = &[
        &["both"],
        &["both", ""],
        &["both", "Basic"],
        &["both", "bASIC"],
        &["both", "Digest,Basic"],
        &["both", "Digest, Basic"],
        &["both", "Digest"],
        &["both", "Basic;Digest"],
        &["client", " Digest , Basic "],
        &["fields"],
        &["challenges"],
        &["server"],
        &["set-late"],
        &["cleared"],
        &["made"],
    ];
    let workdir = TempDir::new().expect("create a temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join("UrlHttpDisabled.java")]],
        workdir.path(),
    );
    let invocations: Vec<_> = runs
        .iter()
        .map(|args| Invocation {
            args,
            ..Default::default()
        })
        .collect();
    assert_class_dir_parity_in(
        workdir.path(),
        "UrlHttpDisabled",
        &invocations,
        Default::default(),
        None,
        IrText::Drop,
    );
}

/// The peer is a process of its own because its end has to arrive while no thread of the program's
/// runs, and because this process has copies of its own sockets in each program it starts.
#[test]
fn a_kept_connection_that_ended_unread_is_replaced_as_on_openjdk() {
    let (folder, program) = build_fixture_natively("UrlHttpEnded");
    let run = |jvm: bool| {
        let ended = TempDir::new().expect("create a temp dir");
        let mut peer = Command::new("python3")
            .arg(fixtures_dir().join("ending_peer.py"))
            .arg(ended.path())
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .spawn()
            .expect("python3 starts");
        let mut said = BufReader::new(peer.stdout.take().expect("the output is piped"));
        let mut port = String::new();
        said.read_line(&mut port).expect("the peer says its port");
        let port = port.trim_end();
        let output = if jvm {
            oracle::java()
                .arg("-cp")
                .arg(folder.path())
                .arg("UrlHttpEnded")
                .arg(port)
                .arg(ended.path())
                .output()
                .expect("run the fixture on the JVM")
        } else {
            Command::new(&program)
                .arg(port)
                .arg(ended.path())
                .test_output("UrlHttpEnded")
        };
        // The peer ends with its input.
        drop(peer.stdin.take());
        assert!(peer.wait().expect("the peer ends").success());
        let arrived: Vec<(usize, String)> = said
            .lines()
            .map(|line| {
                let line = line.expect("read what arrived");
                let (connection, path) = line.split_once(' ').expect("a connection and a path");
                (connection.parse().expect("a number"), path.to_owned())
            })
            .collect();
        let side = if jvm { "the JVM" } else { "the program" };
        let stdout = String::from_utf8_lossy(&output.stdout).into_owned();
        // Every request arrives once, and a second one not where the first was.
        for (cell, line) in stdout.lines().enumerate() {
            let at = |which: &str| {
                let end = format!("/{cell}/{which}");
                let found: Vec<_> = arrived.iter().filter(|(_, p)| p.ends_with(&end)).collect();
                assert_eq!(found.len(), 1, "{side}: {line}: {end} arrived {found:?}");
                found[0].0
            };
            assert_ne!(at("one"), at("two"), "{side}: {line}");
        }
        stdout
    };
    let jvm = run(true);
    assert_eq!(jvm.lines().count(), 32, "{jvm}");
    assert_eq!(run(false), jvm);
}

#[test]
fn a_programs_own_proxy_login_goes_to_a_proxy_as_on_openjdk() {
    let workdir = TempDir::new().expect("create a temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join("UrlHttpOwnLogin.java")]],
        workdir.path(),
    );
    let runs: &[&[&str]] = &[&[], &["Digest"]];
    let invocations: Vec<_> = runs
        .iter()
        .map(|args| Invocation {
            args,
            ..Default::default()
        })
        .collect();
    assert_class_dir_parity_in(
        workdir.path(),
        "UrlHttpOwnLogin",
        &invocations,
        Default::default(),
        None,
        IrText::Drop,
    );
}

#[test]
fn a_programs_own_basic_login_stays_back_where_the_scheme_is_disabled() {
    let (_folder, program) = build_fixture_natively("UrlHttpOwnLogin");
    let run = Command::new(program)
        .arg("Basic")
        .test_output("UrlHttpOwnLogin Basic");
    assert_eq!(
        String::from_utf8_lossy(&run.stdout),
        include_str!("../../../../tests/fixtures/UrlHttpOwnLogin.expected"),
    );
}

#[test]
fn deflater_roundtrips_and_counts_match_openjdk() {
    assert_fixture_parity_all_modes("DeflaterBehavior", &[]);
}

#[test]
fn deflater_gives_turns_during_one_public_call() {
    assert_fixture_parity_all_modes("DeflaterTurns", &[]);
}

#[test]
fn abandoned_deflaters_and_task_local_streams_match_openjdk() {
    assert_fixture_parity_all_modes("DeflaterLifetime", &[]);
}

#[test]
fn deflater_heap_exhaustion_recovers_and_abandonment_reuses_storage() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join("DeflaterHeap.java")]],
        workdir.path(),
    );
    for (mode, maximum) in [("pressure", "8m"), ("small", "16m")] {
        check_natively_in_all_modes_within(
            workdir.path(),
            "DeflaterHeap",
            &[("DEFLATER_HEAP_MODE", mode), ("BROLGA_MAX_HEAP", maximum)],
            None,
            |label, run| {
                assert!(
                    run.status.success() && run.stderr.is_empty(),
                    "{mode} {label}: {}",
                    String::from_utf8_lossy(&run.stderr)
                );
            },
        );
    }
}

#[test]
fn deflater_parameter_changes_survive_finish_and_reset() {
    assert_fixture_parity_all_modes("DeflaterParameterTransitions", &[]);
}

#[test]
fn overlapping_deflate_buffers_preserve_the_input_of_each_call() {
    assert_native_output_all_modes(
        "DeflaterOverlap",
        include_str!("../../../../tests/fixtures/DeflaterOverlap.expected"),
    );
}

#[test]
fn deflater_stream_payloads_match_openjdk() {
    assert_fixture_parity_all_modes("DeflaterStreamPayloads", &[]);
}

#[test]
fn deflater_reuse_is_independent_of_the_previous_owner() {
    assert_fixture_parity_all_modes("DeflaterReuse", &[]);
}

#[test]
fn deflater_shared_stream_writes_preserve_complete_content() {
    assert_fixture_parity_all_modes("DeflaterSharedStreams", &[]);
}

#[test]
fn deflater_parameter_and_dictionary_boundaries_match_openjdk() {
    assert_fixture_parity_all_modes("DeflaterBoundaries", &[]);
}

#[test]
fn deflater_dictionary_and_overlap_copy_back_give_turns() {
    let workdir = TempDir::new().expect("create a fixture directory");
    compile_java_stages(
        &[vec![fixtures_dir().join("DeflaterLongTurns.java")]],
        workdir.path(),
    );
    let control = oracle::java()
        .arg("-Xmx1400m")
        .arg("-cp")
        .arg(workdir.path())
        .arg("DeflaterLongTurns")
        .arg("control")
        .output()
        .expect("run the JVM's disjoint-buffer control");
    assert!(
        control.status.success(),
        "{}",
        String::from_utf8_lossy(&control.stderr)
    );
    // The copy must span a time slice even on a fast machine. Collecting every one of its
    // 262,000 staged pieces would test collection throughput instead of scheduling.
    check_natively_in_all_modes_within(
        workdir.path(),
        "DeflaterLongTurns",
        &[("JRT_GC_STRESS", "0")],
        Some(RunLimits {
            memory_mib: 1536,
            address_space_mib: 3072,
            ..RunLimits::DEFAULT
        }),
        |label, run| assert_same_output(label, run, &control),
    );
}

#[test]
fn deflater_clones_share_one_resource_lifetime() {
    assert_fixture_parity_all_modes("DeflaterClones", &[]);
}

#[test]
fn deflater_callbacks_do_not_hold_private_locks() {
    assert_fixture_parity_all_modes("DeflaterCallbacks", &[]);
}

#[test]
fn deflater_bounded_stream_steps_do_not_give_turns() {
    let workdir = TempDir::new().expect("create a fixture directory");
    compile_java_stages(
        &[vec![fixtures_dir().join("DeflaterBoundedSteps.java")]],
        workdir.path(),
    );
    let control = oracle::java()
        .arg("-cp")
        .arg(workdir.path())
        .arg("DeflaterBoundedSteps")
        .arg("control")
        .output()
        .expect("run the JVM's bounded-step control");
    assert!(control.status.success());
    check_natively_in_all_modes_within(
        workdir.path(),
        "DeflaterBoundedSteps",
        &[],
        None,
        |label, run| {
            assert_same_output(label, run, &control);
        },
    );
}

#[test]
fn deflater_streams_fill_the_callers_output_buffer() {
    // The whole input, or a fiftieth of it under GC stress, where each allocation collects.
    let share = if under_gc_stress() { "50" } else { "1" };
    assert_fixture_parity_all_modes("DeflaterWriteBuffers", &[("INPUT_SHARE", share)]);
}

#[test]
fn deflater_internal_turns_preserve_the_stream_checksum() {
    let workdir = TempDir::new().expect("create a fixture directory");
    compile_java_stages(
        &[vec![fixtures_dir().join("DeflaterStreamTurns.java")]],
        workdir.path(),
    );
    let control = oracle::java()
        .arg("-cp")
        .arg(workdir.path())
        .arg("DeflaterStreamTurns")
        .arg("control")
        .output()
        .expect("run the JVM's completed-write control");
    assert!(control.status.success());
    check_natively_in_all_modes_within(
        workdir.path(),
        "DeflaterStreamTurns",
        &[],
        None,
        |label, run| assert_same_output(label, run, &control),
    );
}

#[test]
fn deflater_stream_callback_monitors_match_openjdk() {
    assert_fixture_parity_all_modes("DeflaterStreamMonitors", &[]);
}

#[test]
fn inflater_reuse_overlap_and_turns_match_openjdk() {
    assert_fixture_parity_all_modes("InflaterLifetime", &[]);
}

#[test]
fn inflater_heap_exhaustion_recovers_and_abandoned_engines_are_collected() {
    let workdir = TempDir::new().expect("failed to create temp dir");
    compile_java_stages(
        &[vec![fixtures_dir().join("InflaterLifetime.java")]],
        workdir.path(),
    );
    check_natively_in_all_modes_within(
        workdir.path(),
        "InflaterLifetime",
        &[("INFLATER_PRESSURE", "1"), ("BROLGA_MAX_HEAP", "8m")],
        None,
        |label, run| {
            assert!(
                run.status.success() && run.stderr.is_empty(),
                "{label}: {}",
                String::from_utf8_lossy(&run.stderr)
            );
        },
    );
}

#[test]
fn inflater_buffer_positions_and_slices_match_openjdk() {
    assert_fixture_parity_all_modes("InflaterBuffers", &[]);
}

#[test]
fn byte_channel_duplex_dispatch_matches_the_jvm() {
    assert_fixture_parity_all_modes("ChannelDuplex", &[]);
}

#[test]
fn tcp_channel_echo_and_adaptors_match_the_jvm() {
    assert_fixture_parity_all_modes("ChannelEcho", &[]);
}

#[test]
fn tcp_channel_connect_states_match_the_jvm() {
    assert_fixture_parity_all_modes("ChannelConnect", &[]);
}

#[test]
fn tcp_channel_open_with_an_address_matches_the_jvm() {
    assert_fixture_parity_all_modes("ChannelOpen", &[]);
}

#[test]
fn a_channel_that_is_not_opened_is_closed_also_where_the_system_fails() {
    if on_linux("needs a macOS port: `close` and `socket` are made to fail with `LD_PRELOAD`") {
        assert_preload_parity(
            "ChannelOpen",
            include_str!("failing_sockets.c"),
            &[&["failing"]],
            &[],
            |_| {},
        );
    }
}

#[test]
fn tcp_channel_writes_match_the_jvm() {
    assert_fixture_parity_all_modes("ChannelWrite", &[]);
}

/// Where OpenJDK returns from a blocking write with a part written, the documentation of `write`
/// and of `InterruptibleChannel` says that it writes the rest or throws.
#[test]
fn a_blocking_channel_write_returns_only_with_everything_written() {
    use std::fmt::Write as _;

    let mut expected = String::new();
    let threads = ["platform", "virtual"];
    for who in threads {
        for data in [
            "heap",
            "read-only",
            "slice",
            "several",
            "range",
            "1200 buffers of 2",
            "1200 buffers of 200",
            "3000 buffers of 2",
            "3000 buffers of 200",
        ] {
            writeln!(expected, "{who} {data} all true agree true").expect("a string takes it");
        }
    }
    for (event, thrown, open, interrupted) in [
        (
            "close",
            "java.nio.channels.AsynchronousCloseException",
            false,
            false,
        ),
        (
            "interrupt",
            "java.nio.channels.ClosedByInterruptException",
            false,
            true,
        ),
        (
            "shutdownOutput",
            "java.nio.channels.AsynchronousCloseException",
            true,
            false,
        ),
        ("reset", "java.io.IOException", true, false),
    ] {
        for who in threads {
            for data in ["", " several"] {
                writeln!(
                    expected,
                    "{event} {who}{data} waiting true {thrown} open {open} \
                     interrupted {interrupted} partly true"
                )
                .expect("a string takes it");
            }
        }
    }
    assert_native_output_all_modes_with("ChannelWrite", &[("WRITE_WHOLE", "1")], &expected);
}

#[test]
fn tcp_channel_half_close_fin_and_reset_match_the_jvm() {
    assert_fixture_parity_all_modes("ChannelEnds", &[]);
}

#[test]
fn errors_of_a_channels_socket_and_its_streams_match_the_jvm() {
    assert_fixture_parity_all_modes("ChannelSocketErrors", &[]);
}

#[test]
fn tcp_channel_vector_ranges_and_positions_match_the_jvm() {
    assert_fixture_parity_all_modes("ChannelVectors", &[]);
}

#[test]
fn tcp_channel_waits_and_later_calls_match_the_jvm() {
    assert_fixture_parity_all_modes("ChannelWaits", &[]);
}

#[test]
fn closed_socket_views_and_plain_sockets_match_the_jvm() {
    assert_fixture_parity_all_modes("ClosedSockets", &[]);
}

#[test]
fn tcp_channel_interrupts_and_concurrent_close_match_the_jvm() {
    assert_fixture_parity_all_modes("ChannelInterrupt", &[]);
}

#[test]
fn tcp_channel_provider_property_cannot_be_ignored() {
    let work = TempDir::new().expect("classes");
    compile_java_stages(
        &[vec![fixtures_dir().join("findings/ChannelProvider.java")]],
        work.path(),
    );
    super::common::assert_class_dir_parity_in_with(
        work.path(),
        "ChannelProvider",
        &[Invocation {
            env: &[("CHANNEL_PROPERTY", "set")],
            ..Default::default()
        }],
        Default::default(),
        None,
        IrText::Drop,
        |_, label, actual, jvm| {
            let mut actual = actual.clone();
            if label.contains("JIT") {
                let text = String::from_utf8(actual.stderr).expect("UTF-8 diagnostics");
                let mut lines = text.lines();
                assert!(
                    lines.next().is_some_and(|line| line
                        .starts_with("warning[CustomSelectorProvider]: ChannelProvider.main,")),
                    "{text}"
                );
                assert_eq!(
                    lines.next(),
                    Some("  More: brolgac --explain CustomSelectorProvider")
                );
                assert_eq!(lines.next(), None);
                actual.stderr = Vec::new();
            }
            assert_same_output(label, &actual, jvm);
        },
    );
}

#[test]
fn tcp_channel_modes_and_pending_states_match_the_jvm() {
    assert_fixture_parity_all_modes("ChannelModes", &[]);
}

#[test]
fn tcp_channel_mode_changes_and_waiters_match_the_jvm() {
    assert_fixture_parity_all_modes("ChannelModeThreads", &[]);
}

#[test]
fn tcp_channel_polling_proxy_matches_the_jvm() {
    assert_fixture_parity_all_modes("ChannelPollingProxy", &[]);
}

#[test]
fn selector_keys_live_until_deregistration() {
    let work = TempDir::new().expect("classes");
    compile_java_stages(
        &[vec![fixtures_dir().join("SelectorKeys.java")]],
        work.path(),
    );
    super::common::assert_class_dir_parity_in_with(
        work.path(),
        "SelectorKeys",
        &[Invocation::default()],
        Default::default(),
        None,
        IrText::Drop,
        |_, label, actual, jvm| {
            assert!(jvm.status.success(), "{jvm:?}");
            let mut expected = jvm.clone();
            let text = String::from_utf8(jvm.stdout.clone()).expect("fixture output");
            assert_eq!(text.matches("before purge true\n").count(), 1);
            expected.stdout = text
                .replace("before purge true\n", "IllegalBlockingModeException\n")
                .into_bytes();
            assert_same_output(label, actual, &expected);
        },
    );
}

#[test]
fn selector_actions_hold_both_monitors_and_can_change_registrations() {
    assert_fixture_parity_all_modes("SelectorActions", &[]);
}

#[test]
fn exceptions_of_selectors_and_keys_have_the_messages_of_the_jvm() {
    assert_fixture_parity_all_modes("ChannelMessages", &[]);
}

#[test]
fn selector_registration_checks_and_locks_match_the_jvm() {
    let work = TempDir::new().expect("classes");
    compile_java_stages(
        &[vec![fixtures_dir().join("SelectorRegister.java")]],
        work.path(),
    );
    super::common::assert_class_dir_parity_in_with(
        work.path(),
        "SelectorRegister",
        &[Invocation::default()],
        Default::default(),
        None,
        IrText::Drop,
        |_, label, actual, jvm| {
            assert!(jvm.status.success(), "{jvm:?}");
            // The listed differences, each as OpenJDK prints it and as it is here.
            let mut text = String::from_utf8(jvm.stdout.clone()).expect("fixture output");
            for (theirs, ours) in [
                (
                    "closeChannel: key true a [validOps] [register 1 a mode - true] true key true a true false\n",
                    "closeChannel: key false a [validOps] [register 1 a mode - true] true key false a true false\n",
                ),
                (
                    "foreign key closed while added: blocked true closed 1\n",
                    "foreign key closed while added: blocked true closed 2\n",
                ),
            ] {
                assert_eq!(text.matches(theirs).count(), 1, "{theirs}");
                text = text.replace(theirs, ours);
            }
            let mut expected = jvm.clone();
            expected.stdout = text.into_bytes();
            assert_same_output(label, actual, &expected);
        },
    );
}

#[test]
fn selector_default_actions_make_the_calls_the_documentation_asks_for() {
    let work = TempDir::new().expect("classes");
    compile_java_stages(
        &[vec![fixtures_dir().join("SelectorDefaults.java")]],
        work.path(),
    );
    super::common::assert_class_dir_parity_in_with(
        work.path(),
        "SelectorDefaults",
        &[Invocation::default()],
        Default::default(),
        None,
        IrText::Drop,
        |_, label, actual, jvm| {
            assert!(jvm.status.success(), "{jvm:?}");
            // The listed differences, each as OpenJDK prints it and as it is here.
            let mut text = String::from_utf8(jvm.stdout.clone()).expect("fixture output");
            for (theirs, ours, lines) in [
                ("two keys, answer 0: 0 0\n", "two keys, answer 0: 2 2\n", 1),
                ("no key, answer 7: 7 7\n", "no key, answer 7: 0 0\n", 1),
                (
                    "afterwards: [] clears 2\n",
                    "afterwards: [A, B] clears 1\n",
                    2,
                ),
                (
                    "a null key: NullPointerException []\n",
                    "a null key: returns 2 [A, null]\n",
                    2,
                ),
            ] {
                assert_eq!(text.matches(theirs).count(), lines, "{theirs}");
                text = text.replace(theirs, ours);
            }
            let mut expected = jvm.clone();
            expected.stdout = text.into_bytes();
            assert_same_output(label, actual, &expected);
        },
    );
}

#[test]
fn selector_deregisters_keys_cancelled_by_an_action() {
    let work = TempDir::new().expect("classes");
    compile_java_stages(
        &[vec![fixtures_dir().join("SelectorCancel.java")]],
        work.path(),
    );
    super::common::assert_class_dir_parity_in_with(
        work.path(),
        "SelectorCancel",
        &[Invocation::default()],
        Default::default(),
        None,
        IrText::Drop,
        |_, label, actual, jvm| {
            assert!(jvm.status.success(), "{jvm:?}");
            let mut expected = jvm.clone();
            // Selector, actions, step 3 processes cancellations from step 2.
            let text = String::from_utf8(jvm.stdout.clone())
                .expect("fixture output")
                .replace(
                    "after false\nregistered true true true\n",
                    "after false\nregistered false false false\n",
                );
            assert_eq!(
                text.matches("after false\nregistered false false false\n")
                    .count(),
                2
            );
            expected.stdout = text.into_bytes();
            assert_same_output(label, actual, &expected);
        },
    );
}

#[test]
fn selector_wakes_for_close_interrupt_and_explicit_wakeup() {
    let work = TempDir::new().expect("classes");
    compile_java_stages(
        &[vec![fixtures_dir().join("SelectorWake.java")]],
        work.path(),
    );
    super::common::assert_class_dir_parity_in_with(
        work.path(),
        "SelectorWake",
        &[Invocation::default()],
        Default::default(),
        None,
        IrText::Drop,
        |_, label, actual, jvm| {
            assert!(jvm.status.success(), "{jvm:?}");
            let mut expected = jvm.clone();
            // Selector, Concurrency: the in-flight wait uses the original OP_ACCEPT.
            let text = String::from_utf8(jvm.stdout.clone())
                .expect("fixture output")
                .replace(
                    "interest 0 false\nset 0 0\n",
                    "interest 1 false\nset 16 1\n",
                )
                .replace(
                    "interest 0 false\naction 0 0\n",
                    "interest 1 false\naction 16 0\n",
                );
            assert!(text.contains("interest 1 false\nset 16 1\n"));
            assert!(text.contains("interest 1 false\naction 16 0\n"));
            expected.stdout = text.into_bytes();
            assert_same_output(label, actual, &expected);
        },
    );
}

#[test]
fn selector_without_channels_waits_for_a_producer() {
    assert_fixture_parity_all_modes("SelectorIdle", &[]);
    let work = TempDir::new().expect("classes");
    compile_java_stages(
        &[vec![fixtures_dir().join("SelectorIdle.java")]],
        work.path(),
    );
    check_natively_in_all_modes_within(
        work.path(),
        "SelectorIdle",
        &[("STALL", "1")],
        None,
        |label, run| {
            assert_eq!(run.status.code(), Some(1), "{label}: {run:?}");
            assert!(
                String::from_utf8_lossy(&run.stderr).contains("Deadlock: no runnable threads"),
                "{label}: {run:?}"
            );
        },
    );
}

#[test]
fn selector_connect_accept_fin_and_reset_preserve_pending_errors() {
    assert_fixture_parity_all_modes("SelectorConnect", &[]);
}

#[test]
fn selector_batches_reach_every_observer_alongside_blocking_calls() {
    assert_fixture_parity_all_modes("SelectorSharing", &[]);
}

#[test]
fn selector_key_keeps_its_owners_alive_until_the_graph_is_abandoned() {
    assert_fixture_parity_all_modes("SelectorLifetime", &[]);
}

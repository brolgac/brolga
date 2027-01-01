//! TLS clients use test certificates and loopback servers, with no public network.

use std::{
    collections::BTreeMap,
    io::{BufRead, BufReader, Write},
    os::unix::process::ExitStatusExt,
    process::{Child, Command, Stdio},
};

use tempfile::TempDir;

use brolgac::OptConfig;

use super::super::common::{
    Invocation, IrText, assert_class_dir_parity_with_library, assert_class_dir_success_in,
    assert_fixture_parity_all_modes, collect_files_with_ext, compile_java_stages,
    compile_program_to_executable_with_opts, fixtures_dir, javac_with_stdlib, runtime_staticlib,
    stdlib_classes, workspace_root,
};
use crate::platform::on_linux;

// The system openssl on macOS is LibreSSL. It lacks req -noenc and does not
// exercise the same configuration as the client in the s_client floor check.
// Use the client's Homebrew major for both the Python peers and s_client.
fn tls_tool(program: &str) -> Command {
    let mut command = Command::new(program);
    if cfg!(target_os = "macos") {
        let four = std::path::Path::new("/opt/homebrew/opt/openssl@4");
        let formula = match four.symlink_metadata() {
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => {
                std::path::Path::new("/opt/homebrew/opt/openssl@3")
            }
            _ => four,
        };
        let bin = formula.join("bin");
        let openssl = bin.join("openssl");
        let version = Command::new(&openssl)
            .arg("version")
            .output()
            .unwrap_or_else(|e| {
                panic!(
                    "{}: {e}. System LibreSSL lacks req -noenc. Run brew install openssl@4",
                    openssl.display()
                )
            });
        let found = String::from_utf8_lossy(&version.stdout);
        assert!(
            version.status.success() && found.starts_with("OpenSSL "),
            "TLS tests need Homebrew OpenSSL. {} reported {found}",
            openssl.display()
        );
        let mut path = bin.into_os_string();
        path.push(":");
        path.push(std::env::var_os("PATH").unwrap_or_default());
        command.env("PATH", path);
    }
    command
}

struct Servers(Child);

impl Drop for Servers {
    fn drop(&mut self) {
        let _ = self.0.kill();
        let _ = self.0.wait();
    }
}

/// Starts one of the loopback peer scripts, which makes its certificates in `certs` and prints
/// the ports it listens on.
fn peers(script: &str, certs: &std::path::Path) -> (Servers, BTreeMap<String, u16>) {
    let mut server = Servers(
        tls_tool("python3")
            .arg(workspace_root().join("tests/tls").join(script))
            .arg(certs)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::inherit())
            .spawn()
            .expect("python3 starts"),
    );
    let mut line = String::new();
    BufReader::new(server.0.stdout.take().expect("the output is piped"))
        .read_line(&mut line)
        .expect("the script prints its ports");
    let ports = serde_json::from_str(&line).expect("the ports are JSON");
    (server, ports)
}

fn trusting(certs: &std::path::Path, store: &str) -> [String; 2] {
    [
        format!("-Djavax.net.ssl.trustStore={}", certs.join(store).display()),
        "-Djavax.net.ssl.trustStorePassword=changeit".to_owned(),
    ]
}

/// Runs a fixture against the peers of `script`, with each port as `TLS_<NAME>_PORT`.
fn against_peers(fixture: &str, script: &str) -> TempDir {
    against_peers_with(fixture, script, &[], &[])
}

/// [`against_peers`] with more in the environment and arguments for the program.
fn against_peers_with(
    fixture: &str,
    script: &str,
    more: &[(&str, &str)],
    args: &[&str],
) -> TempDir {
    let dir = TempDir::new().expect("a temporary folder");
    let certs = dir.path().join("certs");
    let (_server, ports) = peers(script, &certs);
    let classes = dir.path().join("classes");
    // The `https` programs share one source file, and `TlsXRules` is in that of `TlsX`.
    let source = if fixture.starts_with("Https") {
        "Https.java".to_owned()
    } else {
        format!("{}.java", fixture.trim_end_matches("Rules"))
    };
    compile_java_stages(&[vec![fixtures_dir().join(source)]], &classes);
    // TlsCommonName and TlsLateChoices use the HTTP clients too.
    let pooled =
        fixture.starts_with("Https") || fixture == "TlsCommonName" || fixture == "TlsLateChoices";
    let suppression = tls_lsan_options(if pooled {
        "lsan-pooled.supp"
    } else {
        "lsan.supp"
    });
    let roots = certs.join("root.pem");
    let ports: Vec<_> = ports
        .iter()
        .map(|(name, port)| {
            (
                format!("TLS_{}_PORT", name.to_uppercase()),
                port.to_string(),
            )
        })
        .collect();
    let mut env = vec![
        ("LSAN_OPTIONS", suppression.as_str()),
        (
            "SSL_CERT_FILE",
            roots.to_str().expect("a UTF-8 temporary path"),
        ),
    ];
    env.extend(
        ports
            .iter()
            .map(|(name, port)| (name.as_str(), port.as_str())),
    );
    env.extend_from_slice(more);
    let jvm_options = trusting(&certs, "trust.p12");
    let jvm_options: Vec<_> = jvm_options.iter().map(String::as_str).collect();
    assert_class_dir_success_in(
        &classes,
        fixture,
        &[Invocation {
            env: &env,
            jvm_options: &jvm_options,
            args,
            ..Default::default()
        }],
        Default::default(),
        None,
        IrText::Drop,
    );
    dir
}

#[test]
fn tls_checks_the_identity_the_program_asked_for_however_its_address_was_made() {
    against_peers("TlsIdentities", "identity-server.py");
    against_peers("TlsIdentitiesRules", "identity-server.py");
}

#[test]
fn tls_failures_end_a_connection_and_a_callers_mistake_does_not() {
    for fixture in ["TlsFailures", "TlsFailuresRules"] {
        let dir = against_peers(fixture, "failure-server.py");
        assert!(
            !dir.path().join("certs/leaked").exists(),
            "{fixture}: a refused peer got application data"
        );
    }
}

#[test]
fn https_requests_do_not_leave_before_the_server_is_accepted() {
    against_peers("HttpsRefusals", "https-server.py");
}

#[test]
fn https_requests_and_answers_are_as_on_the_jvm() {
    against_peers("HttpsRequests", "https-server.py");
}

#[test]
fn https_takes_only_whole_answers_over_connections_it_checked() {
    against_peers("HttpsRules", "https-server.py");
}

#[test]
fn https_callbacks_into_their_own_connection_send_nothing_unchecked() {
    against_peers("HttpsCallbacks", "https-server.py");
}

#[test]
fn https_connections_and_logins_are_for_the_address_they_were_made_for() {
    against_peers("HttpsKept", "https-server.py");
}

/// `https` addresses and TLS sockets behind a SOCKS proxy, which carries nothing readable and
/// changes nothing in what is refused.
#[test]
fn tls_goes_through_a_socks_proxy_as_on_openjdk() {
    against_peers("HttpsSocks", "https-server.py");
}

#[test]
fn no_trace_request_carries_a_credential() {
    against_peers("HttpsTrace", "https-server.py");
}

#[test]
fn a_trace_request_counts_toward_the_retry_limit() {
    against_peers("HttpsTraceCounted", "https-server.py");
}

#[test]
fn a_setting_with_a_control_character_is_not_sent() {
    for setting in ["http.agent", "java.version"] {
        against_peers_with("HttpsSettings", "https-server.py", &[], &[setting]);
    }
}

#[test]
fn an_upload_does_not_start_after_a_disconnect_during_its_head() {
    against_peers("HttpsUploadEnded", "https-server.py");
}

#[test]
fn https_tunnels_and_plain_proxies_have_a_setting_each_for_basic_logins() {
    against_peers("HttpsDisabled", "https-server.py");
}

#[test]
fn https_verifiers_and_factories_of_the_program_are_asked_as_on_the_jvm() {
    against_peers("HttpsVerifiers", "https-server.py");
}

#[test]
fn https_time_limits_and_endings_hold_in_every_phase() {
    against_peers("HttpsPhases", "https-server.py");
}

/// A failed, timed-out, cancelled or disconnected exchange ends although the socket never has
/// room for its goodbye.
#[test]
fn https_exchanges_end_where_the_socket_has_no_room_for_a_goodbye() {
    let Some(told) = https_preloaded("HttpsPhases", "alerts-full.c", &[]) else {
        return;
    };
    // The last part's three connections were each ended by `disconnect`.
    assert_eq!(told.matches("disconnect: failed").count(), 3, "{told}");
}

/// Until its connection is closed, a write of either HTTP client waits for all of it to be taken.
#[test]
fn https_requests_stay_whole_where_each_send_takes_few_bytes() {
    let Some(told) = https_preloaded("HttpsRequests", "socketio.c", &[("TLS_SHORT", "1000")])
    else {
        return;
    };
    assert!(told.contains("fixed upload: 100004"), "{told}");
}

/// What a compiled `https` program prints against its peers with a C library preloaded.
fn https_preloaded(entry: &str, library: &str, more: &[(&str, &str)]) -> Option<String> {
    if !on_linux("needs a macOS port: the preloaded library is for Linux") {
        return None;
    }
    let dir = TempDir::new().expect("a temporary folder");
    let preload = dir.path().join("preload.so");
    let built = Command::new("cc")
        .args(["-shared", "-fPIC", "-O2", "-Wall", "-Wextra", "-Werror"])
        .arg(workspace_root().join("tests/tls").join(library))
        .args(["-ldl", "-lpthread", "-o"])
        .arg(&preload)
        .output()
        .expect("cc starts");
    assert!(
        built.status.success(),
        "{}",
        String::from_utf8_lossy(&built.stderr)
    );
    let (_classes, binaries) = javac_with_stdlib(&[fixtures_dir().join("Https.java")]);
    let exe = dir.path().join("program");
    compile_program_to_executable_with_opts(
        &binaries,
        entry,
        runtime_staticlib(),
        &exe,
        Default::default(),
    )
    .expect("the fixture compiles");
    let certs = dir.path().join("certs");
    let (_server, ports) = peers("https-server.py", &certs);
    let mut command = Command::new("timeout");
    command
        .arg("300")
        .arg(&exe)
        .env("SSL_CERT_FILE", certs.join("root.pem"))
        .env("LSAN_OPTIONS", tls_lsan_options("lsan-pooled.supp"))
        .env("LD_PRELOAD", &preload)
        .envs(more.iter().copied());
    for (name, port) in &ports {
        command.env(
            format!("TLS_{}_PORT", name.to_uppercase()),
            port.to_string(),
        );
    }
    if super::super::common::under_asan() {
        let mut options = std::env::var("ASAN_OPTIONS").unwrap_or_default();
        options.push_str(":verify_asan_link_order=0");
        command.env("ASAN_OPTIONS", options);
    }
    let output = command.output().expect("the fixture starts");
    let told = String::from_utf8_lossy(&output.stdout).into_owned();
    assert!(
        output.status.success(),
        "{:?}\n{told}{}",
        output.status,
        String::from_utf8_lossy(&output.stderr)
    );
    Some(told)
}

#[test]
fn https_protocols_of_the_program_stay_inside_what_openssl_cnf_leaves() {
    let dir = TempDir::new().expect("a temporary folder");
    for (bound, left_out) in [
        ("MinProtocol = TLSv1.3", "TLSv1.2"),
        ("MaxProtocol = TLSv1.2", "TLSv1.3"),
    ] {
        let conf = dir.path().join(format!("{left_out}.cnf"));
        std::fs::write(
            &conf,
            format!(
                "openssl_conf = init\n[init]\nssl_conf = ssl\n[ssl]\n\
                 system_default = defaults\n[defaults]\n{bound}\n"
            ),
        )
        .expect("the folder was just made");
        let conf = conf.to_str().expect("a UTF-8 temporary path");
        against_peers_with(
            "HttpsFloor",
            "https-server.py",
            &[("OPENSSL_CONF", conf)],
            &[left_out],
        );
    }
}

#[test]
fn https_fails_and_http_works_where_the_tls_library_cannot_be_loaded() {
    if !on_linux("needs a macOS port: the libraries have Linux names") {
        return;
    }
    let dir = TempDir::new().expect("a temporary folder");
    std::fs::write(dir.path().join("libssl.so.4"), b"invalid library")
        .expect("the folder was just made");
    let classes = dir.path().join("classes");
    compile_java_stages(
        &[vec![fixtures_dir().join("HttpsNoLibrary.java")]],
        &classes,
    );
    let folder = dir.path().to_str().expect("a UTF-8 temporary path");
    assert_class_dir_success_in(
        &classes,
        "HttpsNoLibrary",
        &[Invocation {
            env: &[("LD_LIBRARY_PATH", folder)],
            args: &["libssl.so.4"],
            ..Default::default()
        }],
        Default::default(),
        None,
        IrText::Drop,
    );
}

#[test]
fn tls_only_binds_before_connect_when_given_a_local_endpoint() {
    if on_linux("needs a macOS port: connect is observed with LD_PRELOAD") {
        let suppression = tls_lsan_options("lsan.supp");
        super::assert_preload_parity(
            "TlsLocalPort",
            include_str!("../../../../../tests/tls/socketio.c"),
            &[&[]],
            &[("TLS_LOCAL_PORT", "1"), ("LSAN_OPTIONS", &suppression)],
            |_| {},
        );
    }
}

#[test]
fn tls_sockets_answer_every_method_in_every_state_as_their_transport_does() {
    against_peers("TlsSurface", "failure-server.py");
    against_peers("TlsSurfaceRules", "failure-server.py");
}

#[test]
fn the_https_server_refuses_the_jdks_own_tls_client() {
    if on_linux("needs a macOS port: TLS has not run there") {
        let suppression = tls_lsan_options("lsan.supp");
        assert_fixture_parity_all_modes("HttpsServerClients", &[("LSAN_OPTIONS", &suppression)]);
    }
}

#[test]
fn tls_sockets_report_no_application_protocol_as_the_jvm_does() {
    against_peers("TlsApplicationProtocol", "failure-server.py");
}

#[test]
fn tls_sockets_take_their_mode_and_protocols_as_on_the_jvm() {
    against_peers("TlsModes", "failure-server.py");
}

#[test]
fn tls_choices_made_once_a_socket_is_in_use_are_as_on_the_jvm() {
    against_peers("TlsLateChoices", "failure-server.py");
    against_peers_with("TlsLateChoices", "failure-server.py", &[], &["first"]);
    against_peers_with("TlsLateChoicesRules", "failure-server.py", &[], &["preset"]);
}

#[test]
fn a_tls_server_under_a_configuration_with_anonymous_suites_answers_none() {
    let configuration = TempDir::new().expect("a temporary folder");
    let path = configuration.path().join("openssl.cnf");
    std::fs::write(
        &path,
        "openssl_conf = init\n[init]\nssl_conf = ssl\n[ssl]\nsystem_default = system\n\
         [system]\nCipherString = ALL:@SECLEVEL=0\n",
    )
    .expect("the configuration is written");
    let path = path.to_str().expect("a UTF-8 temporary path");
    let dir = against_peers_with(
        "TlsLateChoicesRules",
        "failure-server.py",
        &[("OPENSSL_CONF", path)],
        &[],
    );
    let verdicts =
        std::fs::read_to_string(dir.path().join("certs/anonymous")).expect("the peer was asked");
    assert!(
        !verdicts.is_empty() && verdicts.lines().all(|verdict| verdict == "refused"),
        "{verdicts}"
    );
}

#[test]
fn tls_protocols_of_a_socket_stay_inside_what_openssl_cnf_leaves() {
    let dir = TempDir::new().expect("a temporary folder");
    for (bound, left_out) in [
        ("MinProtocol = TLSv1.3", "TLSv1.2"),
        ("MaxProtocol = TLSv1.2", "TLSv1.3"),
    ] {
        let conf = dir.path().join(format!("{left_out}.cnf"));
        std::fs::write(
            &conf,
            format!(
                "openssl_conf = init\n[init]\nssl_conf = ssl\n[ssl]\n\
                 system_default = defaults\n[defaults]\n{bound}\n"
            ),
        )
        .expect("the folder was just made");
        let conf = conf.to_str().expect("a UTF-8 temporary path");
        against_peers_with(
            "TlsModesRules",
            "failure-server.py",
            &[("OPENSSL_CONF", conf)],
            &[left_out],
        );
    }
}

#[test]
fn tls_streams_answer_as_the_jvm_does_in_every_state_of_their_socket() {
    against_peers("TlsStreams", "failure-server.py");
}

/// The peer's bytes cut at each position, on the JVM and compiled; then, compiled only, the
/// stream ended at each position, and a kernel that moves a few bytes at a time and signals during
/// each call. `TLS_BYTES=all` takes every position.
#[test]
fn tls_keeps_its_data_whole_however_its_bytes_and_signals_arrive() {
    let dir = against_peers("TlsBytes", "failure-server.py");
    against_peers("TlsBytesRules", "failure-server.py");
    if !on_linux("needs a macOS port: socketio.c uses LD_PRELOAD") {
        return;
    }
    let library = dir.path().join("socketio.so");
    let built = Command::new("cc")
        .args(["-shared", "-fPIC", "-O2", "-Wall", "-Wextra", "-Werror"])
        .arg(workspace_root().join("tests/tls/socketio.c"))
        .args(["-ldl", "-lpthread", "-o"])
        .arg(&library)
        .output()
        .expect("cc starts");
    assert!(
        built.status.success(),
        "{}",
        String::from_utf8_lossy(&built.stderr)
    );
    let (_classes, binaries) = javac_with_stdlib(&[fixtures_dir().join("TlsBytes.java")]);
    let exe = dir.path().join("bytes");
    compile_program_to_executable_with_opts(
        &binaries,
        "TlsBytes",
        runtime_staticlib(),
        &exe,
        Default::default(),
    )
    .expect("the fixture compiles");
    let certs = dir.path().join("peers");
    let (_server, ports) = peers("failure-server.py", &certs);
    let run = |variables: &[(&str, &str)]| {
        let mut command = Command::new(&exe);
        command
            .env("TLS_ECHO_ONLY", "1")
            .env("TLS_ECHO_PORT", ports["echo"].to_string())
            .env("SSL_CERT_FILE", certs.join("root.pem"))
            .env("LSAN_OPTIONS", tls_lsan_options("lsan.supp"))
            .env("LD_PRELOAD", &library)
            .envs(variables.iter().copied());
        if super::super::common::under_asan() {
            let mut options = std::env::var("ASAN_OPTIONS").unwrap_or_default();
            options.push_str(":verify_asan_link_order=0");
            // A stopped run ends with its connection open, which the leak checker would report:
            // only Java objects hold that memory, and it does not look there.
            if variables.iter().any(|(name, _)| *name == "TLS_STOP_AT") {
                options.push_str(":detect_leaks=0");
            }
            command.env("ASAN_OPTIONS", options);
        }
        let output = command.output().expect("the fixture starts");
        (
            output.status,
            String::from_utf8_lossy(&output.stdout).into_owned(),
            String::from_utf8_lossy(&output.stderr).into_owned(),
        )
    };
    for variables in [
        &[("TLS_SHORT", "1")][..],
        &[("TLS_SHORT", "7")],
        &[("TLS_SIGNALS", "1")],
        &[("TLS_SIGNALS", "1"), ("TLS_SHORT", "5")],
    ] {
        let (status, out, err) = run(variables);
        assert!(
            status.success() && out == "echoed 119997 bytes\n",
            "{variables:?}: {status}\n{out}{err}"
        );
        if variables[0].0 == "TLS_SIGNALS" {
            // A call that no signal reached was not tested.
            for call in ["connect", "receive", "send", "wait", "close"] {
                let none = format!("signalled {call} 0\n");
                assert!(
                    err.contains(&format!("signalled {call} ")) && !err.contains(&none),
                    "{variables:?}: {err}"
                );
            }
        }
    }
    for call in ["connect", "handshake", "write", "read", "close"] {
        let (status, out, err) = run(&[("TLS_STOP_AT", call)]);
        let stopped = status.signal() == Some(libc::SIGTERM) || status.code() == Some(143);
        assert!(stopped && out == "hook\n", "{call}: {status}\n{out}{err}");
    }
}

#[test]
fn tls_signals_during_a_handshake_and_a_read_run_the_hooks() {
    let output = tls_tool("python3")
        .arg(workspace_root().join("tests/tls/signals.py"))
        .arg(env!("CARGO_BIN_EXE_brolgac"))
        .arg(super::super::common::runtime_staticlib())
        .output()
        .unwrap();
    assert!(
        output.status.success(),
        "{}{}",
        String::from_utf8_lossy(&output.stdout),
        String::from_utf8_lossy(&output.stderr)
    );
}

#[test]
fn tls_never_matches_a_certificate_by_its_common_name() {
    let dir = TempDir::new().expect("a temporary folder");
    let resolver = dir.path().join("resolver.so");
    let built = Command::new("cc")
        .args(["-shared", "-fPIC", "-Wall", "-Wextra", "-Werror"])
        .arg(workspace_root().join("tests/tls/resolver.c"))
        .args(["-ldl", "-o"])
        .arg(&resolver)
        .output()
        .expect("cc starts");
    assert!(
        built.status.success(),
        "{}",
        String::from_utf8_lossy(&built.stderr)
    );
    let preload = resolver.to_str().expect("a UTF-8 temporary path");
    let mut more = Vec::new();
    let asan;
    if super::super::common::under_asan() {
        asan = format!(
            "{}:verify_asan_link_order=0",
            std::env::var("ASAN_OPTIONS").unwrap_or_default()
        );
        more.push(("ASAN_OPTIONS", asan.as_str()));
    }
    more.push(("LD_PRELOAD", preload));
    more.push(("DYLD_INSERT_LIBRARIES", preload));
    let dir = against_peers_with("TlsCommonName", "common-name-server.py", &more, &[]);
    assert!(
        !dir.path().join("certs/leaked").exists(),
        "a refused peer got a request"
    );
}

#[test]
fn tls_checks_chains_names_protocols_and_record_ends() {
    let dir = TempDir::new().unwrap();
    let resolver = dir.path().join("resolver.so");
    let built = Command::new("cc")
        .args(["-shared", "-fPIC", "-Wall", "-Wextra", "-Werror"])
        .arg(workspace_root().join("tests/tls/resolver.c"))
        .args(["-ldl", "-o"])
        .arg(&resolver)
        .output()
        .unwrap();
    assert!(
        built.status.success(),
        "{}",
        String::from_utf8_lossy(&built.stderr)
    );
    let certs = dir.path().join("certs");
    let (_server, ports) = peers("servers.py", &certs);
    let cases = ports
        .iter()
        .map(|(name, port)| format!("{name}:{port}"))
        .collect::<Vec<_>>()
        .join(",");
    let classes = dir.path().join("classes");
    compile_java_stages(
        &[vec![
            fixtures_dir().join("TlsClient.java"),
            workspace_root().join("tests/tls/TlsOracleFactory.java"),
        ]],
        &classes,
    );
    let root = certs.join("root.pem");
    let jvm_options = [
        format!(
            "-Djava.security.properties={}",
            certs.join("oracle.security").display()
        ),
        format!(
            "-Djavax.net.ssl.trustStore={}",
            certs.join("trust.p12").display()
        ),
        "-Djavax.net.ssl.trustStorePassword=changeit".to_owned(),
    ];
    let jvm_options: Vec<_> = jvm_options.iter().map(String::as_str).collect();
    let suppression = tls_lsan_options("lsan.supp");
    let mut environment = vec![
        ("LSAN_OPTIONS", suppression.as_str()),
        ("TLS_CASES", cases.as_str()),
        ("SSL_CERT_FILE", root.to_str().unwrap()),
        ("LD_PRELOAD", resolver.to_str().unwrap()),
        ("DYLD_INSERT_LIBRARIES", resolver.to_str().unwrap()),
    ];
    let asan;
    if super::super::common::under_asan() {
        asan = format!(
            "{}:verify_asan_link_order=0",
            std::env::var("ASAN_OPTIONS").unwrap_or_default()
        );
        environment.push(("ASAN_OPTIONS", &asan));
    }
    for entry in ["TlsClient", "TlsClientRules"] {
        assert_class_dir_success_in(
            &classes,
            entry,
            &[Invocation {
                env: &environment,
                jvm_options: &jvm_options,
                ..Default::default()
            }],
            Default::default(),
            None,
            IrText::Drop,
        );
    }
    // No roots at all: nothing is trusted, on the JVM with an empty trust store.
    let empty = certs.join("empty.p12");
    for step in [["-importcert", "-noprompt"], ["-delete", "-noprompt"]] {
        let mut keytool = Command::new("keytool");
        keytool.arg(step[0]);
        if step[0] == "-importcert" {
            keytool.arg(step[1]).arg("-file").arg(&root);
        }
        let output = keytool
            .args([
                "-alias",
                "gone",
                "-storepass",
                "changeit",
                "-storetype",
                "PKCS12",
            ])
            .arg("-keystore")
            .arg(&empty)
            .output()
            .unwrap();
        assert!(
            output.status.success(),
            "{}",
            String::from_utf8_lossy(&output.stdout)
        );
    }
    let no_roots = format!("no-roots:{}", ports["good"]);
    let missing = dir.path().join("missing");
    let jvm_options = trusting(&certs, "empty.p12");
    let jvm_options: Vec<_> = std::iter::once(format!(
        "-Djava.security.properties={}",
        certs.join("oracle.security").display()
    ))
    .chain(jvm_options)
    .collect();
    let jvm_options: Vec<_> = jvm_options.iter().map(String::as_str).collect();
    environment.retain(|(name, _)| !["TLS_CASES", "SSL_CERT_FILE"].contains(name));
    environment.extend([
        ("TLS_CASES", no_roots.as_str()),
        ("SSL_CERT_FILE", missing.to_str().unwrap()),
        ("SSL_CERT_DIR", missing.to_str().unwrap()),
    ]);
    assert_class_dir_success_in(
        &classes,
        "TlsClient",
        &[Invocation {
            env: &environment,
            jvm_options: &jvm_options,
            ..Default::default()
        }],
        Default::default(),
        None,
        IrText::Drop,
    );
    for name in [
        "address-international",
        "string-international",
        "unconnected-international",
        "layered-international",
        "empty-name",
    ] {
        let received =
            std::fs::read_to_string(certs.join(format!("{name}.input"))).unwrap_or_default();
        assert!(received.is_empty(), "{name}: handshake bytes went out");
    }
    // One presentation for each compiled run, and one for the JVM where the case is compared. A
    // non-default build leaves out the JIT run.
    let runs = if super::super::common::jit_repeats_plain_run() {
        3
    } else {
        4
    };
    for name in [
        "wrong-name",
        "wrong-connect",
        "wrong-layered",
        "wrong-bind-name",
        "wrong-bind-address",
        "client-auth-only",
        "expired",
        "future",
        "weak-key",
        "self-signed",
        "unknown-root",
        "missing-intermediate",
        "ip-no-ip-san",
        "named-address-dns-only",
        "wildcard-deep",
        "wildcard-partial",
        "wildcard-top",
        "wildcard-address",
        "nul-name",
        "nonascii-name",
    ] {
        // TlsClientRules has compiled runs only, of its own cases and of two compared ones.
        let compiled = runs - 1;
        let runs = match name {
            "named-address-dns-only" | "wildcard-partial" | "wildcard-top" => compiled,
            "expired" | "wrong-name" => runs + compiled,
            _ => runs,
        };
        let evidence = certs.join(format!("{name}.evidence"));
        let deadline = std::time::Instant::now() + std::time::Duration::from_secs(2);
        loop {
            let count = std::fs::read_to_string(&evidence)
                .unwrap_or_default()
                .lines()
                .count();
            if count >= runs {
                break;
            }
            assert!(
                std::time::Instant::now() < deadline,
                "{name}: server presented its configured leaf only {count} of {runs} times; refusal is not evidence"
            );
            std::thread::sleep(std::time::Duration::from_millis(10));
        }
    }
}

#[test]
fn programs_without_tls_add_no_code_or_file_bytes() {
    use object::{Object, ObjectSection};
    use ristretto_classfile::{ClassAccessFlags, ClassFile, ConstantPool};
    for entry in [
        "TlsAbsent",
        "SocketLoopback",
        "SocketFactoryPlain",
        "ForeignCalls",
    ] {
        let (_classes, binaries) =
            javac_with_stdlib(&[fixtures_dir().join(format!("{entry}.java"))]);
        let without: Vec<_> = binaries
            .iter()
            .filter_map(|bytes| {
                let class = ClassFile::from_bytes(bytes).unwrap();
                let name = class.class_name().unwrap().to_rust_string();
                if !name.starts_with("javax/net/ssl/") && !name.starts_with("brolga/internal/tls/")
                {
                    return Some(bytes.clone());
                }
                if !class.access_flags.contains(ClassAccessFlags::INTERFACE) {
                    return None;
                }
                // TLS implementations put even the javax interfaces before java.util.
                // Reserve their ids with empty markers that resolve no TLS references.
                let mut pool = ConstantPool::new();
                let marker = ClassFile {
                    version: class.version,
                    access_flags: ClassAccessFlags::INTERFACE | ClassAccessFlags::ABSTRACT,
                    this_class: pool
                        .add_class(format!(
                            "brolga/internal/tls/Marker_{}",
                            name.replace('/', "_")
                        ))
                        .unwrap(),
                    super_class: pool.add_class("java/lang/Object").unwrap(),
                    constant_pool: pool,
                    ..ClassFile::default()
                };
                let mut bytes = Vec::new();
                marker.to_bytes(&mut bytes).unwrap();
                Some(bytes)
            })
            .collect();
        let dir = TempDir::new().unwrap();
        let mut sizes = Vec::new();
        for (index, classes) in [&without, &binaries].into_iter().enumerate() {
            let exe = dir.path().join(index.to_string());
            compile_program_to_executable_with_opts(
                classes,
                entry,
                runtime_staticlib(),
                &exe,
                Default::default(),
            )
            .unwrap();
            let bytes = std::fs::read(&exe).unwrap();
            let file = object::File::parse(&*bytes).unwrap();
            let text = file
                .section_by_name(".text")
                .or_else(|| file.section_by_name("__text"))
                .unwrap()
                .size();
            sizes.push((bytes.len(), text));
        }
        eprintln!(
            "{entry}: without TLS file/text {:?}; with TLS {:?}",
            sizes[0], sizes[1]
        );
        assert_eq!(sizes[0], sizes[1], "{entry} pays for unreachable TLS");
    }
}

// Exercise the actual binding against a private tree, without changing the system's
// installation or running as root. Compile the two binding classes against JDK 25.
#[test]
fn homebrew_tls_refuses_privilege_and_never_downgrades_a_broken_installation() {
    let dir = TempDir::new().unwrap();
    let classes = dir.path().join("classes");
    let tls = workspace_root().join("jstdlib/brolga/internal/tls");
    compile_java_stages(
        &[vec![
            tls.join("LibraryChoice.java"),
            tls.join("OpenSsl.java"),
            workspace_root().join("tests/tls/Homebrew.java"),
        ]],
        &classes,
    );
    let output = Command::new("java")
        .args(["--enable-native-access=ALL-UNNAMED", "-cp"])
        .arg(classes)
        .arg("brolga.internal.tls.Homebrew")
        .arg(dir.path())
        .output()
        .unwrap();
    assert!(
        output.status.success(),
        "{}",
        String::from_utf8_lossy(&output.stderr)
    );
}

#[test]
fn an_unusable_newest_tls_library_is_named_and_never_downgraded() {
    if !on_linux("needs a macOS port: the libraries have Linux names") {
        return;
    }
    let dir = TempDir::new().unwrap();
    let cc = |folder: &std::path::Path, name: &str, args: &[&str]| {
        let output = Command::new("cc")
            .args(["-shared", "-fPIC", "-Wall", "-Wextra", "-Werror"])
            .args(args)
            .arg(workspace_root().join("tests/tls/library-stub.c"))
            .arg("-o")
            .arg(folder.join(name))
            .output()
            .unwrap();
        assert!(
            output.status.success(),
            "{}",
            String::from_utf8_lossy(&output.stderr)
        );
    };
    let folder = |name: &str| {
        let folder = dir.path().join(name);
        std::fs::create_dir(&folder).unwrap();
        folder
    };
    let mut folders = Vec::new();
    // A present but invalid major 4 must not be hidden by the installed usable major 3.
    let invalid = folder("invalid");
    std::fs::write(invalid.join("libssl.so.4"), b"invalid library").unwrap();
    folders.push(invalid);
    // A newest libssl whose libcrypto is not there names what is missing and does not fall back.
    let alone = folder("alone");
    cc(&alone, "libcrypto.so.4", &["-Wl,-soname,libcrypto.so.4"]);
    let needed = alone.join("libcrypto.so.4");
    cc(
        &alone,
        "libssl.so.4",
        &["-Wl,--no-as-needed", needed.to_str().unwrap()],
    );
    std::fs::remove_file(&needed).unwrap();
    folders.push(alone);
    // A library that gives no version text at all.
    let silent = folder("no-text");
    for name in ["libssl.so.4", "libcrypto.so.4"] {
        cc(&silent, name, &["-DTEST_TEXT=0"]);
    }
    folders.push(silent);
    // A library of the right major that does not call itself OpenSSL.
    let other = folder("other");
    for name in ["libssl.so.4", "libcrypto.so.4"] {
        cc(&other, name, &["-DTEST_TEXT=\"LibreSSL 4.0\""]);
    }
    folders.push(other);
    // Wrong/old major, mismatched pair, missing functions, and a newer unsupported major.
    for (ssl_major, crypto_major) in [(2, 4), (4, 2), (4, 4), (5, 4)] {
        let pair = folder(&format!("major-{ssl_major}-{crypto_major}"));
        for (name, major) in [("libssl.so.4", ssl_major), ("libcrypto.so.4", crypto_major)] {
            cc(&pair, name, &[&format!("-DTEST_MAJOR={major}")]);
        }
        folders.push(pair);
    }
    // Nothing there, and asked while no file can be opened: the system cannot say it is absent.
    folders.push(folder("no-descriptors"));
    // A function it needs is nowhere, which the loader finds only when it binds everything at once.
    let unresolved = folder("unresolved");
    for name in ["libssl.so.4", "libcrypto.so.4"] {
        cc(&unresolved, name, &["-DTEST_UNRESOLVED"]);
    }
    folders.push(unresolved);
    let classes = dir.path().join("classes");
    compile_java_stages(&[vec![fixtures_dir().join("TlsLoader.java")]], &classes);
    // Each folder with what the exception says, and whether nothing of it may stay loaded.
    let said = [
        "Cannot load libssl.so.4",
        "Cannot load libssl.so.4",
        "Unsupported libcrypto",
        "Unsupported libcrypto",
        "Unsupported libssl",
        "Unsupported libcrypto",
        "Cannot use system libssl",
        "Unsupported libssl",
        "Cannot load libssl.so.4",
        "Cannot load libssl.so.4",
    ];
    assert_eq!(said.len(), folders.len());
    // One compile for all of them: only the folder the loader searches differs.
    let paths: Vec<_> = folders
        .iter()
        .map(|folder| folder.to_str().expect("a UTF-8 temporary path"))
        .collect();
    let environments: Vec<_> = paths
        .iter()
        .map(|folder| [("LD_LIBRARY_PATH", *folder)])
        .collect();
    let arguments: Vec<_> = said
        .iter()
        .zip(&paths)
        .map(|(said, folder)| {
            let mut args = vec![*said, *folder];
            if folder.ends_with("no-descriptors") {
                args.push("no-descriptors");
            }
            args
        })
        .collect();
    let invocations: Vec<_> = environments
        .iter()
        .zip(&arguments)
        .map(|(env, args)| Invocation {
            env,
            args,
            ..Default::default()
        })
        .collect();
    assert_class_dir_success_in(
        &classes,
        "TlsLoader",
        &invocations,
        Default::default(),
        None,
        IrText::Drop,
    );
}

/// The sample of x509-limbo (tests/tls/README.md): each case's certificates, name and time in
/// front of the compiled program, whose answers are the ones the sample records.
#[test]
fn tls_accepts_and_refuses_the_certificates_of_the_x509_limbo_sample_as_recorded() {
    let tls = workspace_root().join("tests/tls");
    let found = tls_tool("python3")
        .arg("-B")
        .arg(tls.join("limbo.py"))
        .arg("path")
        .output()
        .expect("python3 starts");
    let told = String::from_utf8_lossy(&found.stdout);
    // Written past the harness's capture, so that a run without the collection says so.
    if found.status.code() == Some(3) {
        writeln!(std::io::stderr(), "SKIP x509-limbo: {}", told.trim()).expect("write to stderr");
        return;
    }
    assert!(
        found.status.success(),
        "{told}{}",
        String::from_utf8_lossy(&found.stderr)
    );
    let dir = TempDir::new().expect("a temporary folder");
    let (_classes, binaries) = javac_with_stdlib(&[tls.join("TlsLimbo.java")]);
    let exe = dir.path().join("limbo");
    compile_program_to_executable_with_opts(
        &binaries,
        "TlsLimbo",
        runtime_staticlib(),
        &exe,
        Default::default(),
    )
    .expect("the program compiles");
    let mut command = tls_tool("python3");
    command
        .arg("-B")
        .arg(tls.join("limbo.py"))
        .arg("check")
        .arg(tls.join("limbo-sample.json"))
        .args(["--jobs", "8", "--program"])
        .arg(&exe)
        .env("LSAN_OPTIONS", tls_lsan_options("lsan.supp"));
    if super::super::common::under_asan() {
        let options = std::env::var("ASAN_OPTIONS").unwrap_or_default();
        command.env(
            "ASAN_OPTIONS",
            format!("{options}:verify_asan_link_order=0"),
        );
    }
    let output = command.output().expect("python3 starts");
    assert!(
        output.status.success(),
        "{}{}",
        String::from_utf8_lossy(&output.stdout),
        String::from_utf8_lossy(&output.stderr)
    );
}

/// What the peer sees of each handshake that ends by this side's doing, and that sending the alert
/// changes no exception and waits for no full socket.
#[test]
fn tls_peers_get_the_alert_of_every_handshake_this_side_refuses() {
    let dir = TempDir::new().expect("a temporary folder");
    let tls = workspace_root().join("tests/tls");
    let (_classes, binaries) = javac_with_stdlib(&[tls.join("TlsAlerts.java")]);
    let exe = dir.path().join("alerts");
    compile_program_to_executable_with_opts(
        &binaries,
        "TlsAlerts",
        runtime_staticlib(),
        &exe,
        Default::default(),
    )
    .expect("the program compiles");
    let mut command = tls_tool("python3");
    command
        .arg("-B")
        .arg(tls.join("alerts.py"))
        .arg("--program")
        .arg(&exe)
        .env("LSAN_OPTIONS", tls_lsan_options("lsan.supp"));
    if super::super::common::under_asan() {
        let options = std::env::var("ASAN_OPTIONS").unwrap_or_default();
        command.env(
            "ASAN_OPTIONS",
            format!("{options}:verify_asan_link_order=0"),
        );
    }
    let output = command.output().expect("python3 starts");
    assert!(
        output.status.success(),
        "{}{}",
        String::from_utf8_lossy(&output.stdout),
        String::from_utf8_lossy(&output.stderr)
    );
}

/// The list of tests/tls/mutate.py, checked without building anything.
#[test]
fn every_listed_change_to_the_tls_client_still_fits_its_source() {
    let output = Command::new("python3")
        .arg("-B")
        .arg(workspace_root().join("tests/tls/mutate.py"))
        .arg("--check")
        .output()
        .expect("python3 starts");
    assert!(
        output.status.success(),
        "{}{}",
        String::from_utf8_lossy(&output.stdout),
        String::from_utf8_lossy(&output.stderr)
    );
}

/// What the stand-in's socket in server mode is run with, each in a process of its own.
const SERVING: [&str; 4] = ["SSL_accept", "SSL_CTX_new", "SSL_new", "BIO_new_bio_pair"];

// No JVM beside it: a JVM's sockets do not call this library. The program judges each outcome
// by the rules of tests/tls/README.md.
#[test]
fn tls_sockets_keep_their_rules_against_every_answer_of_the_stand_in() {
    if !on_linux("needs a macOS port: the libraries have Linux names") {
        return;
    }
    let dir = TempDir::new().expect("a temporary folder");
    for name in ["libssl.so.4", "libcrypto.so.4"] {
        let result = Command::new("cc")
            .args(["-shared", "-fPIC", "-O2", "-Wall", "-Wextra", "-Werror"])
            .arg(workspace_root().join("tests/tls/standin.c"))
            .arg("-o")
            .arg(dir.path().join(name))
            .arg("-lpthread")
            .output()
            .expect("cc starts");
        assert!(
            result.status.success(),
            "{}",
            String::from_utf8_lossy(&result.stderr)
        );
    }
    let classes = dir.path().join("classes");
    compile_java_stages(
        &[vec![workspace_root().join("tests/tls/TlsStandIn.java")]],
        &classes,
    );
    let mut files = Vec::new();
    collect_files_with_ext(&classes, "class", &mut files);
    files.sort();
    let mut binaries: Vec<Vec<u8>> = files
        .iter()
        .map(|file| std::fs::read(file).expect("a class file reads"))
        .collect();
    binaries.extend(stdlib_classes().iter().cloned());
    let exe = dir.path().join("standin");
    compile_program_to_executable_with_opts(
        &binaries,
        "TlsStandIn",
        runtime_staticlib(),
        &exe,
        OptConfig::all_enabled(),
    )
    .expect("the driver compiles");
    // A case that hangs or grows fails here; AddressSanitizer needs more memory than any limit.
    let mut command = Command::new("timeout");
    command.arg("600");
    if !super::super::common::under_asan() {
        command.args(["prlimit", "--data=2147483648", "--"]);
    }
    let output = command
        .arg(&exe)
        .arg("fixed")
        .env("LD_LIBRARY_PATH", dir.path())
        .env("LSAN_OPTIONS", tls_lsan_options("lsan.supp"))
        .output()
        .expect("the driver starts");
    let printed = String::from_utf8_lossy(&output.stdout);
    assert!(
        output.status.success() && printed.contains("random: 5000 sequences, no violation"),
        "{}\n{printed}{}",
        output.status,
        String::from_utf8_lossy(&output.stderr)
    );
    for failing in SERVING {
        let output = Command::new(&exe)
            .args(["serving", failing])
            .env("LD_LIBRARY_PATH", dir.path())
            .env("LSAN_OPTIONS", tls_lsan_options("lsan.supp"))
            .output()
            .expect("the driver starts");
        assert!(
            output.status.success(),
            "{}\n{}{}",
            output.status,
            String::from_utf8_lossy(&output.stdout),
            String::from_utf8_lossy(&output.stderr)
        );
    }
}

#[test]
fn tls_record_answers_settings_error_order_and_cleanup_need_no_socket() {
    if !on_linux("needs a macOS port: the libraries have Linux names") {
        return;
    }
    let dir = TempDir::new().unwrap();
    for name in ["libssl.so.4", "libcrypto.so.4"] {
        let result = Command::new("cc")
            .args(["-shared", "-fPIC", "-Wall", "-Wextra", "-Werror"])
            .arg(workspace_root().join("tests/tls/answers.c"))
            .arg("-o")
            .arg(dir.path().join(name))
            .output()
            .unwrap();
        assert!(
            result.status.success(),
            "{}",
            String::from_utf8_lossy(&result.stderr)
        );
    }
    let patch = dir.path().join("patch");
    let oracle_classes = dir.path().join("oracle");
    let classes = dir.path().join("classes");
    std::fs::create_dir_all(patch.join("javax/net/ssl")).unwrap();
    std::fs::copy(
        workspace_root().join("jstdlib/javax/net/ssl/SSLSession.java"),
        patch.join("javax/net/ssl/SSLSession.java"),
    )
    .unwrap();
    let mut sources = vec![workspace_root().join("tests/tls/TlsAnswers.java")];
    for file in std::fs::read_dir(workspace_root().join("jstdlib/brolga/internal/tls")).unwrap() {
        let file = file.unwrap().path();
        match file.file_name().unwrap().to_str().unwrap() {
            "TlsSocket.java" | "TlsSocketFactory.java" => {}
            // The JDK presets security properties, and here none is set until a program sets it.
            "TlsSettings.java" => {
                let source = std::fs::read_to_string(&file).unwrap();
                let lookup = "return java.security.Security.getProperty(name);";
                assert_eq!(source.matches(lookup).count(), 1);
                let copy = dir.path().join("TlsSettings.java");
                std::fs::write(&copy, source.replace(lookup, "return null;")).unwrap();
                sources.push(copy);
            }
            _ => sources.push(file),
        }
    }
    let result = Command::new("javac")
        .args(["-proc:none", "--patch-module"])
        .arg(format!("java.base={}", patch.display()))
        .arg("-d")
        .arg(&oracle_classes)
        .args(&sources)
        .output()
        .unwrap();
    assert!(
        result.status.success(),
        "{}",
        String::from_utf8_lossy(&result.stderr)
    );
    let package = "brolga/internal/tls";
    std::fs::create_dir_all(classes.join(package)).unwrap();
    // The test's own classes; the library's are the ones brolgac ships.
    for file in std::fs::read_dir(oracle_classes.join(package)).unwrap() {
        let name = file.unwrap().file_name();
        if name.to_str().unwrap().starts_with("TlsAnswers") {
            let from = oracle_classes.join(package).join(&name);
            std::fs::copy(from, classes.join(package).join(&name)).unwrap();
        }
    }
    let suppression = tls_lsan_options("lsan.supp");
    let mut environment = vec![
        ("LD_LIBRARY_PATH", dir.path().to_str().unwrap()),
        ("LSAN_OPTIONS", suppression.as_str()),
    ];
    // The program bounds its resident size. AddressSanitizer keeps freed blocks from being used
    // again, 256 MiB of them unless told otherwise, which would count as growth.
    let asan;
    if super::super::common::under_asan() {
        asan = format!(
            "{}:quarantine_size_mb=16",
            std::env::var("ASAN_OPTIONS").unwrap_or_default()
        );
        environment.push(("ASAN_OPTIONS", &asan));
    }
    // A default context starts stricter than ours or laxer, and each call that makes it can
    // fail; a process makes one, so each is a run of its own.
    let lax = [environment.as_slice(), &[("TLS_FAKE_LAX", "1")]].concat();
    let held = [environment.as_slice(), &[("TLS_FAKE_CAP", "tls12")]].concat();
    let future = [environment.as_slice(), &[("TLS_FAKE_CAP", "future")]].concat();
    let mut broken = Vec::new();
    for (variable, value, step) in [
        (
            "TLS_FAKE_FAIL",
            "SSL_CTX_new",
            "creating the default context",
        ),
        ("TLS_FAKE_FAIL", "paths", "loading default trusted roots"),
        ("TLS_FAKE_FAIL", "min", "setting the minimum protocol"),
        ("TLS_FAKE_FAIL", "max", "setting the maximum protocol"),
        // A library with every function that is not the OpenSSL of its file name.
        ("TLS_FAKE_TEXT", "LibreSSL 4.0.0", "Unsupported libcrypto"),
        ("TLS_FAKE_MAJOR", "5", "Unsupported libcrypto"),
    ] {
        // A failing call may leave errors behind or none.
        for quiet in ["TLS_FAKE_UNUSED", "TLS_FAKE_QUIET"] {
            let env = [
                environment[0],
                environment[1],
                (variable, value),
                (quiet, "1"),
            ];
            broken.push((env, [step]));
        }
    }
    let jvm = ["--enable-native-access=ALL-UNNAMED"];
    let entry = "brolga/internal/tls/TlsAnswers";
    assert_class_dir_parity_with_library(
        &classes,
        entry,
        &[Invocation {
            env: &environment,
            jvm_options: &jvm,
            jvm_class_dir: Some(&oracle_classes),
            ..Default::default()
        }],
        stdlib_classes(),
    );
    // The other contexts change what the library answers, not how the program is compiled:
    // one build runs them all.
    let mut files = Vec::new();
    collect_files_with_ext(&classes, "class", &mut files);
    files.sort();
    let mut binaries: Vec<Vec<u8>> = files
        .iter()
        .map(|file| std::fs::read(file).expect("a class file reads"))
        .collect();
    binaries.extend(stdlib_classes().iter().cloned());
    let exe = dir.path().join("answers");
    compile_program_to_executable_with_opts(
        &binaries,
        entry,
        runtime_staticlib(),
        &exe,
        OptConfig::all_enabled(),
    )
    .expect("the program compiles");
    let others = [&lax, &held, &future]
        .into_iter()
        .map(|env| (env.as_slice(), &[][..]))
        .chain(std::iter::once((
            environment.as_slice(),
            &["first use"][..],
        )))
        .chain(
            broken
                .iter()
                .map(|(env, step)| (env.as_slice(), step.as_slice())),
        );
    for (env, args) in others {
        let expected = crate::oracle::java()
            .args(jvm)
            .arg("-cp")
            .arg(&oracle_classes)
            .arg(entry.replace('/', "."))
            .args(args)
            .envs(env.iter().copied())
            .output()
            .expect("java starts");
        let actual = Command::new(&exe)
            .args(args)
            .envs(env.iter().copied())
            .output()
            .expect("the program starts");
        assert!(
            expected.status.success()
                && actual.status.success()
                && actual.stdout == expected.stdout,
            "{env:?} {args:?}: {actual:?} where the JVM gave {expected:?}"
        );
    }
}

#[test]
fn tls_socket_surface_half_close_and_operation_pairs_match_the_jvm() {
    let dir = TempDir::new().unwrap();
    let certs = dir.path().join("certs");
    let mut server = Servers(
        tls_tool("python3")
            .arg(workspace_root().join("tests/tls/socket-server.py"))
            .arg(&certs)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::inherit())
            .spawn()
            .unwrap(),
    );
    let mut line = String::new();
    BufReader::new(server.0.stdout.take().unwrap())
        .read_line(&mut line)
        .unwrap();
    let ports: BTreeMap<String, u16> = serde_json::from_str(&line).unwrap();
    let classes = dir.path().join("classes");
    compile_java_stages(
        &[vec![
            fixtures_dir().join("TlsSockets.java"),
            workspace_root().join("tests/tls/TlsOracleFactory.java"),
        ]],
        &classes,
    );
    let suppression = tls_lsan_options("lsan.supp");
    let observations = certs.join("operation-results");
    let normal = ports["normal"].to_string();
    let silent = ports["silent"].to_string();
    let duplex = ports["duplex"].to_string();
    let tls12 = ports["tls12"].to_string();
    let roots = certs.join("root.pem");
    let jvm_options = [
        format!(
            "-Djava.security.properties={}",
            certs.join("oracle.security").display()
        ),
        format!(
            "-Djavax.net.ssl.trustStore={}",
            certs.join("trust.p12").display()
        ),
        "-Djavax.net.ssl.trustStorePassword=changeit".to_owned(),
    ];
    let jvm_options: Vec<_> = jvm_options.iter().map(String::as_str).collect();
    assert_class_dir_success_in(
        &classes,
        "TlsSockets",
        &[Invocation {
            env: &[
                ("LSAN_OPTIONS", &suppression),
                ("TLS_SOCKET_OBSERVATIONS", observations.to_str().unwrap()),
                ("TLS_NORMAL_PORT", &normal),
                ("TLS_SILENT_PORT", &silent),
                ("TLS_DUPLEX_PORT", &duplex),
                ("TLS_12_PORT", &tls12),
                ("SSL_CERT_FILE", roots.to_str().unwrap()),
            ],
            jvm_options: &jvm_options,
            ..Default::default()
        }],
        Default::default(),
        None,
        IrText::Drop,
    );
    eprintln!(
        "TLS socket operation outcomes (0 handshake, 1 read, 2 write, 3 shutdownOutput, 4 close, 5 shutdownInput):\n{}",
        std::fs::read_to_string(&observations).unwrap()
    );
    assert!(
        !certs.join("invalid-payload").exists(),
        "TLS writes were interleaved or duplicated"
    );
}

/// The settings and what comes of each, which tests/tls/mutate.py runs too.
#[derive(serde::Deserialize)]
struct SettingsCases {
    instead: BTreeMap<String, String>,
    system_refused: Vec<[String; 3]>,
    system_accepted: Vec<(String, String)>,
    security_refused: Vec<[String; 3]>,
    security_accepted: Vec<(String, String)>,
    protocols: Vec<Option<String>>,
    floor: Vec<(Option<String>, String)>,
}

fn settings_cases() -> SettingsCases {
    let path = workspace_root().join("tests/tls/settings-cases.json");
    let text = std::fs::read_to_string(path).expect("the cases are read");
    serde_json::from_str(&text).expect("the cases are JSON of this shape")
}

/// A JVM follows these settings itself, so what is refused has no oracle: the lines here are the
/// decision's. The values that matter for each name are walked by `tls_settings_names`.
#[test]
fn tls_refuses_each_setting_it_does_not_follow_at_first_use() {
    let (_classes, binaries) = javac_with_stdlib(&[fixtures_dir().join("TlsSettings.java")]);
    let dir = TempDir::new().expect("a temporary folder");
    let exe = dir.path().join("settings");
    compile_program_to_executable_with_opts(
        &binaries,
        "TlsSettings",
        runtime_staticlib(),
        &exe,
        OptConfig::all_enabled(),
    )
    .expect("the fixture compiles");
    let suppression = tls_lsan_options("lsan.supp");
    let run = |args: &[&str], options: Option<&str>| {
        let mut command = Command::new(&exe);
        command.args(args).env("LSAN_OPTIONS", &suppression);
        if let Some(options) = options {
            command.env("JAVA_TOOL_OPTIONS", options);
        }
        let output = command.output().expect("the fixture starts");
        assert!(
            output.status.success(),
            "{args:?}: {}{}",
            String::from_utf8_lossy(&output.stdout),
            String::from_utf8_lossy(&output.stderr)
        );
        String::from_utf8(output.stdout).expect("the output is UTF-8")
    };
    let lines = |result: &str| {
        [
            "connected",
            "address",
            "unconnected",
            "layered",
            "after a change",
        ]
        .map(|style| format!("{style}: {result}\n"))
        .concat()
    };
    let cases = settings_cases();
    let refused = |row: &[String]| {
        let instead = &cases.instead[&row[2]];
        lines(&format!("TLS setting not followed: {} ({instead})", row[0]))
    };

    assert_eq!(run(&[], None), lines("accepted"), "nothing set");
    for row in &cases.system_refused {
        assert_eq!(run(&[&row[0], &row[1]], None), refused(row), "{row:?}");
    }
    // Set, and of no effect: followed, the default spelled out, or never a reason to refuse. The
    // last ones are security properties by name, which are not system properties.
    for (name, value) in &cases.system_accepted {
        assert_eq!(
            run(&[name, value], None),
            lines("accepted"),
            "{name}={value}"
        );
    }
    for row in &cases.security_refused {
        assert_eq!(
            run(&["security", &row[0], &row[1]], None),
            refused(row),
            "security {row:?}"
        );
    }
    // The last one is a system property by name, which is not a security property.
    for (name, value) in &cases.security_accepted {
        assert_eq!(
            run(&["security", name, value], None),
            lines("accepted"),
            "security {name}={value}"
        );
    }
    // Set by whoever started the program. The change after the first use clears nothing here.
    let trust_store = ["javax.net.ssl.trustStore", "store", "roots"].map(str::to_owned);
    assert_eq!(
        run(&[], Some("-Djavax.net.ssl.trustStore=store")),
        refused(&trust_store)
    );
    assert_eq!(
        run(&[], Some("-Djdk.tls.client.protocols=TLSv1.2")),
        lines("accepted")
    );
}

#[test]
fn tls_settings_names() {
    let oracle = TempDir::new().expect("a temporary folder");
    compile_java_stages(
        &[vec![
            workspace_root().join("tests/tls/TlsSettingsNames.java"),
            workspace_root().join("jstdlib/brolga/internal/tls/TlsSettings.java"),
            workspace_root().join("jstdlib/brolga/internal/tls/TlsConstants.java"),
        ]],
        oracle.path(),
    );
    // The test's own classes; the library's are the ones brolgac ships.
    let classes = TempDir::new().expect("a temporary folder");
    let package = "brolga/internal/tls";
    std::fs::create_dir_all(classes.path().join(package)).expect("the folder is made");
    for file in std::fs::read_dir(oracle.path().join(package)).expect("javac made the package") {
        let name = file.expect("a folder entry").file_name();
        if name.to_string_lossy().starts_with("TlsSettingsNames") {
            let from = oracle.path().join(package).join(&name);
            std::fs::copy(from, classes.path().join(package).join(&name)).expect("a class copies");
        }
    }
    // Success: a verdict the program does not expect fails it on the JVM too.
    assert_class_dir_parity_with_library(
        classes.path(),
        "brolga/internal/tls/TlsSettingsNames",
        &[Invocation {
            jvm_class_dir: Some(oracle.path()),
            ..Default::default()
        }],
        stdlib_classes(),
    );
}

/// `jdk.tls.client.protocols` against the JVM, with servers of one version and of both.
#[test]
fn tls_client_protocols_are_followed_as_on_the_jvm() {
    let dir = TempDir::new().expect("a temporary folder");
    let certs = dir.path().join("certs");
    let (_server, ports) = peers("floor-server.py", &certs);
    let classes = dir.path().join("classes");
    compile_java_stages(&[vec![fixtures_dir().join("TlsProtocols.java")]], &classes);
    let suppression = tls_lsan_options("lsan.supp");
    let roots = certs.join("root.pem");
    let ports = ["both", "tls12", "tls13"].map(|name| ports[name].to_string());
    let env = [
        ("LSAN_OPTIONS", suppression.as_str()),
        ("SSL_CERT_FILE", roots.to_str().expect("a UTF-8 path")),
        ("TLS_BOTH_PORT", ports[0].as_str()),
        ("TLS_TLS12_PORT", ports[1].as_str()),
        ("TLS_TLS13_PORT", ports[2].as_str()),
    ];
    let jvm_options = trusting(&certs, "trust.p12");
    let jvm_options: Vec<_> = jvm_options.iter().map(String::as_str).collect();
    let values = settings_cases().protocols;
    let arguments: Vec<Vec<&str>> = values
        .iter()
        .map(|value| value.iter().map(String::as_str).collect())
        .collect();
    // The spaced list takes each step of the parser: it runs in every build mode. A value changes
    // only what the program reads, so one optimized binary runs the others.
    let spaced = " TLSv1.2 , TLSv1.3 ";
    assert_class_dir_success_in(
        &classes,
        "TlsProtocols",
        &[Invocation {
            env: &env,
            jvm_options: &jvm_options,
            args: &[spaced],
            ..Default::default()
        }],
        Default::default(),
        None,
        IrText::Drop,
    );
    let (_classes, binaries) = javac_with_stdlib(&[fixtures_dir().join("TlsProtocols.java")]);
    let exe = dir.path().join("protocols");
    compile_program_to_executable_with_opts(
        &binaries,
        "TlsProtocols",
        runtime_staticlib(),
        &exe,
        OptConfig::all_enabled(),
    )
    .expect("the fixture compiles");
    for args in arguments.iter().filter(|args| args[..] != [spaced]) {
        let expected = crate::oracle::java()
            .args(&jvm_options)
            .arg("-cp")
            .arg(&classes)
            .arg("TlsProtocols")
            .args(args)
            .envs(env.iter().copied())
            .output()
            .expect("java starts");
        let actual = Command::new(&exe)
            .args(args)
            .envs(env.iter().copied())
            .output()
            .expect("the program starts");
        assert!(
            expected.status.success()
                && actual.status.success()
                && actual.stdout == expected.stdout,
            "{args:?}: {actual:?} where the JVM gave {expected:?}"
        );
    }
}

/// TLS 1.2 and security level 2 are the least, whatever `openssl.cnf` says, and a stricter file
/// counts. `openssl s_client` shows that each file says what it should.
#[test]
fn tls_floor_holds_under_a_lax_openssl_configuration_and_a_strict_one_counts() {
    let dir = TempDir::new().expect("a temporary folder");
    let certs = dir.path().join("certs");
    let (_server, ports) = peers("floor-server.py", &certs);
    let (_classes, binaries) = javac_with_stdlib(&[fixtures_dir().join("TlsFloor.java")]);
    let exe = dir.path().join("floor");
    compile_program_to_executable_with_opts(
        &binaries,
        "TlsFloor",
        runtime_staticlib(),
        &exe,
        OptConfig::all_enabled(),
    )
    .expect("the fixture compiles");
    let conf = |name: &str, settings: &str| {
        let path = dir.path().join(name);
        std::fs::write(
            &path,
            format!(
                "openssl_conf = init\n[init]\nssl_conf = ssl\n[ssl]\nsystem_default = defaults\n\
                 [defaults]\n{settings}\n"
            ),
        )
        .expect("the file is written");
        path
    };
    let cases: Vec<_> = settings_cases()
        .floor
        .into_iter()
        .enumerate()
        .map(|(index, (settings, expected))| {
            let file = settings.map(|settings| conf(&format!("{index}.cnf"), &settings));
            (file, expected)
        })
        .collect();
    let (lax, _) = &cases[1];
    let lax = lax.as_ref().expect("the second case is the lax file");
    let roots = certs.join("root.pem");
    // The lax file does lower an ordinary client to what the floor then refuses.
    for name in ["tls11", "short"] {
        let output = tls_tool("openssl")
            .args(["s_client", "-verify_return_error", "-CAfile"])
            .arg(&roots)
            .args(["-connect", &format!("127.0.0.1:{}", ports[name])])
            .env("OPENSSL_CONF", lax)
            .stdin(Stdio::null())
            .output()
            .expect("openssl starts");
        assert!(
            output.status.success(),
            "{name}: {}",
            String::from_utf8_lossy(&output.stderr)
        );
    }
    let suppression = tls_lsan_options("lsan.supp");
    for (file, expected) in &cases {
        let mut command = Command::new(&exe);
        command
            .env("LSAN_OPTIONS", &suppression)
            .env("SSL_CERT_FILE", &roots)
            .env_remove("OPENSSL_CONF");
        if let Some(file) = file {
            command.env("OPENSSL_CONF", file);
        }
        for name in ["tls11", "tls12", "tls13", "short"] {
            command.arg(format!("{name}:{}", ports[name]));
        }
        let output = command.output().expect("the fixture starts");
        assert_eq!(
            String::from_utf8_lossy(&output.stdout).trim_end(),
            expected,
            "{file:?}: {}",
            String::from_utf8_lossy(&output.stderr)
        );
    }
}

/// OpenSSL gets no memory at one allocation of a connection, or from there on: the connection works
/// or fails with an exception, and a peer that is refused stays refused. `TLS_BYTES=all` takes
/// every allocation.
#[test]
#[ignore = "a known failure; #1134 changes this test and runs it again"]
fn tls_without_memory_fails_a_connection_and_never_skips_a_check() {
    if !on_linux("needs a macOS port: allocation failures use LD_PRELOAD") {
        return;
    }
    let dir = tempfile::tempdir().expect("a temporary folder");
    let library = dir.path().join("low-memory.so");
    let built = Command::new("cc")
        .args(["-shared", "-fPIC", "-O2", "-Wall", "-Wextra", "-Werror"])
        .arg(workspace_root().join("tests/tls/low-memory.c"))
        .args(["-ldl", "-o"])
        .arg(&library)
        .output()
        .expect("cc starts");
    assert!(
        built.status.success(),
        "{}",
        String::from_utf8_lossy(&built.stderr)
    );
    let source = workspace_root().join("tests/tls/TlsLowMemory.java");
    let (_classes, binaries) = javac_with_stdlib(&[source]);
    let exe = dir.path().join("low-memory");
    let options = Default::default();
    compile_program_to_executable_with_opts(
        &binaries,
        "TlsLowMemory",
        runtime_staticlib(),
        &exe,
        options,
    )
    .expect("the program compiles");
    let certs = dir.path().join("peers");
    let (_server, ports) = peers("servers.py", &certs);
    let every = std::env::var("TLS_BYTES").is_ok_and(|value| value == "all");
    let (name, address) = ("localhost", "127.0.0.1");
    std::thread::scope(|scope| {
        for (peer, host, reason) in [
            ("tls13", name, None),
            ("tls12", name, None),
            ("ip-good", address, None),
            ("wrong-name", name, Some("hostname mismatch")),
            ("wrong-name-13", name, Some("hostname mismatch")),
            ("nul-name", name, Some("hostname mismatch")),
            ("nul-name-13", name, Some("hostname mismatch")),
            ("ip-no-ip-san", address, Some("IP address mismatch")),
            ("ip-no-ip-san-13", address, Some("IP address mismatch")),
            ("unknown-root", name, Some("issuer certificate")),
            ("unknown-root-13", name, Some("issuer certificate")),
            ("expired", name, Some("expired")),
            ("expired-13", name, Some("expired")),
            ("client-auth-only", name, Some("purpose")),
            ("client-auth-only-13", name, Some("purpose")),
            ("weak-key", name, Some("too weak")),
            ("weak-signature", name, Some("too weak")),
            ("weak-signature-13", name, Some("too weak")),
        ] {
            let mut command = Command::new(&exe);
            // A peer to refuse gets every allocation each time.
            let step = if every || reason.is_some() { "1" } else { "7" };
            command
                .args([host, &ports[peer].to_string(), step])
                .args(reason)
                .env("LD_PRELOAD", &library)
                .env("SSL_CERT_FILE", certs.join("root.pem"));
            if super::super::common::under_asan() {
                let options = std::env::var("ASAN_OPTIONS").unwrap_or_default();
                command.env("ASAN_OPTIONS", options + ":verify_asan_link_order=0");
                command.env("LSAN_OPTIONS", tls_lsan_options("lsan.supp"));
            }
            scope.spawn(move || {
                let output = command.output().expect("the program starts");
                let said = String::from_utf8_lossy(&output.stdout);
                assert!(
                    output.status.success() && said.contains("from one on: "),
                    "{peer} {host}: {}\n{said}{}",
                    output.status,
                    String::from_utf8_lossy(&output.stderr)
                );
            });
        }
    });
}

// LSan runs after the runtime drops its Java roots; the process-lifetime context then looks lost.
// Keep connection/BIO leaks detectable, and preserve any owner-provided sanitizer options.
fn tls_lsan_options(file: &str) -> String {
    format!(
        "{}:suppressions={}:print_suppressions=0",
        std::env::var("LSAN_OPTIONS").unwrap_or_default(),
        workspace_root().join("tests/tls").join(file).display()
    )
}

/// Seeded plans over one socket compare a line a seed with the JVM's; races check allowed results.
#[test]
fn tls_seeded_socket_sequences_match_the_jvm() {
    let dir = TempDir::new().expect("a temporary folder");
    let certs = dir.path().join("certs");
    let (_server, ports) = peers("sequences.py", &certs);
    let classes = dir.path().join("classes");
    compile_java_stages(
        &[vec![workspace_root().join("tests/tls/TlsSequences.java")]],
        &classes,
    );
    let count = if super::super::common::under_gc_stress() || super::super::common::under_asan() {
        "40"
    } else {
        "160"
    };
    let port = ports["control"].to_string();
    let roots = certs.join("root.pem");
    let suppression = tls_lsan_options("lsan.supp");
    let mut options = trusting(&certs, "trust.p12").to_vec();
    // The JVM's run alone is allowed one result that ours is not (README, "What is compared").
    options.push("-Dtls.oracle=true".to_owned());
    let options: Vec<_> = options.iter().map(String::as_str).collect();
    let args: &[&str] =
        if on_linux("needs a macOS port: connect-limit needs a full queue to drop SYNs") {
            &["1", count]
        } else {
            &["1", count, "0", "-1", "-1", "-1", "connect-limit"]
        };
    assert_class_dir_success_in(
        &classes,
        "TlsSequences",
        &[Invocation {
            env: &[
                ("TLS_CONTROL_PORT", port.as_str()),
                ("SSL_CERT_FILE", roots.to_str().expect("a UTF-8 path")),
                ("LSAN_OPTIONS", suppression.as_str()),
            ],
            jvm_options: &options,
            args,
            ..Default::default()
        }],
        Default::default(),
        None,
        IrText::Drop,
    );
}

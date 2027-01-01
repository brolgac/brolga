# What the TLS client supports

A program that calls `SSLSocketFactory.getDefault()`, opens an `https` URL or uses `HttpClient` gets a TLS client over the OpenSSL 3 or 4 of the machine it runs on. This page lists what the client does, with a test for each line. [The help page](explain/TLS.md) describes the rules in words, and [the list of differences](jdk-differences.md) has what a JVM does otherwise.

- **Yes**: works.
- **Refused**: the connection fails with an exception.
- **Not offered**: the client never asks a server for it.
- **Does not build**: `brolgac` reports the call.

The tests are in `crates/brolgac/tests/`.

## Protocol versions

| Version | | Test |
| --- | --- | --- |
| TLS 1.3 | Yes | `tls_checks_chains_names_protocols_and_record_ends` |
| TLS 1.2 | Yes | `tls_checks_chains_names_protocols_and_record_ends` |
| TLS 1.1 and older | Refused, also where `openssl.cnf` allows them | `tls_floor_holds_under_a_lax_openssl_configuration_and_a_strict_one_counts` |
| Only TLS 1.2 or only TLS 1.3, chosen by the program | Yes | `tls_sockets_take_their_mode_and_protocols_as_on_the_jvm` |
| Chosen by `jdk.tls.client.protocols` | Yes | `tls_client_protocols_are_followed_as_on_the_jvm` |
| Chosen by `https.protocols` | Yes | `https_verifiers_and_factories_of_the_program_are_asked_as_on_the_jvm` |
| A stricter `openssl.cnf` | Followed | `tls_protocols_of_a_socket_stay_inside_what_openssl_cnf_leaves` |

## The server's name

| The certificate names the server | | Test |
| --- | --- | --- |
| As a DNS name in its subject alternative names | Yes | `tls_checks_chains_names_protocols_and_record_ends` |
| As an IPv4 or IPv6 address there | Yes | `tls_checks_chains_names_protocols_and_record_ends` |
| With a wildcard for the whole first label, `*.example.com` | Yes | `tls_checks_chains_names_protocols_and_record_ends` |
| With a wildcard for part of a label, for several labels, for a whole top-level name or for an address | Refused | `tls_checks_chains_names_protocols_and_record_ends` |
| Only in its common name | Refused | `tls_never_matches_a_certificate_by_its_common_name` |
| Not at all | Refused | `tls_checks_chains_names_protocols_and_record_ends` |

| The program asks for | | Test |
| --- | --- | --- |
| A host name, an address, or an address made with a name | Checked as asked | `tls_checks_the_identity_the_program_asked_for_however_its_address_was_made` |
| A name with letters outside ASCII | Refused before anything is sent | `tls_checks_chains_names_protocols_and_record_ends` |

## The certificate chain

| Chain | | Test |
| --- | --- | --- |
| Ends at a trusted root, directly or over an intermediate that the server sends | Yes | `tls_checks_chains_names_protocols_and_record_ends` |
| An intermediate is missing | Refused | `tls_checks_chains_names_protocols_and_record_ends` |
| The root is unknown, or the certificate signs itself | Refused | `tls_checks_chains_names_protocols_and_record_ends` |
| Expired, or not valid yet | Refused | `tls_checks_chains_names_protocols_and_record_ends` |
| Made for clients only | Refused | `tls_checks_chains_names_protocols_and_record_ends` |
| A key that is too short | Refused | `tls_checks_chains_names_protocols_and_record_ends` |
| Signed with MD5 | Refused | `tls_peers_get_the_alert_of_every_handshake_this_side_refuses` |
| Name constraints, path lengths, unknown critical extensions, and 80 cases in all from [x509-limbo](https://github.com/C2SP/x509-limbo) | As recorded for each case | `tls_accepts_and_refuses_the_certificates_of_the_x509_limbo_sample_as_recorded` |
| Revoked | Accepted: no revocation list is read and OCSP is not asked | `tls_accepts_and_refuses_the_certificates_of_the_x509_limbo_sample_as_recorded` |

## Sockets

| | | Test |
| --- | --- | --- |
| Connected, unconnected and layered client sockets | Yes | `tls_socket_surface_half_close_and_operation_pairs_match_the_jvm` |
| Every method of `SSLSocket`, before, during and after a connection | Yes, or the exception the list of differences names | `tls_sockets_answer_every_method_in_every_state_as_their_transport_does` |
| `shutdownInput` and `shutdownOutput` | Yes | `tls_socket_surface_half_close_and_operation_pairs_match_the_jvm` |
| Time limits, and a close from another thread | Yes | `tls_seeded_socket_sequences_match_the_jvm` |
| Reading and writing at once from several threads | Yes | `tls_seeded_socket_sequences_match_the_jvm` |
| Through a SOCKS proxy | Yes | `tls_goes_through_a_socks_proxy_as_on_openjdk` |
| A stream that ends without `close_notify` | An exception, never a normal end | `tls_checks_chains_names_protocols_and_record_ends` |
| Data in pieces of any size, with signals in between | Arrives whole | `tls_keeps_its_data_whole_however_its_bytes_and_signals_arrive` |

## HTTPS

| | | Test |
| --- | --- | --- |
| `https` URLs and `HttpClient` | Yes | `https_requests_and_answers_are_as_on_the_jvm` |
| No byte of a request leaves before the server is accepted | Yes | `https_requests_do_not_leave_before_the_server_is_accepted` |
| Through an HTTP proxy | Yes | `https_tunnels_and_plain_proxies_have_a_setting_each_for_basic_logins` |
| A `HostnameVerifier` or `SSLSocketFactory` of the program's | Yes | `https_verifiers_and_factories_of_the_program_are_asked_as_on_the_jvm` |

## Not there

| | | Test |
| --- | --- | --- |
| ALPN, and so HTTP/2 | Not offered | `tls_sockets_report_no_application_protocol_as_the_jvm_does` |
| A certificate of the client's | Not sent. A server that asks for one and does without is reached | `tls_checks_chains_names_protocols_and_record_ends` |
| `trustStore`, `keyStore` and the other settings the client does not follow | The first use of TLS fails and names the setting | `tls_refuses_each_setting_it_does_not_follow_at_first_use` |
| A TLS server that can complete a handshake | No. A program cannot give a server a key ([#1103](https://github.com/brolgac/brolga/issues/1103)), and `SSLServerSocketFactory` does not build | `no_program_can_give_a_tls_server_a_key` |
| `HttpsServer` | Builds and refuses every client, as a JVM's does with the default context. With `javax.net.ssl.keyStore` set, which gives a JVM's a key, it throws | `the_https_server_gives_up_slow_clients_and_says_that_it_has_no_key` |

## The library

On Apple silicon macOS, run `brew install openssl@4` on the machine that runs the program. The first use of TLS loads `libcrypto.4.dylib` and `libssl.4.dylib` from `/opt/homebrew/opt/openssl@4/lib`. Only if the `openssl@4` entry is absent does it try the corresponding pair under `openssl@3`. A broken link or installation is an error. Anyone who can replace those files or their parent directories can run code in the program. The client refuses Homebrew for root, when `issetugid()` reports a change, or when real and effective user or group IDs differ. This includes a plain program that inherited changed IDs from a wrapper.

The paths are absolute, but `DYLD_LIBRARY_PATH` can redirect the system loader. Trust the launch environment as well as the installation. Under the hardened runtime, loading the Homebrew libraries requires [Apple’s Disable Library Validation entitlement](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.cs.disable-library-validation) (`com.apple.security.cs.disable-library-validation`). This relaxes library validation for the whole program. If the first load failed, restart the program after installing or repairing OpenSSL. The failure is remembered.

**OpenSSL reads its own roots, not live Keychain policy.** Homebrew can include system certificates when it builds its bundle. A root added later can be missing, and a certificate marked “Never Trust” in Keychain can still be accepted. Use `SSL_CERT_FILE` and `SSL_CERT_DIR` to select the roots OpenSSL uses.

| On the machine | | Test |
| --- | --- | --- |
| OpenSSL 3 or 4 | Yes. The tests of TLS also pass with 3.0.22, 3.5.5 and 4.0.4 | `tls_checks_chains_names_protocols_and_record_ends` |
| No OpenSSL, or one that cannot be used | The first use of TLS fails with an exception that names the library | `an_unusable_newest_tls_library_is_named_and_never_downgraded` |
| Anything OpenSSL may answer by its documentation | Correct data or an exception | `tls_sockets_keep_their_rules_against_every_answer_of_the_stand_in` |
| No memory for OpenSSL during a connection | Correct data or an exception, and a server that is refused stays refused | `tls_without_memory_fails_a_connection_and_never_skips_a_check` |

[`tests/tls/README.md`](../tests/tls/README.md) says how each of these is tested.

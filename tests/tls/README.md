The tests here only connect to servers that they start themselves, on the same machine; only
`limbo.py fetch`, which is no test, downloads a file.

# The TLS client against a stand-in library

The subject is our own code in `brolga/internal/tls` and `javax/net/ssl`. `standin.c` has every
function `OpenSsl.java` binds and implements no TLS. `TlsStandIn.java` drives the socket over it
and judges each outcome. Nothing here says anything about OpenSSL.

```sh
tests/tls/standin.py --minutes 60 --jobs 8   # random sequences; shortens a failing one
tests/tls/standin.py --each                  # every library call of five scripts fails once
tests/tls/standin.py --replay SEED           # one sequence again, with its trace
tests/tls/standin.py --shrink SEED
```

The differential test `tls_sockets_keep_their_rules_against_every_answer_of_the_stand_in` runs
the `fixed` set: one case for each fault found, `--each`, and seeds 1 to 5000. It also runs
`serving`, a socket in server mode, once with an `SSL_accept` that answers 1 and once with each
of `SSL_CTX_new`, `SSL_new` and `BIO_new_bio_pair` failing where the server's side calls it.

## Source of the table

The manual pages of OpenSSL 3.0.0 and 3.1.0, `doc/man3` in the `openssl-src` crates
`300.0.0+3.0.0` and `300.1.0+3.1.0`: `SSL_get_error`, `SSL_connect`, `SSL_read`, `SSL_write`,
`SSL_shutdown`, `BIO_s_bio`, `BIO_ctrl`, `BIO_read`, `ERR_get_error` and the page of each other
function. The five pages of the I/O calls are the same in both. **The pages of 3.2 to 4.0 were not
read**: the later crates leave them out. Check the table against them before relying on it there.

## The answers

A "fatal" error is `SSL_ERROR_SSL` or `SSL_ERROR_SYSCALL`. After one, no further I/O call and no
`SSL_shutdown` may be made on the connection, and the stand-in aborts on one.

| Call | Success | Failure | Only when |
| --- | --- | --- | --- |
| `SSL_connect` | 1, mostly with one record of its last flight still to be sent | -1 or 0 with a fatal error; 0 with `ZERO_RETURN` | |
| | | -1, `WANT_READ` | the server's flight is not all there |
| | | -1, `WANT_WRITE` | output is pending |
| `SSL_read_ex` | 1, from 1 byte to the rest of one record | 0, fatal | |
| | | 0, `ZERO_RETURN` | it stays so |
| | | 0, `WANT_READ` | no whole record is there to give (`AUTO_RETRY` is set) |
| | | 0, `WANT_WRITE` | output is pending |
| `SSL_write_ex` | 1, the whole length (no partial writes without the mode) | 0, fatal or `ZERO_RETURN` | |
| | | 0, `WANT_READ` | until more input arrives |
| | | 0, `WANT_WRITE` | part of the record may be out |
| `SSL_shutdown` | 0, or 1 once the peer's `close_notify` was read | -1, fatal or `WANT_READ` | |
| | | -1, `WANT_WRITE` | |
| `BIO_write_ex` | 1; fewer bytes than asked only while the buffer holds some | 0 | |
| `BIO_read_ex` | 1, from 1 byte to what is pending | 0 | always when nothing is pending |
| `BIO_ctrl_pending` | the exact count | | |
| `BIO_ctrl` (`shutdown_wr`) | 1 | 0 | |
| `BIO_new_bio_pair` | 1 | 0, both pointers null | |
| `SSL_CTX_new`, `SSL_new` | a handle | null | |
| `set_default_verify_paths`, min and max version, `clear_flags`, `set1_host`, `set1_ip`, SNI | 1 | 0 | |
| `SSL_get0_peer_certificate` | a handle | null | |
| `SSL_get_verify_result` | 0 | 20 | |
| `X509_check_host`, `X509_check_ip` | 1 | 0 or -1 | |
| `SSL_CIPHER_standard_name` | a name | null, then `SSL_CIPHER_get_name` | |
| `SSL_get_version` | `TLSv1.3`, `TLSv1.2`, `unknown` | | |
| `SSL_SESSION_get_id` | 0 to 32 bytes | | |
| `SSL_pending` | the rest of the record, or 0 | | |
| `ERR_get_error` | after a fatal error none, one, two, three or twelve entries; a success may leave one | | |

Not given, and why:

- `WANT_CONNECT`, `WANT_ACCEPT`: only with connect or accept BIOs.
- `WANT_X509_LOOKUP`, `WANT_CLIENT_HELLO_CB`, `WANT_RETRY_VERIFY`: only with callbacks.
- `WANT_ASYNC`, `WANT_ASYNC_JOB`: only with `SSL_MODE_ASYNC`.
- A null from `SSL_get_session` or `SSL_get_current_cipher` after a handshake: there is a session.
- A failing `SSL_free`, `BIO_free`, setter returning nothing or `ERR_error_string_n`: none is
  documented to fail.

A verify result other than 0 after a successful handshake, and a null peer certificate, go beyond
what `SSL_VERIFY_PEER` allows. They test our own second check.

## The transport's answers

The driver's `Socket` fails any call the client makes on it: `read`, `write` and `flush` of its
streams, `shutdownInput`, `shutdownOutput`, `close`, `getInputStream`, `getOutputStream`,
`isConnected`, `isClosed`, `getPort` and `getInetAddress`. The fail-once pass gives each call, at
each place it is made, an `IOException`, a `SocketTimeoutException` and an
`IllegalStateException`; the last four declare no `IOException` and get only the last. `connect`
is only ever called on the library's own socket, which the fixture `TlsFailures` covers.

## The rules

The stand-in aborts on:

- a handle used after it was freed, freed twice, or not freed at exit (the one cached context of
  each side excepted);
- a call on a handle while another thread is in one;
- any call between a failed I/O call and its `SSL_get_error`;
- an I/O call without an empty error queue cleared for it;
- an I/O call after a fatal error;
- `SSL_write_ex` repeated with other arguments, made after `SSL_shutdown`, or made again after it
  answered `ZERO_RETURN`;
- another I/O call while a write waits on `WANT_WRITE`;
- data read or written before the certificate, the verify result and the name were asked for;
- settings of the context or the connection that do not check the peer;
- `SSL_accept` on a client's context or before `SSL_certs_clear`, and `SSL_connect` on a
  server's;
- 200,000 calls in one sequence, or 20 s in one sequence.

The driver's model adds:

- only `IOException`s reach the program, and the unchecked exceptions its transport threw;
- `getSession` never returns null, and never throws;
- after `close` the socket and its streams refuse everything but `getSession`, `close` and `flush`,
  which returns as on a plain socket, so that a wrapper can be closed after its socket;
- a socket closes itself only when a handshake fails, and then frees what `close` frees;
- `shutdownOutput` before a handshake sends no close_notify, calls nothing of the library's, and
  leaves no handshake to be made;
- `close` throws no IOException, of close_notify or of the transport, and what is unchecked as it is,
  as a JVM's does; none returns without having asked the library's own `autoClose` transport to close;
- in the fixed cases, each method beside each one that can wait in the transport, before and after the
  handshake, under TLS 1.3 and an older protocol, with the socket's monitor free or held: both return,
  `close` without the transport being let go, and only a shut direction or socket, or a refused second
  handshake, makes one throw;
- an operation that threw is tried again at once (fail-once), and the same rules judge it;
- a failure of the library leaves its error queue empty;
- bytes read are the peer's bytes, in order; a failed read leaves the array alone;
- bytes sent are the program's, in order, and a write that returns has sent all of them;
- -1 only after the library said the peer ended, or after `shutdownInput`;
- a connection that failed is not used again; a read that timed out is no failure;
- a failure of a call is reported by that operation, or by the next one where data was already
  read;
- no operation fails without a cause;
- input is not awaited while the library's output is unsent, nor while the library already holds
  what the waiting thread needs;
- under TLS 1.2 the peer's close_notify ends the output, so a later write is refused;
- `close` and `shutdownOutput` send `close_notify` on a healthy connection after a handshake, except `close` when
  `SSL_shutdown` asks for input, which it does not read;
- a `close` in another thread ends an operation with `SocketException`;
- after `close` no handle is left, and a dropped socket gives its handles back.

## What it cannot show

- Anything OpenSSL itself does, including whether it ever gives some of these answers.
- A second OS thread: Java runs on one, so the check for two calls at once never fires.
- Memory of the Java side freed while the library holds it, except where the content changes.
- Real sockets: split, short and refused writes of the kernel, signals. Only the dropped socket of
  the library's own (every 4096th seed) uses one.
- `LibraryChoice` and the version check (`TlsAnswers` and `library-stub.c` cover them).
- Failures in making the default context (`TlsAnswers`), and running out of memory.

## Changes to our own code that a test must notice

`mutations.toml` lists one change to the client's source each: the old text, the new one, and
`noticed-by` (the first test that failed with it) or `reason` (why no program can see it).
`mutation_sites.py` walks every statement of the files it names and says which changes each needs:
a condition and each operand of `&&` and `||` made true and false, an order comparison moved by one,
a statement, `throw`, `return`, `break`, `synchronized` or `volatile` left out, a value the library
returned replaced by a success, a flag or a bound of `Math.min`/`max` left out, a `true` or `false`
turned around. In `TlsSettings.java` it also misreads each setting name it looks up and turns
around each value that is accepted. Options given their opposite and constants off by one are
written by hand, as are the changes to what `TlsContext` asks `TlsSettings` and does with the
answer. It does
not walk the bound handles and one-line wrappers of `OpenSsl.java`; their calls are walked.

```sh
cargo build --release -p brolgac -p brolga-rt
cargo build --release -p brolgac --example link_with_library
tests/tls/mutate.py --jobs 8 --record      # every entry
tests/tls/mutate.py --jobs 8 --all         # also the entries with a reason against every test
tests/tls/mutate.py --only 'TlsSocket\.'    # the entries whose name matches
tests/tls/mutate.py --check                # the list still fits the sources; builds nothing
tests/tls/mutate.py --sync                 # entries for what the sources have gained
```

An entry with a `reason` is tried against the stand-in, `TlsAnswers` and `TlsSettingsNames`
only, unless `--all` is given: it would otherwise run every test to its end. Run `--all` after a change to the tests or
to the code an entry's reason speaks of.

A change whose program does not build ends the run with status 2 and no verdict. Give the entry
another replacement, or, where `javac` refuses it, that as its reason.

The differential test runs `--check`, so an edit to the client fails it until the list follows.

The list has 1,688 changes: a test notices 1,482, `javac` refuses 25, and 181 have a reason. A run
with `--jobs 8` in eight parts (`--part`) took about three hours on a shared 32-core machine.

A change counts as noticed only when a test fails twice with it, since loopback tests can fail on
their own when ports run out: the runner waits while too many connections are in `TIME_WAIT`, and
its peers reset a connection once the client has ended it. A constant of `TlsConstants.java` is
compiled with the classes that read it, because `javac` copies it into them.

## Settings

`settings-cases.json` lists each setting the differential tests give a program and what comes of
it: the refused and accepted ones, the values of `jdk.tls.client.protocols` and the OpenSSL
configurations of the floor. `io/tls.rs` and `mutate.py` read the same file. A setting is read
once, at the first use, so each case is a run of its own; `TlsSettingsNames` hands the check its
own lookups and walks every name in one run.

## Which certificates are accepted

A server is named by the subject alternative names alone (RFC 9525, section 2). `TlsCommonName`
asks for certificates that have the host in the common name, through `SSLSocket`, `HttpClient`, an
`https` URL, with a verifier and through a proxy tunnel, against `common-name-server.py`.

In the x509-limbo sample, `webpki::san::no-san` and `bettertls::nameconstraints::tc736` are refused
because only their common name has the host. `tc5194` is accepted: its peer is named by an IP
address, and the chain's DNS name constraints aren't applied to the common name, which names no
server (RFC 5280, section 4.2.1.10).

```sh
tests/tls/limbo.py run limbo.json --brolgac PATH --out keyed.json
tests/tls/limbo.py run limbo.json --brolgac PATH --peer unsigned --out unsigned.json
tests/tls/limbo.py sample limbo.json --results keyed.json unsigned.json --out tests/tls/limbo-sample.json
```

`limbo.json` is [x509-limbo](https://github.com/C2SP/x509-limbo) at commit `815c1fbd`
(Apache-2.0), 9,810 cases. It is not checked in: `just online-checks --only x509-limbo` puts it
in the corpus cache and checks its SHA-256 (`limbo.py`), and `X509_LIMBO` names another copy.
`TlsLimbo.java` makes one handshake a case,
compiled, one process for the cases that share their roots. The roots are `SSL_CERT_FILE`.
`clock.c`, preloaded, stops the wall clock at the case's time; a case that names none gets
2026-01-19 17:26 UTC. `run --jvm` also asks the JVM, with the roots in a trust store, and writes
its answers to the `--out` file. They stay out of the repository.

The `keyed` peer is a real server with the case's key. Most cases ship none, so the `unsigned`
peer sends the certificates in a TLS 1.2 flight of its own with a signature of nothing: a client
that accepts the chain and the name goes on to refuse the signature. On the 209 cases with a key
both peers give the same verdicts when the keyed one speaks TLS 1.2 (`--tls12`),
apart from ML-DSA and DSA leaf keys, which TLS 1.2 here cannot carry, and two certificates the
keyed peer cannot load. CRLs, client certificates and a maximum chain depth are not given to the
client, which has no setting for them.

`limbo-sample.json` holds the ids of 80 cases, the result the collection expects of each and the
verdict `limbo.py sample` recorded. A case without a key runs against the `unsigned` peer. The
differential test runs `limbo.py check` on it: the compiled program answers as recorded. The
ML-DSA cases are left out under an OpenSSL older than 3.5. The verdicts are those of OpenSSL
3.5.5. Homebrew 4.1.1 accepts the exact `notAfter` second, matching the collection.
Two refusal messages also differ. The check compares the recorded answers separately for
that build. On macOS the client gets the test clock and loopback resolver through Darwin
interposition. Python's own OpenSSL can differ from the client's.

## The alert of a refused or broken connection

`TlsAlerts.java` ends a handshake in each way this side can, against the peers of `alerts.py`,
compiled, at TLS 1.2 and 1.3. In the `after-` cases the handshake completes and the
server then sends a record that no key made, one too long or of an unknown type, a fatal alert, or
ends its stream; the client reads and writes, or a read fails while a writer waits. `alerts.json` holds what the program got and what
its peer saw; `alerts.py --record` writes it, with OpenSSL 3.5.5. `alerts.py --classes DIR --jvm
OUT.json` also asks the JVM and writes its answers to that file, which stays out of the
repository. An alert never makes a call wait, so one that finds no room is dropped, and how soon
a peer makes room is its own matter: the run that is compared has `alerts-full.c` preloaded with
`-DROOM`, where an alert always finds room. The program also runs with it as a socket that never has
room for an alert: it must get the same exceptions and not wait. A peer that has sent a fatal alert or ended its stream
must get nothing more. The differential test
`tls_peers_get_the_alert_of_every_handshake_this_side_refuses` runs it.

## Every byte

`TlsBytes.java` layers the client over a socket that delivers the peer's bytes split at a
position, one at a time or joined, or resets the stream after a byte count, on the JVM
and compiled, TLS 1.3 and 1.2. `TlsBytesRules` in the same file ends the stream after a byte
count, compiled only. `socketio.c` moves a few bytes a call and sends signals during
`connect`, the handshake, reads, writes and `close`, compiled only. The differential test takes
the first positions, those around each record's edge and every 61st; every position:

```sh
TLS_BYTES=all cargo test -p brolgac --test differential -- io::tls::tls_keeps
```

## No memory for OpenSSL

`TlsLowMemory.java` connects to the peers of `servers.py` while one allocation of OpenSSL fails, or
every one from there on. `low-memory.c` makes them fail through `CRYPTO_set_mem_functions`. The
connection must give the whole answer or an exception, a peer that is refused must stay refused, and
the next connection must work. The library's own set-up is not part of it, and a chain with an
unknown root is tried with OpenSSL 3.5 and later only. Compiled only.

## Seeded real-socket sequences

`TlsSequences.java` drives one client socket, and `sequences.py` is its peer on the same machine,
TLS 1.2 and 1.3, bound and connected to 127.0.0.1. Over a plain control connection the client
sends the peer one command a line (listen, handshake, send, send a part of a record, receive,
close_notify, read to the end, drop, reset), so the order of the two sides is the plan's. The peer
keeps the protocol: it sends no malformed record, and it reports every `ssl.SSLError` of its own
as a failure, a missing close_notify excepted.

```sh
python3 -B tests/tls/sequences.py --seed 1 --count 400
python3 -B tests/tls/sequences.py --minutes 20 --jobs 6
python3 -B tests/tls/sequences.py --survey jvm --count 4200 --jobs 6
python3 -B tests/tls/sequences.py --replay 42
python3 -B tests/tls/sequences.py --shrink 42
```

`--out DIR` keeps the compiled driver, classes and certificates; `--stdlib DIR` uses a library
already built. `--classes DIR --program COMMAND ...` compares a built program with the JVM.

A seed's remainder by 20 picks the family. The seed also picks the TLS version, how the socket is
made (two `createSocket` forms, layered with either `autoClose` where nothing has to be woken,
`connect` with and without a limit), sizes, the number of writes and of threads.

| Remainder | Family | What happens |
| --- | --- | --- |
| 0 | `ordered` | The handshake started by `startHandshake`, `getSession`, a read or a write; reads and writes at an offset, `flush`; then output shut first, or the peer's end first, or `shutdownInput` before close_notify. Or `shutdownOutput` as the first call, and every call after it, with nothing sent |
| 1 | `mid-data-limit` | A read's time limit runs out with part of a record there; the rest follows |
| 2 | `close-readers` | One to four blocked readers, and `close` |
| 3 | `close-handshake` | A handshake started by one of four calls, the peer silent, and `close` |
| 4 | `close-writers` | One to four writers against full buffers, and `close` with zero linger |
| 5 | `peer-ends-first` | The peer sends close_notify; the client writes on under TLS 1.3 and is refused under 1.2 |
| 6 | `read-beside-write` | A writer beside a blocked reader, or a reader beside a blocked writer; every byte checked both ways |
| 7 | `two-readers` | Their reads, merged, are the peer's bytes, each once |
| 8 | `two-writers` | Each writer's bytes arrive in order, each `write` in one piece |
| 9 | `two-closes` | Two threads close, idle or beside a blocked reader or writer |
| 10 | `shutout-beside-write` | `shutdownOutput` beside one large write, or a writer that goes on for 64 MiB |
| 11 | `shutout-beside-close` | `shutdownOutput` and `close`, idle or behind a blocked writer |
| 12 | `shutin-beside-read` | `shutdownInput` beside a blocked read |
| 13 | `shutin-beside-close` | `shutdownInput` and `close`, with or without a blocked reader |
| 14 | `two-handshakes` | Two calls start the handshake while the peer waits, and it finishes or fails; or `shutdownOutput` beside one |
| 15 | `peer-drops` | The peer closes or resets without close_notify, also within a record, under a read or before writes |
| 16 | `handshake-fails` | A time limit runs out while the peer is silent, or the peer closes, resets or sends an alert; then whether the socket is closed |
| 17 | `after-close` | Every call on the socket and its streams after `close` |
| 18 | `connect-limit` | `connect` to a listener whose queue is full |
| 19 | `available` | `available` after one byte of a record, and after the rest |

`connect-limit` does not rest on chance on Linux, which drops a SYN for a full queue. The peer
first proves it with a connection of its own, and fails the plan on a machine that lets it in.
The differential test omits just this family on macOS, where a zero backlog can admit the next
connection and a full queue can reset it instead of timing out.

### What is compared, and what is allowed

Each seed prints one line, and the two runtimes' lines are compared pair by pair, so the first seed
that differs is the one replayed and shrunk. Where the schedule may choose a result, the line does
not have it, and the result has to be in a set. `--survey jvm` runs the JVM alone with every result
allowed and counts them. Over seeds 1 to 4200 and 5000 to 9199 it gave:

| Call | The JVM gave | Allowed |
| --- | --- | --- |
| A blocked read at a local `close`, alone or beside a second one | `SocketException`; -1 for 10 of about 1,170 on a loaded machine | `SocketException`, `SSLException`; -1 for the JVM's run alone |
| A write at a local `close` | `SocketException` | that and `SSLException` |
| A handshake, read or write that has to make the handshake, at a local `close` | `SocketException`, `SSLException` | those |
| `getSession` at a `close` during its handshake | the invalid session | that |
| A read beside `shutdownInput` | -1 | -1 |
| `shutdownInput` beside that read | `SSLException` | `SSLException` |
| `shutdownInput` beside `close` | `SSLException`, `SocketException`, a return | those |
| The read beside them | -1, `SocketException` | those |
| `shutdownOutput` beside `close` | a return | a return, `SocketException` |
| `shutdownOutput` beside a write | a return | a return |
| One large write beside it | all written | all written |
| A writer that goes on beside it | `SocketException`; all written for the JVM's run alone on a loaded machine | `SocketException`, and all written for the JVM's run alone |
| The second of two readers after the peer's close_notify | -1, `SocketException` | those |
| A write after the peer dropped | `SocketException` | `SocketException` |
| A read at a reset | `SocketException` | `SocketException` |
| A read at a close without close_notify, also within a record | -1 | -1, `SSLException` (the status page's refusal of a truncated stream) |

So no write returns because of a local `close`, and no read of ours returns -1 because of one,
except where `shutdownInput` ran beside it. The JVM's run gets `-Dtls.oracle=true`; ours never gave
-1 there, and allowing it would pass a `read` that ends quietly on `close`. A handshake with a silent peer never returns normally. After a write beside
`shutdownOutput` returned, the peer has every byte and the close_notify.

A JVM's writer lock is not fair, and its `shutdownOutput` can wait for the whole of a writer's
64 MiB, so its run alone may give that. The peer refuses more than 256 MiB from a client, so that
a writer that is never stopped cannot take the machine's memory.

A thread that is to be woken is blocked first. A writer is, once its count of writes has stood
still while the peer does not read; a handshake's ClientHello has reached the peer. For a read
nothing outside can tell, so the client pauses, waits until the call's thread is `WAITING` or
`TIMED_WAITING`, and counts how often the call had begun and not ended; a run of 20 or more such
calls with none fails. With the pause alone, a loaded machine ran a JVM's read after the `close`
now and then, and that read returns -1.

### What the plans do not compare

| Where the library and the JVM differ | What the plans do |
| --- | --- |
| After the peer's close_notify the JVM can report `isInputShutdown()`, and after a failure of a layered socket with `autoClose` false both flags; ours stay false | Do not ask |
| After `close`, `read`, `available`, `shutdownInput` and `shutdownOutput` mostly answer on the JVM; ours throw `SocketException` | Allow either |
| A `startHandshake` that begins after the handshake is done returns on the JVM; ours throws `SSLException` | Never make one, except beside the first |
| A read after a failed handshake throws `SSLException` on the JVM, `SocketException` on ours | Do not read then |
| Under TLS 1.2 a JVM can take a `startHandshake` that comes second beside the first for a renegotiation | Do not make it second there, unless the handshake fails |

### Limits, shrinking and faults

Every wait has a limit of 60 s, and a plan 120 s, so only a hang reaches one. A failed plan closes
its socket, which wakes its threads, and joins them. Native handle leaks are checked by the TLS
LSan configuration in sanitizer runs.

Shrinking keeps the failure's signature while it leaves writes out and reduces size, writes and
threads. It prints the replay arguments; `--drop MASK --size N --turns N --threads N` apply them.

`sequence-faults.py --built DIR --release DIR --results FILE` changes `TlsSocket.java` in a copy of
the library, one fault at a time, searches 200 seeds and confirms the failing one twice. `DIR` of
`--built` is an `--out` folder. A fault that survives is a gap, and the run fails. Set
`TLS_PATIENCE=10000` (milliseconds) so that a fault that hangs is found sooner.

The differential test `tls_seeded_socket_sequences_match_the_jvm` runs seeds 1 to 160 in all three
kinds of build, and 40 under GC stress or AddressSanitizer. These are families of sequences:
arbitrary interleavings and arbitrary lists of operations are not searched.

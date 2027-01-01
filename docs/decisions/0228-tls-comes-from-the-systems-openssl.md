# 0228: TLS comes from the system's OpenSSL

- Status: adopted by the owner on 2026-12-25
- Date: 2026-12-25
- Amended: 2026-12-31, OpenSSL from Homebrew on macOS (#1179); 2026-12-28, `https` through `URL`; 2026-12-26, the settings that are refused, the least versions and how a connection ends
- Issue: #798

## Decision

- **The library calls the OpenSSL installed on the machine.** It loads `libssl` and `libcrypto` when a program first uses TLS. A program that can't reach TLS doesn't change.
- **The binding is library Java code** on `java.lang.foreign`. The runtime's linked dependencies stay `libc` and `libm`.
- **OpenSSL never touches a socket.** It reads and writes memory buffers, and our sockets move the bytes, so a thread that waits parks as in decision 0182.
- **The binding uses no callbacks from C.** They work only on x86-64 and can't switch threads (decision 0202).
- **OpenSSL 3 and 4 are accepted** (`libssl.so.3`, `libssl.so.4`), from 3.0 on. Where a machine has both, the program loads the newest major version we accept.
- **3.0 is accepted although its upstream support ended** in September 2026. Keeping an installed copy patched is the distribution's job.
- **A missing or unusable OpenSSL is an exception** that names the library. Nothing weaker takes its place.
- **OpenSSL checks the certificate chain and the host name.** Both checks are always on for the default context.
- **A certificate names its server only in the subject alternative names** (decided by the owner on 2026-12-28). RFC 9525, section 2, and RFC 9110, section 4.3.4, forbid a client to use the common name. So name constraints aren't applied to the common name either.
- **Trusted roots are OpenSSL's defaults** for the machine, which `SSL_CERT_FILE` and `SSL_CERT_DIR` can change.
- **TLS 1.2 and security level 2 are the least,** whatever `openssl.cnf` says, and a stricter `openssl.cnf` counts.
- **A JDK setting that we don't follow is never ignored in silence** (decided by the owner on 2026-12-26). A JSSE or PKI property that could make a connection stricter, choose whom to trust or say who the program is, fails the first use of TLS with an `SSLException` that names it. One that only allows more than we do, or tunes speed, memory or output, is ignored, and the status page lists it. `jdk.tls.client.protocols` is followed for TLS 1.2 and 1.3. Settings are read once, at the first use.
- **A client checks the identity the program gave.** That is a name an address was made with, and never one that a reverse lookup found.
- **Only OpenSSL's major version is checked.**
- **On macOS the library comes from Homebrew** (decided by the owner on 2026-12-30, #1179). The user runs `brew install openssl@4` on the machine that runs the program.
  - The program loads the two libraries by their full paths under `/opt/homebrew/opt/openssl@4/lib`. It uses `openssl@3` only when `openssl@4` isn't there at all. A broken installation is an error and never leads to the older version.
  - A program that runs as root or with changed user or group IDs refuses to load them. An ordinary user can write to Homebrew's folder, and could otherwise run code with the rights of that program.
  - Trusted roots are the ones of Homebrew's OpenSSL. A certificate marked "Never Trust" in Keychain can still be accepted.
- **How a connection ends:**
  - When the TLS client itself reads from the socket or writes to it and that fails, the connection is over. A read that only ran into its time limit doesn't end it.
  - When the program changes a setting of the socket and that fails, the connection goes on.
  - A handshake is complete when its last bytes are sent.
  - A read that has bytes returns them, even when a write after it failed.
  - After the program has closed its output, nothing more is sent, even if OpenSSL still has something to send.
  - A socket that the program supplied is closed only by `close()`.
- **`HttpsURLConnection` has three rules of its own.** It follows `https.protocols` for TLSv1.2 and TLSv1.3. It ends a request with an `SSLException` while `https.cipherSuites` names suites. It asks a program's `HostnameVerifier` only after the certificate chain was accepted.
- **`close()` does not read,** so where OpenSSL asks for input first it sends no `close_notify`. A second `close()` may cut the first one's notification short. A closed socket's streams refuse, which can differ from a JVM's.
- **The first version is a client with the default settings:** `https` in `HttpClient` (#797), and the default `SSLSocketFactory`. `SSLContext.init` stays a build error until it works for every trust manager (principle 15). Server-side TLS comes later.

## Context

A server can leave TLS to a proxy, but a client can't. The JDK brings its own TLS code and root certificates. A compiled program has neither, so they have to come from somewhere.

| Source | How a security fix reaches a built program | Main problem |
| --- | --- | --- |
| System OpenSSL | The system updates it and the program restarts | The machine must have it |
| C or Rust library linked in | We release, and every user rebuilds | Its security fixes become our job |
| Bouncy Castle built in | We release, and every user rebuilds | Table-based AES, below |
| Our own Java | We release, and every user rebuilds | We would write a TLS implementation |

## Evidence

- The 22 OpenSSL functions that a client needs were looked up in the export lists of 3.0.0, 3.5.0 and 4.0.0. All three have all of them.
- A minimum above 3.0 would shut out current systems. On 2026-12-25 Ubuntu 24.04 had 3.0.13 with its own patches, Debian 12 had 3.0.22, Debian 13 had 3.5.10 and Debian unstable had 3.6.5. None had 4.0.
- TeaVM has no `javax.net` or `javax.crypto` class at the pinned commit `96bc6bd`.
- Bouncy Castle's `AESEngine`, which its lightweight TLS code uses, looks up tables at positions that depend on the key. Other code on the same CPU can sometimes recover a key from that.
- Our optimizer makes no promise that code takes the same time for every secret.
- `libssl.so.3` and `libcrypto.so.3` take 7.2 MB on Ubuntu x86-64.
- When this was decided nothing had been timed and no binding written. The choice between the system's copy and a linked one rests on reasoning about who ships security fixes.

Measured on 2026-12-26 and 27, with the binding written:

- `tests/tls/standin.py` puts a library of our own in OpenSSL's place. It answers each call with any result that OpenSSL's documentation allows and aborts on a call that the documentation forbids. In two runs of 24 hours on four cores it tried 6.2 billion random sequences with 331 billion calls. None failed. The code that sends an alert after a failure was added while it ran, so it is not covered.

## What is given up

- **One-file deployment.** An empty container image needs the two libraries and a root certificate file.
- **macOS without an install.** Users install OpenSSL with Homebrew, and restart a program that didn't find it. The other way was Apple's own TLS. Its current interface can't work on our sockets, and the older one lacks TLS 1.3 (Apple's technical note TN3151, comparison in #1179).
- **Settings in Keychain.** OpenSSL doesn't read them on macOS.
- **Settings that deployments use.** A program started with `-Djavax.net.ssl.trustStore=…` in `JAVA_TOOL_OPTIONS`, which is common in containers, fails at its first use of TLS until we follow that setting.
- **OpenJDK's list of roots.** The machine's list can differ, so a server can be trusted on one and refused on the other. The status page has to list this once the client exists.

## For a program that must carry its own TLS

Bouncy Castle's `bctls` jar with its lightweight API, over our sockets.

**It works since 0.3.** Four JDK classes were missing when this was decided (#127, #803). On 2026-12-27 two small clients on Bouncy Castle 1.87 were built and run against `openssl s_server`, natively and on OpenJDK 25. One pins a certificate and the other verifies a chain and the host name. Both connected with TLS 1.2 and 1.3, and both refused a wrong pin, an untrusted root and a certificate for another host.

The programs are 16.4 and 17.2 MB. They aren't part of the test battery of #849.

With that API **the program has to check the server's certificate itself**. A program that skips the check still connects, to any server. The table-based AES above applies too.

## What would reopen it

- Static binaries, which can't load the system's copy.
- A target that has no OpenSSL and where users can't add one.
- Bouncy Castle or a Java library whose ciphers use the CPU's AES instructions here.

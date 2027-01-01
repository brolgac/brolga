# 0280: An HTTPS server without a key refuses every client

- Status: adopted
- Date: 2026-12-31
- Issue: #1243

## Decision

An HTTPS server needs a key and a certificate to prove who it is. brolga has no way to load them yet (#1103). But libraries such as Jex contain the call that creates an `HttpsServer` in every program, also in those that only use HTTP. So that these programs build:

- **`HttpsServer.create` and `HttpServerProvider.createHttpsServer` build.** The server starts, stops and keeps its contexts like an `HttpServer`. It answers each client with the alert that a server without a key sends on OpenJDK, and closes the connection. No handler ever runs.
- **If the program was started with a key in `javax.net.ssl.keyStore`, the server throws** an `UnsupportedOperationException` that names the property. On OpenJDK this server would work, so refusing every client without a word would be misleading. The same holds for `keyStoreType` and `keyStoreProvider`.
- **Anonymous cipher suites and those that don't encrypt are not supported.** With an anonymous suite the server never proves who it is. OpenJDK turns both kinds off by default, but a program can turn them on by changing the security property `jdk.tls.disabledAlgorithms`.

## Evidence

- The fixtures `HttpsServerRefusals` and `HttpsServerApi` compare the answers with OpenJDK 25: 152 lines for the first bytes a client can send, and the calls a program can make.
- Which suites an implementation supports is its own choice. `SSLEngine.setEnabledCipherSuites` only asks that each suite is among the supported ones.
- `no_program_can_give_a_tls_server_a_key` lists the other ways to a key. Each of them is reported when the program is built.

## What is given up

- A server that works on OpenJDK with an anonymous suite refuses every client here. Use a certificate instead, which can be self-signed, once #1103 is done.
- A program that forgets the key learns it only when the first client is refused, as on OpenJDK.

## What would reopen it

- #1103: with a key, the server answers.
- A real program that needs an anonymous suite.

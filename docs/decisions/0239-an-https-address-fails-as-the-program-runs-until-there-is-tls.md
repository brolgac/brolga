# 0239: An `https` address fails as the program runs until there is TLS

- Status: superseded by 0228 on 2026-12-28, when `https` came (issue 798)
- Date: 2026-12-26

**`HttpClient` and `URL` now reach `https` addresses over TLS** (decision 0228), so the exception below no longer happens. Its fixtures and probes gave way to the `Https` fixtures. The rest is the record as it was.

## Decision

`HttpClient` reaches `http` addresses only, because the library has no TLS yet (issue 798). A program that asks it for an `https` address builds. `send` then throws an `IOException` with the message "https is not supported yet", and the future of `sendAsync` fails with the same exception. This also holds behind a proxy and when an `http` address redirects to `https`.

Design principle 15 asks that a call is supported for every argument or not at all. The owner agreed to this exception. It ends when TLS lands, and then every address behaves as the documentation says.

## Evidence

The address is an ordinary string, often read from a file or sent by a server as a redirect, so the compiler can't tell which programs need TLS. Refusing the whole client would leave programs without it that only talk to `http` addresses, such as services behind a proxy.

The fixture `HttpClientHttps` asks for an `https` address in each way there is: `send`, `sendAsync`, behind a proxy and after a redirect. The probe of the same name keeps the row on the status page until it stops failing.

## What is given up

A program that needs `https` builds without a word and fails at its first such request. The status page and `--explain HttpClient` say so.

## What would reopen it

TLS in the library, which replaces this record. If TLS is given up, the choice between the exception and refusing the client comes back.

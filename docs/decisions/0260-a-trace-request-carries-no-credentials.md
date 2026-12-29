# 0260: A TRACE request carries no credentials

- Status: adopted
- Date: 2026-12-28
- Issue: #1024

## Decision

An HTTP server answers a `TRACE` request by sending the request back, with its header fields. So a login or cookie in the request comes back as readable text in the answer.

`HttpClient` and `URL` connections therefore leave these fields out of every `TRACE` request: `Authorization`, `Proxy-Authorization`, `Cookie` and `Cookie2`.

- It makes no difference where they come from: the program, its cookie handler or its authenticator.
- The cookie handler isn't asked for cookies, and the authenticator isn't asked for a login. The program gets an answer with status 401 or 407 as it is.
- A login for a proxy still goes with the `CONNECT` request that opens a tunnel, because the proxy reads that one and doesn't send it back.

RFC 9110, section 9.3.8, asks for this: "A client MUST NOT generate fields in a TRACE request containing sensitive data that might be disclosed by the response."

## Evidence

`no_trace_request_carries_a_credential` sends `TRACE` requests with each of the fields from each source, with both clients, and looks at what the server received. It fails without the change.

## What is given up

- A `TRACE` request can't pass a proxy or a server that asks for a login.
- Other fields can hold secrets too, such as an API key under a name of its own. They are sent, because the client can't know which ones are secret.

## What would reopen it

A program that needs to trace requests through a proxy with a login.

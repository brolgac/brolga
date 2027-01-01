# TLS

The default socket factory has client sockets backed by the machine's OpenSSL 3 or 4. It always checks the certificate chain and the expected DNS name or IP address. [A table](../tls.md) lists what it supports and refuses.

## The expected name or address

- `createSocket` with a `String`, and the layered overload, check that text: an IP literal as an address, anything else as a DNS name.
- `createSocket` with an `InetAddress`, and the layered overload with a null host, check its IP address, also where the address was made with a name. This can differ from a JVM's.
- `connect` checks the name the address was made with, as by `getByName("example.com")` or `new InetSocketAddress("example.com", 443)`. An address made without a name is checked by its IP address, also after `getHostName()` has looked one up.
- An empty or non-ASCII name is refused. So is a name with an underscore or other character that is not a letter, a digit, a hyphen or a dot, with a hyphen at either end of a label, with an empty label, or with a label over 63 or a whole over 253 characters.
- A certificate names its server in its subject alternative names. The Common Name isn't looked at, so a certificate that has the host there alone is refused (RFC 9525, section 2; RFC 9110, section 4.3.4). The name constraints of the chain aren't applied to the Common Name either, because it names no server: RFC 5280, section 4.2.1.10, applies DNS constraints to names in the subject alternative names.

## The certificate chain

The machine's OpenSSL judges the chain, so a verdict can differ from a JVM's. A chain has to end at a trusted certificate that is self-signed. An expired trusted root is refused. At the exact `notAfter` second, OpenSSL 3.5.5 refused the test chain and Homebrew 4.1.1 accepted it. Homebrew 4.1.1 refused the same chain a second later. Some chains that have a second path are refused.

A stream that ends without TLS `close_notify` is an exception, also after application data (RFC 8446, 6.1).

## What comes from the machine

Root certificates, algorithm policy and the library itself come from the machine. In an ordinary process the environment changes them: `SSL_CERT_FILE` and `SSL_CERT_DIR` name other roots, `OPENSSL_CONF` another configuration, and `LD_LIBRARY_PATH` another library. OpenSSL's documentation says these are usually not consulted by a set-user-ID program. Set them before the first TLS use; the default settings are read once.

The library is `libssl.so.4`, or `libssl.so.3` where 4 is absent, with its `libcrypto`. Only the major version is checked, so a `libssl` and a `libcrypto` of different minor versions are not refused. A missing or unusable library raises an exception naming it.

## Closing

Dropping a socket made over your own `Socket` without closing it leaves yours open. A `close()` can wait while it writes the end-of-TLS notification to a peer that has stopped reading; a second `close()` from another thread ends the wait, except with `autoClose` false, where your socket is not closed.

Ending that wait has a cost. Two threads that close one socket at about the same time may do the same without any peer having stopped reading: the second `close()` ends the first one's write, and the peer then sees a cut connection in place of a clean end. Where only one thread closes, this can't happen.

`close()` does not read. Where OpenSSL asks for input before it can queue the end-of-TLS notification, `close()` sends none, and the peer sees a cut connection. `shutdownOutput()` does read, and sends it.

After `close()`, a stream kept from before refuses to read, skip, report what is available, write or flush; a read or write of no bytes still succeeds. These answers can differ from a JVM's.

## Failures of the socket underneath

A call the TLS socket makes for itself on your socket or its streams (`read`, `write`, `flush`, `isConnected`, `shutdownInput`, `shutdownOutput`, `close`) ends the connection for good when it throws, and asking again throws. The one exception is a read that timed out, which may be tried again. A failed `close()` leaves the TLS socket closed, and the next `close()` closes yours again. A call that is only passed on, such as `setSoTimeout` or `setTcpNoDelay`, throws to you and leaves the connection as it was.

TLS here is a client with the default settings, with [Homebrew installation and trust rules](../tls.md#the-library) on Apple silicon macOS. Configurable contexts and trust managers, server sockets and certificate/session introspection beyond the shipped metadata are missing. Session resumption is not implemented. The consumed-input factory overload is server-side and throws `UnsupportedOperationException`.

There is no equivalent default-factory example for an arbitrary trust manager or a server: replacing either with a default client would change its behavior. Such programs currently need a JVM. See [decision 0228](../decisions/0228-tls-comes-from-the-systems-openssl.md) for the system-library choice.

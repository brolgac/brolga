package brolga.internal.httpclient;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.util.List;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import brolga.internal.tls.TlsControl;
import brolga.internal.tls.TlsSocketFactory;

/**
 * Puts TLS on a new connection. When it returns, the chain was accepted and the server named
 * {@code host}, or a verifier of the program's accepted it; no request byte went before. A socket
 * of the program's own factory makes no check that is relied on for its name.
 */
final class Secure {
    static final SSLSocketFactory ORDINARY = new TlsSocketFactory();

    private Secure() {}

    /** Whether {@code factory} is the library's own, whose sockets check the name themselves. */
    static boolean ordinary(SSLSocketFactory factory) {
        return factory instanceof TlsSocketFactory;
    }

    static String bare(String host) {
        return host.startsWith("[") ? host.substring(1, host.length() - 1) : host;
    }

    /**
     * Over the connection's socket, which is connected to the server or is a tunnel to it.
     * {@code verifier} is null unless the program set one, and {@code versions} unless it named
     * protocols.
     */
    static void layer(Connection connection, SSLSocketFactory factory, String host, int port,
            HostnameVerifier verifier, Versions versions) throws IOException {
        SSLSocket tls = encrypted(
                factory.createSocket(connection.socket(), bare(host), port, true));
        check(connection, tls, true, bare(host), !ordinary(factory), verifier, versions);
    }

    /** As a program's factory is asked for a connection that goes directly. */
    static SSLSocket connect(Connection connection, SSLSocketFactory factory,
            InetAddress address, String host, int port, int timeout, int readLimit)
            throws IOException {
        Socket made = factory.createSocket();
        SSLSocket tls = null;
        try {
            if (made instanceof SSLSocket own) {
                // Held by the connection from here, so that disconnect ends it.
                connection.secure(own, false);
                tls = own;
            }
            made.connect(new InetSocketAddress(address, port), timeout);
            made.setSoTimeout(readLimit);
            if (tls == null) {
                tls = encrypted(factory.createSocket(made, bare(host), port, true));
            }
        } catch (Throwable failed) {
            made.close();
            throw failed;
        }
        return tls;
    }

    /** Shakes hands and checks the name, after {@link #connect}. */
    static void checkOwn(Connection connection, SSLSocket tls, String host,
            HostnameVerifier verifier, Versions versions) throws IOException {
        check(connection, tls, false, bare(host), true, verifier, versions);
    }

    private static SSLSocket encrypted(Socket made) throws IOException {
        if (made instanceof SSLSocket tls) {
            return tls;
        }
        if (made != null) {
            made.close();
        }
        throw new IOException("The socket factory returned no TLS socket");
    }

    private static void check(Connection connection, SSLSocket tls, boolean layered, String host,
            boolean programs, HostnameVerifier verifier, Versions versions) throws IOException {
        connection.secure(tls, layered);
        boolean done = false;
        if (versions != null) {
            tell(tls, versions);
        }
        if (tls instanceof TlsControl control) {
            // A factory may hand out a socket that has shaken hands, its name checked by then.
            done = control.isHandshaken();
            if (!done && verifier != null) {
                control.leaveNameUnchecked();
            }
            if (!done && versions != null) {
                control.offerVersions(versions.tls12(), versions.tls13());
            }
        }
        if (!done) {
            try {
                tls.startHandshake();
            } catch (SocketException ended) {
                // Whether a hang-up is seen as an end or a reset is a matter of timing.
                SSLHandshakeException failed =
                        new SSLHandshakeException("Remote host terminated the handshake");
                failed.initCause(ended);
                throw failed;
            }
        }
        if (versions != null) {
            require(tls.getSession(), versions);
        }
        if (programs || verifier != null) {
            boolean named = tls instanceof TlsControl control && control.isFor(host);
            if (!named && (verifier == null || !accepted(verifier, host, tls))) {
                throw new IOException("Wrong HTTPS hostname: should be <" + host + ">");
            }
        }
        connection.secured();
    }

    /**
     * Gives a program's own socket its list to apply, before the handshake, and refuses a name that
     * is no protocol's for one of this library's, which is offered the versions separately. What
     * either throws is wrapped (fixture `HttpsVerifiers`).
     */
    private static void tell(SSLSocket tls, Versions versions) {
        try {
            if (tls instanceof TlsControl) {
                versions.requireKnown();
            } else {
                tls.setEnabledProtocols(versions.names().toArray(String[]::new));
            }
        } catch (RuntimeException thrown) {
            throw new RuntimeException(thrown);
        }
    }

    /**
     * What was negotiated counts, as a socket may not have applied the list. A socket with no
     * session cannot show it.
     */
    private static void require(SSLSession session, Versions versions) throws SSLException {
        if (session == null) {
            throw new SSLException("The socket has no session, so its protocol cannot be checked"
                    + " against the program's list");
        }
        String protocol = session.getProtocol();
        if (!versions.allow(protocol)) {
            throw new SSLHandshakeException("The connection's protocol is " + protocol
                    + ", which the program's list of protocols does not allow");
        }
    }

    /** What the program's verifier throws is wrapped (probe `Probe5`). */
    private static boolean accepted(HostnameVerifier verifier, String host, SSLSocket tls) {
        try {
            return verifier.verify(host, tls.getSession());
        } catch (RuntimeException thrown) {
            throw new RuntimeException(thrown);
        }
    }

    /** A program's list of protocols, as it named them. */
    record Versions(List<String> names) {
        private static final String TLS_1_2 = "TLSv1.2";
        private static final String TLS_1_3 = "TLSv1.3";

        /** Null for no list; a name that is no protocol's is refused. */
        static Versions of(String[] protocols) {
            if (protocols == null) {
                return null;
            }
            Versions versions = new Versions(List.of(protocols));
            versions.requireKnown();
            return versions;
        }

        boolean tls12() {
            return names.contains(TLS_1_2);
        }

        boolean tls13() {
            return names.contains(TLS_1_3);
        }

        /** Whether a connection may use the protocol it negotiated: TLS 1.3, or TLS 1.2 where listed. */
        boolean allow(String negotiated) {
            return TLS_1_3.equals(negotiated) || TLS_1_2.equals(negotiated) && tls12();
        }

        void requireKnown() {
            for (String name : names) {
                switch (name) {
                    case TLS_1_2, TLS_1_3, "SSLv2Hello", "SSLv3", "TLSv1", "TLSv1.1", "DTLSv1.0",
                            "DTLSv1.2" -> { }
                    default -> throw new IllegalArgumentException("Unsupported protocol: " + name);
                }
            }
        }
    }
}

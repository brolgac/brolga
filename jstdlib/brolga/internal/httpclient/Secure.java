package brolga.internal.httpclient;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLHandshakeException;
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
        if (programs || verifier != null) {
            boolean named = tls instanceof TlsControl control && control.isFor(host);
            if (!named && (verifier == null || !accepted(verifier, host, tls))) {
                throw new IOException("Wrong HTTPS hostname: should be <" + host + ">");
            }
        }
        connection.secured();
    }

    /** What the program's verifier throws is wrapped (probe `Probe5`). */
    private static boolean accepted(HostnameVerifier verifier, String host, SSLSocket tls) {
        try {
            return verifier.verify(host, tls.getSession());
        } catch (RuntimeException thrown) {
            throw new RuntimeException(thrown);
        }
    }

    /** The versions of TLS a program's list leaves, or a list with neither. */
    record Versions(boolean tls12, boolean tls13) {
        /** Null for no list. */
        static Versions of(String[] protocols) {
            if (protocols == null) {
                return null;
            }
            boolean older = false;
            boolean newer = false;
            for (String name : protocols) {
                switch (name) {
                    case "TLSv1.2" -> older = true;
                    case "TLSv1.3" -> newer = true;
                    case "SSLv2Hello", "SSLv3", "TLSv1", "TLSv1.1", "DTLSv1.0", "DTLSv1.2" -> { }
                    default -> throw new IllegalArgumentException("Unsupported protocol: " + name);
                }
            }
            return new Versions(older, newer);
        }
    }
}

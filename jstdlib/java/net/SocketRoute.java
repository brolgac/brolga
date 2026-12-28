package java.net;

import java.io.IOException;

/**
 * How a socket reaches its target: the proxy its owner named, or for a socket without one, what
 * the default selector says at each connect.
 */
abstract class SocketRoute {
    /** For {@link Proxy#NO_PROXY}: no selector is asked. */
    private static final class Straight extends SocketRoute {
        @Override
        InetSocketAddress connect(SocketHandle socket, InetSocketAddress to, int timeout) {
            return null;
        }
    }

    /** What chooses the route once a program has set a selector. */
    abstract static class Chooser {
        /** The route to {@code to}, or null for a direct one. */
        abstract SocketRoute choose(InetSocketAddress to) throws IOException;
    }

    /** Set by {@link ProxySelector#setDefault}, so that a program without it links no selector. */
    static volatile Chooser chooser;

    /** Logs in with what the default {@link Authenticator} gives for a proxy. */
    abstract static class Login {
        abstract void logIn(ProxyExchange exchange, String host, InetSocketAddress proxy)
                throws IOException;
    }

    /** Set by {@link Authenticator#setDefault}: without one there is no login to send. */
    static volatile Login login;

    /** The route of {@code new Socket(proxy)}. */
    static SocketRoute of(Proxy proxy) {
        if (proxy == null || proxy.type() == null) {
            throw new IllegalArgumentException("Invalid Proxy");
        }
        return switch (proxy.type()) {
            case DIRECT -> new Straight();
            case HTTP -> new TunnelRoute((InetSocketAddress) proxy.address());
            case SOCKS -> new SocksRoute((InetSocketAddress) proxy.address(), false);
        };
    }

    /**
     * Connects {@code socket} through a proxy, within {@code timeout} milliseconds or without a
     * limit for 0. Returns what the socket then names as its peer, or null where the connection is
     * to be made directly.
     */
    abstract InetSocketAddress connect(SocketHandle socket, InetSocketAddress to, int timeout)
            throws IOException;
}

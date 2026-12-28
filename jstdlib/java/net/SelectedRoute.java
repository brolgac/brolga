package java.net;

import java.io.IOException;
import java.util.List;

/** The route a selector the program has set gives a socket: its SOCKS proxies in turn. */
final class SelectedRoute extends SocketRoute {
    private final ProxySelector selector;
    private final URI uri;
    private final List<Proxy> proxies;

    private SelectedRoute(ProxySelector selector, URI uri, List<Proxy> proxies) {
        this.selector = selector;
        this.uri = uri;
        this.proxies = proxies;
    }

    /**
     * Asks with {@code socket://host:port}, the URI of a TCP client socket. Only a list that begins
     * with a SOCKS proxy concerns a socket, as on the JVM.
     */
    static SocketRoute ask(ProxySelector selector, InetSocketAddress to) throws IOException {
        String host = to.getHostString();
        String authority = (host.indexOf(':') < 0 ? host : "[" + host + "]") + ":" + to.getPort();
        URI uri;
        try {
            uri = new URI("socket", "//" + authority, null);
        } catch (URISyntaxException bad) {
            throw new SocketException(bad.getMessage());
        }
        List<Proxy> proxies = selector.select(uri);
        if (proxies.isEmpty() || proxies.get(0) == null || proxies.get(0).type() != Proxy.Type.SOCKS) {
            return null;
        }
        return new SelectedRoute(selector, uri, proxies);
    }

    /**
     * Tries the proxies in turn. Only a proxy that cannot be reached is passed over and reported:
     * one that answers has decided. One time limit covers all of them.
     */
    @Override
    InetSocketAddress connect(SocketHandle socket, InetSocketAddress to, int timeout)
            throws IOException {
        boolean four = SocksRoute.four();
        byte[] request = SocksRoute.request(four, to);
        ProxyExchange exchange = new ProxyExchange(socket, timeout);
        IOException unreached = null;
        for (Proxy proxy : proxies) {
            if (proxy.type() == Proxy.Type.DIRECT) {
                socket.renew();
                return Socket.openDirectly(socket, to, exchange.left());
            }
            if (proxy.type() != Proxy.Type.SOCKS) {
                continue;
            }
            socket.renew();
            // A limit that has run out is no failure of the next proxy.
            exchange.left();
            InetSocketAddress named = (InetSocketAddress) proxy.address();
            InetSocketAddress reached;
            try {
                reached = exchange.reach(named);
            } catch (IOException failed) {
                if (socket.isClosed()) {
                    throw failed;
                }
                selector.connectFailed(uri, named, failed);
                unreached = failed;
                continue;
            }
            SocksRoute.open(exchange, four, request, named, reached);
            return to;
        }
        throw SocksRoute.unreached(unreached, true);
    }
}

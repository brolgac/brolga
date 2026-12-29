package java.net;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * A connection through an HTTP proxy's {@code CONNECT} tunnel (RFC 9110, section 9.3.6). The
 * socket then names the proxy as its peer, as on the JVM. No login is sent.
 */
final class TunnelRoute extends SocketRoute {
    private final InetSocketAddress proxy;

    TunnelRoute(InetSocketAddress proxy) {
        this.proxy = proxy;
    }

    @Override
    InetSocketAddress connect(SocketHandle socket, InetSocketAddress to, int timeout)
            throws IOException {
        byte[] request = request(to);
        ProxyExchange exchange = new ProxyExchange(socket, timeout);
        InetSocketAddress reached = exchange.reach(proxy);
        exchange.send(request);
        answer(exchange);
        return reached;
    }

    /** The target is its address where there is one, and else the name it was given. */
    private static byte[] request(InetSocketAddress to) throws IOException {
        String host = to.isUnresolved() ? to.getHostString() : to.getAddress().getHostAddress();
        // Such a character would end the line or split it (RFC 9112, section 3).
        for (int i = 0; i < host.length(); i++) {
            if (host.charAt(i) <= ' ' || host.charAt(i) == 0x7f) {
                throw new IOException("Unable to tunnel through proxy: not a host name");
            }
        }
        if (host.indexOf(':') >= 0 && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        String agent = "Java/" + fieldPart("java.version");
        if (System.getProperty("http.agent") != null) {
            agent = fieldPart("http.agent") + " " + agent;
        }
        String authority = host + ":" + to.getPort();
        return ("CONNECT " + authority + " HTTP/1.1\r\nUser-Agent: " + agent + "\r\nHost: "
                + (to.getPort() == 80 ? host : authority)
                + "\r\nAccept: */*\r\nProxy-Connection: keep-alive\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1);
    }

    /** The property's value, which may be part of a field (RFC 9110, section 5.5). */
    private static String fieldPart(String property) throws IOException {
        String value = String.valueOf(System.getProperty(property));
        // A field value holds no control character but a tab.
        for (int i = 0; i < value.length(); i++) {
            char one = value.charAt(i);
            if (one < ' ' && one != '\t' || one == 0x7f) {
                throw new IOException("Illegal character in " + property);
            }
        }
        return value;
    }

    /**
     * Reads the answer's head, byte by byte so that what follows stays in the socket, and no more
     * of it than {@code jdk.http.maxHeaderSize} allows. Only status 200 opens the tunnel.
     */
    private static void answer(ProxyExchange exchange) throws IOException {
        Integer set = Integer.getInteger("jdk.http.maxHeaderSize");
        long room = set == null ? 393216 : set > 0 ? set : Long.MAX_VALUE;
        StringBuilder status = new StringBuilder();
        boolean first = true;
        int line = 0;
        while (true) {
            int next = exchange.next();
            if (next < 0) {
                throw new SocketException("Unexpected end of file from server");
            }
            if (--room < 0) {
                throw new ProtocolException("The proxy's answer is too long");
            }
            if (next == '\n') {
                if (line == 0) {
                    break;
                }
                first = false;
                line = 0;
            } else if (next != '\r') {
                line++;
                if (first) {
                    status.append((char) next);
                }
            }
        }
        String said = status.toString();
        if (!said.startsWith("HTTP/1.") || !said.regionMatches(8, " 200", 0, 4)
                || said.length() > 12 && said.charAt(12) != ' ') {
            throw new IOException("Unable to tunnel through proxy. Proxy returns \"" + said + "\"");
        }
    }
}

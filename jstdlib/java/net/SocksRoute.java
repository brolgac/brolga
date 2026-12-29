package java.net;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import brolga.internal.net.ProxyProperties;

/**
 * A connection through a SOCKS proxy: version 5 (RFC 1928), with the name and password of
 * RFC 1929 where the proxy asks, or version 4 where {@code socksProxyVersion} says 4.
 */
final class SocksRoute extends SocketRoute {
    private static final String MALFORMED = "Malformed reply from SOCKS server";
    private static final String REFUSED_LOGIN = "SOCKS : authentication failed";
    private static final String BAD_VERSION = "Reply from SOCKS server has bad version";

    private final InetSocketAddress proxy;
    /** Whether the properties named it, not the socket's owner. */
    private final boolean selected;

    SocksRoute(InetSocketAddress proxy, boolean selected) {
        this.proxy = proxy;
        this.selected = selected;
    }

    /** The route of a socket without a proxy of its own, or null for a direct one. */
    static SocketRoute byDefault(InetSocketAddress to) throws IOException {
        SocketRoute.Chooser chooser = SocketRoute.chooser;
        if (chooser != null) {
            return chooser.choose(to);
        }
        // The default selector's answer, without linking a selector or a URI.
        String host = to.getHostString();
        InetSocketAddress named =
                ProxyProperties.socks(host.indexOf(':') < 0 ? host : "[" + host + "]");
        return named == null ? null : new SocksRoute(named, true);
    }

    @Override
    InetSocketAddress connect(SocketHandle socket, InetSocketAddress to, int timeout)
            throws IOException {
        boolean four = four();
        byte[] request = request(four, to);
        ProxyExchange exchange = new ProxyExchange(socket, timeout);
        InetSocketAddress reached;
        try {
            reached = exchange.reach(proxy);
        } catch (IOException failed) {
            if (socket.isClosed()) {
                throw failed;
            }
            throw unreached(failed, selected);
        }
        open(exchange, four, request, proxy, reached);
        return to;
    }

    static boolean four() {
        return "4".equals(System.getProperty("socksProxyVersion"));
    }

    /** What asks for {@code to}; it fails before anything is sent where the version cannot. */
    static byte[] request(boolean four, InetSocketAddress to) throws IOException {
        return four ? requestFour(to) : requestFive(to);
    }

    /** Everything after the proxy is reached. */
    static void open(ProxyExchange exchange, boolean four, byte[] request, InetSocketAddress named,
            InetSocketAddress reached) throws IOException {
        if (four) {
            exchange.send(request);
            answerFour(exchange);
        } else {
            exchange.send(greeting());
            answerFive(exchange, named, reached);
            exchange.send(request);
            replyFive(exchange);
        }
    }

    /** What is thrown where no proxy could be reached. A time limit that ran out stays as it is. */
    static IOException unreached(IOException cause, boolean selected) {
        if (cause instanceof SocketTimeoutException) {
            return cause;
        }
        String said = cause.getMessage();
        if (selected) {
            return new SocketException("Can't connect to SOCKS proxy:" + said);
        }
        SocketException failed = new SocketException(said);
        failed.initCause(cause);
        return failed;
    }

    /** Offers no login and name with password (RFC 1928, section 3). */
    private static byte[] greeting() {
        return new byte[] {5, 2, 0, 2};
    }

    /** The proxy's choice of method (RFC 1928, section 3), and the login where it wants one. */
    private static void answerFive(ProxyExchange exchange, InetSocketAddress named,
            InetSocketAddress reached) throws IOException {
        byte[] choice = exchange.take(2, MALFORMED);
        if (choice[0] != 5) {
            throw new SocketException(BAD_VERSION);
        }
        switch (choice[1] & 0xff) {
            case 0 -> {}
            case 2 -> {
                SocketRoute.Login login = SocketRoute.login;
                if (login == null) {
                    throw new SocketException(REFUSED_LOGIN);
                }
                login.logIn(exchange, named.getHostString(), reached);
            }
            case 0xff -> throw new SocketException("SOCKS : No acceptable methods");
            // A method that was not offered.
            default -> throw new SocketException(REFUSED_LOGIN);
        }
    }

    /** The exchange of RFC 1929. The login is asked for each time and is not kept. */
    static void logIn(ProxyExchange exchange, PasswordAuthentication login) throws IOException {
        if (login == null || login.getUserName() == null) {
            throw new SocketException(REFUSED_LOGIN);
        }
        byte[] user = login.getUserName().getBytes(StandardCharsets.ISO_8859_1);
        char[] word = login.getPassword();
        // One byte holds each length (RFC 1929, section 2).
        if (user.length > 255) {
            throw new SocketException("SOCKS: username is too long");
        }
        if (word.length > 255) {
            throw new SocketException("SOCKS: password is too long");
        }
        byte[] message = new byte[3 + user.length + word.length];
        message[0] = 1;
        message[1] = (byte) user.length;
        System.arraycopy(user, 0, message, 2, user.length);
        message[2 + user.length] = (byte) word.length;
        for (int i = 0; i < word.length; i++) {
            message[3 + user.length + i] = word[i] < 256 ? (byte) word[i] : (byte) '?';
        }
        try {
            exchange.send(message);
        } finally {
            Arrays.fill(message, (byte) 0);
        }
        // The status alone decides (RFC 1929, section 2).
        if (exchange.take(2, MALFORMED)[1] != 0) {
            throw new SocketException(REFUSED_LOGIN);
        }
    }

    /** The {@code CONNECT} request (RFC 1928, sections 4 and 5). */
    private static byte[] requestFive(InetSocketAddress to) throws SocketException {
        byte[] target;
        int type;
        if (to.isUnresolved()) {
            byte[] name = to.getHostString().getBytes(StandardCharsets.ISO_8859_1);
            if (name.length > 255) {
                throw new SocketException("SOCKS: host name is too long");
            }
            type = 3;
            target = new byte[1 + name.length];
            target[0] = (byte) name.length;
            System.arraycopy(name, 0, target, 1, name.length);
        } else {
            target = to.getAddress().address;
            type = target.length == Inet4Address.BYTES ? 1 : 4;
        }
        byte[] request = new byte[6 + target.length];
        request[0] = 5;
        request[1] = 1;
        request[3] = (byte) type;
        System.arraycopy(target, 0, request, 4, target.length);
        request[4 + target.length] = (byte) (to.getPort() >> 8);
        request[5 + target.length] = (byte) to.getPort();
        return request;
    }

    /** The reply (RFC 1928, section 6). The address it ends with is read and not used. */
    private static void replyFive(ProxyExchange exchange) throws IOException {
        byte[] head = exchange.take(4, MALFORMED);
        if (head[0] != 5) {
            throw new SocketException(BAD_VERSION);
        }
        int code = head[1] & 0xff;
        if (code != 0) {
            throw new SocketException(switch (code) {
                case 1 -> "SOCKS server general failure";
                case 2 -> "SOCKS: Connection not allowed by ruleset";
                case 3 -> "SOCKS: Network unreachable";
                case 4 -> "SOCKS: Host unreachable";
                case 5 -> "SOCKS: Connection refused";
                case 6 -> "SOCKS: TTL expired";
                case 7 -> "SOCKS: Command not supported";
                case 8 -> "SOCKS: address type not supported";
                default -> "SOCKS: request failed with reply code " + code;
            });
        }
        int length = switch (head[3]) {
            case 1 -> Inet4Address.BYTES;
            case 3 -> exchange.take(1, MALFORMED)[0] & 0xff;
            case 4 -> Inet6Address.BYTES;
            default -> throw new SocketException("Reply from SOCKS server contains wrong code");
        };
        exchange.take(length + 2, MALFORMED);
    }

    /**
     * Version 4's {@code CONNECT}, with the user's name as its user id. It carries an IPv4 address
     * only, and an unresolved target fails as on the JVM, which does not use version 4A.
     */
    private static byte[] requestFour(InetSocketAddress to) throws IOException {
        if (to.isUnresolved()) {
            throw new UnknownHostException("");
        }
        byte[] address = to.getAddress().address;
        if (address.length != Inet4Address.BYTES) {
            throw new SocketException("SOCKS V4 requires IPv4 only addresses");
        }
        String name = System.getProperty("user.name", "");
        // A NUL ends the user id, and what follows it would be read as data for the target.
        if (name.indexOf(0) >= 0) {
            throw new SocketException("SOCKS V4: illegal character in user.name");
        }
        byte[] user = name.getBytes(StandardCharsets.ISO_8859_1);
        byte[] request = new byte[9 + user.length];
        request[0] = 4;
        request[1] = 1;
        request[2] = (byte) (to.getPort() >> 8);
        request[3] = (byte) to.getPort();
        System.arraycopy(address, 0, request, 4, address.length);
        System.arraycopy(user, 0, request, 8, user.length);
        return request;
    }

    /** Version 4's answer is eight bytes, of which the second decides. */
    private static void answerFour(ProxyExchange exchange) throws IOException {
        int code = exchange.take(8, MALFORMED)[1] & 0xff;
        if (code != 90) {
            throw new SocketException(switch (code) {
                case 91 -> "SOCKS request rejected";
                case 92 -> "SOCKS server couldn't reach destination";
                case 93 -> "SOCKS authentication failed";
                default -> "Reply from SOCKS server contains bad status";
            });
        }
    }
}

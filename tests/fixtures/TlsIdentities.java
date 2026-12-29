import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Which identity each way of opening a TLS socket checks, for every way of making its address and
 * every call made on the address first. One server's certificate names only localhost, the other's
 * only the loopback addresses, so a handshake tells which was checked. This class compares what
 * the address methods answer; TlsIdentitiesRules makes the handshakes.
 */
public class TlsIdentities {
    static final byte[] FOUR = {127, 0, 0, 1};
    static final byte[] SIX = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};
    static final byte[] MAPPED = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, -1, 127, 0, 0, 1};

    static int named;
    static int numbered;
    static int named6;
    static int numbered6;
    static boolean quiet;

    static void say(String line) {
        if (!quiet) {
            System.out.println(line);
        }
    }


    interface Source {
        InetAddress make() throws IOException;
    }

    /** Whether the address was made with the name localhost, which a connect then checks. */
    record Way(String label, boolean withName, Source source) {}

    static SSLSocketFactory factory() {
        return (SSLSocketFactory) SSLSocketFactory.getDefault();
    }

    static Way[] ways() {
        return new Way[] {
            new Way("getByAddress", false, () -> InetAddress.getByAddress(FOUR)),
            new Way("getByAddress null", false, () -> InetAddress.getByAddress(null, FOUR)),
            new Way("getByAddress name", true, () -> InetAddress.getByAddress("localhost", FOUR)),
            new Way("getByAddress mapped", false, () -> InetAddress.getByAddress(MAPPED)),
            new Way("getByName literal", false, () -> InetAddress.getByName("127.0.0.1")),
            new Way("getAllByName literal", false, () -> InetAddress.getAllByName("127.0.0.1")[0]),
            new Way("getByName name", true, () -> InetAddress.getByName("localhost")),
            new Way("getAllByName name", true, () -> InetAddress.getAllByName("localhost")[0]),
            new Way("getByName null", true, () -> InetAddress.getByName(null)),
            new Way("getByName empty", true, () -> InetAddress.getByName("")),
            new Way("getLoopbackAddress", true, () -> InetAddress.getLoopbackAddress()),
            new Way("ofLiteral", false, () -> InetAddress.ofLiteral("127.0.0.1")),
            new Way("Inet4Address.ofLiteral", false, () -> Inet4Address.ofLiteral("127.0.0.1")),
            new Way("ofPosixLiteral", false, () -> Inet4Address.ofPosixLiteral("127.1")),
            new Way("Inet6Address.ofLiteral mapped", false,
                    () -> Inet6Address.ofLiteral("::ffff:127.0.0.1")),
            new Way("InetSocketAddress literal", false,
                    () -> new InetSocketAddress("127.0.0.1", 1).getAddress()),
            new Way("InetSocketAddress name", true,
                    () -> new InetSocketAddress("localhost", 1).getAddress()),
            new Way("Socket.getInetAddress literal", false, () -> {
                try (Socket socket = new Socket("127.0.0.1", numbered)) {
                    return socket.getInetAddress();
                }
            }),
            new Way("Socket.getInetAddress name", true, () -> {
                try (Socket socket = new Socket("localhost", numbered)) {
                    return socket.getInetAddress();
                }
            }),
            new Way("getRemoteSocketAddress", false, () -> {
                try (Socket socket = new Socket(InetAddress.getByAddress(FOUR), numbered)) {
                    return ((InetSocketAddress) socket.getRemoteSocketAddress()).getAddress();
                }
            }),
            new Way("getLocalAddress", false, () -> {
                try (Socket socket = new Socket("127.0.0.1", numbered)) {
                    return socket.getLocalAddress();
                }
            }),
            new Way("getLocalSocketAddress", false, () -> {
                try (Socket socket = new Socket("127.0.0.1", numbered)) {
                    return ((InetSocketAddress) socket.getLocalSocketAddress()).getAddress();
                }
            }),
            new Way("ServerSocket.getInetAddress", false, () -> {
                try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByAddress(FOUR))) {
                    return server.getInetAddress();
                }
            }),
            new Way("accept", false, () -> {
                try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByAddress(FOUR));
                        Socket client = new Socket("127.0.0.1", server.getLocalPort());
                        Socket accepted = server.accept()) {
                    return accepted.getInetAddress();
                }
            }),
            new Way("six getByAddress", false, () -> InetAddress.getByAddress(SIX)),
            new Way("six getByAddress name", true,
                    () -> InetAddress.getByAddress("localhost", SIX)),
            new Way("six getByName literal", false, () -> InetAddress.getByName("::1")),
            new Way("six ofLiteral", false, () -> Inet6Address.ofLiteral("[::1]")),
        };
    }

    static final String[] FIRST = {
        "nothing", "getHostName", "getCanonicalHostName", "toString", "copy", "renamed",
        "socket getHostName", "socket getHostString", "socket toString"
    };

    /** The address after one call on it, or the copy that the call makes. */
    static InetAddress after(String first, InetAddress address) throws IOException {
        switch (first) {
            case "getHostName" -> address.getHostName();
            case "getCanonicalHostName" -> address.getCanonicalHostName();
            case "toString" -> address.toString();
            case "copy" -> {
                return InetAddress.getByAddress(address.getAddress());
            }
            case "renamed" -> {
                return InetAddress.getByAddress(address.getHostName(), address.getAddress());
            }
            case "socket getHostName" -> new InetSocketAddress(address, 1).getHostName();
            case "socket getHostString" -> new InetSocketAddress(address, 1).getHostString();
            case "socket toString" -> new InetSocketAddress(address, 1).toString();
            default -> {
                return address;
            }
        }
        return address;
    }

    static final String[] OPENERS = {
        "createSocket(address)", "createSocket(address, local)", "connect", "connect timeout",
        "layered without a host", "createSocket(text)", "createSocket(text, local)",
        "createSocket(getHostString)"
    };

    static Socket open(int opener, InetAddress address, int port) throws IOException {
        InetAddress local = address instanceof Inet6Address
                ? InetAddress.getByAddress(SIX) : InetAddress.getByAddress(FOUR);
        return switch (opener) {
            case 0 -> factory().createSocket(address, port);
            case 1 -> factory().createSocket(address, port, local, 0);
            case 2, 3 -> {
                Socket socket = factory().createSocket();
                try {
                    if (opener == 2) {
                        socket.connect(new InetSocketAddress(address, port));
                    } else {
                        socket.connect(new InetSocketAddress(address, port), 60_000);
                    }
                } catch (IOException failed) {
                    socket.close();
                    throw failed;
                }
                yield socket;
            }
            case 4 -> factory().createSocket(new Socket(address, port), null, port, true);
            case 5 -> factory().createSocket(address.getHostAddress(), port);
            case 6 -> factory().createSocket(address.getHostAddress(), port, local, 0);
            default -> factory().createSocket(
                    new InetSocketAddress(address, port).getHostString(), port);
        };
    }

    static boolean accepted(int opener, InetAddress address, int port) {
        try (SSLSocket socket = (SSLSocket) open(opener, address, port)) {
            socket.setSoTimeout(60_000);
            socket.startHandshake();
            return true;
        } catch (IOException refused) {
            return false;
        }
    }

    /** What each address says of itself after each call. */
    static void walk() throws IOException {
        for (Way way : ways()) {
            for (String first : FIRST) {
                InetAddress address = after(first, way.source().make());
                String text = new InetSocketAddress(address, 1).getHostString();
                System.out.println(way.label() + ", " + first + ": " + text + " "
                        + new InetSocketAddress(address, 1));
            }
        }
    }

    /** An unresolved address has only the name it was given, and connects nowhere. */
    static void unresolved() throws IOException {
        for (String host : new String[] {"localhost", "127.0.0.1"}) {
            try (Socket socket = factory().createSocket()) {
                socket.connect(InetSocketAddress.createUnresolved(host, numbered));
                throw new AssertionError("connected");
            } catch (UnknownHostException expected) {
                say("unresolved " + host + ": unknown host");
            }
        }
    }

    static void ports() {
        named = Integer.parseInt(System.getenv("TLS_NAMED_PORT"));
        numbered = Integer.parseInt(System.getenv("TLS_NUMBERED_PORT"));
        named6 = Integer.parseInt(System.getenv("TLS_NAMED6_PORT"));
        numbered6 = Integer.parseInt(System.getenv("TLS_NUMBERED6_PORT"));
    }

    public static void main(String[] args) throws Exception {
        ports();
        walk();
        unresolved();
    }
}

/** Which identity each handshake checks. This library's own rule; nothing is compared. */
class TlsIdentitiesRules extends TlsIdentities {
    static void handshakes() throws IOException {
        for (Way way : ways()) {
            for (String first : FIRST) {
                for (int opener = 0; opener < OPENERS.length; opener++) {
                    InetAddress address = after(first, way.source().make());
                    boolean six = address instanceof Inet6Address;
                    String text = new InetSocketAddress(address, 1).getHostString();
                    boolean withName = first.equals("renamed")
                            || way.withName() && !first.equals("copy");
                    boolean usesName = switch (opener) {
                        case 2, 3 -> withName;
                        case 7 -> !text.equals(address.getHostAddress());
                        default -> false;
                    };
                    // A machine may call ::1 by a name of its own, such as ip6-localhost, which
                    // neither certificate holds.
                    boolean byName = usesName && text.equals("localhost");
                    // The text localhost leads to 127.0.0.1, where the ::1 peers do not listen.
                    if (six && opener == 7 && text.equals("localhost")) {
                        continue;
                    }
                    boolean onName = accepted(opener, address, six ? named6 : named);
                    boolean onNumber = accepted(opener, address, six ? numbered6 : numbered);
                    if (onName != byName || onNumber == usesName) {
                        throw new AssertionError(way.label() + ", " + first + ", " + OPENERS[opener]
                                + ": name certificate " + onName + ", address certificate "
                                + onNumber);
                    }
                }
            }
        }
    }

    /** Text forms of an address, checked as the peer of a socket that is already connected. */
    static void literals() throws IOException {
        String[] texts = {
            "127.0.0.1", "127.1", "127.0.1", "2130706433", "127.000.000.001", "127.0.0.1.",
            "[127.0.0.1]", "::ffff:127.0.0.1", "[::ffff:127.0.0.1]", "::1", "[::1]",
            "0:0:0:0:0:0:0:1", "::1%1", "127.0.0.2", "localhost"
        };
        for (String text : texts) {
            Socket raw = new Socket("127.0.0.1", numbered);
            boolean accepted = false;
            try (SSLSocket socket = (SSLSocket) factory().createSocket(raw, text, numbered, true)) {
                socket.setSoTimeout(60_000);
                socket.startHandshake();
                accepted = true;
            } catch (IOException refused) {
                raw.close();
            }
            boolean wanted = !text.equals("127.0.0.1.") && !text.equals("127.0.0.2")
                    && !text.equals("localhost") && !text.equals("[127.0.0.1]");
            if (accepted != wanted) {
                throw new AssertionError(text + ": accepted " + accepted);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (!System.getProperty("java.vm.name").equals("brolgac")) {
            return;
        }
        ports();
        quiet = true;
        unresolved();
        handshakes();
        literals();
    }
}

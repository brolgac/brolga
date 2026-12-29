import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** The same client bytes run against JSSE and the compiled default factory. */
public class TlsClient {
    static Socket connect(String name, int port) throws IOException {
        var factory = SSLSocketFactory.getDefault();
        InetAddress loop = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        if (name.equals("wrong-connect")) {
            Socket socket = factory.createSocket();
            try {
                socket.connect(new java.net.InetSocketAddress("localhost", port));
                return socket;
            } catch (IOException e) { socket.close(); throw e; }
        }
        if (name.equals("wrong-layered")) {
            Socket raw = new Socket(loop, port);
            try { return ((SSLSocketFactory) factory).createSocket(raw, "localhost", port, true); }
            catch (IOException e) { raw.close(); throw e; }
        }
        if (name.equals("wrong-bind-name")) return factory.createSocket("localhost", port, loop, 0);
        if (name.equals("wrong-bind-address")) return factory.createSocket(loop, port, loop, 0);
        if (name.equals("null-name")) return factory.createSocket((String)null, port);
        if (name.equals("unconnected-international")) {
            Socket socket = factory.createSocket();
            try {
                socket.connect(new java.net.InetSocketAddress(InetAddress.getByAddress("b\u00fccher.example", loop.getAddress()),port));
                return socket;
            } catch (IOException e) { socket.close(); throw e; }
        }
        if (name.equals("layered-international")) {
            Socket raw = new Socket(loop,port);
            try { return ((SSLSocketFactory)factory).createSocket(raw,"b\u00fccher.example",port,true); }
            catch (IOException e) { raw.close(); throw e; }
        }
        if (name.equals("empty-name")) {
            return factory.createSocket("", port);
        }
        if (name.equals("trailing-dot")) {
            return factory.createSocket("localhost.", port);
        }
        if (name.equals("ipv6-short") || name.equals("ipv6-long")) {
            return factory.createSocket(name.endsWith("short") ? "::1" : "0:0:0:0:0:0:0:1", port);
        }
        if (name.equals("wildcard-address")) return factory.createSocket("127.0.0.1", port);
        if (name.equals("wildcard-top")) return factory.createSocket("example.test", port);
        if (name.equals("wildcard-partial")) return factory.createSocket("www.example.test", port);
        if (name.startsWith("wildcard-")) {
            return factory.createSocket(name.equals("wildcard-good") ? "one.example.test" : "one.two.example.test", port);
        }
        if (name.equals("address-international")) {
            return factory.createSocket(InetAddress.getByAddress("b\u00fccher.example", loop.getAddress()), port);
        }
        if (name.equals("string-international")) {
            return factory.createSocket("b\u00fccher.example", port);
        }
        if (name.equals("named-address-dns-only")) {
            return factory.createSocket(InetAddress.getByAddress("localhost",loop.getAddress()),port);
        }
        if (name.equals("address-good")) {
            return factory.createSocket(loop, port);
        }
        if (name.equals("bind-address")) {
            return factory.createSocket(loop, port, loop, 0);
        }
        if (name.equals("bind-dns")) {
            return factory.createSocket("localhost", port, loop, 0);
        }
        return factory.createSocket(name.startsWith("ip-") ? "127.0.0.1" : "localhost", port);
    }

    static String failureReason(IOException error) {
        return error.getMessage() == null ? "" : error.getMessage();
    }

    static void checkReason(String name, IOException error) {
        String nativeReason = switch (name) {
            case "expired" -> "certificate has expired";
            case "future" -> "certificate is not yet valid";
            case "wrong-name", "wrong-connect", "wrong-layered", "wrong-bind-name", "wildcard-deep", "wildcard-partial", "wildcard-top", "nul-name", "nonascii-name" -> "hostname mismatch";
            case "client-auth-only" -> "unsuitable certificate purpose";
            case "no-roots" -> "unable to get local issuer certificate";
            case "wrong-bind-address", "ip-no-ip-san", "wildcard-address", "named-address-dns-only" -> "IP address mismatch";
            case "self-signed" -> "self-signed certificate";
            case "unknown-root", "missing-intermediate" -> "unable to get local issuer certificate";
            case "weak-key" -> "key too weak";
            default -> null;
        };
        if (nativeReason == null) return;
        boolean compiled = System.getProperty("java.vm.name").equals("brolgac");
        if (compiled) {
            if (!failureReason(error).contains(nativeReason))
                throw new AssertionError(name + ": wrong refusal reason: " + error, error);
        } else {
            String reason = error.toString();
            boolean correct = switch (name) {
                case "expired", "future" -> reason.contains("validity check failed");
                case "self-signed", "unknown-root", "missing-intermediate" -> reason.contains("unable to find valid certification path");
                case "weak-key" -> reason.contains("keysize limits");
                case "client-auth-only" -> reason.contains("Extended key usage");
                case "no-roots" -> reason.contains("trustAnchors parameter must be non-empty");
                default -> reason.contains("subject alternative");
            };
            if (!correct) throw new AssertionError(name + ": wrong JVM refusal reason: " + error, error);
        }
    }

    /** The cases of TlsClientRules. */
    static boolean ownRule(String name) {
        return name.equals("truncated") || name.contains("international") || name.equals("empty-name")
                || name.equals("wildcard-partial") || name.equals("wildcard-top")
                || name.equals("named-address-dns-only");
    }

    /** One connection: a request, then the answer to its end. Returns its length and checksum. */
    static long[] exchange(String name, int port) throws IOException {
        long checksum = 0;
        long length = 0;
        try (Socket socket = connect(name, port)) {
            ((SSLSocket) socket).startHandshake();
            byte[] request = new byte[16384];
            java.util.Arrays.fill(request, (byte) 42);
            socket.getOutputStream().write(request);
            InputStream input = socket.getInputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                for (int i = 0; i < count; i++) {
                    checksum = checksum * 31 + (buffer[i] & 255);
                }
                length += count;
            }
        }
        return new long[] {length, checksum};
    }

    public static void main(String[] args) throws Exception {
        for (String item : System.getenv("TLS_CASES").split(",")) {
            int separator = item.indexOf(':');
            String name = item.substring(0, separator);
            int port = Integer.parseInt(item.substring(separator + 1));
            if (ownRule(name)) {
                continue;
            }
            boolean accepted = false;
            long[] got = null;
            try {
                got = exchange(name, port);
                accepted = true;
            } catch (IOException refused) {
                checkReason(name, refused);
                if (args.length != 0) System.err.println(name + ": " + refused);
            }
            boolean valid = switch (name) {
                case "good", "null-name", "complete-chain", "tls12", "tls13", "ip-good",
                        "address-good", "bind-address", "bind-dns", "wildcard-good", "trailing-dot", "client-cert-request", "ipv6-short", "ipv6-long" -> true;
                default -> false;
            };
            if (accepted != valid) {
                throw new AssertionError(name + ": expected accepted=" + valid + ", got " + accepted);
            }
            System.out.println(name + (accepted ? ": accepted " + got[0] + " " + got[1] : ": refused"));
        }
    }
}

/** This library's own rules; nothing is compared. */
class TlsClientRules extends TlsClient {
    public static void main(String[] args) throws Exception {
        if (!System.getProperty("java.vm.name").equals("brolgac")) {
            return;
        }
        for (String item : System.getenv("TLS_CASES").split(",")) {
            int separator = item.indexOf(':');
            String name = item.substring(0, separator);
            int port = Integer.parseInt(item.substring(separator + 1));
            boolean good = name.equals("good");
            if (!ownRule(name) && !good && !name.equals("expired") && !name.equals("wrong-name")) {
                continue;
            }
            try {
                exchange(name, port);
            } catch (IOException refused) {
                if (good) {
                    throw new AssertionError(name + ": refused", refused);
                }
                checkReason(name, refused);
                if (args.length != 0) System.err.println(name + ": " + refused);
                if (name.contains("international") && !failureReason(refused).contains("non-ASCII")) {
                    throw new AssertionError("international names must be refused before TLS output", refused);
                }
                continue;
            }
            if (!good) {
                throw new AssertionError(name + ": accepted");
            }
        }
    }
}

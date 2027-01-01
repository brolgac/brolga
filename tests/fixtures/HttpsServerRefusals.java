import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntFunction;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

/**
 * What an HTTPS server with the default context answers to what a client sends first, byte by
 * byte, and what each choice a configurator can make changes. A JVM answers a good TLS 1.3 hello
 * with a ServerHello and the alert under the keys of it, which is printed here as the same alert
 * in the clear.
 */
public class HttpsServerRefusals {
    static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = (byte) values[i];
        }
        return out;
    }

    static byte[] sized(byte[] content) {
        return join(bytes(content.length >> 8, content.length), content);
    }

    static byte[] extension(int type, byte[] data) {
        return join(bytes(type >> 8, type), sized(data));
    }

    static byte[] body(int version, byte[] session, byte[] suites, byte[] compression,
            byte[] extensions) {
        return join(bytes(version >> 8, version), new byte[32], bytes(session.length), session,
                sized(suites), bytes(compression.length), compression,
                extensions == null ? new byte[0] : sized(extensions));
    }

    static byte[] handshake(int type, byte[] body) {
        return join(bytes(type, body.length >> 16, body.length >> 8, body.length), body);
    }

    static byte[] record(int type, int version, byte[] content) {
        return join(bytes(type, version >> 8, version), sized(content));
    }

    static final byte[] SUITES =
            bytes(0x13, 0x01, 0x13, 0x02, 0xc0, 0x2b, 0xc0, 0x2f, 0x00, 0x9e);
    static final byte[] SIGNATURES = extension(13, sized(bytes(4, 3, 8, 4, 4, 1)));
    static final byte[] GROUPS = extension(10, sized(bytes(0, 0x1d, 0, 0x17)));
    /** An x25519 share, of which the base point is one. */
    static final byte[] SHARE = extension(51, sized(join(bytes(0, 0x1d),
            sized(join(bytes(9), new byte[31])))));
    static final byte[] NONE = new byte[0];

    static byte[] versions(int... listed) {
        byte[] list = new byte[0];
        for (int version : listed) {
            list = join(list, bytes(version >> 8, version));
        }
        return extension(43, join(bytes(list.length), list));
    }

    static byte[] hello(int version, byte[] extensions) {
        return handshake(1, body(version, NONE, SUITES, bytes(0), extensions));
    }

    static byte[] sent(byte[] extensions) {
        return record(22, 0x0301, hello(0x0303, extensions));
    }

    static byte[] shaped(byte[] session, byte[] suites, byte[] compression) {
        return record(22, 0x0301, handshake(1,
                body(0x0303, session, suites, compression, join(SIGNATURES, GROUPS))));
    }

    /** The old form of hello of RFC 5246, appendix E.2, with one cipher suite. */
    static byte[] oldForm(int major, int minor) {
        return join(bytes(0x80, 28, 1, major, minor, 0, 3, 0, 0, 0, 16, 0, 0, 0x2f), new byte[16]);
    }

    static final byte[] OLD = hello(0x0303, join(SIGNATURES, GROUPS));
    static final byte[] TLS_12 = record(22, 0x0301, OLD);
    static final byte[] TLS_13 = sent(join(SIGNATURES, GROUPS, SHARE, versions(0x0304)));

    record Case(String name, byte[] send, boolean end) {}

    static final List<Case> CASES = new ArrayList<>();

    static void add(String name, byte[] send) {
        CASES.add(new Case(name, send, false));
    }

    static void cut(String name, byte[] send) {
        CASES.add(new Case(name, send, true));
    }

    static void hellos() {
        add("TLS 1.3", TLS_13);
        add("TLS 1.3 and 1.2", sent(join(SIGNATURES, GROUPS, SHARE, versions(0x0304, 0x0303))));
        add("TLS 1.2", TLS_12);
        add("TLS 1.2 without extensions", sent(null));
        add("TLS 1.2 with no extension", sent(NONE));
        add("TLS 1.1", record(22, 0x0302, hello(0x0302, join(SIGNATURES, GROUPS))));
        add("TLS 1.0", record(22, 0x0301, hello(0x0301, join(SIGNATURES, GROUPS))));
        add("SSL 3.0", record(22, 0x0300, hello(0x0300, null)));
        add("version field 0x0200", record(22, 0x0301, hello(0x0200, null)));
        add("version field 0x0304", record(22, 0x0301, hello(0x0304, SIGNATURES)));
        add("version field 0x0400", record(22, 0x0301, hello(0x0400, SIGNATURES)));
        add("1.2 listed", sent(join(SIGNATURES, GROUPS, versions(0x0303))));
        add("1.1 listed", sent(join(SIGNATURES, GROUPS, versions(0x0302))));
        add("unknown listed", sent(join(SIGNATURES, GROUPS, versions(0x0505))));
        add("grease and 1.2 listed", sent(join(SIGNATURES, GROUPS, versions(0x7a7a, 0x0303))));
        add("1.1 and 1.3 listed",
                sent(join(SIGNATURES, GROUPS, SHARE, versions(0x0302, 0x0304))));
        add("old field, 1.2 listed", record(22, 0x0301,
                hello(0x0302, join(SIGNATURES, GROUPS, versions(0x0303)))));
        add("old field, 1.3 listed", record(22, 0x0301,
                hello(0x0302, join(SIGNATURES, GROUPS, SHARE, versions(0x0304)))));
        add("version list empty", sent(extension(43, bytes(0))));
        add("version list without a length", sent(extension(43, NONE)));
        add("version list odd", sent(extension(43, bytes(3, 3, 4, 3))));
        add("version list too short", sent(extension(43, bytes(4, 3, 4))));
        add("version list with more behind", sent(extension(43, bytes(2, 3, 3, 0))));
        add("1.3 without signatures", sent(join(GROUPS, SHARE, versions(0x0304))));
        add("1.3 without groups", sent(join(SIGNATURES, SHARE, versions(0x0304))));
        add("1.3 without a share", sent(join(SIGNATURES, GROUPS, versions(0x0304))));
        add("versions twice", sent(join(versions(0x0303), versions(0x0303))));
        add("another extension twice",
                sent(join(extension(0x1234, bytes(1)), extension(0x1234, bytes(1)))));
        add("no cipher suite", shaped(NONE, NONE, bytes(0)));
        add("half a cipher suite", shaped(NONE, bytes(0xc0, 0x2b, 0), bytes(0)));
        add("unknown cipher suite", shaped(NONE, bytes(0xfe, 0xfe), bytes(0)));
        add("no compression", shaped(NONE, SUITES, NONE));
        add("other compression", shaped(NONE, SUITES, bytes(1)));
        add("session id of 32", shaped(new byte[32], SUITES, bytes(0)));
        add("session id of 33", shaped(new byte[33], SUITES, bytes(0)));
        byte[] whole = body(0x0303, NONE, SUITES, bytes(0), join(SIGNATURES, GROUPS));
        add("a byte too few",
                record(22, 0x0301, handshake(1, Arrays.copyOf(whole, whole.length - 1))));
        add("a byte too many", record(22, 0x0301, handshake(1, join(whole, bytes(0)))));
        add("body of ten bytes", record(22, 0x0301, handshake(1, new byte[10])));
        add("empty body", record(22, 0x0301, handshake(1, NONE)));
        add("extension beyond the list", sent(bytes(0, 13, 0, 9, 0)));
        add("half an extension header", sent(bytes(0, 13, 0)));
        add("seventeen thousand bytes", sent(join(SIGNATURES, extension(21, new byte[17000]))));
    }

    static void records() {
        byte[] head = Arrays.copyOf(OLD, 20);
        byte[] tail = Arrays.copyOfRange(OLD, 20, OLD.length);
        add("two records", join(record(22, 0x0301, head), record(22, 0x0301, tail)));
        add("header split", join(record(22, 0x0301, Arrays.copyOf(OLD, 2)),
                record(22, 0x0301, Arrays.copyOfRange(OLD, 2, OLD.length))));
        add("empty record between", join(record(22, 0x0301, head), record(22, 0x0301, NONE),
                record(22, 0x0301, tail)));
        add("alert between", join(record(22, 0x0301, head), record(21, 0x0303, bytes(1, 0))));
        add("data between", join(record(22, 0x0301, head), record(23, 0x0303, bytes(1, 0))));
        add("old record between", join(record(22, 0x0301, head), record(22, 0x0201, tail)));
        add("two hellos in a record", record(22, 0x0301, join(OLD, OLD)));
        add("bytes after the record", join(TLS_12, bytes(1, 2, 3, 4, 5, 6)));
        add("record version 0x0200", record(22, 0x0200, OLD));
        add("record version 0x0304", record(22, 0x0304, OLD));
        add("record version 0x0400", record(22, 0x0400, OLD));
        add("record type 19", record(19, 0x0303, OLD));
        add("record type 24", record(24, 0x0303, OLD));
        add("empty record", record(22, 0x0303, NONE));
        add("record of 33088, cut", bytes(22, 3, 1, 0x81, 0x40, 1, 0, 0, 40));
        add("record of 33089", bytes(22, 3, 1, 0x81, 0x41, 1, 0, 0, 40));
        add("message of 32768, cut", record(22, 0x0301, bytes(1, 0, 0x80, 0, 3, 3)));
        add("message of 32769", record(22, 0x0301, bytes(1, 0, 0x80, 1, 3, 3)));
        add("message of a megabyte", record(22, 0x0301, bytes(1, 16, 0, 0, 3, 3)));
        add("not a hello", record(22, 0x0303, handshake(14, NONE)));
        add("unknown message", record(22, 0x0303, handshake(99, NONE)));
        add("change cipher spec first", join(record(20, 0x0303, bytes(1)), TLS_12));
        add("data", record(23, 0x0303, bytes(1)));
        add("data, header only", bytes(23, 3, 3, 0, 1));
        add("fatal alert", record(21, 0x0303, bytes(2, 40)));
        add("warning", record(21, 0x0303, bytes(1, 100)));
        add("close_notify", record(21, 0x0303, bytes(1, 0)));
        add("fatal close_notify", record(21, 0x0303, bytes(2, 0)));
        add("user_canceled", record(21, 0x0303, bytes(1, 90)));
        add("user_canceled, then a hello", join(record(21, 0x0303, bytes(1, 90)), TLS_12));
        add("alert of no bytes", record(21, 0x0303, NONE));
        add("alert of one byte", record(21, 0x0303, bytes(1)));
        add("alert of three bytes", record(21, 0x0303, bytes(1, 0, 0)));
    }

    static void others() {
        add("old form of 1.2", join(bytes(0x80, 28, 1, 3, 3, 0, 3, 0, 0, 0, 16, 0, 0, 0x9e),
                new byte[16]));
        add("old form of 1.0", join(bytes(0x80, 28, 1, 3, 1, 0, 3, 0, 0, 0, 16, 0, 0, 0x2f),
                new byte[16]));
        add("old form of 2.0", join(bytes(0x80, 28, 1, 0, 2, 0, 3, 0, 0, 0, 16, 7, 0, 0xc0),
                new byte[16]));
        add("old form, cut", bytes(0x80, 28, 1, 3, 3));
        add("HTTP", "GET / HTTP/1.1\r\nHost: x\r\n\r\n".getBytes());
        add("a line", "hello\r\n".getBytes());
        add("ones", bytes(255, 255, 255, 255, 255, 255, 255, 255));
        add("zeros", new byte[16]);
        add("nothing", NONE);
        add("four letters", "GET ".getBytes());
        add("one byte", bytes(22));
        add("half a hello", Arrays.copyOf(TLS_13, TLS_13.length / 2));
        cut("nothing, then the end", NONE);
        cut("four bytes, then the end", "GET ".getBytes());
        cut("four bytes of a record, then the end", bytes(22, 3, 1, 0));
        cut("five letters, then the end", "GET /".getBytes());
        cut("half a hello, then the end", Arrays.copyOf(TLS_13, TLS_13.length / 2));
        cut("half the old form, then the end", bytes(0x80, 28, 1, 3, 3));
        cut("a hello, then the end", TLS_12);
    }

    /**
     * Each of the 256 message types, in the form given, sent and then ended: which answer comes
     * for which types.
     */
    static void types(HttpsServer server, String what, IntFunction<byte[]> message)
            throws Exception {
        Map<String, List<Integer>> answers = new TreeMap<>();
        for (int type = 0; type < 256; type++) {
            answers.computeIfAbsent(answer(server, message.apply(type), true, false),
                    key -> new ArrayList<>()).add(type);
        }
        answers.forEach((answer, types) -> System.out.println(
                what + " " + answer + ": " + (types.size() > 40 ? types.size() + " types" : types)));
    }

    static String answer(HttpsServer server, byte[] send, boolean end, boolean slowly)
            throws Exception {
        try (Socket client = new Socket(InetAddress.getLoopbackAddress(),
                server.getAddress().getPort())) {
            client.setSoTimeout(1000);
            OutputStream out = client.getOutputStream();
            if (slowly) {
                for (byte one : send) {
                    out.write(one);
                    Thread.sleep(2);
                }
            } else {
                out.write(send);
            }
            if (end) {
                client.shutdownOutput();
            }
            ByteArrayOutputStream got = new ByteArrayOutputStream();
            String how = "closed";
            try {
                InputStream in = client.getInputStream();
                in.transferTo(got);
            } catch (SocketTimeoutException e) {
                how = "silent";
            } catch (SocketException e) {
                how = "reset";
            }
            byte[] reply = got.toByteArray();
            // A ServerHello: see the class comment.
            if (reply.length > 100 && reply[0] == 22 && reply[5] == 2) {
                reply = bytes(21, 3, 3, 0, 2, 2, 40);
            }
            return HexFormat.of().formatHex(reply) + " " + how;
        }
    }

    interface Choice {
        void make(HttpsConfigurator configurator, HttpsParameters params);
    }

    static SSLParameters chosen(HttpsConfigurator configurator, String... protocols) {
        SSLParameters params = configurator.getSSLContext().getDefaultSSLParameters();
        params.setProtocols(protocols);
        return params;
    }

    static HttpsServer serving(Choice choice) throws Exception {
        HttpsServer server = HttpsServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0, "/", exchange -> {
                    System.out.println("A HANDLER RAN");
                    exchange.close();
                });
        server.setHttpsConfigurator(new HttpsConfigurator(SSLContext.getDefault()) {
            @Override public void configure(HttpsParameters params) {
                choice.make(this, params);
            }
        });
        return server;
    }

    /** Runs one choice against a hello of each version and the ones that depend on it. */
    static void choice(String what, Choice choice) throws Exception {
        HttpsServer server = serving(choice);
        server.start();
        StringBuilder line = new StringBuilder(what);
        for (Case sent : new Case[] {new Case("1.3", TLS_13, false),
                new Case("1.2", TLS_12, false),
                new Case("old 1.0", oldForm(3, 1), false),
                new Case("old 2.0", oldForm(0, 2), false),
                new Case("old 1.2", oldForm(3, 3), false),
                new Case("old, short", bytes(0x80, 5, 1, 3, 1, 0, 0), false)}) {
            line.append(" | ").append(sent.name()).append(": ")
                    .append(answer(server, sent.send(), false, false));
        }
        System.out.println(line);
        server.stop(0);
    }

    static void protocols(String... names) throws Exception {
        choice("protocols " + Arrays.toString(names),
                (c, p) -> p.setSSLParameters(chosen(c, names)));
    }

    @SuppressWarnings("deprecation")
    static void listed(String... names) throws Exception {
        choice("deprecated protocols " + Arrays.toString(names), (c, p) -> p.setProtocols(names));
    }

    @SuppressWarnings("deprecation")
    static void suites(String... names) throws Exception {
        choice("suites " + Arrays.toString(names), (c, p) -> p.setCipherSuites(names));
    }

    @SuppressWarnings("deprecation")
    static void choices() throws Exception {
        choice("nothing set", (c, p) -> {});
        protocols("TLSv1.3");
        protocols("TLSv1.2");
        protocols("TLSv1.2", "TLSv1.3", "TLSv1.2");
        protocols("TLSv1.1");
        protocols("TLSv1");
        protocols("SSLv3");
        protocols("SSLv2Hello");
        protocols("SSLv2Hello", "TLSv1.2", "TLSv1.3");
        protocols();
        protocols("NOPE");
        protocols("TLSv1.2", null);
        protocols("");
        choice("null protocols", (c, p) -> p.setSSLParameters(new SSLParameters()));
        choice("changed after it is set", (c, p) -> {
            SSLParameters params = chosen(c, "TLSv1.3");
            p.setSSLParameters(params);
            params.setProtocols(new String[] {"TLSv1.2"});
        });
        choice("bad, then good", (c, p) -> {
            p.setSSLParameters(chosen(c, "NOPE"));
            p.setSSLParameters(chosen(c, "TLSv1.2"));
        });
        choice("client auth", (c, p) -> {
            SSLParameters params = c.getSSLContext().getDefaultSSLParameters();
            params.setProtocols(new String[] {"TLSv1.2"});
            p.setNeedClientAuth(true);
            p.setSSLParameters(params);
        });

        listed("TLSv1.2");
        listed("TLSv1.3");
        listed("NOPE");
        listed("TLSv1.2", "NOPE");
        listed("TLSv1.1", "TLSv1.2");
        listed();
        choice("deprecated null", (c, p) -> {
            p.setProtocols(null);
            p.setCipherSuites(null);
        });
        suites("TLS_AES_128_GCM_SHA256");
        suites("TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384");
        suites("TLS_EMPTY_RENEGOTIATION_INFO_SCSV");
        suites("TLS_DH_anon_WITH_AES_128_GCM_SHA256");
        suites("TLS_ECDH_anon_WITH_NULL_SHA", "TLS_AES_256_GCM_SHA384");
        suites("TLS_RSA_WITH_NULL_SHA256");
        suites("SSL_RSA_WITH_3DES_EDE_CBC_SHA");
        suites("SSL_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384");
        suites("TLS_AES_128_GCM_SHA256", "NO_SUCH_SUITE");
        suites("NO_SUCH_SUITE");
        suites((String) null);
        suites("");
        suites();
        choice("suites and protocols apart", (c, p) -> {
            p.setCipherSuites(new String[] {"TLS_AES_128_GCM_SHA256"});
            p.setProtocols(new String[] {"TLSv1.2"});
        });
        choice("unknown suite, known protocol", (c, p) -> {
            p.setCipherSuites(new String[] {"NOPE"});
            p.setProtocols(new String[] {"TLSv1.2"});
        });
        choice("known suite, unknown protocol", (c, p) -> {
            p.setProtocols(new String[] {"NOPE"});
            p.setCipherSuites(new String[] {"TLS_AES_128_GCM_SHA256"});
        });
        choice("SSLParameters then deprecated", (c, p) -> {
            p.setSSLParameters(chosen(c, "TLSv1.2"));
            p.setProtocols(new String[] {"TLSv1.3"});
            p.setCipherSuites(new String[] {"TLS_AES_128_GCM_SHA256"});
        });
        choice("deprecated then SSLParameters", (c, p) -> {
            p.setProtocols(new String[] {"TLSv1.2"});
            p.setSSLParameters(c.getSSLContext().getDefaultSSLParameters());
        });
        choice("SSLParameters null", (c, p) -> {
            p.setSSLParameters(null);
            p.setProtocols(new String[] {"TLSv1.2"});
        });
        choice("SSLParameters then null", (c, p) -> {
            p.setSSLParameters(chosen(c, "TLSv1.2"));
            p.setSSLParameters(null);
        });
        choice("set, null, deprecated", (c, p) -> {
            p.setSSLParameters(chosen(c, "TLSv1.2"));
            p.setSSLParameters(null);
            p.setProtocols(new String[] {"TLSv1.3"});
        });
    }

    public static void main(String[] args) throws Exception {
        hellos();
        records();
        others();
        HttpsServer server = serving((c, p) ->
                p.setSSLParameters(c.getSSLContext().getDefaultSSLParameters()));
        // Enough threads for the clients that stay silent, which a JVM reads on the executor.
        ExecutorService pool = Executors.newCachedThreadPool();
        server.setExecutor(pool);
        server.start();
        // Unprinted: a JVM loads its TLS classes on the first hello, which can take a while.
        answer(server, TLS_13, false, false);
        for (Case one : CASES) {
            System.out.println(one.name() + ": " + answer(server, one.send(), one.end(), false));
        }
        System.out.println("byte by byte 1.2: " + answer(server, TLS_12, false, true));
        System.out.println("byte by byte 1.3: " + answer(server, TLS_13, false, true));
        System.out.println("byte by byte HTTP: "
                + answer(server, "GET /".getBytes(), false, true));
        types(server, "a header of type",
                type -> record(22, 0x0301, bytes(type, 0, 0, 16)));
        types(server, "a whole empty message of type",
                type -> record(22, 0x0301, bytes(type, 0, 0, 0)));
        types(server, "a whole old form of type",
                type -> bytes(0x80, 5, type, 3, 3, 0, 0));
        types(server, "an old form cut short of type",
                type -> bytes(0x80, 64, type, 3, 3, 0, 0));
        types(server, "a whole old form of version 2 and type",
                type -> bytes(0x80, 5, type, 2, 0, 0, 0));
        server.stop(0);
        pool.shutdownNow();
        choices();
    }
}

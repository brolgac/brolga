import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLContext;

/**
 * Runs natively only: what the HTTPS server here does where a JVM's does otherwise. Clients that
 * are slow, silent or greedy hold up nobody and are given up in time, and a server told of a key
 * says that it cannot use one.
 */
public class HttpsServerSlowClients {
    /** A hello of TLS 1.2, which the server answers with handshake_failure. */
    static final byte[] HELLO = HexFormat.of().parseHex("16030100" + "2f" + "0100002b0303"
            + "00".repeat(32) + "00" + "0002c02b" + "0100" + "0000");
    static final String REFUSED = "15030300020228";

    static Socket open(HttpsServer server, byte[] send) throws IOException {
        Socket client = new Socket(InetAddress.getLoopbackAddress(),
                server.getAddress().getPort());
        client.getOutputStream().write(send);
        return client;
    }

    /** Whether the server closes the connection within the time, whatever it says first. */
    static boolean ends(Socket client, int millis) throws IOException {
        client.setSoTimeout(millis);
        try {
            InputStream in = client.getInputStream();
            while (in.read() >= 0) {
            }
            return true;
        } catch (SocketTimeoutException e) {
            return false;
        } catch (SocketException reset) {
            return true;
        }
    }

    /** Whether a client that sends a whole hello at once is answered well within the window. */
    static boolean answers(HttpsServer server) throws IOException {
        try (Socket client = open(server, HELLO)) {
            client.setSoTimeout(10_000);
            return REFUSED.equals(HexFormat.of().formatHex(client.getInputStream().readAllBytes()));
        } catch (SocketTimeoutException | SocketException e) {
            return false;
        }
    }

    static HttpsServer server(java.util.concurrent.Executor executor) throws Exception {
        HttpsServer server = HttpsServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 1000, "/", exchange -> {
                    System.out.println("A HANDLER RAN");
                    exchange.close();
                });
        server.setHttpsConfigurator(new HttpsConfigurator(SSLContext.getDefault()));
        server.setExecutor(executor);
        server.start();
        return server;
    }

    static void close(List<Socket> clients) throws IOException {
        for (Socket client : clients) {
            client.close();
        }
        clients.clear();
    }

    static void besideOthers(String what, java.util.concurrent.Executor executor)
            throws Exception {
        HttpsServer server = server(executor);
        List<Socket> clients = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            clients.add(open(server, new byte[0]));
            clients.add(open(server, new byte[] {HELLO[0]}));
            clients.add(open(server, java.util.Arrays.copyOf(HELLO, HELLO.length / 2)));
            clients.add(open(server, "GET / HTTP/1.1\r\n\r\n".getBytes()));
        }
        long start = System.nanoTime();
        System.out.println(what + ", beside slow and silent clients " + answers(server)
                + " " + (System.nanoTime() - start < 5_000_000_000L));
        try (Socket slow = open(server, new byte[0])) {
            OutputStream out = slow.getOutputStream();
            for (byte b : HELLO) {
                out.write(b);
                Thread.sleep(5);
            }
            slow.setSoTimeout(10_000);
            System.out.println(what + ", a byte at a time "
                    + REFUSED.equals(HexFormat.of().formatHex(slow.getInputStream().readAllBytes())));
        }
        server.stop(0);
        close(clients);
    }

    /** With a second for a hello, every client that does not finish one is given up. */
    static void window() throws Exception {
        System.setProperty("sun.net.httpserver.maxReqTime", "1");
        HttpsServer server = server(null);
        System.clearProperty("sun.net.httpserver.maxReqTime");
        try (Socket silent = open(server, new byte[0]);
                Socket half = open(server, java.util.Arrays.copyOf(HELLO, HELLO.length / 2))) {
            System.out.println("a silent client is given up " + ends(silent, 10_000));
            System.out.println("half a hello is given up " + ends(half, 10_000));
        }
        try (Socket slow = open(server, new byte[0])) {
            int sent = 0;
            try {
                for (; sent < HELLO.length; sent++) {
                    slow.getOutputStream().write(HELLO[sent]);
                    Thread.sleep(200);
                }
            } catch (SocketException closed) {
                // The server closed while the client was still sending.
            }
            System.out.println("a dripped hello is given up " + ends(slow, 10_000));
        }
        server.stop(0);
    }

    static void fewPlaces() throws Exception {
        System.setProperty("jdk.httpserver.maxConnections", "3");
        HttpsServer server = server(null);
        System.clearProperty("jdk.httpserver.maxConnections");
        List<Socket> clients = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            clients.add(open(server, new byte[0]));
        }
        System.out.println("beside more clients than it keeps " + answers(server));
        System.out.println("the longest waiting made room " + ends(clients.get(0), 5_000));
        server.stop(0);
        close(clients);
    }

    /**
     * 800 hellos one byte short of the longest are past what the connections may hold together,
     * which is 32 MiB beyond 16 KiB each.
     */
    static void largeHellos() throws Exception {
        // So long a time for a hello that only the memory can close a connection here.
        System.setProperty("sun.net.httpserver.maxReqTime", "600");
        HttpsServer server = server(null);
        System.clearProperty("sun.net.httpserver.maxReqTime");
        byte[] large = new byte[5 + 4 + 32_767];
        // One record, and in it a message that announces 32,768 bytes.
        large[0] = 22;
        large[1] = 3;
        large[2] = 1;
        large[3] = (byte) (32_771 >> 8);
        large[4] = (byte) 32_771;
        large[5] = 1;
        large[7] = (byte) (32_768 >> 8);
        List<Socket> clients = new ArrayList<>();
        for (int i = 0; i < 800; i++) {
            try {
                clients.add(open(server, large));
            } catch (IOException closed) {
                // Closed while it was still sending.
            }
        }
        System.out.println("answers beside many large hellos " + answers(server));
        // The server may still be reading, so this looks until one has been dropped.
        long until = System.nanoTime() + 60_000_000_000L;
        boolean dropped = false;
        while (!dropped && System.nanoTime() < until) {
            for (int i = clients.size() - 1; i >= 0 && !dropped; i--) {
                dropped = ends(clients.get(i), 1);
            }
        }
        System.out.println("some were not kept " + dropped);
        server.stop(0);
        close(clients);
    }

    static void keys() throws Exception {
        for (String property : new String[] {"javax.net.ssl.keyStore",
                "javax.net.ssl.keyStoreType", "javax.net.ssl.keyStoreProvider"}) {
            HttpsServer server = HttpsServer.create(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            HttpsConfigurator configurator = new HttpsConfigurator(SSLContext.getDefault());
            System.setProperty(property, "anything");
            try {
                server.setHttpsConfigurator(configurator);
                System.out.println("SET");
            } catch (UnsupportedOperationException e) {
                System.out.println(e.getMessage());
            }
            System.out.println(server.getHttpsConfigurator());
            System.clearProperty(property);
            server.setHttpsConfigurator(configurator);
            System.setProperty(property, "anything");
            try {
                server.start();
                System.out.println("STARTED");
            } catch (UnsupportedOperationException e) {
                System.out.println(e.getMessage());
            }
            System.clearProperty(property);
            server.start();
            System.out.println("started without it");
            server.stop(0);
        }
        // With no configurator there is no context, so a key would not be used on a JVM either.
        System.setProperty("javax.net.ssl.keyStore", "anything");
        HttpsServer without = HttpsServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        without.start();
        System.out.println("started with no configurator");
        without.stop(0);
        System.clearProperty("javax.net.ssl.keyStore");
    }

    public static void main(String[] args) throws Exception {
        keys();
        besideOthers("with no executor", null);
        ExecutorService one = Executors.newSingleThreadExecutor();
        besideOthers("with one thread", one);
        one.shutdown();
        window();
        fewPlaces();
        if (!"no".equals(System.getenv("HTTP_LARGE_HEADS"))) {
            largeHellos();
        }
    }
}

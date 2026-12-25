package relay;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

/** Runs one group of scenarios against a relay, prints what comes back, and stops the relay. */
public final class Client {
    private static int port;

    private final Socket socket = new Socket();
    private final InputStream in;

    private Client() throws IOException {
        this(0);
    }

    private Client(int receiveBuffer) throws IOException {
        if (receiveBuffer > 0) {
            socket.setReceiveBufferSize(receiveBuffer);
        }
        socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 30_000);
        socket.setSoTimeout(60_000);
        socket.setTcpNoDelay(true);
        in = socket.getInputStream();
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        port = Integer.parseInt(args[0]);
        try {
            switch (args[1]) {
                case "requests" -> requests();
                case "upstream" -> upstream();
                case "absent" -> absent();
                case "idle" -> idle();
                case "leaving" -> leaving();
                default -> throw new IllegalArgumentException(args[1]);
            }
        } finally {
            Client last = new Client();
            last.send("POST /quit HTTP/1.1\r\nContent-Length: 0\r\n\r\n");
            last.rest("quit");
        }
    }

    private static String get(String target) {
        return "GET " + target + " HTTP/1.1\r\nHost: relay\r\n\r\n";
    }

    private void send(String text) throws IOException {
        socket.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String shown(byte[] bytes) {
        if (bytes.length > 4000) {
            CRC32 crc = new CRC32();
            crc.update(bytes);
            return bytes.length + " bytes, crc " + crc.getValue();
        }
        return new String(bytes, StandardCharsets.UTF_8).replace("\r", "\\r").replace("\n", "\\n");
    }

    /** Prints one answer: its head, then as many bytes as the head announces. */
    private void reply(String label) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        while (!head.toString("ISO-8859-1").endsWith("\r\n\r\n")) {
            int b = in.read();
            if (b < 0) {
                System.out.println(label + ": end after " + shown(head.toByteArray()));
                return;
            }
            head.write(b);
        }
        String text = head.toString("ISO-8859-1");
        int from = text.indexOf("Content-Length: ") + 16;
        int length = Integer.parseInt(text.substring(from, text.indexOf('\r', from)));
        System.out.println(label + ": " + shown(head.toByteArray()) + shown(in.readNBytes(length)));
    }

    /** Prints everything up to the end of the stream and closes. */
    private void rest(String label) throws IOException {
        System.out.println(label + " rest: " + shown(in.readAllBytes()));
        socket.close();
    }

    private static void one(String label, String request) throws IOException {
        Client client = new Client();
        client.send(request);
        client.reply(label);
        client.socket.close();
    }

    private static void refused(String label, String request) throws IOException {
        Client client = new Client();
        client.send(request);
        client.rest(label);
    }

    private static void requests() throws IOException, InterruptedException {
        Client kept = new Client();
        kept.send(get("/items"));
        kept.reply("items");
        kept.send(get("/items?min=4&tag=odd"));
        kept.reply("filtered on the same connection");
        kept.send(get("/items?tag=none&min=1e9"));
        kept.reply("nothing left");
        kept.send(get("/items?min=x"));
        kept.reply("bad parameter");
        kept.send(get("/elsewhere"));
        kept.reply("not found");
        kept.send(get("/items") + get("/items?min=8"));
        kept.reply("first of two in one packet");
        kept.reply("second of two in one packet");
        String slow = "POST /echo HTTP/1.1\r\nContent-Type: a/b\r\nContent-Length: 5\r\n\r\nhello";
        for (int i = 0; i < slow.length(); i++) {
            kept.send(slow.substring(i, i + 1));
            Thread.sleep(2);
        }
        kept.reply("a byte at a time");
        kept.send("POST /echo HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n"
                + "4\r\nchun\r\n3\r\nked\r\n0\r\n\r\n" + get("/items?min=9"));
        kept.reply("chunked request");
        kept.reply("request behind a chunked one");
        kept.send("DELETE /items HTTP/1.1\r\n\r\n");
        kept.reply("unsupported method");
        kept.send("GET /items?min=9 HTTP/1.1\r\nConnection: close\r\n\r\n");
        kept.reply("close asked");
        kept.rest("close asked");

        refused("HTTP/1.0", "GET /items?min=9 HTTP/1.0\r\n\r\n");
        refused("no request line", "GARBAGE\r\n\r\n");
        refused("empty head", "\r\n\r\n");
        refused("bare line feed", "GET / HTTP/1.1\n\n");
        refused("other version", "GET / HTTP/2.0\r\n\r\n");
        refused("bad header", "GET / HTTP/1.1\r\nno colon\r\n\r\n");
        refused("bad length", "POST /echo HTTP/1.1\r\nContent-Length: -1\r\n\r\n");
        refused("two lengths",
                "POST /echo HTTP/1.1\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\nab");
        refused("length and chunked",
                "POST /echo HTTP/1.1\r\nContent-Length: 1\r\nTransfer-Encoding: chunked\r\n\r\n");
        refused("other coding", "POST /echo HTTP/1.1\r\nTransfer-Encoding: gzip\r\n\r\n");
        refused("bad chunk", "POST /echo HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n");
        refused("head too large", "GET / HTTP/1.1\r\nX: " + "x".repeat(20000) + "\r\n\r\n");
        refused("body too large", "POST /echo HTTP/1.1\r\nContent-Length: 2000000\r\n\r\n"
                + "y".repeat(100_000));
        refused("chunks too large",
                "POST /echo HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n200000\r\n");

        Client leaver = new Client();
        leaver.send("GET /items HTTP/1.1\r\nHo");
        leaver.socket.close();
        one("after a client left mid request", get("/items?min=9"));
    }

    private static void upstream() throws IOException {
        Client kept = new Client();
        for (String path : new String[] {
            "/chunked", "/pieces", "/never", "/items", "/short", "/items", "/drop", "/items",
            "/closing", "/items", "/until-close", "/items", "/bad", "/garbage", "/items"
        }) {
            kept.send(get(path));
            kept.reply(path);
        }
        // A request that is not repeatable is not sent again when the kept connection has closed.
        kept.send(get("/closing"));
        kept.reply("closing again");
        kept.send("POST /echo HTTP/1.1\r\nContent-Length: 2\r\n\r\nhi");
        kept.reply("post on a stale connection");
        kept.send("POST /echo HTTP/1.1\r\nContent-Length: 2\r\n\r\nhi");
        kept.reply("post on a new one");
        kept.socket.close();
        one("a second client on the kept upstream", get("/items?min=9"));
    }

    private static void absent() throws IOException {
        Client kept = new Client();
        kept.send(get("/items"));
        kept.reply("no upstream");
        kept.send("POST /echo HTTP/1.1\r\nContent-Length: 2\r\n\r\nhi");
        kept.reply("still none");
        kept.socket.close();
    }

    private static void idle() throws IOException {
        Client silent = new Client();
        silent.send(get("/items?min=9"));
        silent.reply("then silent");
        silent.rest("idle");
        refused("half a request", "GET /items HT");
    }

    private static void leaving() throws IOException {
        Client big = new Client(4096);
        big.send(get("/big"));
        System.out.println("took " + shown(big.in.readNBytes(100)));
        big.socket.setSoLinger(true, 0);
        big.socket.close();
        one("after a reset mid answer", get("/items?min=9"));

        Client early = new Client();
        early.send(get("/pieces"));
        early.socket.close();
        one("after a client left before its answer", get("/items?min=9"));

        Client half = new Client();
        half.send(get("/pieces"));
        half.socket.shutdownOutput();
        half.reply("half closed");
        half.rest("half closed");

        Client whole = new Client();
        whole.send(get("/big"));
        whole.reply("the whole big answer");
        whole.socket.close();
    }
}

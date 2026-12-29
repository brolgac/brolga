import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.TreeSet;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * The same ordinary connection with the peer's bytes cut up at every position: split in two,
 * one byte at a time, joined, ended by the peer or reset after each byte count. The client's
 * socket is layered over one that does this, so every position runs in this process. TlsBytesRules
 * also ends the stream early.
 *
 * <p>With `TLS_BYTES=all` every position; else the first ones, each around a record's edge and
 * every 61st.
 */
public class TlsBytes {
    enum Way { JOINED, SINGLE, SPLIT, END, RESET }

    /** A connected socket whose input delivers the peer's bytes in the pieces the way asks for. */
    static final class Feed extends Socket {
        final Socket inner;
        final Way way;
        final int position;
        /** Peer bytes handed out, and whether the end or the reset was reached. */
        int delivered;
        boolean cut;
        /** Where each record of the peer's started, as counted from the bytes handed out. */
        final TreeSet<Integer> edges = new TreeSet<>();
        private int nextEdge;
        private int header;
        private int length;

        Feed(int port, Way way, int position) throws IOException {
            inner = new Socket(InetAddress.getLoopbackAddress(), port);
            inner.setTcpNoDelay(true);
            this.way = way;
            this.position = position;
        }

        private void follow(byte[] bytes, int offset, int count) {
            for (int i = 0; i < count; i++) {
                int at = delivered + i;
                if (at == nextEdge) {
                    edges.add(at);
                    header = 0;
                    length = 0;
                    nextEdge = -1;
                }
                if (header < 5) {
                    if (header >= 3) {
                        length = length << 8 | bytes[offset + i] & 255;
                    }
                    if (++header == 5) {
                        nextEdge = at + 1 + length;
                    }
                }
            }
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return new FilterInputStream(inner.getInputStream()) {
                @Override
                public int read() {
                    throw new AssertionError("a TLS client reads in blocks");
                }

                @Override
                public int read(byte[] bytes) throws IOException {
                    return read(bytes, 0, bytes.length);
                }

                @Override
                public int read(byte[] bytes, int offset, int wanted) throws IOException {
                    if ((way == Way.END || way == Way.RESET) && delivered == position) {
                        cut = true;
                        if (way == Way.RESET) {
                            throw new SocketException("Connection reset");
                        }
                        return -1;
                    }
                    int most = wanted;
                    if (way == Way.SINGLE) {
                        most = 1;
                    } else if ((way != Way.JOINED) && delivered < position) {
                        most = Math.min(wanted, position - delivered);
                    }
                    int count = in.read(bytes, offset, most);
                    // Joined: whatever else has arrived comes in the same piece.
                    while ((way == Way.JOINED || way == Way.SPLIT && delivered >= position)
                            && count > 0 && count < most && in.available() > 0) {
                        int more = in.read(bytes, offset + count, most - count);
                        if (more < 0) {
                            break;
                        }
                        count += more;
                    }
                    if (count > 0) {
                        follow(bytes, offset, count);
                        delivered += count;
                    }
                    return count;
                }
            };
        }

        @Override public OutputStream getOutputStream() throws IOException { return inner.getOutputStream(); }
        @Override public boolean isConnected() { return inner.isConnected(); }
        @Override public boolean isClosed() { return inner.isClosed(); }
        @Override public InetAddress getInetAddress() { return inner.getInetAddress(); }
        @Override public int getPort() { return inner.getPort(); }
        @Override public void setSoTimeout(int value) throws SocketException { inner.setSoTimeout(value); }
        @Override public int getSoTimeout() throws SocketException { return inner.getSoTimeout(); }
        @Override public void shutdownInput() throws IOException { inner.shutdownInput(); }
        @Override public void shutdownOutput() throws IOException { inner.shutdownOutput(); }
        @Override public void close() throws IOException { inner.close(); }
    }

    static final class Outcome {
        String said;
        Feed feed;
    }

    /** Connects, reads to the end and closes, against a peer that sends `abcdef` and its end. */
    static Outcome exchange(int port, Way way, int position) throws IOException {
        Outcome outcome = new Outcome();
        outcome.feed = new Feed(port, way, position);
        StringBuilder data = new StringBuilder();
        String step = "handshake";
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        try (SSLSocket socket = (SSLSocket) factory.createSocket(outcome.feed, "localhost", port, true)) {
            // A bound on every wait: none may be needed.
            socket.setSoTimeout(60_000);
            socket.startHandshake();
            step = "read";
            InputStream in = socket.getInputStream();
            byte[] bytes = new byte[64];
            int count;
            try {
                while ((count = in.read(bytes)) >= 0) {
                    for (int i = 0; i < count; i++) {
                        data.append((char) bytes[i]);
                    }
                }
            } finally {
                // A JVM would resume the session, and resumed handshakes have other bytes to cut.
                // Its ticket arrives with the data.
                socket.getSession().invalidate();
            }
            outcome.said = "read '" + data + "' then the end";
        } catch (SocketTimeoutException waited) {
            outcome.said = "waited without end in " + step;
        } catch (IOException failed) {
            outcome.said = step.equals("read") ? "read '" + data + "' then IOException"
                    : "handshake IOException";
        }
        return outcome;
    }

    static final String WHOLE = "read 'abcdef' then the end";

    /**
     * What the peer's early end may give. Where it ends the stream between two records without a
     * close_notify, a read throws (RFC 8446, 6.1).
     */
    static boolean honest(Way way, boolean cut, String said) {
        if (way == Way.SPLIT || !cut) {
            return said.equals(WHOLE);
        }
        return said.endsWith("IOException");
    }

    /** The whole exchange, unbroken: what the ways that cut it take their positions from. */
    static Outcome whole(String version, int port) throws IOException {
        Outcome whole = exchange(port, Way.JOINED, 0);
        if (!whole.said.equals(WHOLE)) {
            throw new AssertionError(version + " joined: " + whole.said);
        }
        return whole;
    }

    static void walk(String version, int port, boolean all) throws IOException {
        Outcome whole = whole(version, port);
        String single = exchange(port, Way.SINGLE, 0).said;
        if (!single.equals(WHOLE)) {
            throw new AssertionError(version + " one byte at a time: " + single);
        }
        System.out.println(version + " joined and one byte at a time: " + WHOLE);
        for (Way way : new Way[] {Way.SPLIT, Way.RESET}) {
            positions(version, port, all, whole, way);
            System.out.println(version + " " + way + ": as listed, at each stage");
        }
    }

    static void positions(String version, int port, boolean all, Outcome whole, Way way)
            throws IOException {
        TreeSet<Integer> edges = whole.feed.edges;
        int total = whole.feed.delivered;
        TreeSet<String> seen = new TreeSet<>();
        int positions = 0;
        // A little past the whole, since a signature's length varies.
        for (int at = way == Way.SPLIT ? 1 : 0; at <= total; at++) {
            Integer before = edges.floor(at + 2);
            if (!all && at > 8 && at % 61 != 0 && (before == null || at - before > 6)
                    && at < total - 2) {
                continue;
            }
            positions++;
            Outcome got = exchange(port, way, at);
            if (!honest(way, got.feed.cut, got.said)) {
                throw new AssertionError(version + " " + way + " at " + at + ": " + got.said);
            }
            seen.add(got.said.startsWith("read ") && got.said.endsWith(" then the end")
                    && got.feed.cut ? "silent end" : got.said);
        }
        if (positions < (all ? total : 20)) {
            throw new AssertionError(version + ": only " + positions + " positions");
        }
        // The positions must have reached each stage of the connection.
        boolean silent = seen.remove("silent end");
        if (silent || way != Way.SPLIT && !seen.contains("handshake IOException")) {
            throw new AssertionError(version + " " + way + ": silent " + silent + " " + seen);
        }
    }

    /** Sends and gets back more than any few bytes, through writes the kernel takes in pieces. */
    static void echo(int port) throws IOException {
        byte[] sent = new byte[40000];
        for (int i = 0; i < sent.length; i++) {
            // No record of it repeats another, so bytes sent twice are seen.
            sent[i] = (byte) (i * 7 + i / 251);
        }
        for (int round = 0; round < 3; round++) {
            try (Socket socket = SSLSocketFactory.getDefault().createSocket("localhost", port)) {
                socket.setSoTimeout(60_000);
                OutputStream out = socket.getOutputStream();
                InputStream in = socket.getInputStream();
                // One write of more than two records, from an offset.
                out.write(sent, 1, sent.length - 1);
                byte[] back = in.readNBytes(sent.length - 1);
                if (back.length != sent.length - 1) {
                    throw new AssertionError("echoed " + back.length);
                }
                for (int i = 0; i < back.length; i++) {
                    if (back[i] != sent[i + 1]) {
                        throw new AssertionError("echo differs at " + i);
                    }
                }
            }
        }
        System.out.println("echoed 119997 bytes");
    }

    public static void main(String[] args) throws IOException {
        int echo = Integer.parseInt(System.getenv("TLS_ECHO_PORT"));
        // For the runs that send SIGTERM during a call.
        if (System.getenv("TLS_STOP_AT") != null) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook")));
        }
        if (System.getenv("TLS_ECHO_ONLY") != null) {
            echo(echo);
            return;
        }
        boolean all = "all".equals(System.getenv("TLS_BYTES"));
        walk("TLSv1.3", Integer.parseInt(System.getenv("TLS_ENDED_PORT")), all);
        walk("TLSv1.2", Integer.parseInt(System.getenv("TLS_ENDED12_PORT")), all);
        echo(echo);
    }
}

/**
 * The peer resets or ends the stream after each byte count. This library's own rules; nothing is
 * compared here.
 */
class TlsBytesRules extends TlsBytes {
    public static void main(String[] args) throws IOException {
        if (!System.getProperty("java.vm.name").equals("brolgac")) {
            return;
        }
        boolean all = "all".equals(System.getenv("TLS_BYTES"));
        int port13 = Integer.parseInt(System.getenv("TLS_ENDED_PORT"));
        int port12 = Integer.parseInt(System.getenv("TLS_ENDED12_PORT"));
        Outcome whole13 = whole("TLSv1.3", port13);
        Outcome whole12 = whole("TLSv1.2", port12);
        for (Way way : new Way[] {Way.RESET, Way.END}) {
            positions("TLSv1.3", port13, all, whole13, way);
            positions("TLSv1.2", port12, all, whole12, way);
        }
    }
}

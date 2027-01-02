import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;

/**
 * {@code connections} virtual threads connect, send {@code perConnection} requests and start again.
 * Arguments: warm-up port, CRC-32 of the one right reply, connections, requests each, seconds
 * skipped, seconds measured. It prints {@code warm}, reads the port to measure from standard input,
 * and prints {@code window begins} and {@code window ends} around the seconds measured. A reply
 * that differs, a thread that fails or no reply in the seconds measured ends it with status 1.
 */
public final class LoadClient {
    private static final byte[] REQUEST =
            "GET /many?min=4 HTTP/1.1\r\nHost: relay\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
    /** The most connections of the warm-up, which is there to warm this client and the upstream. */
    private static final int WARMING = 64;

    /** A time and when its reply ended, both in nanoseconds. */
    private static final class Samples {
        long[] took = new long[16];
        long[] ended = new long[16];
        int count;

        void add(long from, long to) {
            if (count == took.length) {
                took = Arrays.copyOf(took, count * 2);
                ended = Arrays.copyOf(ended, count * 2);
            }
            took[count] = to - from;
            ended[count] = to;
            count++;
        }
    }

    private static long expected;

    public static void main(String[] args) throws Exception {
        expected = Long.parseLong(args[1]);
        int connections = Integer.parseInt(args[2]);
        int perConnection = Integer.parseInt(args[3]);
        long skip = Long.parseLong(args[4]) * 1_000_000_000L;
        long measure = Long.parseLong(args[5]) * 1_000_000_000L;
        long now = System.nanoTime();
        join(start(Integer.parseInt(args[0]), Math.min(connections, WARMING), perConnection,
                now + 3_000_000_000L, new ArrayList<>()));
        // The port to measure comes on standard input, once the warming relay has stopped.
        System.out.println("warm");
        int port = Integer.parseInt(new BufferedReader(new InputStreamReader(System.in)).readLine());
        long start = System.nanoTime();
        List<Samples> all = new ArrayList<>();
        List<Thread> threads =
                start(port, connections, perConnection, start + skip + measure, all);
        sleepUntil(start + skip);
        System.out.println("window begins");
        sleepUntil(start + skip + measure);
        System.out.println("window ends");
        join(threads);
        report("first second", all, start, start + 1_000_000_000L);
        report("steady", all, start + skip, start + skip + measure);
        long without = all.stream().filter(samples -> samples.count == 0).count();
        System.out.println("connections without a reply: " + without);
    }

    private static void sleepUntil(long time) throws InterruptedException {
        long left = time - System.nanoTime();
        if (left > 0) {
            Thread.sleep(left / 1_000_000, (int) (left % 1_000_000));
        }
    }

    private static List<Thread> start(int port, int connections, int perConnection, long until,
            List<Samples> all) {
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < connections; i++) {
            Samples samples = new Samples();
            all.add(samples);
            threads.add(Thread.ofVirtual().start(() -> {
                try {
                    load(port, perConnection, until, samples);
                } catch (Throwable e) {
                    System.out.println("failed: " + e);
                    System.exit(1);
                }
            }));
        }
        return threads;
    }

    private static void join(List<Thread> threads) throws InterruptedException {
        for (Thread thread : threads) {
            thread.join();
        }
    }

    private static void load(int port, int perConnection, long until, Samples samples)
            throws IOException {
        InetSocketAddress relay = new InetSocketAddress(InetAddress.getLoopbackAddress(), port);
        while (System.nanoTime() < until) {
            long from = System.nanoTime();
            try (Socket socket = new Socket()) {
                try {
                    // A relay with a full queue drops the request to connect, and the system asks
                    // again later and later: the wait ends two seconds after the window.
                    socket.connect(relay, (int) ((until - from) / 1_000_000) + 2_000);
                } catch (SocketTimeoutException waiting) {
                    return;
                }
                socket.setSoTimeout(60_000);
                socket.setTcpNoDelay(true);
                OutputStream out = socket.getOutputStream();
                InputStream in = new BufferedInputStream(socket.getInputStream(), 1 << 14);
                for (int i = 0; i < perConnection && System.nanoTime() < until; i++) {
                    if (i > 0) {
                        from = System.nanoTime();
                    }
                    out.write(REQUEST);
                    long sum = reply(in);
                    if (sum != expected) {
                        throw new IOException("a different reply, crc " + sum);
                    }
                    samples.add(from, System.nanoTime());
                }
            }
        }
    }

    /** Reads one reply and returns the checksum of all its bytes. */
    private static long reply(InputStream in) throws IOException {
        StringBuilder head = new StringBuilder(128);
        for (int ends = 0; ends != 0x0d0a0d0a;) {
            int b = in.read();
            if (b < 0) {
                throw new IOException("closed in a head");
            }
            head.append((char) b);
            ends = ends << 8 | b;
        }
        int from = head.indexOf("Content-Length: ") + 16;
        int length = Integer.parseInt(head.substring(from, head.indexOf("\r", from)));
        byte[] body = in.readNBytes(length);
        if (body.length != length) {
            throw new IOException("closed in a body");
        }
        CRC32 crc = new CRC32();
        crc.update(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        crc.update(body);
        return crc.getValue();
    }

    private static void report(String label, List<Samples> all, long from, long to) {
        int count = 0;
        for (Samples s : all) {
            count += s.count;
        }
        long[] took = new long[count];
        int in = 0;
        for (Samples s : all) {
            for (int i = 0; i < s.count; i++) {
                if (s.ended[i] >= from && s.ended[i] < to) {
                    took[in++] = s.took[i];
                }
            }
        }
        if (in == 0) {
            // A relay that is busy with thousands of new connections can answer none of them in
            // its first second. The seconds measured must have replies.
            if (label.equals("steady")) {
                System.out.println("failed: no reply in the " + label + " window");
                System.exit(1);
            }
            System.out.println(label + ": 0 req/s, no reply");
            return;
        }
        Arrays.sort(took, 0, in);
        System.out.printf(
                "%s: %.0f req/s, p50 %.3f ms, p90 %.3f ms, p99.9 %.3f ms, max %.3f ms, "
                        + "requests %d, crc %d%n",
                label, in * 1e9 / (to - from), at(took, in, 0.5), at(took, in, 0.9),
                at(took, in, 0.999), at(took, in, 1), in, expected);
    }

    private static double at(long[] sorted, int count, double part) {
        return sorted[Math.min(count - 1, (int) (count * part))] / 1e6;
    }
}

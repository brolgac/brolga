import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;

/**
 * {@code connections} threads connect, send {@code perConnection} requests and start again.
 * Arguments: warm-up port, "-", connections, requests each, seconds skipped, seconds measured.
 */
public final class LoadClient {
    private static final byte[] REQUEST =
            "GET /many?min=4 HTTP/1.1\r\nHost: relay\r\n\r\n".getBytes(StandardCharsets.US_ASCII);

    /** A time and when its reply ended, both in nanoseconds. */
    private static final class Samples {
        long[] took = new long[1 << 12];
        long[] ended = new long[1 << 12];
        int count;
        long first = -1;
        int different;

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

    public static void main(String[] args) throws Exception {
        int connections = Integer.parseInt(args[2]);
        int perConnection = Integer.parseInt(args[3]);
        long skip = Long.parseLong(args[4]) * 1_000_000_000L;
        long measure = Long.parseLong(args[5]) * 1_000_000_000L;
        run(Integer.parseInt(args[0]), connections, perConnection, 3_000_000_000L);
        // The port to measure comes on standard input, once the warming relay has stopped.
        System.out.println("warm");
        int port = Integer.parseInt(new BufferedReader(new InputStreamReader(System.in)).readLine());
        long start = System.nanoTime();
        List<Samples> all = run(port, connections, perConnection,
                skip + measure);
        report("first second", all, start, start + 1_000_000_000L);
        report("steady", all, start + skip, start + skip + measure);
    }

    private static List<Samples> run(int port, int connections, int perConnection, long length)
            throws InterruptedException {
        long until = System.nanoTime() + length;
        List<Samples> all = new ArrayList<>();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < connections; i++) {
            Samples samples = new Samples();
            all.add(samples);
            Thread thread = new Thread(() -> {
                try {
                    load(port, perConnection, until, samples);
                } catch (IOException e) {
                    System.out.println("failed: " + e);
                    System.exit(1);
                }
            });
            threads.add(thread);
            thread.start();
        }
        for (Thread thread : threads) {
            thread.join();
        }
        return all;
    }

    private static void load(int port, int perConnection, long until, Samples samples)
            throws IOException {
        while (System.nanoTime() < until) {
            long from = System.nanoTime();
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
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
                    samples.add(from, System.nanoTime());
                    if (samples.first < 0) {
                        samples.first = sum;
                    } else if (sum != samples.first) {
                        samples.different++;
                    }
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
        int different = 0;
        long sum = -1;
        for (Samples s : all) {
            different += s.different;
            if (s.first >= 0) {
                different += sum >= 0 && s.first != sum ? 1 : 0;
                sum = s.first;
            }
            for (int i = 0; i < s.count; i++) {
                if (s.ended[i] >= from && s.ended[i] < to) {
                    took[in++] = s.took[i];
                }
            }
        }
        Arrays.sort(took, 0, in);
        System.out.printf("%s: %.0f req/s, p50 %.3f ms, p99.9 %.3f ms, requests %d, crc %d, different %d%n",
                label, in * 1e9 / (to - from), at(took, in, 0.5), at(took, in, 0.999), in, sum,
                different);
    }

    private static double at(long[] sorted, int count, double part) {
        return count == 0 ? 0 : sorted[Math.min(count - 1, (int) (count * part))] / 1e6;
    }
}

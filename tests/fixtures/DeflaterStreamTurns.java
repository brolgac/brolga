import java.io.*;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.zip.*;

/** An internal turn cannot hand finish a body whose caller has yet to commit its checksum. */
public class DeflaterStreamTurns {
    static volatile boolean active, requested;
    static volatile Throwable failure;
    static final class Zip extends ZipOutputStream {
        Zip(OutputStream out) { super(out); buf = new byte[65536]; }
    }
    public static void main(String[] args) throws Exception {
        boolean control = args.length != 0;
        byte[] input = new byte[32 << 20]; Arrays.fill(input, (byte) 'a');
        for (boolean zip : new boolean[] {false, true}) {
            active = requested = false; failure = null;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DeflaterOutputStream stream = zip ? new Zip(bytes) : new GZIPOutputStream(bytes, 65536);
            if (zip) ((ZipOutputStream) stream).putNextEntry(new ZipEntry("data"));
            CountDownLatch ready = new CountDownLatch(1), complete = new CountDownLatch(1);
            Thread peer = Thread.ofVirtual().start(() -> {
                ready.countDown();
                try {
                    while (!active) Thread.yield();
                    if (control) complete.await();
                    requested = true;
                    stream.finish();
                } catch (Throwable t) { failure = t; }
            });
            ready.await();
            long until = System.nanoTime() + 20000000;
            while (System.nanoTime() < until) { }
            active = true;
            try { stream.write(input); }
            finally { complete.countDown(); }
            if (!control && !requested) throw new AssertionError("no finish request during compression");
            peer.join();
            if (failure != null) throw new AssertionError(failure);
            byte[] actual;
            if (zip) {
                try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                    if (in.getNextEntry() == null) throw new AssertionError("missing entry");
                    actual = in.readAllBytes();
                    if (in.getNextEntry() != null) throw new AssertionError("extra entry");
                }
            } else try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                actual = in.readAllBytes();
            }
            if (!Arrays.equals(input, actual)) throw new AssertionError("stream checksum or payload");
            stream.close();
            System.out.println("whole stream after internal turns " + zip);
        }
    }
}

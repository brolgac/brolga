import java.io.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.zip.*;

/** Two complete writes, in either order, remain indivisible through compression and checksums. */
public class DeflaterSharedStreams {
    static void run(boolean zip, boolean reverse) throws Exception {
        byte[] first = new byte[100000], second = new byte[100000];
        new Random(reverse ? 2 : 1).nextBytes(first);
        new Random(reverse ? 1 : 2).nextBytes(second);
        CountDownLatch entered = new CountDownLatch(1), competing = new CountDownLatch(1);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        OutputStream sink = new OutputStream() {
            boolean armed;
            @Override public void write(int b) { bytes.write(b); }
            @Override public void write(byte[] b, int off, int len) throws IOException {
                if (armed) {
                    armed = false; entered.countDown();
                    try { competing.await(); } catch (InterruptedException e) { throw new IOException(e); }
                }
                bytes.write(b, off, len);
            }
            @Override public void flush() { armed = true; }
        };
        DeflaterOutputStream stream = zip ? new ZipOutputStream(sink) : new GZIPOutputStream(sink);
        if (zip) ((ZipOutputStream) stream).putNextEntry(new ZipEntry("payload"));
        sink.flush();
        Throwable[] errors = new Throwable[2];
        Thread a = Thread.ofVirtual().start(() -> {
            try { stream.write(first); } catch (Throwable t) { errors[0] = t; }
        });
        Thread b = Thread.ofVirtual().start(() -> {
            try { entered.await(); competing.countDown(); stream.write(second); }
            catch (Throwable t) { errors[1] = t; }
        });
        a.join(); b.join();
        for (Throwable error : errors) if (error != null) throw new AssertionError(error);
        stream.close();
        byte[] actual;
        if (zip) {
            try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                if (in.getNextEntry() == null) throw new AssertionError("entry missing");
                actual = in.readAllBytes();
                if (in.getNextEntry() != null) throw new AssertionError("extra entry");
            }
        } else try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            actual = in.readAllBytes();
        }
        byte[] expected = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, expected, first.length, second.length);
        if (!Arrays.equals(actual, expected)) throw new AssertionError("writers interleaved");
        System.out.println("whole writes " + zip + " " + reverse);
    }
    static void singleBytes(boolean zip) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DeflaterOutputStream stream = zip ? new ZipOutputStream(bytes) : new GZIPOutputStream(bytes);
        if (zip) ((ZipOutputStream) stream).putNextEntry(new ZipEntry("mixed"));
        Throwable[] errors = new Throwable[2];
        Thread one = Thread.ofVirtual().start(() -> {
            try { for (int i = 0; i < 20000; i++) stream.write(1); }
            catch (Throwable t) { errors[0] = t; }
        });
        Thread many = Thread.ofVirtual().start(() -> {
            try { byte[] data = new byte[100000]; Arrays.fill(data, (byte) 2); stream.write(data); }
            catch (Throwable t) { errors[1] = t; }
        });
        one.join(); many.join();
        for (Throwable error : errors) if (error != null) throw new AssertionError(error);
        stream.close();
        InputStream in;
        if (zip) {
            ZipInputStream entries = new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()));
            if (entries.getNextEntry() == null) throw new AssertionError("mixed entry");
            in = entries;
        } else in = new GZIPInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        int singles = 0, plural = 0;
        try (in) {
            for (byte value : in.readAllBytes()) {
                if (value == 1) singles++;
                else if (value == 2) plural++;
                else throw new AssertionError("mixed byte");
            }
        }
        if (singles != 20000 || plural != 100000) throw new AssertionError("mixed writers");
        System.out.println("single-byte and array writers " + zip);
    }
    public static void main(String[] args) throws Exception {
        for (boolean zip : new boolean[] {false, true}) for (boolean reverse : new boolean[] {false, true}) run(zip, reverse);
        singleBytes(false); singleBytes(true);
    }
}

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** A hook finishes valid data while another task is inside the sink callback. */
public class DeflaterShutdown {

    public static void main(String[] args) throws Exception {
        String mode = System.getenv("MODE");
        boolean zip = mode.startsWith("zip");
        boolean close = mode.endsWith("Close");
        byte[] input = new byte[2 << 20]; new Random(451).nextBytes(input);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        OutputStream below = new OutputStream() {
            boolean armed = true;
            @Override public void write(int b) { bytes.write(b); }
            @Override public void write(byte[] b, int off, int len) { bytes.write(b, off, len); }
            @Override public void flush() {
                if (armed) {
                    armed = false;
                    System.out.println("ready");
                    try { Thread.sleep(600000); }
                    catch (InterruptedException e) { throw new AssertionError(e); }
                }
            }
        };
        DeflaterOutputStream stream = zip ? new ZipOutputStream(below) : new GZIPOutputStream(below);
        if (zip) ((ZipOutputStream) stream).putNextEntry(new ZipEntry("payload"));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            complete(stream, bytes, input, zip, close, mode);
        }));
        stream.write(input);
        stream.flush();
    }
    static void complete(DeflaterOutputStream stream, ByteArrayOutputStream bytes, byte[] input,
            boolean zip, boolean close, String mode) {
        try {
                if (close) stream.close(); else stream.finish();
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
                if (!Arrays.equals(input, actual)) throw new AssertionError("hook saw partial write");
                System.out.println("hook whole " + mode);
            } catch (Throwable t) { t.printStackTrace(); }
    }

}

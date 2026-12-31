import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.*;

/** A shutdown hook can progress while a source, sink or override is waiting. */
public class DeflaterCallbackShutdown {
    static final AtomicBoolean armed = new AtomicBoolean(true);
    static void pause() {
        if (armed.getAndSet(false)) {
            System.out.println("ready");
            try { Thread.sleep(600000); }
            catch (InterruptedException e) { throw new AssertionError(e); }
        }
    }
    public static void main(String[] args) throws Exception {
        String mode = System.getenv("MODE");
        if (mode.startsWith("gzip")) {
            OutputStream sink = new OutputStream() {
                public void write(int b) { }
                public void write(byte[] b, int off, int len) { pause(); }
            };
            // The header must not pause; arm callbacks only after construction.
            armed.set(false);
            GZIPOutputStream gzip = new GZIPOutputStream(sink, 128);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    if (mode.endsWith("Finish")) gzip.finish(); else gzip.close();
                    System.out.println("hook done " + mode);
                } catch (IOException e) { throw new AssertionError(e); }
            }));
            if (mode.contains("Idle")) {
                gzip.write(new byte[] {1, 2, 3});
                synchronized (gzip) {
                    System.out.println("ready");
                    Thread.sleep(600000);
                }
            } else {
                armed.set(true);
                byte[] data = new byte[100000];
                new java.util.Random(42).nextBytes(data);
                gzip.write(data);
            }
        } else if (mode.equals("sourceClose")) {
            DeflaterInputStream input = new DeflaterInputStream(new InputStream() {
                public int read() { pause(); return -1; }
                public int read(byte[] b, int off, int len) { pause(); return -1; }
            });
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try { input.close(); System.out.println("hook done " + mode); }
                catch (IOException e) { throw new AssertionError(e); }
            }));
            input.read();
        } else {
            boolean override = mode.startsWith("override");
            Deflater engine = override ? new Deflater() {
                @Override public int deflate(byte[] b, int off, int len) {
                    pause(); return super.deflate(b, off, len);
                }
            } : new Deflater();
            DeflaterOutputStream output = new DeflaterOutputStream(new OutputStream() {
                public void write(int b) { }
                public void flush() { if (!override) pause(); }
            }, engine);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    if (mode.endsWith("Finish")) output.finish();
                    else if (mode.endsWith("Close")) output.close();
                    else if (mode.endsWith("Flush")) output.flush();
                    else output.write(new byte[] {1, 2, 3});
                    engine.end();
                    System.out.println("hook done " + mode);
                } catch (IOException e) { throw new AssertionError(e); }
            }));
            if (override) output.write(new byte[10000]); else output.flush();
        }
    }
}

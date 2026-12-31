import java.io.IOException;
import java.io.OutputStream;
import java.util.Random;
import java.util.zip.Deflater;
import java.util.zip.GZIPOutputStream;

/** Whether finish() ends the stream's own compressor when the sink fails, by the kind of failure and by the write that fails. */
public class GzipFinishFailures {
    static final class Sink extends OutputStream {
        final int kind, at;
        int calls;
        boolean on;
        Sink(int kind, int at) { this.kind = kind; this.at = at; }
        @Override public void write(int b) throws IOException { fail(); }
        @Override public void write(byte[] b, int off, int len) throws IOException { fail(); }
        void fail() throws IOException {
            if (!on || ++calls != at) return;
            switch (kind) {
                case 0 -> throw new IOException("sink");
                case 1 -> throw new IllegalStateException("sink");
                default -> throw new AssertionError("sink");
            }
        }
    }

    static final class Gzip extends GZIPOutputStream {
        Gzip(OutputStream s, int size) throws IOException { super(s, size); }
        Deflater engine() { return def; }
    }

    static String of(Runnable r) {
        try { r.run(); return "answers"; } catch (Throwable t) { return "ended"; }
    }

    public static void main(String[] args) throws Exception {
        byte[] data = new byte[5000];
        new Random(1).nextBytes(data);
        for (int size : new int[] {1, 9, 512}) for (int kind = 0; kind < 3; kind++) for (int at : new int[] {1, 2, 5}) {
            Sink s = new Sink(kind, at);
            Gzip g = new Gzip(s, size);
            g.write(data, 0, data.length);
            s.on = true;
            String failed = "none";
            try { g.finish(); } catch (Throwable t) { failed = t.getClass().getSimpleName(); }
            s.on = false;
            System.out.println("size " + size + " write " + at + " fails with " + failed + ": compressor " + of(() -> g.engine().getBytesRead())
                    + ", finished " + of(() -> g.engine().finished()));
        }
    }
}

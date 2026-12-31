import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Each write that a gzip stream makes in finish(), for every number of bytes left over in its buffer. */
public class GzipLastWrites {
    static final class Sink extends OutputStream {
        final List<String> calls = new ArrayList<>();
        @Override public void write(int b) { calls.add("write(int)"); }
        @Override public void write(byte[] b) { calls.add("write(byte[" + b.length + "])"); }
        @Override public void write(byte[] b, int off, int len) { calls.add("write(array of " + b.length + ", " + off + ", " + len + ")"); }
    }

    public static void main(String[] args) throws IOException {
        byte[] data = new byte[64];
        new Random(3).nextBytes(data);
        for (int size : new int[] {1, 7, 8, 9, 16, 24, 32, 40, 64, 512}) {
            for (int length : new int[] {0, 1, 3, 11, 19, 27, 35, 50, 64}) {
                Sink sink = new Sink();
                GZIPOutputStream out = new GZIPOutputStream(sink, size);
                out.write(data, 0, length);
                sink.calls.clear();
                out.finish();
                List<String> calls = sink.calls;
                String last = calls.size() <= 3 ? String.join("; ", calls) : "... " + String.join("; ", calls.subList(calls.size() - 3, calls.size()));
                System.out.println("buffer " + size + ", " + length + " bytes: " + calls.size() + " calls: " + last);
            }
        }
    }
}

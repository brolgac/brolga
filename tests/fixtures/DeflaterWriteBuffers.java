import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Each operation fills its output buffer until its final compressed write. */
public class DeflaterWriteBuffers {
    record Write(int offset, int size) { }
    record Segment(int first, int end, int capacity) { }
    static final class Sink extends OutputStream {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final List<Write> writes = new ArrayList<>();
        public void write(int b) { write(new byte[] {(byte) b}, 0, 1); }
        public void write(byte[] b, int off, int len) {
            writes.add(new Write(bytes.size(), len)); bytes.write(b, off, len);
        }
    }
    static final class Zip extends ZipOutputStream {
        Zip(OutputStream out, int size) { super(out); buf = new byte[size]; }
    }
    static void property(Sink sink, List<Segment> segments, int start, int end, int size) {
        int covered = 0;
        if (end <= start) throw new AssertionError("compressed range");
        for (Segment segment : segments) {
            ArrayList<Write> compressed = new ArrayList<>();
            for (int i = segment.first(); i < segment.end(); i++) {
                Write write = sink.writes.get(i);
                if (write.offset() < end && write.offset() + write.size() > start) {
                    if (write.size() > segment.capacity()) throw new AssertionError("oversized data write");
                    covered += Math.min(end, write.offset() + write.size()) - Math.max(start, write.offset());
                    compressed.add(write);
                }
            }
            for (int i = 0; i + 1 < compressed.size(); i++) {
                if (compressed.get(i).size() != segment.capacity())
                    throw new AssertionError("short intermediate write: buffer=" + size
                            + " count=" + compressed.get(i).size());
            }
        }
        if (covered != end - start) throw new AssertionError("compressed coverage");
    }
    static void check(int format, int size, boolean many, boolean sync, boolean flush, byte[] input) throws Exception {
        Sink sink = new Sink();
        Deflater engine = format == 0 ? new Deflater() : null;
        DeflaterOutputStream stream = switch (format) {
            case 0 -> new DeflaterOutputStream(sink, engine, size, sync);
            case 1 -> new GZIPOutputStream(sink, size, sync);
            default -> new Zip(sink, size);
        };
        if (format == 2) ((ZipOutputStream) stream).putNextEntry(new ZipEntry("data"));
        int start = format == 0 ? 0 : sink.bytes.size();
        List<Segment> segments = new ArrayList<>();
        for (int at = 0; at < input.length;) {
            int n = Math.min(many ? 12345 : input.length, input.length - at);
            int before = sink.writes.size();
            stream.write(input, at, n); at += n;
            segments.add(new Segment(before, sink.writes.size(), size));
            if (flush && (at == input.length || at / 12345 % 3 == 0)) {
                before = sink.writes.size(); stream.flush();
                segments.add(new Segment(before, sink.writes.size(), sync && size <= 6 ? 512 : size));
            }
        }
        int before = sink.writes.size(); stream.finish();
        segments.add(new Segment(before, sink.writes.size(), size));
        byte[] encoded = sink.bytes.toByteArray(), decoded;
        int end = encoded.length;
        if (format == 2) {
            try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(encoded))) {
                ZipEntry entry = in.getNextEntry();
                if (entry == null) throw new AssertionError("entry missing");
                decoded = in.readAllBytes();
                end = start + Math.toIntExact(entry.getCompressedSize());
                if (in.getNextEntry() != null) throw new AssertionError("extra entry");
            }
        } else if (format == 1) {
            end -= 8;
            try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(encoded))) {
                decoded = in.readAllBytes();
            }
        } else try (InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(encoded))) {
            decoded = in.readAllBytes();
        }
        if (!Arrays.equals(input, decoded)) throw new AssertionError("payload");
        property(sink, segments, start, end, size);
        stream.close(); if (engine != null) engine.end();
    }
    static final class Ranges extends Deflater {
        int expected;
        boolean remaining;
        Ranges(int size) { expected = size; }
        @Override public int deflate(byte[] b, int off, int len) {
            if (len != (remaining ? b.length - off - 2 : expected)) throw new AssertionError("subclass range " + len);
            return super.deflate(b, off, len);
        }
        @Override public int deflate(byte[] b, int off, int len, int flush) {
            if (len != (remaining ? b.length - off - 2 : expected)) throw new AssertionError("subclass flush range");
            return super.deflate(b, off, len, flush);
        }
    }
    static void ranges(int size) throws Exception {
        try (Ranges d = new Ranges(size)) {
            DeflaterOutputStream out = new DeflaterOutputStream(OutputStream.nullOutputStream(), d, size, true);
            out.write(new byte[20000]);
            d.expected = size <= 6 ? 512 : size; out.flush();
            d.expected = size; out.finish(); out.close();
        }
        try (Ranges d = new Ranges(size)) {
            byte[] input = new byte[2000];
            DeflaterInputStream in = new DeflaterInputStream(new ByteArrayInputStream(input), d, size);
            byte[] result = new byte[size + 4];
            d.remaining = true;
            ByteArrayOutputStream encoded = new ByteArrayOutputStream();
            for (int n; (n = in.read(result, 2, size)) != -1;) encoded.write(result, 2, n);
            try (InflaterInputStream decoded = new InflaterInputStream(new ByteArrayInputStream(encoded.toByteArray()))) {
                if (!Arrays.equals(input, decoded.readAllBytes())) throw new AssertionError("input stream payload");
            }
            in.close();
        }
    }
    public static void main(String[] args) throws Exception {
        int share = Integer.parseInt(System.getenv("INPUT_SHARE"));
        byte[] random = new byte[200000 / share], run = new byte[(1 << 20) / share];
        new Random(5).nextBytes(random); Arrays.fill(run, (byte) 'a');
        int cases = 0;
        for (int size : new int[] {1, 7, 512, 4096, 8192, 65536, 100000}) {
            for (int format = 0; format < 3; format++) for (byte[] input : new byte[][] {random, run})
                for (boolean many : new boolean[] {false, true})
                    for (boolean sync : new boolean[] {false, true}) for (boolean flush : new boolean[] {false, true}) {
                        if (format == 2 && sync) continue;
                        check(format, size, many, sync, flush, input); cases++;
                    }
            ranges(size);
        }
        System.out.println("full buffers and complete payloads " + cases);
    }
}

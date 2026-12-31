import java.io.*;
import java.util.Random;
import java.util.zip.*;

/** Reports the stream monitor held at each kind of caller callback, independently of chunk sizes. */
public class DeflaterStreamMonitors {
    interface Action { void run() throws Exception; }
    static final class Probe {
        Object stream;
        int sink, engine;
        int held() { return stream == null ? 0 : Thread.holdsLock(stream) ? 2 : 1; }
        void engine() { engine |= held(); }
        void run(String label, Action action) throws Exception {
            sink = engine = 0;
            action.run();
            System.out.println(label + " sink=" + sink + " engine=" + engine);
        }
    }
    static final class Engine extends Deflater {
        final Probe probe;
        Engine(Probe probe, boolean raw) { super(DEFAULT_COMPRESSION, raw); this.probe = probe; }
        public boolean finished() { probe.engine(); return super.finished(); }
        public boolean needsInput() { probe.engine(); return super.needsInput(); }
        public void setInput(byte[] b, int off, int len) { probe.engine(); super.setInput(b, off, len); }
        public int deflate(byte[] b, int off, int len) { probe.engine(); return super.deflate(b, off, len); }
        public int deflate(byte[] b, int off, int len, int flush) {
            probe.engine(); return super.deflate(b, off, len, flush);
        }
        public void finish() { probe.engine(); super.finish(); }
        public long getBytesRead() { probe.engine(); return super.getBytesRead(); }
        public long getBytesWritten() { probe.engine(); return super.getBytesWritten(); }
        public void reset() { probe.engine(); super.reset(); }
        public void setLevel(int level) { probe.engine(); super.setLevel(level); }
        public void end() { probe.engine(); super.end(); }
    }
    static final class Gzip extends GZIPOutputStream {
        Gzip(OutputStream out, Engine engine) throws IOException {
            super(out, 128, true); def.end(); def = engine;
        }
    }
    static final class Zip extends ZipOutputStream {
        Zip(OutputStream out, Engine engine) { super(out); def.end(); def = engine; }
    }
    static void output(int kind, String op, byte[] data) throws Exception {
        Probe p = new Probe();
        OutputStream sink = new OutputStream() {
            public void write(int b) { p.sink |= p.held(); }
            public void write(byte[] b, int off, int len) { p.sink |= p.held(); }
            public void flush() { p.sink |= p.held(); }
            public void close() { p.sink |= p.held(); }
        };
        Engine engine = new Engine(p, kind != 0);
        DeflaterOutputStream stream = switch (kind) {
            case 0 -> new DeflaterOutputStream(sink, engine, 128, true);
            case 1 -> new Gzip(sink, engine);
            case 2 -> new Zip(sink, engine);
            default -> throw new AssertionError();
        };
        p.stream = stream;
        if (kind == 2) ((Zip) stream).putNextEntry(new ZipEntry("first"));
        if (!op.startsWith("write")) stream.write(data);
        p.run(kind + " " + op, () -> {
            switch (op) {
                case "writeInt" -> stream.write(7);
                case "writeArray" -> stream.write(data);
                case "writeRange" -> stream.write(data, 0, data.length);
                case "flush" -> stream.flush();
                case "finish" -> stream.finish();
                case "close" -> stream.close();
                case "putNextEntry" -> ((Zip) stream).putNextEntry(new ZipEntry("second"));
                case "closeEntry" -> ((Zip) stream).closeEntry();
                case "setLevel" -> ((Zip) stream).setLevel(1);
                default -> throw new AssertionError(op);
            }
        });
        stream.close(); engine.end();
    }
    static void input(String op, byte[] data) throws Exception {
        Probe p = new Probe();
        Engine engine = new Engine(p, false);
        InputStream source = new ByteArrayInputStream(data) {
            public synchronized int read(byte[] b, int off, int len) {
                p.sink |= p.held(); return super.read(b, off, len);
            }
            public void close() { p.sink |= p.held(); }
        };
        DeflaterInputStream stream = new DeflaterInputStream(source, engine, 128);
        p.stream = stream;
        p.run("input " + op, () -> {
            switch (op) {
                case "readInt" -> stream.read();
                case "readArray" -> stream.read(new byte[512]);
                case "readRange" -> stream.read(new byte[512], 0, 512);
                case "skip" -> stream.skip(512);
                case "available" -> stream.available();
                case "close" -> stream.close();
                default -> throw new AssertionError(op);
            }
        });
        stream.close(); engine.end();
    }
    public static void main(String[] args) throws Exception {
        byte[] data = new byte[10000]; new Random(42).nextBytes(data);
        for (int kind = 0; kind < 3; kind++) {
            for (String op : new String[] {"writeInt", "writeArray", "writeRange", "flush", "finish", "close"}) {
                output(kind, op, data);
            }
            if (kind == 2) for (String op : new String[] {"putNextEntry", "closeEntry", "setLevel"}) {
                output(kind, op, data);
            }
        }
        for (String op : new String[] {"readInt", "readArray", "readRange", "skip", "available", "close"}) {
            input(op, data);
        }
    }
}

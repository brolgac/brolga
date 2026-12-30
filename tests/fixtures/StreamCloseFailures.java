import java.io.*;

public class StreamCloseFailures {
    static String kind;

    @SuppressWarnings("unchecked")
    static <T extends Throwable> void sneaky(Throwable t) throws T {
        throw (T) t;
    }

    static void fail(String at) {
        switch (kind) {
            case "io" -> sneaky(new IOException(at));
            case "runtime" -> sneaky(new IllegalStateException(at));
            case "error" -> sneaky(new AssertionError((Object) at));
            default -> sneaky(new Exception(at));
        }
    }

    static OutputStream bytesOut() {
        return new OutputStream() {
            public void write(int b) {}
            public void close() { fail("close"); }
        };
    }

    static InputStream bytesIn() {
        return new InputStream() {
            public int read() { return -1; }
            public void close() { fail("close"); }
        };
    }

    static Writer charsOut() {
        return new Writer() {
            public void write(char[] b, int o, int l) {}
            public void flush() {}
            public void close() { fail("close"); }
        };
    }

    static Reader charsIn() {
        return new Reader() {
            public int read(char[] b, int o, int l) { return -1; }
            public void close() { fail("close"); }
        };
    }

    interface Make {
        Closeable make() throws IOException;
    }

    public static void main(String[] args) throws Exception {
        String[] names = {"BufferedOutputStream", "FilterOutputStream", "DataOutputStream", "PrintStream",
            "OutputStreamWriter", "BufferedWriter", "PrintWriter", "PrintWriter(stream)", "FilterWriter",
            "BufferedInputStream", "DataInputStream", "PushbackInputStream", "SequenceInputStream",
            "InputStreamReader", "BufferedReader", "LineNumberReader", "PushbackReader", "FilterReader"};
        Make[] makes = {
            () -> new BufferedOutputStream(bytesOut()), () -> new FilterOutputStream(bytesOut()),
            () -> new DataOutputStream(bytesOut()), () -> new PrintStream(bytesOut()),
            () -> new OutputStreamWriter(bytesOut()), () -> new BufferedWriter(charsOut()),
            () -> new PrintWriter(charsOut()), () -> new PrintWriter(bytesOut()),
            () -> new FilterWriter(charsOut()) {},
            () -> new BufferedInputStream(bytesIn()), () -> new DataInputStream(bytesIn()),
            () -> new PushbackInputStream(bytesIn()),
            () -> new SequenceInputStream(bytesIn(), InputStream.nullInputStream()),
            () -> new InputStreamReader(bytesIn()), () -> new BufferedReader(charsIn()),
            () -> new LineNumberReader(charsIn()), () -> new PushbackReader(charsIn()),
            () -> new FilterReader(charsIn()) {}};
        for (int i = 0; i < makes.length; i++) {
            for (String k : new String[] {"io", "runtime", "error", "checked"}) {
                kind = k;
                Closeable stream = makes[i].make();
                String got = "ok";
                try {
                    stream.close();
                } catch (Throwable t) {
                    got = show(t);
                }
                System.out.println(names[i] + " " + k + ": " + got);
            }
        }
    }

    static String show(Throwable t) {
        var cause = t.getCause();
        return t.getClass().getSimpleName() + " " + t.getMessage()
                + (cause == null ? "" : " cause " + show(cause));
    }
}

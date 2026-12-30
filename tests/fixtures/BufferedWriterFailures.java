import java.io.*;
public class BufferedWriterFailures {
    static Throwable make(String kind, String at) {
        return switch (kind) {
            case "io" -> new IOException(at);
            case "runtime" -> new IllegalStateException(at);
            case "error" -> new AssertionError((Object) at);
            case "checked" -> new Exception(at);
            case "throwable" -> new Throwable(at);
            default -> null;
        };
    }
    @SuppressWarnings("unchecked")
    static <T extends Throwable> void sneaky(Throwable t) throws T { if (t != null) throw (T) t; }
    static String show(Throwable t) {
        if (t == null) return "-";
        var s = new StringBuilder(t.getClass().getSimpleName() + "(" + t.getMessage() + ")");
        if (t.getCause() != null) s.append(" cause ").append(show(t.getCause()));
        for (var x : t.getSuppressed()) s.append(" suppressed ").append(show(x));
        return s.toString();
    }
    public static void main(String[] args) throws Exception {
        String[] kinds = {"none", "io", "runtime", "error", "checked", "throwable"};
        for (String w : kinds) for (String c : kinds) {
            var log = new StringBuilder();
            var out = new Writer() {
                public void write(char[] b, int o, int l) { log.append(" write"); BufferedWriterFailures.<RuntimeException>sneaky(make(w, "w")); }
                public void flush() {}
                public void close() { log.append(" close"); BufferedWriterFailures.<RuntimeException>sneaky(make(c, "c")); }
            };
            var bw = new BufferedWriter(out, 16);
            bw.write("hi");
            try { bw.close(); log.append(" ok"); } catch (Throwable t) { log.append(" threw ").append(show(t)); }
            try { bw.close(); log.append(" again ok"); } catch (Throwable t) { log.append(" again ").append(show(t)); }
            try { bw.write("x"); log.append(" write ok"); } catch (Throwable t) { log.append(" then ").append(show(t)); }
            System.out.println(w + "/" + c + ":" + log);
        }
        var same = new AssertionError("same");
        var bw = new BufferedWriter(new Writer() {
            public void write(char[] b, int o, int l) { throw same; }
            public void flush() {}
            public void close() { throw same; }
        });
        bw.write("a");
        try { bw.close(); } catch (Throwable t) { System.out.println("same " + show(t)); }
    }
}

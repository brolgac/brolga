import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;

// What Properties.store, storeToXML, loadFromXML and list(PrintWriter) write, read and lock on
// OpenJDK 25: the text each writes (the date line replaced), the order of entries, escapes, which
// writes the caller's stream sees with the table's monitor held, and the exceptions for bad
// arguments and bad documents, and how deep nesting and long tags fare. classlib's Properties
// follows this output.
//
// Run: java tests/probes/PropertiesStore.java
public class PropertiesStore {
    static Properties props;

    /** Records each call that reaches it: H or - for the table's monitor, then the length. */
    static final class LogWriter extends Writer {
        final StringBuilder text = new StringBuilder();
        final List<String> calls = new ArrayList<>();
        @Override public void write(char[] c, int o, int l) {
            calls.add((Thread.holdsLock(props) ? "H" : "-") + l);
            text.append(c, o, l);
        }
        @Override public void flush() { calls.add((Thread.holdsLock(props) ? "H" : "-") + "flush"); }
        @Override public void close() { calls.add((Thread.holdsLock(props) ? "H" : "-") + "close"); }
    }

    static final class LogOut extends OutputStream {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final List<String> calls = new ArrayList<>();
        @Override public void write(int b) { calls.add((Thread.holdsLock(props) ? "H" : "-") + "1"); bytes.write(b); }
        @Override public void write(byte[] b, int o, int l) {
            calls.add((Thread.holdsLock(props) ? "H" : "-") + l);
            bytes.write(b, o, l);
        }
        @Override public void flush() { calls.add((Thread.holdsLock(props) ? "H" : "-") + "flush"); }
        @Override public void close() { calls.add((Thread.holdsLock(props) ? "H" : "-") + "close"); }
    }

    static final class LogIn extends InputStream {
        final byte[] data;
        int at;
        final List<String> calls = new ArrayList<>();
        LogIn(byte[] data) { this.data = data; }
        @Override public int read() {
            calls.add((Thread.holdsLock(props) ? "H" : "-") + "1");
            return at < data.length ? data[at++] & 0xff : -1;
        }
        @Override public int read(byte[] b, int o, int l) {
            calls.add((Thread.holdsLock(props) ? "H" : "-") + "r");
            if (l == 0) return 0;
            if (at >= data.length) return -1;
            int n = Math.min(l, data.length - at);
            System.arraycopy(data, at, b, o, n);
            at += n;
            return n;
        }
        @Override public void close() { calls.add((Thread.holdsLock(props) ? "H" : "-") + "close"); }
    }

    /** Runs of equal calls folded to call*count. */
    static String fold(List<String> calls) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < calls.size(); ) {
            int j = i;
            while (j < calls.size() && calls.get(j).equals(calls.get(i))) j++;
            s.append(calls.get(i));
            if (j - i > 1) s.append('*').append(j - i);
            s.append(' ');
            i = j;
        }
        return s.toString().trim();
    }

    static String show(String text) {
        StringBuilder s = new StringBuilder();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.startsWith("#") && line.matches("#\\w{3} \\w{3} .*\\d{4}")) line = "#<date>";
            for (char c : line.toCharArray()) {
                if (c < 0x20 || c > 0x7e) s.append(String.format("<%04x>", (int) c));
                else s.append(c);
            }
            if (i < lines.length - 1) s.append("|\n");
        }
        return s.toString();
    }

    static Properties sample() {
        Properties p = new Properties();
        p.put("zeta", "last");
        p.put("alpha", "first");
        p.put("k e:y=#!", " v a:l=#!\\ ");
        p.put("tab\tnl\ncr\rff\f", "\u00e9\u20ac\u0001");
        p.put("", "");
        p.put("Mid", "upper");
        return p;
    }

    static void outcome(String label, ThrowingRunnable r) {
        try {
            r.run();
            System.out.println(label + ": ok");
        } catch (Throwable e) {
            System.out.println(label + ": " + e.getClass().getName() + ": " + e.getMessage()
                + (e.getCause() == null ? "" : " cause " + e.getCause().getClass().getName()));
        }
    }

    interface ThrowingRunnable { void run() throws Exception; }

    public static void main(String[] args) throws Exception {
        String comment = "one\ntwo\r\nthree\r#four\n!five\u00e9\u20ac";

        System.out.println("== store(Writer)");
        props = sample();
        LogWriter w = new LogWriter();
        props.store(w, comment);
        System.out.println(show(w.text.toString()));
        System.out.println("calls " + fold(w.calls));

        System.out.println("== store(Writer) null comment");
        w = new LogWriter();
        props.store(w, null);
        System.out.println(show(w.text.toString()));

        System.out.println("== store(OutputStream)");
        LogOut o = new LogOut();
        props.store(o, comment);
        System.out.println(show(o.bytes.toString(StandardCharsets.ISO_8859_1)));
        System.out.println("calls " + fold(o.calls));

        System.out.println("== save");
        o = new LogOut();
        props.save(o, "c");
        System.out.println(show(o.bytes.toString(StandardCharsets.ISO_8859_1)));

        System.out.println("== store(BufferedWriter subclass)");
        final List<String> bw = new ArrayList<>();
        Writer sub = new BufferedWriter(new StringWriter()) {
            @Override public void write(String s, int off, int len) throws IOException { bw.add("ws[" + s.substring(off, off + len).replaceAll("\\d", "9") + "]"); super.write(s, off, len); }
            @Override public void write(int c) throws IOException { bw.add("wc"); super.write(c); }
            @Override public void write(char[] c, int off, int len) throws IOException { bw.add("wa" + len); super.write(c, off, len); }
            @Override public void newLine() throws IOException { bw.add("nl"); super.newLine(); }
            @Override public void flush() throws IOException { bw.add("fl"); super.flush(); }
        };
        Properties small = new Properties();
        small.put("a", "b");
        small.store(sub, "c");
        System.out.println("calls " + String.join(" ", bw));

        System.out.println("== store big, Writer");
        props = new Properties();
        for (int i = 0; i < 3000; i++) props.put("key" + i, "value" + i);
        w = new LogWriter();
        props.store(w, "x".repeat(20000));
        System.out.println("calls " + fold(w.calls));

        System.out.println("== store big, OutputStream");
        o = new LogOut();
        props.store(o, "x".repeat(20000));
        System.out.println("calls " + fold(o.calls));

        System.out.println("== storeToXML big");
        o = new LogOut();
        props.storeToXML(o, "x".repeat(20000));
        System.out.println("calls " + fold(o.calls));

        System.out.println("== store, non-String key and value");
        Properties bad = new Properties();
        bad.put("a", 1);
        outcome("value", () -> bad.store(new StringWriter(), null));
        Properties bad2 = new Properties();
        bad2.put(1, "a");
        outcome("key", () -> bad2.store(new StringWriter(), null));
        outcome("xml value", () -> bad.storeToXML(new ByteArrayOutputStream(), null));
        Properties bad3 = new Properties();
        bad3.put("a", "b");
        bad3.put("c", 1);
        StringWriter sw = new StringWriter();
        outcome("partial", () -> bad3.store(sw, "c"));
        System.out.println("  wrote " + show(sw.toString()));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        outcome("xml partial", () -> bad3.storeToXML(bo, "c"));
        System.out.println("  wrote " + show(bo.toString()));
        outcome("null writer", () -> small.store((Writer) null, null));
        outcome("null stream", () -> small.store((OutputStream) null, null));
        outcome("xml null stream", () -> small.storeToXML(null, null));
        outcome("xml null encoding", () -> small.storeToXML(new ByteArrayOutputStream(), null, (String) null));
        outcome("xml null charset", () -> small.storeToXML(new ByteArrayOutputStream(), null, (Charset) null));
        outcome("xml bad encoding", () -> small.storeToXML(new ByteArrayOutputStream(), null, "a"));
        outcome("xml illegal name", () -> small.storeToXML(new ByteArrayOutputStream(), null, "a b"));
        outcome("save null", () -> small.save(null, null));

        for (String enc : new String[] {"UTF-8", "ISO-8859-1", "US-ASCII", "UTF-16", "utf8", "latin1"}) {
            System.out.println("== storeToXML " + enc);
            props = sample();
            props.put("amp&lt<gt>quot\"apos'", "amp&lt<gt>quot\"apos'\t\n\r");
            o = new LogOut();
            props.storeToXML(o, "c&<>\"'\u00e9\u20ac\n2", enc);
            System.out.println(show(o.bytes.toString(Charset.forName(enc))));
            System.out.println("calls " + fold(o.calls));
        }
        System.out.println("== storeToXML Charset US-ASCII, null comment");
        o = new LogOut();
        props.storeToXML(o, null, StandardCharsets.US_ASCII);
        System.out.println(show(o.bytes.toString(StandardCharsets.US_ASCII)));
        System.out.println("== storeToXML default, empty");
        o = new LogOut();
        new Properties().storeToXML(o, "");
        System.out.println(show(o.bytes.toString(StandardCharsets.UTF_8)));

        System.out.println("== list(PrintWriter)");
        props = sample();
        props.put("long", "x".repeat(50));
        LogWriter lw = new LogWriter();
        PrintWriter pw = new PrintWriter(lw);
        props.list(pw);
        System.out.println("before flush " + fold(lw.calls));
        pw.flush();
        System.out.println(show(lw.text.toString()));
        outcome("list null", () -> small.list((PrintWriter) null));
        Properties defs = new Properties(small);
        defs.put("own", "1");
        defs.put(7, "notstring");
        lw = new LogWriter();
        pw = new PrintWriter(lw);
        PrintWriter dpw = pw;
        outcome("list non-String key", () -> defs.list(dpw));
        pw.flush();
        System.out.println(show(lw.text.toString()));

        String good = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n"
            + "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\">\n"
            + "<properties>\n<comment>hi</comment>\n<entry key=\"a\">b&amp;&lt;&#65;&#x42;<![CDATA[<x>]]></entry>\n"
            + "<!-- note --><entry key=\"e\"/>\n<entry key=\"s\">  sp  </entry>\n</properties>\n";
        String[][] docs = {
            {"good", good},
            {"no doctype", "<?xml version=\"1.0\"?><properties><entry key=\"a\">b</entry></properties>"},
            {"no decl", "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties><entry key=\"a\">b</entry></properties>"},
            {"other root", "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><props/>"},
            {"no key", "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties><entry>b</entry></properties>"},
            {"two comments", "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties><comment/><comment/></properties>"},
            {"unknown element", "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties><x/></properties>"},
            {"text in properties", "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties>t</properties>"},
            {"version attr", "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties version=\"1.0\"/>"},
            {"unclosed", "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties>"},
            {"not xml", "a=b\nc=d\n"},
            {"empty", ""},
            {"dup key", "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties><entry key=\"a\">1</entry><entry key=\"a\">2</entry></properties>"},
            {"other doctype", "<!DOCTYPE properties SYSTEM \"other.dtd\"><properties/>"},
            {"latin1", "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties><entry key=\"a\">\u00e9</entry></properties>"},
            {"bad encoding", "<?xml version=\"1.0\" encoding=\"nope\"?><!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties/>"},
            {"undefined entity", "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties><entry key=\"a\">&foo;</entry></properties>"},
        };
        for (String[] d : docs) {
            props = new Properties();
            props.put("pre", "x");
            Charset cs = d[0].equals("latin1") ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_8;
            LogIn in = new LogIn(d[1].getBytes(cs));
            outcome("loadFromXML " + d[0], () -> props.loadFromXML(in));
            System.out.println("  " + new TreeMap<>(props) + " calls " + fold(in.calls));
        }
        outcome("loadFromXML null", () -> new Properties().loadFromXML(null));

        String doctype = "<!DOCTYPE properties SYSTEM \"http://java.sun.com/dtd/properties.dtd\"><properties>";
        String[][] nests = {
            {"entry", "<entry key=\"k\">", "</entry>"},
            {"comment", "<comment>", "</comment>"},
            {"undeclared", "<x>", "</x>"},
            {"properties", "<properties>", "</properties>"},
        };
        for (int depth : new int[] {1_000, 100_000, 500_000}) {
            for (String[] nest : nests) {
                String doc = doctype + nest[1].repeat(depth) + "x" + nest[2].repeat(depth) + "</properties>";
                Properties p = new Properties();
                outcome("nested " + nest[0] + " x" + depth,
                    () -> p.loadFromXML(new ByteArrayInputStream(doc.getBytes(StandardCharsets.UTF_8))));
                System.out.println("  " + p);
            }
        }
        for (int count : new int[] {1_000, 300_000}) {
            String doc = doctype + "<entry " + "a=\"1\" ".repeat(count) + "key=\"k\">v</entry></properties>";
            outcome("repeated attribute x" + count,
                () -> new Properties().loadFromXML(new ByteArrayInputStream(doc.getBytes(StandardCharsets.UTF_8))));
        }
    }
}

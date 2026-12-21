import java.io.*;
import java.util.*;
import java.util.stream.*;

/**
 * An object whose toString() returns null, passed to every library method that turns an object
 * into text. String.valueOf returns the null; concatenation and most callers print "null"; some
 * callers throw. The object is chosen at run time so the optimizer cannot see it.
 */
public class NullToString {
    static class N { @Override public String toString() { return null; } }
    static class Cs implements CharSequence {
        public int length() { return 2; }
        public char charAt(int i) { return 'q'; }
        public CharSequence subSequence(int s, int e) { return "q".repeat(e - s); }
        @Override public String toString() { return null; }
    }
    interface Step { Object run() throws Exception; }
    static void show(String label, Step s) {
        try {
            Object r = s.run();
            System.out.println(label + " -> " + (r == null ? "<null ref>" : "[" + r + "]"));
        } catch (Exception e) {
            System.out.println(label + " -> " + e.getClass().getSimpleName());
        }
    }
    public static void main(String[] a) {
        Object o = a.length == 0 ? new N() : "x";
        CharSequence cs = a.length == 0 ? new Cs() : "x";
        show("valueOf", () -> String.valueOf(o));
        show("valueOf==null", () -> String.valueOf(o) == null);
        show("concat", () -> "c:" + o);
        show("concat2", () -> o + "!");
        show("sb.append", () -> new StringBuilder("<").append(o).append(">"));
        show("sb.insert", () -> new StringBuilder("<>").insert(1, o));
        show("sbuf.append", () -> new StringBuffer("<").append(o).append(">"));
        show("sbuf.insert", () -> new StringBuffer("<>").insert(1, o));
        show("sb.appendCs", () -> new StringBuilder("<").append(cs).append(">"));
        show("Objects.toString", () -> Objects.toString(o));
        show("Objects.toString2", () -> Objects.toString(o, "dflt"));
        show("format%s", () -> String.format("<%s>", o));
        show("format%S", () -> String.format("<%S>", o));
        show("format%6s", () -> String.format("<%6s>", o));
        show("format%.2s", () -> String.format("<%.2s>", o));
        show("format%-6s", () -> String.format("<%-6s>", o));
        show("join", () -> String.join(",", cs, "b"));
        show("joinList", () -> String.join(",", List.of(cs, "b")));
        show("joining", () -> Stream.of(cs, "b").collect(Collectors.joining(",")));
        show("List.toString", () -> List.of(o).toString());
        show("ArrayList.toString", () -> new ArrayList<>(List.of(o)).toString());
        show("Map.toString", () -> new TreeMap<>(Map.of("k", o)).toString());
        show("Arrays.toString", () -> Arrays.toString(new Object[] {o}));
        show("Arrays.deepToString", () -> Arrays.deepToString(new Object[] {o}));
        show("Optional.toString", () -> Optional.of(o).toString());
        show("AssertionError", () -> new AssertionError(o).getMessage());
        show("mapValueOf", () -> Stream.of(o).map(String::valueOf).collect(Collectors.toList()));
        show("StringWriter", () -> {
            StringWriter w = new StringWriter();
            PrintWriter p = new PrintWriter(w);
            p.print(o); p.print('|'); p.println(o); p.flush();
            return w.toString().replace(System.lineSeparator(), "/");
        });
        show("PrintStream", () -> {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            PrintStream p = new PrintStream(b, true);
            p.print(o); p.print('|'); p.println(o); p.append(cs); p.printf("%s", o);
            return b.toString().replace(System.lineSeparator(), "/");
        });
        show("sw.append", () -> new StringWriter().append(cs).toString());
        for (String f : new String[] {"%1s", "%-1s", "%.10s", "%.0s", "%1$s", "x%sy", "%2$s"}) {
            show("format" + f, () -> String.format(f, o, "z"));
        }
        show("formatter", () -> {
            StringBuilder out = new StringBuilder();
            new Formatter(out).format("%s|%s", o, null);
            return out;
        });
        System.out.println(o);
        try { System.out.print(o); } catch (NullPointerException e) { System.out.print("print NPE"); }
        System.out.println();
        String s = String.valueOf(o);
        try { System.out.println(s.length()); } catch (NullPointerException e) { System.out.println("NPE"); }
    }
}

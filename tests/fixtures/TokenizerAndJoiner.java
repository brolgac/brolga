import java.util.ArrayList;
import java.util.EventObject;
import java.util.List;
import java.util.StringJoiner;
import java.util.StringTokenizer;

/**
 * java.util.StringTokenizer, StringJoiner and EventObject, including their null and empty edges. An
 * implicit NullPointerException prints without its message.
 */
public class TokenizerAndJoiner {
    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            System.out.println(label + ": " + step.run());
        } catch (Exception e) {
            boolean implicit = e instanceof NullPointerException && (e.getMessage() == null || e.getMessage().startsWith("Cannot "));
            System.out.println(label + ": " + e.getClass().getName() + (implicit ? "" : ": " + e.getMessage()));
        }
    }

    static String tokens(StringTokenizer t) {
        List<String> out = new ArrayList<>();
        int before = t.countTokens();
        while (t.hasMoreTokens()) {
            out.add("[" + t.nextToken() + "]");
        }
        return before + " " + out + " " + t.countTokens() + " " + t.hasMoreElements();
    }

    public static void main(String[] args) {
        show("default delimiters", () -> tokens(new StringTokenizer(" a\tbb\n\nccc\r\fd  ")));
        show("given delimiters", () -> tokens(new StringTokenizer("a,b;;c,", ",;")));
        show("return delimiters", () -> tokens(new StringTokenizer("a,b;;c,", ",;", true)));
        show("only delimiters", () -> tokens(new StringTokenizer(",,,", ",")));
        show("only delimiters returned", () -> tokens(new StringTokenizer(",,", ",", true)));
        show("empty string", () -> tokens(new StringTokenizer("")));
        show("empty delimiters", () -> tokens(new StringTokenizer("a b", "")));
        show("supplementary delimiter", () -> tokens(new StringTokenizer("a😀b😀c", "😀")));
        show("supplementary returned", () -> tokens(new StringTokenizer("a😀b", "😀", true)));
        show("lone surrogate delimiter", () -> tokens(new StringTokenizer("a😀b\uD83Dc", "\uD83D")));
        show("supplementary token", () -> tokens(new StringTokenizer("x 😀 y")));
        show("delimiter change", () -> {
            StringTokenizer t = new StringTokenizer("a,b c,d e");
            return t.nextToken() + "|" + t.nextToken(",") + "|" + t.nextToken(" ") + "|" + t.countTokens() + "|" + t.nextToken() + "|" + t.hasMoreTokens();
        });
        show("delimiter change returned", () -> {
            StringTokenizer t = new StringTokenizer("a,b c", " ", true);
            return t.nextToken(",") + "|" + t.nextToken() + "|" + t.nextToken(" ") + "|" + t.nextToken();
        });
        show("next past end", () -> {
            StringTokenizer t = new StringTokenizer("a");
            t.nextToken();
            return t.nextToken();
        });
        show("next element past end", () -> new StringTokenizer("  ").nextElement());
        show("enumeration", () -> {
            StringTokenizer t = new StringTokenizer("x y");
            Object first = t.nextElement();
            return first.getClass().getName() + " " + first + " " + t.nextElement();
        });
        show("null string", () -> new StringTokenizer(null));
        show("null delimiters construct", () -> new StringTokenizer("a b", null) != null);
        show("null delimiters next", () -> new StringTokenizer("a b", null).nextToken());
        show("null delimiters has", () -> new StringTokenizer("a b", null).hasMoreTokens());
        show("null delimiters count", () -> new StringTokenizer("a b", null).countTokens());
        show("null delimiters on change", () -> new StringTokenizer("a b").nextToken(null));

        show("joiner", () -> new StringJoiner(", ").add("a").add("b").add("c"));
        show("joiner affixes", () -> new StringJoiner("-", "<", ">").add("x").add("").add("y"));
        show("joiner empty", () -> {
            StringJoiner j = new StringJoiner(",", "[", "]");
            return j + " " + j.length();
        });
        show("joiner empty value", () -> {
            StringJoiner j = new StringJoiner(",", "[", "]").setEmptyValue("EMPTY");
            String before = j + " " + j.length();
            j.add("q");
            return before + " / " + j + " " + j.length();
        });
        show("joiner empty value after add", () -> {
            StringJoiner j = new StringJoiner(",").add("a").setEmptyValue("E");
            return j + " " + j.length();
        });
        show("joiner empty string element", () -> {
            StringJoiner j = new StringJoiner(",").setEmptyValue("E").add("");
            return "[" + j + "] " + j.length();
        });
        show("joiner add null", () -> new StringJoiner("/").add(null).add("b"));
        show("joiner add builder", () -> {
            StringBuilder sb = new StringBuilder("one");
            StringJoiner j = new StringJoiner(" ").add(sb);
            sb.append("-changed");
            return j.add(sb);
        });
        show("joiner length", () -> new StringJoiner("::", "{", "}").add("ab").add("c").length());
        show("joiner merge", () -> {
            StringJoiner a = new StringJoiner(", ", "[", "]").add("a").add("b");
            StringJoiner b = new StringJoiner("-", "(", ")").add("x").add("y");
            return a.merge(b) + " " + a.length() + " " + b;
        });
        show("joiner merge empty", () -> {
            StringJoiner a = new StringJoiner(",").setEmptyValue("none");
            return a.merge(new StringJoiner("-").setEmptyValue("other")) + " " + a.length();
        });
        show("joiner merge into empty", () -> new StringJoiner(",", "<", ">").merge(new StringJoiner("-").add("p").add("q")));
        show("joiner merge self", () -> {
            StringJoiner a = new StringJoiner(",").add("a").add("b");
            return a.merge(a);
        });
        show("joiner toString twice", () -> {
            StringJoiner j = new StringJoiner(",").add("a");
            String first = j.toString();
            j.add("b");
            return first + " " + j;
        });
        show("joiner null delimiter", () -> new StringJoiner(null));
        show("joiner null prefix", () -> new StringJoiner(",", null, "]"));
        show("joiner null suffix", () -> new StringJoiner(",", "[", null));
        show("joiner all null", () -> new StringJoiner(null, null, null));
        show("joiner null delimiter and suffix", () -> new StringJoiner(null, "", null));
        show("joiner null empty value", () -> new StringJoiner(",").setEmptyValue(null));
        show("joiner merge null", () -> new StringJoiner(",").merge(null));
        show("joiner many", () -> {
            StringJoiner j = new StringJoiner("");
            for (int i = 0; i < 300; i++) {
                j.add(Integer.toString(i % 10));
            }
            return j.length() + " " + j.toString().substring(0, 25) + " " + j.toString().hashCode();
        });
        show("String.join", () -> String.join("|", List.of("a", "b")) + " " + String.join("|", "x"));

        show("event object", () -> {
            EventObject e = new EventObject("source-1");
            String s = e.toString();
            return e.getSource() + " " + s.substring(0, s.indexOf('[')) + " " + s.substring(s.indexOf('['));
        });
        show("event object null source", () -> new EventObject(null));
        show("event object subclass", () -> {
            class Ping extends EventObject {
                Ping(Object source) {
                    super(source);
                }
            }
            String s = new Ping(42).toString();
            return s.substring(s.indexOf('['));
        });
    }
}

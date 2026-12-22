import java.util.Scanner;
import java.util.regex.Pattern;

/** findInLine, findWithinHorizon and skip: line separators, horizons, anchors, empty matches, end of input. */
public class ScannerFind {
    interface Op {
        Object run(Scanner s);
    }

    static String esc(Object o) {
        if (o instanceof java.util.stream.Stream<?>) {
            return "stream";
        }
        if (!(o instanceof String s)) {
            return o instanceof Scanner ? "scanner" : String.valueOf(o);
        }
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else if (c < 0x20 || c > 0x7e) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    static String run(Scanner s, Op op) {
        try {
            return esc(op.run(s));
        } catch (NullPointerException e) {
            // The message of a NullPointerException is the JVM's own.
            return e.getClass().getName();
        } catch (Exception e) {
            return e.getClass().getName() + ": " + e.getMessage();
        }
    }

    static void probe(String label, String input, Op op) {
        Scanner s = new Scanner(input);
        String result = run(s, op);
        String rest = run(s, t -> t.hasNextLine() ? t.nextLine() : "<none>");
        System.out.println(label + " " + esc(input) + " -> " + result + " | rest " + rest);
    }

    static Op inLine(String p) {
        return s -> s.findInLine(p);
    }

    static Op horizon(String p, int h) {
        return s -> s.findWithinHorizon(p, h);
    }

    static Op skip(String p) {
        return s -> s.skip(p);
    }

    public static void main(String[] args) {
        for (String sep : new String[] {"\n", "\r\n", "\r", "\u2028", "\u2029", "\u0085", "\u000b", "\f"}) {
            probe("inLine across", "ab" + sep + "cd", inLine("cd"));
            probe("inLine before", "ab" + sep + "cd", inLine("b"));
            probe("inLine sep", "ab" + sep + "cd", inLine("b" + Pattern.quote(sep)));
        }
        probe("inLine at sep", "a\nb", s -> {
            s.next();
            return s.findInLine("b") + "/" + s.findInLine("");
        });
        probe("inLine empty", "abc", inLine(""));
        probe("inLine empty on empty", "", inLine(""));
        probe("inLine on empty", "", inLine("a"));
        probe("inLine nullable", "abc", inLine("x*"));
        probe("inLine $", "ab\ncd", inLine("b$"));
        probe("inLine \\z", "ab\ncd", inLine("b\\z"));
        probe("inLine $ only", "ab\ncd", inLine("$"));
        probe("inLine ^ at start", "ab\ncd", inLine("^ab"));
        probe("inLine ^ later", "ab cd", s -> {
            s.next();
            return s.findInLine("^ cd");
        });
        probe("inLine ^ after line", "ab\ncd", s -> {
            s.nextLine();
            return s.findInLine("^cd");
        });
        probe("inLine \\b later", "abcd", s -> {
            s.findInLine("ab");
            return s.findInLine("\\bcd");
        });
        probe("inLine lookbehind consumed", "abcd", s -> {
            s.findInLine("ab");
            return s.findInLine("(?<=b)cd");
        });
        probe("inLine lookbehind sep", "a\ncd", s -> {
            s.nextLine();
            return s.findInLine("(?<=a\\n)cd");
        });
        probe("inLine lookahead sep", "ab\ncd", inLine("b(?=\\nc)"));
        probe("inLine \\r\\n half", "ab\r\ncd", inLine("b\r"));

        probe("horizon 0", "aaa\nbbb", horizon("b+", 0));
        probe("horizon short", "aaabbb", horizon("b+", 3));
        probe("horizon clips", "aaabbb", horizon("b+", 4));
        probe("horizon exact", "aaabbb", horizon("b+", 6));
        probe("horizon long", "aaabbb", horizon("b+", 100));
        probe("horizon negative", "aaabbb", horizon("b+", -1));
        probe("horizon max", "aaabbb", horizon("b+", Integer.MAX_VALUE));
        probe("horizon newline", "aa\nbb", horizon("a\nb", 4));
        probe("horizon $", "aaabbb", horizon("a$", 3));
        probe("horizon \\z", "aaabbb", horizon("a\\z", 3));
        probe("horizon $ real", "aaa", horizon("a$", 3));
        probe("horizon \\b", "aaabbb", horizon("a\\b", 3));
        probe("horizon lookahead", "aaabbb", horizon("a(?=b)", 3));
        probe("horizon ^ later", "ab cd", s -> {
            s.next();
            return s.findWithinHorizon("^ cd", 0);
        });
        probe("horizon ^ later bounded", "ab cd", s -> {
            s.next();
            return s.findWithinHorizon("^ cd", 10);
        });
        probe("horizon ^ at start", "ab cd", horizon("^ab", 10));
        probe("horizon empty", "abc", horizon("", 0));
        probe("horizon empty bounded", "abc", horizon("", 1));
        probe("horizon nullable", "abc", horizon("x*", 0));
        probe("horizon on empty", "", horizon("a", 0));
        probe("horizon empty on empty", "", horizon("", 0));
        String astral = "\ud83d\ude00\ud83d\ude00ab";
        for (int h = 1; h <= 6; h++) {
            probe("horizon code points " + h, astral, horizon("a", h));
        }
        probe("horizon splits pair", "a\ud83d\ude00b", horizon("a.", 2));
        probe("horizon splits pair 1", "\ud83d\ude00b", horizon(".", 1));

        probe("skip ok", "  ab", skip("\\s*"));
        probe("skip no", "  ab", skip("ab"));
        probe("skip empty", "ab", skip(""));
        probe("skip on empty", "", skip("a"));
        probe("skip nullable on empty", "", skip("a*"));
        probe("skip across lines", "a\nb c", skip("a\\nb"));
        probe("skip $", "a", skip("a$"));
        probe("skip ^ later", "ab cd", s -> {
            s.next();
            return s.skip("^ ");
        });
        probe("skip lookahead", "abc", skip("a(?=b)"));
        probe("skip delim ignored", "a,b", s -> s.useDelimiter(",").skip("a,"));

        // Calls on a closed scanner, and null arguments before and after close.
        Op[] ops = {
            s -> s.findInLine("a"), s -> s.findInLine((String) null), s -> s.findInLine((Pattern) null),
            s -> s.findWithinHorizon("a", 0), s -> s.findWithinHorizon("a", -1), s -> s.findWithinHorizon((String) null, 0),
            s -> s.findWithinHorizon((Pattern) null, -1), s -> s.skip("a"), s -> s.skip((String) null),
            s -> s.skip((Pattern) null), s -> s.findAll("a"), s -> s.findAll((String) null),
            s -> s.findAll((Pattern) null), s -> s.findAll("("), s -> s.tokens(),
            s -> s.match(), s -> s.hasNext((Pattern) null), s -> s.next((Pattern) null), s -> s.hasNext((String) null),
            s -> s.next((String) null), s -> s.useDelimiter((String) null), s -> s.useDelimiter((Pattern) null),
            s -> s.useRadix(1), s -> s.useRadix(16), s -> s.radix(), s -> s.locale(),
            s -> s.delimiter(), s -> s.reset(), s -> s.ioException(), s -> s.hasNextInt(1), s -> s.nextInt(1),
            s -> s.hasNextBigInteger(), s -> s.nextBigDecimal(), s -> s.hasNextLine(), s -> s.nextLine(),
            s -> s.toString().startsWith("java.util.Scanner["), s -> s.hasNext(), s -> s.nextInt(16)
        };
        for (int i = 0; i < ops.length; i++) {
            System.out.println("open " + i + ": " + run(new Scanner("a"), ops[i]));
            Scanner s = new Scanner("a");
            s.close();
            System.out.println("closed " + i + ": " + run(s, ops[i]));
        }

        // A null delimiter is accepted, and no token can be read until it is replaced.
        Scanner s = new Scanner("a b\nc").useDelimiter((Pattern) null);
        Op[] unset = {
            x -> x.delimiter(), x -> x.hasNext(), x -> x.next(), x -> x.hasNextInt(), x -> x.nextLine(),
            x -> x.findInLine("c"), x -> x.reset().delimiter(), x -> x.hasNext()
        };
        for (Op op : unset) {
            System.out.println("unset: " + run(s, op));
        }
    }
}

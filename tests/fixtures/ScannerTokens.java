import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.CharBuffer;
import java.util.Scanner;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Scanner's tokens, lines, delimiters and closing. Every case runs over a String and over a
 * Readable that hands out one character per read, so tokens, line ends and delimiter matches
 * also fall across read boundaries.
 */
public class ScannerTokens {
    /** A source that returns at most one character per read. */
    static final class Trickle implements Readable {
        private final String text;
        private int pos;

        Trickle(String text) {
            this.text = text;
        }

        @Override
        public int read(CharBuffer cb) {
            if (pos == text.length()) {
                return -1;
            }
            cb.put(text.charAt(pos++));
            return 1;
        }
    }

    /** A source that fails after its text. */
    static final class Failing implements Readable {
        private final String text;
        private boolean done;

        Failing(String text) {
            this.text = text;
        }

        @Override
        public int read(CharBuffer cb) throws IOException {
            if (done) {
                throw new IOException("source failed");
            }
            done = true;
            cb.put(text);
            return text.length();
        }
    }

    static void probe(String label, String input, Function<Scanner, Object> op) {
        String a = run(new Scanner(input), op);
        String b = run(new Scanner(new Trickle(input)), op);
        System.out.println(label + " [" + escape(input) + "] -> " + a);
        if (!a.equals(b)) {
            System.out.println("  one char per read -> " + b);
        }
    }

    static String run(Scanner s, Function<Scanner, Object> op) {
        StringBuilder out = new StringBuilder();
        try {
            Object r = op.apply(s);
            out.append(r instanceof String str ? "\"" + escape(str) + "\"" : String.valueOf(r));
        } catch (RuntimeException e) {
            out.append(e.getClass().getName()).append(": ").append(e.getMessage());
        }
        String left;
        try {
            left = s.hasNext() ? "\"" + escape(s.next()) + "\"" : "<none>";
        } catch (RuntimeException e) {
            left = e.getClass().getSimpleName();
        }
        out.append(" | left ").append(left);
        return out.toString();
    }

    static String escape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n') {
                b.append("\\n");
            } else if (c == '\r') {
                b.append("\\r");
            } else if (c >= 0x20 && c < 0x7f) {
                b.append(c);
            } else {
                b.append("\\u").append(Integer.toHexString(c | 0x10000).substring(1));
            }
        }
        return b.toString();
    }

    /** Loops stop after this many tokens or lines, so one that never ends stays small. */
    static final int LIMIT = 1000;

    static String all(Scanner s) {
        StringBuilder b = new StringBuilder();
        for (int n = 0; s.hasNext(); n++) {
            if (n == LIMIT) {
                return b.append(" ... no end").toString();
            }
            b.append('"').append(escape(s.next())).append("\",");
        }
        return b.toString();
    }

    static String lines(Scanner s) {
        StringBuilder b = new StringBuilder();
        for (int n = 0; s.hasNextLine(); n++) {
            if (n == LIMIT) {
                return b.append(" ... no end").toString();
            }
            b.append('"').append(escape(s.nextLine())).append("\",");
        }
        return b.toString();
    }

    public static void main(String[] args) {
        probe("next", "", Scanner::next);
        probe("next", "   \n\t ", Scanner::next);
        probe("next", "  a  b ", Scanner::next);
        probe("all", "  leading and trailing  \n\n  ", ScannerTokens::all);
        probe("all", "a\u00a0b\u2007c\u202fd\u2003e\u001cf\u000bg\u000ch\u2028i", ScannerTokens::all);
        probe("hasNext", " \n ", Scanner::hasNext);
        probe("hasNext", "x", s -> s.hasNext() + " " + s.hasNext());

        probe("nextLine", "", Scanner::nextLine);
        probe("nextLine", "\n", Scanner::nextLine);
        probe("nextLine", "abc", Scanner::nextLine);
        probe("lines", "a\r\nb\rc\nd\u2028e\u0085f\u2029g\u000bh\u000ci", ScannerTokens::lines);
        probe("lines", "abc\r", ScannerTokens::lines);
        probe("lines", "a\n\nb\n", ScannerTokens::lines);
        probe("lines", "\r\n\r\n", ScannerTokens::lines);
        probe("lines", "\n\r", ScannerTokens::lines);
        probe("hasNextLine", "", Scanner::hasNextLine);
        probe("hasNextLine", "\n", Scanner::hasNextLine);
        probe("hasNextLine", "a\n", s -> s.nextLine() + "|" + s.hasNextLine());
        probe("int then line", "12\nrest", s -> s.nextInt() + "/" + s.nextLine() + "/" + s.nextLine());
        probe("int then line", "12  x y\n", s -> s.nextInt() + "/" + s.nextLine());
        probe("line then int", "\n\n 7", s -> s.nextLine() + "/" + s.nextInt());
        probe("hasNext then line", "  a b\nc", s -> s.hasNext() + "/" + s.nextLine());
        probe("hasNextInt then line", "  4\nc", s -> s.hasNextInt() + "/" + s.nextLine());
        probe("next then line", "a b\r\nc", s -> s.next() + "/" + s.nextLine() + "/" + s.nextLine());

        probe("delim ,", "a,b,,c", s -> all(s.useDelimiter(",")));
        probe("delim ,", ",a,b,", s -> all(s.useDelimiter(",")));
        probe("delim ,", ",,a", s -> all(s.useDelimiter(",")));
        probe("delim ,", "a b,c\n,d", s -> all(s.useDelimiter(",")));
        probe("delim ,+", ",,a,,b,,", s -> all(s.useDelimiter(",+")));
        probe("delim \\s*,\\s*", " a , b ,c ", s -> all(s.useDelimiter("\\s*,\\s*")));
        probe("delim \\s*,\\s*", "1 , 2,3", s -> {
            Scanner t = s.useDelimiter("\\s*,\\s*");
            return t.nextInt() + t.nextInt() + t.nextInt();
        });
        probe("delim x*", "abc", s -> all(s.useDelimiter("x*")));
        probe("delim line", "a b\nc d\n\ne", s -> all(s.useDelimiter("\n")));
        probe("delim \\R", "a b\r\nc d\n\ne", s -> all(s.useDelimiter("\\R")));
        probe("delim pattern", "1;2;;3", s -> all(s.useDelimiter(Pattern.compile(";"))));
        probe("delim then line", "a,b\nc,d", s -> s.useDelimiter(",").next() + "/" + s.nextLine());
        probe("delim shown", "x", s -> s.useDelimiter(",").delimiter().pattern());
        probe("default delim", "x", s -> s.delimiter().pattern());
        probe("reset", "a,b c", s -> s.useDelimiter(",").next() + "/" + s.reset().delimiter() + "/" + s.next());

        probe("hasNext(pattern)", "abc 12", s -> s.hasNext("[a-c]+") + "/" + s.hasNext("ab"));
        probe("next(pattern)", "abc 12", s -> s.next("[a-c]+") + "/" + s.next("[a-c]+"));
        probe("next(pattern)", "abc", s -> s.next("ab"));
        probe("next(Pattern)", "a1 b2", s -> s.next(Pattern.compile("\\w\\d")) + s.hasNext(Pattern.compile("b.")));
        probe("iterator", "x y z", s -> {
            StringBuilder b = new StringBuilder();
            for (int n = 0; n < LIMIT && s.hasNext(); n++) {
                b.append(s.next()).append('+');
            }
            return b.toString();
        });
        probe("remove", "x", s -> {
            s.remove();
            return "removed";
        });

        probe("closed next", "a", s -> {
            s.close();
            return s.next();
        });
        probe("closed hasNextLine", "a", s -> {
            s.close();
            return s.hasNextLine();
        });
        probe("closed twice", "a", s -> {
            s.close();
            s.close();
            return s.delimiter() + " " + s.ioException();
        });

        Scanner failing = new Scanner(new Failing("one two"));
        System.out.println("failing: " + all(failing) + " " + failing.ioException());
        StringReader reader = new StringReader("x");
        new Scanner(reader).close();
        try {
            reader.read();
            System.out.println("reader still open");
        } catch (IOException e) {
            System.out.println("reader closed: " + e.getMessage());
        }

        nulls();
    }

    static void nulls() {
        Runnable[] cases = {
            () -> new Scanner((String) null),
            () -> new Scanner((InputStream) null),
            () -> new Scanner((Readable) null),
            () -> new Scanner(System.in, (String) null),
            () -> new Scanner(System.in, "no-such-charset"),
            () -> new Scanner("a").next((Pattern) null),
            () -> new Scanner("a").remove(),
        };
        for (Runnable r : cases) {
            try {
                r.run();
                System.out.println("no exception");
            } catch (RuntimeException e) {
                System.out.println(e.getClass().getName() + ": " + e.getMessage());
            }
        }
    }
}

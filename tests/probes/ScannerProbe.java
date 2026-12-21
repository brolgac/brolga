import java.util.Locale;
import java.util.Scanner;

/** Prints what the JVM's Scanner does for each case; the output settles our Scanner's behaviour. */
public class ScannerProbe {
    interface Op {
        Object run(Scanner s);
    }

    static void probe(String label, String input, Op op) {
        Scanner s = new Scanner(input);
        StringBuilder out = new StringBuilder();
        try {
            out.append(show(op.run(s)));
        } catch (Exception e) {
            out.append(e.getClass().getName()).append(": ").append(e.getMessage());
        }
        // What is left: the next token, if any.
        try {
            out.append("  | rest next()=").append(show(s.hasNext() ? s.next() : "<none>"));
        } catch (Exception e) {
            out.append("  | rest ").append(e.getClass().getSimpleName());
        }
        System.out.println(label + " [" + esc(input) + "] -> " + out);
    }

    static String show(Object o) {
        return o instanceof String str ? "\"" + esc(str) + "\"" : String.valueOf(o);
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else if (c < 0x20 || c > 0x7e) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.toString();
    }

    public static void main(String[] args) {
        System.out.println("default format locale: " + Locale.getDefault(Locale.Category.FORMAT));
        String[] ints = {"5", "+5", "-5", "-0", "007", "1,000", "-1,000", "+1,000", "1,00", "1,0000",
            ",100", "100,", "10,00,000", "1,000,000", "12,345,678", "1000,000", "١٢", "2147483647",
            "2147483648", "-2147483648", "-2147483649", "0x10", "1_000", "abc", "5abc", "--5", "+-5", "+", "-",
            "５", "(5)"};
        for (String in : ints) {
            probe("nextInt", in, Scanner::nextInt);
            probe("hasNextInt", in, Scanner::hasNextInt);
        }
        String[] longs = {"9223372036854775807", "9223372036854775808", "-9223372036854775808", "1,000,000,000,000"};
        for (String in : longs) {
            probe("nextLong", in, Scanner::nextLong);
        }
        String[] doubles = {"1.5", "-1.5", "+1.5", "1,234.5", "1,234,567.25", ".5", "-.5", "5.", "1e3", "1E-3",
            "1.5e+2", "1,000e2", "e3", "1e", "NaN", "-NaN", "Infinity", "-Infinity", "+Infinity", "infinity",
            "nan", "0x1p3", "1.5f", "1d", "1.5.5", "1,2.5", "١.٢", "007.5", "1.", "-", "4",
            "123456789012345678901234567890", "1e400", "∞"};
        for (String in : doubles) {
            probe("nextDouble", in, Scanner::nextDouble);
            probe("hasNextDouble", in, Scanner::hasNextDouble);
        }
        probe("nextFloat", "1.1", Scanner::nextFloat);
        probe("nextShort", "40000", Scanner::nextShort);
        probe("nextByte", "127", Scanner::nextByte);
        probe("nextByte", "128", Scanner::nextByte);
        String[] bools = {"true", "TRUE", "False", "yes", "1"};
        for (String in : bools) {
            probe("nextBoolean", in, Scanner::nextBoolean);
            probe("hasNextBoolean", in, Scanner::hasNextBoolean);
        }

        probe("next", "", Scanner::next);
        probe("next", "   \n\t ", Scanner::next);
        probe("next", "  a  b ", Scanner::next);
        probe("nextLine", "", Scanner::nextLine);
        probe("nextLine", "\n", Scanner::nextLine);
        probe("nextLine", "abc", Scanner::nextLine);
        probe("nextLine", "a\r\nb", Scanner::nextLine);
        probe("nextLine", "a\rb", Scanner::nextLine);
        probe("nextLine", "a b", Scanner::nextLine);
        probe("nextLine", "a\u0085b", Scanner::nextLine);
        probe("nextLine", "a b", Scanner::nextLine);
        probe("nextLine", "a\u000bb", Scanner::nextLine);
        probe("nextLine", "a\fb", Scanner::nextLine);
        probe("nextLine", "abc\r", Scanner::nextLine);
        probe("hasNextLine", "", Scanner::hasNextLine);
        probe("hasNextLine", "\n", Scanner::hasNextLine);
        probe("hasNext", " \n ", Scanner::hasNext);
        probe("intThenLine", "12\nrest", s -> s.nextInt() + "/" + show(s.nextLine()) + "/" + show(s.nextLine()));
        probe("intThenLine", "12  x y\n", s -> s.nextInt() + "/" + show(s.nextLine()));
        probe("lineThenInt", "\n\n 7", s -> show(s.nextLine()) + "/" + s.nextInt());
        probe("mismatchThenNext", "abc 4", s -> {
            try {
                s.nextInt();
                return "no exception";
            } catch (Exception e) {
                return e.getClass().getSimpleName() + " then " + show(s.next()) + " " + s.nextInt();
            }
        });
        probe("hasNextThenLine", "  a b\nc", s -> s.hasNext() + "/" + show(s.nextLine()));
        probe("hasNextIntThenLine", "  4\nc", s -> s.hasNextInt() + "/" + show(s.nextLine()));
        probe("whitespaceKinds", "a b c d e\u001cf", s -> {
            StringBuilder b = new StringBuilder();
            while (s.hasNext()) b.append(show(s.next())).append(',');
            return b.toString();
        });

        Op all = s -> {
            StringBuilder b = new StringBuilder();
            while (s.hasNext()) b.append(show(s.next())).append(',');
            return b.toString();
        };
        probe("delim ,", "a,b,,c", s -> all.run(s.useDelimiter(",")));
        probe("delim ,", ",a,b,", s -> all.run(s.useDelimiter(",")));
        probe("delim ,", ",,a", s -> all.run(s.useDelimiter(",")));
        probe("delim ,", "a b,c\n,d", s -> all.run(s.useDelimiter(",")));
        probe("delim ,+", ",,a,,b,,", s -> all.run(s.useDelimiter(",+")));
        probe("delim \\s*,\\s*", " a , b ,c ", s -> all.run(s.useDelimiter("\\s*,\\s*")));
        probe("delim \\s*,\\s*", "1 , 2,3", s -> s.useDelimiter("\\s*,\\s*").nextInt() + s.nextInt() + s.nextInt());
        probe("delim empty-able x*", "abc", s -> all.run(s.useDelimiter("x*")));
        probe("delim line", "a b\nc d\n\ne", s -> all.run(s.useDelimiter("\n")));
        probe("delim then nextLine", "a,b\nc,d", s -> show(s.useDelimiter(",").next()) + "/" + show(s.nextLine()));
        probe("delim toString", "x", s -> s.useDelimiter(",").delimiter().toString());
        probe("default delimiter", "x", s -> s.delimiter().toString());
        probe("reset", "a,b c", s -> show(s.useDelimiter(",").next()) + "/" + s.reset().delimiter() + "/" + show(s.next()));

        probe("hasNext(pat)", "abc 12", s -> s.hasNext("[a-c]+") + "/" + s.hasNext("ab"));
        probe("next(pat)", "abc 12", s -> show(s.next("[a-c]+")) + "/" + show(s.next("[a-c]+")));
        probe("next(pat) prefix", "abc", s -> s.next("ab"));

        probe("closed next", "a", s -> {
            s.close();
            return s.next();
        });
        probe("closed hasNext", "a", s -> {
            s.close();
            return s.hasNext();
        });
        probe("closed twice", "a", s -> {
            s.close();
            s.close();
            return "ok";
        });
        probe("closed delimiter", "a", s -> {
            s.close();
            return s.delimiter().toString();
        });
        probe("closed ioException", "a", s -> {
            s.close();
            return s.ioException();
        });
        probe("locale", "a", s -> s.locale());
        probe("radix", "a", s -> s.radix());
    }
}

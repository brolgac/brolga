import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Formattable;
import java.util.FormattableFlags;
import java.util.Formatter;
import java.util.IllegalFormatException;
import java.util.Locale;

/** java.util.Formatter conversions, flags and errors for the root and US locales. */
public class FormatSpecifiers {
    interface Step {
        Object run() throws Exception;
    }

    /** Prints a result with %n's line separator shown as \n, so output is the same on every platform. */
    static void show(String label, Step step) {
        try {
            System.out.println(label + " => [" + String.valueOf(step.run()).replace(System.lineSeparator(), "\n") + "]");
        } catch (IllegalFormatException e) {
            System.out.println(label + " => " + e.getClass().getName() + ": " + e.getMessage());
        } catch (Exception e) {
            System.out.println(label + " => " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static void fmt(String format, Object... args) {
        show(format, () -> String.format(format, args));
    }

    static final class Named implements Formattable {
        @Override
        public void formatTo(Formatter formatter, int flags, int width, int precision) {
            String text = "named";
            if ((flags & FormattableFlags.UPPERCASE) != 0) {
                text = text.toUpperCase();
            }
            if (precision >= 0 && precision < text.length()) {
                text = text.substring(0, precision);
            }
            boolean left = (flags & FormattableFlags.LEFT_JUSTIFY) != 0;
            boolean alternate = (flags & FormattableFlags.ALTERNATE) != 0;
            formatter.format(left ? "%-" + Math.max(width, 1) + "s" : "%" + Math.max(width, 1) + "s",
                    (alternate ? "#" : "") + text);
        }

        @Override
        public String toString() {
            return "Named.toString";
        }
    }

    static final double[] DOUBLES = {0.0, -0.0, 1.0, -1.0, 0.5, 1.5, 2.5, 0.125, 0.375, 1.005, 2.675, 1.115,
        0.045, 9.995, 99.5, 123456.789, 1e-5, 1.2345e-7, 1e7, 1.5e10, 1e21, 1.2345678901234567e22, 0.1 + 0.2,
        1.0 / 3, 2.0 / 3, 100.0, 1e-300, 4.9e-324, Double.MIN_NORMAL, Double.MAX_VALUE, 123456789.0, 0.00001,
        0.0001, 0.001, 9.9999e-5, 999999.5, 9999999.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};

    static final String[] DOUBLE_FORMATS = {"%f", "%.0f", "%.1f", "%.2f", "%.3f", "%.10f", "%.20f", "%e", "%.0e",
        "%.3e", "%.15e", "%E", "%g", "%.0g", "%.1g", "%.3g", "%.10g", "%G", "%a", "%.3a", "%A", "%.0a", "%,.2f",
        "%+.1f", "% .1f", "%(.2f", "%012.3f", "%-12.2e|", "%#.0f", "%#.0e", "%#g", "%,f", "%(,012.2f", "%+e", "%s",
        "%10.4g", "%-+,15.3f|", "%#a", "%.17g", "%.1e"};

    public static void main(String[] args) {
        // UTF-8 whatever the JVM's stdout encoding, so non-ASCII results compare the same everywhere.
        System.setOut(new PrintStream(System.out, true, StandardCharsets.UTF_8));
        Locale.setDefault(Locale.US);
        System.out.println("%n is the line separator: " + String.format("%n").equals(System.lineSeparator()));
        strings();
        directiveShapes();
        localeCase();
        characters();
        integers();
        floats();
        bigNumbers();
        indexing();
        errors();
        streams();
        locales();
        nulls();
        flagMatrix();
        hexPadding();
        hugePrecision();
    }

    /** Null with a precision or an uppercase conversion: the text "null" is cut and uppercased. */
    static void nulls() {
        String[] formats = {"%.1e", "%.0f", "%.3E", "%5.1A", "%8.6A", "%+08.17A", "%.2g", "%12.0a", "%X", "%12X",
            "%G", "%-12.3G", "%.2a", "%E", "%(,.1f", "%#x", "%,d", "%.2S", "%.1B", "%.3H", "%C", "%5.2s"};
        for (String format : formats) {
            show(format + " of null", () -> String.format(format, (Object) null));
        }
    }

    /**
     * Every combination of flags, a width and a precision for each conversion. Each conversion's
     * outcomes, values and exception messages alike, are folded into one hash, so the order of the
     * checks and the text of every message are compared.
     */
    static void flagMatrix() {
        String flags = "-#+ 0,(";
        for (char c : "bBhHsScCdoxXeEfgGaA%n".toCharArray()) {
            Object[] values = switch (Character.toLowerCase(c)) {
                case 'c' -> new Object[] {'x', null};
                case 'd', 'o', 'x' -> new Object[] {-42, new BigInteger("-42"), null};
                case 'e', 'f', 'g' -> new Object[] {-2.5, new BigDecimal("-2.5"), null};
                case 'a' -> new Object[] {-2.5, -2.5f, 1.4e-45f, null};
                default -> new Object[] {"str", null};
            };
            int hash = 0;
            int count = 0;
            for (int mask = 0; mask < 128; mask++) {
                StringBuilder f = new StringBuilder("%");
                for (int i = 0; i < 7; i++) {
                    if ((mask & (1 << i)) != 0) {
                        f.append(flags.charAt(i));
                    }
                }
                for (String width : new String[] {"", "12"}) {
                    for (String precision : new String[] {"", ".2"}) {
                        String format = f + width + precision + c;
                        for (Object value : values) {
                            String out;
                            try {
                                out = String.format(Locale.US, format, value).replace(System.lineSeparator(), "\n");
                            } catch (IllegalFormatException e) {
                                out = e.getClass().getName() + ": " + e.getMessage();
                            }
                            hash = hash * 31 + (format + "=" + out).hashCode();
                            count++;
                        }
                    }
                }
            }
            System.out.println("flag matrix %" + c + ": " + count + " cases, hash " + Integer.toHexString(hash));
        }
        String[] samples = {"%-.2d", "% +5.20d", "%0.2x", "%-012.2d", "%#.2d", "%-#(.10b", "%,(-C", "%+#.10b",
            "%#0b", "%-0c", "%-#c", "%+- 12.20A", "% #+5A", "%-012X", "%-12.2E", "%(A", "%,X"};
        for (String format : samples) {
            show(format, () -> String.format(Locale.US, format, -42));
        }
    }

    /** Zero padding for %a is sized from the shortest form of the rounded value. */
    static void hexPadding() {
        String[] formats = {"%020.2a", "%+020.2a", "% 020.2a", "%020.15a", "%020.1a", "%025.6a", "%012.2a",
            "%012.3a", "%030.14a", "%.13a", "%.15a", "%020.3A"};
        Object[] values = {1.0, -2.5, 4.9e-324, 1.0e-310, 0.1, -0.0, -2.5f, 1.4e-45f, 3.4028235e38f};
        for (String format : formats) {
            StringBuilder line = new StringBuilder(format + ":");
            for (Object value : values) {
                line.append(" [").append(String.format(Locale.US, format, value)).append(']');
            }
            System.out.println(line);
        }
    }

    static void strings() {
        fmt("%s %S %10s|%-10s|%.3s|%-8.2S|", "abc", "abc", "right", "left", "truncate", "upper");
        fmt("%s %s %s", null, 42, new int[0].length);
        fmt("%b %B %b %b %b %5b|%-6B|%.2b", true, false, null, "x", 0, true, false, true);
        fmt("%h %H %h %h", "hello", "hello", null, 255);
        fmt("%s %S %-12s| %12.3s| %#s %#.2S", new Named(), new Named(), new Named(), new Named(), new Named(),
                new Named());
        fmt("%%|%5%|%-5%|%n|");
        fmt("%s", (Object) new String[] {"a"}.length);
        fmt("%s %s", 1.5f, 1e-5);
        fmt("%s", new StringBuilder("sb"));
        fmt("no specifiers");
        fmt("");
        fmt("%s %<s %s %<S", "one", "two");
        fmt("%2$s %1$s %2$s %s %s %s", "a", "b", "c");
        fmt("%1$s %s %1$s %s", "x", "y");
    }

    /**
     * Incomplete directives are unknown conversions, reported before any bad index, flag, width or
     * precision; complete ones report those first.
     */
    static void directiveShapes() {
        String[] formats = {"%", "%-", "%--", "%--!", "%5", "%5!", "%-5!", "%t", "%t!", "%T5", "%tq", "%-t", "%t%",
            "%1$", "%0$?", "%0$s", "%2147483648", "%2147483648d", "%.2147483648", "%.2147483648d", "%9999999999$",
            "%9999999999$s", "%.", "%5.s", "%-0!", "%--q", "%-#q", "%,,d", "%1$1$s", "%<1$s", "%-2$s", "%2$-s", "%-%",
            "%2$-%", "%2$%", "%-#tY", "%#tY", "%#TY", "%.0.0f", "% "};
        for (String format : formats) {
            show("shape " + format, () -> String.format(Locale.US, format, (Object) null));
        }
    }

    /**
     * Text conversions upper-case in the active locale, or the default when it is null; numbers do
     * not. A Formattable sees the locale of the call. Turkish and Azeri map dotted and dotless i.
     */
    static void localeCase() {
        Locale tr = Locale.forLanguageTag("tr-TR");
        show("tr %S %C %.1S", () -> String.format(tr, "%S %C %.1S %C", "i", 'i', "i", 0x69));
        show("tr numbers", () -> String.format(tr, "%B %H %S %X %E %A", "x", "i", null, 0xabc, Double.POSITIVE_INFINITY, 1.0));
        show("null locale %S", () -> String.format((Locale) null, "%S", "i"));
        Locale.setDefault(tr);
        show("tr default, null locale %S", () -> String.format((Locale) null, "%S", "i"));
        show("tr default, US %S", () -> String.format(Locale.US, "%S", "i"));
        show("tr default %S", () -> String.format("%S", "i"));
        Locale.setDefault(Locale.US);
        Formattable mark = (f, flags, width, precision) -> f.format("<%s/%s/%s/%s>", f.locale(), flags, width, precision);
        show("formattable locale", () -> new Formatter(Locale.US).format(tr, "%-#9.2S", mark));
        show("formattable same locale", () -> new Formatter(Locale.US).format(Locale.US, "%S", mark));
        BigDecimal tiny = BigDecimal.valueOf(1, Integer.MIN_VALUE);
        BigDecimal huge = BigDecimal.valueOf(1, Integer.MAX_VALUE);
        show("min scale", () -> String.format(Locale.US, "%.1e %.2g %e", tiny, tiny, BigDecimal.valueOf(0, Integer.MIN_VALUE)));
        show("max scale", () -> String.format(Locale.US, "%.1e %.2g %e", huge, huge, BigDecimal.valueOf(0, Integer.MAX_VALUE)));
        String text = "Ii\u0130\u0131 I\u0307 i\u0307 I\u0300 \u00df";
        for (String tag : new String[] {"tr", "az-Latn-AZ", "TR", "en", "und"}) {
            Locale l = Locale.forLanguageTag(tag);
            show("case " + tag, () -> escape(text.toUpperCase(l)) + " " + escape(text.toLowerCase(l)));
        }
    }

    static String escape(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            out.append(c < 128 ? String.valueOf(c) : String.format("\\u%04X", (int) c));
        }
        return out.toString();
    }

    static void characters() {
        fmt("%c %C %c %c %5c|%-3c|", 'a', 'b', 65, (byte) 66, 'z', 'y');
        fmt("%c", 0x1F600);
        fmt("%c", (short) 67);
        fmt("%c", (Object) null);
        fmt("%c", 0x110000);
        fmt("%c", -1);
        fmt("%c", "s");
        fmt("%#c", 'a');
        fmt("%.2c", 'a');
    }

    static void integers() {
        Object[] values = {0, 1, -1, 42, -42, 1234567, -1234567, Integer.MAX_VALUE, Integer.MIN_VALUE, Long.MAX_VALUE,
            Long.MIN_VALUE, (byte) -1, (short) -1, (byte) 127, (short) 32767, 255L};
        String[] formats = {"%d", "%5d", "%-5d|", "%05d", "%+d", "% d", "%(d", "%,d", "%+,d", "%(,10d", "%-+8d|",
            "%o", "%#o", "%x", "%#x", "%X", "%#X", "%08x", "%-8X|", "%#10o", "%(o", "%+x"};
        for (String format : formats) {
            StringBuilder sb = new StringBuilder(format + " =>");
            for (Object value : values) {
                try {
                    sb.append(" [").append(String.format(format, value)).append(']');
                } catch (IllegalFormatException e) {
                    sb.append(" [").append(e.getClass().getSimpleName()).append(": ").append(e.getMessage()).append(']');
                }
            }
            System.out.println(sb);
        }
        fmt("%d", (Object) null);
        fmt("%x", (Object) null);
        fmt("%d", 'c');
        fmt("%d", 1.5);
        fmt("%x", 1.5);
        fmt("%.2d", 5);
        fmt("%#d", 5);
        fmt("%-d", 5);
        fmt("%0d", 5);
        fmt("%-05d", 5);
        fmt("%+ d", 5);
        fmt("%,x", 5);
        fmt("%,o", 5);
        fmt("% x", 5);
    }

    static void floats() {
        for (String format : DOUBLE_FORMATS) {
            StringBuilder sb = new StringBuilder(format + " =>");
            for (double value : DOUBLES) {
                try {
                    sb.append(" [").append(String.format(format, value)).append(']');
                } catch (IllegalFormatException e) {
                    sb.append(" [").append(e.getClass().getSimpleName()).append(": ").append(e.getMessage()).append(']');
                }
            }
            System.out.println(sb);
        }
        float[] floats = {0.1f, 1.005f, 3.4028235e38f, 1.4e-45f, 0.3f, 16777217f, Float.NaN, -2.5f};
        for (String format : new String[] {"%f", "%.2f", "%e", "%g", "%a", "%.10f", "%s"}) {
            StringBuilder sb = new StringBuilder("float " + format + " =>");
            for (float value : floats) {
                sb.append(" [").append(String.format(format, value)).append(']');
            }
            System.out.println(sb);
        }
        fmt("%f", (Object) null);
        fmt("%e", 5);
        fmt("%f", "x");
        fmt("%#x", 1.0);
        fmt("%,e", 1.0);
        fmt("%,a", 1.0);
        fmt("%(a", 1.0);
        fmt("%0a", 1.0);
        fmt("%010a", -1.0);
        fmt("%,g", 1234567.0);
        fmt("%#g", 1.0);
        fmt("%+ f", 1.0);
        fmt("%-f", 1.0);
        fmt("%-0f", 1.0);
        fmt("%.0f %.0f %.0f %.0f", 0.5, 1.5, 2.5, -0.5);
        fmt("%.1f %.1f %.1f", 0.05, 0.15, 0.25);
        fmt("%.2f %.2f %.2f", 0.125, 0.135, 0.145);
        fmt("%.3e %.3e", 1.0005, 1.00049999);
        fmt("%.4g %.4g %.4g", 0.00012345, 123456.0, 99995.0);
    }

    static void bigNumbers() {
        BigInteger[] ints = {BigInteger.ZERO, new BigInteger("123456789012345678901234567890"),
            new BigInteger("-98765432109876543210"), BigInteger.ONE.shiftLeft(100), BigInteger.valueOf(-255)};
        for (String format : new String[] {"%d", "%,d", "%+d", "%(d", "%030d", "%x", "%#X", "%o", "%#o", "%(x",
            "%+o", "%-40d|"}) {
            StringBuilder sb = new StringBuilder("big " + format + " =>");
            for (BigInteger value : ints) {
                sb.append(" [").append(String.format(format, value)).append(']');
            }
            System.out.println(sb);
        }
        BigDecimal[] decimals = {BigDecimal.ZERO, new BigDecimal("0.000"), new BigDecimal("1.005"),
            new BigDecimal("-2.675"), new BigDecimal("123456789.987654321"), new BigDecimal("1E+30"),
            new BigDecimal("1E-30"), new BigDecimal("-0.0000125"), new BigDecimal("99.995"),
            new BigDecimal("12345678901234567890.5")};
        for (String format : new String[] {"%f", "%.2f", "%.0f", "%,.3f", "%e", "%.2e", "%g", "%.3g", "%s",
            "%+(,20.4f", "%.25f", "%E"}) {
            StringBuilder sb = new StringBuilder("decimal " + format + " =>");
            for (BigDecimal value : decimals) {
                sb.append(" [").append(String.format(format, value)).append(']');
            }
            System.out.println(sb);
        }
        fmt("%a", new BigDecimal("1.5"));
        fmt("%c", BigInteger.ONE);
    }

    static void indexing() {
        fmt("%3$s %1$s", "a", "b", "c");
        fmt("%<s", "a");
        fmt("%4$s", "a");
        fmt("%0$s", "a");
        fmt("%s %s", "only");
        fmt("%s", (Object[]) null);
        fmt("%2$s", (Object) null);
        fmt("%1$-5s|%1$5s|", "x");
        fmt("%-<s", "x");
    }

    static void errors() {
        String[] bad = {"%", "%q", "%-", "%5", "%.", "%.5", "%--5s", "%++d", "%#s", "%-s", "%0s", "%,s", "%(s",
            "%.2n", "%5n", "%-n", "%#%", "%.1%", "%-%", "%0-5d", "%,c", "%1$", "%$s", "%10$5$s", "%Q", "%t", "%tH",
            "%-#5s", "% 5c", "%+c", "%2147483648s", "%.2147483648s", "%1$<s", "%z", "%5.2.1f", "%ls", "%-.5s",
            "%99999999999999999999d"};
        for (String format : bad) {
            fmt(format, 1);
        }
    }

    static void streams() {
        StringBuilder sb = new StringBuilder();
        Formatter f = new Formatter(sb);
        f.format("%d-%s", 1, "a").format("|%5.1f", 2.25);
        System.out.println("formatter sb: " + f + " " + f.out().getClass().getSimpleName() + " " + f.locale());
        f.close();
        show("closed format", () -> f.format("x"));
        show("closed toString", f::toString);
        show("closed locale", f::locale);
        show("closed out", f::out);
        Formatter g = new Formatter();
        g.format(Locale.ROOT, "%,d", 1234567);
        System.out.println("formatter default: " + g + " ioException=" + g.ioException());
        Formatter h = new Formatter(Locale.ROOT);
        System.out.println("formatter root locale: " + h.locale() + " " + h.format("%,.2f", 1234.5));
        System.out.println("formatter null locale: " + new Formatter((Locale) null).format("%,.2f %e", 1234.5, 0.5));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bytes, true);
        ps.printf("%s=%d%n", "k", 7).format(Locale.ROOT, "[%,d]", 1234567).printf(Locale.US, "(%.1f)", 0.25);
        ps.flush();
        System.out.println("print stream: " + bytes.toString().replace(System.lineSeparator(), "\\n"));
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.printf("%05d", 42).format("|%S", "w").printf(Locale.ROOT, "|%x", 255);
        pw.flush();
        System.out.println("print writer: " + sw);
        System.out.println("formatted: " + "%d+%d=%d".formatted(1, 2, 3));
        System.out.println("String.format locale: " + String.format(Locale.ROOT, "%,.3f", 9876.54321) + " "
                + String.format((Locale) null, "%,d", 1000));
        System.out.printf("printf to System.out %d%n", 99);
        System.out.format("format to System.out %s%n", "ok");
    }

    /** More digits than a String can hold: a finite number is refused at once, and the rest print. */
    static void hugePrecision() {
        for (String format : new String[] {"%.2147483645g", "%.2147483647g", "%.2147483647f", "%.2147483647e",
                "%.2147483647a"}) {
            try {
                String text = String.format(format, 0.00012345);
                System.out.println(format + " returned " + text.length() + " characters");
            } catch (Throwable t) {
                System.out.println(format + " threw " + t.getClass().getName() + ": " + t.getMessage());
            }
        }
        System.out.println(String.format("%.2147483647f %.2147483647e %.2147483645g %.2147483647a",
                Double.NaN, Double.NEGATIVE_INFINITY, null, Float.NaN));
    }

    static void locales() {
        Locale[] locales = {Locale.ROOT, Locale.US, Locale.ENGLISH};
        for (Locale locale : locales) {
            show("locale " + locale, () -> String.format(locale, "%,d %,.2f %e %g %(,d %s %S %tdummy".substring(0,
                    "%,d %,.2f %e %g %(,d %s %S".length()), -1234567, 1234567.891, 0.000123, 1e-5, -5, "i", "i"));
        }
    }
}

import java.io.*;
import java.util.*;

/** Every method of {@code HexFormat}, including the message of each rejected input. */
public class HexFormats {
    interface Action {
        Object run() throws Exception;
    }

    static void check(String label, Action a) {
        try {
            Object r = a.run();
            System.out.println(label + " -> " + (r instanceof byte[] b ? Arrays.toString(b) : String.valueOf(r)));
        } catch (NullPointerException x) {
            // The JVM's message names a local variable of its own code.
            String message = x.getMessage();
            System.out.println(label + " !! NullPointerException" + (message == null || message.contains(" ") ? "" : ": " + message));
        } catch (Exception x) {
            System.out.println(label + " !! " + x.getClass().getName() + ": " + x.getMessage());
        }
    }

    public static void main(String[] args) throws Exception {
        byte[] data = {0, 1, 15, 16, 127, -128, -1};
        HexFormat plain = HexFormat.of();
        HexFormat fancy = HexFormat.ofDelimiter(", ").withPrefix("#").withSuffix("h").withUpperCase();
        for (HexFormat f : new HexFormat[] {plain, fancy, HexFormat.ofDelimiter(":"), plain.withPrefix("0x"), plain.withSuffix(";"), plain.withDelimiter("\n\t\"\\")}) {
            check("toString", () -> f.toString());
            check("parts", () -> "[" + f.delimiter() + "][" + f.prefix() + "][" + f.suffix() + "]" + f.isUpperCase());
            check("format", () -> f.formatHex(data));
            check("round", () -> f.parseHex(f.formatHex(data)));
            check("format empty", () -> "[" + f.formatHex(new byte[0]) + "]");
            check("parse empty", () -> f.parseHex(""));
            check("format one", () -> f.formatHex(new byte[] {-85}));
            check("hash same", () -> f.hashCode() == f.withUpperCase().withLowerCase().hashCode());
            check("equals", () -> f.equals(f) + " " + f.equals(f.withUpperCase()) + " " + f.equals(f.withLowerCase()) + " " + f.equals(null) + " " + f.equals("x") + " " + f.equals(HexFormat.of()));
            check("digits", () -> f.toHexDigits((byte) -85) + " " + f.toHexDigits('ካ') + " " + f.toHexDigits((short) -2) + " " + f.toHexDigits(0xbeef) + " " + f.toHexDigits(-1L) + " " + f.toLowHexDigit(0xab) + f.toHighHexDigit(0xab) + f.toLowHexDigit(-1) + f.toHighHexDigit(0x1234));
        }
        check("range", () -> fancy.formatHex(data, 1, 3));
        check("range empty", () -> "[" + fancy.formatHex(data, 3, 3) + "]");
        check("range from>to", () -> plain.formatHex(data, 3, 2));
        check("range neg", () -> plain.formatHex(data, -1, 2));
        check("range past", () -> plain.formatHex(data, 0, 8));
        check("format null", () -> plain.formatHex((byte[]) null));
        check("append", () -> plain.formatHex(new StringBuilder("x="), data).toString());
        check("append range", () -> fancy.formatHex(new StringBuilder("y="), data, 5, 7).toString());
        check("append writer", () -> { var w = new StringWriter(); fancy.formatHex(w, data); return w; });
        check("append returns same", () -> { var sb = new StringBuilder(); return plain.formatHex(sb, data) == sb; });
        check("append null", () -> plain.formatHex((StringBuilder) null, data));
        check("append null bytes", () -> plain.formatHex(new StringBuilder(), null));
        check("append failing", () -> plain.formatHex(new Appendable() {
            public Appendable append(CharSequence c) throws IOException { throw new IOException("no"); }
            public Appendable append(CharSequence c, int s, int e) throws IOException { throw new IOException("no"); }
            public Appendable append(char c) throws IOException { throw new IOException("no"); }
        }, data));
        check("append byte digits", () -> plain.toHexDigits(new StringBuilder("z"), (byte) 90).toString());
        check("append byte digits upper", () -> fancy.toHexDigits(new StringBuilder("z"), (byte) -90).toString());
        for (int n : new int[] {0, 1, 2, 3, 7, 15, 16}) {
            check("toHexDigits long " + n, () -> "[" + plain.toHexDigits(0x0123456789abcdefL, n) + "][" + fancy.toHexDigits(-2L, n) + "]");
        }
        check("toHexDigits long 17", () -> plain.toHexDigits(1L, 17));
        check("toHexDigits long -1", () -> plain.toHexDigits(1L, -1));
        for (String s : new String[] {"00", "0aFf", "0", "000", "zz", "0g", "g0", "  ", "-1", "ａａ", "\u0000\u0000", "00 11"}) {
            check("parse " + s, () -> plain.parseHex(s));
            check("fromHexDigits " + s, () -> HexFormat.fromHexDigits(s));
            check("fromHexDigitsToLong " + s, () -> HexFormat.fromHexDigitsToLong(s));
        }
        for (String s : new String[] {"", "#00h", "#00h, #FFh", "#00h,#FFh", "#00h, #FF", "00h", "#00", "#0h", "#000h", "#00h, ", "#00h, #", ", #00h", "#00hh", "##00h", "#00h #FFh", "#00h, #00h, #00h", "#ffh", "#GGh", "#00H"}) {
            check("fancy parse [" + s + "]", () -> fancy.parseHex(s));
        }
        for (String s : new String[] {"00:11", "00:11:", ":00", "0011", "00::11", "0:1", "00:1"}) {
            check("colon parse [" + s + "]", () -> HexFormat.ofDelimiter(":").parseHex(s));
        }
        check("prefix case", () -> HexFormat.of().withPrefix("0x").parseHex("0X00"));
        check("prefix repeated", () -> HexFormat.of().withPrefix("0x").parseHex("0x000x11"));
        check("parse range", () -> plain.parseHex("xx0a0bxx", 2, 6));
        check("parse range odd", () -> plain.parseHex("xx0a0bxx", 2, 5));
        check("parse range bad", () -> plain.parseHex("0a", 1, 0));
        check("parse range past", () -> plain.parseHex("0a", 0, 3));
        check("parse range neg", () -> plain.parseHex("0a", -1, 2));
        check("parse chars", () -> plain.parseHex("xx0a0bxx".toCharArray(), 2, 6));
        check("parse chars fancy", () -> fancy.parseHex("z#0Ah, #0Bhz".toCharArray(), 1, 11));
        check("parse chars past", () -> plain.parseHex("0a".toCharArray(), 0, 3));
        check("parse null", () -> plain.parseHex((String) null));
        check("parse null chars", () -> plain.parseHex((char[]) null, 0, 0));
        check("parse builder", () -> plain.parseHex(new StringBuilder("beef")));
        for (String s : new String[] {"", "1", "ff", "FFFF", "12345678", "ffffffff", "123456789", "0123456789abcdef", "ffffffffffffffff", "0123456789abcdef0", "1234567g", "g"}) {
            check("fromHexDigits [" + s + "]", () -> HexFormat.fromHexDigits(s));
            check("fromHexDigitsToLong [" + s + "]", () -> HexFormat.fromHexDigitsToLong(s));
        }
        check("fromHexDigits range", () -> HexFormat.fromHexDigits("xxabxx", 2, 4));
        check("fromHexDigits range empty", () -> HexFormat.fromHexDigits("xx", 1, 1));
        check("fromHexDigits range bad", () -> HexFormat.fromHexDigits("ab", 2, 1));
        check("fromHexDigits range past", () -> HexFormat.fromHexDigits("ab", 0, 3));
        check("fromHexDigits range long", () -> HexFormat.fromHexDigits("0123456789", 0, 9));
        check("fromHexDigitsToLong range", () -> HexFormat.fromHexDigitsToLong("xxabxx", 2, 4));
        check("fromHexDigitsToLong range long", () -> HexFormat.fromHexDigitsToLong("0123456789abcdef0", 0, 17));
        check("fromHexDigits null", () -> HexFormat.fromHexDigits(null));
        check("fromHexDigits null range", () -> HexFormat.fromHexDigits(null, 0, 0));
        for (int c : new int[] {'0', '9', 'a', 'f', 'A', 'F', 'g', 'G', '/', ':', '@', '`', ' ', 0, -1, 0xff10, 0xff21, 0x10000, 0x130, 0x660}) {
            check("isHexDigit " + c, () -> HexFormat.isHexDigit(c));
            check("fromHexDigit " + c, () -> HexFormat.fromHexDigit(c));
        }
        check("ofDelimiter null", () -> HexFormat.ofDelimiter(null));
        check("withDelimiter null", () -> plain.withDelimiter(null));
        check("withPrefix null", () -> plain.withPrefix(null));
        check("withSuffix null", () -> plain.withSuffix(null));
        check("non-latin delimiter", () -> HexFormat.ofDelimiter("→").formatHex(data) + " " + Arrays.toString(HexFormat.ofDelimiter("→").parseHex("01→02")));
        check("shared", () -> HexFormat.of() == HexFormat.of());
        check("long error", () -> plain.parseHex("0".repeat(101)));
        check("long delimiter error", () -> fancy.parseHex("#00h; #00h this is a much longer string that does not match at all"));
        mismatches();
    }

    static void parse(HexFormat f, String s) {
        try {
            System.out.println(show(s) + " -> " + Arrays.toString(f.parseHex(s)));
        } catch (Exception x) {
            System.out.println(show(s) + " !! " + x.getClass().getSimpleName() + ": " + show(x.getMessage()));
        }
    }

    static String show(String s) {
        var b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c < 32 || c > 126) b.append(String.format("{%04x}", (int) c));
            else b.append(c);
        }
        return b.toString();
    }

    /** Which literal is reported, and where, when several are wrong. */
    static void mismatches() {
        HexFormat f = HexFormat.ofDelimiter(", ").withPrefix("<<").withSuffix(">>");
        System.out.println("-- " + f);
        parse(f, "<<00>>, <<11>>, <<22>>");
        parse(f, "XX00>>, <<11>>, <<22>>");
        parse(f, "<X00>>, <<11>>, <<22>>");
        parse(f, "<<0G>>, <<11>>, <<22>>");
        parse(f, "<<00X>, <<11>>, <<22>>");
        parse(f, "<<00>X, <<11>>, <<22>>");
        parse(f, "<<00>>X <<11>>, <<22>>");
        parse(f, "<<00>>, X<11>>, <<22>>");
        parse(f, "<<00>>, <<11>>, <<22>X");
        parse(f, "<<00>>, <<11>>, <<GG>>");
        parse(f, "<<GG>>, XX11>>, <<22>>");
        parse(f, "XX00>>, <<GG>>, <<22>>");
        parse(f, "<<00XX, <<GG>>, <<22>>");
        parse(f, "<<00>>, <<11>>, <<22>>x");
        parse(f, "<<00>>");
        parse(f, "<<00>X");
        parse(f, "X<00>>");
        parse(f, "<<00");
        parse(f, "<<");
        parse(f, "0");
        HexFormat s = HexFormat.of().withSuffix(";;");
        System.out.println("-- " + s);
        parse(s, "00;;11;;");
        parse(s, "00;X11;;");
        parse(s, "00;;11;X");
        parse(s, "00;;11");
        parse(s, "0g;X11;;");
        HexFormat p = HexFormat.of().withPrefix("0x");
        System.out.println("-- " + p);
        parse(p, "0x000x11");
        parse(p, "0x00Xx11");
        parse(p, "Xx000x11");
        parse(p, "0x000x1");
        HexFormat d = HexFormat.ofDelimiter("--");
        System.out.println("-- " + d);
        parse(d, "00--11--22");
        parse(d, "00-X11--22");
        parse(d, "00--11X-22");
        parse(d, "0g-X11--22");
        parse(d, "00--11--2g");
        HexFormat one = HexFormat.ofDelimiter(" ").withPrefix("\n");
        System.out.println("-- " + show(one.toString()));
        parse(one, "\n00 \n11");
        parse(one, "\t00 \n11");
        parse(one, "\n00\t\n11");
        parse(one, "\n00 \t11");
        for (String x : new String[] {"\n", "\r", "\r\n", "\t", "\"", "\\", "\f", "\b", "\u0000", "\u0001", "é", "a\nb"}) {
            System.out.println(show(HexFormat.ofDelimiter(x).withPrefix(x).withSuffix(x).toString()));
        }
        HexFormat u = HexFormat.of();
        parse(u, "0Ā");
        parse(u, "Ā00");
    }
}

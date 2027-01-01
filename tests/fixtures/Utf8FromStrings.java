import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.UnsupportedEncodingException;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Every way from a String to bytes, for every kind of text, through buffers of many sizes. Short
 * results are printed in hex, long ones as their length and a hash.
 */
public class Utf8FromStrings {
    static final Charset UTF8 = StandardCharsets.UTF_8;

    static String show(byte[] bytes, int length) {
        if (length > 24) {
            return length + "#" + Arrays.hashCode(Arrays.copyOf(bytes, length));
        }
        var hex = new StringBuilder();
        for (int i = 0; i < length; i++) {
            hex.append(Character.forDigit(bytes[i] >> 4 & 15, 16)).append(Character.forDigit(bytes[i] & 15, 16));
        }
        return hex.toString();
    }

    static String show(byte[] bytes) {
        return show(bytes, bytes.length);
    }

    static String show(ByteBuffer buffer) {
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return show(bytes);
    }

    // The same result for every way is printed once.
    static void every(String what, String s) throws Exception {
        String expected = show(s.getBytes(UTF8));
        var line = new StringBuilder(what).append(' ').append(s.length()).append(": ").append(expected);
        check(line, "default", expected, show(s.getBytes()));
        check(line, "name", expected, show(s.getBytes("UTF-8")));
        check(line, "Charset.encode", expected, show(UTF8.encode(s)));
        check(line, "Charset.encode buffer", expected, show(UTF8.encode(CharBuffer.wrap(s))));

        CharsetEncoder encoder = UTF8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        check(line, "CharsetEncoder", expected, show(encoder.encode(CharBuffer.wrap(s))));

        var written = new ByteArrayOutputStream();
        try (Writer writer = new OutputStreamWriter(written, UTF8)) {
            writer.write(s);
        }
        check(line, "OutputStreamWriter", expected, show(written.toByteArray()));

        written.reset();
        try (var writer = new PrintWriter(new OutputStreamWriter(written, UTF8))) {
            writer.print(s);
        }
        check(line, "PrintWriter", expected, show(written.toByteArray()));

        written.reset();
        var print = new PrintStream(written, false, UTF8);
        print.print(s);
        print.flush();
        check(line, "PrintStream", expected, show(written.toByteArray()));

        written.reset();
        print.println(s);
        print.flush();
        byte[] all = written.toByteArray();
        String end = show(new byte[] {all[all.length - 1]});
        check(line, "println", expected + " 0a", show(all, all.length - 1) + " " + end);
        System.out.println(line);
    }

    static void check(StringBuilder line, String way, String expected, String got) {
        if (!got.equals(expected)) {
            line.append(" | ").append(way).append(' ').append(got);
        }
    }

    // A String is written in three parts, cut at every pair of places, so pairs straddle writes.
    static void parts(String s) throws IOException {
        var line = new StringBuilder("parts:");
        for (int i = 0; i <= s.length(); i++) {
            for (int j = i; j <= s.length(); j++) {
                var written = new ByteArrayOutputStream();
                try (Writer writer = new OutputStreamWriter(written, UTF8)) {
                    writer.write(s, 0, i);
                    writer.write(s, i, j - i);
                    writer.write(s, j, s.length() - j);
                }
                var printed = new ByteArrayOutputStream();
                var print = new PrintStream(printed, false, UTF8);
                print.print(s.substring(0, i));
                print.print(s.substring(i, j));
                print.print(s.substring(j));
                print.close();
                line.append(' ').append(Arrays.hashCode(written.toByteArray()));
                line.append('/').append(Arrays.hashCode(printed.toByteArray()));
            }
        }
        System.out.println(line);
    }

    // Each step into an output with "room" bytes, behind an offset in its array, and what it says.
    static void steps(String s, int from, int to, int room) {
        CharsetEncoder encoder = UTF8.newEncoder();
        CharBuffer in = CharBuffer.wrap(s, from, to);
        var line = new StringBuilder("steps ").append(from).append('-').append(to).append(" room ").append(room);
        byte[] backing = new byte[room + 5];
        ByteBuffer out = ByteBuffer.wrap(backing, 3, room).slice();
        for (int step = 0; step < 40; step++) {
            out.clear();
            CoderResult result = encoder.encode(in, out, true);
            out.flip();
            line.append(" [").append(show(out)).append(' ').append(result).append(" at ").append(in.position());
            line.append(']');
            if (result.isUnderflow()) {
                break;
            }
            if (result.isError()) {
                in.position(in.position() + result.length());
            } else if (out.limit() == 0) {
                break;
            }
        }
        line.append(" around ").append(backing[0]).append(backing[1]).append(backing[2]);
        line.append(backing[room + 3]).append(backing[room + 4]);
        System.out.println(line);
    }

    static void actions(String s) {
        CodingErrorAction[] actions = {CodingErrorAction.REPORT, CodingErrorAction.IGNORE, CodingErrorAction.REPLACE};
        for (CodingErrorAction action : actions) {
            try {
                CharsetEncoder encoder = UTF8.newEncoder().onMalformedInput(action);
                System.out.println(action + " " + show(encoder.encode(CharBuffer.wrap(s))));
            } catch (CharacterCodingException e) {
                System.out.println(action + " " + e.getClass().getSimpleName());
            }
        }
    }

    // Buffers over part of a String, each starting somewhere else in it.
    static void views(String s) throws CharacterCodingException {
        CharBuffer whole = CharBuffer.wrap(s);
        whole.position(3).limit(s.length() - 2);
        CharBuffer slice = whole.slice();
        slice.position(2);
        CharBuffer inner = slice.slice();
        CharBuffer[] views = {whole.duplicate(), slice.duplicate(), inner.duplicate(), whole.asReadOnlyBuffer(),
            inner.subSequence(1, inner.remaining() - 1), CharBuffer.wrap(s, 1, s.length()).slice(2, 9)};
        var line = new StringBuilder("views:");
        CharsetEncoder encoder = UTF8.newEncoder().onMalformedInput(CodingErrorAction.REPLACE);
        for (CharBuffer view : views) {
            line.append(' ').append(show(encoder.encode(view))).append(" left ").append(view.remaining());
        }
        System.out.println(line);
    }

    static final StringBuilder reads = new StringBuilder();

    /** A CharSequence of the program, which notes each read. */
    static final class Noted implements CharSequence {
        private final String text;

        Noted(String text) {
            this.text = text;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(int index) {
            reads.append(index).append(',');
            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new Noted(text.substring(start, end));
        }

        @Override
        public String toString() {
            reads.append("toString,");
            return text;
        }
    }

    static void ownSequence(String s) throws CharacterCodingException {
        CharsetEncoder encoder = UTF8.newEncoder().onMalformedInput(CodingErrorAction.REPLACE);
        reads.setLength(0);
        System.out.println("own " + show(UTF8.encode(CharBuffer.wrap(new Noted(s)))) + " read " + reads);
        reads.setLength(0);
        System.out.println("own " + show(encoder.encode(CharBuffer.wrap(new Noted(s), 1, s.length())))
                + " read " + reads);
        for (int room : new int[] {1, 4, 64}) {
            reads.setLength(0);
            CharBuffer in = CharBuffer.wrap(new Noted(s));
            ByteBuffer out = ByteBuffer.allocate(room);
            encoder.reset();
            int steps = 0;
            while (!encoder.encode(in, out, true).isUnderflow() && steps++ < 40) {
                out.clear();
            }
            System.out.println("own room " + room + " at " + in.position() + " read " + reads);
        }
    }

    static void singleByte(String s) throws IOException {
        for (Charset charset : new Charset[] {StandardCharsets.ISO_8859_1, StandardCharsets.US_ASCII}) {
            var written = new ByteArrayOutputStream();
            try (Writer writer = new OutputStreamWriter(written, charset)) {
                writer.write(s);
                writer.write(s, 1, s.length() - 1);
            }
            var printed = new ByteArrayOutputStream();
            var print = new PrintStream(printed, false, charset);
            print.println(s);
            print.flush();
            System.out.println(charset + " " + s.length() + ": " + show(s.getBytes(charset)) + " "
                    + show(charset.encode(s)) + " " + show(written.toByteArray()) + " "
                    + show(printed.toByteArray()));
        }
    }

    static final class Flushed extends ByteArrayOutputStream {
        int flushes;

        @Override
        public void flush() {
            flushes++;
        }
    }

    // Its write does not flush, so only the search for a newline does.
    static final class Quiet extends PrintStream {
        private final Flushed target;

        Quiet(Flushed target) {
            super(target, true, UTF8);
            this.target = target;
        }

        @Override
        public void write(byte[] bytes, int offset, int length) {
            target.write(bytes, offset, length);
        }
    }

    // With autoflush a print flushes when its text has a newline, as a String or as chars.
    static void newlines(String... texts) {
        var out = new Flushed();
        var print = new Quiet(out);
        var line = new StringBuilder("autoflush:");
        for (String text : texts) {
            out.reset();
            out.flushes = 0;
            print.print(text);
            line.append(" [").append(out.flushes > 0).append(' ').append(show(out.toByteArray()));
            out.flushes = 0;
            print.print(text.toCharArray());
            line.append(' ').append(out.flushes > 0).append(']');
        }
        System.out.println(line);
    }

    static String repeat(String unit, int length) {
        var out = new StringBuilder();
        while (out.length() < length) {
            out.append(unit);
        }
        return out.substring(0, length);
    }

    // getBytes of a long text with a pair or a lone surrogate at every place, from its start to its
    // end, so that each meets every edge of the blocks the encoding works in.
    static void everyPlace(String unit, String insert) {
        int length = 2600;
        String text = unit.repeat(length);
        int hash = 0;
        long total = 0;
        for (int at = 0; at <= length; at++) {
            byte[] bytes = (text.substring(0, at) + insert + text.substring(at)).getBytes(UTF8);
            hash = 31 * hash + Arrays.hashCode(bytes);
            total += bytes.length;
        }
        System.out.println("every place: " + total + " " + hash);
    }

    public static void main(String[] args) throws Exception {
        String high = "\ud83d";
        String low = "\ude00";
        String pair = high + low;
        every("empty", "");
        every("ascii", "abc");
        every("nul and del", "\0\u007f");
        every("two bytes", "\u0080é\u07ff");
        every("three bytes", "\u0800€\ud7ff\ue000\uffff");
        every("four bytes", "\ud800\udc00\udbff\udfff");
        every("pairs", pair + pair + pair);
        every("lone high at start", high + "abc");
        every("lone low at start", low + "abc");
        every("lone high in middle", "ab" + high + "cd");
        every("lone low in middle", "ab" + low + "cd");
        every("lone high at end", "abc" + high);
        every("lone low at end", "abc" + low);
        every("high alone", high);
        every("low alone", low);
        every("two highs", high + high);
        every("reversed pair", low + high);
        every("high before pair", high + pair);

        // Around the 16 units the runtime takes at once, the writers' buffer of 512 bytes and its
        // largest of 8192, each at one and at three bytes a char.
        int[] lengths = {1, 7, 8, 15, 16, 17, 31, 32, 33, 47, 48, 49, 170, 171, 172, 511, 512, 513, 1023, 1024,
            2730, 2731, 2732, 4095, 4096, 8190, 8191, 8192, 8193, 16385};
        for (int n : lengths) {
            String ascii = repeat("abcdefghij", n);
            every("ascii", ascii);
            every("three byte run", repeat("€", n));
            every("mixed", repeat("a é € " + pair + " z", n));
            every("pairs", repeat(pair, n));
            every("pairs shifted", repeat("x" + pair, n));
            every("ends in high", ascii.substring(0, n - 1) + high);
            every("ends in pair", repeat("é", n) + pair);
            every("low at the middle", ascii.substring(0, n / 2) + low + ascii.substring(n / 2));
        }

        for (String insert : new String[] {pair, high, low}) {
            everyPlace("€", insert);
            everyPlace("é", insert);
        }

        parts("a" + pair + pair + "é" + high + "b" + low + pair);
        parts(repeat("abcdefgh€", 20) + pair);

        String text = "ab é € " + pair + " cd" + high + "e" + low + "fghijklmnopqrstuvw" + pair;
        for (int room = 0; room <= 9; room++) {
            steps(text, 0, text.length(), room);
        }
        for (int room : new int[] {15, 16, 17, 64}) {
            steps(text, 2, text.length() - 1, room);
            steps(text, 0, 8, room);
        }
        actions(text);
        actions("abc" + high);
        views(text);
        views(repeat("0123456789é€", 60));
        ownSequence("ab é " + pair + high + "z" + low + "cdefghijklmnopqrst" + pair);
        singleByte("abcdefghijklmnopqrstuvwxyz é ü € " + pair + high + " end");
        singleByte(repeat("plain text ", 9000) + "é");

        newlines("", "a", "\n", "ab\ncd", "abc\n", "\nabc", "a\rb", "é€\n", pair + "\n", "\u010a",
                repeat("x", 600) + "\n", repeat("y", 600));
        try {
            "x".getBytes("no-such");
        } catch (UnsupportedEncodingException e) {
            System.out.println(e.getMessage());
        }
    }
}

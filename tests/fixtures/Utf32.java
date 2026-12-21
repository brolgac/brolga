import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/**
 * The UTF-32, UTF-32BE and UTF-32LE charsets: who they are, what they encode and decode through
 * every route, byte order marks, errors under each action, and coders driven a piece at a time.
 */
public class Utf32 {
    static final String[] NAMES = {"UTF-32", "UTF-32BE", "UTF-32LE"};
    static final CodingErrorAction[] ACTIONS =
        {CodingErrorAction.REPORT, CodingErrorAction.IGNORE, CodingErrorAction.REPLACE};
    static final int STEP_LIMIT = 10_000;

    public static void main(String[] args) throws Exception {
        identity();
        parameters();
        oneCall();
        marks();
        decodeErrors();
        encodeErrors();
        decodePieces();
        encodePieces();
        smallOutput();
        streams();
        files();
        properties();
        longText();
    }

    static String hex(byte[] bytes) {
        return hex(bytes, 0, bytes.length);
    }

    static String hex(byte[] bytes, int from, int to) {
        StringBuilder out = new StringBuilder();
        for (int i = from; i < to; i++) {
            out.append(Character.forDigit(bytes[i] >> 4 & 15, 16)).append(Character.forDigit(bytes[i] & 15, 16));
            if ((i - from) % 4 == 3 && i + 1 < to) {
                out.append('.');
            }
        }
        return out.length() == 0 ? "-" : out.toString();
    }

    static String hex(ByteBuffer buffer) {
        byte[] bytes = new byte[buffer.remaining()];
        buffer.duplicate().get(bytes);
        return hex(bytes);
    }

    static String units(CharSequence text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (i > 0) {
                out.append(' ');
            }
            String digits = Integer.toHexString(text.charAt(i));
            out.append("0000".substring(digits.length())).append(digits);
        }
        return out.length() == 0 ? "-" : out.toString();
    }

    static byte[] bytes(String hexDigits) {
        String digits = hexDigits.replace(".", "").replace(" ", "");
        byte[] out = new byte[digits.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(digits.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    // Identity.

    static void identity() throws Exception {
        System.out.println("== identity");
        Charset[] constants = {StandardCharsets.UTF_32, StandardCharsets.UTF_32BE, StandardCharsets.UTF_32LE};
        for (int i = 0; i < NAMES.length; i++) {
            Charset charset = Charset.forName(NAMES[i]);
            System.out.println(charset.name() + " toString " + charset + " aliases " + new TreeSet<>(charset.aliases())
                + " displayName " + charset.displayName() + " / " + charset.displayName(Locale.FRANCE)
                + " registered " + charset.isRegistered() + " canEncode " + charset.canEncode()
                + " constant " + (constants[i] == charset) + " hash " + (charset.hashCode() == NAMES[i].hashCode()));
            try {
                charset.aliases().add("more");
                System.out.println("aliases took an element");
            } catch (UnsupportedOperationException e) {
                System.out.println("aliases are read-only");
            }
        }
        String[] spellings = {
            "UTF-32", "utf-32", "Utf-32", "UTF_32", "utf_32", "UTF32", "utf32", "uTf32",
            "UTF-32BE", "utf-32be", "UTF_32BE", "utf_32Be", "X-UTF-32BE", "x-utf-32be",
            "UTF-32LE", "utf-32le", "UTF_32LE", "Utf_32le", "X-UTF-32LE", "x-UTF-32le",
            "UTF32BE", "UTF32LE", "X-UTF-32", "UCS-4", "ISO-10646-UCS-4", "csUTF32", "UTF-32 ", "UTF-33",
        };
        for (String spelling : spellings) {
            String found;
            try {
                Charset charset = Charset.forName(spelling);
                found = charset.name() + " same " + (charset == Charset.forName(charset.name()));
            } catch (IllegalArgumentException e) {
                found = e.getClass().getName() + ": " + e.getMessage();
            }
            String supported;
            try {
                supported = String.valueOf(Charset.isSupported(spelling));
            } catch (IllegalArgumentException e) {
                supported = e.getClass().getName();
            }
            System.out.println("forName(" + spelling + ") " + found + ", isSupported " + supported
                + ", fallback " + Charset.forName(spelling.trim(), StandardCharsets.US_ASCII));
        }

        String[] known = {"UTF-32", "UTF-32BE", "UTF-32LE", "UTF-16", "UTF-16BE", "UTF-16LE", "UTF-8", "US-ASCII",
            "ISO-8859-1", "ISO-8859-15"};
        Charset own = new Charset("x-own", new String[] {"UTF-32-own"}) {
            public boolean contains(Charset cs) {
                return false;
            }

            public CharsetDecoder newDecoder() {
                return StandardCharsets.UTF_8.newDecoder();
            }

            public CharsetEncoder newEncoder() {
                return StandardCharsets.UTF_8.newEncoder();
            }
        };
        Charset namesake = new Charset("UTF-32", null) {
            public boolean contains(Charset cs) {
                return false;
            }

            public CharsetDecoder newDecoder() {
                return StandardCharsets.UTF_8.newDecoder();
            }

            public CharsetEncoder newEncoder() {
                return StandardCharsets.UTF_8.newEncoder();
            }
        };
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            StringBuilder contains = new StringBuilder();
            StringBuilder contained = new StringBuilder();
            StringBuilder order = new StringBuilder();
            StringBuilder equal = new StringBuilder();
            for (String other : known) {
                Charset that = Charset.forName(other);
                contains.append(charset.contains(that) ? '1' : '0');
                contained.append(that.contains(charset) ? '1' : '0');
                order.append(Integer.signum(charset.compareTo(that)) + 1);
                equal.append(charset.equals(that) ? '1' : '0');
            }
            System.out.println(name + " contains " + contains + " contained " + contained + " compareTo " + order
                + " equals " + equal + " own " + charset.contains(own) + " namesake " + charset.contains(namesake)
                + " equals namesake " + charset.equals(namesake) + "/" + namesake.equals(charset)
                + " equals null " + charset.equals(null) + " equals name " + charset.equals(name));
        }

        SortedMap<String, Charset> available = Charset.availableCharsets();
        StringBuilder listed = new StringBuilder();
        for (Map.Entry<String, Charset> entry : available.entrySet()) {
            if (Arrays.asList(known).contains(entry.getKey())) {
                listed.append(' ').append(entry.getKey());
                if (entry.getValue() != Charset.forName(entry.getKey())) {
                    listed.append("(another object)");
                }
            }
        }
        System.out.println("available, of the ten:" + listed);
        for (String name : NAMES) {
            System.out.println("available " + name + " " + (available.get(name) == Charset.forName(name))
                + " lower case " + (available.get(name.toLowerCase(Locale.ROOT)) == Charset.forName(name))
                + " alias " + available.containsKey(name.replace('-', '_')));
        }
        System.out.println("tail from UTF-16LE to UTF-8: " + new ArrayList<>(available.subMap("UTF-16LE", "UTF-8").keySet())
            .stream().filter(Arrays.asList(known)::contains).toList());
    }

    // Parameters.

    static void parameters() {
        System.out.println("== parameters");
        String[] replacements = {"0000fffd", "fdff0000", "0000003f", "3f000000", "3f", "0000", "0000d800", "00d80000",
            "0010ffff", "ffff1000", "00110000", "00001100", "0000feff", "fffe0000", "0000003f0000003f", "000000", ""};
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            CharsetEncoder encoder = charset.newEncoder();
            CharsetDecoder decoder = charset.newDecoder();
            System.out.println(name + " encoder average " + encoder.averageBytesPerChar() + " max "
                + encoder.maxBytesPerChar() + " replacement " + hex(encoder.replacement()) + " charset "
                + (encoder.charset() == charset) + " actions " + encoder.malformedInputAction() + " "
                + encoder.unmappableCharacterAction());
            System.out.println(name + " decoder average " + decoder.averageCharsPerByte() + " max "
                + decoder.maxCharsPerByte() + " replacement " + units(decoder.replacement()) + " charset "
                + (decoder.charset() == charset) + " actions " + decoder.malformedInputAction() + " "
                + decoder.unmappableCharacterAction() + " detecting " + decoder.isAutoDetecting());
            try {
                System.out.println("detected " + decoder.isCharsetDetected());
            } catch (UnsupportedOperationException e) {
                System.out.println(name + " isCharsetDetected is unsupported");
            }
            try {
                System.out.println("detected " + decoder.detectedCharset());
            } catch (UnsupportedOperationException e) {
                System.out.println(name + " detectedCharset is unsupported");
            }
            for (String replacement : replacements) {
                byte[] bytes = bytes(replacement);
                String set;
                CharsetEncoder fresh = charset.newEncoder();
                try {
                    fresh.replaceWith(bytes);
                    set = "set " + hex(fresh.replacement());
                } catch (IllegalArgumentException e) {
                    set = e.getMessage() + ", stays " + hex(fresh.replacement());
                }
                System.out.println(name + " replacement " + hex(bytes) + " legal " + encoder.isLegalReplacement(bytes)
                    + ", replaceWith: " + set);
            }
            for (String replacement : new String[] {"?", "�", "\ud83d", "", "??", "😀"}) {
                String set;
                CharsetDecoder fresh = charset.newDecoder();
                try {
                    fresh.replaceWith(replacement);
                    set = "set " + units(fresh.replacement());
                } catch (IllegalArgumentException e) {
                    set = e.getMessage() + ", stays " + units(fresh.replacement());
                }
                System.out.println(name + " decoder replaceWith " + units(replacement) + ": " + set);
            }
            StringBuilder can = new StringBuilder();
            for (char c : new char[] {0, 'A', 0xff, 0x20ac, 0xd7ff, 0xd800, 0xdbff, 0xdc00, 0xdfff, 0xe000, 0xfeff,
                0xfffd, 0xfffe, 0xffff}) {
                can.append(encoder.canEncode(c) ? '1' : '0');
            }
            for (String text : new String[] {"", "A", "😀", "\ud83d", "\ude00", "\ude00\ud83d",
                "A😀B", "A\ud83dB", "􏿿", "\ud83d😀"}) {
                can.append(' ').append(encoder.canEncode(text) ? '1' : '0');
            }
            System.out.println(name + " canEncode " + can + " buffer "
                + encoder.canEncode(CharBuffer.wrap("x😀".toCharArray(), 1, 2)));
            // canEncode leaves the encoder ready for a new operation.
            ByteBuffer out = ByteBuffer.allocate(8);
            System.out.println(name + " after canEncode " + encoder.encode(CharBuffer.wrap("A"), out, true) + " "
                + hex(out.flip()));
        }
    }

    // One call: String, Charset and the coders' whole-buffer methods.

    static void oneCall() throws Exception {
        System.out.println("== one call");
        String[] texts = {"", "A", "\u0000", "é€", "﻿", "￾", "￿", "😀", "a😀b",
            "𐀀", "􏿿", "\ud800", "\udc00", "\ud800A", "A\ud800", "A\udc00B", "\udc00\ud800",
            "\ud800𐀀", "😀\ude00", "﻿A﻿"};
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            String alias = name.replace('-', '_').toLowerCase(Locale.ROOT);
            for (String text : texts) {
                byte[] direct = text.getBytes(charset);
                byte[] named = text.getBytes(alias);
                ByteBuffer viaString = charset.encode(text);
                ByteBuffer viaBuffer = charset.encode(CharBuffer.wrap(("x" + text + "y").toCharArray(), 1, text.length()));
                String strict;
                try {
                    strict = hex(charset.newEncoder().encode(CharBuffer.wrap(text)));
                } catch (CharacterCodingException e) {
                    strict = e.getClass().getSimpleName() + " " + e.getMessage();
                }
                System.out.println(name + " encode " + units(text) + " -> " + hex(direct) + " same "
                    + (Arrays.equals(direct, named) && hex(direct).equals(hex(viaString))
                        && hex(direct).equals(hex(viaBuffer))) + " strict " + strict);
            }
        }
        String[] inputs = {"", "00000041", "41000000", "0000feff", "fffe0000", "0000fffe", "feff0000",
            "0000feff.00000041", "fffe0000.41000000", "0000feff.41000000", "fffe0000.00000041",
            "00000041.0000feff.00000042", "41000000.fffe0000.42000000", "0000feff.0000feff.00000041",
            "fffe0000.fffe0000.41000000", "0000feff.fffe0000.00000041", "fffe0000.0000feff.41000000",
            "0001f600", "00f60100", "0000d83d.0000de00", "3dd80000.00de0000", "0000d800", "0000dfff", "00d80000",
            "0010ffff", "ffff1000", "00110000", "00001100", "7fffffff", "ffffffff", "80000000", "00000080",
            "00", "0000", "000000", "ff", "fffe", "fffe00", "0000fe", "00000041.00", "00000041.0000", "00000041.000000",
            "41000000.00", "0000feff.00", "fffe0000.4100", "00110000.00000041", "00000041.00110000.00000042",
            "00000000", "0000ffff", "0000e000"};
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            String alias = name.replace('-', '_').toLowerCase(Locale.ROOT);
            for (String input : inputs) {
                byte[] encoded = bytes(input);
                String direct = new String(encoded, charset);
                byte[] padded = new byte[encoded.length + 3];
                Arrays.fill(padded, (byte) 0x7f);
                System.arraycopy(encoded, 0, padded, 2, encoded.length);
                String ranged = new String(padded, 2, encoded.length, alias);
                String viaCharset = charset.decode(ByteBuffer.wrap(padded, 2, encoded.length)).toString();
                String strict;
                try {
                    strict = units(charset.newDecoder().decode(ByteBuffer.wrap(encoded)));
                } catch (CharacterCodingException e) {
                    strict = e.getClass().getSimpleName() + " " + e.getMessage();
                }
                System.out.println(name + " decode " + hex(encoded) + " -> " + units(direct) + " same "
                    + (direct.equals(ranged) && direct.equals(viaCharset)) + " strict " + strict);
            }
        }
        for (String wrong : new String[] {"UTF32BE", "UTF-32-BE", "bad name"}) {
            try {
                "A".getBytes(wrong);
                System.out.println("getBytes(" + wrong + ") returned");
            } catch (UnsupportedEncodingException e) {
                System.out.println("getBytes(" + wrong + "): " + e);
            }
            try {
                new String(new byte[4], wrong);
                System.out.println("new String(" + wrong + ") returned");
            } catch (UnsupportedEncodingException e) {
                System.out.println("new String(" + wrong + "): " + e);
            }
        }
    }

    // Byte order marks across calls and resets.

    static void marks() {
        System.out.println("== marks");
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            boolean little = name.endsWith("LE");
            String mark = little ? "fffe0000" : "0000feff";
            String a = little ? "41000000" : "00000041";
            String b = little ? "42000000" : "00000042";

            // An encoder writes no mark: not first, not after reset, not after flush.
            CharsetEncoder encoder = charset.newEncoder();
            ByteBuffer out = ByteBuffer.allocate(64);
            StringBuilder trace = new StringBuilder();
            trace.append(encoder.encode(CharBuffer.wrap("A"), out, false)).append(' ');
            trace.append(encoder.encode(CharBuffer.wrap("B"), out, true)).append(' ');
            trace.append(encoder.flush(out)).append(' ').append(encoder.flush(out)).append(' ');
            encoder.reset();
            trace.append(encoder.encode(CharBuffer.wrap("﻿C"), out, true)).append(' ').append(encoder.flush(out));
            encoder.reset();
            trace.append(' ').append(encoder.encode(CharBuffer.wrap(""), out, true)).append(' ').append(encoder.flush(out));
            System.out.println(name + " encoder " + trace + " wrote " + hex(out.flip()));

            // A decoder reads a mark only at the start of input, and again after reset.
            CharsetDecoder decoder = charset.newDecoder();
            CharBuffer chars = CharBuffer.allocate(64);
            trace = new StringBuilder();
            trace.append(decoder.decode(ByteBuffer.wrap(bytes(mark + a)), chars, false)).append(' ');
            trace.append(decoder.decode(ByteBuffer.wrap(bytes(mark + b)), chars, true)).append(' ');
            trace.append(decoder.flush(chars)).append(' ');
            decoder.reset();
            trace.append(decoder.decode(ByteBuffer.wrap(bytes(mark + a)), chars, true)).append(' ');
            trace.append(decoder.decode(ByteBuffer.wrap(bytes(mark + b)), chars, true)).append(' ');
            trace.append(decoder.flush(chars));
            System.out.println(name + " decoder " + trace + " read " + units(chars.flip()));

            // The other order's mark, then text in that order; then, after reset, text with no mark.
            String otherMark = little ? "0000feff" : "fffe0000";
            String otherA = little ? "00000041" : "41000000";
            decoder = charset.newDecoder().onMalformedInput(CodingErrorAction.REPLACE);
            chars = CharBuffer.allocate(64);
            trace = new StringBuilder();
            trace.append(decoder.decode(ByteBuffer.wrap(bytes(otherMark + otherA)), chars, true)).append(' ');
            trace.append(decoder.flush(chars)).append(' ');
            chars.put('|');
            decoder.reset();
            trace.append(decoder.decode(ByteBuffer.wrap(bytes(a + otherA)), chars, true)).append(' ');
            trace.append(decoder.flush(chars));
            chars.put('|');
            // The order found in one call holds for the calls after it.
            decoder.reset();
            trace.append(' ').append(decoder.decode(ByteBuffer.wrap(bytes(otherMark)), chars, false));
            trace.append(' ').append(decoder.decode(ByteBuffer.wrap(bytes(otherA + a)), chars, true));
            trace.append(' ').append(decoder.flush(chars));
            System.out.println(name + " other order " + trace + " read " + units(chars.flip()));

            // A mark that arrives in pieces, and one that the input ends inside.
            for (int cut = 0; cut <= 4; cut++) {
                byte[] input = bytes(mark + a);
                decoder = charset.newDecoder();
                chars = CharBuffer.allocate(8);
                ByteBuffer in = ByteBuffer.wrap(input);
                in.limit(cut);
                trace = new StringBuilder();
                trace.append(decoder.decode(in, chars, false)).append('@').append(in.position()).append(' ');
                in.limit(input.length);
                trace.append(decoder.decode(in, chars, true)).append('@').append(in.position());
                System.out.println(name + " mark cut at " + cut + ": " + trace + " read " + units(chars.flip()));
            }
            for (int length = 1; length <= 3; length++) {
                for (CodingErrorAction action : ACTIONS) {
                    decoder = charset.newDecoder().onMalformedInput(action);
                    chars = CharBuffer.allocate(8);
                    ByteBuffer in = ByteBuffer.wrap(bytes(mark), 0, length);
                    trace = new StringBuilder();
                    trace.append(decoder.decode(in, chars, false)).append('@').append(in.position()).append(' ');
                    trace.append(decoder.decode(in, chars, true)).append('@').append(in.position());
                    System.out.println(name + " " + length + " bytes of a mark, " + action + ": " + trace + " read "
                        + units(chars.flip()));
                }
            }
            // A mark with no room in the output, and a mark alone.
            decoder = charset.newDecoder();
            ByteBuffer in = ByteBuffer.wrap(bytes(mark + a));
            chars = CharBuffer.allocate(0);
            trace = new StringBuilder();
            trace.append(decoder.decode(in, chars, true)).append('@').append(in.position()).append(' ');
            chars = CharBuffer.allocate(1);
            trace.append(decoder.decode(in, chars, true)).append('@').append(in.position());
            System.out.println(name + " mark and no room: " + trace + " read " + units(chars.flip()));
            decoder = charset.newDecoder();
            in = ByteBuffer.wrap(bytes(mark));
            chars = CharBuffer.allocate(0);
            System.out.println(name + " mark alone: " + decoder.decode(in, chars, true) + "@" + in.position() + " "
                + decoder.flush(chars));
            // A malformed first unit under REPLACE, then a mark.
            decoder = charset.newDecoder().onMalformedInput(CodingErrorAction.REPLACE);
            in = ByteBuffer.wrap(bytes("7fffffff" + mark + a));
            chars = CharBuffer.allocate(8);
            System.out.println(name + " mark after a malformed unit: " + decoder.decode(in, chars, true) + " read "
                + units(chars.flip()));
        }
    }

    // Errors.

    /**
     * Decodes {@code input}, handing over {@code limits[i]} bytes in call {@code i} and ending the
     * input with the last one, into a buffer of {@code room} chars that is emptied when it
     * overflows. A reported error is skipped by its length. Prints every result with the input
     * and output positions after it.
     */
    static String decodeTrace(CharsetDecoder decoder, byte[] input, int[] limits, int room) {
        StringBuilder trace = new StringBuilder();
        StringBuilder text = new StringBuilder();
        ByteBuffer in = ByteBuffer.wrap(input);
        CharBuffer out = CharBuffer.allocate(room);
        int call = 0;
        boolean flushing = false;
        for (int step = 0; ; step++) {
            if (step == STEP_LIMIT) {
                throw new IllegalStateException("decoding does not end: " + trace);
            }
            CoderResult result;
            if (flushing) {
                result = decoder.flush(out);
                trace.append(" flush ").append(result);
            } else {
                in.limit(limits[call]);
                result = decoder.decode(in, out, call == limits.length - 1);
                trace.append(' ').append(result).append('@').append(in.position()).append('/').append(out.position());
            }
            if (result.isOverflow()) {
                if (out.position() == 0) {
                    trace.append(" (no room)");
                    break;
                }
                text.append(out.flip());
                out.clear();
            } else if (result.isError()) {
                in.position(in.position() + result.length());
            } else if (flushing) {
                break;
            } else if (++call == limits.length) {
                flushing = true;
            }
        }
        text.append(out.flip());
        return trace + " read " + units(text);
    }

    /** As {@link #decodeTrace}, for an encoder: {@code limits} count chars and {@code room} bytes. */
    static String encodeTrace(CharsetEncoder encoder, String input, int[] limits, int room) {
        StringBuilder trace = new StringBuilder();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CharBuffer in = CharBuffer.wrap(input);
        ByteBuffer out = ByteBuffer.allocate(room);
        int call = 0;
        boolean flushing = false;
        for (int step = 0; ; step++) {
            if (step == STEP_LIMIT) {
                throw new IllegalStateException("encoding does not end: " + trace);
            }
            CoderResult result;
            if (flushing) {
                result = encoder.flush(out);
                trace.append(" flush ").append(result);
            } else {
                in.limit(limits[call]);
                result = encoder.encode(in, out, call == limits.length - 1);
                trace.append(' ').append(result).append('@').append(in.position()).append('/').append(out.position());
            }
            if (result.isOverflow()) {
                if (out.position() == 0) {
                    trace.append(" (no room)");
                    break;
                }
                bytes.write(out.array(), 0, out.position());
                out.clear();
            } else if (result.isError()) {
                in.position(in.position() + result.length());
            } else if (flushing) {
                break;
            } else if (++call == limits.length) {
                flushing = true;
            }
        }
        bytes.write(out.array(), 0, out.position());
        return trace + " wrote " + hex(bytes.toByteArray());
    }

    static void decodeErrors() {
        System.out.println("== decode errors");
        String[] inputs = {"0000d800", "0000dc00", "0000dfff.00000041", "00d80000", "00110000", "00001100",
            "7fffffff", "ffffffff", "80000000", "00000041.00110000.00000042", "42000000.00001100.41000000",
            "00", "0000", "000000", "00000041.00", "00000041.0000", "00000041.000000", "41000000.00", "41000000.0000",
            "41000000.000000", "0001f600.00", "00f60100.0000", "00110000.00", "00110000.00110000", "0000feff.000000",
            "fffe0000.000000"};
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            for (String input : inputs) {
                byte[] encoded = bytes(input);
                for (CodingErrorAction action : ACTIONS) {
                    CharsetDecoder decoder = charset.newDecoder().onMalformedInput(action).onUnmappableCharacter(action);
                    System.out.println(name + " " + hex(encoded) + " " + action + ":"
                        + decodeTrace(decoder, encoded, new int[] {encoded.length}, 16));
                    // The whole input first with more to come, then the end.
                    decoder.reset();
                    System.out.println(name + " " + hex(encoded) + " " + action + " in two calls:"
                        + decodeTrace(decoder, encoded, new int[] {encoded.length, encoded.length}, 16));
                    decoder.reset();
                    String whole;
                    try {
                        whole = units(decoder.decode(ByteBuffer.wrap(encoded)));
                    } catch (CharacterCodingException e) {
                        whole = e.getClass().getName() + ": " + e.getMessage()
                            + (e instanceof MalformedInputException m ? " length " + m.getInputLength() : "");
                    }
                    System.out.println(name + " " + hex(encoded) + " " + action + " decode(ByteBuffer): " + whole);
                }
                CharsetDecoder question = charset.newDecoder().onMalformedInput(CodingErrorAction.REPLACE).replaceWith("?");
                System.out.println(name + " " + hex(encoded) + " replaced with ?:"
                    + decodeTrace(question, encoded, new int[] {encoded.length}, 1));
            }
        }
    }

    static void encodeErrors() {
        System.out.println("== encode errors");
        String[] texts = {"\ud800", "\udc00", "\ud800A", "A\ud800", "A\udc00B", "\udc00\ud800", "\ud800𐀀",
            "😀\ude00", "\ud800\ud800", "\udfff", "\udbff", "A😀\ud83d"};
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            boolean little = name.endsWith("LE");
            for (String text : texts) {
                for (CodingErrorAction action : ACTIONS) {
                    CharsetEncoder encoder = charset.newEncoder().onMalformedInput(action).onUnmappableCharacter(action);
                    System.out.println(name + " " + units(text) + " " + action + ":"
                        + encodeTrace(encoder, text, new int[] {text.length()}, 64));
                    encoder.reset();
                    System.out.println(name + " " + units(text) + " " + action + " in two calls:"
                        + encodeTrace(encoder, text, new int[] {text.length(), text.length()}, 64));
                    encoder.reset();
                    String whole;
                    try {
                        whole = hex(encoder.encode(CharBuffer.wrap(text)));
                    } catch (CharacterCodingException e) {
                        whole = e.getClass().getName() + ": " + e.getMessage()
                            + (e instanceof MalformedInputException m ? " length " + m.getInputLength() : "");
                    }
                    System.out.println(name + " " + units(text) + " " + action + " encode(CharBuffer): " + whole);
                }
                CharsetEncoder question = charset.newEncoder().onMalformedInput(CodingErrorAction.REPLACE)
                    .replaceWith(bytes(little ? "3f000000" : "0000003f"));
                System.out.println(name + " " + units(text) + " replaced with ?:"
                    + encodeTrace(question, text, new int[] {text.length()}, 4));
            }
        }
    }

    // Input in pieces.

    static void decodePieces() {
        System.out.println("== decode in pieces");
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            boolean little = name.endsWith("LE");
            // A mark, A, U+1F600, e-acute.
            byte[] input = bytes(little ? "fffe0000.41000000.00f60100.e9000000" : "0000feff.00000041.0001f600.000000e9");
            for (int cut = 0; cut <= input.length; cut++) {
                System.out.println(name + " cut at " + cut + ":"
                    + decodeTrace(charset.newDecoder(), input, new int[] {cut, input.length}, 16));
            }
            int[] oneByOne = new int[input.length];
            int[] threes = new int[(input.length + 2) / 3];
            for (int i = 0; i < oneByOne.length; i++) {
                oneByOne[i] = i + 1;
            }
            for (int i = 0; i < threes.length; i++) {
                threes[i] = Math.min(input.length, 3 * (i + 1));
            }
            System.out.println(name + " a byte at a time:" + decodeTrace(charset.newDecoder(), input, oneByOne, 16));
            System.out.println(name + " three bytes at a time:" + decodeTrace(charset.newDecoder(), input, threes, 16));
            // The input ends inside a unit, after each number of bytes, with more promised first.
            for (int length = input.length - 3; length < input.length; length++) {
                for (CodingErrorAction action : ACTIONS) {
                    System.out.println(name + " ends after " + length + " bytes, " + action + ":"
                        + decodeTrace(charset.newDecoder().onMalformedInput(action), Arrays.copyOf(input, length),
                            new int[] {length, length}, 16));
                }
            }
            // One decoder, used again after reset, and again without one.
            CharsetDecoder decoder = charset.newDecoder();
            System.out.println(name + " first use:" + decodeTrace(decoder, input, new int[] {input.length}, 16));
            decoder.reset();
            System.out.println(name + " after reset:" + decodeTrace(decoder, input, new int[] {5, input.length}, 16));
            try {
                decoder.decode(ByteBuffer.wrap(input), CharBuffer.allocate(16), true);
                System.out.println(name + " decoded after flush");
            } catch (IllegalStateException e) {
                System.out.println(name + " after flush without reset: " + e.getMessage());
            }
        }
    }

    static void encodePieces() {
        System.out.println("== encode in pieces");
        String text = "A😀é􏿿﻿";
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            for (int cut = 0; cut <= text.length(); cut++) {
                System.out.println(name + " cut at " + cut + ":"
                    + encodeTrace(charset.newEncoder(), text, new int[] {cut, text.length()}, 64));
            }
            int[] oneByOne = new int[text.length()];
            for (int i = 0; i < oneByOne.length; i++) {
                oneByOne[i] = i + 1;
            }
            System.out.println(name + " a char at a time:" + encodeTrace(charset.newEncoder(), text, oneByOne, 64));
            // A high surrogate at the end of the input, with more promised first.
            for (CodingErrorAction action : ACTIONS) {
                System.out.println(name + " ends on a high surrogate, " + action + ":"
                    + encodeTrace(charset.newEncoder().onMalformedInput(action), "A\ud83d", new int[] {2, 2}, 64));
                System.out.println(name + " ends on a high surrogate that the next piece does not finish, " + action + ":"
                    + encodeTrace(charset.newEncoder().onMalformedInput(action), "A\ud83dB", new int[] {2, 3}, 64));
            }
            CharsetEncoder encoder = charset.newEncoder();
            System.out.println(name + " first use:" + encodeTrace(encoder, text, new int[] {text.length()}, 64));
            encoder.reset();
            System.out.println(name + " after reset:" + encodeTrace(encoder, text, new int[] {2, text.length()}, 64));
            try {
                encoder.encode(CharBuffer.wrap(text), ByteBuffer.allocate(64), true);
                System.out.println(name + " encoded after flush");
            } catch (IllegalStateException e) {
                System.out.println(name + " after flush without reset: " + e.getMessage());
            }
        }
    }

    // Output with little room, and output that is exactly full.

    static void smallOutput() {
        System.out.println("== small output");
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            boolean little = name.endsWith("LE");
            String[] inputs = little
                ? new String[] {"41000000", "00f60100", "fffe0000.41000000.00f60100.42000000", "00001100.41000000",
                    "41000000.00f60100.00", "00f60100.00001100"}
                : new String[] {"00000041", "0001f600", "0000feff.00000041.0001f600.00000042", "00110000.00000041",
                    "00000041.0001f600.00", "0001f600.00110000"};
            for (String input : inputs) {
                byte[] encoded = bytes(input);
                for (int room = 0; room <= 4; room++) {
                    for (CodingErrorAction action : new CodingErrorAction[] {CodingErrorAction.REPORT, CodingErrorAction.REPLACE}) {
                        System.out.println(name + " decode " + hex(encoded) + " into " + room + " chars, " + action + ":"
                            + decodeTrace(charset.newDecoder().onMalformedInput(action), encoded,
                                new int[] {encoded.length}, room));
                    }
                }
            }
            for (String text : new String[] {"A", "😀", "AB", "A😀B", "\ud800A", "A\ud800", "\udc00"}) {
                for (int room = 0; room <= 9; room++) {
                    for (CodingErrorAction action : new CodingErrorAction[] {CodingErrorAction.REPORT, CodingErrorAction.REPLACE}) {
                        System.out.println(name + " encode " + units(text) + " into " + room + " bytes, " + action + ":"
                            + encodeTrace(charset.newEncoder().onMalformedInput(action), text,
                                new int[] {text.length()}, room));
                    }
                }
            }
            // A buffer the output fills exactly, without the end of input and with it.
            CharsetEncoder encoder = charset.newEncoder();
            ByteBuffer out = ByteBuffer.allocate(12);
            CharBuffer in = CharBuffer.wrap("A😀B");
            System.out.println(name + " exactly full: " + encoder.encode(in, out, false) + " " + in.remaining() + "/"
                + out.remaining() + " " + encoder.encode(in, out, true) + " " + encoder.flush(out));
            CharsetDecoder decoder = charset.newDecoder();
            ByteBuffer encoded = ByteBuffer.wrap(out.array());
            CharBuffer chars = CharBuffer.allocate(4);
            System.out.println(name + " exactly full: " + decoder.decode(encoded, chars, false) + " "
                + encoded.remaining() + "/" + chars.remaining() + " " + decoder.decode(encoded, chars, true) + " "
                + decoder.flush(chars) + " " + units(chars.flip()));
            // Buffers that are slices and read-only views, at an offset.
            ByteBuffer slice = ByteBuffer.wrap(bytes("7f7f" + hex(out.array()).replace(".", "") + "7f")).position(2).slice()
                .asReadOnlyBuffer();
            slice.limit(12);
            System.out.println(name + " from a read-only slice: " + units(charset.decode(slice)) + " left "
                + slice.remaining());
            // The buffer's own byte order plays no part.
            ByteBuffer swapped = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
            CoderResult intoSwapped = charset.newEncoder().encode(CharBuffer.wrap("A\ud83d\ude00B"), swapped, true);
            swapped.flip();
            System.out.println(name + " into a little-endian buffer: " + intoSwapped + " " + hex(swapped) + ", and back "
                + units(charset.decode(swapped)) + ", from a big-endian one "
                + units(charset.decode(ByteBuffer.wrap(out.array()).order(ByteOrder.BIG_ENDIAN))));
            ByteBuffer target = ByteBuffer.wrap(new byte[20], 2, 16).slice().position(3);
            CoderResult result = charset.newEncoder().encode(CharBuffer.wrap("x\ud83d\ude00y", 1, 3), target, true);
            byte[] written = new byte[target.flip().position(3).remaining()];
            target.get(written);
            System.out.println(name + " into a slice at an offset: " + result + " " + hex(written));
        }
    }

    // Readers, writers, print streams and scanners.

    /** Hands out at most {@code chunk} bytes for each read. */
    static InputStream trickle(byte[] bytes, int chunk) {
        return new ByteArrayInputStream(bytes) {
            @Override
            public synchronized int read(byte[] target, int offset, int length) {
                return super.read(target, offset, Math.min(length, chunk));
            }
        };
    }

    static String readAll(Reader reader, int bufferSize) throws IOException {
        StringBuilder text = new StringBuilder();
        char[] buffer = new char[bufferSize];
        for (int step = 0; ; step++) {
            if (step == STEP_LIMIT) {
                throw new IllegalStateException("the reader does not end");
            }
            int n = bufferSize == 0 ? reader.read() : reader.read(buffer, 0, bufferSize);
            if (n < 0) {
                return text.toString();
            }
            if (bufferSize == 0) {
                text.append((char) n);
            } else {
                text.append(buffer, 0, n);
            }
        }
    }

    static void streams() throws Exception {
        System.out.println("== streams");
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            boolean little = name.endsWith("LE");
            String alias = name.replace('-', '_');
            String text = "A😀é\n﻿B􏿿";
            byte[] encoded = text.getBytes(charset);
            byte[] marked = bytes((little ? "fffe0000" : "0000feff") + hex(encoded).replace(".", ""));
            byte[] broken = bytes(hex(encoded).replace(".", "") + (little ? "00001100.41000000.0000" : "00110000.00000041.0000"));

            for (int chunk : new int[] {1, 3, 5, 1000}) {
                StringBuilder line = new StringBuilder(name + " reader, " + chunk + " bytes a read:");
                for (int bufferSize : new int[] {0, 1, 2, 7}) {
                    line.append(' ').append(text.equals(readAll(new InputStreamReader(trickle(encoded, chunk), charset), bufferSize)));
                    line.append(text.equals(readAll(new InputStreamReader(trickle(marked, chunk), alias), bufferSize)) ? '+' : '-');
                    line.append(units(readAll(new InputStreamReader(trickle(broken, chunk), charset.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPLACE)), bufferSize)).substring(units(text).length()));
                }
                System.out.println(line);
            }
            InputStreamReader reader = new InputStreamReader(new ByteArrayInputStream(encoded), alias);
            System.out.println(name + " reader encoding " + reader.getEncoding() + " ready " + reader.ready());
            BufferedReader lines = new BufferedReader(new InputStreamReader(trickle(marked, 2), charset));
            System.out.println(name + " lines " + units(lines.readLine()) + " | " + units(lines.readLine()) + " | "
                + lines.readLine());
            try {
                readAll(new InputStreamReader(new ByteArrayInputStream(broken), charset.newDecoder()), 4);
                System.out.println(name + " a strict reader read malformed input");
            } catch (MalformedInputException e) {
                System.out.println(name + " strict reader: " + e.getMessage());
            }
            try {
                new InputStreamReader(new ByteArrayInputStream(encoded), name + "X");
                System.out.println("a reader for " + name + "X");
            } catch (UnsupportedEncodingException e) {
                System.out.println("reader: " + e);
            }

            ByteArrayOutputStream sink = new ByteArrayOutputStream();
            OutputStreamWriter writer = new OutputStreamWriter(sink, alias);
            StringBuilder trace = new StringBuilder(name + " writer encoding " + writer.getEncoding() + ":");
            for (int i = 0; i < text.length(); i++) {
                writer.write(text.charAt(i));
                writer.flush();
                trace.append(' ').append(sink.size());
            }
            writer.write("\ud83d");
            writer.flush();
            trace.append(" high ").append(sink.size());
            writer.write("😀".toCharArray(), 1, 1);
            writer.flush();
            trace.append(" low ").append(sink.size());
            writer.write('\ude00');
            writer.write("A\ud83d");
            writer.flush();
            trace.append(" lone ").append(sink.size());
            writer.write("B");
            writer.write('\udbff');
            writer.close();
            System.out.println(trace + " closed " + sink.size() + " " + hex(sink.toByteArray(), encoded.length, sink.size())
                + " head " + Arrays.equals(encoded, Arrays.copyOf(sink.toByteArray(), encoded.length))
                + " encoding " + writer.getEncoding());
            try {
                new OutputStreamWriter(sink, name + "X");
                System.out.println("a writer for " + name + "X");
            } catch (UnsupportedEncodingException e) {
                System.out.println("writer: " + e);
            }
            sink = new ByteArrayOutputStream();
            try (Writer strict = new OutputStreamWriter(sink, charset.newEncoder())) {
                strict.write("A\ude00B");
                strict.flush();
                System.out.println(name + " a strict writer wrote a lone surrogate");
            } catch (MalformedInputException e) {
                System.out.println(name + " strict writer: " + e.getMessage() + " after " + hex(sink.toByteArray()));
            } catch (IOException e) {
                System.out.println(name + " strict writer: " + e);
            }

            sink = new ByteArrayOutputStream();
            PrintStream print = new PrintStream(sink, true, alias);
            print.print("A😀");
            print.print('\ud83d');
            print.print('\ude00');
            print.print('\udc00');
            print.println(42);
            print.printf("%s|%c", "é", 0x1f600);
            print.write('!');
            print.close();
            System.out.println(name + " print stream " + print.charset() + " " + hex(sink.toByteArray()) + " error "
                + print.checkError());
            sink = new ByteArrayOutputStream();
            try (PrintStream byCharset = new PrintStream(sink, false, charset)) {
                byCharset.append("x").append("😀y", 0, 2);
            }
            System.out.println(name + " print stream by charset " + hex(sink.toByteArray()) + " as text "
                + units(sink.toString(charset)) + " by name " + units(sink.toString(alias)));
            try {
                new PrintStream(sink, true, name + "X");
                System.out.println("a print stream for " + name + "X");
            } catch (UnsupportedEncodingException e) {
                System.out.println("print stream: " + e);
            }
            try {
                sink.toString(name + "X");
                System.out.println("text for " + name + "X");
            } catch (UnsupportedEncodingException e) {
                System.out.println("toString: " + e);
            }
            sink = new ByteArrayOutputStream();
            try (PrintWriter printWriter = new PrintWriter(new OutputStreamWriter(sink, charset))) {
                printWriter.print("€");
                printWriter.println();
            }
            System.out.println(name + " print writer " + hex(sink.toByteArray()));

            sink = new ByteArrayOutputStream();
            try (Formatter formatter = new Formatter(sink, alias)) {
                formatter.format("%s%c", "x", 0x1f600);
            }
            System.out.println(name + " formatter " + hex(sink.toByteArray()));
            try {
                new Formatter(sink, name + "X");
                System.out.println("a formatter for " + name + "X");
            } catch (UnsupportedEncodingException e) {
                System.out.println("formatter: " + e);
            }

            Scanner scanner = new Scanner(trickle(bytes((little ? "fffe0000" : "0000feff")
                + hex("12 😀 x\nline two\n".getBytes(charset)).replace(".", "")), 3), alias);
            System.out.println(name + " scanner " + scanner.nextInt() + " " + units(scanner.next()) + " " + scanner.next()
                + " [" + scanner.nextLine() + "] [" + scanner.nextLine() + "] " + scanner.hasNext());
            scanner = new Scanner(new ByteArrayInputStream(encoded), charset);
            System.out.println(name + " scanner by charset " + units(scanner.nextLine()) + " | " + units(scanner.nextLine()));
            try {
                new Scanner(new ByteArrayInputStream(encoded), name + "X");
                System.out.println("a scanner for " + name + "X");
            } catch (IllegalArgumentException e) {
                System.out.println("scanner: " + e);
            }
        }
    }

    static void files() throws Exception {
        System.out.println("== files");
        Path file = Files.createTempFile("utf32", ".txt");
        try {
            for (String name : NAMES) {
                Charset charset = Charset.forName(name);
                String text = "one 😀\ntwo é\n";
                Files.writeString(file, text, charset);
                byte[] written = Files.readAllBytes(file);
                System.out.println(name + " writeString " + written.length + " " + hex(written, 0, 8) + " readString "
                    + text.equals(Files.readString(file, charset)) + " lines "
                    + Files.readAllLines(file, charset).stream().map(Utf32::units).toList());
                try (BufferedWriter writer = Files.newBufferedWriter(file, charset)) {
                    writer.write("﻿a\ud83d");
                    writer.write("\ude00b");
                }
                try (BufferedReader reader = Files.newBufferedReader(file, charset)) {
                    System.out.println(name + " buffered " + Files.size(file) + " " + units(reader.readLine()));
                }
                try (Writer writer = new FileWriter(file.toFile(), charset, true)) {
                    writer.write("c");
                }
                try (Reader reader = new FileReader(file.toFile(), charset)) {
                    System.out.println(name + " file reader " + units(readAll(reader, 3)));
                }
                Files.write(file, List.of("x", "😀"), charset);
                System.out.println(name + " write lines " + hex(Files.readAllBytes(file)));
                Files.write(file, bytes("00110000.00000041"));
                try {
                    System.out.println(name + " readString of malformed bytes " + units(Files.readString(file, charset)));
                } catch (CharacterCodingException e) {
                    System.out.println(name + " readString of malformed bytes: " + e.getClass().getName());
                }
                try {
                    Files.writeString(file, "A\ud800", charset);
                    System.out.println(name + " writeString of a lone surrogate wrote " + Files.size(file));
                } catch (CharacterCodingException e) {
                    System.out.println(name + " writeString of a lone surrogate: " + e.getClass().getName());
                }
            }
            // Which exception a lone surrogate gets from writeString depends on the charset.
            for (String name : new String[] {"UTF-8", "US-ASCII", "ISO-8859-1", "ISO-8859-15", "UTF-16", "UTF-16BE",
                "UTF-16LE"}) {
                try {
                    Files.writeString(file, "A\ud800", Charset.forName(name));
                    System.out.println(name + " writeString of a lone surrogate wrote " + Files.size(file));
                } catch (CharacterCodingException e) {
                    System.out.println(name + " writeString of a lone surrogate: " + e.getClass().getName());
                }
            }
        } finally {
            Files.delete(file);
        }
    }

    static void properties() throws Exception {
        System.out.println("== properties as XML");
        Properties table = new Properties();
        table.setProperty("k😀é", "v");
        Properties notText = new Properties();
        notText.put(1, 2);
        Charset namesake = new Charset("UTF-32", null) {
            public boolean contains(Charset cs) {
                return false;
            }

            public CharsetDecoder newDecoder() {
                return StandardCharsets.UTF_8.newDecoder();
            }

            public CharsetEncoder newEncoder() {
                return StandardCharsets.UTF_8.newEncoder();
            }
        };
        for (String name : new String[] {"UTF-32", "utf32", "UTF-32BE", "x-utf-32le"}) {
            ByteArrayOutputStream sink = new ByteArrayOutputStream();
            try {
                table.storeToXML(sink, "c", name);
                System.out.println("store as " + name + ": " + sink.size() + " bytes, "
                    + new String(sink.toByteArray(), name).replace("\n", "\\n"));
            } catch (IOException e) {
                System.out.println("store as " + name + ": " + e + " after " + sink.size() + " bytes");
            }
            try {
                notText.storeToXML(sink, null, Charset.forName(name));
                System.out.println("stored a number as " + name);
            } catch (IOException | RuntimeException e) {
                System.out.println("store a number as " + name + ": " + e.getClass().getName());
            }
            if (sink.size() > 0) {
                try {
                    new Properties().loadFromXML(new ByteArrayInputStream(sink.toByteArray()));
                    System.out.println("loaded what " + name + " stored");
                } catch (IOException e) {
                    System.out.println("load what " + name + " stored: " + e.getClass().getName());
                }
            }
        }
        try {
            table.storeToXML(new ByteArrayOutputStream(), null, namesake);
            System.out.println("stored with a program's charset named UTF-32");
        } catch (IOException e) {
            System.out.println("store with a program's charset named UTF-32: " + e);
        }
        for (String declared : new String[] {"UTF-32", "utf_32be", "UTF-32LE"}) {
            byte[] document = ("<?xml version=\"1.0\" encoding=\"" + declared + "\"?>\n<!DOCTYPE properties SYSTEM "
                + "\"http://java.sun.com/dtd/properties.dtd\">\n<properties><entry key=\"a\">b</entry></properties>")
                .getBytes(StandardCharsets.UTF_8);
            try {
                new Properties().loadFromXML(new ByteArrayInputStream(document));
                System.out.println("loaded bytes that declare " + declared);
            } catch (IOException e) {
                System.out.println("load bytes that declare " + declared + ": " + e.getClass().getName());
            }
        }
    }

    // Long text through every route.

    static void longText() throws Exception {
        System.out.println("== long text");
        StringBuilder builder = new StringBuilder();
        int seed = 12345;
        for (int i = 0; i < 70_000; i++) {
            seed = seed * 1103515245 + 12345;
            int pick = seed >>> 16 & 0x7fff;
            if (pick % 7 == 0) {
                builder.appendCodePoint(0x10000 + pick * 31 % 0x100000);
            } else if (pick % 97 == 1) {
                builder.append((char) (0xd800 + pick % 0x800));
            } else {
                builder.append((char) (pick % 3 == 0 ? pick : 0x20 + pick % 0x5f));
            }
        }
        String text = builder.toString();
        for (String name : NAMES) {
            Charset charset = Charset.forName(name);
            byte[] encoded = text.getBytes(charset);
            String back = new String(encoded, charset);
            ByteArrayOutputStream sink = new ByteArrayOutputStream();
            try (Writer writer = new OutputStreamWriter(sink, charset)) {
                for (int from = 0; from < text.length(); from += 997) {
                    writer.write(text, from, Math.min(997, text.length() - from));
                }
            }
            String read = readAll(new InputStreamReader(trickle(encoded, 1021), charset), 333);
            ByteBuffer buffer = charset.encode(text);
            System.out.println(name + " " + text.length() + " chars, " + encoded.length + " bytes, hash "
                + Arrays.hashCode(encoded) + " back " + back.hashCode() + " writer " + Arrays.equals(encoded, sink.toByteArray())
                + " reader " + read.equals(back) + " buffer " + (buffer.remaining() == encoded.length)
                + " decode " + charset.decode(ByteBuffer.wrap(encoded)).toString().equals(back)
                + " round trip " + Arrays.equals(back.getBytes(charset), encoded));
        }
    }
}

import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** The ISO-8859-15 charset: its names, mapping, coder limits and what its encoder rejects. */
public class Latin9Charset {
    public static void main(String[] args) throws Exception {
        Charset charset = Charset.forName("iso8859_15");
        System.out.println(charset.name() + " " + new TreeSet<>(charset.aliases()));
        System.out.println(charset.displayName() + " " + charset.canEncode() + " " + charset.isRegistered());
        System.out.println(charset.equals(Charset.forName("LATIN9")) + " " + Charset.isSupported("l9")
                + " " + Charset.availableCharsets().containsKey("ISO-8859-15"));
        System.out.println(charset.contains(StandardCharsets.US_ASCII) + " "
                + charset.contains(StandardCharsets.ISO_8859_1) + " "
                + StandardCharsets.ISO_8859_1.contains(charset) + " "
                + StandardCharsets.US_ASCII.contains(charset) + " "
                + StandardCharsets.UTF_8.contains(charset) + " "
                + charset.contains(StandardCharsets.UTF_8) + " " + charset.contains(charset));

        CharsetEncoder encoder = charset.newEncoder();
        CharsetDecoder decoder = charset.newDecoder();
        System.out.println(encoder.averageBytesPerChar() + " " + encoder.maxBytesPerChar() + " "
                + Arrays.toString(encoder.replacement()) + " " + decoder.averageCharsPerByte() + " "
                + decoder.maxCharsPerByte() + " " + decoder.replacement().length());

        StringBuilder differs = new StringBuilder();
        for (int b = 0; b < 256; b++) {
            char c = new String(new byte[] {(byte) b}, charset).charAt(0);
            if (c != b) {
                differs.append(String.format("%02x->%04x ", b, (int) c));
            }
        }
        System.out.println(differs);

        StringBuilder encodable = new StringBuilder();
        int count = 0;
        for (int c = 0; c < 0x10000; c++) {
            if (c >= 0xd800 && c < 0xe000) {
                continue;
            }
            if (encoder.canEncode((char) c)) {
                count++;
                byte[] bytes = String.valueOf((char) c).getBytes(charset);
                if (bytes.length != 1 || (bytes[0] & 0xff) != c) {
                    encodable.append(String.format("%04x->%02x ", c, bytes[0] & 0xff));
                }
            }
        }
        System.out.println(count + " " + encodable);

        String mixed = "a¤€😀\ud800x\udc00";
        System.out.println(Arrays.toString(mixed.getBytes(charset)));
        try {
            charset.newEncoder().onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap("¤"));
        } catch (CharacterCodingException e) {
            System.out.println(e);
        }
        try {
            charset.newEncoder().encode(CharBuffer.wrap("😀"));
        } catch (CharacterCodingException e) {
            System.out.println(e);
        }
        try {
            charset.newEncoder().encode(CharBuffer.wrap("\ud800"));
        } catch (CharacterCodingException e) {
            System.out.println(e);
        }
        ByteBuffer small = ByteBuffer.allocate(1);
        System.out.println(charset.newEncoder().encode(CharBuffer.wrap("€€"), small, true)
                + " " + small.position());
        CharBuffer tiny = CharBuffer.allocate(1);
        System.out.println(charset.newDecoder().decode(ByteBuffer.wrap(new byte[] {(byte) 0xa4, (byte) 0xa4}), tiny, true)
                + " " + (int) tiny.get(0));
        System.out.println(new String(new byte[] {(byte) 0xa4, 'a', (byte) 0xbe, (byte) 0xff}, "ISO-8859-15")
                .chars().boxed().toList());
        System.out.println(Arrays.toString("€Ÿz".getBytes("latin9")));
    }
}

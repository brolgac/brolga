package java.nio.charset;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.CharBuffer;

/**
 * UTF-32 in three forms. Big-endian and little-endian each skip their own byte order mark at
 * the start of input. The marked form reads either order's mark there and assumes big-endian
 * without one. None writes a mark: the marked form encodes as big-endian does.
 */
final class Utf32Charset extends Charset {
    private static final int MARK = 0xFEFF;
    private static final int SWAPPED_MARK = 0xFFFE0000;

    private final boolean detects;
    private final boolean littleEndian;

    Utf32Charset(String name, String alias, String otherAlias, boolean detects, boolean littleEndian) {
        super(name, new String[] { alias, otherAlias });
        this.detects = detects;
        this.littleEndian = littleEndian;
    }

    /** Every charset of this library, and none a program defines. */
    @Override
    public boolean contains(Charset cs) {
        return cs instanceof Utf32Charset || cs instanceof Utf16Charset || cs instanceof Utf8Charset
                || cs instanceof brolga.internal.SingleByteCharset;
    }

    @Override
    public CharsetDecoder newDecoder() {
        return new Decoder(this);
    }

    @Override
    public CharsetEncoder newEncoder() {
        return new Encoder(this);
    }

    private final class Decoder extends CharsetDecoder {
        private boolean little;
        private boolean started;

        Decoder(Charset cs) {
            super(cs, 0.25f, 1.0f);
            implReset();
        }

        @Override
        protected void implReset() {
            little = littleEndian;
            started = false;
        }

        /** The four bytes at {@code at} as one number, whatever order the buffer itself reads in. */
        private int unit(ByteBuffer in, int at) {
            int unit = in.getInt(at);
            return in.order() == ByteOrder.LITTLE_ENDIAN == little ? unit : Integer.reverseBytes(unit);
        }

        @Override
        protected CoderResult decodeLoop(ByteBuffer in, CharBuffer out) {
            int pos = in.position();
            int limit = in.limit();
            int room = out.remaining();
            if (!started && limit - pos >= 4) {
                int first = unit(in, pos);
                if (first == MARK) {
                    pos += 4;
                } else if (first == SWAPPED_MARK && detects) {
                    little = true;
                    pos += 4;
                }
                started = true;
            }
            CoderResult result = CoderResult.UNDERFLOW;
            while (limit - pos >= 4) {
                int codePoint = unit(in, pos);
                if (codePoint < 0 || codePoint > Character.MAX_CODE_POINT) {
                    result = CoderResult.malformedForLength(4);
                    break;
                }
                int count = codePoint < Character.MIN_SUPPLEMENTARY_CODE_POINT ? 1 : 2;
                if (room < count) {
                    result = CoderResult.OVERFLOW;
                    break;
                }
                char last = (char) codePoint;
                if (count == 2) {
                    out.put(Character.highSurrogate(codePoint));
                    last = Character.lowSurrogate(codePoint);
                }
                out.put(last);
                room -= count;
                pos += 4;
            }
            in.position(pos);
            return result;
        }
    }

    /** U+FFFD in the charset's byte order. */
    private static byte[] replacementBytes(boolean littleEndian) {
        byte[] bytes = new byte[4];
        bytes[littleEndian ? 1 : 2] = (byte) 0xFF;
        bytes[littleEndian ? 0 : 3] = (byte) 0xFD;
        return bytes;
    }

    private final class Encoder extends CharsetEncoder {
        Encoder(Charset cs) {
            super(cs, 4.0f, 4.0f, replacementBytes(littleEndian));
        }

        private void put(ByteBuffer out, int codePoint) {
            out.putInt(out.order() == ByteOrder.LITTLE_ENDIAN == littleEndian ? codePoint
                    : Integer.reverseBytes(codePoint));
        }

        @Override
        protected CoderResult encodeLoop(CharBuffer in, ByteBuffer out) {
            int pos = in.position();
            int limit = in.limit();
            int room = out.remaining();
            CoderResult result = CoderResult.UNDERFLOW;
            while (pos < limit) {
                char c = in.get(pos);
                int codePoint = c;
                int length = 1;
                if (Character.isSurrogate(c)) {
                    if (Character.isHighSurrogate(c) && limit - pos < 2) {
                        // The low surrogate may be in the input still to come.
                        break;
                    }
                    char low = Character.isHighSurrogate(c) ? in.get(pos + 1) : 0;
                    if (!Character.isLowSurrogate(low)) {
                        result = CoderResult.malformedForLength(1);
                        break;
                    }
                    codePoint = Character.toCodePoint(c, low);
                    length = 2;
                }
                if (room < 4) {
                    result = CoderResult.OVERFLOW;
                    break;
                }
                put(out, codePoint);
                room -= 4;
                pos += length;
            }
            in.position(pos);
            return result;
        }
    }
}

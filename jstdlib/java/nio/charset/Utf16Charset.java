package java.nio.charset;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;

/**
 * UTF-16 in three forms: big-endian, little-endian, and marked, which writes a big-endian byte
 * order mark and reads either order mark at the start of input, assuming big-endian without one.
 */
final class Utf16Charset extends Charset {
    private enum Form { MARKED, BIG, LITTLE }

    private final Form form;

    private Utf16Charset(String name, String[] aliases, Form form) {
        super(name, aliases);
        this.form = form;
    }

    static Utf16Charset marked() {
        return new Utf16Charset("UTF-16", new String[] { "UTF_16", "UnicodeBig", "unicode", "utf16" }, Form.MARKED);
    }

    static Utf16Charset bigEndian() {
        return new Utf16Charset("UTF-16BE", new String[] { "ISO-10646-UCS-2", "UTF_16BE", "UnicodeBigUnmarked",
            "X-UTF-16BE" }, Form.BIG);
    }

    static Utf16Charset littleEndian() {
        return new Utf16Charset("UTF-16LE", new String[] { "UTF_16LE", "UnicodeLittleUnmarked", "X-UTF-16LE" },
                Form.LITTLE);
    }

    @Override
    public boolean contains(Charset cs) {
        return true;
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
            super(cs, 0.5f, 1.0f);
            implReset();
        }

        @Override
        protected void implReset() {
            little = form == Form.LITTLE;
            started = form != Form.MARKED;
        }

        private char unit(ByteBuffer in, int at) {
            int first = in.get(at) & 0xFF;
            int second = in.get(at + 1) & 0xFF;
            return (char) (little ? second << 8 | first : first << 8 | second);
        }

        @Override
        protected CoderResult decodeLoop(ByteBuffer in, CharBuffer out) {
            if (!started) {
                if (in.remaining() < 2) {
                    return CoderResult.UNDERFLOW;
                }
                int pos = in.position();
                char mark = unit(in, pos);
                if (mark == '﻿') {
                    in.position(pos + 2);
                } else if (mark == '￾') {
                    little = true;
                    in.position(pos + 2);
                }
                started = true;
            }
            while (in.remaining() >= 2) {
                int pos = in.position();
                char c = unit(in, pos);
                if (Character.isLowSurrogate(c)) {
                    return CoderResult.malformedForLength(2);
                }
                if (!Character.isHighSurrogate(c)) {
                    if (!out.hasRemaining()) {
                        return CoderResult.OVERFLOW;
                    }
                    out.put(c);
                    in.position(pos + 2);
                    continue;
                }
                if (in.remaining() < 4) {
                    return CoderResult.UNDERFLOW;
                }
                char low = unit(in, pos + 2);
                if (!Character.isLowSurrogate(low)) {
                    return CoderResult.malformedForLength(4);
                }
                if (out.remaining() < 2) {
                    return CoderResult.OVERFLOW;
                }
                out.put(c);
                out.put(low);
                in.position(pos + 4);
            }
            return CoderResult.UNDERFLOW;
        }
    }

    private final class Encoder extends CharsetEncoder {
        private boolean needsMark;

        Encoder(Charset cs) {
            super(cs, 2.0f, form == Form.MARKED ? 4.0f : 2.0f,
                    form == Form.LITTLE ? new byte[] { (byte) 0xFD, (byte) 0xFF } : new byte[] { (byte) 0xFF, (byte) 0xFD });
            implReset();
        }

        @Override
        protected void implReset() {
            needsMark = form == Form.MARKED;
        }

        private void put(ByteBuffer out, char c) {
            if (form == Form.LITTLE) {
                out.put((byte) c);
                out.put((byte) (c >> 8));
            } else {
                out.put((byte) (c >> 8));
                out.put((byte) c);
            }
        }

        @Override
        protected CoderResult encodeLoop(CharBuffer in, ByteBuffer out) {
            if (needsMark && in.hasRemaining()) {
                if (out.remaining() < 2) {
                    return CoderResult.OVERFLOW;
                }
                put(out, '﻿');
                needsMark = false;
            }
            while (in.hasRemaining()) {
                int pos = in.position();
                char c = in.get(pos);
                if (!Character.isSurrogate(c)) {
                    if (out.remaining() < 2) {
                        return CoderResult.OVERFLOW;
                    }
                    put(out, c);
                    in.position(pos + 1);
                    continue;
                }
                if (Character.isLowSurrogate(c)) {
                    return CoderResult.malformedForLength(1);
                }
                if (in.remaining() < 2) {
                    return CoderResult.UNDERFLOW;
                }
                char low = in.get(pos + 1);
                if (!Character.isLowSurrogate(low)) {
                    return CoderResult.malformedForLength(1);
                }
                if (out.remaining() < 4) {
                    return CoderResult.OVERFLOW;
                }
                put(out, c);
                put(out, low);
                in.position(pos + 2);
            }
            return CoderResult.UNDERFLOW;
        }
    }
}

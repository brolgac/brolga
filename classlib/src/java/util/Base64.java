/*
 *  Copyright 2023 ihromant.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
/*
 *  Changed by the brolgac project: renamed from TeaVM's TBase64 to java.util.Base64,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.nio.ByteBuffer;

/*
 * RFC 4648 and RFC 2045 codecs. The size checks, which input each decoder accepts and the text and
 * order of every error come from JVM probes (fixture Base64Codec):
 * - a basic or URL decoder sizes its output from the input length and trailing '=';
 *   a MIME decoder from the alphabet characters before the first '=';
 * - a MIME decoder skips any other byte before the padding, and after it skips everything but
 *   alphabet characters;
 * - an error index is into the source array, plus one for a MIME decoder after padding.
 * Encoder.wrap and Decoder.wrap are not provided.
 */
public final class Base64 {
    private static final byte[] BASIC = alphabet('+', '/');
    private static final byte[] URL = alphabet('-', '_');
    private static final byte[] CRLF = {'\r', '\n'};
    private static final int MIME_LINE = 76;

    /** Character values per byte: the digit, PAD for '=', or -1. */
    private static final int PAD = -2;
    private static final int[] BASIC_VALUES = values(BASIC);
    private static final int[] URL_VALUES = values(URL);

    private static final Encoder ENCODER = new Encoder(BASIC, null, -1, true);
    private static final Encoder URL_ENCODER = new Encoder(URL, null, -1, true);
    private static final Encoder MIME_ENCODER = new Encoder(BASIC, CRLF, MIME_LINE, true);
    private static final Decoder DECODER = new Decoder(BASIC_VALUES, false);
    private static final Decoder URL_DECODER = new Decoder(URL_VALUES, false);
    private static final Decoder MIME_DECODER = new Decoder(BASIC_VALUES, true);

    private Base64() {
    }

    private static byte[] alphabet(char c62, char c63) {
        byte[] a = new byte[64];
        for (int i = 0; i < 26; i++) {
            a[i] = (byte) ('A' + i);
            a[26 + i] = (byte) ('a' + i);
        }
        for (int i = 0; i < 10; i++) {
            a[52 + i] = (byte) ('0' + i);
        }
        a[62] = (byte) c62;
        a[63] = (byte) c63;
        return a;
    }

    private static int[] values(byte[] alphabet) {
        int[] v = new int[256];
        Arrays.fill(v, -1);
        for (int i = 0; i < alphabet.length; i++) {
            v[alphabet[i]] = i;
        }
        v['='] = PAD;
        return v;
    }

    public static Encoder getEncoder() {
        return ENCODER;
    }

    public static Encoder getUrlEncoder() {
        return URL_ENCODER;
    }

    public static Encoder getMimeEncoder() {
        return MIME_ENCODER;
    }

    /** The line length rounds down to a multiple of 4; below 4 lines are not split. */
    public static Encoder getMimeEncoder(int lineLength, byte[] lineSeparator) {
        Objects.requireNonNull(lineSeparator);
        for (byte b : lineSeparator) {
            if (BASIC_VALUES[b & 0xFF] != -1) {
                throw new IllegalArgumentException("Illegal base64 line separator character 0x" + Integer.toString(b, 16));
            }
        }
        int lineMax = lineLength / 4 * 4;
        if (lineMax <= 0) {
            return ENCODER;
        }
        return new Encoder(BASIC, lineSeparator.clone(), lineMax, true);
    }

    public static Decoder getDecoder() {
        return DECODER;
    }

    public static Decoder getUrlDecoder() {
        return URL_DECODER;
    }

    public static Decoder getMimeDecoder() {
        return MIME_DECODER;
    }

    public static class Encoder {
        private final byte[] alphabet;
        private final byte[] separator;
        private final int lineMax;
        private final boolean padding;

        private Encoder(byte[] alphabet, byte[] separator, int lineMax, boolean padding) {
            this.alphabet = alphabet;
            this.separator = separator;
            this.lineMax = lineMax;
            this.padding = padding;
        }

        private int encodedLength(int srcLength) {
            long n = padding ? 4L * ((srcLength + 2L) / 3) : 4L * (srcLength / 3) + (srcLength % 3 == 0 ? 0 : srcLength % 3 + 1);
            if (separator != null && n > 0) {
                n += (n - 1) / lineMax * separator.length;
            }
            if (n > Integer.MAX_VALUE) {
                throw new OutOfMemoryError("Encoded size is too large");
            }
            return (int) n;
        }

        private int encode(byte[] src, int from, int to, byte[] dst) {
            int dp = 0;
            int line = 0;
            int i = from;
            while (i < to) {
                int count = Math.min(3, to - i);
                int bits = (src[i] & 0xFF) << 16;
                if (count > 1) {
                    bits |= (src[i + 1] & 0xFF) << 8;
                }
                if (count > 2) {
                    bits |= src[i + 2] & 0xFF;
                }
                i += count;
                int chars = padding ? 4 : count + 1;
                for (int k = 0; k < chars; k++) {
                    if (separator != null && line == lineMax) {
                        System.arraycopy(separator, 0, dst, dp, separator.length);
                        dp += separator.length;
                        line = 0;
                    }
                    dst[dp++] = k <= count ? alphabet[(bits >>> (18 - 6 * k)) & 0x3F] : (byte) '=';
                    line++;
                }
            }
            return dp;
        }

        public byte[] encode(byte[] src) {
            byte[] dst = new byte[encodedLength(src.length)];
            encode(src, 0, src.length, dst);
            return dst;
        }

        public int encode(byte[] src, byte[] dst) {
            int length = encodedLength(src.length);
            if (dst.length < length) {
                throw new IllegalArgumentException("Output byte array is too small for encoding all input bytes");
            }
            return encode(src, 0, src.length, dst);
        }

        public String encodeToString(byte[] src) {
            byte[] bytes = encode(src);
            char[] chars = new char[bytes.length];
            for (int i = 0; i < bytes.length; ++i) {
                chars[i] = (char) (bytes[i] & 0xFF);
            }
            return new String(chars);
        }

        /** Reads the buffer to its limit. */
        public ByteBuffer encode(ByteBuffer buffer) {
            byte[] src = new byte[buffer.remaining()];
            buffer.get(src);
            return ByteBuffer.wrap(encode(src));
        }

        public Encoder withoutPadding() {
            return padding ? new Encoder(alphabet, separator, lineMax, false) : this;
        }
    }

    public static class Decoder {
        private final int[] values;
        private final boolean mime;

        private Decoder(int[] values, boolean mime) {
            this.values = values;
            this.mime = mime;
        }

        /** The output size checked before decoding starts. */
        private int decodedLength(byte[] src, int from, int to) {
            int length = to - from;
            if (length == 0) {
                return 0;
            }
            if (mime) {
                int digits = 0;
                for (int i = from; i < to; i++) {
                    int v = values[src[i] & 0xFF];
                    if (v == PAD) {
                        break;
                    }
                    if (v >= 0) {
                        digits++;
                    }
                }
                return 3 * (digits / 4) + (digits % 4 == 0 ? 0 : digits % 4 - 1);
            }
            if (length < 2) {
                throw new IllegalArgumentException("Input byte[] should at least have 2 bytes for base64 bytes");
            }
            int pad = 0;
            if (src[to - 1] == '=') {
                pad++;
                if (src[to - 2] == '=') {
                    pad++;
                }
            }
            if (pad == 0 && (length & 3) != 0) {
                pad = 4 - (length & 3);
            }
            return (int) (3L * ((length + 3L) / 4) - pad);
        }

        private int decode(byte[] src, int from, int to, byte[] dst) {
            int dp = 0;
            int bits = 0;
            int count = 0;
            int i = from;
            while (i < to) {
                int v = values[src[i] & 0xFF];
                if (v >= 0) {
                    bits = bits << 6 | v;
                    if (++count == 4) {
                        dst[dp++] = (byte) (bits >> 16);
                        dst[dp++] = (byte) (bits >> 8);
                        dst[dp++] = (byte) bits;
                        bits = 0;
                        count = 0;
                    }
                    i++;
                } else if (v == PAD) {
                    if (count == 0 || count == 2 && (i + 1 >= to || src[i + 1] != '=')) {
                        throw new IllegalArgumentException("Input byte array has wrong 4-byte ending unit");
                    }
                    if (count == 1) {
                        throw new IllegalArgumentException("Last unit does not have enough valid bits");
                    }
                    i += count == 2 ? 2 : 1;
                    dp = finish(bits, count, dst, dp);
                    for (int j = i; j < to; j++) {
                        if (!mime || values[src[j] & 0xFF] >= 0) {
                            throw new IllegalArgumentException(
                                    "Input byte array has incorrect ending byte at " + (mime ? j + 1 : j));
                        }
                    }
                    return dp;
                } else if (mime) {
                    i++;
                } else {
                    throw new IllegalArgumentException("Illegal base64 character " + Integer.toString(src[i], 16));
                }
            }
            if (count == 1) {
                throw new IllegalArgumentException("Last unit does not have enough valid bits");
            }
            return finish(bits, count, dst, dp);
        }

        /** Writes the bytes of a unit of two or three characters; leftover low bits are ignored. */
        private static int finish(int bits, int count, byte[] dst, int dp) {
            if (count == 2) {
                dst[dp++] = (byte) (bits >> 4);
            } else if (count == 3) {
                dst[dp++] = (byte) (bits >> 10);
                dst[dp++] = (byte) (bits >> 2);
            }
            return dp;
        }

        private byte[] decode(byte[] src, int from, int to) {
            byte[] dst = new byte[decodedLength(src, from, to)];
            int n = decode(src, from, to, dst);
            return n == dst.length ? dst : Arrays.copyOf(dst, n);
        }

        public byte[] decode(byte[] src) {
            return decode(src, 0, src.length);
        }

        /** The string's chars become bytes as in ISO-8859-1, so a char above 0xFF reads as '?'. */
        public byte[] decode(String src) {
            byte[] bytes = new byte[src.length()];
            for (int i = 0; i < bytes.length; i++) {
                char c = src.charAt(i);
                bytes[i] = c <= 0xFF ? (byte) c : (byte) '?';
            }
            return decode(bytes);
        }

        public int decode(byte[] src, byte[] dst) {
            int length = decodedLength(src, 0, src.length);
            if (dst.length < length) {
                throw new IllegalArgumentException("Output byte array is too small for decoding all input bytes");
            }
            return decode(src, 0, src.length, dst);
        }

        /** Reads the buffer to its limit, or leaves its position alone when the input is invalid. */
        public ByteBuffer decode(ByteBuffer buffer) {
            int position = buffer.position();
            byte[] out;
            if (buffer.hasArray()) {
                int from = buffer.arrayOffset() + position;
                out = decode(buffer.array(), from, from + buffer.remaining());
            } else {
                byte[] src = new byte[buffer.remaining()];
                buffer.get(src);
                buffer.position(position);
                out = decode(src);
            }
            buffer.position(buffer.limit());
            return ByteBuffer.wrap(out);
        }
    }
}

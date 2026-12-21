package java.io;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CoderResult;

/**
 * Encodes chars for {@link PrintStream} and {@link OutputStreamWriter}. Bytes collect in a buffer
 * that starts at 512 bytes and grows, up to 8192, to fit the largest bulk write at the charset's
 * maximum bytes per char. The buffer goes to the sink only when it is full or when the owner
 * drains it. A high surrogate at the end of one write waits for the next.
 */
final class TextEncoder {
    private static final int MIN_CAPACITY = 512;
    private static final int MAX_CAPACITY = 8192;

    private final CharsetEncoder encoder;
    private ByteBuffer bytes = ByteBuffer.allocate(MIN_CAPACITY);
    private final char[] pair = new char[2];
    private char pending;
    private boolean hasPending;

    TextEncoder(CharsetEncoder encoder) {
        this.encoder = encoder;
    }

    Charset charset() {
        return encoder.charset();
    }

    void encode(CharBuffer in, OutputStream sink) throws IOException {
        int want = (int) Math.min(MAX_CAPACITY, in.remaining() * (double) encoder.maxBytesPerChar());
        if (want > bytes.capacity()) {
            ByteBuffer larger = ByteBuffer.allocate(want);
            bytes.flip();
            larger.put(bytes);
            bytes = larger;
        }
        while (hasPending && in.hasRemaining()) {
            pair[0] = pending;
            pair[1] = in.get();
            hasPending = false;
            encodeChunk(CharBuffer.wrap(pair), sink, false);
        }
        encodeChunk(in, sink, false);
    }

    /** Ends the input, so a waiting high surrogate becomes the replacement, and drains. */
    void finish(OutputStream sink) throws IOException {
        CharBuffer rest = hasPending ? CharBuffer.wrap(new char[] { pending }) : CharBuffer.allocate(0);
        hasPending = false;
        encodeChunk(rest, sink, true);
        while (encoder.flush(bytes).isOverflow()) {
            drain(sink);
        }
        drain(sink);
    }

    void drain(OutputStream sink) throws IOException {
        if (bytes.position() > 0) {
            int n = bytes.position();
            bytes.clear();
            sink.write(bytes.array(), 0, n);
        }
    }

    private void encodeChunk(CharBuffer in, OutputStream sink, boolean endOfInput) throws IOException {
        while (true) {
            CoderResult result = encoder.encode(in, bytes, endOfInput);
            if (result.isOverflow()) {
                drain(sink);
            } else if (result.isUnderflow()) {
                if (in.hasRemaining()) {
                    pending = in.get();
                    hasPending = true;
                }
                return;
            } else {
                result.throwException();
            }
        }
    }
}

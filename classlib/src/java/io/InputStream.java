/*
 *  Copyright 2014 Alexey Andreev.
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
 *  Changed by the brolgac project: renamed from TeaVM's TInputStream to java.io.InputStream,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.io;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public abstract class InputStream extends Object implements Closeable {
    private static final int BUFFER_SIZE = 2048;
    private static final int COPY_CHUNK = 16384;

    public InputStream() {
    }

    public abstract int read() throws IOException;

    public int read(byte[] b) throws IOException {
        return read(b, 0, b.length);
    }

    public int read(byte[] b, int off, int len) throws IOException {
        java.util.Objects.checkFromIndexSize(off, len, b.length);
        if (len == 0) {
            return 0;
        }
        int first = read();
        if (first < 0) {
            return -1;
        }
        b[off] = (byte) first;
        int i = 1;
        try {
            for (; i < len; ++i) {
                int bt = read();
                if (bt < 0) {
                    break;
                }
                b[off + i] = (byte) bt;
            }
        } catch (IOException e) {
            // After the first byte a failure counts as the end of the data.
        }
        return i;
    }

    public long skip(long n) throws IOException {
        if (n <= 0) {
            return 0;
        }
        byte[] discard = new byte[(int) Math.min(n, BUFFER_SIZE)];
        long skipped = 0;
        while (skipped < n) {
            int bytesRead = read(discard, 0, (int) Math.min(n - skipped, discard.length));
            if (bytesRead < 0) {
                break;
            }
            skipped += bytesRead;
        }
        return skipped;
    }

    public int available() throws IOException {
        return 0;
    }

    @Override
    public void close() throws IOException {
    }

    public void mark(@SuppressWarnings("unused") int readlimit) {
    }

    public void reset() throws IOException {
        throw new IOException("mark/reset not supported");
    }

    public boolean markSupported() {
        return false;
    }

    public byte[] readAllBytes() throws IOException {
        return readNBytes(Integer.MAX_VALUE);
    }

    public byte[] readNBytes(int len) throws IOException {
        if (len < 0) {
            throw new IllegalArgumentException("len < 0");
        }
        // A length of 0 still reads once, so that a closed stream can say so.
        List<byte[]> buffers = null;
        var buffer = new byte[len == 0 ? 0 : BUFFER_SIZE];
        var positionInBuffer = 0;
        var totalBytesRead = 0;
        while (true) {
            var bytesToRead = Math.min(buffer.length - positionInBuffer, len - totalBytesRead);
            var bytesRead = read(buffer, positionInBuffer, bytesToRead);
            if (bytesRead < 0) {
                break;
            }
            positionInBuffer += bytesRead;
            totalBytesRead += bytesRead;
            if (totalBytesRead == len) {
                break;
            }
            if (positionInBuffer * 2 > buffer.length) {
                if (buffers == null) {
                    buffers = new ArrayList<>();
                }
                buffers.add(Arrays.copyOf(buffer, positionInBuffer));
                positionInBuffer = 0;
            }
        }
        if (buffers == null) {
            return positionInBuffer == buffer.length ? buffer : Arrays.copyOf(buffer, positionInBuffer);
        }

        var result = new byte[totalBytesRead];
        var ptr = 0;
        for (var part : buffers) {
            System.arraycopy(part, 0, result, ptr, part.length);
            ptr += part.length;
        }
        if (positionInBuffer > 0) {
            System.arraycopy(buffer, 0, result, ptr, positionInBuffer);
        }
        return result;
    }

    public int readNBytes(byte[] b, int off, int len) throws IOException {
        java.util.Objects.checkFromIndexSize(off, len, b.length);
        var initialLen = len;

        // A filled request must stop here, because reading zero bytes returns 0 and not the end.
        while (len > 0) {
            var bytesRead = read(b, off, len);
            if (bytesRead < 0) {
                break;
            }
            off += bytesRead;
            len -= bytesRead;
        }

        return initialLen - len;
    }

    public void skipNBytes(long n) throws IOException {
        while (n > 0) {
            long skipped = skip(n);
            if (skipped > 0 && skipped <= n) {
                n -= skipped;
            } else if (skipped == 0) {
                if (read() < 0) {
                    throw new EOFException();
                }
                n--;
            } else {
                throw new IOException("Unable to skip exactly");
            }
        }
    }

    public long transferTo(OutputStream out) throws IOException {
        java.util.Objects.requireNonNull(out, "out");
        var buffer = new byte[COPY_CHUNK];
        var bytesTransferred = 0L;
        while (true) {
            var bytesRead = read(buffer);
            if (bytesRead < 0) {
                break;
            }
            out.write(buffer, 0, bytesRead);
            bytesTransferred += bytesRead;
        }
        return bytesTransferred;
    }

    /**
     * A stream at its end that throws once closed. Each override adds that check where the
     * inherited method would answer without reading.
     */
    public static InputStream nullInputStream() {
        return new InputStream() {
            private boolean closed;

            private void requireOpen() throws IOException {
                if (closed) {
                    throw new IOException("Stream closed");
                }
            }

            @Override
            public int read() throws IOException {
                requireOpen();
                return -1;
            }

            @Override
            public int available() throws IOException {
                requireOpen();
                return 0;
            }

            @Override
            public byte[] readNBytes(int len) throws IOException {
                if (len < 0) {
                    return super.readNBytes(len);
                }
                requireOpen();
                return new byte[0];
            }

            @Override
            public int readNBytes(byte[] b, int off, int len) throws IOException {
                java.util.Objects.checkFromIndexSize(off, len, b.length);
                requireOpen();
                return 0;
            }

            @Override
            public long skip(long n) throws IOException {
                requireOpen();
                return 0;
            }

            @Override
            public void skipNBytes(long n) throws IOException {
                requireOpen();
                super.skipNBytes(n);
            }

            @Override
            public long transferTo(OutputStream out) throws IOException {
                java.util.Objects.requireNonNull(out);
                requireOpen();
                return 0;
            }

            @Override
            public void close() {
                closed = true;
            }
        };
    }
}

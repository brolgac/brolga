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
 *  Changed by the brolgac project: renamed from TeaVM's TReader to java.io.Reader,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.io;

import java.io.IOException;
import java.nio.CharBuffer;
import java.nio.ReadOnlyBufferException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public abstract class Reader implements Readable, Closeable {
    protected Object lock;

    protected Reader() {
        this(new Object());
    }

    protected Reader(Object lock) {
        this.lock = Objects.requireNonNull(lock);
    }

    public static Reader nullReader() {
        return new Reader() {
            private boolean closed;

            @Override
            public int read() throws IOException {
                if (closed) {
                    throw new IOException("Stream closed");
                }
                return -1;
            }

            @Override
            public int read(char[] destination, int offset, int count) throws IOException {
                Objects.checkFromIndexSize(offset, count, destination.length);
                int end = read();
                return count == 0 ? 0 : end;
            }

            @Override
            public int read(CharBuffer destination) throws IOException {
                Objects.requireNonNull(destination);
                int end = read();
                return destination.hasRemaining() ? end : 0;
            }

            @Override
            public boolean ready() throws IOException {
                read();
                return false;
            }

            @Override
            public long skip(long count) throws IOException {
                read();
                return 0;
            }

            @Override
            public long transferTo(Writer destination) throws IOException {
                Objects.requireNonNull(destination);
                read();
                return 0;
            }

            @Override
            public void close() {
                closed = true;
            }
        };
    }

    public static Reader of(CharSequence cs) {
        Objects.requireNonNull(cs);
        return new Reader() {
            private int position;
            private int checkpoint;
            private boolean closed;

            private void checkState() throws IOException {
                if (closed) {
                    throw new IOException("Stream closed");
                }
            }

            @Override
            public int read() throws IOException {
                checkState();
                if (position >= cs.length()) {
                    return -1;
                }
                return cs.charAt(position++);
            }

            @Override
            public int read(char[] destination, int offset, int count) throws IOException {
                checkState();
                Objects.checkFromIndexSize(offset, count, destination.length);
                if (count == 0) {
                    return 0;
                }
                int length = cs.length();
                int available = length - position;
                if (available <= 0) {
                    return -1;
                }
                int copied = Math.min(count, available);
                int start = position;
                for (int i = 0; i < copied; i++) {
                    destination[offset + i] = cs.charAt(start + i);
                }
                position = (int) Math.min((long) length, (long) position + copied);
                return copied;
            }

            @Override
            public long skip(long count) throws IOException {
                checkState();
                if (position >= cs.length()) {
                    return 0;
                }
                long actual;
                if (count < 0) {
                    actual = Math.max(count, -(long) position);
                } else {
                    actual = Math.min(count, cs.length() - position);
                }
                position += (int) actual;
                return actual;
            }

            @Override
            public boolean ready() throws IOException {
                checkState();
                return true;
            }

            @Override
            public boolean markSupported() {
                return true;
            }

            @Override
            public void mark(int readAheadLimit) throws IOException {
                if (readAheadLimit < 0) {
                    throw new IllegalArgumentException("Read-ahead limit < 0");
                }
                checkState();
                checkpoint = position;
            }

            @Override
            public void reset() throws IOException {
                checkState();
                position = checkpoint;
            }

            @Override
            public void close() {
                closed = true;
            }
        };
    }

    public int read() throws IOException {
        char[] buf = new char[1];
        return read(buf) >= 0 ? buf[0] : -1;
    }

    public int read(char[] cbuf) throws IOException {
        return read(cbuf, 0, cbuf.length);
    }

    public abstract int read(char[] cbuf, int off, int len) throws IOException;

    @Override
    public int read(CharBuffer cb) throws IOException {
        if (cb.isReadOnly()) {
            throw new ReadOnlyBufferException();
        }
        int bytesRead;
        if (cb.hasArray()) {
            bytesRead = read(cb.array(), cb.position() + cb.arrayOffset(), cb.remaining());
            if (bytesRead > 0) {
                cb.position(cb.position() + bytesRead);
            }
        } else {
            var array = new char[cb.remaining()];
            bytesRead = read(array);
            if (bytesRead > 0) {
                cb.put(array, 0, bytesRead);
            }
        }
        return bytesRead;
    }

    public long skip(long n) throws IOException {
        synchronized (lock) {
            if (n < 0L) {
                throw new IllegalArgumentException("skip value is negative");
            }
            char[] buffer = new char[(int) Math.min(n, 8192)];
            long skipped = 0;
            while (skipped < n) {
                int charsRead = read(buffer, 0, (int) Math.min(n - skipped, buffer.length));
                if (charsRead < 0) {
                    break;
                }
                skipped += charsRead;
            }
            return skipped;
        }
    }

    public String readAllAsString() throws IOException {
        StringBuilder text = new StringBuilder();
        char[] buffer = new char[8192];
        for (int n = read(buffer); n >= 0; n = read(buffer)) {
            text.append(buffer, 0, n);
        }
        return text.toString();
    }

    // brolgac: lines end at '\n', '\r' or "\r\n", and the list cannot be modified.
    public List<String> readAllLines() throws IOException {
        String text = readAllAsString();
        List<String> lines = new ArrayList<>();
        int start = 0;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                lines.add(text.substring(start, i));
                i += c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n' ? 2 : 1;
                start = i;
            } else {
                i++;
            }
        }
        if (start < text.length()) {
            lines.add(text.substring(start));
        }
        return List.copyOf(lines);
    }

    public long transferTo(Writer out) throws IOException {
        Objects.requireNonNull(out, "out");
        long transferred = 0;
        char[] buffer = new char[8192];
        for (int n = read(buffer, 0, buffer.length); n >= 0; n = read(buffer, 0, buffer.length)) {
            out.write(buffer, 0, n);
            transferred += n;
        }
        return transferred;
    }

    public boolean ready() throws IOException {
        return false;
    }

    public boolean markSupported() {
        return false;
    }

    public void mark(@SuppressWarnings("unused") int readAheadLimit) throws IOException {
        throw new IOException("mark() not supported");
    }

    public void reset() throws IOException {
        throw new IOException("reset() not supported");
    }

    public abstract void close() throws IOException;
}

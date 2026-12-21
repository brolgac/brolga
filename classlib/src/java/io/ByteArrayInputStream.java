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
 *  Changed by the brolgac project: renamed from TeaVM's TByteArrayInputStream to java.io.ByteArrayInputStream,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.io;

import java.io.IOException;
import java.util.Arrays;

public class ByteArrayInputStream extends InputStream {
    protected byte[] buf;
    protected int pos;
    protected int mark;
    protected int count;

    public ByteArrayInputStream(byte[] buf, int offset, int length) {
        this.buf = buf;
        pos = offset;
        mark = offset;
        // A sum past the int range stops at the array end instead of wrapping.
        count = (int) Math.min((long) offset + length, buf.length);
    }

    public ByteArrayInputStream(byte[] buf) {
        this(buf, 0, buf.length);
    }

    @Override
    public int read() {
        return pos < count ? buf[pos++] & 0xFF : -1;
    }

    @Override
    public int read(byte[] b, int off, int len) {
        java.util.Objects.checkFromIndexSize(off, len, b.length);
        if (pos >= count) {
            return -1;
        }
        int bytesToRead = Math.min(len, count - pos);
        System.arraycopy(buf, pos, b, off, bytesToRead);
        pos += bytesToRead;
        return bytesToRead;
    }

    @Override
    public long skip(long n) {
        long available = count - pos;
        long skipped = n < available ? Math.max(n, 0) : available;
        pos += (int) skipped;
        return skipped;
    }

    @Override
    public int available() {
        return count - pos;
    }

    @Override
    public boolean markSupported() {
        return true;
    }

    @Override
    public void mark(int readAheadLimit) {
        mark = pos;
    }

    @Override
    public void reset() {
        pos = mark;
    }

    @Override
    public void close() throws IOException {
    }

    // brolgac: one write of a copy, and none when nothing is left, so a null out passes then, as on
    // the JVM. A write that throws leaves the position where it was.
    @Override
    public long transferTo(OutputStream out) throws IOException {
        int length = count - pos;
        if (length > 0) {
            out.write(Arrays.copyOfRange(buf, pos, count), 0, length);
            pos = count;
        }
        return length;
    }

    @Override
    public byte[] readAllBytes() {
        byte[] rest = Arrays.copyOfRange(buf, pos, count);
        pos = count;
        return rest;
    }
}

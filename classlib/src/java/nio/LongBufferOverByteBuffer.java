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
 *  Changed by the brolgac project: renamed from TeaVM's TLongBufferOverByteBuffer to java.nio.LongBufferOverByteBuffer,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.nio;

abstract class LongBufferOverByteBuffer extends LongBufferImpl {
    ByteBufferImpl byteBuffer;
    private boolean readOnly;
    int start;
    private int capacity;

    LongBufferOverByteBuffer(int start, int capacity, ByteBufferImpl byteBuffer, int position, int limit,
            boolean readOnly) {
        super(position, limit);
        this.start = start;
        this.capacity = capacity;
        this.byteBuffer = byteBuffer;
        this.readOnly = readOnly;
    }

    @Override
    boolean isArrayPresent() {
        return false;
    }

    @Override
    long[] getArray() {
        throw new UnsupportedOperationException();
    }

    @Override
    int getArrayOffset() {
        throw new UnsupportedOperationException();
    }

    @Override
    boolean readOnly() {
        return readOnly;
    }

    @Override
    String printedClassName() {
        String suffix = (readOnly ? "R" : "") + (order() == ByteOrder.BIG_ENDIAN ? "B" : "L");
        return "java.nio.ByteBufferAsLongBuffer" + suffix;
    }

    @Override
    void getImpl(int index, long[] dst, int offset, int length) {
        while (length-- > 0) {
            dst[offset++] = getElement(index++);
        }
    }

    @Override
    void putImpl(int index, long[] src, int offset, int length) {
        while (length-- > 0) {
            putElement(index++, src[offset++]);
        }
    }

    @Override
    void putImpl(int index, LongBuffer src, int offset, int length) {
        if (src instanceof LongBufferOverByteBuffer srcImpl && src.order() == order()) {
            System.arraycopy(srcImpl.byteBuffer.array, srcImpl.start + offset * 8,
                    byteBuffer.array, start + index * 8, length * 8);
        } else {
            while (length-- > 0) {
                putElement(index++, src.getElement(offset++));
            }
        }
    }

    @Override
    int capacityImpl() {
        return capacity;
    }
}

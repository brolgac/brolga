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
 *  Changed by the brolgac project: renamed from TeaVM's TCharBufferOverByteBufferLittleEndian to java.nio.CharBufferOverByteBufferLittleEndian,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.nio;

class CharBufferOverByteBufferLittleEndian extends CharBufferOverByteBuffer {
    CharBufferOverByteBufferLittleEndian(int start, int capacity, ByteBufferImpl byteBuffer, int position,
            int limit, boolean readOnly) {
        super(start, capacity, byteBuffer, position, limit, readOnly);
    }

    @Override
    char getChar(int index) {
        int value = ((byteBuffer.array[start + index * 2 + 1] & 0xFF) << 8)
                | (byteBuffer.array[start + index * 2] & 0xFF);
        return (char) value;
    }

    @Override
    void putChar(int index, char value) {
        byteBuffer.array[start + index * 2] = (byte) value;
        byteBuffer.array[start + index * 2 + 1] = (byte) (value >> 8);
    }

    @Override
    public ByteOrder order() {
        return ByteOrder.LITTLE_ENDIAN;
    }

    @Override
    CharBuffer duplicate(int start, int capacity, int position, int limit, boolean readOnly) {
        return new CharBufferOverByteBufferLittleEndian(this.start + start * 2, capacity, byteBuffer,
                position, limit, readOnly);
    }
}

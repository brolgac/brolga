/*
 *  Copyright 2015 Alexey Andreev.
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
 *  Changed by the brolgac project: renamed from TeaVM's TCoderResult to java.nio.charset.CoderResult,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.nio.charset;

import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.util.HashMap;
import java.util.Map;

public final class CoderResult {
    public static final CoderResult UNDERFLOW = new CoderResult((byte) 0, 0);
    public static final CoderResult OVERFLOW = new CoderResult((byte) 1, 0);

    // brolgac: results of one kind and length are one instance, as on the JVM. The caches live in
    // their own class, so CoderResult's initializer only builds the two constants above and runs
    // before main, and code that tests for them needs no class initialization check.
    private static final class Cache {
        static final Map<Integer, CoderResult> MALFORMED = new HashMap<>();
        static final Map<Integer, CoderResult> UNMAPPABLE = new HashMap<>();
    }

    private byte kind;
    private int length;

    CoderResult(byte kind, int length) {
        super();
        this.kind = kind;
        this.length = length;
    }

    public boolean isUnderflow() {
        return kind == 0;
    }

    public boolean isOverflow() {
        return kind == 1;
    }

    public boolean isError() {
        return isMalformed() || isUnmappable();
    }

    public boolean isMalformed() {
        return kind == 2;
    }

    public boolean isUnmappable() {
        return kind == 3;
    }

    public int length() {
        if (!isError()) {
            throw new UnsupportedOperationException();
        }
        return length;
    }

    public static CoderResult malformedForLength(int length) {
        return cached(Cache.MALFORMED, (byte) 2, length);
    }

    public static CoderResult unmappableForLength(int length) {
        return cached(Cache.UNMAPPABLE, (byte) 3, length);
    }

    private static CoderResult cached(Map<Integer, CoderResult> cache, byte kind, int length) {
        if (length <= 0) {
            throw new IllegalArgumentException("Non-positive length");
        }
        return cache.computeIfAbsent(length, n -> new CoderResult(kind, n));
    }

    public void throwException() throws CharacterCodingException {
        switch (kind) {
            case 0:
                throw new BufferUnderflowException();
            case 1:
                throw new BufferOverflowException();
            case 2:
                throw new MalformedInputException(length);
            case 3:
                throw new UnmappableCharacterException(length);
        }
    }

    @Override
    public String toString() {
        switch (kind) {
            case 0:
                return "UNDERFLOW";
            case 1:
                return "OVERFLOW";
            case 2:
                return "MALFORMED[" + length + "]";
            case 3:
                return "UNMAPPABLE[" + length + "]";
            default:
                throw new AssertionError();
        }
    }
}

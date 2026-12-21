/*
 *  Copyright 2017 Alexey Andreev.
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
 *  Changed by the brolgac project: renamed from TeaVM's TEnumSet to java.util.EnumSet,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.io.Serializable;
import java.util.AbstractSet;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.Objects;

public abstract class EnumSet<E extends Enum<E>> extends AbstractSet<E> implements Cloneable, Serializable {
    EnumSet() {
    }

    public static <E extends Enum<E>> EnumSet<E> noneOf(Class<E> elementType) {
        return new GenericEnumSet<>(elementType);
    }

    public static <E extends Enum<E>> EnumSet<E> allOf(Class<E> elementType) {
        Enum<?>[] constants = GenericEnumSet.getConstants(elementType);
        if (constants == null) {
            throw new ClassCastException();
        }
        int count = constants.length;
        int[] bits = new int[count == 0 ? 0 : ((count - 1) / Integer.SIZE) + 1];
        Arrays.fill(bits, ~0);
        if (count > 0) {
            zeroHighBits(bits, count);
        }
        return new GenericEnumSet<>(elementType, bits);
    }

    public static <E extends Enum<E>> EnumSet<E> copyOf(EnumSet<E> s) {
        GenericEnumSet<E> other = (GenericEnumSet<E>) s;
        return new GenericEnumSet<>(other.cls, other.bits.clone());
    }

    public static <E extends Enum<E>> EnumSet<E> copyOf(Collection<E> c) {
        if (c instanceof EnumSet<?>) {
            return copyOf((EnumSet<E>) c);
        } else {
            Iterator<E> iter = c.iterator();
            if (!iter.hasNext()) {
                throw new IllegalArgumentException("Collection is empty");
            }
            E first = iter.next();
            EnumSet<E> result = noneOf(first.getDeclaringClass());
            result.add(first);
            while (iter.hasNext()) {
                result.add(iter.next());
            }
            return result;
        }
    }

    public static <E extends Enum<E>> EnumSet<E> complementOf(EnumSet<E> s) {
        GenericEnumSet<E> other = (GenericEnumSet<E>) s;
        int count = GenericEnumSet.getConstants(other.cls).length;
        int[] bits = new int[other.bits.length];
        for (int i = 0; i < bits.length; ++i) {
            bits[i] = ~other.bits[i];
        }
        if (count > 0) {
            zeroHighBits(bits, count);
        }
        return new GenericEnumSet<>(other.cls, bits);
    }

    public static <E extends Enum<E>> EnumSet<E> of(E e) {
        EnumSet<E> result = EnumSet.noneOf(e.getDeclaringClass());
        result.fastAdd(e);
        return result;
    }

    public static <E extends Enum<E>> EnumSet<E> of(E e1, E e2) {
        Class<E> type = e1.getDeclaringClass();
        EnumSet<E> result = EnumSet.noneOf(type);
        checkType(type, e2);
        result.fastAdd(e1);
        result.fastAdd(e2);
        return result;
    }

    public static <E extends Enum<E>> EnumSet<E> of(E e1, E e2, E e3) {
        Class<E> type = e1.getDeclaringClass();
        EnumSet<E> result = EnumSet.noneOf(type);
        checkType(type, e2);
        checkType(type, e3);
        result.fastAdd(e1);
        result.fastAdd(e2);
        result.fastAdd(e3);
        return result;
    }

    public static <E extends Enum<E>> EnumSet<E> of(E e1, E e2, E e3, E e4) {
        Class<E> type = e1.getDeclaringClass();
        EnumSet<E> result = EnumSet.noneOf(type);
        checkType(type, e2);
        checkType(type, e3);
        checkType(type, e4);
        result.fastAdd(e1);
        result.fastAdd(e2);
        result.fastAdd(e3);
        result.fastAdd(e4);
        return result;
    }

    public static <E extends Enum<E>> EnumSet<E> of(E e1, E e2, E e3, E e4, E e5) {
        Class<E> type = e1.getDeclaringClass();
        EnumSet<E> result = EnumSet.noneOf(type);
        checkType(type, e2);
        checkType(type, e3);
        checkType(type, e4);
        checkType(type, e5);
        result.fastAdd(e1);
        result.fastAdd(e2);
        result.fastAdd(e3);
        result.fastAdd(e4);
        result.fastAdd(e5);
        return result;
    }

    @SafeVarargs
    public static <E extends Enum<E>> EnumSet<E> of(E first, E... rest) {
        Class<E> type = first.getDeclaringClass();
        EnumSet<E> result = EnumSet.noneOf(type);
        for (E e : rest) {
            checkType(type, e);
        }
        result.fastAdd(first);
        for (E e : rest) {
            result.fastAdd(e);
        }
        return result;
    }

    private static <E extends Enum<E>> void checkType(Class<E> type, E value) {
        if (value.getClass() != type && value.getDeclaringClass() != type) {
            throw new ClassCastException();
        }
    }

    @Override
    public EnumSet<E> clone() {
        return copyOf(this);
    }

    public static <E extends Enum<E>> EnumSet<E> range(E from, E to) {
        Objects.requireNonNull(from);
        Objects.requireNonNull(to);

        if (from.getDeclaringClass() != to.getDeclaringClass()) {
            throw new ClassCastException();
        }

        int fromIndex = from.ordinal();
        int toIndex = to.ordinal();
        if (fromIndex > toIndex) {
            throw new IllegalArgumentException(from + " > " + to);
        }

        EnumSet<E> result = EnumSet.noneOf(from.getDeclaringClass());
        for (int i = fromIndex; i <= toIndex; ++i) {
            result.fastAdd(i);
        }
        return result;
    }

    void fastAdd(E t) {
        fastAdd(t.ordinal());
    }

    abstract void fastAdd(int n);

    private static void zeroHighBits(int[] bits, int count) {
        bits[bits.length - 1] &= ~0 >>> (Integer.SIZE - count % Integer.SIZE);
    }
}

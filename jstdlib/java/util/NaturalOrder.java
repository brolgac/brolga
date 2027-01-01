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
 *  Changed by the brolgac project: TeaVM's Comparator.NaturalOrder, moved out of the interface
 *  into a package-private class, because the JDK's Comparator has no such public member.
 */
package java.util;

import java.io.Serializable;

final class NaturalOrder implements Comparator<Object>, Serializable {
    private static final Comparator<Object> INSTANCE = new NaturalOrder();

    @Override
    @SuppressWarnings("unchecked")
    public int compare(Object o1, Object o2) {
        return ((Comparable<Object>) o1).compareTo(o2);
    }

    // compareTo of key on other. A key of one of these classes takes a call the compiler can copy
    // in, and the other key is cast as compareTo(Object) casts it (fixture TreeMapNaturalOrder).
    @SuppressWarnings("unchecked")
    static int between(Object key, Object other) {
        if (key instanceof Integer number) {
            return number.compareTo((Integer) other);
        }
        if (key instanceof String text) {
            return text.compareTo((String) other);
        }
        return ((Comparable<Object>) key).compareTo(other);
    }

    @SuppressWarnings("unchecked")
    static <T> Comparator<T> instance() {
        return (Comparator<T>) INSTANCE;
    }
}

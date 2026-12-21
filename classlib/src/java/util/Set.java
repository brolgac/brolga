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
 *  Changed by the brolgac project: renamed from TeaVM's TSet to java.util.Set,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.Objects;

public interface Set<E> extends Collection<E> {

    @SuppressWarnings("unchecked")
    static <E> Set<E> of() {
        return (Set<E>) TemplateCollections.NElementSet.EMPTY;
    }

    static <E> Set<E> of(E e) {
        return new TemplateCollections.NElementSet<>(e);
    }

    static <E> Set<E> of(E e1, E e2) {
        Objects.requireNonNull(e1);
        Objects.requireNonNull(e2);
        if (e1.equals(e2)) {
            throw new IllegalArgumentException("duplicate element: " + e1);
        }
        return new TemplateCollections.TwoElementsSet<>(e1, e2);
    }

    static <E> Set<E> of(E e1, E e2, E e3) {
        return new TemplateCollections.NElementSet<>(e1, e2, e3);
    }

    static <E> Set<E> of(E e1, E e2, E e3, E e4) {
        return new TemplateCollections.NElementSet<>(e1, e2, e3, e4);
    }

    static <E> Set<E> of(E e1, E e2, E e3, E e4, E e5) {
        return new TemplateCollections.NElementSet<>(e1, e2, e3, e4, e5);
    }

    static <E> Set<E> of(E e1, E e2, E e3, E e4, E e5, E e6) {
        return new TemplateCollections.NElementSet<>(e1, e2, e3, e4, e5, e6);
    }

    static <E> Set<E> of(E e1, E e2, E e3, E e4, E e5, E e6, E e7) {
        return new TemplateCollections.NElementSet<>(e1, e2, e3, e4, e5, e6, e7);
    }

    static <E> Set<E> of(E e1, E e2, E e3, E e4, E e5, E e6, E e7, E e8) {
        return new TemplateCollections.NElementSet<>(e1, e2, e3, e4, e5, e6, e7, e8);
    }

    static <E> Set<E> of(E e1, E e2, E e3, E e4, E e5, E e6, E e7, E e8, E e9) {
        return new TemplateCollections.NElementSet<>(e1, e2, e3, e4, e5, e6, e7, e8, e9);
    }

    static <E> Set<E> of(E e1, E e2, E e3, E e4, E e5, E e6, E e7, E e8, E e9, E e10) {
        return new TemplateCollections.NElementSet<>(e1, e2, e3, e4, e5, e6, e7, e8, e9, e10);
    }

    @SafeVarargs
    @SuppressWarnings("varargs")
    static <E> Set<E> of(E... elements) {
        return new TemplateCollections.NElementSet<>(elements);
    }

    @SuppressWarnings("unchecked")
    static <E> Set<E> copyOf(Collection<? extends E> collection) {
        if (collection instanceof TemplateCollections.ValueBased && collection instanceof Set) {
            return (Set<E>) collection;
        }
        if (collection.isEmpty()) {
            return of();
        }
        return new TemplateCollections.NElementSet<>(collection);
    }
}

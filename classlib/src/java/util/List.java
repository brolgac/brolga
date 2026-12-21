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
 *  Changed by the brolgac project: renamed from TeaVM's TList to java.util.List,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.Objects;
import java.util.function.UnaryOperator;

public interface List<E> extends SequencedCollection<E> {
    boolean addAll(int index, Collection<? extends E> c);

    E get(int index);

    E set(int index, E element);

    void add(int index, E element);

    E remove(int index);

    int indexOf(Object o);

    int lastIndexOf(Object o);

    ListIterator<E> listIterator();

    ListIterator<E> listIterator(int index);

    List<E> subList(int fromIndex, int toIndex);

    default void replaceAll(UnaryOperator<E> operator) {
        Objects.requireNonNull(operator);
        ListIterator<E> iter = listIterator();
        while (iter.hasNext()) {
            iter.set(operator.apply(iter.next()));
        }
    }

    /** Sorts a copy, then writes it back through a list iterator, as the documentation describes. */
    @SuppressWarnings("unchecked")
    default void sort(Comparator<? super E> c) {
        E[] array = (E[]) toArray();
        Arrays.sort(array, c);
        ListIterator<E> it = listIterator();
        for (E e : array) {
            it.next();
            it.set(e);
        }
    }

    @Override
    default void addFirst(E e) {
        add(0, e);
    }

    @Override
    default void addLast(E e) {
        add(e);
    }

    @Override
    default E getFirst() {
        if (isEmpty()) {
            throw new NoSuchElementException();
        }
        return get(0);
    }

    @Override
    default E getLast() {
        if (isEmpty()) {
            throw new NoSuchElementException();
        }
        return get(this.size() - 1);
    }

    @Override
    default E removeFirst() {
        if (isEmpty()) {
            throw new NoSuchElementException();
        }
        return remove(0);
    }

    @Override
    default E removeLast() {
        if (isEmpty()) {
            throw new NoSuchElementException();
        }
        return remove(this.size() - 1);
    }

    @Override
    default List<E> reversed() {
        return this instanceof RandomAccess ? new ReversedList.RandomAccess<>(this)
                : new ReversedList<>(this);
    }

    @SuppressWarnings("unchecked")
    static <E> List<E> of() {
        return (List<E>) TemplateCollections.ImmutableArrayList.EMPTY;
    }

    static <E> List<E> of(E e) {
        return new TemplateCollections.ImmutableArrayList<>(Objects.requireNonNull(e));
    }

    static <E> List<E> of(E e1, E e2) {
        Objects.requireNonNull(e1);
        Objects.requireNonNull(e2);
        return new TemplateCollections.TwoElementsList<>(e1, e2);
    }

    static <E> List<E> of(E e1, E e2, E e3) {
        Objects.requireNonNull(e1);
        Objects.requireNonNull(e2);
        Objects.requireNonNull(e3);
        return new TemplateCollections.ImmutableArrayList<>(e1, e2, e3);
    }

    static <E> List<E> of(E e1, E e2, E e3, E e4) {
        Objects.requireNonNull(e1);
        Objects.requireNonNull(e2);
        Objects.requireNonNull(e3);
        Objects.requireNonNull(e4);
        return new TemplateCollections.ImmutableArrayList<>(e1, e2, e3, e4);
    }

    static <E> List<E> of(E e1, E e2, E e3, E e4, E e5) {
        Objects.requireNonNull(e1);
        Objects.requireNonNull(e2);
        Objects.requireNonNull(e3);
        Objects.requireNonNull(e4);
        Objects.requireNonNull(e5);
        return new TemplateCollections.ImmutableArrayList<>(e1, e2, e3, e4, e5);
    }

    static <E> List<E> of(E e1, E e2, E e3, E e4, E e5, E e6) {
        Objects.requireNonNull(e1);
        Objects.requireNonNull(e2);
        Objects.requireNonNull(e3);
        Objects.requireNonNull(e4);
        Objects.requireNonNull(e5);
        Objects.requireNonNull(e6);
        return new TemplateCollections.ImmutableArrayList<>(e1, e2, e3, e4, e5, e6);
    }

    static <E> List<E> of(E e1, E e2, E e3, E e4, E e5, E e6, E e7) {
        Objects.requireNonNull(e1);
        Objects.requireNonNull(e2);
        Objects.requireNonNull(e3);
        Objects.requireNonNull(e4);
        Objects.requireNonNull(e5);
        Objects.requireNonNull(e6);
        Objects.requireNonNull(e7);
        return new TemplateCollections.ImmutableArrayList<>(e1, e2, e3, e4, e5, e6, e7);
    }

    static <E> List<E> of(E e1, E e2, E e3, E e4, E e5, E e6, E e7, E e8) {
        Objects.requireNonNull(e1);
        Objects.requireNonNull(e2);
        Objects.requireNonNull(e3);
        Objects.requireNonNull(e4);
        Objects.requireNonNull(e5);
        Objects.requireNonNull(e6);
        Objects.requireNonNull(e7);
        Objects.requireNonNull(e8);
        return new TemplateCollections.ImmutableArrayList<>(e1, e2, e3, e4, e5, e6, e7, e8);
    }

    static <E> List<E> of(E e1, E e2, E e3, E e4, E e5, E e6, E e7, E e8, E e9) {
        Objects.requireNonNull(e1);
        Objects.requireNonNull(e2);
        Objects.requireNonNull(e3);
        Objects.requireNonNull(e4);
        Objects.requireNonNull(e5);
        Objects.requireNonNull(e6);
        Objects.requireNonNull(e7);
        Objects.requireNonNull(e8);
        Objects.requireNonNull(e9);
        return new TemplateCollections.ImmutableArrayList<>(e1, e2, e3, e4, e5, e6, e7, e8, e9);
    }

    static <E> List<E> of(E e1, E e2, E e3, E e4, E e5, E e6, E e7, E e8, E e9, E e10) {
        Objects.requireNonNull(e1);
        Objects.requireNonNull(e2);
        Objects.requireNonNull(e3);
        Objects.requireNonNull(e4);
        Objects.requireNonNull(e5);
        Objects.requireNonNull(e6);
        Objects.requireNonNull(e7);
        Objects.requireNonNull(e8);
        Objects.requireNonNull(e9);
        Objects.requireNonNull(e10);
        return new TemplateCollections.ImmutableArrayList<>(e1, e2, e3, e4, e5, e6, e7, e8, e9, e10);
    }

    @SafeVarargs
    @SuppressWarnings("varargs")
    static <E> List<E> of(E... elements) {
        for (E element : elements) {
            Objects.requireNonNull(element);
        }
        return new TemplateCollections.ImmutableArrayList<>(elements.clone());
    }

    @SuppressWarnings("unchecked")
    static <E> List<E> copyOf(Collection<? extends E> collection) {
        if (collection instanceof TemplateCollections.ValueBased && collection instanceof List) {
            return (List<E>) collection;
        }
        if (collection.isEmpty()) {
            return of();
        }
        return new TemplateCollections.ImmutableArrayList<>(collection);
    }
}

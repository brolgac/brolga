/*
 *  Copyright 2023 ihromant.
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
 *  Changed by the brolgac project: renamed from TeaVM's TReversedList to java.util.ReversedList,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.function.Predicate;
import java.util.function.UnaryOperator;

class ReversedList<E> extends AbstractList<E> {
    private final List<E> base;

    ReversedList(List<E> base) {
        this.base = base;
    }

    @Override
    public E get(int index) {
        return base.get(size() - index - 1);
    }

    @Override
    public int size() {
        return base.size();
    }

    @Override
    public E set(int index, E element) {
        return base.set(size() - index - 1, element);
    }

    @Override
    public void add(int index, E element) {
        base.add(size() - index, element);
    }

    @Override
    public E remove(int index) {
        return base.remove(size() - index - 1);
    }

    @Override
    public void addFirst(E element) {
        base.addLast(element);
    }

    @Override
    public void addLast(E element) {
        base.addFirst(element);
    }

    @Override
    public E removeFirst() {
        return base.removeLast();
    }

    @Override
    public E removeLast() {
        return base.removeFirst();
    }

    @Override
    public boolean removeIf(Predicate<? super E> filter) {
        return base.removeIf(filter);
    }

    @Override
    public void replaceAll(UnaryOperator<E> operator) {
        base.replaceAll(operator);
    }

    @Override
    public E getFirst() {
        return base.getLast();
    }

    @Override
    public E getLast() {
        return base.getFirst();
    }

    @Override
    public Iterator<E> iterator() {
        ListIterator<E> lit = base.listIterator(size());
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return lit.hasPrevious();
            }

            @Override
            public E next() {
                return lit.previous();
            }

            @Override
            public void remove() {
                lit.remove();
            }
        };
    }

    @Override
    public ListIterator<E> listIterator() {
        return new ReversedListIterator<>(this, base.listIterator(base.size()));
    }

    @Override
    public ListIterator<E> listIterator(int idx) {
        return new ReversedListIterator<>(this, base.listIterator(base.size() - idx));
    }

    @Override
    public void clear() {
        base.clear();
    }

    @Override
    public boolean contains(Object o) {
        return base.contains(o);
    }

    @Override
    public List<E> reversed() {
        return base;
    }

    /** The JVM splits a reversed view in batches even when the list has random access. */
    @Override
    public Spliterator<E> spliterator() {
        return Spliterators.__jrtOver(this, __jrtCharacteristics(), null);
    }

    static class RandomAccess<E> extends ReversedList<E> implements java.util.RandomAccess {
        RandomAccess(List<E> base) {
            super(base);
        }
    }

    private static class ReversedListIterator<E> implements ListIterator<E> {
        private final List<E> list;
        private final ListIterator<E> lit;

        private ReversedListIterator(List<E> list, ListIterator<E> lit) {
            this.list = list;
            this.lit = lit;
        }

        @Override
        public boolean hasPrevious() {
            return lit.hasNext();
        }

        @Override
        public E previous() {
            return lit.next();
        }

        @Override
        public int nextIndex() {
            return list.size() - lit.previousIndex() - 1;
        }

        @Override
        public int previousIndex() {
            return list.size() - lit.nextIndex() - 1;
        }

        @Override
        public void set(E e) {
            lit.set(e);
        }

        @Override
        public void add(E e) {
            // The base iterator adds before its cursor, which is after this one's.
            lit.add(e);
            lit.previous();
        }

        @Override
        public boolean hasNext() {
            return lit.hasPrevious();
        }

        @Override
        public E next() {
            return lit.previous();
        }

        @Override
        public void remove() {
            lit.remove();
        }
    }
}

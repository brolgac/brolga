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
 *  Changed by the brolgac project: renamed from TeaVM's TSpliterators to java.util.Spliterators,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.function.Supplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;
import java.util.function.LongConsumer;

/*
 * The characteristics each factory reports, the bounds messages and late binding come from JVM
 * probes (fixture SpliteratorsAndStreamSupport):
 * - arrays add SIZED and SUBSIZED;
 * - an iterator with a size adds them unless CONCURRENT is given;
 * - an iterator without a size clears them;
 * - AbstractSpliterator adds SUBSIZED when SIZED is given.
 * No spliterator here splits: trySplit returns null, which the Spliterator contract allows.
 */
public final class Spliterators {
    private static final int SIZED_SUBSIZED = Spliterator.SIZED | Spliterator.SUBSIZED;

    private Spliterators() {
    }

    public static <T> Spliterator<T> emptySpliterator() {
        return new ArraySpliterator<>(new Object[0], 0, 0, 0);
    }

    public static Spliterator.OfInt emptyIntSpliterator() {
        return new IntArraySpliterator(new int[0], 0, 0, 0);
    }

    public static Spliterator.OfLong emptyLongSpliterator() {
        return new LongArraySpliterator(new long[0], 0, 0, 0);
    }

    public static Spliterator.OfDouble emptyDoubleSpliterator() {
        return new DoubleArraySpliterator(new double[0], 0, 0, 0);
    }

    public static <T> Spliterator<T> spliterator(Object[] array, int additionalCharacteristics) {
        return new ArraySpliterator<>(array, 0, array.length, additionalCharacteristics);
    }

    public static <T> Spliterator<T> spliterator(Object[] array, int fromIndex, int toIndex,
            int additionalCharacteristics) {
        checkRange(array.length, fromIndex, toIndex);
        return new ArraySpliterator<>(array, fromIndex, toIndex, additionalCharacteristics);
    }

    public static Spliterator.OfInt spliterator(int[] array, int additionalCharacteristics) {
        return new IntArraySpliterator(array, 0, array.length, additionalCharacteristics);
    }

    public static Spliterator.OfInt spliterator(int[] array, int fromIndex, int toIndex,
            int additionalCharacteristics) {
        checkRange(array.length, fromIndex, toIndex);
        return new IntArraySpliterator(array, fromIndex, toIndex, additionalCharacteristics);
    }

    public static Spliterator.OfLong spliterator(long[] array, int additionalCharacteristics) {
        return new LongArraySpliterator(array, 0, array.length, additionalCharacteristics);
    }

    public static Spliterator.OfLong spliterator(long[] array, int fromIndex, int toIndex,
            int additionalCharacteristics) {
        checkRange(array.length, fromIndex, toIndex);
        return new LongArraySpliterator(array, fromIndex, toIndex, additionalCharacteristics);
    }

    public static Spliterator.OfDouble spliterator(double[] array, int additionalCharacteristics) {
        return new DoubleArraySpliterator(array, 0, array.length, additionalCharacteristics);
    }

    public static Spliterator.OfDouble spliterator(double[] array, int fromIndex, int toIndex,
            int additionalCharacteristics) {
        checkRange(array.length, fromIndex, toIndex);
        return new DoubleArraySpliterator(array, fromIndex, toIndex, additionalCharacteristics);
    }

    /** Checks the requested half-open slice of an array. */
    private static void checkRange(int length, int fromIndex, int toIndex) {
        if (fromIndex < 0 || toIndex > length || fromIndex > toIndex) {
            throw invalidRange(fromIndex, toIndex);
        }
    }

    private static ArrayIndexOutOfBoundsException invalidRange(int fromIndex, int toIndex) {
        if (fromIndex > toIndex) {
            return new ArrayIndexOutOfBoundsException("origin(" + fromIndex + ") > fence(" + toIndex + ")");
        }
        return new ArrayIndexOutOfBoundsException(fromIndex < 0 ? fromIndex : toIndex);
    }

    /** Takes the collection's iterator and size when first traversed or sized. */
    public static <T> Spliterator<T> spliterator(Collection<? extends T> c, int characteristics) {
        return new IteratorSpliterator<>(Objects.requireNonNull(c), null, 0,
                sizedUnlessConcurrent(characteristics), null);
    }

    /**
     * A late-binding spliterator over c's iterator, reporting exactly these characteristics and,
     * when SORTED, this comparator.
     */
    static <T> Spliterator<T> __jrtOver(Collection<T> c, int characteristics, Comparator<? super T> comparator) {
        return new IteratorSpliterator<>(c, null, 0, characteristics, comparator);
    }

    /** Like __jrtOver, with an estimate that falls as tryAdvance hands out elements. */
    static <T> Spliterator<T> __jrtCountingDown(Collection<T> c, int characteristics) {
        IteratorSpliterator<T> s = new IteratorSpliterator<>(c, null, 0, characteristics, null);
        s.countsDown = true;
        return s;
    }

    /** Like __jrtCountingDown, over the iterator open gives in place of c's own. */
    static <T> Spliterator<T> __jrtCountingDown(Collection<T> c, int characteristics,
            Supplier<? extends Iterator<T>> open) {
        IteratorSpliterator<T> s = new IteratorSpliterator<>(c, null, 0, characteristics, null);
        s.countsDown = true;
        s.open = open;
        return s;
    }

    /**
     * An iterator that does not check for modification as it goes. Its spliterator calls check
     * after each tryAdvance and once after forEachRemaining, and takes its size from it.
     */
    interface CheckedAfterwards<T> extends Iterator<T> {
        void check();

        int size();
    }

    /** Over c's iterator like __jrtOver, and never splits. */
    static <T> Spliterator<T> __jrtWhole(Collection<T> c, int characteristics) {
        IteratorSpliterator<T> s = new IteratorSpliterator<>(c, null, 0, characteristics, null);
        s.splits = false;
        return s;
    }

    /** An iterator already taken, of unknown size, that never splits. */
    static <T> Spliterator<T> __jrtWhole(Iterator<T> iterator, int characteristics,
            Comparator<? super T> comparator) {
        IteratorSpliterator<T> s = new IteratorSpliterator<>(null, iterator, Long.MAX_VALUE, characteristics,
                comparator);
        s.splits = false;
        return s;
    }

    public static <T> Spliterator<T> spliterator(Iterator<? extends T> iterator, long size, int characteristics) {
        return new IteratorSpliterator<>(null, Objects.requireNonNull(iterator), size,
                sizedUnlessConcurrent(characteristics), null);
    }

    public static <T> Spliterator<T> spliteratorUnknownSize(Iterator<? extends T> iterator, int characteristics) {
        return new IteratorSpliterator<>(null, Objects.requireNonNull(iterator), Long.MAX_VALUE,
                characteristics & ~SIZED_SUBSIZED, null);
    }

    public static Spliterator.OfInt spliterator(PrimitiveIterator.OfInt iterator, long size, int characteristics) {
        return new IntIteratorSpliterator(Objects.requireNonNull(iterator),
                size, sizedUnlessConcurrent(characteristics));
    }

    public static Spliterator.OfInt spliteratorUnknownSize(PrimitiveIterator.OfInt iterator, int characteristics) {
        return new IntIteratorSpliterator(Objects.requireNonNull(iterator),
                Long.MAX_VALUE, characteristics & ~SIZED_SUBSIZED);
    }

    public static Spliterator.OfLong spliterator(PrimitiveIterator.OfLong iterator, long size, int characteristics) {
        return new LongIteratorSpliterator(Objects.requireNonNull(iterator),
                size, sizedUnlessConcurrent(characteristics));
    }

    public static Spliterator.OfLong spliteratorUnknownSize(PrimitiveIterator.OfLong iterator, int characteristics) {
        return new LongIteratorSpliterator(Objects.requireNonNull(iterator),
                Long.MAX_VALUE, characteristics & ~SIZED_SUBSIZED);
    }

    public static Spliterator.OfDouble spliterator(PrimitiveIterator.OfDouble iterator, long size,
            int characteristics) {
        return new DoubleIteratorSpliterator(Objects.requireNonNull(iterator), size,
                sizedUnlessConcurrent(characteristics));
    }

    public static Spliterator.OfDouble spliteratorUnknownSize(PrimitiveIterator.OfDouble iterator,
            int characteristics) {
        return new DoubleIteratorSpliterator(Objects.requireNonNull(iterator), Long.MAX_VALUE,
                characteristics & ~SIZED_SUBSIZED);
    }

    private static int sizedUnlessConcurrent(int characteristics) {
        return (characteristics & Spliterator.CONCURRENT) == 0 ? characteristics | SIZED_SUBSIZED : characteristics;
    }

    /** A SORTED spliterator over its source's natural order has a null comparator. */
    private static <T> Comparator<? super T> naturalComparator(int characteristics) {
        if ((characteristics & Spliterator.SORTED) == 0) {
            throw new IllegalStateException();
        }
        return null;
    }

    public static <T> Iterator<T> iterator(Spliterator<? extends T> spliterator) {
        Objects.requireNonNull(spliterator);
        return new Iterator<T>() {
            private boolean ready;
            private T next;

            @Override
            public boolean hasNext() {
                if (!ready) {
                    ready = spliterator.tryAdvance(e -> next = e);
                }
                return ready;
            }

            @Override
            public T next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                ready = false;
                T e = next;
                next = null;
                return e;
            }

            @Override
            public void forEachRemaining(Consumer<? super T> action) {
                Objects.requireNonNull(action);
                if (ready) {
                    action.accept(next());
                }
                spliterator.forEachRemaining(action);
            }
        };
    }

    public static PrimitiveIterator.OfInt iterator(Spliterator.OfInt spliterator) {
        Objects.requireNonNull(spliterator);
        return new PrimitiveIterator.OfInt() {
            private boolean ready;
            private int next;

            @Override
            public boolean hasNext() {
                if (!ready) {
                    ready = spliterator.tryAdvance((IntConsumer) e -> next = e);
                }
                return ready;
            }

            @Override
            public int nextInt() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                ready = false;
                return next;
            }

            @Override
            public void forEachRemaining(IntConsumer action) {
                Objects.requireNonNull(action);
                if (ready) {
                    action.accept(nextInt());
                }
                spliterator.forEachRemaining(action);
            }
        };
    }

    public static PrimitiveIterator.OfLong iterator(Spliterator.OfLong spliterator) {
        Objects.requireNonNull(spliterator);
        return new PrimitiveIterator.OfLong() {
            private boolean ready;
            private long next;

            @Override
            public boolean hasNext() {
                if (!ready) {
                    ready = spliterator.tryAdvance((LongConsumer) e -> next = e);
                }
                return ready;
            }

            @Override
            public long nextLong() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                ready = false;
                return next;
            }

            @Override
            public void forEachRemaining(LongConsumer action) {
                Objects.requireNonNull(action);
                if (ready) {
                    action.accept(nextLong());
                }
                spliterator.forEachRemaining(action);
            }
        };
    }

    public static PrimitiveIterator.OfDouble iterator(Spliterator.OfDouble spliterator) {
        Objects.requireNonNull(spliterator);
        return new PrimitiveIterator.OfDouble() {
            private boolean ready;
            private double next;

            @Override
            public boolean hasNext() {
                if (!ready) {
                    ready = spliterator.tryAdvance((DoubleConsumer) e -> next = e);
                }
                return ready;
            }

            @Override
            public double nextDouble() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                ready = false;
                return next;
            }

            @Override
            public void forEachRemaining(DoubleConsumer action) {
                Objects.requireNonNull(action);
                if (ready) {
                    action.accept(nextDouble());
                }
                spliterator.forEachRemaining(action);
            }
        };
    }

    private static final class ArraySpliterator<T> implements Spliterator<T> {
        private final Object[] array;
        private int index;
        private final int fence;
        private int characteristics;
        // The estimate of a part split off a source of unknown size, or -1 when the range tells.
        private long estimate = -1;

        ArraySpliterator(Object[] array, int index, int fence, int additionalCharacteristics) {
            this.array = array;
            this.index = index;
            this.fence = fence;
            this.characteristics = additionalCharacteristics | SIZED_SUBSIZED;
        }

        /** Makes this the part of a source of unknown size, which reports half its estimate. */
        void unsized(int sourceCharacteristics) {
            characteristics = sourceCharacteristics;
            estimate = Long.MAX_VALUE >>> 1;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean tryAdvance(Consumer<? super T> action) {
            Objects.requireNonNull(action);
            if (index >= fence) {
                return false;
            }
            action.accept((T) array[index++]);
            return true;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void forEachRemaining(Consumer<? super T> action) {
            Objects.requireNonNull(action);
            while (index < fence) {
                action.accept((T) array[index++]);
            }
        }

        @Override
        public Spliterator<T> trySplit() {
            int from = index;
            int mid = (from + fence) >>> 1;
            if (from >= mid) {
                return null;
            }
            index = mid;
            ArraySpliterator<T> part = new ArraySpliterator<>(array, from, mid, 0);
            part.characteristics = characteristics;
            if (estimate >= 0) {
                part.estimate = estimate >>> 1;
                estimate -= part.estimate;
            }
            return part;
        }

        @Override
        public long estimateSize() {
            return estimate >= 0 ? estimate : fence - index;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }

        @Override
        public Comparator<? super T> getComparator() {
            return naturalComparator(characteristics);
        }
    }

    private static final class IntArraySpliterator implements Spliterator.OfInt {
        private final int[] array;
        private int index;
        private final int fence;
        private int characteristics;
        // The estimate of a part split off a source of unknown size, or -1 when the range tells.
        private long estimate = -1;

        IntArraySpliterator(int[] array, int index, int fence, int additionalCharacteristics) {
            this.array = array;
            this.index = index;
            this.fence = fence;
            this.characteristics = additionalCharacteristics | SIZED_SUBSIZED;
        }

        /** Makes this the part of a source of unknown size, which reports half its estimate. */
        void unsized(int sourceCharacteristics) {
            characteristics = sourceCharacteristics;
            estimate = Long.MAX_VALUE >>> 1;
        }

        @Override
        public boolean tryAdvance(IntConsumer action) {
            Objects.requireNonNull(action);
            if (index >= fence) {
                return false;
            }
            action.accept(array[index++]);
            return true;
        }

        @Override
        public void forEachRemaining(IntConsumer action) {
            Objects.requireNonNull(action);
            while (index < fence) {
                action.accept(array[index++]);
            }
        }

        @Override
        public Spliterator.OfInt trySplit() {
            int from = index;
            int mid = (from + fence) >>> 1;
            if (from >= mid) {
                return null;
            }
            index = mid;
            IntArraySpliterator part = new IntArraySpliterator(array, from, mid, 0);
            part.characteristics = characteristics;
            if (estimate >= 0) {
                part.estimate = estimate >>> 1;
                estimate -= part.estimate;
            }
            return part;
        }

        @Override
        public long estimateSize() {
            return estimate >= 0 ? estimate : fence - index;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }

        @Override
        public Comparator<? super Integer> getComparator() {
            return naturalComparator(characteristics);
        }
    }

    private static final class LongArraySpliterator implements Spliterator.OfLong {
        private final long[] array;
        private int index;
        private final int fence;
        private int characteristics;
        // The estimate of a part split off a source of unknown size, or -1 when the range tells.
        private long estimate = -1;

        LongArraySpliterator(long[] array, int index, int fence, int additionalCharacteristics) {
            this.array = array;
            this.index = index;
            this.fence = fence;
            this.characteristics = additionalCharacteristics | SIZED_SUBSIZED;
        }

        /** Makes this the part of a source of unknown size, which reports half its estimate. */
        void unsized(int sourceCharacteristics) {
            characteristics = sourceCharacteristics;
            estimate = Long.MAX_VALUE >>> 1;
        }

        @Override
        public boolean tryAdvance(LongConsumer action) {
            Objects.requireNonNull(action);
            if (index >= fence) {
                return false;
            }
            action.accept(array[index++]);
            return true;
        }

        @Override
        public void forEachRemaining(LongConsumer action) {
            Objects.requireNonNull(action);
            while (index < fence) {
                action.accept(array[index++]);
            }
        }

        @Override
        public Spliterator.OfLong trySplit() {
            int from = index;
            int mid = (from + fence) >>> 1;
            if (from >= mid) {
                return null;
            }
            index = mid;
            LongArraySpliterator part = new LongArraySpliterator(array, from, mid, 0);
            part.characteristics = characteristics;
            if (estimate >= 0) {
                part.estimate = estimate >>> 1;
                estimate -= part.estimate;
            }
            return part;
        }

        @Override
        public long estimateSize() {
            return estimate >= 0 ? estimate : fence - index;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }

        @Override
        public Comparator<? super Long> getComparator() {
            return naturalComparator(characteristics);
        }
    }

    private static final class DoubleArraySpliterator implements Spliterator.OfDouble {
        private final double[] array;
        private int index;
        private final int fence;
        private int characteristics;
        // The estimate of a part split off a source of unknown size, or -1 when the range tells.
        private long estimate = -1;

        DoubleArraySpliterator(double[] array, int index, int fence, int additionalCharacteristics) {
            this.array = array;
            this.index = index;
            this.fence = fence;
            this.characteristics = additionalCharacteristics | SIZED_SUBSIZED;
        }

        /** Makes this the part of a source of unknown size, which reports half its estimate. */
        void unsized(int sourceCharacteristics) {
            characteristics = sourceCharacteristics;
            estimate = Long.MAX_VALUE >>> 1;
        }

        @Override
        public boolean tryAdvance(DoubleConsumer action) {
            Objects.requireNonNull(action);
            if (index >= fence) {
                return false;
            }
            action.accept(array[index++]);
            return true;
        }

        @Override
        public void forEachRemaining(DoubleConsumer action) {
            Objects.requireNonNull(action);
            while (index < fence) {
                action.accept(array[index++]);
            }
        }

        @Override
        public Spliterator.OfDouble trySplit() {
            int from = index;
            int mid = (from + fence) >>> 1;
            if (from >= mid) {
                return null;
            }
            index = mid;
            DoubleArraySpliterator part = new DoubleArraySpliterator(array, from, mid, 0);
            part.characteristics = characteristics;
            if (estimate >= 0) {
                part.estimate = estimate >>> 1;
                estimate -= part.estimate;
            }
            return part;
        }

        @Override
        public long estimateSize() {
            return estimate >= 0 ? estimate : fence - index;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }

        @Override
        public Comparator<? super Double> getComparator() {
            return naturalComparator(characteristics);
        }
    }

    /**
     * The elements of an iterator. The size is fixed, as on the JVM, where traversal does not
     * lower it. With a collection, the iterator and size are taken on first use.
     */
    private static final class IteratorSpliterator<T> implements Spliterator<T> {
        private final Collection<? extends T> collection;
        private Iterator<? extends T> iterator;
        private long size;
        private final int characteristics;
        private final Comparator<? super T> comparator;
        private int batch;
        boolean splits = true;
        boolean countsDown;
        Supplier<? extends Iterator<? extends T>> open;

        IteratorSpliterator(Collection<? extends T> collection, Iterator<? extends T> iterator, long size,
                int characteristics, Comparator<? super T> comparator) {
            this.collection = collection;
            this.iterator = iterator;
            this.size = size;
            this.characteristics = characteristics;
            this.comparator = comparator;
        }

        private Iterator<? extends T> bind() {
            if (iterator == null) {
                iterator = open == null ? collection.iterator() : open.get();
                size = iterator instanceof CheckedAfterwards<?> checked ? checked.size() : collection.size();
            }
            return iterator;
        }

        private static void check(Iterator<?> it) {
            if (it instanceof CheckedAfterwards<?> checked) {
                checked.check();
            }
        }

        @Override
        public boolean tryAdvance(Consumer<? super T> action) {
            Objects.requireNonNull(action);
            Iterator<? extends T> it = bind();
            if (!it.hasNext()) {
                return false;
            }
            if (countsDown) {
                size--;
            }
            action.accept(it.next());
            check(it);
            return true;
        }

        @Override
        public void forEachRemaining(Consumer<? super T> action) {
            Objects.requireNonNull(action);
            Iterator<? extends T> it = bind();
            it.forEachRemaining(action);
            check(it);
        }

        @Override
        @SuppressWarnings("unchecked")
        public Spliterator<T> trySplit() {
            if (!splits) {
                return null;
            }
            Iterator<? extends T> it = bind();
            if (size <= 1 || !it.hasNext()) {
                return null;
            }
            Object[] items = new Object[batchLength(batch, size)];
            int n = 0;
            do {
                items[n++] = it.next();
            } while (n < items.length && it.hasNext());
            batch = items.length;
            ArraySpliterator<T> part = new ArraySpliterator<>(items, 0, n, characteristics);
            if (size == Long.MAX_VALUE) {
                part.unsized(characteristics);
            } else {
                size -= n;
            }
            return part;
        }

        @Override
        public long estimateSize() {
            bind();
            return size;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }

        @Override
        public Comparator<? super T> getComparator() {
            naturalComparator(characteristics);
            return comparator;
        }
    }

    // A split takes this many more elements than the one before it.
    private static final int BATCH_STEP = 1024;

    private static int batchLength(int previous, long size) {
        int next = previous + BATCH_STEP;
        return size < next ? (int) size : next;
    }

    private static final class IntIteratorSpliterator implements Spliterator.OfInt {
        private final PrimitiveIterator.OfInt iterator;
        private long size;
        private int batch;
        private final int characteristics;

        IntIteratorSpliterator(PrimitiveIterator.OfInt iterator, long size, int characteristics) {
            this.iterator = iterator;
            this.size = size;
            this.characteristics = characteristics;
        }

        @Override
        public boolean tryAdvance(IntConsumer action) {
            Objects.requireNonNull(action);
            if (!iterator.hasNext()) {
                return false;
            }
            action.accept(iterator.nextInt());
            return true;
        }

        @Override
        public void forEachRemaining(IntConsumer action) {
            Objects.requireNonNull(action);
            iterator.forEachRemaining(action);
        }

        @Override
        public Spliterator.OfInt trySplit() {
            if (size <= 1) {
                return null;
            }
            IntPart part = new IntPart(batchLength(batch, size));
            while (part.n < part.items.length && tryAdvance((IntConsumer) part)) {
            }
            if (part.n == 0) {
                return null;
            }
            batch = part.items.length;
            IntArraySpliterator prefix = new IntArraySpliterator(part.items, 0, part.n, characteristics);
            if (size == Long.MAX_VALUE) {
                prefix.unsized(characteristics);
            } else {
                size -= part.n;
            }
            return prefix;
        }

        @Override
        public long estimateSize() {
            return size;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }

        @Override
        public Comparator<? super Integer> getComparator() {
            return naturalComparator(characteristics);
        }
    }

    private static final class LongIteratorSpliterator implements Spliterator.OfLong {
        private final PrimitiveIterator.OfLong iterator;
        private long size;
        private int batch;
        private final int characteristics;

        LongIteratorSpliterator(PrimitiveIterator.OfLong iterator, long size, int characteristics) {
            this.iterator = iterator;
            this.size = size;
            this.characteristics = characteristics;
        }

        @Override
        public boolean tryAdvance(LongConsumer action) {
            Objects.requireNonNull(action);
            if (!iterator.hasNext()) {
                return false;
            }
            action.accept(iterator.nextLong());
            return true;
        }

        @Override
        public void forEachRemaining(LongConsumer action) {
            Objects.requireNonNull(action);
            iterator.forEachRemaining(action);
        }

        @Override
        public Spliterator.OfLong trySplit() {
            if (size <= 1) {
                return null;
            }
            LongPart part = new LongPart(batchLength(batch, size));
            while (part.n < part.items.length && tryAdvance((LongConsumer) part)) {
            }
            if (part.n == 0) {
                return null;
            }
            batch = part.items.length;
            LongArraySpliterator prefix = new LongArraySpliterator(part.items, 0, part.n, characteristics);
            if (size == Long.MAX_VALUE) {
                prefix.unsized(characteristics);
            } else {
                size -= part.n;
            }
            return prefix;
        }

        @Override
        public long estimateSize() {
            return size;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }

        @Override
        public Comparator<? super Long> getComparator() {
            return naturalComparator(characteristics);
        }
    }

    private static final class DoubleIteratorSpliterator implements Spliterator.OfDouble {
        private final PrimitiveIterator.OfDouble iterator;
        private long size;
        private int batch;
        private final int characteristics;

        DoubleIteratorSpliterator(PrimitiveIterator.OfDouble iterator, long size, int characteristics) {
            this.iterator = iterator;
            this.size = size;
            this.characteristics = characteristics;
        }

        @Override
        public boolean tryAdvance(DoubleConsumer action) {
            Objects.requireNonNull(action);
            if (!iterator.hasNext()) {
                return false;
            }
            action.accept(iterator.nextDouble());
            return true;
        }

        @Override
        public void forEachRemaining(DoubleConsumer action) {
            Objects.requireNonNull(action);
            iterator.forEachRemaining(action);
        }

        @Override
        public Spliterator.OfDouble trySplit() {
            if (size <= 1) {
                return null;
            }
            DoublePart part = new DoublePart(batchLength(batch, size));
            while (part.n < part.items.length && tryAdvance((DoubleConsumer) part)) {
            }
            if (part.n == 0) {
                return null;
            }
            batch = part.items.length;
            DoubleArraySpliterator prefix = new DoubleArraySpliterator(part.items, 0, part.n, characteristics);
            if (size == Long.MAX_VALUE) {
                prefix.unsized(characteristics);
            } else {
                size -= part.n;
            }
            return prefix;
        }

        @Override
        public long estimateSize() {
            return size;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }

        @Override
        public Comparator<? super Double> getComparator() {
            return naturalComparator(characteristics);
        }
    }

    /** Collects one batch of a split. */
    private static final class IntPart implements IntConsumer {
        final int[] items;
        int n;

        IntPart(int length) {
            items = new int[length];
        }

        @Override
        public void accept(int value) {
            items[n++] = value;
        }
    }

    /** Collects one batch of a split. */
    private static final class LongPart implements LongConsumer {
        final long[] items;
        int n;

        LongPart(int length) {
            items = new long[length];
        }

        @Override
        public void accept(long value) {
            items[n++] = value;
        }
    }

    /** Collects one batch of a split. */
    private static final class DoublePart implements DoubleConsumer {
        final double[] items;
        int n;

        DoublePart(int length) {
            items = new double[length];
        }

        @Override
        public void accept(double value) {
            items[n++] = value;
        }
    }

    private static final class Part<T> implements Consumer<T> {
        final Object[] items;
        int n;

        Part(int length) {
            items = new Object[length];
        }

        @Override
        public void accept(T value) {
            items[n++] = value;
        }
    }

    /** A spliterator whose subclass writes tryAdvance. */
    public abstract static class AbstractSpliterator<T> implements Spliterator<T> {
        private long est;
        private int batch;
        private final int characteristics;

        protected AbstractSpliterator(long est, int additionalCharacteristics) {
            this.est = est;
            this.characteristics = withSubsized(additionalCharacteristics);
        }

        @Override
        public Spliterator<T> trySplit() {
            if (est <= 1) {
                return null;
            }
            Part<T> part = new Part<>(batchLength(batch, est));
            while (part.n < part.items.length && tryAdvance(part)) {
            }
            if (part.n == 0) {
                return null;
            }
            batch = part.items.length;
            ArraySpliterator<T> prefix = new ArraySpliterator<>(part.items, 0, part.n, characteristics);
            if (est == Long.MAX_VALUE) {
                prefix.unsized(characteristics);
            } else {
                est -= part.n;
            }
            return prefix;
        }

        @Override
        public long estimateSize() {
            return est;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }
    }

    public abstract static class AbstractIntSpliterator implements Spliterator.OfInt {
        private long est;
        private int batch;
        private final int characteristics;

        protected AbstractIntSpliterator(long est, int additionalCharacteristics) {
            this.est = est;
            this.characteristics = withSubsized(additionalCharacteristics);
        }

        @Override
        public Spliterator.OfInt trySplit() {
            if (est <= 1) {
                return null;
            }
            IntPart part = new IntPart(batchLength(batch, est));
            while (part.n < part.items.length && tryAdvance((IntConsumer) part)) {
            }
            if (part.n == 0) {
                return null;
            }
            batch = part.items.length;
            IntArraySpliterator prefix = new IntArraySpliterator(part.items, 0, part.n, characteristics);
            if (est == Long.MAX_VALUE) {
                prefix.unsized(characteristics);
            } else {
                est -= part.n;
            }
            return prefix;
        }

        @Override
        public long estimateSize() {
            return est;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }
    }

    public abstract static class AbstractLongSpliterator implements Spliterator.OfLong {
        private long est;
        private int batch;
        private final int characteristics;

        protected AbstractLongSpliterator(long est, int additionalCharacteristics) {
            this.est = est;
            this.characteristics = withSubsized(additionalCharacteristics);
        }

        @Override
        public Spliterator.OfLong trySplit() {
            if (est <= 1) {
                return null;
            }
            LongPart part = new LongPart(batchLength(batch, est));
            while (part.n < part.items.length && tryAdvance((LongConsumer) part)) {
            }
            if (part.n == 0) {
                return null;
            }
            batch = part.items.length;
            LongArraySpliterator prefix = new LongArraySpliterator(part.items, 0, part.n, characteristics);
            if (est == Long.MAX_VALUE) {
                prefix.unsized(characteristics);
            } else {
                est -= part.n;
            }
            return prefix;
        }

        @Override
        public long estimateSize() {
            return est;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }
    }

    public abstract static class AbstractDoubleSpliterator implements Spliterator.OfDouble {
        private long est;
        private int batch;
        private final int characteristics;

        protected AbstractDoubleSpliterator(long est, int additionalCharacteristics) {
            this.est = est;
            this.characteristics = withSubsized(additionalCharacteristics);
        }

        @Override
        public Spliterator.OfDouble trySplit() {
            if (est <= 1) {
                return null;
            }
            DoublePart part = new DoublePart(batchLength(batch, est));
            while (part.n < part.items.length && tryAdvance((DoubleConsumer) part)) {
            }
            if (part.n == 0) {
                return null;
            }
            batch = part.items.length;
            DoubleArraySpliterator prefix = new DoubleArraySpliterator(part.items, 0, part.n, characteristics);
            if (est == Long.MAX_VALUE) {
                prefix.unsized(characteristics);
            } else {
                est -= part.n;
            }
            return prefix;
        }

        @Override
        public long estimateSize() {
            return est;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }
    }

    private static int withSubsized(int characteristics) {
        return (characteristics & Spliterator.SIZED) != 0 ? characteristics | Spliterator.SUBSIZED : characteristics;
    }
}

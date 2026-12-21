package java.util.stream;

import java.util.Comparator;
import java.util.Objects;
import java.util.Spliterator;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoublePredicate;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;
import java.util.function.LongConsumer;
import java.util.function.LongPredicate;
import java.util.function.Predicate;

/**
 * The spliterators behind the stream interfaces' default {@code dropWhile}: the source's elements
 * from the first one the predicate rejects.
 */
final class Dropping {
    private Dropping() {
    }

    static final class OfRef<T> implements Spliterator<T>, Consumer<T> {
        private final Spliterator<T> source;
        private final Predicate<? super T> predicate;
        private boolean dropping = true;
        private T held;

        OfRef(Spliterator<T> source, Predicate<? super T> predicate) {
            this.source = source;
            this.predicate = predicate;
        }

        @Override
        public void accept(T value) {
            held = value;
        }

        @Override
        public boolean tryAdvance(Consumer<? super T> action) {
            Objects.requireNonNull(action);
            while (source.tryAdvance(this)) {
                if (!dropping || !predicate.test(held)) {
                    dropping = false;
                    action.accept(held);
                    return true;
                }
            }
            return false;
        }

        @Override
        public Spliterator<T> trySplit() {
            return null;
        }

        @Override
        public long estimateSize() {
            return source.estimateSize();
        }

        @Override
        public int characteristics() {
            return source.characteristics() & ~(Spliterator.SIZED | Spliterator.SUBSIZED);
        }

        @Override
        public Comparator<? super T> getComparator() {
            return source.getComparator();
        }
    }

    static final class OfInt implements Spliterator.OfInt, IntConsumer {
        private final Spliterator.OfInt source;
        private final IntPredicate predicate;
        private boolean dropping = true;
        private int held;

        OfInt(Spliterator.OfInt source, IntPredicate predicate) {
            this.source = source;
            this.predicate = predicate;
        }

        @Override
        public void accept(int value) {
            held = value;
        }

        @Override
        public boolean tryAdvance(IntConsumer action) {
            Objects.requireNonNull(action);
            while (source.tryAdvance(this)) {
                if (!dropping || !predicate.test(held)) {
                    dropping = false;
                    action.accept(held);
                    return true;
                }
            }
            return false;
        }

        @Override
        public Spliterator.OfInt trySplit() {
            return null;
        }

        @Override
        public long estimateSize() {
            return source.estimateSize();
        }

        @Override
        public int characteristics() {
            return source.characteristics() & ~(Spliterator.SIZED | Spliterator.SUBSIZED);
        }

        @Override
        public Comparator<? super Integer> getComparator() {
            return source.getComparator();
        }
    }

    static final class OfLong implements Spliterator.OfLong, LongConsumer {
        private final Spliterator.OfLong source;
        private final LongPredicate predicate;
        private boolean dropping = true;
        private long held;

        OfLong(Spliterator.OfLong source, LongPredicate predicate) {
            this.source = source;
            this.predicate = predicate;
        }

        @Override
        public void accept(long value) {
            held = value;
        }

        @Override
        public boolean tryAdvance(LongConsumer action) {
            Objects.requireNonNull(action);
            while (source.tryAdvance(this)) {
                if (!dropping || !predicate.test(held)) {
                    dropping = false;
                    action.accept(held);
                    return true;
                }
            }
            return false;
        }

        @Override
        public Spliterator.OfLong trySplit() {
            return null;
        }

        @Override
        public long estimateSize() {
            return source.estimateSize();
        }

        @Override
        public int characteristics() {
            return source.characteristics() & ~(Spliterator.SIZED | Spliterator.SUBSIZED);
        }

        @Override
        public Comparator<? super Long> getComparator() {
            return source.getComparator();
        }
    }

    static final class OfDouble implements Spliterator.OfDouble, DoubleConsumer {
        private final Spliterator.OfDouble source;
        private final DoublePredicate predicate;
        private boolean dropping = true;
        private double held;

        OfDouble(Spliterator.OfDouble source, DoublePredicate predicate) {
            this.source = source;
            this.predicate = predicate;
        }

        @Override
        public void accept(double value) {
            held = value;
        }

        @Override
        public boolean tryAdvance(DoubleConsumer action) {
            Objects.requireNonNull(action);
            while (source.tryAdvance(this)) {
                if (!dropping || !predicate.test(held)) {
                    dropping = false;
                    action.accept(held);
                    return true;
                }
            }
            return false;
        }

        @Override
        public Spliterator.OfDouble trySplit() {
            return null;
        }

        @Override
        public long estimateSize() {
            return source.estimateSize();
        }

        @Override
        public int characteristics() {
            return source.characteristics() & ~(Spliterator.SIZED | Spliterator.SUBSIZED);
        }

        @Override
        public Comparator<? super Double> getComparator() {
            return source.getComparator();
        }
    }
}

package java.util.stream;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Spliterator;
import java.util.TemplateCollections;
import java.util.function.ToDoubleFunction;
import java.util.function.ToLongFunction;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * One stage of an object stream. Building a pipeline only links stages. The terminal operation
 * builds one Receiver per stage, from the last stage back to the source, and the source pushes
 * each element through all of them before reading the next.
 */
abstract class ObjPipe<T> extends Pipe implements Stream<T> {
    /** A source. */
    ObjPipe() {
    }

    /** A stage that reads upstream. */
    ObjPipe(Pipe upstream) {
        super(upstream);
    }

    /** Feeds every element to r until a take returns false, then calls r.done() once. */
    abstract void push(Receiver<? super T> r);

    /**
     * Like push for a downstream that takes no element, as after limit(0): sources read nothing,
     * but a barrier such as sorted still reads its whole upstream, as on the JVM.
     */
    abstract void pushNone(Receiver<? super T> r);

    /** A cursor that feeds r one source element per step. The source binds at the first step. */
    abstract Cursor cursor(Receiver<? super T> r);

    // Intermediate operations

    @Override
    public Stream<T> filter(Predicate<? super T> predicate) {
        Objects.requireNonNull(predicate);
        link();
        return new ObjStages.Filter<>(this, predicate);
    }

    @Override
    public <R> Stream<R> map(Function<? super T, ? extends R> mapper) {
        Objects.requireNonNull(mapper);
        link();
        return new ObjStages.Map<>(this, mapper);
    }

    @Override
    public IntStream mapToInt(ToIntFunction<? super T> mapper) {
        Objects.requireNonNull(mapper);
        link();
        return new IntStages.MapFromObj<>(this, mapper);
    }

    @Override
    public LongStream mapToLong(ToLongFunction<? super T> mapper) {
        Objects.requireNonNull(mapper);
        link();
        return new LongStages.MapFromObj<>(this, mapper);
    }

    @Override
    public DoubleStream mapToDouble(ToDoubleFunction<? super T> mapper) {
        Objects.requireNonNull(mapper);
        link();
        return new DoubleStages.MapFromObj<>(this, mapper);
    }

    @Override
    public <R> Stream<R> flatMap(Function<? super T, ? extends Stream<? extends R>> mapper) {
        Objects.requireNonNull(mapper);
        link();
        return new ObjStages.FlatMap<>(this, mapper);
    }

    @Override
    public IntStream flatMapToInt(Function<? super T, ? extends IntStream> mapper) {
        Objects.requireNonNull(mapper);
        link();
        return new IntStages.FlatMapFromObj<>(this, mapper);
    }

    @Override
    public LongStream flatMapToLong(Function<? super T, ? extends LongStream> mapper) {
        Objects.requireNonNull(mapper);
        link();
        return new LongStages.FlatMapFromObj<>(this, mapper);
    }

    @Override
    public DoubleStream flatMapToDouble(Function<? super T, ? extends DoubleStream> mapper) {
        Objects.requireNonNull(mapper);
        link();
        return new DoubleStages.FlatMapFromObj<>(this, mapper);
    }

    @Override
    public Stream<T> distinct() {
        link();
        return new ObjStages.Distinct<>(this);
    }

    @Override
    public Stream<T> sorted() {
        link();
        return new ObjStages.Sorted<>(this, null);
    }

    @Override
    public Stream<T> sorted(Comparator<? super T> comparator) {
        Objects.requireNonNull(comparator);
        link();
        return new ObjStages.Sorted<>(this, comparator);
    }

    @Override
    public Stream<T> peek(Consumer<? super T> action) {
        Objects.requireNonNull(action);
        link();
        return new ObjStages.Peek<>(this, action);
    }

    @Override
    public Stream<T> limit(long maxSize) {
        linkLimit(maxSize);
        return new ObjStages.Limit<>(this, maxSize);
    }

    @Override
    public Stream<T> skip(long n) {
        linkSkip(n);
        return new ObjStages.Skip<>(this, n);
    }

    @Override
    public Stream<T> takeWhile(Predicate<? super T> predicate) {
        Objects.requireNonNull(predicate);
        link();
        state.shortCircuit = true;
        return new ObjStages.TakeWhile<>(this, predicate);
    }

    @Override
    public Stream<T> dropWhile(Predicate<? super T> predicate) {
        Objects.requireNonNull(predicate);
        link();
        return new ObjStages.DropWhile<>(this, predicate);
    }

    // BaseStream

    /** Sets the flag isParallel() reports. Pipelines always run sequentially, which the API allows. */
    @Override
    public Stream<T> parallel() {
        state.parallel = true;
        return this;
    }

    @Override
    public Stream<T> sequential() {
        state.parallel = false;
        return this;
    }

    @Override
    public Stream<T> unordered() {
        unorder();
        return this;
    }

    @Override
    public Stream<T> onClose(Runnable closeHandler) {
        addCloseHandler(closeHandler);
        return this;
    }

    @Override
    public Iterator<T> iterator() {
        linkTerminal();
        Queue<T> queue = new Queue<>();
        return new PipeIterator<>(cursor(queue), queue);
    }

    @Override
    public Spliterator<T> spliterator() {
        linkTerminal();
        Queue<T> queue = new Queue<>();
        Cursor cursor = cursor(queue);
        Report report = new Report();
        return new Spliterator<T>() {
            private boolean exhausted;

            @Override
            public boolean tryAdvance(Consumer<? super T> action) {
                Objects.requireNonNull(action);
                report.start();
                while (queue.isEmpty()) {
                    if (exhausted) {
                        return false;
                    }
                    exhausted = !cursor.step();
                }
                report.taken();
                action.accept(queue.poll());
                return true;
            }

            @Override
            public Spliterator<T> trySplit() {
                return null;
            }

            @Override
            public long estimateSize() {
                return report.estimate();
            }

            @Override
            public int characteristics() {
                return report.characteristics();
            }

            @Override
            @SuppressWarnings("unchecked")
            public Comparator<? super T> getComparator() {
                return (Comparator<? super T>) report.comparator();
            }
        };
    }

    // Terminal operations

    @Override
    public void forEach(Consumer<? super T> action) {
        link();
        Objects.requireNonNull(action);
        requireSourceOpen();
        push(new Each<>(action));
    }

    @Override
    public void forEachOrdered(Consumer<? super T> action) {
        forEach(action);
    }

    @Override
    public Object[] toArray() {
        linkTerminal();
        return gather();
    }

    @Override
    @SuppressWarnings("SuspiciousSystemArraycopy")
    public <A> A[] toArray(IntFunction<A[]> generator) {
        Objects.requireNonNull(generator);
        linkTerminal();
        Object[] items = gather();
        A[] out = generator.apply(items.length);
        if (out.length != items.length) {
            throw new IllegalStateException(
                    "Begin size " + items.length + " is not equal to fixed size " + out.length);
        }
        System.arraycopy(items, 0, out, 0, items.length);
        return out;
    }

    @Override
    public List<T> toList() {
        linkTerminal();
        return new TemplateCollections.ListAllowingNulls<>(gather());
    }

    /** Every element, in an array of exactly that length. */
    private Object[] gather() {
        Gather<T> g = new Gather<>(knownSize());
        push(g);
        return g.result();
    }

    @Override
    public T reduce(T identity, BinaryOperator<T> accumulator) {
        Objects.requireNonNull(accumulator);
        linkTerminal();
        Fold<T, T> f = new Fold<>(identity, accumulator);
        push(f);
        return f.result;
    }

    @Override
    public Optional<T> reduce(BinaryOperator<T> accumulator) {
        Objects.requireNonNull(accumulator);
        linkTerminal();
        Reduce<T> r = new Reduce<>(accumulator);
        push(r);
        return r.seen ? Optional.of(r.result) : Optional.empty();
    }

    @Override
    public <U> U reduce(U identity, BiFunction<U, ? super T, U> accumulator, BinaryOperator<U> combiner) {
        Objects.requireNonNull(accumulator);
        Objects.requireNonNull(combiner);
        linkTerminal();
        Fold<T, U> f = new Fold<>(identity, accumulator);
        push(f);
        return f.result;
    }

    @Override
    public <R> R collect(Supplier<R> supplier, BiConsumer<R, ? super T> accumulator, BiConsumer<R, R> combiner) {
        Objects.requireNonNull(supplier);
        Objects.requireNonNull(accumulator);
        Objects.requireNonNull(combiner);
        linkTerminal();
        Collect<T, R> c = new Collect<>(supplier.get(), accumulator);
        push(c);
        return c.container;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <R, A> R collect(Collector<? super T, A, R> collector) {
        Objects.requireNonNull(collector);
        linkTerminal();
        Collect<T, A> c = new Collect<>(collector.supplier().get(), collector.accumulator());
        push(c);
        if (collector.characteristics().contains(Collector.Characteristics.IDENTITY_FINISH)) {
            return (R) c.container;
        }
        return collector.finisher().apply(c.container);
    }

    @Override
    public Optional<T> min(Comparator<? super T> comparator) {
        Objects.requireNonNull(comparator);
        return reduce((a, b) -> comparator.compare(a, b) <= 0 ? a : b);
    }

    @Override
    public Optional<T> max(Comparator<? super T> comparator) {
        Objects.requireNonNull(comparator);
        return reduce((a, b) -> comparator.compare(a, b) >= 0 ? a : b);
    }

    /** Does not traverse when the size is known, so peek and map do not run, as on the JVM. */
    @Override
    public long count() {
        linkTerminal();
        long size = knownSize();
        if (size >= 0) {
            return size;
        }
        Count<T> c = new Count<>();
        push(c);
        return c.n;
    }

    @Override
    public boolean anyMatch(Predicate<? super T> predicate) {
        return match(predicate, true, true);
    }

    @Override
    public boolean allMatch(Predicate<? super T> predicate) {
        return match(predicate, false, false);
    }

    @Override
    public boolean noneMatch(Predicate<? super T> predicate) {
        return !match(predicate, true, true);
    }

    /** Stops at the first element whose test is {@code stopOn}, and returns {@code result} then. */
    private boolean match(Predicate<? super T> predicate, boolean stopOn, boolean result) {
        Objects.requireNonNull(predicate);
        linkTerminal();
        state.shortCircuit = true;
        Match<T> m = new Match<>(predicate, stopOn);
        push(m);
        return m.stopped == result;
    }

    @Override
    public Optional<T> findFirst() {
        linkTerminal();
        state.shortCircuit = true;
        First<T> f = new First<>();
        push(f);
        return f.found ? Optional.of(f.item) : Optional.empty();
    }

    @Override
    public Optional<T> findAny() {
        return findFirst();
    }

    // Terminal receivers

    private static final class Each<T> implements Receiver<T> {
        private final Consumer<? super T> action;

        Each(Consumer<? super T> action) {
            this.action = action;
        }

        @Override
        public boolean take(T item) {
            action.accept(item);
            return true;
        }

        @Override
        public void done() {
        }
    }

    static final class Gather<T> implements Receiver<T> {
        private Object[] items;
        private int n;

        Gather(long size) {
            items = new Object[size >= 0 && size < Integer.MAX_VALUE - 8 ? (int) size : 10];
        }

        @Override
        public boolean take(T item) {
            if (n == items.length) {
                items = Arrays.copyOf(items, n * 2 + 10);
            }
            items[n++] = item;
            return true;
        }

        @Override
        public void done() {
        }

        Object[] result() {
            return n == items.length ? items : Arrays.copyOf(items, n);
        }
    }

    private static final class Fold<T, U> implements Receiver<T> {
        private final BiFunction<U, ? super T, U> accumulator;
        U result;

        Fold(U identity, BiFunction<U, ? super T, U> accumulator) {
            this.result = identity;
            this.accumulator = accumulator;
        }

        @Override
        public boolean take(T item) {
            result = accumulator.apply(result, item);
            return true;
        }

        @Override
        public void done() {
        }
    }

    private static final class Reduce<T> implements Receiver<T> {
        private final BinaryOperator<T> accumulator;
        boolean seen;
        T result;

        Reduce(BinaryOperator<T> accumulator) {
            this.accumulator = accumulator;
        }

        @Override
        public boolean take(T item) {
            if (seen) {
                result = accumulator.apply(result, item);
            } else {
                seen = true;
                result = item;
            }
            return true;
        }

        @Override
        public void done() {
        }
    }

    private static final class Collect<T, R> implements Receiver<T> {
        private final BiConsumer<R, ? super T> accumulator;
        final R container;

        Collect(R container, BiConsumer<R, ? super T> accumulator) {
            this.container = container;
            this.accumulator = accumulator;
        }

        @Override
        public boolean take(T item) {
            accumulator.accept(container, item);
            return true;
        }

        @Override
        public void done() {
        }
    }

    private static final class Count<T> implements Receiver<T> {
        long n;

        @Override
        public boolean take(T item) {
            n++;
            return true;
        }

        @Override
        public void done() {
        }
    }

    private static final class Match<T> implements Receiver<T> {
        private final Predicate<? super T> predicate;
        private final boolean stopOn;
        boolean stopped;

        Match(Predicate<? super T> predicate, boolean stopOn) {
            this.predicate = predicate;
            this.stopOn = stopOn;
        }

        @Override
        public boolean take(T item) {
            if (predicate.test(item) == stopOn) {
                stopped = true;
                return false;
            }
            return true;
        }

        @Override
        public void done() {
        }
    }

    private static final class First<T> implements Receiver<T> {
        boolean found;
        T item;

        @Override
        public boolean take(T item) {
            found = true;
            this.item = item;
            return false;
        }

        @Override
        public void done() {
        }
    }

    /** Holds the elements one cursor step produced, for the iterator to hand out. */
    private static final class Queue<T> implements Receiver<T> {
        private Object[] items = new Object[4];
        private int head;
        private int size;

        @Override
        public boolean take(T item) {
            if (size == items.length) {
                Object[] grown = new Object[items.length * 2];
                for (int i = 0; i < size; i++) {
                    grown[i] = items[(head + i) % items.length];
                }
                items = grown;
                head = 0;
            }
            items[(head + size) % items.length] = item;
            size++;
            return true;
        }

        @Override
        public void done() {
        }

        boolean isEmpty() {
            return size == 0;
        }

        @SuppressWarnings("unchecked")
        T poll() {
            T item = (T) items[head];
            items[head] = null;
            head = (head + 1) % items.length;
            size--;
            return item;
        }
    }

    private static final class PipeIterator<T> implements Iterator<T> {
        private final Cursor cursor;
        private final Queue<T> queue;
        private boolean exhausted;

        PipeIterator(Cursor cursor, Queue<T> queue) {
            this.cursor = cursor;
            this.queue = queue;
        }

        @Override
        public boolean hasNext() {
            while (queue.isEmpty() && !exhausted) {
                exhausted = !cursor.step();
            }
            return !queue.isEmpty();
        }

        @Override
        public T next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            return queue.poll();
        }
    }
}

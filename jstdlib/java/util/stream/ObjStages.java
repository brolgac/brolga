package java.util.stream;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Spliterator;
import java.util.function.DoubleFunction;
import java.util.function.LongFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;

/** The intermediate stages of object streams. */
final class ObjStages {
    private ObjStages() {
    }

    /** A stage whose upstream is also an object stream. It only says how to wrap the next receiver. */
    abstract static class Stage<In, Out> extends ObjPipe<Out> {
        final ObjPipe<In> up;

        Stage(ObjPipe<In> up) {
            super(up);
            this.up = up;
        }

        /** The receiver this stage puts in front of r. */
        abstract Receiver<In> wrap(Receiver<? super Out> r);

        @Override
        void push(Receiver<? super Out> r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(Receiver<? super Out> r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(Receiver<? super Out> r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return -1;
        }
    }

    static final class Filter<T> extends Stage<T, T> {
        private final Predicate<? super T> predicate;

        Filter(ObjPipe<T> up, Predicate<? super T> predicate) {
            super(up);
            this.predicate = predicate;
        }

        @Override
        Receiver<T> wrap(Receiver<? super T> r) {
            return new Receiver<>() {
                @Override
                public boolean take(T item) {
                    return !predicate.test(item) || r.take(item);
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class Map<In, Out> extends Stage<In, Out> {
        private final Function<? super In, ? extends Out> mapper;

        Map(ObjPipe<In> up, Function<? super In, ? extends Out> mapper) {
            super(up);
            this.mapper = mapper;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & MAPPED;
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }

        @Override
        Receiver<In> wrap(Receiver<? super Out> r) {
            return new Receiver<>() {
                @Override
                public boolean take(In item) {
                    return r.take(mapper.apply(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class Peek<T> extends Stage<T, T> {
        private final Consumer<? super T> action;

        Peek(ObjPipe<T> up, Consumer<? super T> action) {
            super(up);
            this.action = action;
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }

        @Override
        Receiver<T> wrap(Receiver<? super T> r) {
            return new Receiver<>() {
                @Override
                public boolean take(T item) {
                    action.accept(item);
                    return r.take(item);
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    /** long to objects: mapToObj and boxed. The size carries through. */
    static final class MapFromLong<Out> extends ObjPipe<Out> {
        private final int keeps;
        private final LongPipe up;
        private final LongFunction<? extends Out> mapper;

        MapFromLong(LongPipe up, LongFunction<? extends Out> mapper, int keeps) {
            super(up);
            this.up = up;
            this.mapper = mapper;
            this.keeps = keeps;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & keeps;
        }

        private LongReceiver wrap(Receiver<? super Out> r) {
            return new LongReceiver() {
                @Override
                public boolean take(long item) {
                    return r.take(mapper.apply(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }

        @Override
        void push(Receiver<? super Out> r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(Receiver<? super Out> r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(Receiver<? super Out> r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }
    }

    /** double to objects: mapToObj and boxed. The size carries through. */
    static final class MapFromDouble<Out> extends ObjPipe<Out> {
        private final int keeps;
        private final DoublePipe up;
        private final DoubleFunction<? extends Out> mapper;

        MapFromDouble(DoublePipe up, DoubleFunction<? extends Out> mapper, int keeps) {
            super(up);
            this.up = up;
            this.mapper = mapper;
            this.keeps = keeps;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & keeps;
        }

        private DoubleReceiver wrap(Receiver<? super Out> r) {
            return new DoubleReceiver() {
                @Override
                public boolean take(double item) {
                    return r.take(mapper.apply(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }

        @Override
        void push(Receiver<? super Out> r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(Receiver<? super Out> r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(Receiver<? super Out> r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }
    }

    /**
     * Passes each element the first time it is seen, so it is not a barrier. Elements that arrive
     * reporting DISTINCT pass as they are, as on the JVM.
     */
    static final class Distinct<T> extends Stage<T, T> {
        Distinct(ObjPipe<T> up) {
            super(up);
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & (Spliterator.ORDERED | Spliterator.SORTED) | Spliterator.DISTINCT;
        }

        @Override
        @SuppressWarnings("unchecked")
        Receiver<T> wrap(Receiver<? super T> r) {
            if ((up.characteristics() & Spliterator.DISTINCT) != 0) {
                return (Receiver<T>) r;
            }
            HashSet<T> seen = new HashSet<>();
            return new Receiver<>() {
                @Override
                public boolean take(T item) {
                    return !seen.add(item) || r.take(item);
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    /** A barrier: it reads its whole upstream, then sorts stably and passes the elements on. */
    static final class Sorted<T> extends Stage<T, T> {
        private final Comparator<? super T> comparator;

        /** A null comparator means natural order. */
        Sorted(ObjPipe<T> up, Comparator<? super T> comparator) {
            super(up);
            this.comparator = comparator;
        }

        @Override
        int ownCharacteristics() {
            int kept = super.ownCharacteristics() & (Spliterator.DISTINCT | Spliterator.SUBSIZED);
            return kept | Spliterator.ORDERED | (comparator == null ? Spliterator.SORTED : 0);
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }

        @Override
        void pushNone(Receiver<? super T> r) {
            up.push(wrap(r));
        }

        @Override
        Receiver<T> wrap(Receiver<? super T> r) {
            return new Receiver<>() {
                private Object[] items = new Object[16];
                private int n;

                @Override
                public boolean take(T item) {
                    if (n == items.length) {
                        items = Arrays.copyOf(items, n * 2);
                    }
                    items[n++] = item;
                    return true;
                }

                @Override
                @SuppressWarnings("unchecked")
                public void done() {
                    T[] sorted = (T[]) items;
                    Arrays.sort(sorted, 0, n, comparator);
                    for (int i = 0; i < n && r.take(sorted[i]); i++) {
                    }
                    r.done();
                }
            };
        }
    }

    static final class Limit<T> extends Stage<T, T> {
        private final long max;

        Limit(ObjPipe<T> up, long max) {
            super(up);
            this.max = max;
        }

        @Override
        long knownSize() {
            return limitedSize(up.knownSize(), max);
        }

        /** limit(0) reads nothing from a source, though a barrier upstream still runs. */
        @Override
        void push(Receiver<? super T> r) {
            if (max == 0) {
                up.pushNone(wrap(r));
            } else {
                up.push(wrap(r));
            }
        }

        @Override
        Receiver<T> wrap(Receiver<? super T> r) {
            return new Receiver<>() {
                private long taken;

                @Override
                public boolean take(T item) {
                    if (taken == max) {
                        return false;
                    }
                    taken++;
                    return r.take(item) && taken < max;
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class Skip<T> extends Stage<T, T> {
        private final long n;

        Skip(ObjPipe<T> up, long n) {
            super(up);
            this.n = n;
        }

        @Override
        long knownSize() {
            return skippedSize(up.knownSize(), n);
        }

        @Override
        Receiver<T> wrap(Receiver<? super T> r) {
            return new Receiver<>() {
                private long skipped;

                @Override
                public boolean take(T item) {
                    if (skipped < n) {
                        skipped++;
                        return true;
                    }
                    return r.take(item);
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    /** Stops reading after the first element that fails the test. */
    static final class TakeWhile<T> extends Stage<T, T> {
        private final Predicate<? super T> predicate;

        TakeWhile(ObjPipe<T> up, Predicate<? super T> predicate) {
            super(up);
            this.predicate = predicate;
        }

        @Override
        Receiver<T> wrap(Receiver<? super T> r) {
            return new Receiver<>() {
                @Override
                public boolean take(T item) {
                    return predicate.test(item) && r.take(item);
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class DropWhile<T> extends Stage<T, T> {
        private final Predicate<? super T> predicate;

        DropWhile(ObjPipe<T> up, Predicate<? super T> predicate) {
            super(up);
            this.predicate = predicate;
        }

        @Override
        Receiver<T> wrap(Receiver<? super T> r) {
            return new Receiver<>() {
                private boolean dropping = true;

                @Override
                public boolean take(T item) {
                    if (dropping && predicate.test(item)) {
                        return true;
                    }
                    dropping = false;
                    return r.take(item);
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    /**
     * Reads each inner stream only as far as the downstream wants, then closes it. A null inner
     * stream counts as empty.
     */
    static final class FlatMap<In, Out> extends Stage<In, Out> {
        private final Function<? super In, ? extends Stream<? extends Out>> mapper;

        FlatMap(ObjPipe<In> up, Function<? super In, ? extends Stream<? extends Out>> mapper) {
            super(up);
            this.mapper = mapper;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & MAPPED;
        }

        @Override
        Receiver<In> wrap(Receiver<? super Out> r) {
            Forward<Out> forward = new Forward<>(r, state);
            return new Receiver<>() {
                @Override
                public boolean take(In item) {
                    Stream<? extends Out> inner = mapper.apply(item);
                    if (inner == null) {
                        return true;
                    }
                    try {
                        return feed(inner, forward);
                    } finally {
                        inner.close();
                    }
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    /** mapToObj and boxed: an object stage over an int stream. */
    static final class MapFromInt<Out> extends ObjPipe<Out> {
        private final int keeps;
        private final IntPipe up;
        private final IntFunction<? extends Out> mapper;

        MapFromInt(IntPipe up, IntFunction<? extends Out> mapper, int keeps) {
            super(up);
            this.up = up;
            this.mapper = mapper;
            this.keeps = keeps;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & keeps;
        }

        private IntReceiver wrap(Receiver<? super Out> r) {
            return new IntReceiver() {
                @Override
                public boolean take(int item) {
                    return r.take(mapper.apply(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }

        @Override
        void push(Receiver<? super Out> r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(Receiver<? super Out> r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(Receiver<? super Out> r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }
    }

    /** Passes elements of a nested stream on, without passing on its done(). */
    static final class Forward<T> implements Receiver<T> {
        private final Receiver<? super T> r;
        final PipeState reader;
        boolean stopped;

        /** reader is the state of the pipeline the elements are passed to. */
        Forward(Receiver<? super T> r, PipeState reader) {
            this.r = r;
            this.reader = reader;
        }

        @Override
        public boolean take(T item) {
            if (r.take(item)) {
                return true;
            }
            stopped = true;
            return false;
        }

        @Override
        public void done() {
        }
    }

    /** Runs a nested stream into forward as a terminal operation. Returns false if the downstream stopped. */
    static <T> boolean feed(Stream<? extends T> s, Forward<T> forward) {
        if (s instanceof ObjPipe<? extends T> pipe) {
            pipe.linkTerminal();
            pipe.readBy(forward.reader);
            pipe.push(forward);
        } else {
            Iterator<? extends T> it = s.iterator();
            while (it.hasNext() && forward.take(it.next())) {
            }
        }
        return !forward.stopped;
    }
}

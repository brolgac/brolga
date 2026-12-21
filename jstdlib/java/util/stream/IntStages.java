package java.util.stream;

import java.util.Arrays;
import java.util.HashSet;
import java.util.PrimitiveIterator;
import java.util.Spliterator;
import java.util.function.DoubleToIntFunction;
import java.util.function.LongToIntFunction;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;

/** The intermediate stages of int streams. Each works as its ObjStages namesake does. */
final class IntStages {
    private IntStages() {
    }

    /** A stage whose upstream is also an int stream. It only says how to wrap the next receiver. */
    abstract static class Stage extends IntPipe {
        final IntPipe up;

        Stage(IntPipe up) {
            super(up);
            this.up = up;
        }

        /** The receiver this stage puts in front of r. */
        abstract IntReceiver wrap(IntReceiver r);

        @Override
        void push(IntReceiver r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(IntReceiver r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(IntReceiver r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return -1;
        }
    }

    static final class Filter extends Stage {
        private final IntPredicate predicate;

        Filter(IntPipe up, IntPredicate predicate) {
            super(up);
            this.predicate = predicate;
        }

        @Override
        IntReceiver wrap(IntReceiver r) {
            return new IntReceiver() {
                @Override
                public boolean take(int item) {
                    return !predicate.test(item) || r.take(item);
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class Map extends Stage {
        private final IntUnaryOperator mapper;

        Map(IntPipe up, IntUnaryOperator mapper) {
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
        IntReceiver wrap(IntReceiver r) {
            return new IntReceiver() {
                @Override
                public boolean take(int item) {
                    return r.take(mapper.applyAsInt(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class Peek extends Stage {
        private final IntConsumer action;

        Peek(IntPipe up, IntConsumer action) {
            super(up);
            this.action = action;
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }

        @Override
        IntReceiver wrap(IntReceiver r) {
            return new IntReceiver() {
                @Override
                public boolean take(int item) {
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

    static final class Distinct extends Stage {
        Distinct(IntPipe up) {
            super(up);
        }

        /** Keeps only ORDERED, as the JVM does for primitive streams. */
        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & Spliterator.ORDERED;
        }

        @Override
        IntReceiver wrap(IntReceiver r) {
            if ((up.characteristics() & Spliterator.DISTINCT) != 0) {
                return r;
            }
            HashSet<Integer> seen = new HashSet<>();
            return new IntReceiver() {
                @Override
                public boolean take(int item) {
                    return !seen.add(item) || r.take(item);
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class Sorted extends Stage {
        Sorted(IntPipe up) {
            super(up);
        }

        @Override
        int ownCharacteristics() {
            int kept = super.ownCharacteristics() & (Spliterator.DISTINCT | Spliterator.SUBSIZED);
            return kept | Spliterator.ORDERED | Spliterator.SORTED;
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }

        @Override
        void pushNone(IntReceiver r) {
            up.push(wrap(r));
        }

        @Override
        IntReceiver wrap(IntReceiver r) {
            return new IntReceiver() {
                private int[] items = new int[16];
                private int n;

                @Override
                public boolean take(int item) {
                    if (n == items.length) {
                        items = Arrays.copyOf(items, n * 2);
                    }
                    items[n++] = item;
                    return true;
                }

                @Override
                public void done() {
                    Arrays.sort(items, 0, n);
                    for (int i = 0; i < n && r.take(items[i]); i++) {
                    }
                    r.done();
                }
            };
        }
    }

    static final class Limit extends Stage {
        private final long max;

        Limit(IntPipe up, long max) {
            super(up);
            this.max = max;
        }

        @Override
        long knownSize() {
            return limitedSize(up.knownSize(), max);
        }

        @Override
        void push(IntReceiver r) {
            if (max == 0) {
                up.pushNone(wrap(r));
            } else {
                up.push(wrap(r));
            }
        }

        @Override
        IntReceiver wrap(IntReceiver r) {
            return new IntReceiver() {
                private long taken;

                @Override
                public boolean take(int item) {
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

    static final class Skip extends Stage {
        private final long n;

        Skip(IntPipe up, long n) {
            super(up);
            this.n = n;
        }

        @Override
        long knownSize() {
            return skippedSize(up.knownSize(), n);
        }

        @Override
        IntReceiver wrap(IntReceiver r) {
            return new IntReceiver() {
                private long skipped;

                @Override
                public boolean take(int item) {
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

    static final class TakeWhile extends Stage {
        private final IntPredicate predicate;

        TakeWhile(IntPipe up, IntPredicate predicate) {
            super(up);
            this.predicate = predicate;
        }

        @Override
        IntReceiver wrap(IntReceiver r) {
            return new IntReceiver() {
                @Override
                public boolean take(int item) {
                    return predicate.test(item) && r.take(item);
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class DropWhile extends Stage {
        private final IntPredicate predicate;

        DropWhile(IntPipe up, IntPredicate predicate) {
            super(up);
            this.predicate = predicate;
        }

        @Override
        IntReceiver wrap(IntReceiver r) {
            return new IntReceiver() {
                private boolean dropping = true;

                @Override
                public boolean take(int item) {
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

    static final class FlatMap extends Stage {
        private final IntFunction<? extends IntStream> mapper;

        FlatMap(IntPipe up, IntFunction<? extends IntStream> mapper) {
            super(up);
            this.mapper = mapper;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & MAPPED;
        }

        @Override
        IntReceiver wrap(IntReceiver r) {
            Forward forward = new Forward(r, state);
            return new IntReceiver() {
                @Override
                public boolean take(int item) {
                    IntStream inner = mapper.apply(item);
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

    /** An int stage over an object stream. It only says how to wrap the next receiver. */
    abstract static class FromObj<In> extends IntPipe {
        final ObjPipe<In> up;

        FromObj(ObjPipe<In> up) {
            super(up);
            this.up = up;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & MAPPED;
        }

        abstract Receiver<In> wrap(IntReceiver r);

        @Override
        void push(IntReceiver r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(IntReceiver r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(IntReceiver r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return -1;
        }
    }

    static final class MapFromObj<In> extends FromObj<In> {
        private final ToIntFunction<? super In> mapper;

        MapFromObj(ObjPipe<In> up, ToIntFunction<? super In> mapper) {
            super(up);
            this.mapper = mapper;
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }

        @Override
        Receiver<In> wrap(IntReceiver r) {
            return new Receiver<>() {
                @Override
                public boolean take(In item) {
                    return r.take(mapper.applyAsInt(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class FlatMapFromObj<In> extends FromObj<In> {
        private final Function<? super In, ? extends IntStream> mapper;

        FlatMapFromObj(ObjPipe<In> up, Function<? super In, ? extends IntStream> mapper) {
            super(up);
            this.mapper = mapper;
        }

        @Override
        Receiver<In> wrap(IntReceiver r) {
            Forward forward = new Forward(r, state);
            return new Receiver<>() {
                @Override
                public boolean take(In item) {
                    IntStream inner = mapper.apply(item);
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

    /** Long to int: mapToInt. The size carries through. */
    static final class MapFromLong extends IntPipe {
        private final LongPipe up;
        private final LongToIntFunction mapper;

        MapFromLong(LongPipe up, LongToIntFunction mapper) {
            super(up);
            this.up = up;
            this.mapper = mapper;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & MAPPED;
        }

        private LongReceiver wrap(IntReceiver r) {
            return new LongReceiver() {
                @Override
                public boolean take(long item) {
                    return r.take(mapper.applyAsInt(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }

        @Override
        void push(IntReceiver r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(IntReceiver r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(IntReceiver r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }
    }

    /** Double to int: mapToInt. The size carries through. */
    static final class MapFromDouble extends IntPipe {
        private final DoublePipe up;
        private final DoubleToIntFunction mapper;

        MapFromDouble(DoublePipe up, DoubleToIntFunction mapper) {
            super(up);
            this.up = up;
            this.mapper = mapper;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & MAPPED;
        }

        private DoubleReceiver wrap(IntReceiver r) {
            return new DoubleReceiver() {
                @Override
                public boolean take(double item) {
                    return r.take(mapper.applyAsInt(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }

        @Override
        void push(IntReceiver r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(IntReceiver r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(IntReceiver r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }
    }

    /** Passes values of a nested stream on, without passing on its done(). */
    static final class Forward implements IntReceiver {
        private final IntReceiver r;
        final PipeState reader;
        boolean stopped;

        /** reader is the state of the pipeline the values are passed to. */
        Forward(IntReceiver r, PipeState reader) {
            this.r = r;
            this.reader = reader;
        }

        @Override
        public boolean take(int item) {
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
    static boolean feed(IntStream s, Forward forward) {
        if (s instanceof IntPipe pipe) {
            pipe.linkTerminal();
            pipe.readBy(forward.reader);
            pipe.push(forward);
        } else {
            PrimitiveIterator.OfInt it = s.iterator();
            while (it.hasNext() && forward.take(it.nextInt())) {
            }
        }
        return !forward.stopped;
    }
}

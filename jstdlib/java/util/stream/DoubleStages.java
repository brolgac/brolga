package java.util.stream;

import java.util.Arrays;
import java.util.HashSet;
import java.util.PrimitiveIterator;
import java.util.Spliterator;
import java.util.function.LongToDoubleFunction;
import java.util.function.IntToDoubleFunction;
import java.util.function.Function;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.DoublePredicate;
import java.util.function.DoubleUnaryOperator;
import java.util.function.ToDoubleFunction;

/** The intermediate stages of double streams. Each works as its ObjStages namesake does. */
final class DoubleStages {
    private DoubleStages() {
    }

    /** A stage whose upstream is also a double stream. It only says how to wrap the next receiver. */
    abstract static class Stage extends DoublePipe {
        final DoublePipe up;

        Stage(DoublePipe up) {
            super(up);
            this.up = up;
        }

        /** The receiver this stage puts in front of r. */
        abstract DoubleReceiver wrap(DoubleReceiver r);

        @Override
        void push(DoubleReceiver r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(DoubleReceiver r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(DoubleReceiver r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return -1;
        }
    }

    static final class Filter extends Stage {
        private final DoublePredicate predicate;

        Filter(DoublePipe up, DoublePredicate predicate) {
            super(up);
            this.predicate = predicate;
        }

        @Override
        DoubleReceiver wrap(DoubleReceiver r) {
            return new DoubleReceiver() {
                @Override
                public boolean take(double item) {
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
        private final DoubleUnaryOperator mapper;

        Map(DoublePipe up, DoubleUnaryOperator mapper) {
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
        DoubleReceiver wrap(DoubleReceiver r) {
            return new DoubleReceiver() {
                @Override
                public boolean take(double item) {
                    return r.take(mapper.applyAsDouble(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class Peek extends Stage {
        private final DoubleConsumer action;

        Peek(DoublePipe up, DoubleConsumer action) {
            super(up);
            this.action = action;
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }

        @Override
        DoubleReceiver wrap(DoubleReceiver r) {
            return new DoubleReceiver() {
                @Override
                public boolean take(double item) {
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
        Distinct(DoublePipe up) {
            super(up);
        }

        /** Keeps only ORDERED, as the JVM does for primitive streams. */
        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & Spliterator.ORDERED;
        }

        @Override
        DoubleReceiver wrap(DoubleReceiver r) {
            if ((up.characteristics() & Spliterator.DISTINCT) != 0) {
                return r;
            }
            HashSet<Double> seen = new HashSet<>();
            return new DoubleReceiver() {
                @Override
                public boolean take(double item) {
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
        Sorted(DoublePipe up) {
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
        void pushNone(DoubleReceiver r) {
            up.push(wrap(r));
        }

        @Override
        DoubleReceiver wrap(DoubleReceiver r) {
            return new DoubleReceiver() {
                private double[] items = new double[16];
                private int n;

                @Override
                public boolean take(double item) {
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

        Limit(DoublePipe up, long max) {
            super(up);
            this.max = max;
        }

        @Override
        long knownSize() {
            return limitedSize(up.knownSize(), max);
        }

        @Override
        void push(DoubleReceiver r) {
            if (max == 0) {
                up.pushNone(wrap(r));
            } else {
                up.push(wrap(r));
            }
        }

        @Override
        DoubleReceiver wrap(DoubleReceiver r) {
            return new DoubleReceiver() {
                private long taken;

                @Override
                public boolean take(double item) {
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

        Skip(DoublePipe up, long n) {
            super(up);
            this.n = n;
        }

        @Override
        long knownSize() {
            return skippedSize(up.knownSize(), n);
        }

        @Override
        DoubleReceiver wrap(DoubleReceiver r) {
            return new DoubleReceiver() {
                private long skipped;

                @Override
                public boolean take(double item) {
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
        private final DoublePredicate predicate;

        TakeWhile(DoublePipe up, DoublePredicate predicate) {
            super(up);
            this.predicate = predicate;
        }

        @Override
        DoubleReceiver wrap(DoubleReceiver r) {
            return new DoubleReceiver() {
                @Override
                public boolean take(double item) {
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
        private final DoublePredicate predicate;

        DropWhile(DoublePipe up, DoublePredicate predicate) {
            super(up);
            this.predicate = predicate;
        }

        @Override
        DoubleReceiver wrap(DoubleReceiver r) {
            return new DoubleReceiver() {
                private boolean dropping = true;

                @Override
                public boolean take(double item) {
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
        private final DoubleFunction<? extends DoubleStream> mapper;

        FlatMap(DoublePipe up, DoubleFunction<? extends DoubleStream> mapper) {
            super(up);
            this.mapper = mapper;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & MAPPED;
        }

        @Override
        DoubleReceiver wrap(DoubleReceiver r) {
            Forward forward = new Forward(r, state);
            return new DoubleReceiver() {
                @Override
                public boolean take(double item) {
                    DoubleStream inner = mapper.apply(item);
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

    /** A double stage over an object stream. It only says how to wrap the next receiver. */
    abstract static class FromObj<In> extends DoublePipe {
        final ObjPipe<In> up;

        FromObj(ObjPipe<In> up) {
            super(up);
            this.up = up;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & MAPPED;
        }

        abstract Receiver<In> wrap(DoubleReceiver r);

        @Override
        void push(DoubleReceiver r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(DoubleReceiver r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(DoubleReceiver r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return -1;
        }
    }

    static final class MapFromObj<In> extends FromObj<In> {
        private final ToDoubleFunction<? super In> mapper;

        MapFromObj(ObjPipe<In> up, ToDoubleFunction<? super In> mapper) {
            super(up);
            this.mapper = mapper;
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }

        @Override
        Receiver<In> wrap(DoubleReceiver r) {
            return new Receiver<>() {
                @Override
                public boolean take(In item) {
                    return r.take(mapper.applyAsDouble(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }
    }

    static final class FlatMapFromObj<In> extends FromObj<In> {
        private final Function<? super In, ? extends DoubleStream> mapper;

        FlatMapFromObj(ObjPipe<In> up, Function<? super In, ? extends DoubleStream> mapper) {
            super(up);
            this.mapper = mapper;
        }

        @Override
        Receiver<In> wrap(DoubleReceiver r) {
            Forward forward = new Forward(r, state);
            return new Receiver<>() {
                @Override
                public boolean take(In item) {
                    DoubleStream inner = mapper.apply(item);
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

    /** Int to double: mapToDouble, and asDoubleStream. The size carries through. */
    static final class MapFromInt extends DoublePipe {
        private final int keeps;
        private final IntPipe up;
        private final IntToDoubleFunction mapper;

        MapFromInt(IntPipe up, IntToDoubleFunction mapper, int keeps) {
            super(up);
            this.up = up;
            this.mapper = mapper;
            this.keeps = keeps;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & keeps;
        }

        private IntReceiver wrap(DoubleReceiver r) {
            return new IntReceiver() {
                @Override
                public boolean take(int item) {
                    return r.take(mapper.applyAsDouble(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }

        @Override
        void push(DoubleReceiver r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(DoubleReceiver r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(DoubleReceiver r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }
    }

    /** Long to double: mapToDouble, and asDoubleStream. The size carries through. */
    static final class MapFromLong extends DoublePipe {
        private final int keeps;
        private final LongPipe up;
        private final LongToDoubleFunction mapper;

        MapFromLong(LongPipe up, LongToDoubleFunction mapper, int keeps) {
            super(up);
            this.up = up;
            this.mapper = mapper;
            this.keeps = keeps;
        }

        @Override
        int ownCharacteristics() {
            return super.ownCharacteristics() & keeps;
        }

        private LongReceiver wrap(DoubleReceiver r) {
            return new LongReceiver() {
                @Override
                public boolean take(long item) {
                    return r.take(mapper.applyAsDouble(item));
                }

                @Override
                public void done() {
                    r.done();
                }
            };
        }

        @Override
        void push(DoubleReceiver r) {
            up.push(wrap(r));
        }

        @Override
        void pushNone(DoubleReceiver r) {
            up.pushNone(wrap(r));
        }

        @Override
        Cursor cursor(DoubleReceiver r) {
            return up.cursor(wrap(r));
        }

        @Override
        long knownSize() {
            return up.knownSize();
        }
    }

    /** Passes values of a nested stream on, without passing on its done(). */
    static final class Forward implements DoubleReceiver {
        private final DoubleReceiver r;
        final PipeState reader;
        boolean stopped;

        /** reader is the state of the pipeline the values are passed to. */
        Forward(DoubleReceiver r, PipeState reader) {
            this.r = r;
            this.reader = reader;
        }

        @Override
        public boolean take(double item) {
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
    static boolean feed(DoubleStream s, Forward forward) {
        if (s instanceof DoublePipe pipe) {
            pipe.linkTerminal();
            pipe.readBy(forward.reader);
            pipe.push(forward);
        } else {
            PrimitiveIterator.OfDouble it = s.iterator();
            while (it.hasNext() && forward.take(it.nextDouble())) {
            }
        }
        return !forward.stopped;
    }
}

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CountedCompleter;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Every sample usage of the class's documentation, run from outside a pool, from a worker, in the
 * common pool and in a pool of its own. Only what no schedule can change is printed.
 */
public class CountedCompleterExamples {
    static final class PerChild extends CountedCompleter<Void> {
        final Integer[] array;
        final Consumer<Integer> action;
        final int lo, hi, form;

        PerChild(PerChild parent, Integer[] array, Consumer<Integer> action, int lo, int hi, int form) {
            super(parent);
            this.array = array;
            this.action = action;
            this.lo = lo;
            this.hi = hi;
            this.form = form;
        }

        @Override
        public void compute() {
            if (form == 3) {
                int n = hi - lo;
                for (; n >= 2; n /= 2) {
                    addToPendingCount(1);
                    new PerChild(this, array, action, lo + n / 2, lo + n, form).fork();
                }
                if (n > 0) {
                    action.accept(array[lo]);
                }
                propagateCompletion();
                return;
            }
            if (hi - lo >= 2) {
                int mid = (lo + hi) >>> 1;
                setPendingCount(form == 1 ? 2 : 1);
                new PerChild(this, array, action, mid, hi, form).fork();
                var left = new PerChild(this, array, action, lo, mid, form);
                if (form == 1) {
                    left.fork();
                } else {
                    left.compute();
                    return;
                }
            } else if (hi > lo) {
                action.accept(array[lo]);
            }
            tryComplete();
        }
    }

    static final class Precomputed extends CountedCompleter<Void> {
        final Integer[] array;
        final Consumer<Integer> action;
        final int lo, hi;

        Precomputed(Precomputed parent, Integer[] array, Consumer<Integer> action, int lo, int hi) {
            super(parent, 31 - Integer.numberOfLeadingZeros(hi - lo));
            this.array = array;
            this.action = action;
            this.lo = lo;
            this.hi = hi;
        }

        @Override
        public void compute() {
            for (int n = hi - lo; n >= 2; n /= 2) {
                new Precomputed(this, array, action, lo + n / 2, lo + n).fork();
            }
            action.accept(array[lo]);
            propagateCompletion();
        }
    }

    static final class Searcher extends CountedCompleter<Integer> {
        final Integer[] array;
        final AtomicReference<Integer> result;
        final int lo, hi, wanted;

        Searcher(CountedCompleter<?> p, Integer[] array, AtomicReference<Integer> result, int lo,
                int hi, int wanted) {
            super(p);
            this.array = array;
            this.result = result;
            this.lo = lo;
            this.hi = hi;
            this.wanted = wanted;
        }

        @Override
        public Integer getRawResult() {
            return result.get();
        }

        @Override
        public void compute() {
            int l = lo, h = hi;
            while (result.get() == null && h >= l) {
                if (h - l >= 2) {
                    int mid = (l + h) >>> 1;
                    addToPendingCount(1);
                    new Searcher(this, array, result, mid, h, wanted).fork();
                    h = mid;
                } else {
                    Integer x = array[l];
                    if (x == wanted && result.compareAndSet(null, x)) {
                        quietlyCompleteRoot();
                    }
                    break;
                }
            }
            tryComplete();
        }
    }

    static final class MapReducer extends CountedCompleter<String> {
        final Integer[] array;
        final Function<Integer, String> mapper;
        final BinaryOperator<String> reducer;
        final int lo, hi;
        MapReducer sibling;
        String result;

        MapReducer(CountedCompleter<?> p, Integer[] array, Function<Integer, String> mapper,
                BinaryOperator<String> reducer, int lo, int hi) {
            super(p);
            this.array = array;
            this.mapper = mapper;
            this.reducer = reducer;
            this.lo = lo;
            this.hi = hi;
        }

        @Override
        public void compute() {
            if (hi - lo >= 2) {
                int mid = (lo + hi) >>> 1;
                var left = new MapReducer(this, array, mapper, reducer, lo, mid);
                var right = new MapReducer(this, array, mapper, reducer, mid, hi);
                left.sibling = right;
                right.sibling = left;
                setPendingCount(1);
                right.fork();
                left.compute();
            } else {
                if (hi > lo) {
                    result = mapper.apply(array[lo]);
                }
                tryComplete();
            }
        }

        @Override
        public void onCompletion(CountedCompleter<?> caller) {
            if (caller != this) {
                var child = (MapReducer) caller;
                var sib = child.sibling;
                if (sib == null || sib.result == null) {
                    result = child.result;
                } else {
                    result = reducer.apply(child.result, sib.result);
                }
            }
        }

        @Override
        public String getRawResult() {
            return result;
        }
    }

    static final class ListReducer extends CountedCompleter<Long> {
        final Integer[] array;
        final int lo, hi;
        ListReducer forks;
        final ListReducer next;
        long result;

        ListReducer(CountedCompleter<?> p, Integer[] array, int lo, int hi, ListReducer next) {
            super(p);
            this.array = array;
            this.lo = lo;
            this.hi = hi;
            this.next = next;
        }

        @Override
        public void compute() {
            int l = lo, h = hi;
            while (h - l >= 2) {
                int mid = (l + h) >>> 1;
                addToPendingCount(1);
                (forks = new ListReducer(this, array, mid, h, forks)).fork();
                h = mid;
            }
            if (h > l) {
                result = array[l];
            }
            for (CountedCompleter<?> c = firstComplete(); c != null; c = c.nextComplete()) {
                for (ListReducer t = (ListReducer) c, s = t.forks; s != null; s = t.forks = s.next) {
                    t.result += s.result;
                }
            }
        }

        @Override
        public Long getRawResult() {
            return result;
        }
    }

    static final class Part extends CountedCompleter<Void> {
        final StringBuilder into;
        final String text;

        Part(Sender p, StringBuilder into, String text) {
            super(p);
            this.into = into;
            this.text = text;
        }

        @Override
        public void compute() {
            into.append(text);
            tryComplete();
        }
    }

    static final class Sender extends CountedCompleter<Void> {
        final StringBuilder header = new StringBuilder();
        final StringBuilder body = new StringBuilder();
        final AtomicInteger sent = new AtomicInteger();
        final CountDownLatch done = new CountDownLatch(1);

        Sender() {
            super(null, 1);
        }

        @Override
        public void compute() {
            throw new AssertionError("never called");
        }

        @Override
        public void onCompletion(CountedCompleter<?> caller) {
            System.out.println("    send " + header + "/" + body + " by a part " + (caller != this)
                    + " times " + sent.incrementAndGet());
            done.countDown();
        }
    }

    static void run(Integer[] array) {
        for (int form = 1; form <= 3; form++) {
            var sum = new AtomicLongArray(2);
            new PerChild(null, array, x -> {
                sum.addAndGet(0, x);
                sum.incrementAndGet(1);
            }, 0, array.length, form).invoke();
            System.out.println("  forEach " + form + ": " + sum);
        }
        var sum = new AtomicLongArray(2);
        if (array.length > 0) {
            new Precomputed(null, array, x -> {
                sum.addAndGet(0, x);
                sum.incrementAndGet(1);
            }, 0, array.length).invoke();
        }
        System.out.println("  forEach precomputed: " + sum);
        // The documented search reads past an empty array, so that size has none.
        int[] sought = array.length == 0 ? new int[0]
                : new int[] {0, array.length / 2, array.length - 1, -5};
        for (int wanted : sought) {
            var search = new Searcher(null, array, new AtomicReference<>(), 0, array.length, wanted);
            Integer found = search.invoke();
            System.out.println("  search " + wanted + ": " + found + " " + search.isDone() + " "
                    + search.isCompletedNormally() + " " + search.join());
        }
        var mapped = new MapReducer(null, array, x -> "<" + x + ">",
                (x, y) -> x.compareTo(y) < 0 ? x + y : y + x, 0, array.length).invoke();
        System.out.println("  map and reduce, by siblings: "
                + (mapped == null ? null : mapped.length() + " " + mapped.chars().sum()));
        System.out.println("  map and reduce, by lists: "
                + new ListReducer(null, array, 0, array.length, null).invoke());
        var sender = new Sender();
        new Part(sender, sender.header, "head").fork();
        new Part(sender, sender.body, "body").fork();
        sender.join();
        try {
            sender.done.await();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        System.out.println("    sender done " + sender.isCompletedNormally());
    }

    public static void main(String[] args) throws Exception {
        var sizes = new int[] {0, 1, 2, 7, 100, 3000};
        for (int size : sizes) {
            Integer[] array = new Integer[size];
            Arrays.setAll(array, i -> i);
            System.out.println("size " + size + ", from outside");
            run(array);
            System.out.println("size " + size + ", in a worker of the common pool");
            ForkJoinPool.commonPool().submit(() -> run(array)).get();
            for (int parallelism : new int[] {1, 3}) {
                System.out.println("size " + size + ", in a pool of " + parallelism);
                try (var pool = new ForkJoinPool(parallelism)) {
                    pool.submit(() -> run(array)).get();
                    System.out.println("  pool.invoke: "
                            + pool.invoke(new ListReducer(null, array, 0, size, null)));
                }
            }
        }
    }
}

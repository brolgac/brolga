import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.RecursiveTask;

/** Recursive decomposition with every way to fork and join, at several parallelisms. */
public class ForkJoinRecursion {
    static final class Fib extends RecursiveTask<Long> {
        final int n;
        Fib(int n) {
            this.n = n;
        }
        @Override
        protected Long compute() {
            if (n < 2) {
                return (long) n;
            }
            var first = new Fib(n - 1);
            first.fork();
            var second = new Fib(n - 2);
            return second.compute() + first.join();
        }
    }

    static final class Square extends RecursiveAction {
        final long[] values;
        final int from;
        final int to;
        final int form;
        Square(long[] values, int from, int to, int form) {
            this.values = values;
            this.from = from;
            this.to = to;
            this.form = form;
        }
        @Override
        protected void compute() {
            if (to - from <= 8) {
                for (int i = from; i < to; i++) {
                    values[i] *= values[i];
                }
                return;
            }
            int mid = (from + to) / 2;
            var left = new Square(values, from, mid, form);
            var right = new Square(values, mid, to, form);
            switch (form) {
                case 0 -> ForkJoinTask.invokeAll(left, right);
                case 1 -> ForkJoinTask.invokeAll(new ForkJoinTask<?>[] {left, right});
                case 2 -> ForkJoinTask.invokeAll(List.of(left, right)).forEach(ForkJoinTask::join);
                case 3 -> {
                    left.fork();
                    right.invoke();
                    left.join();
                }
                default -> {
                    left.fork();
                    right.fork();
                    right.quietlyJoin();
                    left.quietlyJoin();
                }
            }
        }
    }

    static final class Chain extends RecursiveTask<Integer> {
        final int left;
        Chain(int left) {
            this.left = left;
        }
        @Override
        protected Integer compute() {
            if (left == 0) {
                return 0;
            }
            var next = new Chain(left - 1);
            return next.fork().join() + 1;
        }
    }

    static long sum(ForkJoinPool pool, int form) {
        var values = new long[1000];
        for (int i = 0; i < values.length; i++) {
            values[i] = i;
        }
        pool.invoke(new Square(values, 0, values.length, form));
        long total = 0;
        for (long value : values) {
            total += value;
        }
        return total;
    }

    static void run(String name, ForkJoinPool pool) throws Exception {
        System.out.println(name + " fib " + pool.invoke(new Fib(16)) + " " + pool.submit(new Fib(12)).get());
        for (int form = 0; form < 5; form++) {
            System.out.println(name + " squares " + form + " " + sum(pool, form));
        }
        System.out.println(name + " chain " + pool.invoke(new Chain(200)));
        var many = new ArrayList<Fib>();
        for (int i = 0; i < 50; i++) {
            many.add(new Fib(8));
        }
        many.forEach(pool::execute);
        System.out.println(name + " many " + many.stream().mapToLong(ForkJoinTask::join).sum());
    }

    public static void main(String[] args) throws Exception {
        for (int parallelism : new int[] {1, 2, 4}) {
            try (var pool = new ForkJoinPool(parallelism)) {
                run("parallelism " + parallelism, pool);
            }
        }
        run("common", ForkJoinPool.commonPool());
        System.out.println("invoke from main " + new Fib(10).invoke());
        System.out.println("fork from main " + new Fib(10).fork().join());
    }
}

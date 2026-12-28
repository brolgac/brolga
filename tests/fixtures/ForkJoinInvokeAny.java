import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Which overridable methods invokeAny calls on each kind of executor, and what follows. */
public class ForkJoinInvokeAny {
    static final List<String> calls = Collections.synchronizedList(new ArrayList<>());
    /** What a held task waits for, so that it cannot end before the case has had its say. */
    static volatile CountDownLatch gate;
    /** How many more hand-overs open the gate; none does when this starts below one. */
    static int toHandOver;
    static volatile Pool current;

    static void handedOver() {
        if (--toHandOver == 0) {
            gate.countDown();
        }
    }

    static final class Pool extends ForkJoinPool {
        String mode = "pass";
        final List<ForkJoinTask<?>> seen = Collections.synchronizedList(new ArrayList<>());

        Pool(int parallelism) {
            super(parallelism);
        }

        @Override
        public void execute(ForkJoinTask<?> task) {
            calls.add("execute(task)");
            seen.add(task);
            switch (mode) {
                case "drop" -> {
                }
                case "cancel" -> task.cancel(false);
                case "complete" -> task.quietlyComplete();
                case "fail" -> task.completeExceptionally(new IllegalStateException());
                case "run then cancel" -> {
                    super.execute(task);
                    task.cancel(false);
                }
                case "throw on second" -> {
                    if (seen.size() == 2) {
                        throw new IllegalStateException();
                    }
                    super.execute(task);
                }
                case "invoke" -> task.invoke();
                case "run" -> ((Runnable) task).run();
                default -> {
                    super.execute(task);
                    handedOver();
                }
            }
        }
        @Override
        public void execute(Runnable task) {
            calls.add("execute(runnable)");
            super.execute(task);
        }
        @Override
        public <T> ForkJoinTask<T> submit(ForkJoinTask<T> task) {
            calls.add("submit(task)");
            return super.submit(task);
        }
        @Override
        public <T> ForkJoinTask<T> submit(Callable<T> task) {
            calls.add("submit(callable)");
            return super.submit(task);
        }
        @Override
        protected <T> RunnableFuture<T> newTaskFor(Callable<T> task) {
            throw new IllegalStateException("newTaskFor called");
        }
        @Override
        protected <T> RunnableFuture<T> newTaskFor(Runnable task, T value) {
            throw new IllegalStateException("newTaskFor called");
        }
    }

    static final class Threads extends ThreadPoolExecutor {
        Threads() {
            super(2, 2, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
        }
        @Override
        public void execute(Runnable task) {
            calls.add("execute " + (task instanceof Future ? "future" : "runnable"));
            super.execute(task);
            handedOver();
        }
        @Override
        protected <T> RunnableFuture<T> newTaskFor(Callable<T> task) {
            calls.add("newTaskFor");
            return super.newTaskFor(task);
        }
    }

    static final class Plain extends AbstractExecutorService {
        @Override
        public void execute(Runnable task) {
            calls.add("execute " + (task instanceof Future ? "future" : "runnable"));
            new Thread(task).start();
            handedOver();
        }
        @Override
        protected <T> RunnableFuture<T> newTaskFor(Callable<T> task) {
            calls.add("newTaskFor");
            return super.newTaskFor(task);
        }
        @Override
        public void shutdown() {
        }
        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }
        @Override
        public boolean isShutdown() {
            return false;
        }
        @Override
        public boolean isTerminated() {
            return false;
        }
        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }
    }

    static void nap() {
        try {
            Thread.sleep(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static Callable<String> value(String value) {
        return () -> value;
    }

    /** Ends when the gate opens, and not before: an interrupt comes ahead of the cancelled state. */
    static Callable<String> held(String value) {
        CountDownLatch opened = gate;
        return () -> {
            boolean interrupted = false;
            while (true) {
                try {
                    opened.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
            return value;
        };
    }

    static Callable<String> failure(Exception thrown) {
        return () -> {
            throw thrown;
        };
    }

    static Callable<String> error() {
        return () -> {
            throw new AssertionError();
        };
    }

    /** Runs {@code task} once the pool's task at {@code index} is done, and so has reported. */
    static Callable<String> after(int index, Callable<String> task) {
        return () -> {
            Pool pool = current;
            while (pool.seen.size() <= index || !pool.seen.get(index).isDone()) {
                nap();
            }
            return task.call();
        };
    }

    /** Three held tasks behind a gate of their own. */
    static List<Callable<String>> held() {
        gate = new CountDownLatch(1);
        return List.of(held("a"), held("b"), held("c"));
    }

    static String outcome(ExecutorService executor, Collection<Callable<String>> tasks, Long millis) {
        try {
            return "value " + (millis == null ? executor.invokeAny(tasks)
                    : executor.invokeAny(tasks, millis, TimeUnit.MILLISECONDS));
        } catch (Exception e) {
            // The cause's class only: a JVM wraps a copy of the exception around it.
            return e.getClass().getSimpleName()
                    + (e instanceof ExecutionException ? " " + e.getCause().getClass().getSimpleName() : "");
        }
    }

    static String states(Pool pool) {
        StringBuilder states = new StringBuilder();
        for (var task : pool.seen) {
            states.append(task.isCancelled() ? 'C' : task.isCompletedAbnormally() ? 'F'
                    : task.isDone() ? 'D' : 'R');
        }
        return states.toString();
    }

    static void called(String name, ExecutorService executor) {
        for (Long millis : new Long[] {null, 5000L}) {
            calls.clear();
            // No task ends before all three are handed over.
            gate = new CountDownLatch(1);
            toHandOver = 3;
            var three = List.of(held("a"), held("a"), held("a"));
            String outcome = outcome(executor, three, millis);
            System.out.println(name + (millis == null ? "" : " timed") + ": " + outcome + " " + calls);
        }
    }

    /** Runs on a fresh pool and shows what became of the tasks it was given. */
    static void ends(String name, String mode, Collection<Callable<String>> tasks, Long millis,
            boolean states) {
        try (var pool = new Pool(4)) {
            pool.mode = mode;
            current = pool;
            toHandOver = 0;
            calls.clear();
            String outcome = outcome(pool, tasks, millis);
            System.out.println(name + ": " + outcome + " calls " + calls.size()
                    + (states ? " " + states(pool) : ""));
            gate.countDown();
        }
    }

    public static void main(String[] args) throws Exception {
        try (var pool = new Pool(2)) {
            called("fork/join", pool);
        }
        var threads = new Threads();
        called("thread pool", threads);
        threads.shutdown();
        called("plain", new Plain());

        for (String mode : new String[] {"drop", "complete", "fail"}) {
            ends(mode, mode, held(), 100L, true);
        }
        ends("cancel", "cancel", held(), null, true);
        ends("run then cancel", "run then cancel", held(), null, true);
        ends("throw on second", "throw on second", held(), null, true);
        var ready = List.of(value("a"), value("b"), value("c"));
        ends("invoke", "invoke", ready, null, true);
        ends("run", "run", ready, null, true);
        ends("zero", "pass", held(), 0L, true);
        ends("negative", "pass", held(), -1L, true);
        // No states: a JVM's caller can cancel a task between its report and its end.
        ends("last failure", "pass", List.of(after(1, failure(new ArithmeticException())),
                failure(new IllegalStateException())), null, false);
        ends("error then value", "pass", List.of(error(), after(0, value("v"))), null, false);
        ends("error then failure", "pass",
                List.of(error(), after(0, failure(new ArithmeticException()))), null, false);
        ends("failure then error", "pass",
                List.of(failure(new ArithmeticException()), after(0, error())), null, false);
        ends("two errors", "pass", List.of(error(), after(0, error())), null, false);
        ends("empty", "pass", List.of(), null, false);
        ends("null first", "pass", Arrays.asList(null, value("a")), null, false);
        gate = new CountDownLatch(1);
        ends("null second", "pass", Arrays.asList(held("a"), null), null, true);
        var three = held();
        Thread.currentThread().interrupt();
        ends("interrupted", "pass", three, null, true);
        System.out.println("status " + Thread.interrupted());

        try (var pool = new Pool(1)) {
            calls.clear();
            var inner = pool.submit(() -> pool.invokeAny(List.of(value("w"), value("w"))));
            System.out.println("in a worker: " + inner.get(5, TimeUnit.SECONDS));
            pool.invokeAny(List.of(value("j")));
            var task = pool.seen.get(pool.seen.size() - 1);
            System.out.println("task " + (task instanceof Runnable) + " " + (task instanceof Future)
                    + " raw " + task.getRawResult());
            pool.shutdown();
            System.out.println("shut down: " + outcome(pool, three, null));
        }
    }
}

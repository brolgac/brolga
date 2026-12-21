import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Executors and futures when the program's own code throws, when a replacement thread cannot be
 * had, and when a time limit or an argument is already bad.
 */
public class ExecutorFailures {
    interface Call {
        Object call() throws Exception;
    }

    static String run(Call call) {
        try {
            return String.valueOf(call.call());
        } catch (Throwable thrown) {
            return "threw " + thrown.getClass().getSimpleName();
        }
    }

    static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    static void await(Thread thread, Thread.State state) {
        while (thread.getState() != state) {
            pause(1);
        }
    }

    /** A thread that prints what escapes it. */
    static <T extends Thread> T reporting(T thread) {
        thread.setUncaughtExceptionHandler((t, e) -> System.out.println("uncaught " + e.getMessage()));
        return thread;
    }

    static final class Counting extends FutureTask<String> {
        int dones;

        Counting(Callable<String> callable) {
            super(callable);
        }

        @Override
        protected void done() {
            dones++;
        }
    }

    static void cancelWithThrowingInterrupt() throws Exception {
        CompletableFuture<Void> release = new CompletableFuture<>();
        AtomicBoolean started = new AtomicBoolean();
        Counting task = new Counting(() -> {
            started.set(true);
            release.join();
            return "late";
        });
        Thread runner = new Thread(task) {
            @Override
            public void interrupt() {
                throw new Error("no interrupt");
            }
        };
        runner.start();
        while (!started.get()) {
            pause(1);
        }
        String[] waited = new String[1];
        Thread waiter = new Thread(() -> waited[0] = run(task::get));
        waiter.setDaemon(true);
        waiter.start();
        await(waiter, Thread.State.WAITING);
        System.out.println("cancel " + run(() -> task.cancel(true)));
        System.out.println("done " + task.isDone() + " cancelled " + task.isCancelled() + " hook " + task.dones);
        waiter.join();
        System.out.println("waiter " + waiter.getState() + " " + waited[0]);
        release.complete(null);
        runner.join();
    }

    static void noReplacementThread() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        Thread[] first = new Thread[1];
        CompletableFuture<Void> gate = new CompletableFuture<>();
        ExecutorService pool = Executors.newSingleThreadExecutor(task -> {
            if (asked.incrementAndGet() > 1) {
                return null;
            }
            first[0] = reporting(new Thread(task));
            return first[0];
        });
        pool.execute(() -> {
            gate.join();
            throw new IllegalStateException("task");
        });
        Future<?> queued = pool.submit(() -> System.out.println("never"));
        gate.complete(null);
        first[0].join();
        pool.shutdown();
        System.out.println("asked " + asked + " done " + queued.isDone() + " terminated " + pool.isTerminated()
                + " await " + pool.awaitTermination(50, TimeUnit.MILLISECONDS));
        pool.shutdown();
        System.out.println("asked " + asked + " terminated " + pool.isTerminated());
        System.out.println("left " + pool.shutdownNow().size() + " terminated " + pool.isTerminated()
                + " done " + queued.isDone());
    }

    static void threadThatCannotBeHashed() throws Exception {
        AtomicInteger hashes = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(1, task -> reporting(new Thread(task) {
            @Override
            public int hashCode() {
                if (hashes.incrementAndGet() > 1) {
                    throw new Error("hashCode");
                }
                return 1;
            }
        }));
        pool.execute(pool::shutdown);
        System.out.println("terminated " + pool.awaitTermination(1, TimeUnit.MINUTES) + " hashes " + hashes);
    }

    static final class Armed extends Thread {
        static volatile boolean armed;
        static final AtomicInteger interrupts = new AtomicInteger();

        Armed(Runnable task) {
            super(task);
        }

        @Override
        public void interrupt() {
            interrupts.incrementAndGet();
            if (armed) {
                throw new IllegalStateException("interrupt");
            }
            super.interrupt();
        }
    }

    static void shutdownNowThatThrows(boolean busy) throws Exception {
        List<Thread> threads = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2, task -> {
            Thread thread = reporting(new Armed(task));
            threads.add(thread);
            return thread;
        });
        CompletableFuture<Void> gate = new CompletableFuture<>();
        AtomicInteger started = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                started.incrementAndGet();
                if (busy) {
                    gate.join();
                }
            }));
        }
        while (started.get() < 2) {
            pause(1);
        }
        if (busy) {
            futures.add(pool.submit(() -> {}));
            futures.add(pool.submit(() -> {}));
        } else {
            await(threads.get(0), Thread.State.WAITING);
            await(threads.get(1), Thread.State.WAITING);
        }
        Armed.interrupts.set(0);
        Armed.armed = true;
        System.out.println("shutdownNow " + run(pool::shutdownNow));
        Armed.armed = false;
        System.out.println("shutdown " + pool.isShutdown() + " terminated " + pool.isTerminated()
                + " interrupts " + Armed.interrupts);
        if (busy) {
            gate.complete(null);
            for (Thread thread : threads) {
                thread.join();
            }
            System.out.println("terminated " + pool.isTerminated() + " done "
                    + futures.stream().map(Future::isDone).toList());
        }
        System.out.println("left " + pool.shutdownNow().size() + " "
                + pool.awaitTermination(1, TimeUnit.MINUTES));
    }

    /**
     * A worker thread that has not begun to run when {@code shutdown} is called still runs the task it
     * was created for, because {@code ExecutorService.shutdown} documents that "previously submitted
     * tasks are executed". Nothing is printed that the documentation leaves open: whether a task sees
     * an interrupt, and how often the pool interrupts its threads, are not specified.
     */
    static void workerThatStartsAfterShutdown() throws Exception {
        CompletableFuture<Void> gate = new CompletableFuture<>();
        ExecutorService pool = Executors.newFixedThreadPool(1, task -> reporting(new Thread(task) {
            @Override
            public void run() {
                gate.join();
                super.run();
            }
        }));
        pool.execute(() -> System.out.println("ran"));
        pool.shutdown();
        System.out.println("shutdown " + pool.isShutdown());
        gate.complete(null);
        System.out.println("terminated " + pool.awaitTermination(1, TimeUnit.MINUTES) + " " + pool.isTerminated());
    }

    static void badFactories() throws Exception {
        ExecutorService throwing = Executors.newFixedThreadPool(1, task -> {
            throw new IllegalStateException("factory");
        });
        System.out.println("throwing factory " + run(() -> throwing.submit(() -> 1)));
        throwing.shutdown();
        throwing.shutdown();
        System.out.println("terminated " + throwing.isTerminated());
        Thread used = new Thread(() -> {});
        used.start();
        used.join();
        ExecutorService reusing = Executors.newFixedThreadPool(1, task -> used);
        System.out.println("used thread " + run(() -> reusing.submit(() -> 1)));
        reusing.shutdown();
        System.out.println("terminated " + reusing.isTerminated()
                + " negative await " + reusing.awaitTermination(-1, TimeUnit.SECONDS));
    }

    /** Runs each task where it is submitted, or never. */
    static final class Direct extends AbstractExecutorService {
        private final boolean runs;
        int executed;

        Direct(boolean runs) {
            this.runs = runs;
        }

        @Override
        public void execute(Runnable task) {
            executed++;
            if (runs) {
                task.run();
            }
        }

        @Override
        public void shutdown() {}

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

    static Callable<String> ok(String value) {
        return () -> value;
    }

    static Callable<String> fail() {
        return () -> {
            throw new IllegalStateException("no");
        };
    }

    static Callable<String> slow(String value, boolean fails) {
        return () -> {
            pause(700);
            if (fails) {
                throw new IllegalStateException("late");
            }
            return value;
        };
    }

    static List<Future.State> states(List<? extends Future<?>> futures) {
        return futures.stream().map(Future::state).toList();
    }

    static void bulk() throws Exception {
        for (long nanos : new long[] {0, -5, Long.MIN_VALUE}) {
            Direct all = new Direct(true);
            System.out.println("all " + nanos + " "
                    + states(all.invokeAll(List.of(ok("a"), ok("b")), nanos, TimeUnit.NANOSECONDS))
                    + " executed " + all.executed);
            Direct any = new Direct(true);
            System.out.println("any " + nanos + " "
                    + run(() -> any.invokeAny(List.of(ok("a"), ok("b")), nanos, TimeUnit.NANOSECONDS))
                    + " executed " + any.executed);
            Direct never = new Direct(false);
            System.out.println("any never " + nanos + " "
                    + run(() -> never.invokeAny(List.of(ok("a"), ok("b")), nanos, TimeUnit.NANOSECONDS))
                    + " executed " + never.executed);
        }
        Direct expiring = new Direct(true);
        System.out.println("all expiring "
                + states(expiring.invokeAll(List.of(slow("a", false), ok("b"), ok("c")), 500, TimeUnit.MILLISECONDS))
                + " executed " + expiring.executed);
        Direct first = new Direct(true);
        System.out.println("any first " + first.invokeAny(List.of(ok("a"), ok("b"))) + " executed " + first.executed);
        Direct second = new Direct(true);
        System.out.println("any second " + second.invokeAny(List.of(fail(), ok("b"), ok("c")))
                + " executed " + second.executed);
        Direct lateFailure = new Direct(true);
        System.out.println("any late failure "
                + run(() -> lateFailure.invokeAny(List.of(slow("a", true), ok("b")), 500, TimeUnit.MILLISECONDS))
                + " executed " + lateFailure.executed);
        Direct lateValue = new Direct(true);
        System.out.println("any late value "
                + run(() -> lateValue.invokeAny(List.of(slow("a", false), ok("b")), 500, TimeUnit.MILLISECONDS))
                + " executed " + lateValue.executed);
        interrupted("any", true, executor -> executor.invokeAny(List.of(ok("a"), ok("b"))));
        interrupted("any never", false, executor -> executor.invokeAny(List.of(ok("a"), ok("b"))));
        interrupted("all", true, executor -> states(executor.invokeAll(List.of(ok("a"), ok("b")))));
        interrupted("all never", false, executor -> executor.invokeAll(List.of(ok("a"), ok("b"))));
    }

    interface Bulk {
        Object apply(Direct executor) throws Exception;
    }

    static void interrupted(String label, boolean runs, Bulk bulk) {
        Direct executor = new Direct(runs);
        Thread.currentThread().interrupt();
        String result = run(() -> bulk.apply(executor));
        System.out.println("interrupted " + label + " " + result + " executed " + executor.executed
                + " still " + Thread.interrupted());
    }

    static void anyOfArguments() {
        CompletableFuture<String> pending = new CompletableFuture<>();
        CompletableFuture<String> done = CompletableFuture.completedFuture("v");
        System.out.println("pending, null " + run(() -> CompletableFuture.anyOf(pending, null))
                + " dependents " + pending.getNumberOfDependents());
        System.out.println("pending, done " + CompletableFuture.anyOf(pending, done).join()
                + " dependents " + pending.getNumberOfDependents());
        System.out.println("pending, done, null " + CompletableFuture.anyOf(pending, done, null).join()
                + " dependents " + pending.getNumberOfDependents());
        System.out.println("done, null " + CompletableFuture.anyOf(done, null).join());
        System.out.println("null, done " + run(() -> CompletableFuture.anyOf((CompletableFuture<?>) null, done)));
        System.out.println("allOf done, null " + run(() -> CompletableFuture.allOf(done, null)));
    }

    static final class BadText extends RuntimeException {
        @Override
        public String toString() {
            throw new IllegalStateException("toString");
        }
    }

    static final class BadMessage extends RuntimeException {
        @Override
        public String getMessage() {
            throw new IllegalStateException("getMessage");
        }
    }

    static void outcome(String label, CompletableFuture<?> future) {
        String joined;
        try {
            future.join();
            joined = "value";
        } catch (CompletionException e) {
            joined = "[" + e.getMessage() + "] " + e.getCause().getClass().getSimpleName();
        }
        String got;
        try {
            future.get();
            got = "value";
        } catch (ExecutionException e) {
            got = "[" + e.getMessage() + "] " + e.getCause().getClass().getSimpleName();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        System.out.println(label + " join " + joined + " get " + got);
    }

    /** A failure whose text cannot be had still completes every future that depends on it. */
    static void throwablesWithoutText() {
        outcome("supply", CompletableFuture.supplyAsync(() -> {
            throw new BadText();
        }, Runnable::run));
        outcome("message", CompletableFuture.supplyAsync(() -> {
            throw new BadMessage();
        }, Runnable::run));
        outcome("failed", CompletableFuture.<String>failedFuture(new BadText()));
        outcome("propagated", CompletableFuture.<String>failedFuture(new BadText()).thenApply(v -> v));
        CompletableFuture<String> source = new CompletableFuture<>();
        CompletableFuture<String> kept = source.thenApply(v -> v);
        CompletableFuture<String> thrown = source.thenApply(v -> {
            throw new BadText();
        });
        System.out.println("complete " + run(() -> source.complete("x")));
        System.out.println("kept " + kept.isDone() + " thrown " + thrown.isDone()
                + " left " + source.getNumberOfDependents());
    }

    static void expiredTimeOuts() {
        for (long nanos : new long[] {0, -1, Long.MIN_VALUE}) {
            System.out.println("orTimeout " + nanos + " " + new CompletableFuture<String>()
                    .orTimeout(nanos, TimeUnit.NANOSECONDS)
                    .handle((v, e) -> e.getClass().getSimpleName())
                    .join());
            System.out.println("completeOnTimeout " + nanos + " "
                    + new CompletableFuture<String>().completeOnTimeout("z", nanos, TimeUnit.NANOSECONDS).join());
        }
    }

    public static void main(String[] args) throws Exception {
        cancelWithThrowingInterrupt();
        noReplacementThread();
        threadThatCannotBeHashed();
        shutdownNowThatThrows(true);
        shutdownNowThatThrows(false);
        workerThatStartsAfterShutdown();
        badFactories();
        bulk();
        anyOfArguments();
        throwablesWithoutText();
        expiredTimeOuts();
    }
}

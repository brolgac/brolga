import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Fixed, single-thread and cached pools: threads, shutdown, and the invoke methods. */
public class ExecutorPools {
    static String who() {
        Thread current = Thread.currentThread();
        return current.getName() + (current.isDaemon() ? " daemon" : "");
    }

    static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** The result of a task, or the simple name of what it threw. */
    static String outcome(Future<?> future) throws InterruptedException {
        try {
            return String.valueOf(future.get());
        } catch (ExecutionException e) {
            return "failed: " + e.getMessage();
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    static void fixed() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            int n = i;
            futures.add(pool.submit(() -> {
                pause(30 - n * 2);
                return n * n + "";
            }));
        }
        for (Future<String> future : futures) {
            System.out.println("square " + future.get() + " " + future.isDone() + " " + future.state());
        }
        System.out.println("run " + pool.submit(() -> System.out.println("ran on a pool thread")).get());
        System.out.println(pool.submit(() -> {}, "given").get());
        System.out.println(outcome(pool.submit((Callable<String>) () -> {
            throw new IllegalStateException("task failed");
        })));
        System.out.println("shutdown " + pool.isShutdown() + " " + pool.isTerminated());
        pool.shutdown();
        System.out.println("after " + pool.isShutdown() + " " + pool.awaitTermination(1, TimeUnit.MINUTES)
                + " " + pool.isTerminated());
        try {
            pool.submit(() -> 1);
        } catch (RejectedExecutionException e) {
            System.out.println("rejected");
        }
        try {
            Executors.newFixedThreadPool(0);
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage());
        }
    }

    static void callable() throws Exception {
        int[] runs = new int[1];
        Runnable task = () -> runs[0]++;
        Callable<String> withResult = Executors.callable(task, "done");
        System.out.println("callable before " + runs[0]);
        System.out.println("callable result " + withResult.call() + " runs " + runs[0]);
        System.out.println("callable null " + Executors.callable(task).call() + " runs " + runs[0]);
        try {
            Executors.callable(null, "result");
        } catch (NullPointerException e) {
            System.out.println("callable null task");
        }
    }

    /** Thread names follow the factory, and a thread a throwable ends is replaced. */
    static void names() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        System.out.println(pool.submit(ExecutorPools::who).get());
        List<Thread> made = new ArrayList<>();
        ThreadFactory factory = task -> {
            Thread thread = new Thread(task, "mine" + made.size());
            made.add(thread);
            thread.setUncaughtExceptionHandler(
                    (t, e) -> System.out.println("uncaught in " + t.getName() + ": " + e.getMessage()));
            return thread;
        };
        ExecutorService own = Executors.newSingleThreadExecutor(factory);
        own.execute(() -> {
            throw new IllegalStateException("from execute");
        });
        // The handler has run once the thread the throwable ended is gone.
        made.get(0).join();
        System.out.println(own.submit(ExecutorPools::who).get());
        ExecutorService plain = Executors.newFixedThreadPool(2);
        System.out.println(plain.submit(ExecutorPools::who).get());
        System.out.println(plain.submit(ExecutorPools::who).get());
        pool.close();
        own.close();
        plain.close();
        plain.close();
        System.out.println("closed " + plain.isTerminated());
    }

    static void close() {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        AtomicInteger ran = new AtomicInteger();
        for (int i = 0; i < 5; i++) {
            pool.execute(() -> {
                pause(5);
                ran.incrementAndGet();
            });
        }
        pool.close();
        System.out.println("close waited for " + ran.get() + " tasks");
    }

    static void shutdownNow() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        boolean[] started = new boolean[1];
        Future<String> running = pool.submit(() -> {
            started[0] = true;
            try {
                Thread.sleep(60_000);
                return "slept";
            } catch (InterruptedException e) {
                return "interrupted: " + e.getMessage();
            }
        });
        Future<Integer> queued = pool.submit(() -> 2);
        pool.execute(() -> System.out.println("never runs"));
        while (!started[0]) {
            Thread.sleep(1);
        }
        List<Runnable> waiting = pool.shutdownNow();
        System.out.println("waiting " + waiting.size() + " " + running.get() + " " + queued.isDone());
        System.out.println("terminated " + pool.awaitTermination(1, TimeUnit.MINUTES));
    }

    static void closeInterrupted() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(1);
        AtomicBoolean running = new AtomicBoolean();
        pool.execute(() -> {
            running.set(true);
            try {
                Thread.sleep(60_000);
            } catch (InterruptedException e) {
                System.out.println("task interrupted");
            }
        });
        pool.execute(() -> System.out.println("never runs"));
        Thread closer = Thread.currentThread();
        Thread other = new Thread(() -> {
            // Once the first task runs and close() waits for it, with or without a time limit.
            while (!running.get() || closer.getState() != Thread.State.WAITING
                    && closer.getState() != Thread.State.TIMED_WAITING) {
                pause(1);
            }
            closer.interrupt();
        });
        other.start();
        pool.close();
        System.out.println("closed, interrupted " + Thread.interrupted() + " " + pool.isTerminated());
    }

    static void cached() throws Exception {
        ExecutorService pool = Executors.newCachedThreadPool();
        Thread[] worker = new Thread[1];
        String first = pool.submit(() -> {
            worker[0] = Thread.currentThread();
            return who();
        }).get();
        // Idle: waiting for its next task, with a time limit.
        while (worker[0].getState() != Thread.State.TIMED_WAITING) {
            pause(1);
        }
        String second = pool.submit(ExecutorPools::who).get();
        System.out.println(first.equals(second) ? "an idle thread is reused" : first + " " + second);
        List<Callable<String>> naps = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            int n = i;
            naps.add(() -> {
                pause(20);
                return "" + n;
            });
        }
        StringBuilder all = new StringBuilder();
        for (Future<String> future : pool.invokeAll(naps)) {
            all.append(future.get()).append(' ');
        }
        System.out.println(all.toString().trim());
        pool.close();
        System.out.println("cached closed " + pool.isTerminated());
    }

    static void invoke() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Callable<String>> mixed = List.of(() -> "a", () -> {
            throw new IllegalStateException("b failed");
        }, () -> "c");
        for (Future<String> future : pool.invokeAll(mixed)) {
            System.out.println(future.state() + " " + outcome(future));
        }
        List<Callable<String>> slow = List.of(() -> "quick", () -> {
            Thread.sleep(60_000);
            return "slow";
        });
        for (Future<String> future : pool.invokeAll(slow, 5, TimeUnit.SECONDS)) {
            System.out.println(future.state() + " " + outcome(future));
        }
        String winner = pool.invokeAny(List.of((Callable<String>) () -> {
            throw new IllegalStateException("first");
        }, () -> {
            Thread.sleep(10);
            return "second wins";
        }, () -> {
            Thread.sleep(60_000);
            return "third";
        }));
        System.out.println(winner);
        try {
            pool.invokeAny(List.of((Callable<String>) () -> {
                throw new IllegalStateException("none");
            }));
        } catch (ExecutionException e) {
            System.out.println("invokeAny failed: " + e.getMessage());
        }
        try {
            pool.invokeAny(List.<Callable<String>>of());
        } catch (IllegalArgumentException e) {
            System.out.println("invokeAny of nothing");
        }
        try {
            pool.invokeAny(List.of((Callable<String>) () -> {
                Thread.sleep(60_000);
                return "late";
            }), 10, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            System.out.println("invokeAny timed out");
        }
        pool.close();
    }

    /** A fixed pool queues for the threads it has; a shutdown during the factory refuses. */
    static void factories() throws Exception {
        int[] asked = new int[1];
        ExecutorService limited = Executors.newFixedThreadPool(3, task -> asked[0]++ == 0 ? new Thread(task) : null);
        for (int i = 0; i < 3; i++) {
            int number = i;
            System.out.println("limited " + limited.submit(() -> number).get());
        }
        limited.close();
        ExecutorService[] closing = new ExecutorService[1];
        closing[0] = Executors.newFixedThreadPool(1, task -> {
            closing[0].shutdown();
            return new Thread(task);
        });
        try {
            closing[0].execute(() -> System.out.println("must not run"));
        } catch (RejectedExecutionException e) {
            System.out.println("refused after shutdown in the factory");
        }
        closing[0].close();
    }

    public static void main(String[] args) throws Exception {
        callable();
        factories();
        fixed();
        names();
        close();
        shutdownNow();
        closeInterrupted();
        cached();
        invoke();
    }
}

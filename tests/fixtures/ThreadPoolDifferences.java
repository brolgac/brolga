import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Where this library's {@code ThreadPoolExecutor} does something else than OpenJDK 25's. The
 * test compares the output with what this library prints; each case says what the JVM does.
 */
public class ThreadPoolDifferences {
    static String state(ThreadPoolExecutor pool) {
        return "pool " + pool.getPoolSize() + " active " + pool.getActiveCount() + " queued "
                + pool.getQueue().size() + " completed " + pool.getCompletedTaskCount() + " shutdown "
                + pool.isShutdown() + " terminating " + pool.isTerminating() + " terminated " + pool.isTerminated();
    }

    static void join(Thread thread) throws InterruptedException {
        thread.join(60_000);
        if (thread.isAlive()) {
            throw new AssertionError(thread.getName() + " still runs");
        }
    }

    /**
     * An {@code afterExecute} that throws after a task that ended normally is called once. The
     * JVM calls it a second time, with the exception the first call threw.
     */
    static void afterExecuteThatThrows() throws Exception {
        List<Thread> made = new ArrayList<>();
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), work -> {
            Thread thread = new Thread(work);
            thread.setUncaughtExceptionHandler((t, e) -> System.out.println("uncaught: " + e.getMessage()));
            made.add(thread);
            return thread;
        }) {
            @Override
            protected void afterExecute(Runnable task, Throwable thrown) {
                System.out.println("afterExecute " + thrown);
                throw new IllegalStateException("after");
            }
        };
        pool.execute(() -> System.out.println("task"));
        join(made.get(0));
        pool.shutdownNow();
        if (!pool.awaitTermination(1, TimeUnit.MINUTES)) {
            throw new AssertionError("not terminated");
        }
    }

    /**
     * {@code close} waits with no time limit, so that a pool that cannot terminate gets the
     * deadlock report, and calls only {@code shutdown} of a subclass (and {@code shutdownNow}
     * when interrupted). The JVM's {@code close} is the one {@code ExecutorService} documents,
     * which also calls {@code isTerminated} before and {@code awaitTermination(1, DAYS)} after.
     */
    static void closeOfASubclass() {
        List<String> calls = new ArrayList<>();
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>()) {
            @Override
            public void shutdown() {
                calls.add("shutdown");
                super.shutdown();
            }

            @Override
            public boolean isTerminated() {
                calls.add("isTerminated");
                return super.isTerminated();
            }

            @Override
            public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
                calls.add("awaitTermination " + timeout + " " + unit);
                return super.awaitTermination(timeout, unit);
            }
        };
        pool.close();
        pool.close();
        System.out.println("close calls " + calls);
    }

    /**
     * A factory that runs the pool's {@code Runnable} itself, and makes no thread, runs nothing:
     * the task stays queued, as for any factory that makes no thread. On the JVM the task runs
     * on the calling thread inside {@code newThread}, which then waits in the queue; when the
     * task shuts the pool down, the JVM rejects the task it has just run and reports a pool that
     * was terminated as terminating again.
     */
    static void factoryThatRunsTheWorker() {
        ThreadPoolExecutor[] box = new ThreadPoolExecutor[1];
        int[] asked = new int[1];
        BlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, queue, work -> {
            if (++asked[0] > 10) {
                throw new AssertionError("asked without end");
            }
            work.run();
            return null;
        });
        box[0] = pool;
        pool.execute(() -> {
            System.out.println("the task ran");
            box[0].shutdown();
        });
        System.out.println("a factory that runs the worker: asked " + asked[0] + " " + state(pool));
        System.out.println("left " + pool.shutdownNow().size() + " " + state(pool));
    }

    /**
     * A pool thread's {@code Runnable} run a second time returns at once. On the JVM the second
     * run is one more worker that the pool does not count, and it takes tasks from the queue.
     */
    static void workerRunTwice() throws Exception {
        List<Thread> made = new ArrayList<>();
        List<Runnable> works = new ArrayList<>();
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), work -> {
            Thread thread = new Thread(work);
            made.add(thread);
            works.add(work);
            return thread;
        });
        CountDownLatch ran = new CountDownLatch(1);
        pool.execute(ran::countDown);
        if (!ran.await(1, TimeUnit.MINUTES)) {
            throw new AssertionError("the task did not run");
        }
        Thread second = new Thread(works.get(0));
        second.start();
        join(second);
        System.out.println("a second run of a pool thread's task ended: " + state(pool));
        pool.shutdown();
        if (!pool.awaitTermination(1, TimeUnit.MINUTES)) {
            throw new AssertionError("not terminated");
        }
        join(made.get(0));
    }

    /** A task equal to every other of its class. */
    static final class Alike implements Runnable {
        final String name;
        final List<String> ran;

        Alike(String name, List<String> ran) {
            this.name = name;
            this.ran = ran;
        }

        @Override
        public void run() {
            ran.add(name);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Alike;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }

    /**
     * When the queue's {@code offer} shuts the pool down, the task that was offered is taken
     * back and rejected, also when an equal task was queued before it. The JVM takes back by
     * {@code equals}: it removes the earlier task, rejects the later one and then runs it.
     */
    static void rejectedTaskWithAnEqualOneQueued() throws Exception {
        List<String> ran = new ArrayList<>();
        ThreadPoolExecutor[] box = new ThreadPoolExecutor[1];
        boolean[] armed = new boolean[1];
        LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>() {
            private static final long serialVersionUID = 1;

            @Override
            public boolean offer(Runnable task) {
                boolean taken = super.offer(task);
                if (armed[0]) {
                    armed[0] = false;
                    box[0].shutdown();
                }
                return taken;
            }
        };
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, queue);
        box[0] = pool;
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        pool.execute(() -> {
            started.countDown();
            try {
                if (!release.await(1, TimeUnit.MINUTES)) {
                    throw new AssertionError("never released");
                }
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        if (!started.await(1, TimeUnit.MINUTES)) {
            throw new AssertionError("the task did not start");
        }
        pool.execute(new Alike("earlier", ran));
        armed[0] = true;
        String outcome;
        try {
            pool.execute(new Alike("later", ran));
            outcome = "taken";
        } catch (RejectedExecutionException e) {
            outcome = "rejected";
        }
        release.countDown();
        if (!pool.awaitTermination(1, TimeUnit.MINUTES)) {
            throw new AssertionError("not terminated");
        }
        System.out.println("an offer that shuts down, with an equal task queued: later " + outcome + ", ran " + ran);
    }

    /**
     * A factory that submits a task and then shuts the pool down before it returns its thread:
     * the task the thread was made for is rejected, and the thread is started to run what is
     * queued, so the pool terminates. The JVM drops the thread, and the queued task is left
     * with no thread to run it.
     */
    static void factoryThatSubmitsAndShutsDown() throws Exception {
        ThreadPoolExecutor[] box = new ThreadPoolExecutor[1];
        List<String> ran = new ArrayList<>();
        int[] asked = new int[1];
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), work -> {
            if (++asked[0] > 10) {
                throw new AssertionError("asked without end");
            }
            box[0].execute(() -> ran.add("inner"));
            box[0].shutdown();
            return new Thread(work);
        });
        box[0] = pool;
        String outcome;
        try {
            pool.execute(() -> ran.add("outer"));
            outcome = "taken";
        } catch (RejectedExecutionException e) {
            outcome = "rejected";
        }
        System.out.println("a factory that submits and shuts down: outer " + outcome + ", terminated "
                + pool.awaitTermination(1, TimeUnit.MINUTES) + ", ran " + ran + ", asked " + asked[0]);
    }

    /**
     * A thread whose {@code start} starts it, waits for it to end and then throws: the pool has
     * no thread and none being made afterwards, and terminates. OpenJDK 25's pool starts its
     * threads without calling an override of {@code start}, so there the task is simply taken.
     */
    static void startThatRunsAndThrows() throws Exception {
        ThreadPoolExecutor[] box = new ThreadPoolExecutor[1];
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(),
                work -> new Thread(work) {
                    @Override
                    public void start() {
                        super.start();
                        try {
                            ThreadPoolDifferences.join(this);
                        } catch (InterruptedException e) {
                            throw new AssertionError(e);
                        }
                        throw new IllegalStateException("start");
                    }
                });
        box[0] = pool;
        String outcome;
        try {
            pool.execute(() -> box[0].shutdown());
            outcome = "taken";
        } catch (IllegalStateException e) {
            outcome = "threw " + e.getMessage();
        }
        System.out.println("a start that runs the thread and throws: " + outcome + " " + state(pool)
                + ", prestart " + pool.prestartCoreThread());
    }

    /**
     * A timed {@code invokeAny} on an executor that cancels what it is given ends at once with
     * the cancellation as its failure. The JVM waits there with no time limit.
     */
    static void invokeAnyOnAnExecutorThatCancels() throws Exception {
        AbstractExecutorService cancelling = new AbstractExecutorService() {
            @Override
            public void execute(Runnable task) {
                ((Future<?>) task).cancel(false);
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
                return false;
            }
        };
        String outcome;
        try {
            outcome = cancelling.invokeAny(List.<Callable<String>>of(() -> "a", () -> "b"), 1, TimeUnit.DAYS);
        } catch (ExecutionException e) {
            outcome = "failed with " + e.getCause().getClass().getSimpleName();
        }
        System.out.println("invokeAny on an executor that cancels: " + outcome);
    }

    public static void main(String[] args) throws Exception {
        afterExecuteThatThrows();
        closeOfASubclass();
        factoryThatRunsTheWorker();
        workerRunTwice();
        rejectedTaskWithAnEqualOneQueued();
        factoryThatSubmitsAndShutsDown();
        startThatRunsAndThrows();
        invokeAnyOnAnExecutorThatCancels();
    }
}

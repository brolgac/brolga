import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code ThreadPoolExecutor}: arguments, the order in which a task gets a thread, the queue or a
 * rejection, the four handlers, the hooks, the counts, resizing while running, every way a
 * thread or a waiter leaves, and what {@code Executors} makes. Each case lets one thing happen
 * at a time and prints only what is then certain.
 */
public class ThreadPoolMethods {
    /** The steps a wait may take before it counts as stuck. */
    static final int LIMIT = 60_000;

    interface Call {
        Object call() throws Exception;
    }

    static String mask(String text) {
        return text.replaceAll("@[0-9a-f]+", "@#");
    }

    static String run(Call call) {
        try {
            return String.valueOf(call.call());
        } catch (Throwable thrown) {
            String message = thrown.getMessage();
            return "threw " + thrown.getClass().getSimpleName() + (message == null ? "" : ": " + mask(message));
        }
    }

    static String state(ThreadPoolExecutor pool) {
        return "pool " + pool.getPoolSize() + " active " + pool.getActiveCount() + " queued "
                + pool.getQueue().size() + " tasks " + pool.getTaskCount() + " completed "
                + pool.getCompletedTaskCount() + " largest " + pool.getLargestPoolSize() + " shutdown "
                + pool.isShutdown() + " terminating " + pool.isTerminating() + " terminated " + pool.isTerminated();
    }

    interface Condition {
        boolean holds();
    }

    static void until(String what, Condition condition) {
        for (int step = 0; !condition.holds(); step++) {
            if (step > LIMIT) {
                throw new AssertionError("still waiting for " + what);
            }
            try {
                Thread.sleep(1);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
    }

    static void await(CountDownLatch latch) {
        try {
            if (!latch.await(1, TimeUnit.MINUTES)) {
                throw new AssertionError("latch not opened");
            }
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    static void terminate(ThreadPoolExecutor pool) throws InterruptedException {
        if (!pool.awaitTermination(1, TimeUnit.MINUTES)) {
            throw new AssertionError("not terminated: " + state(pool));
        }
    }

    /** Whether a thread waits with nothing to do. */
    static boolean parked(Thread thread) {
        Thread.State state = thread.getState();
        return state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING;
    }

    /** Makes named threads, keeps them, and prints what escapes one. */
    static final class Threads implements ThreadFactory {
        final String prefix;
        final List<Thread> made = new ArrayList<>();

        Threads(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(Runnable work) {
            Thread thread = new Thread(work, prefix + (made.size() + 1));
            thread.setUncaughtExceptionHandler(
                    (t, e) -> System.out.println("uncaught in " + t.getName() + ": " + e.getMessage()));
            made.add(thread);
            return thread;
        }

        void joinAll() throws InterruptedException {
            for (Thread thread : new ArrayList<>(made)) {
                thread.join(60_000);
                if (thread.isAlive()) {
                    throw new AssertionError(thread.getName() + " still runs");
                }
            }
        }
    }

    /** A task that says it started and then waits to be released. */
    static final class Held implements Runnable {
        final String name;
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release;
        final AtomicInteger interrupted = new AtomicInteger();

        Held(String name, CountDownLatch release) {
            this.name = name;
            this.release = release;
        }

        @Override
        public void run() {
            started.countDown();
            try {
                if (!release.await(1, TimeUnit.MINUTES)) {
                    throw new AssertionError("never released");
                }
            } catch (InterruptedException e) {
                interrupted.incrementAndGet();
            }
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static Runnable named(String name) {
        return new Runnable() {
            @Override
            public void run() {
                System.out.println(name + " ran");
            }

            @Override
            public String toString() {
                return name;
            }
        };
    }

    static void arguments() {
        BlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
        ThreadFactory factory = Executors.defaultThreadFactory();
        RejectedExecutionHandler handler = new ThreadPoolExecutor.DiscardPolicy();
        TimeUnit seconds = TimeUnit.SECONDS;
        System.out.println("core -1: " + run(() -> new ThreadPoolExecutor(-1, 1, 0, seconds, queue)));
        System.out.println("max 0: " + run(() -> new ThreadPoolExecutor(0, 0, 0, seconds, queue, factory)));
        System.out.println("max below core: " + run(() -> new ThreadPoolExecutor(2, 1, 0, seconds, queue, handler)));
        System.out.println("time -1: " + run(() -> new ThreadPoolExecutor(1, 1, -1, seconds, queue, factory, handler)));
        System.out.println("no unit: " + run(() -> new ThreadPoolExecutor(1, 1, 0, null, queue)));
        System.out.println("no queue: " + run(() -> new ThreadPoolExecutor(1, 1, 0, seconds, null)));
        System.out.println("no factory: "
                + run(() -> new ThreadPoolExecutor(1, 1, 0, seconds, queue, (ThreadFactory) null)));
        System.out.println("no handler: "
                + run(() -> new ThreadPoolExecutor(1, 1, 0, seconds, queue, (RejectedExecutionHandler) null)));
        System.out.println("no factory, a handler: "
                + run(() -> new ThreadPoolExecutor(1, 1, 0, seconds, queue, null, handler)));
        System.out.println("a factory, no handler: "
                + run(() -> new ThreadPoolExecutor(1, 1, 0, seconds, queue, factory, null)));
        System.out.println("bad size before a null: " + run(() -> new ThreadPoolExecutor(-1, 1, 0, null, null)));
        System.out.println("bad time before a null: " + run(() -> new ThreadPoolExecutor(1, 1, -1, null, null)));
        System.out.println("sizes in order: " + run(() -> new ThreadPoolExecutor(-1, 0, -1, seconds, queue)) + "; "
                + run(() -> new ThreadPoolExecutor(0, 0, -1, seconds, queue)) + "; "
                + run(() -> new ThreadPoolExecutor(2, 1, -1, seconds, queue)));
        System.out.println("largest sizes: " + run(() -> {
            ThreadPoolExecutor pool = new ThreadPoolExecutor(Integer.MAX_VALUE, Integer.MAX_VALUE, Long.MAX_VALUE,
                    TimeUnit.DAYS, queue);
            pool.setCorePoolSize(Integer.MAX_VALUE - 1);
            pool.setMaximumPoolSize(Integer.MAX_VALUE);
            return pool.getCorePoolSize() + " " + pool.getMaximumPoolSize() + " "
                    + pool.getKeepAliveTime(TimeUnit.NANOSECONDS) + " " + pool.getKeepAliveTime(TimeUnit.DAYS) + " "
                    + pool.prestartCoreThread() + " " + pool.getPoolSize() + " " + pool.shutdownNow().size();
        }));

        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 2, 5, seconds, queue, factory, handler);
        System.out.println("made: " + pool.getCorePoolSize() + " " + pool.getMaximumPoolSize() + " "
                + pool.getKeepAliveTime(TimeUnit.MILLISECONDS) + " " + pool.allowsCoreThreadTimeOut() + " "
                + (pool.getQueue() == queue) + " " + (pool.getThreadFactory() == factory) + " "
                + (pool.getRejectedExecutionHandler() == handler) + " " + state(pool));
        System.out.println(mask(pool.toString()));
        System.out.println("setCorePoolSize -1: " + run(() -> {
            pool.setCorePoolSize(-1);
            return pool.getCorePoolSize();
        }));
        System.out.println("setCorePoolSize 3: " + run(() -> {
            pool.setCorePoolSize(3);
            return pool.getCorePoolSize();
        }));
        System.out.println("setCorePoolSize 2, 0: " + run(() -> {
            pool.setCorePoolSize(2);
            int two = pool.getCorePoolSize();
            pool.setCorePoolSize(0);
            return two + " " + pool.getCorePoolSize();
        }));
        pool.setCorePoolSize(2);
        for (int size : new int[] {0, -1, 1, 2, Integer.MAX_VALUE}) {
            System.out.println("setMaximumPoolSize " + size + ": " + run(() -> {
                pool.setMaximumPoolSize(size);
                return pool.getMaximumPoolSize();
            }));
        }
        System.out.println("setKeepAliveTime -1: " + run(() -> {
            pool.setKeepAliveTime(-1, seconds);
            return "set";
        }) + "; -1 and no unit: " + run(() -> {
            pool.setKeepAliveTime(-1, null);
            return "set";
        }) + "; no unit: " + run(() -> {
            pool.setKeepAliveTime(1, null);
            return "set";
        }) + "; still " + pool.getKeepAliveTime(seconds));
        System.out.println("setKeepAliveTime 0: " + run(() -> {
            pool.setKeepAliveTime(0, seconds);
            return pool.getKeepAliveTime(TimeUnit.NANOSECONDS);
        }));
        System.out.println("allowCoreThreadTimeOut with no time: " + run(() -> {
            pool.allowCoreThreadTimeOut(true);
            return pool.allowsCoreThreadTimeOut();
        }) + "; false: " + run(() -> {
            pool.allowCoreThreadTimeOut(false);
            return pool.allowsCoreThreadTimeOut();
        }));
        pool.setKeepAliveTime(1500, TimeUnit.MILLISECONDS);
        pool.allowCoreThreadTimeOut(true);
        System.out.println("allowed: " + pool.allowsCoreThreadTimeOut() + " " + pool.getKeepAliveTime(seconds) + " "
                + pool.getKeepAliveTime(TimeUnit.MILLISECONDS) + " " + pool.getKeepAliveTime(TimeUnit.MICROSECONDS));
        System.out.println("no time once allowed: " + run(() -> {
            pool.setKeepAliveTime(0, seconds);
            return "set";
        }) + "; " + run(() -> {
            pool.setKeepAliveTime(0, TimeUnit.DAYS);
            return "set";
        }) + "; still " + pool.getKeepAliveTime(TimeUnit.MILLISECONDS));
        System.out.println("getKeepAliveTime, no unit: " + run(() -> pool.getKeepAliveTime(null)).startsWith("threw NullPointerException"));
        System.out.println("setThreadFactory null: " + run(() -> {
            pool.setThreadFactory(null);
            return "set";
        }) + "; setRejectedExecutionHandler null: " + run(() -> {
            pool.setRejectedExecutionHandler(null);
            return "set";
        }));
        ThreadFactory other = Thread::new;
        RejectedExecutionHandler abort = new ThreadPoolExecutor.AbortPolicy();
        pool.setThreadFactory(other);
        pool.setRejectedExecutionHandler(abort);
        System.out.println("set: " + (pool.getThreadFactory() == other) + " "
                + (pool.getRejectedExecutionHandler() == abort));
        System.out.println("execute null: " + run(() -> {
            pool.execute(null);
            return "taken";
        }) + "; submit null: " + run(() -> pool.submit((Runnable) null)) + "; "
                + run(() -> pool.submit((Callable<String>) null)) + "; remove null: " + run(() -> pool.remove(null)));
        System.out.println("awaitTermination, no unit: "
                + run(() -> pool.awaitTermination(0, null)).startsWith("threw NullPointerException") + " " + state(pool));
        pool.shutdown();
        System.out.println("shut down with no thread: " + state(pool) + " " + mask(pool.toString()));
        System.out.println("awaitTermination, no unit, terminated: "
                + run(() -> pool.awaitTermination(0, null)).startsWith("threw NullPointerException"));
        System.out.println("rejected: " + run(() -> {
            pool.execute(named("late"));
            return "taken";
        }));
        System.out.println("prestart when terminated: " + pool.prestartCoreThread() + " "
                + pool.prestartAllCoreThreads() + " " + pool.shutdownNow() + " " + state(pool));
        System.out.println("default handler: "
                + new ThreadPoolExecutor(1, 1, 0, seconds, queue).getRejectedExecutionHandler().getClass().getName());
    }

    static void fromExecutors() throws Exception {
        ExecutorService fixed = Executors.newFixedThreadPool(3);
        ExecutorService cached = Executors.newCachedThreadPool();
        ExecutorService single = Executors.newSingleThreadExecutor();
        System.out.println("fixed is a pool " + (fixed instanceof ThreadPoolExecutor) + ", cached "
                + (cached instanceof ThreadPoolExecutor) + ", single " + (single instanceof ThreadPoolExecutor));
        ThreadPoolExecutor pool = (ThreadPoolExecutor) fixed;
        System.out.println("fixed: " + pool.getClass().getName() + " " + pool.getCorePoolSize() + " "
                + pool.getMaximumPoolSize() + " " + pool.getKeepAliveTime(TimeUnit.NANOSECONDS) + " "
                + pool.allowsCoreThreadTimeOut() + " " + pool.getQueue().getClass().getName() + " "
                + pool.getQueue().remainingCapacity() + " " + pool.getRejectedExecutionHandler().getClass().getName());
        pool.setCorePoolSize(1);
        pool.setMaximumPoolSize(1);
        System.out.println("fixed resized: " + pool.getCorePoolSize() + " " + pool.getMaximumPoolSize());
        pool = (ThreadPoolExecutor) cached;
        System.out.println("cached: " + pool.getClass().getName() + " " + pool.getCorePoolSize() + " "
                + pool.getMaximumPoolSize() + " " + pool.getKeepAliveTime(TimeUnit.SECONDS) + " "
                + pool.getQueue().getClass().getName());
        System.out.println("single runs: " + single.submit(() -> Thread.currentThread().getName()).get(1, TimeUnit.MINUTES));
        for (ExecutorService executor : new ExecutorService[] {fixed, cached, single}) {
            executor.shutdown();
            System.out.println("terminated " + executor.awaitTermination(1, TimeUnit.MINUTES) + " "
                    + executor.isShutdown() + " " + executor.isTerminated());
        }
        System.out.println("fixed 0: " + run(() -> Executors.newFixedThreadPool(0)) + "; -1: "
                + run(() -> Executors.newFixedThreadPool(-1)) + "; no factory: "
                + run(() -> Executors.newFixedThreadPool(1, null)) + "; "
                + run(() -> Executors.newCachedThreadPool(null)) + "; "
                + run(() -> Executors.newSingleThreadExecutor(null)));
    }

    /** A pool that reports each documented call into it. */
    static final class Hooked extends ThreadPoolExecutor {
        int executes;
        int tasksMade;
        boolean telling = true;

        Hooked(int core, int max, BlockingQueue<Runnable> queue, ThreadFactory factory) {
            super(core, max, 1, TimeUnit.DAYS, queue, factory);
        }

        @Override
        public void execute(Runnable command) {
            executes++;
            super.execute(command);
        }

        @Override
        protected <T> RunnableFuture<T> newTaskFor(Callable<T> callable) {
            tasksMade++;
            return super.newTaskFor(callable);
        }

        @Override
        protected <T> RunnableFuture<T> newTaskFor(Runnable runnable, T value) {
            tasksMade++;
            return super.newTaskFor(runnable, value);
        }

        @Override
        protected void beforeExecute(Thread thread, Runnable task) {
            if (telling) {
                System.out.println("before " + task + " on its thread " + (thread == Thread.currentThread()) + ": "
                        + state(this));
            }
            super.beforeExecute(thread, task);
        }

        @Override
        protected void afterExecute(Runnable task, Throwable thrown) {
            super.afterExecute(task, thrown);
            if (telling) {
                System.out.println("after " + task + " " + thrown + ": " + state(this));
            }
        }

        @Override
        protected void terminated() {
            System.out.println("terminated: " + state(this));
            super.terminated();
        }

        @Override
        public String toString() {
            return "Hooked" + super.toString().substring(super.toString().indexOf('['));
        }

        @SuppressWarnings({"deprecation", "removal"})
        void finalizeNow() {
            finalize();
        }
    }

    static void hooksAndCounts() throws Exception {
        Threads threads = new Threads("hook-");
        Hooked pool = new Hooked(1, 1, new LinkedBlockingQueue<>(), threads);
        pool.execute(new Runnable() {
            @Override
            public void run() {
                System.out.println("task on " + Thread.currentThread().getName() + ": " + state(pool));
            }

            @Override
            public String toString() {
                return "first";
            }
        });
        until("the first task", () -> pool.getCompletedTaskCount() == 1 && pool.getActiveCount() == 0);
        System.out.println("idle: " + state(pool) + " " + pool);
        pool.execute(new Runnable() {
            @Override
            public void run() {
                throw new IllegalStateException("second failed");
            }

            @Override
            public String toString() {
                return "second";
            }
        });
        threads.made.get(0).join(60_000);
        until("the replacement", () -> threads.made.size() == 2 && pool.getActiveCount() == 0);
        System.out.println("replaced: " + state(pool) + " threads made " + threads.made.size());
        pool.telling = false;
        Future<String> failing = pool.submit(() -> {
            throw new IllegalStateException("kept by the future");
        });
        System.out.println("submitted: " + run(() -> failing.get(1, TimeUnit.MINUTES)));
        until("the third task", () -> pool.getCompletedTaskCount() == 3);
        System.out.println("a future keeps its failure: threads made " + threads.made.size() + " executes "
                + pool.executes + " tasks made " + pool.tasksMade);
        System.out.println("invokeAll " + pool.invokeAll(List.<Callable<String>>of(() -> "a", () -> "b"), 1, TimeUnit.MINUTES).size()
                + " invokeAny " + pool.invokeAny(List.<Callable<String>>of(() -> "c"), 1, TimeUnit.MINUTES) + " submit "
                + pool.submit(() -> {}, "d").get(1, TimeUnit.MINUTES) + ": executes " + pool.executes + " tasks made " + pool.tasksMade);
        until("seven tasks", () -> pool.getCompletedTaskCount() == 7 && pool.getActiveCount() == 0);
        pool.telling = true;
        pool.finalizeNow();
        System.out.println("finalize leaves it running: " + pool.isShutdown());
        pool.shutdown();
        terminate(pool);
        threads.joinAll();
        System.out.println("after: " + state(pool) + " " + pool);
    }

    /** A thread for each task up to the core size, then the queue, then threads up to the maximum. */
    static void sizes() throws Exception {
        Threads threads = new Threads("size-");
        CountDownLatch release = new CountDownLatch(1);
        ThreadPoolExecutor pool =
                new ThreadPoolExecutor(1, 2, 1, TimeUnit.DAYS, new ArrayBlockingQueue<>(1), threads);
        Held one = new Held("one", release);
        Held two = new Held("two", release);
        Held three = new Held("three", release);
        pool.execute(one);
        await(one.started);
        System.out.println("one: " + state(pool));
        pool.execute(two);
        System.out.println("two is queued: " + state(pool) + " " + pool.getQueue());
        pool.execute(three);
        await(three.started);
        System.out.println("three has a thread: " + state(pool) + " " + mask(pool.toString()));
        System.out.println("four: " + run(() -> {
            pool.execute(named("four"));
            return "taken";
        }));
        release.countDown();
        until("three tasks", () -> pool.getCompletedTaskCount() == 3);
        System.out.println("done: pool " + pool.getPoolSize() + " largest " + pool.getLargestPoolSize()
                + " two ran " + (two.started.getCount() == 0));
        pool.shutdown();
        terminate(pool);
        threads.joinAll();
        System.out.println("threads made " + threads.made.size() + " " + state(pool));

        Threads eager = new Threads("eager-");
        ThreadPoolExecutor wide = new ThreadPoolExecutor(2, 2, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), eager);
        CountDownLatch first = new CountDownLatch(1);
        wide.execute(first::countDown);
        await(first);
        until("an idle thread", () -> parked(eager.made.get(0)) && wide.getCompletedTaskCount() == 1);
        CountDownLatch second = new CountDownLatch(1);
        wide.execute(second::countDown);
        await(second);
        System.out.println("below the core size a task gets a new thread: " + eager.made.size() + " pool "
                + wide.getPoolSize());
        wide.shutdown();
        terminate(wide);

        Threads lone = new Threads("lone-");
        ThreadPoolExecutor none = new ThreadPoolExecutor(0, 3, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), lone);
        CountDownLatch open = new CountDownLatch(1);
        Held a = new Held("a", open);
        none.execute(a);
        none.execute(new Held("b", open));
        none.execute(new Held("c", open));
        await(a.started);
        System.out.println("no core threads and a queue with room: " + state(none) + " threads made "
                + lone.made.size());
        open.countDown();
        none.shutdown();
        terminate(none);
        System.out.println("all ran: " + state(none));

        Threads direct = new Threads("direct-");
        ThreadPoolExecutor handing =
                new ThreadPoolExecutor(0, 2, 1, TimeUnit.DAYS, new SynchronousQueue<>(), direct);
        CountDownLatch gate = new CountDownLatch(1);
        Held x = new Held("x", gate);
        Held y = new Held("y", gate);
        handing.execute(x);
        handing.execute(y);
        await(x.started);
        await(y.started);
        System.out.println("a queue that holds nothing: " + state(handing) + "; a third: " + run(() -> {
            handing.execute(named("z"));
            return "taken";
        }));
        gate.countDown();
        until("two idle threads", () -> handing.getCompletedTaskCount() == 2 && parked(direct.made.get(0))
                && parked(direct.made.get(1)));
        CountDownLatch reused = new CountDownLatch(1);
        handing.execute(reused::countDown);
        await(reused);
        System.out.println("an idle thread takes the next: threads made " + direct.made.size());
        handing.shutdown();
        terminate(handing);
        direct.joinAll();
        System.out.println("handing over: " + state(handing));

        Threads lasting = new Threads("lasting-");
        ThreadPoolExecutor patient = new ThreadPoolExecutor(0, Integer.MAX_VALUE, Long.MAX_VALUE,
                TimeUnit.NANOSECONDS, new SynchronousQueue<>(), lasting);
        CountDownLatch once = new CountDownLatch(1);
        patient.execute(once::countDown);
        await(once);
        until("an idle thread", () -> patient.getActiveCount() == 0 && parked(lasting.made.get(0)));
        CountDownLatch more = new CountDownLatch(1);
        patient.execute(more::countDown);
        await(more);
        System.out.println("the longest keep-alive time keeps an idle thread: threads made " + lasting.made.size()
                + " " + patient.getKeepAliveTime(TimeUnit.NANOSECONDS));
        patient.shutdown();
        terminate(patient);
    }

    static void prestarting() throws Exception {
        Threads threads = new Threads("pre-");
        ThreadPoolExecutor pool = new ThreadPoolExecutor(3, 5, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), threads);
        System.out.println("prestartCoreThread " + pool.prestartCoreThread() + " pool " + pool.getPoolSize());
        System.out.println("prestartAllCoreThreads " + pool.prestartAllCoreThreads() + " pool " + pool.getPoolSize()
                + ", again " + pool.prestartAllCoreThreads() + " " + pool.prestartCoreThread());
        until("idle threads", () -> threads.made.stream().allMatch(ThreadPoolMethods::parked));
        System.out.println("started and idle: " + state(pool));
        CountDownLatch ran = new CountDownLatch(1);
        pool.execute(ran::countDown);
        await(ran);
        System.out.println("at the core size a task goes to an idle thread: threads made " + threads.made.size());
        pool.shutdown();
        terminate(pool);
        threads.joinAll();
        System.out.println("prestarted threads end at shutdown: " + state(pool));

        Threads filled = new Threads("filled-");
        LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
        CountDownLatch both = new CountDownLatch(2);
        queue.add(both::countDown);
        queue.add(both::countDown);
        ThreadPoolExecutor late = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, queue, filled);
        System.out.println("a queue filled beforehand: " + state(late));
        late.prestartAllCoreThreads();
        await(both);
        until("both tasks", () -> late.getCompletedTaskCount() == 2 && late.getActiveCount() == 0);
        late.shutdown();
        terminate(late);
        System.out.println("ran once a thread was started: " + state(late));
    }

    static void resizing() throws Exception {
        Threads threads = new Threads("grow-");
        CountDownLatch release = new CountDownLatch(1);
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 4, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), threads);
        Held[] held = new Held[5];
        for (int i = 0; i < held.length; i++) {
            held[i] = new Held("held " + i, release);
            pool.execute(held[i]);
        }
        await(held[0].started);
        System.out.println("one thread: " + state(pool));
        pool.setCorePoolSize(3);
        await(held[1].started);
        await(held[2].started);
        System.out.println("a larger core size starts threads for queued tasks: " + state(pool));
        pool.setCorePoolSize(4);
        await(held[3].started);
        System.out.println("larger again: " + state(pool));
        pool.setCorePoolSize(2);
        pool.setMaximumPoolSize(3);
        System.out.println("smaller while all are busy: " + pool.getCorePoolSize() + " " + pool.getMaximumPoolSize()
                + " pool " + pool.getPoolSize());
        release.countDown();
        until("the threads to spare to end", () -> pool.getPoolSize() == 2 && pool.getCompletedTaskCount() == 5
                && pool.getActiveCount() == 0);
        System.out.println("with no keep-alive time the pool falls to its core size: " + state(pool));
        until("two idle threads", () -> threads.made.stream().filter(ThreadPoolMethods::parked).count() == 2);
        pool.setCorePoolSize(1);
        until("one thread to end", () -> pool.getPoolSize() == 1);
        System.out.println("a smaller core size ends an idle thread: " + state(pool));
        pool.setKeepAliveTime(1, TimeUnit.NANOSECONDS);
        pool.allowCoreThreadTimeOut(true);
        until("the last thread to end", () -> pool.getPoolSize() == 0);
        System.out.println("core threads that may time out: " + state(pool));
        CountDownLatch again = new CountDownLatch(1);
        pool.execute(again::countDown);
        await(again);
        until("the thread to end", () -> pool.getPoolSize() == 0 && pool.getCompletedTaskCount() == 6
                && pool.getActiveCount() == 0);
        System.out.println("a task still gets a thread: " + state(pool) + " threads made " + threads.made.size());
        pool.shutdown();
        terminate(pool);
        threads.joinAll();

        Threads many = new Threads("shrink-");
        CountDownLatch gate = new CountDownLatch(1);
        ThreadPoolExecutor wide = new ThreadPoolExecutor(1, 4, 1, TimeUnit.DAYS, new SynchronousQueue<>(), many);
        Held[] busy = new Held[4];
        for (int i = 0; i < busy.length; i++) {
            busy[i] = new Held("busy " + i, gate);
            wide.execute(busy[i]);
        }
        for (Held task : busy) {
            await(task.started);
        }
        wide.setMaximumPoolSize(2);
        System.out.println("a smaller maximum while all are busy: " + state(wide));
        gate.countDown();
        until("the threads over the maximum to end", () -> wide.getPoolSize() == 2
                && wide.getCompletedTaskCount() == 4 && wide.getActiveCount() == 0);
        System.out.println("they end when idle: " + state(wide));
        until("two idle threads", () -> many.made.stream().filter(ThreadPoolMethods::parked).count() == 2);
        wide.setCorePoolSize(0);
        wide.setMaximumPoolSize(1);
        until("one more to end", () -> wide.getPoolSize() == 1);
        System.out.println("a smaller maximum ends an idle thread: " + state(wide));
        wide.setKeepAliveTime(1, TimeUnit.NANOSECONDS);
        until("the last to end", () -> wide.getPoolSize() == 0);
        System.out.println("a shorter keep-alive time ends an idle thread: " + state(wide));
        wide.shutdown();
        terminate(wide);
        many.joinAll();
    }

    static void removing() throws Exception {
        Threads threads = new Threads("remove-");
        CountDownLatch release = new CountDownLatch(1);
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), threads);
        Held running = new Held("running", release);
        pool.execute(running);
        await(running.started);
        Runnable plain = named("plain");
        pool.execute(plain);
        Future<?> kept = pool.submit(named("kept"));
        Future<?> cancelled = pool.submit(named("cancelled"));
        Future<?> alsoCancelled = pool.submit(named("also cancelled"));
        System.out.println("queued: " + state(pool));
        System.out.println("remove " + pool.remove(plain) + " again " + pool.remove(plain) + " the running task "
                + pool.remove(running) + " a submitted task by its runnable " + pool.remove(named("kept")) + ": "
                + state(pool));
        System.out.println("cancel " + cancelled.cancel(false) + " " + alsoCancelled.cancel(true) + ": " + state(pool));
        pool.purge();
        System.out.println("purge: " + state(pool) + " head is kept " + (pool.getQueue().peek() == kept));
        pool.purge();
        System.out.println("remove the future " + pool.remove((Runnable) kept) + ": " + state(pool));
        pool.shutdown();
        System.out.println("shut down while one runs: " + state(pool));
        release.countDown();
        terminate(pool);
        threads.joinAll();
        System.out.println("removed tasks never ran: " + state(pool) + " kept done " + kept.isDone());
    }

    static void shuttingDown() throws Exception {
        Threads threads = new Threads("down-");
        CountDownLatch release = new CountDownLatch(1);
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), threads);
        Held running = new Held("running", release);
        pool.execute(running);
        await(running.started);
        pool.execute(named("queued before shutdown"));
        pool.shutdown();
        pool.shutdown();
        System.out.println("shutdown: " + state(pool) + " " + mask(pool.toString()));
        System.out.println("execute: " + run(() -> {
            pool.execute(named("late"));
            return "taken";
        }));
        System.out.println("awaitTermination 0 " + pool.awaitTermination(0, TimeUnit.SECONDS) + ", -1 "
                + pool.awaitTermination(-1, TimeUnit.DAYS) + ", a nanosecond "
                + pool.awaitTermination(1, TimeUnit.NANOSECONDS) + "; prestart " + pool.prestartCoreThread());
        Thread.currentThread().interrupt();
        System.out.println("interrupted, awaitTermination 0 " + run(() -> pool.awaitTermination(0, TimeUnit.SECONDS))
                + " still " + Thread.interrupted());
        Thread.currentThread().interrupt();
        System.out.println("interrupted, awaitTermination a minute "
                + run(() -> pool.awaitTermination(1, TimeUnit.MINUTES)) + " still " + Thread.interrupted());
        Thread waiter = new Thread(() -> System.out.println("a waiter is interrupted: "
                + run(() -> pool.awaitTermination(1, TimeUnit.DAYS))));
        waiter.start();
        until("the waiter", () -> parked(waiter));
        waiter.interrupt();
        waiter.join(60_000);
        release.countDown();
        terminate(pool);
        threads.joinAll();
        System.out.println("terminated: " + state(pool) + " " + mask(pool.toString()));
        Thread.currentThread().interrupt();
        System.out.println("interrupted, terminated: " + run(() -> pool.awaitTermination(1, TimeUnit.MINUTES)) + " "
                + run(() -> pool.awaitTermination(0, TimeUnit.MINUTES)) + " still " + Thread.interrupted());
        pool.shutdown();
        System.out.println("shutdown again, shutdownNow " + pool.shutdownNow() + ": " + state(pool));

        Threads stopping = new Threads("stop-");
        CountDownLatch never = new CountDownLatch(1);
        ThreadPoolExecutor stopped =
                new ThreadPoolExecutor(2, 2, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), stopping);
        Held first = new Held("first", never);
        Held second = new Held("second", never);
        stopped.execute(first);
        stopped.execute(second);
        await(first.started);
        await(second.started);
        Runnable third = named("third");
        stopped.execute(third);
        Future<?> fourth = stopped.submit(named("fourth"));
        List<Runnable> left = stopped.shutdownNow();
        stopping.joinAll();
        System.out.println("shutdownNow returned " + left.size() + ", the queued tasks in order "
                + (left.get(0) == third && left.get(1) == fourth) + ", a list that can change "
                + left.add(third) + ", not done " + !fourth.isDone() + ", running tasks interrupted "
                + first.interrupted + " " + second.interrupted);
        terminate(stopped);
        System.out.println("stopped: " + state(stopped) + " again " + stopped.shutdownNow());

        Threads idle = new Threads("idle-");
        ThreadPoolExecutor waiting = new ThreadPoolExecutor(2, 2, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), idle);
        waiting.prestartAllCoreThreads();
        until("idle threads", () -> idle.made.stream().allMatch(ThreadPoolMethods::parked));
        System.out.println("shutdownNow with idle threads " + waiting.shutdownNow());
        terminate(waiting);
        idle.joinAll();
        System.out.println("they end: " + state(waiting));

        Threads closing = new Threads("close-");
        ThreadPoolExecutor closed = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), closing);
        CountDownLatch counted = new CountDownLatch(3);
        for (int i = 0; i < 3; i++) {
            closed.execute(counted::countDown);
        }
        closed.close();
        System.out.println("close waits for the tasks: " + counted.getCount() + " " + state(closed));
        closed.close();

        Threads interrupting = new Threads("close-now-");
        ThreadPoolExecutor hurried =
                new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), interrupting);
        Held stuck = new Held("stuck", new CountDownLatch(1));
        hurried.execute(stuck);
        hurried.execute(named("never"));
        await(stuck.started);
        Thread.currentThread().interrupt();
        hurried.close();
        System.out.println("an interrupted close stops the tasks: " + state(hurried) + " still "
                + Thread.interrupted() + ", running task interrupted " + stuck.interrupted);
    }

    /** Prints what a handler is given, then does as another handler does. */
    static final class Telling implements RejectedExecutionHandler {
        final ThreadPoolExecutor.DiscardPolicy then = new ThreadPoolExecutor.DiscardPolicy();
        ThreadPoolExecutor expected;

        @Override
        public void rejectedExecution(Runnable task, ThreadPoolExecutor pool) {
            System.out.println("handler given " + task + " and its pool " + (pool == expected) + " on "
                    + Thread.currentThread().getName() + ": " + state(pool));
            then.rejectedExecution(task, pool);
        }
    }

    static void handlers() throws Exception {
        List<BlockingQueue<Runnable>> queues =
                List.of(new ArrayBlockingQueue<>(2), new LinkedBlockingQueue<>(2), new LinkedBlockingDeque<>(2));
        List<RejectedExecutionHandler> handlers = List.of(new ThreadPoolExecutor.AbortPolicy(),
                new ThreadPoolExecutor.CallerRunsPolicy(), new ThreadPoolExecutor.DiscardPolicy(),
                new ThreadPoolExecutor.DiscardOldestPolicy());
        for (RejectedExecutionHandler handler : handlers) {
            for (BlockingQueue<Runnable> queue : queues) {
                String label = handler.getClass().getSimpleName() + ", " + queue.getClass().getSimpleName();
                Threads threads = new Threads("handler-");
                CountDownLatch release = new CountDownLatch(1);
                ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, queue, threads, handler);
                Held running = new Held("running", release);
                pool.execute(running);
                await(running.started);
                List<String> ran = new ArrayList<>();
                for (String name : new String[] {"a", "b", "c", "d"}) {
                    String result = run(() -> {
                        pool.execute(new Runnable() {
                            @Override
                            public void run() {
                                synchronized (ran) {
                                    ran.add(name + " on " + (Thread.currentThread() == threads.made.get(0)
                                            ? "the pool" : Thread.currentThread().getName()));
                                }
                            }

                            @Override
                            public String toString() {
                                return name;
                            }
                        });
                        return "taken";
                    });
                    System.out.println(label + ": " + name + " " + result + ", queue " + pool.getQueue());
                }
                System.out.println(label + ": " + state(pool));
                pool.shutdown();
                String late = run(() -> {
                    pool.execute(new Runnable() {
                        @Override
                        public void run() {
                            synchronized (ran) {
                                ran.add("late");
                            }
                        }

                        @Override
                        public String toString() {
                            return "late";
                        }
                    });
                    return "taken";
                });
                release.countDown();
                terminate(pool);
                threads.joinAll();
                System.out.println(label + ": after shutdown " + late + "; ran " + ran + "; " + state(pool));
            }
        }

        Threads threads = new Threads("told-");
        Telling telling = new Telling();
        CountDownLatch release = new CountDownLatch(1);
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new SynchronousQueue<>(), threads,
                telling);
        telling.expected = pool;
        Held running = new Held("running", release);
        pool.execute(running);
        await(running.started);
        pool.execute(named("refused while full"));
        pool.shutdown();
        pool.execute(named("refused after shutdown"));
        release.countDown();
        terminate(pool);
        pool.execute(named("refused when terminated"));
        threads.joinAll();

        ThreadPoolExecutor.CallerRunsPolicy callerRuns = new ThreadPoolExecutor.CallerRunsPolicy();
        ThreadPoolExecutor.DiscardOldestPolicy discardOldest = new ThreadPoolExecutor.DiscardOldestPolicy();
        ThreadPoolExecutor.AbortPolicy abort = new ThreadPoolExecutor.AbortPolicy();
        System.out.println("handlers called by the program, on a terminated pool: " + run(() -> {
            callerRuns.rejectedExecution(named("not run"), pool);
            discardOldest.rejectedExecution(named("not run"), pool);
            new ThreadPoolExecutor.DiscardPolicy().rejectedExecution(null, null);
            abort.rejectedExecution(named("aborted"), pool);
            return "returned";
        }));
        Threads open = new Threads("open-");
        ThreadPoolExecutor running2 = new ThreadPoolExecutor(1, 1, 1, TimeUnit.DAYS, new LinkedBlockingQueue<>(), open);
        System.out.println("and on a running one: " + run(() -> {
            callerRuns.rejectedExecution(named("run by the caller"), running2);
            abort.rejectedExecution(named("aborted"), running2);
            return "returned";
        }));
        CountDownLatch resubmitted = new CountDownLatch(1);
        discardOldest.rejectedExecution(resubmitted::countDown, running2);
        await(resubmitted);
        System.out.println("discard-oldest submits again: threads made " + open.made.size());
        System.out.println("null arguments: "
                + run(() -> {
                    abort.rejectedExecution(null, running2);
                    return "returned";
                }).startsWith("threw NullPointerException") + " " + run(() -> {
                    callerRuns.rejectedExecution(named("x"), null);
                    return "returned";
                }).startsWith("threw NullPointerException") + " " + run(() -> {
                    callerRuns.rejectedExecution(null, running2);
                    return "returned";
                }).startsWith("threw NullPointerException") + " " + run(() -> {
                    discardOldest.rejectedExecution(null, running2);
                    return "returned";
                }));
        running2.shutdown();
        terminate(running2);
    }

    public static void main(String[] args) throws Exception {
        arguments();
        fromExecutors();
        hooksAndCounts();
        sizes();
        prestarting();
        resizing();
        removing();
        shuttingDown();
        handlers();
    }
}

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Delayed;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.RunnableScheduledFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code ScheduledThreadPoolExecutor}, the factories of {@code Executors} that make one, and
 * {@code CompletableFuture.delayedExecutor}: delays, periods, cancellation, the shutdown policies,
 * rejection, the hooks and {@code decorateTask}. No line depends on how long anything takes.
 */
public class ScheduledPools {
    interface Body {
        Object run() throws Exception;
    }

    static final Runnable NOTHING = () -> {
    };
    static final TimeUnit MS = TimeUnit.MILLISECONDS;
    static final TimeUnit HOURS = TimeUnit.HOURS;

    static void show(String name, Body body) {
        String result;
        try {
            result = String.valueOf(body.run());
        } catch (IllegalArgumentException | IllegalStateException e) {
            result = e.toString();
        } catch (Exception e) {
            result = e.getClass().getName() + (e.getCause() == null ? "" : " of " + e.getCause());
        }
        System.out.println(name + ": " + result);
    }

    static String state(Future<?> future) {
        return future.state() + (future.isDone() ? " done" : "") + (future.isCancelled() ? " cancelled" : "");
    }

    static boolean ends(ExecutorService pool) throws InterruptedException {
        return pool.awaitTermination(30, TimeUnit.SECONDS);
    }

    static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            System.out.println("interrupted");
        }
    }

    static void arguments() {
        ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(3);
        show("settings", () -> pool.getCorePoolSize() + " " + pool.getMaximumPoolSize() + " "
                + pool.getKeepAliveTime(MS) + " " + pool.getContinueExistingPeriodicTasksAfterShutdownPolicy() + " "
                + pool.getExecuteExistingDelayedTasksAfterShutdownPolicy() + " " + pool.getRemoveOnCancelPolicy());
        show("queue", () -> pool.getQueue() + " " + pool.getQueue().remainingCapacity());
        show("null command", () -> pool.schedule((Runnable) null, 1, MS));
        show("null callable", () -> pool.schedule((Callable<Object>) null, 1, MS));
        show("null unit", () -> pool.schedule(NOTHING, 1, null));
        show("null command at a rate", () -> pool.scheduleAtFixedRate(null, 1, 0, MS));
        show("null unit at a rate", () -> pool.scheduleAtFixedRate(NOTHING, 1, 0, null));
        show("rate of 0", () -> pool.scheduleAtFixedRate(NOTHING, 1, 0, MS));
        show("delay of -1", () -> pool.scheduleWithFixedDelay(NOTHING, 1, -1, MS));
        show("execute null", () -> {
            pool.execute(null);
            return "";
        });
        show("submit null", () -> pool.submit((Runnable) null));
        show("submit null with a result", () -> pool.submit(null, 1));
        show("a queued Runnable without a delay", () -> {
            try {
                return pool.getQueue().add(NOTHING);
            } catch (ClassCastException e) {
                return "ClassCastException";
            }
        });
        show("core size -1", () -> new ScheduledThreadPoolExecutor(-1));
        show("null factory", () -> new ScheduledThreadPoolExecutor(1, (ThreadFactory) null));
        show("null handler", () -> new ScheduledThreadPoolExecutor(1, (RejectedExecutionHandler) null));
        show("factory of a pool of -1", () -> Executors.newScheduledThreadPool(-1));
        show("factory with a null factory", () -> Executors.newSingleThreadScheduledExecutor(null));
        show("unconfigurable null", () -> Executors.unconfigurableScheduledExecutorService(null));
        show("delayed, null unit", () -> CompletableFuture.delayedExecutor(1, null));
        show("delayed, null executor", () -> CompletableFuture.delayedExecutor(1, MS, null));
        pool.shutdown();
    }

    record Other(long delay) implements Delayed {
        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(delay, TimeUnit.NANOSECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            return 0;
        }
    }

    static void tasks() throws Exception {
        ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(2);
        show("results", () -> pool.schedule(() -> 5, 2, MS).get() + " " + pool.schedule(NOTHING, 2, MS).get() + " "
                + pool.submit(NOTHING, "given").get() + " " + pool.submit(() -> 6).get() + " "
                + pool.submit(NOTHING).get() + " " + pool.invokeAll(List.of(() -> 7)).get(0).get() + " "
                + pool.invokeAny(List.of(() -> 8)));
        show("a task that throws", () -> pool.schedule(() -> {
            throw new IllegalStateException("thrown");
        }, 1, MS).get());
        RunnableScheduledFuture<?> one = (RunnableScheduledFuture<?>) pool.schedule(NOTHING, 1, HOURS);
        RunnableScheduledFuture<?> two = (RunnableScheduledFuture<?>) pool.schedule(NOTHING, 2, HOURS);
        RunnableScheduledFuture<?> three = (RunnableScheduledFuture<?>) pool.scheduleAtFixedRate(NOTHING, 3, 1, HOURS);
        show("order", () -> one.compareTo(two) + " " + three.compareTo(two) + " " + one.compareTo(one) + " "
                + one.compareTo(new Other(0)) + " " + one.compareTo(new Other(Long.MAX_VALUE)));
        show("kind", () -> one.isPeriodic() + " " + three.isPeriodic() + " " + (one instanceof FutureTask) + " "
                + one.getDelay(TimeUnit.MINUTES) + " " + three.getDelay(HOURS));
        show("queue", () -> pool.getQueue().size() + " " + (pool.getQueue().peek() == one) + " "
                + pool.getQueue().poll() + " " + pool.getQueue().contains(two) + " " + pool.getPoolSize());
        show("remove", () -> pool.remove(NOTHING) + " " + pool.remove(two) + " " + pool.getQueue().size());
        show("run by hand", () -> {
            two.run();
            return state(two);
        });
        show("cancel", () -> one.cancel(false) + " " + one.cancel(true) + " " + state(one) + " " + pool.getQueue().size());
        show("purge", () -> {
            pool.purge();
            return pool.getQueue().size();
        });
        pool.setRemoveOnCancelPolicy(true);
        show("cancel that removes", () -> pool.getRemoveOnCancelPolicy() + " " + three.cancel(false) + " " + pool.getQueue()
                + " " + state(three));
        pool.close();
        show("closed", () -> pool.isTerminated() + " " + pool.getLargestPoolSize());
    }

    /** Takes tasks out of a long queue, from every place in it, and looks at what is left. */
    static void removals() throws Exception {
        for (boolean purges : new boolean[] {false, true}) {
            ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(0);
            int n = 200;
            Runnable[] tasks = new Runnable[n];
            for (int i = 0; i < n; i++) {
                tasks[i] = (Runnable) pool.schedule(NOTHING, 1 + i * 77 % n, HOURS);
            }
            int gone = 0;
            if (purges) {
                for (int i = 0; i < n; i += 3) {
                    ((Future<?>) tasks[i]).cancel(false);
                }
                pool.purge();
                gone = n - pool.getQueue().size();
            }
            int removed = 0;
            for (int i = 0; i < n; i++) {
                int at = i * 37 % n;
                if (at % 2 == 0 && pool.remove(tasks[at])) {
                    removed++;
                }
            }
            boolean again = pool.remove(tasks[0]);
            boolean right = true;
            for (int i = 0; i < n; i++) {
                right &= pool.getQueue().contains(tasks[i]) == (i % 2 != 0 && !(purges && i % 3 == 0));
            }
            List<Delayed> rest = new ArrayList<>();
            for (Object task : pool.getQueue().toArray()) {
                rest.add((Delayed) task);
            }
            Collections.sort(rest);
            boolean ordered = true;
            for (Delayed next : rest) {
                ordered &= pool.getQueue().peek() == next && pool.remove((Runnable) next);
            }
            System.out.println("purged " + gone + ", removed " + removed + ", again " + again + ", right " + right
                    + ", in order " + ordered + ", left " + pool.getQueue().size());
            pool.shutdown();
        }
    }

    static void delays() throws Exception {
        ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(1);
        List<String> ran = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch all = new CountDownLatch(1);
        pool.execute(() -> await(all));
        ScheduledFuture<?> never = pool.schedule(() -> ran.add("never"), Long.MAX_VALUE, TimeUnit.DAYS);
        ScheduledFuture<?> longAgo = pool.schedule(() -> ran.add("least"), Long.MIN_VALUE, TimeUnit.DAYS);
        pool.schedule(() -> ran.add("later"), 300, MS);
        pool.schedule(() -> ran.add("sooner"), 200, MS);
        pool.schedule(() -> ran.add("negative"), -5, TimeUnit.DAYS);
        pool.schedule(() -> ran.add("zero"), 0, MS);
        pool.execute(() -> ran.add("execute"));
        show("least and most", () -> longAgo.compareTo(never) + " " + (never.getDelay(TimeUnit.DAYS) > 1000));
        never.cancel(false);
        long start = System.nanoTime();
        ScheduledFuture<Boolean> last = pool.schedule(() -> System.nanoTime() - start >= MS.toNanos(310), 310, MS);
        all.countDown();
        show("no sooner than its delay", last::get);
        show("in order", () -> ran);
        pool.shutdown();
        show("a cancelled task holds nothing up", () -> ends(pool));

        ScheduledThreadPoolExecutor none = new ScheduledThreadPoolExecutor(0);
        show("no core thread", () -> none.schedule(() -> "ran", 25, MS).get());
        none.shutdown();
        show("it ends", () -> ends(none));
    }

    static void periods() throws Exception {
        ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(1);
        AtomicInteger runs = new AtomicInteger();
        ScheduledFuture<?> throwing = pool.scheduleAtFixedRate(() -> {
            if (runs.incrementAndGet() == 3) {
                throw new IllegalStateException("third");
            }
        }, 0, 1, MS);
        show("throws the third time", throwing::get);
        show("then", () -> runs + " " + state(throwing) + " " + pool.getQueue());

        for (boolean interrupt : new boolean[] {false, true}) {
            AtomicInteger own = new AtomicInteger();
            Future<?>[] self = new Future<?>[1];
            CountDownLatch known = new CountDownLatch(1);
            List<Boolean> interrupted = Collections.synchronizedList(new ArrayList<>());
            self[0] = pool.scheduleWithFixedDelay(() -> {
                await(known);
                if (own.incrementAndGet() == 2) {
                    self[0].cancel(interrupt);
                    interrupted.add(Thread.interrupted());
                }
            }, 0, 1, MS);
            known.countDown();
            show("cancels itself", () -> self[0].get());
            show("then", () -> pool.submit(() -> own + " " + interrupted + " " + pool.getQueue()).get());
        }

        long start = System.nanoTime();
        List<Long> at = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch five = new CountDownLatch(5);
        Future<?> rate = pool.scheduleAtFixedRate(() -> {
            at.add(System.nanoTime() - start);
            five.countDown();
        }, 2, 3, MS);
        five.await();
        rate.cancel(false);
        boolean early = false;
        for (int i = 0; i < 5; i++) {
            early |= at.get(i) < (2 + 3 * i) * 1_000_000L;
        }
        System.out.println("a rate runs early: " + early);
        CountDownLatch three = new CountDownLatch(3);
        long[] ended = {0};
        boolean[] close = {false};
        Future<?> delay = pool.scheduleWithFixedDelay(() -> {
            close[0] |= ended[0] != 0 && System.nanoTime() - ended[0] < 2_000_000;
            three.countDown();
            ended[0] = System.nanoTime();
        }, 0, 2, MS);
        three.await();
        delay.cancel(false);
        pool.shutdown();
        show("a delay is cut short", () -> ends(pool) + " " + close[0]);
    }

    static void policies() throws Exception {
        for (boolean periodic : new boolean[] {false, true}) {
            for (boolean delayed : new boolean[] {true, false}) {
                ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(1);
                pool.setContinueExistingPeriodicTasksAfterShutdownPolicy(periodic);
                pool.setExecuteExistingDelayedTasksAfterShutdownPolicy(delayed);
                CountDownLatch five = new CountDownLatch(5);
                Future<?> once = pool.schedule(NOTHING, 200, MS);
                Future<?> again = pool.scheduleAtFixedRate(five::countDown, 230, 1, MS);
                Future<?> cancelled = pool.schedule(NOTHING, 1, HOURS);
                cancelled.cancel(false);
                pool.shutdown();
                System.out.println("periodic " + periodic + ", delayed " + delayed + ": " + state(once) + ", " + state(again)
                        + ", queued " + pool.getQueue().size());
                if (periodic) {
                    five.await();
                    pool.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
                }
                System.out.println("  ends " + ends(pool) + ": " + state(once) + ", " + state(again));
            }
        }
        ScheduledThreadPoolExecutor late = new ScheduledThreadPoolExecutor(1);
        Future<?> hour = late.schedule(NOTHING, 1, HOURS);
        late.shutdown();
        late.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        show("policy changed after shutdown", () -> ends(late) + " " + state(hour));
        ScheduledThreadPoolExecutor removes = new ScheduledThreadPoolExecutor(1);
        removes.setRemoveOnCancelPolicy(true);
        Future<?> last = removes.schedule(NOTHING, 1, HOURS);
        removes.shutdown();
        last.cancel(false);
        show("last task cancelled after shutdown", () -> ends(removes));

        ScheduledThreadPoolExecutor due = new ScheduledThreadPoolExecutor(1);
        due.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        CountDownLatch hold = new CountDownLatch(1);
        due.execute(() -> await(hold));
        Future<?> ready = due.submit(NOTHING);
        due.shutdown();
        hold.countDown();
        show("a task that is due at shutdown runs", () -> ends(due) + " " + state(ready));

        ScheduledThreadPoolExecutor own = new ScheduledThreadPoolExecutor(1);
        Future<?> shuts = own.scheduleAtFixedRate(own::shutdown, 0, 1, MS);
        show("a periodic task shuts the pool down", () -> ends(own) + " " + state(shuts));
        ScheduledThreadPoolExecutor stops = new ScheduledThreadPoolExecutor(1);
        ScheduledFuture<?> waits = stops.schedule(NOTHING, 1, HOURS);
        List<Runnable> left = Collections.synchronizedList(new ArrayList<>());
        Future<?> stopping = stops.scheduleAtFixedRate(() -> left.addAll(stops.shutdownNow()), 0, 1, MS);
        show("a periodic task stops the pool", () -> ends(stops) + " " + state(stopping) + ", left " + left.size() + " "
                + (left.get(0) == waits) + " " + state(waits));

        for (RejectedExecutionHandler handler : List.of(new ThreadPoolExecutor.AbortPolicy(),
                new ThreadPoolExecutor.CallerRunsPolicy(), new ThreadPoolExecutor.DiscardPolicy(),
                new ThreadPoolExecutor.DiscardOldestPolicy())) {
            ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(1, handler);
            pool.shutdown();
            show(handler.getClass().getSimpleName(), () -> {
                try {
                    return state(pool.schedule(NOTHING, 0, MS));
                } catch (RejectedExecutionException e) {
                    return "rejected";
                }
            });
        }
    }

    /** Notes every call that a subclass can see. */
    static final class Noting extends ScheduledThreadPoolExecutor {
        final List<String> calls = Collections.synchronizedList(new ArrayList<>());

        Noting() {
            super(1);
        }

        @Override
        protected void beforeExecute(Thread thread, Runnable task) {
            calls.add("before " + (task instanceof Wrapped));
        }

        @Override
        protected void afterExecute(Runnable task, Throwable thrown) {
            calls.add("after " + thrown + " " + state((Future<?>) task));
        }

        @Override
        protected void terminated() {
            calls.add("terminated");
        }

        @Override
        protected <V> RunnableScheduledFuture<V> decorateTask(Runnable command, RunnableScheduledFuture<V> task) {
            calls.add("decorate runnable " + (command == NOTHING) + " " + task.isPeriodic());
            return new Wrapped<>(task);
        }

        @Override
        protected <V> RunnableScheduledFuture<V> decorateTask(Callable<V> callable, RunnableScheduledFuture<V> task) {
            calls.add("decorate callable");
            return new Wrapped<>(task);
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
            calls.add("schedule runnable " + delay);
            return super.schedule(command, delay, unit);
        }

        @Override
        public <V> ScheduledFuture<V> schedule(Callable<V> callable, long delay, TimeUnit unit) {
            calls.add("schedule callable " + delay);
            return super.schedule(callable, delay, unit);
        }

        @Override
        public boolean remove(Runnable task) {
            calls.add("remove");
            return super.remove(task);
        }
    }

    record Wrapped<V>(RunnableScheduledFuture<V> task) implements RunnableScheduledFuture<V> {
        @Override
        public boolean isPeriodic() {
            return task.isPeriodic();
        }

        @Override
        public long getDelay(TimeUnit unit) {
            return task.getDelay(unit);
        }

        @Override
        public int compareTo(Delayed other) {
            return task.compareTo(other instanceof Wrapped<?> wrapped ? wrapped.task : other);
        }

        @Override
        public void run() {
            task.run();
        }

        @Override
        public boolean cancel(boolean interrupt) {
            return task.cancel(interrupt);
        }

        @Override
        public boolean isCancelled() {
            return task.isCancelled();
        }

        @Override
        public boolean isDone() {
            return task.isDone();
        }

        @Override
        public V get() throws InterruptedException, java.util.concurrent.ExecutionException {
            return task.get();
        }

        @Override
        public V get(long time, TimeUnit unit) throws InterruptedException, java.util.concurrent.ExecutionException,
                java.util.concurrent.TimeoutException {
            return task.get(time, unit);
        }
    }

    /** Its tasks' next comparison shuts it down, while the queue takes a task. */
    static class ShutByComparison extends ScheduledThreadPoolExecutor {
        boolean armed;

        ShutByComparison() {
            super(1);
        }

        @Override
        protected <V> RunnableScheduledFuture<V> decorateTask(Runnable command, RunnableScheduledFuture<V> task) {
            return new Shutting<>(task);
        }

        class Shutting<V> extends FutureTask<V> implements RunnableScheduledFuture<V> {
            private final RunnableScheduledFuture<V> task;

            Shutting(RunnableScheduledFuture<V> task) {
                super(() -> null);
                this.task = task;
            }

            @Override
            public boolean isPeriodic() {
                return task.isPeriodic();
            }

            @Override
            public long getDelay(TimeUnit unit) {
                return task.getDelay(unit);
            }

            @Override
            public int compareTo(Delayed other) {
                if (armed) {
                    armed = false;
                    shutdown();
                }
                return Long.compare(getDelay(MS), other.getDelay(MS));
            }
        }
    }

    static void shutByComparison() throws Exception {
        for (boolean delayed : new boolean[] {true, false}) {
            ShutByComparison pool = new ShutByComparison();
            pool.setExecuteExistingDelayedTasksAfterShutdownPolicy(delayed);
            Future<?> first = pool.schedule(NOTHING, 300, MS);
            pool.armed = true;
            Future<?> second = pool.schedule(NOTHING, 200, MS);
            System.out.println("shut by a comparison, delayed " + delayed + ": " + state(first) + ", " + state(second)
                    + ", queued " + pool.getQueue().size());
            System.out.println("  ends " + ends(pool) + ": " + state(first) + ", " + state(second));
        }
    }

    static void hooks() throws Exception {
        Noting pool = new Noting();
        pool.setRemoveOnCancelPolicy(true);
        pool.execute(NOTHING);
        pool.submit(NOTHING);
        pool.submit(NOTHING, 1);
        pool.submit(() -> 1);
        pool.scheduleAtFixedRate(NOTHING, 1, 1, HOURS).cancel(false);
        pool.scheduleWithFixedDelay(NOTHING, 1, 1, HOURS);
        CountDownLatch twice = new CountDownLatch(2);
        pool.scheduleAtFixedRate(() -> {
            twice.countDown();
            if (twice.getCount() == 0) {
                throw new IllegalStateException("second");
            }
        }, 5, 1, MS);
        twice.await();
        pool.shutdown();
        System.out.println("ends " + ends(pool));
        // The two threads' calls mix, so each one's are printed in their order.
        for (String call : pool.calls) {
            if (!call.startsWith("before") && !call.startsWith("after")) {
                System.out.println("  " + call);
            }
        }
        for (String call : pool.calls) {
            if (call.startsWith("before") || call.startsWith("after")) {
                System.out.println("  in the pool: " + call);
            }
        }
        ScheduledThreadPoolExecutor broken = new ScheduledThreadPoolExecutor(1) {
            @Override
            protected <V> RunnableScheduledFuture<V> decorateTask(Runnable command, RunnableScheduledFuture<V> task) {
                return null;
            }
        };
        show("decorated with null", () -> broken.schedule(NOTHING, 1, MS));
        show("decorated with null at a rate", () -> broken.scheduleAtFixedRate(NOTHING, 1, 1, MS));
        broken.shutdown();
        show("it ends", () -> ends(broken));
    }

    static void factories() throws Exception {
        ScheduledExecutorService pool = Executors.newScheduledThreadPool(2, Thread.ofPlatform().name("made").factory());
        ScheduledExecutorService single = Executors.newSingleThreadScheduledExecutor();
        ScheduledExecutorService behind = Executors.unconfigurableScheduledExecutorService(pool);
        show("casts", () -> (pool instanceof ScheduledThreadPoolExecutor) + " " + (single instanceof ThreadPoolExecutor) + " "
                + (behind instanceof ThreadPoolExecutor));
        for (ScheduledExecutorService each : List.of(pool, single, behind)) {
            AtomicInteger runs = new AtomicInteger();
            CountDownLatch some = new CountDownLatch(4);
            Future<?> rate = each.scheduleAtFixedRate(some::countDown, 0, 1, MS);
            Future<?> delay = each.scheduleWithFixedDelay(some::countDown, 0, 1, MS);
            some.await();
            rate.cancel(false);
            delay.cancel(false);
            each.schedule(runs::incrementAndGet, 1, MS).get();
            show("runs", () -> runs + " " + each.schedule(() -> "called", 1, MS).get());
        }
        single.close();
        behind.close();
        show("closed", () -> pool.isTerminated() + " " + single.isTerminated());
    }

    static void delayedExecutor() throws Exception {
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        long start = System.nanoTime();
        Executor delayed = CompletableFuture.delayedExecutor(5, MS, task -> {
            order.add("given to the executor, daemon " + Thread.currentThread().isDaemon());
            task.run();
        });
        show("delayed", () -> CompletableFuture.supplyAsync(() -> System.nanoTime() - start >= 5_000_000, delayed).get()
                + " " + order);
        show("no delay", () -> CompletableFuture.supplyAsync(() -> "ran", CompletableFuture.delayedExecutor(-1, HOURS)).get());
        show("a stage", () -> CompletableFuture.completedFuture(1).thenApplyAsync(n -> n + 1, delayed).get());
        delayed.execute(null);
        show("after a null task", () -> CompletableFuture.supplyAsync(() -> "ran", delayed).get());
    }

    /** A rate counts from when a run was due, and a delay from when it ended. */
    static void pace(String name, ScheduledExecutorService pool) throws Exception {
        System.out.println("-- pace of " + name);
        ScheduledFuture<?>[] own = new ScheduledFuture<?>[2];
        CountDownLatch known = new CountDownLatch(1);
        int[] runs = new int[2];
        long[] seen = new long[2];
        own[0] = pool.scheduleAtFixedRate(() -> {
            await(known);
            if (++runs[0] == 1) {
                pause(200);
            } else {
                seen[0] = own[0].getDelay(MS);
                own[0].cancel(false);
            }
        }, 0, 20, MS);
        known.countDown();
        show("a late rate", () -> own[0].get());
        System.out.println("is still behind: " + (seen[0] < -100));
        CountDownLatch other = new CountDownLatch(1);
        own[1] = pool.scheduleWithFixedDelay(() -> {
            await(other);
            if (++runs[1] == 1) {
                pause(50);
                seen[1] = System.nanoTime();
            } else {
                seen[1] = System.nanoTime() - seen[1];
                own[1].cancel(false);
            }
        }, 0, 20, MS);
        other.countDown();
        show("a delay", () -> own[1].get());
        System.out.println("is kept: " + (seen[1] >= MS.toNanos(20)));
        pool.shutdown();
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** Delays as short and as long as they come. A long one is not reached, and stays in order. */
    static void extremes() throws Exception {
        System.out.println("-- extreme delays");
        for (TimeUnit unit : new TimeUnit[] {TimeUnit.NANOSECONDS, TimeUnit.DAYS}) {
            for (long delay : new long[] {0, -1, Long.MIN_VALUE, Long.MAX_VALUE}) {
                List<ScheduledExecutorService> pools =
                        List.of(new ScheduledThreadPoolExecutor(1), new ForkJoinPool(1));
                for (ScheduledExecutorService pool : pools) {
                    ScheduledFuture<Integer> task = pool.schedule(() -> 1, delay, unit);
                    ScheduledFuture<?> hour = pool.schedule(() -> 2, 1, TimeUnit.HOURS);
                    String got = delay > 0 ? "waits" : "" + task.get();
                    System.out.println(delay + " " + unit + ": " + got + " " + Integer.signum(task.compareTo(hour)) + " "
                            + Integer.signum(hour.compareTo(task)) + " " + (task.getDelay(TimeUnit.HOURS) > 1));
                    if (delay > 0) {
                        AtomicInteger runs = new AtomicInteger();
                        ScheduledFuture<?> rate = pool.scheduleAtFixedRate(runs::incrementAndGet, 0, delay, unit);
                        ScheduledFuture<?> gap = pool.scheduleWithFixedDelay(runs::incrementAndGet, 0, delay, unit);
                        while (rate.getDelay(TimeUnit.HOURS) <= 1 || gap.getDelay(TimeUnit.HOURS) <= 1) {
                            pause(1);
                        }
                        System.out.println("a period: " + runs + " " + rate.isDone() + " " + gap.isDone());
                    }
                    pool.shutdownNow();
                    System.out.println("ends: " + pool.awaitTermination(1, TimeUnit.HOURS) + " " + hour.isCancelled());
                }
                CompletableFuture<Integer> late =
                        CompletableFuture.supplyAsync(() -> 3, CompletableFuture.delayedExecutor(delay, unit));
                System.out.println("delayedExecutor: " + (delay > 0 ? "" + late.isDone() : "" + late.get()));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        arguments();
        tasks();
        removals();
        delays();
        periods();
        pace("a scheduled pool", new ScheduledThreadPoolExecutor(1));
        pace("a fork/join pool", new ForkJoinPool(1));
        policies();
        shutByComparison();
        hooks();
        factories();
        delayedExecutor();
        extremes();
    }
}

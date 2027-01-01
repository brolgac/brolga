import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Delayed;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.Future;
import java.util.concurrent.RecursiveTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** The tasks of a fork/join pool that have a delay, a period or a time limit. */
public class ForkJoinDelays {
    private static final TimeUnit MS = TimeUnit.MILLISECONDS;
    private static final TimeUnit HOURS = TimeUnit.HOURS;
    private static final Runnable NOTHING = () -> {};

    private static volatile int interrupts;

    private interface Body {
        Object run() throws Throwable;
    }

    private static void show(String name, Body body) {
        Object result;
        try {
            result = body.run();
        } catch (Throwable t) {
            result = t.getClass().getName() + (t.getCause() == null ? "" : " of " + first(t));
        }
        System.out.println(name + ": " + result);
    }

    /** The JVM may put a copy of the exception, made in the thread that asks, around the first one. */
    private static String first(Throwable t) {
        Throwable first = t;
        while (first.getCause() != null) {
            first = first.getCause();
        }
        return first.getClass().getName() + (first instanceof InterruptedException ? "" : " " + first.getMessage());
    }

    /** On a JVM, a wait for the end of a pool asks the pool for its tasks now and then. Ours has to end by itself. */
    private static final boolean ASKS = !System.getProperty("java.vm.name").equals("brolgac");

    private static boolean ends(ForkJoinPool pool) throws InterruptedException {
        for (int second = 0; ASKS && second < 20; second++) {
            if (pool.awaitTermination(1, TimeUnit.SECONDS)) {
                return true;
            }
            pool.getDelayedTaskCount();
        }
        return pool.awaitTermination(ASKS ? 0 : 20, TimeUnit.SECONDS);
    }

    private static void close(ForkJoinPool pool) {
        if (ASKS) {
            Thread asks = new Thread(() -> {
                try {
                    while (!pool.awaitTermination(1, TimeUnit.SECONDS)) {
                        pool.getDelayedTaskCount();
                    }
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            });
            asks.setDaemon(true);
            asks.start();
        }
        pool.close();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            interrupts++;
        }
    }

    public static void main(String[] args) throws Exception {
        arguments();
        results();
        periods();
        futures();
        shutdowns();
        limits();
        interrupts();
        counts();
        overlaps();
        forked();
        ownTask();
    }

    private static void arguments() {
        System.out.println("-- arguments");
        ForkJoinPool pool = new ForkJoinPool(1);
        show("no command", () -> pool.schedule((Runnable) null, 1, MS));
        show("no callable", () -> pool.schedule((Callable<Object>) null, 1, MS));
        show("no unit", () -> pool.schedule(NOTHING, 1, null));
        show("no command at a rate", () -> pool.scheduleAtFixedRate(null, 1, 1, MS));
        show("no unit at a rate", () -> pool.scheduleAtFixedRate(NOTHING, 1, 1, null));
        show("no period", () -> pool.scheduleAtFixedRate(NOTHING, 1, 0, MS));
        show("a negative delay", () -> pool.scheduleWithFixedDelay(NOTHING, 1, -1, MS));
        show("no callable with a limit", () -> pool.submitWithTimeout(null, 1, MS, null));
        show("no unit of a limit", () -> pool.submitWithTimeout(() -> 1, 1, null, null));
        pool.shutdown();
        show("shut down", () -> pool.schedule(NOTHING, 1, MS));
        show("shut down, no delay", () -> pool.schedule(NOTHING, 0, MS));
        show("shut down, at a rate", () -> pool.scheduleAtFixedRate(NOTHING, 1, 1, MS));
        show("shut down, with a limit", () -> pool.submitWithTimeout(() -> 1, 1, MS, null));
    }

    private static void results() {
        System.out.println("-- results");
        try (ForkJoinPool pool = new ForkJoinPool(2)) {
            ScheduledExecutorService service = pool;
            show("callable", () -> service.schedule(() -> 5, 2, MS).get());
            show("runnable", () -> service.schedule(NOTHING, 2, MS).get());
            show("a time that has passed", () -> service
                    .schedule(() -> Thread.currentThread() instanceof ForkJoinWorkerThread, -1, HOURS).get());
            show("joined in a task", () -> pool.submit(() ->
                    ((ForkJoinTask<Integer>) pool.schedule(() -> 9, 2, MS)).join()).get());
            show("throws", () -> pool.schedule((Runnable) () -> {
                throw new IllegalStateException("x");
            }, 1, MS).get());
            show("throws a checked exception", () -> pool.schedule(() -> {
                throw new IOException("x");
            }, 1, MS).get());
            show("run by hand", () -> {
                ScheduledFuture<Integer> task = pool.schedule(() -> 2, 1, HOURS);
                ((Runnable) task).run();
                return task.get();
            });
            show("completed early", () -> {
                ScheduledFuture<Integer> task = pool.schedule(() -> 1, 1, HOURS);
                ((ForkJoinTask<Integer>) task).complete(4);
                return task.get();
            });
        }
        show("common pool", () -> ForkJoinPool.commonPool().schedule(() -> "ran", 1, MS).get());
    }

    private static void periods() {
        System.out.println("-- periods");
        ForkJoinPool pool = new ForkJoinPool(2);
        int[] runs = new int[2];
        show("until it throws", () -> pool.scheduleAtFixedRate(() -> {
            if (++runs[0] == 3) {
                throw new IllegalStateException("third");
            }
        }, 0, 1, MS).get());
        System.out.println("runs: " + runs[0]);
        ScheduledFuture<?>[] own = new ScheduledFuture<?>[1];
        CountDownLatch known = new CountDownLatch(1);
        own[0] = pool.scheduleWithFixedDelay(() -> {
            await(known);
            if (++runs[1] == 2) {
                own[0].cancel(true);
                if (Thread.interrupted()) {
                    interrupts++;
                }
            }
        }, 0, 1, MS);
        known.countDown();
        show("until it cancels itself", () -> own[0].get());
        pool.shutdown();
        show("ends", () -> ends(pool) + " after " + runs[1] + ", interrupts " + interrupts);
    }

    private record Fixed(long nanos) implements Delayed {
        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(nanos, TimeUnit.NANOSECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            return 0;
        }
    }

    private static void futures() throws Exception {
        System.out.println("-- futures");
        ForkJoinPool pool = new ForkJoinPool(1);
        ScheduledFuture<?> first = pool.schedule(NOTHING, 1, HOURS);
        ScheduledFuture<?> second = pool.schedule(NOTHING, 2, HOURS);
        System.out.println("order: " + first.compareTo(second) + " " + second.compareTo(first) + " "
                + first.compareTo(first) + " " + first.compareTo(new Fixed(0)) + " "
                + first.compareTo(new Fixed(Long.MAX_VALUE)));
        System.out.println("longest: " + pool.schedule(NOTHING, Long.MAX_VALUE, TimeUnit.DAYS).compareTo(second));
        System.out.println("delay: " + first.getDelay(TimeUnit.MINUTES));
        System.out.println("kind: " + (first instanceof ForkJoinTask<?>) + " " + (first instanceof Runnable));
        System.out.println("quiet: " + pool.isQuiescent() + " " + pool.hasQueuedSubmissions());
        System.out.println("cancel: " + first.cancel(false) + " " + first.cancel(true) + " " + first.state());
        show("get", () -> first.get());
        CountDownLatch in = new CountDownLatch(1);
        CountDownLatch out = new CountDownLatch(1);
        ScheduledFuture<?> asleep = pool.schedule(() -> {
            in.countDown();
            await(new CountDownLatch(1));
            out.countDown();
        }, 1, MS);
        in.await();
        System.out.println("cancel a running one: " + asleep.cancel(true) + " " + asleep.state());
        out.await();
        System.out.println("interrupts: " + interrupts);
        System.out.println("stop: " + pool.shutdownNow() + " " + ends(pool) + " " + second.state());
    }

    private static void shutdowns() throws Exception {
        System.out.println("-- shutdown");
        ForkJoinPool runs = new ForkJoinPool(1);
        ScheduledFuture<Integer> delayed = runs.schedule(() -> 6, 60, MS);
        ScheduledFuture<?> periodic = runs.scheduleAtFixedRate(NOTHING, 30, 1, MS);
        runs.shutdown();
        System.out.println("delayed runs: " + ends(runs) + " " + delayed.get() + " " + periodic.state());

        ForkJoinPool none = new ForkJoinPool(1);
        ScheduledFuture<?> only = none.scheduleAtFixedRate(NOTHING, 1, 1, HOURS);
        none.shutdown();
        System.out.println("periodic only: " + ends(none) + " " + only.state());

        ForkJoinPool before = new ForkJoinPool(1);
        before.cancelDelayedTasksOnShutdown();
        ScheduledFuture<?> dropped = before.schedule(NOTHING, 1, HOURS);
        System.out.println("still runs one: " + before.schedule(() -> 1, 1, MS).get());
        before.shutdown();
        System.out.println("cancelled at shutdown: " + ends(before) + " " + dropped.state());

        ForkJoinPool after = new ForkJoinPool(1);
        ScheduledFuture<?> late = after.schedule(NOTHING, 1, HOURS);
        after.shutdown();
        System.out.println("waits: " + after.awaitTermination(20, MS) + " " + late.state());
        after.cancelDelayedTasksOnShutdown();
        System.out.println("cancelled later: " + ends(after) + " " + late.state());

        ForkJoinPool closed = new ForkJoinPool(1);
        ScheduledFuture<Integer> waited = closed.schedule(() -> 8, 40, MS);
        close(closed);
        System.out.println("close waits: " + waited.state() + " " + closed.isTerminated());

        ForkJoinPool busy = new ForkJoinPool(1);
        CountDownLatch in = new CountDownLatch(1);
        CountDownLatch go = new CountDownLatch(1);
        int[] count = new int[1];
        ScheduledFuture<?> running = busy.scheduleAtFixedRate(() -> {
            count[0]++;
            in.countDown();
            await(go);
        }, 0, 1, MS);
        in.await();
        busy.shutdown();
        go.countDown();
        System.out.println("no run after: " + ends(busy) + " " + running.state() + " " + count[0]);

        ForkJoinPool inside = new ForkJoinPool(1);
        CountDownLatch shut = new CountDownLatch(1);
        ForkJoinTask<?> asks = inside.submit(() -> {
            await(shut);
            show("from its own worker", () -> inside.schedule(NOTHING, 1, MS));
        });
        inside.shutdown();
        shut.countDown();
        asks.get();
        System.out.println("ends: " + ends(inside));

        ForkJoinPool common = ForkJoinPool.commonPool();
        ScheduledFuture<?> kept = common.schedule(NOTHING, 1, HOURS);
        common.cancelDelayedTasksOnShutdown();
        common.shutdownNow();
        System.out.println("common pool: " + common.isShutdown() + " " + kept.state());
        kept.cancel(false);
    }

    /**
     * A task that has begun, which is cancelled when its time is up. On a busy machine the time
     * can be up before a task begins. Such a task never runs, and another gets more time.
     */
    private static <V> ForkJoinTask<V> begun(ForkJoinPool pool, int limit, Callable<V> body)
            throws InterruptedException {
        for (int ms = limit; ; ms *= 2) {
            CountDownLatch begun = new CountDownLatch(1);
            ForkJoinTask<V> task = pool.submitWithTimeout(() -> {
                begun.countDown();
                return body.call();
            }, ms, MS, null);
            boolean ran = begun.await(1, MS);
            while (!ran && !task.isDone()) {
                ran = begun.await(1, MS);
            }
            if (ran || begun.getCount() == 0) {
                return task;
            }
        }
    }

    private static void limits() throws Exception {
        System.out.println("-- limits");
        ForkJoinPool pool = new ForkJoinPool(1);
        show("in time", () -> pool.submitWithTimeout(() -> 1, 1, HOURS, null).get());
        show("throws in time", () -> pool.submitWithTimeout(() -> {
            throw new IOException("x");
        }, 1, HOURS, null).get());
        CountDownLatch told = new CountDownLatch(1);
        show("cancelled", () -> begun(pool, 5, () -> {
            try {
                Thread.sleep(100_000);
            } finally {
                told.countDown();
            }
            return 1;
        }).get());
        told.await();
        boolean[] done = new boolean[1];
        show("completed", () -> pool.submitWithTimeout(() -> {
            Thread.sleep(100_000);
            return 1;
        }, 5, MS, task -> {
            done[0] = task.isDone();
            task.complete(7);
        }).get());
        System.out.println("done before: " + done[0]);
        show("failed", () -> pool.submitWithTimeout(() -> {
            Thread.sleep(100_000);
            return 1;
        }, 5, MS, task -> task.completeExceptionally(new IllegalStateException("late"))).get());
        show("left alone", () -> {
            // On a busy machine the time can be up before the task begins. Nothing interrupts it
            // then, so it ends at once and gets more time.
            for (int limit = 5; ; limit *= 2) {
                boolean[] timeIsUp = new boolean[1];
                int result = pool.submitWithTimeout(() -> {
                    synchronized (timeIsUp) {
                        if (timeIsUp[0]) {
                            return 0;
                        }
                    }
                    Thread.sleep(100_000);
                    return 1;
                }, limit, MS, task -> {
                    synchronized (timeIsUp) {
                        timeIsUp[0] = true;
                    }
                }).get();
                if (result != 0) {
                    return result;
                }
            }
        });
        show("the action throws", () -> pool.submitWithTimeout(() -> {
            Thread.sleep(60);
            return 1;
        }, 5, MS, task -> {
            throw new IllegalStateException("action");
        }).get());
        CountDownLatch held = new CountDownLatch(1);
        Future<?> holds = pool.submit(() -> await(held));
        List<String> ran = new ArrayList<>();
        show("still queued", () -> pool.submitWithTimeout(() -> ran.add("ran"), 5, MS, null).get());
        held.countDown();
        holds.get();
        ForkJoinTask<Integer> late = begun(pool, 300, () -> {
            Thread.sleep(100_000);
            return 1;
        });
        pool.shutdown();
        System.out.println("holds after shutdown: " + ends(pool) + " " + late.state() + " " + ran);

        ForkJoinPool free = new ForkJoinPool(1);
        free.cancelDelayedTasksOnShutdown();
        ForkJoinTask<Integer> slow = free.submitWithTimeout(() -> {
            Thread.sleep(700);
            return 1;
        }, 400, MS, null);
        free.shutdown();
        System.out.println("no limit after shutdown: " + ends(free) + " " + slow.state());
    }

    /** A worker whose {@code interrupt} throws after it has interrupted. */
    private static final class Refusing extends ForkJoinWorkerThread {
        private static final AtomicInteger CALLS = new AtomicInteger();

        Refusing(ForkJoinPool pool) {
            super(pool);
        }

        @Override
        public void interrupt() {
            CALLS.incrementAndGet();
            super.interrupt();
            throw new IllegalStateException("interrupt");
        }
    }

    /** What a worker's {@code interrupt} throws reaches nobody, and the thread for delays goes on. */
    private static void interrupts() throws Exception {
        System.out.println("-- interrupt throws");
        for (String how : new String[] {"cancel", "limit", "limit with an action"}) {
            ForkJoinPool pool = new ForkJoinPool(1, Refusing::new, null, false);
            CountDownLatch in = new CountDownLatch(1);
            CountDownLatch out = new CountDownLatch(1);
            Callable<Integer> body = () -> {
                in.countDown();
                try {
                    Thread.sleep(100_000);
                } finally {
                    out.countDown();
                }
                return 1;
            };
            int before = Refusing.CALLS.get();
            Future<Integer> task = switch (how) {
                case "cancel" -> pool.schedule(body, 0, MS);
                case "limit" -> pool.submitWithTimeout(body, 200, MS, null);
                default -> pool.submitWithTimeout(body, 200, MS, late -> late.complete(2));
            };
            in.await();
            if (how.equals("cancel")) {
                show("cancel gives", () -> task.cancel(true));
            }
            out.await();
            show(how, task::get);
            System.out.println("calls: " + (Refusing.CALLS.get() - before));
            show("a later one", () -> pool.schedule(() -> "ran", 1, MS).get());
            pool.shutdown();
            System.out.println("ends: " + ends(pool));
        }
    }

    /** The number of delayed tasks and limits once it is the expected one, or after a long wait. */
    private static long count(ForkJoinPool pool, long expected) throws InterruptedException {
        for (int i = 0; i < 10_000 && pool.getDelayedTaskCount() != expected; i++) {
            Thread.sleep(1);
        }
        return pool.getDelayedTaskCount();
    }

    private static void counts() throws Exception {
        System.out.println("-- counts");
        ForkJoinPool pool = new ForkJoinPool(1);
        System.out.println("none: " + pool.getDelayedTaskCount());
        ScheduledFuture<?> once = pool.schedule(NOTHING, 1, HOURS);
        ScheduledFuture<?> again = pool.scheduleAtFixedRate(NOTHING, 1, 1, HOURS);
        System.out.println("two: " + count(pool, 2));
        CountDownLatch held = new CountDownLatch(1);
        ForkJoinTask<Integer> limited = pool.submitWithTimeout(() -> {
            await(held);
            return 1;
        }, 1, HOURS, null);
        System.out.println("and a limit: " + count(pool, 3));

        // The only worker is held, so these are still queued at their limit.
        List<String> ran = new ArrayList<>();
        show("no time", () -> pool.submitWithTimeout(() -> ran.add("no time"), 0, MS, null).get());
        show("less than no time", () -> pool.submitWithTimeout(() -> ran.add("less"), -5, HOURS, null).get());
        show("no time, with an action", () -> pool.submitWithTimeout(() -> 1, 0, MS, task -> task.complete(2)).get());
        System.out.println("after these: " + count(pool, 3));
        held.countDown();
        System.out.println("ended before its limit: " + limited.get() + ", left " + count(pool, 2) + " " + ran);
        int[] late = new int[1];
        pool.submitWithTimeout(() -> 1, 300, MS, task -> late[0]++).get();
        Thread.sleep(400);
        System.out.println("actions: " + late[0]);

        again.cancel(false);
        System.out.println("one cancelled: " + count(pool, 1));
        once.cancel(false);
        System.out.println("both cancelled: " + count(pool, 0));
        pool.shutdown();
        System.out.println("ends: " + ends(pool));
    }

    /** Each run takes longer than the period, and three workers have nothing to do. */
    private static void overlaps() throws Exception {
        System.out.println("-- overlaps");
        ForkJoinPool pool = new ForkJoinPool(4);
        for (boolean rate : new boolean[] {true, false}) {
            AtomicInteger inside = new AtomicInteger();
            AtomicInteger most = new AtomicInteger();
            CountDownLatch ten = new CountDownLatch(10);
            Runnable body = () -> {
                most.accumulateAndGet(inside.incrementAndGet(), Math::max);
                try {
                    Thread.sleep(5);
                } catch (InterruptedException e) {
                    interrupts++;
                }
                inside.decrementAndGet();
                ten.countDown();
            };
            ScheduledFuture<?> task = rate ? pool.scheduleAtFixedRate(body, 0, 1, MS)
                    : pool.scheduleWithFixedDelay(body, 0, 1, MS);
            ten.await();
            task.cancel(false);
            System.out.println("at once: " + most.get());
        }
        pool.shutdown();
        System.out.println("ends: " + ends(pool));
    }

    /** A periodic task that the program forks has two waits, and all end with it. */
    private static void forked() throws Exception {
        System.out.println("-- forked");
        for (boolean cancel : new boolean[] {true, false}) {
            ForkJoinPool pool = new ForkJoinPool(1);
            ScheduledFuture<?> task = pool.scheduleAtFixedRate(NOTHING, 1, 1, HOURS);
            // The JVM was seen to lose a wait if the fork comes before its extra thread has the first.
            count(pool, 1);
            pool.submit(() -> {
                ((ForkJoinTask<?>) task).fork();
            }).get();
            String waits = "waits " + count(pool, 2);
            if (cancel) {
                task.cancel(false);
                waits += ", then " + count(pool, 0);
            }
            pool.shutdown();
            System.out.println(waits + ", ends " + ends(pool) + " " + task.state());
            pool.shutdownNow();
        }
        ForkJoinPool denies = new ForkJoinPool(1) {
            @Override
            public boolean isShutdown() {
                return false;
            }
        };
        CountDownLatch three = new CountDownLatch(3);
        CountDownLatch go = new CountDownLatch(1);
        ScheduledFuture<?> periodic = denies.scheduleAtFixedRate(() -> {
            three.countDown();
            if (three.getCount() == 0) {
                await(go);
            }
        }, 0, 1, MS);
        three.await();
        denies.shutdown();
        go.countDown();
        System.out.println("denies its shutdown: ends " + ends(denies) + " " + periodic.state());
        denies.shutdownNow();
    }

    /** A method of the program's that has the name of one the library keeps to itself. */
    private static final class Own extends RecursiveTask<Integer> {
        void ended() {
            System.out.println("  called by the library");
        }

        @Override
        protected Integer compute() {
            return 3;
        }
    }

    private static void ownTask() {
        System.out.println("own task: " + new Own().invoke());
    }
}

import java.util.AbstractCollection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.Future;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

/** Corners of ForkJoinPool and ForkJoinTask. Nothing printed depends on which thread is faster. */
public class ForkJoinCorners {
    static final StringBuffer log = new StringBuffer();
    static final String[] HOW = {"all", "timed", "uninterruptibly", "any", "timed any"};

    public static void main(String[] args) throws Exception {
        strings();
        stringsAsAPoolEnds();
        System.out.println("parallelism " + (new ForkJoinPool().getParallelism()
                == Runtime.getRuntime().availableProcessors()));

        System.out.println("== invokeAll of tasks, main");
        ForkJoinTask.invokeAll(new Step("m1"), new Step("m2"));
        Step second = new Step("s");
        attempt(() -> ForkJoinTask.invokeAll(null, second));
        System.out.println("pair(null, t) " + second.state());
        kinds();
        System.out.println("== invokeAll of tasks, worker");
        for (boolean async : new boolean[] {false, true}) {
            onWorker(async, () -> {
                kinds();
                nulls();
            });
        }

        System.out.println("== a pool's invokeAll and invokeAny");
        order();
        handedOver();
        shutInside();
        stoppedAdapters();
        interrupts();
        firstResult();
        overrides();
        wrapping();
        pendingInterrupts();
        limits();
        failingFactory();
        stealing();
    }

    // toString.

    static String text(ForkJoinPool pool) {
        String text = pool.toString();
        return text.substring(text.indexOf('['));
    }

    static void strings() throws Exception {
        var named = new ForkJoinPool(3) {
            @Override
            public int hashCode() {
                return 0x1234;
            }

            @Override
            public int getPoolSize() {
                return 99;
            }

            @Override
            public boolean isShutdown() {
                return true;
            }
        };
        String whole = named.toString();
        System.out.println(whole.substring(whole.indexOf('@')));
        ForkJoinPool pool = new ForkJoinPool(2);
        System.out.println("new " + text(pool));
        var in = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        for (int i = 0; i < 2; i++) {
            pool.submit(() -> {
                in.countDown();
                awaitDeaf(release);
            });
        }
        in.await();
        System.out.println("busy " + text(pool));
        for (int i = 0; i < 3; i++) {
            pool.submit(() -> { });
        }
        System.out.println("submitted " + text(pool));
        pool.shutdown();
        System.out.println("shutting down " + text(pool));
        pool.shutdownNow();
        // The interrupted workers go back to waiting.
        while (pool.getRunningThreadCount() != 0) {
            pause();
        }
        System.out.println("stopped " + text(pool));
        release.countDown();
        pool.awaitTermination(1, TimeUnit.DAYS);
        System.out.println("terminated " + text(pool));

        ForkJoinPool forking = new ForkJoinPool(1);
        var forked = new CountDownLatch(1);
        var go = new CountDownLatch(1);
        forking.submit(() -> {
            ForkJoinTask.adapt(() -> { }).fork();
            ForkJoinTask.adapt(() -> { }).fork();
            forked.countDown();
            awaitDeaf(go);
        });
        forked.await();
        System.out.println("forked " + text(forking));
        go.countDown();
        forking.close();
        System.out.println("closed " + text(forking));
        System.out.println("common " + text(ForkJoinPool.commonPool()).startsWith("[Running, "));
    }

    static final class Ending extends ForkJoinWorkerThread {
        Ending(ForkJoinPool pool) {
            super(pool);
        }

        @Override
        protected void onTermination(Throwable failure) {
            String text = text(getPool());
            System.out.println("ending " + text.substring(0, text.indexOf(',')));
        }
    }

    static void stringsAsAPoolEnds() throws Exception {
        ForkJoinPool idle = new ForkJoinPool(1, Ending::new, null, false);
        idle.submit(() -> { }).get();
        while (!idle.isQuiescent()) {
            Thread.sleep(1);
        }
        idle.shutdown();
        idle.awaitTermination(1, TimeUnit.DAYS);
        ForkJoinPool inside = new ForkJoinPool(1, Ending::new, null, false);
        inside.submit(() -> {
            ForkJoinTask.getPool().shutdown();
            // Without the running count: a JVM's does not count the worker that asks.
            System.out.println("inside "
                    + text(ForkJoinTask.getPool()).replaceFirst("running = \\d+, ", ""));
        });
        inside.awaitTermination(1, TimeUnit.DAYS);
    }

    // ForkJoinTask.invokeAll.

    static final class Step extends ForkJoinTask<Void> {
        final String name;
        boolean fails;
        boolean cancelThrows;

        Step(String name) {
            this.name = name;
        }

        @Override
        public Void getRawResult() {
            return null;
        }

        @Override
        protected void setRawResult(Void value) {
        }

        @Override
        protected boolean exec() {
            if (inForkJoinPool()) {
                log.append(" ").append(name).append(" next=").append(peekNextLocalTask());
            }
            if (fails) {
                throw new IllegalStateException();
            }
            return true;
        }

        @Override
        public boolean cancel(boolean mayInterrupt) {
            log.append(" cancel:").append(name).append(",").append(mayInterrupt);
            if (cancelThrows) {
                throw new ArithmeticException();
            }
            return super.cancel(mayInterrupt);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static String attempt(Runnable run) {
        try {
            run.run();
            return "returned";
        } catch (Throwable thrown) {
            return thrown.getClass().getSimpleName();
        }
    }

    /** Which kind of thread ran each of two: the second may be run by the caller or the pool. */
    static void kinds() {
        Thread caller = Thread.currentThread();
        ForkJoinPool pool = ForkJoinTask.getPool();
        Thread[] ran = new Thread[2];
        ForkJoinTask.invokeAll(ForkJoinTask.adapt(() -> ran[0] = Thread.currentThread()),
                ForkJoinTask.adapt(() -> ran[1] = Thread.currentThread()));
        boolean expected = ran[1] == caller || ran[1] instanceof ForkJoinWorkerThread worker
                && worker.getPool() == (pool == null ? ForkJoinPool.commonPool() : pool);
        System.out.println("first on caller " + (ran[0] == caller) + ", second on caller or pool "
                + expected);
    }

    static void tasks(String label, String form, int nullAt, int fails, int cancelThrows) {
        List<Step> steps = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            steps.add(new Step("t" + i));
        }
        if (fails >= 0) {
            steps.get(fails).fails = true;
        }
        if (cancelThrows >= 0) {
            steps.get(cancelThrows).cancelThrows = true;
        }
        List<Step> given = new ArrayList<>(steps);
        if (nullAt >= 0) {
            given.set(nullAt, null);
        }
        log.setLength(0);
        String outcome = attempt(() -> {
            switch (form) {
                case "array" -> ForkJoinTask.invokeAll(given.toArray(new ForkJoinTask<?>[0]));
                case "list" -> ForkJoinTask.invokeAll(given);
                default -> ForkJoinTask.invokeAll(new LinkedHashSet<>(given));
            }
        });
        StringBuilder states = new StringBuilder();
        for (Step step : steps) {
            states.append(' ').append(step.state());
        }
        System.out.println(label + " " + form + " " + outcome + log + " |" + states + " queued "
                + ForkJoinTask.getQueuedTaskCount());
        ForkJoinTask.helpQuiesce();
    }

    static void pair(String label, Step first, Step second) {
        log.setLength(0);
        String outcome = attempt(() -> ForkJoinTask.invokeAll(first, second));
        System.out.println(label + " " + outcome + log + " | "
                + (first == null ? "-" : first.state()) + " "
                + (second == null ? "-" : second.state()) + " queued "
                + ForkJoinTask.getQueuedTaskCount());
        ForkJoinTask.helpQuiesce();
    }

    static void nulls() {
        pair("pair", new Step("a"), new Step("b"));
        pair("pair(null, t)", null, new Step("b"));
        pair("pair(t, null)", new Step("a"), null);
        Step failing = new Step("a");
        failing.fails = true;
        pair("pair first fails", failing, new Step("b"));
        Step late = new Step("b");
        late.fails = true;
        pair("pair second fails", new Step("a"), late);
        for (String form : new String[] {"array", "list", "set"}) {
            tasks("none", form, -1, -1, -1);
            // A set keeps the order of the list it is made of.
            for (int at = 0; at < 4; at++) {
                tasks("null at " + at, form, at, -1, -1);
            }
        }
        for (int fails = 0; fails < 4; fails++) {
            tasks("failure at " + fails, "array", -1, fails, -1);
        }
        tasks("cancel throws, null", "array", 0, -1, 2);
        tasks("cancel throws, failure", "array", -1, 0, 2);
    }

    // A pool's invokeAll, invokeAllUninterruptibly and invokeAny.

    /** A collection that runs {@code before} ahead of handing out each element. */
    static final class Tasks extends AbstractCollection<Callable<String>> {
        private final List<Callable<String>> tasks;
        private final IntConsumer before;

        Tasks(List<Callable<String>> tasks, IntConsumer before) {
            this.tasks = tasks;
            this.before = before;
        }

        @Override
        public int size() {
            return tasks.size();
        }

        @Override
        public Iterator<Callable<String>> iterator() {
            return new Iterator<>() {
                private int at;

                @Override
                public boolean hasNext() {
                    return at < tasks.size();
                }

                @Override
                public Callable<String> next() {
                    before.accept(at);
                    log.append(" next").append(at);
                    return tasks.get(at++);
                }
            };
        }
    }

    static Callable<String> task(String name, boolean fails, Thread caller) {
        return () -> {
            log.append(' ').append(name).append(Thread.currentThread() == caller ? "" : "(other)");
            if (fails) {
                throw new Exception();
            }
            return name;
        };
    }

    static String invoke(ForkJoinPool pool, String how, Collection<Callable<String>> tasks) {
        try {
            return switch (how) {
                case "all" -> states(pool.invokeAll(tasks));
                case "timed" -> states(pool.invokeAll(tasks, 1, TimeUnit.DAYS));
                case "uninterruptibly" -> states(pool.invokeAllUninterruptibly(tasks));
                case "any" -> pool.invokeAny(tasks);
                default -> pool.invokeAny(tasks, 1, TimeUnit.DAYS);
            };
        } catch (Exception thrown) {
            return thrown.getClass().getSimpleName();
        }
    }

    static String states(List<Future<String>> futures) {
        return futures.stream().map(future -> future.state().name()).toList().toString();
    }

    /** The order in the one worker of a pool. */
    static void order() throws Exception {
        for (boolean async : new boolean[] {false, true}) {
            for (String how : HOW) {
                for (int fails = 0; fails < 3; fails++) {
                    int failing = fails;
                    onWorker(async, () -> {
                        Thread caller = Thread.currentThread();
                        log.setLength(0);
                        String outcome = invoke(ForkJoinTask.getPool(), how, List.of(
                                task("a", failing > 0, caller), task("b", failing > 1, caller),
                                task("c", failing > 1, caller)));
                        System.out.println(how + " " + failing + " " + outcome + " |" + log);
                    });
                }
            }
        }
        // A limit of nothing runs nothing in a worker.
        onWorker(false, () -> {
            log.setLength(0);
            try {
                System.out.println("no time " + states(ForkJoinTask.getPool().invokeAll(
                        List.of(task("a", false, null), task("b", false, null)), 0,
                        TimeUnit.SECONDS)) + " |" + log);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
    }

    /** What becomes of the tasks handed over before a null or a refusal. */
    static void handedOver() throws Exception {
        for (String how : HOW) {
            for (boolean refused : new boolean[] {false, true}) {
                String what = how + (refused ? " refused" : " null");
                running(what, how, refused);
                queued(what, how, refused);
            }
        }
    }

    static void running(String what, String how, boolean refused) throws Exception {
        ForkJoinPool pool = new ForkJoinPool(2);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var ended = new CountDownLatch(1);
        Callable<String> blocking = () -> {
            started.countDown();
            try {
                release.await();
                log.append(" done");
            } catch (InterruptedException e) {
                log.append(" interrupted");
            }
            ended.countDown();
            return "a";
        };
        log.setLength(0);
        String outcome = invoke(pool, how, new Tasks(
                Arrays.asList(blocking, refused ? task("b", false, null) : null), at -> {
                    if (at == 1) {
                        await(started);
                        if (refused) {
                            pool.shutdown();
                        }
                    }
                }));
        // A released latch can win over an interrupt, so it is released only for a task left alone.
        if (how.equals("uninterruptibly")) {
            release.countDown();
        }
        ended.await();
        System.out.println(what + " running " + outcome + " |" + log);
    }

    static void queued(String what, String how, boolean refused) throws Exception {
        ForkJoinPool pool = new ForkJoinPool(1);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        pool.submit(() -> {
            started.countDown();
            awaitDeaf(release);
        });
        started.await();
        log.setLength(0);
        String outcome = invoke(pool, how, new Tasks(Arrays.asList(task("a", false, null),
                refused ? task("b", false, null) : null), at -> {
                    if (at == 1 && refused) {
                        pool.shutdown();
                    }
                }));
        release.countDown();
        pool.close();
        System.out.println(what + " queued " + outcome + " |" + log);
    }

    static void shutInside() throws Exception {
        for (String how : HOW) {
            for (boolean now : new boolean[] {false, true}) {
                ForkJoinPool pool = new ForkJoinPool(1);
                log.setLength(0);
                pool.submit(() -> {
                    Thread caller = Thread.currentThread();
                    String outcome = invoke(pool, how, new Tasks(List.of(task("a", false, caller),
                            task("b", false, caller)), at -> {
                                if (at == 1 && now) {
                                    pool.shutdownNow();
                                } else if (at == 1) {
                                    pool.shutdown();
                                }
                            }));
                    System.out.println("shut inside " + how + (now ? " now " : " ") + outcome
                            + " interrupted " + caller.isInterrupted() + " |" + log);
                });
                pool.close();
            }
        }
    }

    static void stoppedAdapters() throws Exception {
        onWorker(false, () -> {
            ForkJoinTask.getPool().shutdownNow();
            List<ForkJoinTask<?>> adapters = List.of(
                    ForkJoinTask.adaptInterruptible(() -> "ran"),
                    ForkJoinTask.adaptInterruptible(() -> { }),
                    ForkJoinTask.adapt(() -> "ran"));
            for (ForkJoinTask<?> adapter : adapters) {
                adapter.quietlyInvoke();
                System.out.println("in a stopped pool " + adapter.state());
            }
        });
    }

    // cancel(true) of a task whose worker's interrupt throws.

    static final class Refusing extends ForkJoinWorkerThread {
        static int calls;
        static Throwable thrown;

        Refusing(ForkJoinPool pool) {
            super(pool);
        }

        @Override
        public void interrupt() {
            calls++;
            if (thrown instanceof Error error) {
                throw error;
            }
            throw (RuntimeException) thrown;
        }
    }

    static void interrupts() throws Exception {
        for (Throwable thrown : new Throwable[] {new IllegalStateException(), new AssertionError()}) {
            Refusing.thrown = thrown;
            for (String how : new String[] {"submit callable", "submit runnable",
                    "adapt callable", "adapt runnable"}) {
                for (boolean first : new boolean[] {true, false}) {
                    cancel(how, first);
                }
            }
        }
        // invokeAny cancels what still runs on its way out.
        ForkJoinPool pool = new ForkJoinPool(2, Refusing::new, null, false);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Callable<String> blocking = () -> {
            started.countDown();
            release.await();
            return "a";
        };
        Callable<String> quick = () -> {
            started.await();
            return "b";
        };
        Refusing.calls = 0;
        // The task with the result may still be running, and is then interrupted too.
        System.out.println("any " + invoke(pool, "any", List.of(blocking, quick)) + " interrupted "
                + (Refusing.calls > 0));
        release.countDown();
        pool.close();
    }

    static void cancel(String how, boolean first) throws Exception {
        ForkJoinPool pool = new ForkJoinPool(1, Refusing::new, null, false);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Callable<String> callable = () -> {
            started.countDown();
            release.await();
            return "a";
        };
        Runnable runnable = () -> {
            started.countDown();
            awaitDeaf(release);
        };
        ForkJoinTask<?> task = switch (how) {
            case "submit callable" -> pool.submit(callable);
            case "submit runnable" -> pool.submit(runnable);
            case "adapt callable" -> ForkJoinTask.adaptInterruptible(callable);
            default -> ForkJoinTask.adaptInterruptible(runnable);
        };
        if (how.startsWith("adapt")) {
            pool.execute(task);
        }
        started.await();
        Refusing.calls = 0;
        String outcome = "";
        for (boolean interrupt : new boolean[] {first, true}) {
            try {
                outcome += " " + task.cancel(interrupt) + " interrupts " + Refusing.calls;
            } catch (Throwable thrown) {
                outcome += " threw " + thrown.getClass().getSimpleName();
            }
        }
        System.out.println(how + " cancel " + first + ":" + outcome + " " + task.state());
        release.countDown();
        pool.close();
    }

    /** A result that is there before the last task is handed over. */
    static void firstResult() throws Exception {
        for (String how : new String[] {"any", "timed any"}) {
            for (boolean fails : new boolean[] {false, true}) {
                ForkJoinPool pool = new ForkJoinPool(2);
                log.setLength(0);
                String[] ran = new String[3];
                List<Callable<String>> tasks = new ArrayList<>();
                for (int i = 0; i < 3; i++) {
                    int n = i;
                    tasks.add(() -> {
                        ran[n] = "ran";
                        if (n == 0 && fails) {
                            throw new Exception();
                        }
                        return "v" + n;
                    });
                }
                // Before the last is handed out, those before it have ended.
                String outcome = invoke(pool, how, new Tasks(tasks, at -> {
                    while (at == 2 && !pool.isQuiescent()) {
                        pause();
                    }
                }));
                pool.close();
                // With two that succeed, either may be first.
                System.out.println(how + (fails ? " after a failure " + outcome : " "
                        + outcome.startsWith("v")) + " last " + ran[2] + " |" + log);
            }
        }
    }

    /** A pool that notes each call of a method it could have handed a task to. */
    static final class Watched extends ForkJoinPool {
        Watched() {
            super(1);
        }

        @Override
        protected <T> RunnableFuture<T> newTaskFor(Callable<T> callable) {
            log.append(" newTaskFor");
            return super.newTaskFor(callable);
        }

        @Override
        public void execute(Runnable task) {
            log.append(" execute(Runnable)");
            super.execute(task);
        }

        @Override
        public void execute(ForkJoinTask<?> task) {
            log.append(" execute(task)");
            super.execute(task);
        }

        @Override
        public <T> ForkJoinTask<T> submit(ForkJoinTask<T> task) {
            log.append(" submit(task)");
            return super.submit(task);
        }

        @Override
        public <T> ForkJoinTask<T> submit(Callable<T> task) {
            log.append(" submit(Callable)");
            return super.submit(task);
        }

        @Override
        public <T> ForkJoinTask<T> externalSubmit(ForkJoinTask<T> task) {
            log.append(" externalSubmit");
            return super.externalSubmit(task);
        }
    }

    static void overrides() throws Exception {
        for (int n = 0; n < 3; n++) {
            String how = HOW[n];
            var pool = new Watched();
            log.setLength(0);
            String outside = invoke(pool, how, List.of(() -> "a"));
            System.out.println("overrides " + how + " outside " + outside + " |" + log);
            pool.submit(() -> {
                log.setLength(0);
                String inside = invoke(pool, how, List.of(() -> "a"));
                System.out.println("overrides " + how + " inside " + inside + " |" + log);
            }).get();
            pool.close();
        }
    }

    static List<Future<String>> all(int how, ForkJoinPool pool, List<Callable<String>> tasks)
            throws InterruptedException {
        return switch (how) {
            case 0 -> pool.invokeAll(tasks);
            case 1 -> pool.invokeAll(tasks, 1, TimeUnit.DAYS);
            default -> pool.invokeAllUninterruptibly(tasks);
        };
    }

    /** What a checked exception of a task becomes. */
    static void wrapping() throws Exception {
        Callable<String> checked = () -> {
            throw new Exception();
        };
        for (int n = 0; n < 3; n++) {
            int how = n;
            // Thrown on another thread, a JVM may wrap it once more, so only the ends are printed.
            var pool = new ForkJoinPool(1);
            Throwable outside = all(how, pool, List.of(checked)).get(0).exceptionNow();
            Throwable root = outside;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            System.out.println("checked " + HOW[how] + " outside "
                    + outside.getClass().getSimpleName() + " root " + root.getClass().getSimpleName());
            pool.close();
            onWorker(false, () -> {
                try {
                    Throwable own = all(how, ForkJoinTask.getPool(), List.of(checked))
                            .get(0).exceptionNow();
                    System.out.println("checked " + HOW[how] + " on its caller "
                            + own.getClass().getSimpleName() + " cause " + (own.getCause() == null
                                    ? "none" : own.getCause().getClass().getSimpleName()));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
        }
    }

    /** invokeAll with the caller's interrupt status set or set by a task. */
    static void pendingInterrupts() throws Exception {
        for (int n = 0; n < 3; n++) {
            String how = HOW[n];
            var pool = new ForkJoinPool(1);
            var release = new CountDownLatch(1);
            // The one worker is held, so no task can be done before the caller looks.
            if (!how.equals("uninterruptibly")) {
                pool.submit(() -> awaitDeaf(release));
            }
            Thread.currentThread().interrupt();
            String outcome = invoke(pool, how, List.of(() -> "a", () -> "b"));
            System.out.println("interrupted " + how + " outside " + outcome + " status "
                    + Thread.interrupted());
            Thread.currentThread().interrupt();
            outcome = invoke(pool, how, List.of());
            System.out.println("interrupted " + how + " empty " + outcome + " status "
                    + Thread.interrupted());
            release.countDown();
            pool.close();
            onWorker(false, () -> {
                Thread caller = Thread.currentThread();
                Callable<String> interrupting = () -> {
                    log.append(" interrupting");
                    caller.interrupt();
                    return "i";
                };
                log.setLength(0);
                caller.interrupt();
                String set = invoke(ForkJoinTask.getPool(), how,
                        List.of(task("a", false, caller), task("b", false, caller)));
                System.out.println("interrupted " + how + " in worker " + set + " status "
                        + Thread.interrupted() + " |" + log);
                log.setLength(0);
                String last = invoke(ForkJoinTask.getPool(), how,
                        List.of(interrupting, task("b", false, caller)));
                System.out.println("last run interrupts " + how + " " + last + " status "
                        + Thread.interrupted() + " |" + log);
                log.setLength(0);
                String first = invoke(ForkJoinTask.getPool(), how,
                        List.of(task("a", false, caller), interrupting));
                System.out.println("first run interrupts " + how + " " + first + " status "
                        + Thread.interrupted() + " |" + log);
            });
        }
    }

    /** Spins, so that no interrupt and no other thread ends the wait. */
    static void spin(long millis) {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        while (System.nanoTime() < end) {
            Thread.onSpinWait();
        }
    }

    static String timed(List<Callable<String>> tasks, long millis) {
        return timed(new Tasks(tasks, at -> { }), millis);
    }

    static String timed(Collection<Callable<String>> tasks, long millis) {
        try {
            return states(ForkJoinTask.getPool().invokeAll(tasks, millis, TimeUnit.MILLISECONDS));
        } catch (InterruptedException e) {
            return "InterruptedException";
        }
    }

    static void limits() throws Exception {
        onWorker(false, () -> {
            Thread caller = Thread.currentThread();
            for (long limit : new long[] {0, -1}) {
                log.setLength(0);
                caller.interrupt();
                String outcome = timed(List.of(task("a", false, caller)), limit);
                System.out.println("interrupted, limit " + limit + " " + outcome + " status "
                        + Thread.interrupted() + " |" + log);
            }
            // The last task, run first, interrupts and outlasts the limit.
            Callable<String> late = () -> {
                log.append(" late");
                spin(500);
                caller.interrupt();
                return "late";
            };
            log.setLength(0);
            String outcome = timed(List.of(task("a", false, caller), late), 500);
            System.out.println("expired and interrupted " + outcome + " status "
                    + Thread.interrupted() + " |" + log);
            // The limit has passed by the time the task is handed over.
            log.setLength(0);
            outcome = timed(new Tasks(List.of(task("a", false, caller)), at -> spin(50)), 10);
            System.out.println("slow hand-over " + outcome + " |" + log);
        });
    }

    static void failingFactory() {
        for (int n = 0; n < 3; n++) {
            var pool = new ForkJoinPool(1, p -> {
                throw new IllegalStateException();
            }, null, false);
            log.setLength(0);
            String outcome = invoke(pool, HOW[n],
                    List.of(task("a", false, null), task("b", false, null)));
            System.out.println("factory throws " + HOW[n] + " " + outcome + " queued "
                    + pool.getQueuedSubmissionCount() + " |" + log);
        }
    }

    static void stealing() {
        int processors = Runtime.getRuntime().availableProcessors();
        for (ExecutorService executor : new ExecutorService[] {Executors.newWorkStealingPool(3),
                Executors.newWorkStealingPool()}) {
            ForkJoinPool pool = (ForkJoinPool) executor;
            int parallelism = pool.getParallelism();
            System.out.println("stealing " + pool.getAsyncMode() + " "
                    + (parallelism == processors ? "processors " : "") + (parallelism == 3) + " "
                    + text(pool).replace("= " + parallelism + ",", "= n,"));
            pool.close();
        }
        for (int parallelism : new int[] {0, -1, 32768}) {
            System.out.println(parallelism + " "
                    + attempt(() -> Executors.newWorkStealingPool(parallelism)));
        }
    }

    static void onWorker(boolean async, Runnable body) throws Exception {
        ForkJoinPool pool = new ForkJoinPool(1,
                ForkJoinPool.defaultForkJoinWorkerThreadFactory, null, async);
        pool.submit(body).get();
        pool.close();
    }

    static void pause() {
        try {
            Thread.sleep(1);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** Waits for the latch whatever interrupts come. */
    static void awaitDeaf(CountDownLatch latch) {
        while (true) {
            try {
                latch.await();
                return;
            } catch (InterruptedException e) {
                // Goes on waiting.
            }
        }
    }
}

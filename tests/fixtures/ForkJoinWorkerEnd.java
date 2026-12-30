import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.concurrent.*;

/** Who hears of what ends a pool's worker, and what the worker answers as its handler. */
public class ForkJoinWorkerEnd {
    static final LinkedBlockingQueue<String> heard = new LinkedBlockingQueue<>();

    @SuppressWarnings("unchecked")
    static <X extends Throwable> void sneaky(Throwable t) throws X {
        throw (X) t;
    }

    static void fail(String kind, String at) {
        switch (kind) {
            case "runtime" -> throw new IllegalStateException(at);
            case "error" -> throw new AssertionError((Object) at);
            case "checked" -> sneaky(new Exception(at));
            default -> {}
        }
    }

    static Thread.UncaughtExceptionHandler named(String name, boolean throwing) {
        return new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                heard.add(name + " heard " + e.getClass().getSimpleName() + " " + e.getMessage()
                        + " suppressed " + e.getSuppressed().length + " cause " + e.getCause());
                if (throwing) {
                    throw new UnsupportedOperationException("from " + name);
                }
            }

            @Override
            public String toString() {
                return name;
            }
        };
    }

    static final class Worker extends ForkJoinWorkerThread {
        final String start;
        final String end;
        /** The worker that this one replaces. Its report is printed first. */
        Worker before;

        Worker(ForkJoinPool pool, String start, String end, String own) {
            super(pool);
            this.start = start;
            this.end = end;
            switch (own) {
                case "quiet" -> setUncaughtExceptionHandler(named("thread", false));
                case "throws" -> setUncaughtExceptionHandler(named("thread", true));
                case "null" -> setUncaughtExceptionHandler(null);
                default -> {}
            }
        }

        @Override
        protected void onStart() {
            if (before != null) {
                try {
                    before.join();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }
            fail(start, "start");
        }

        @Override
        protected void onTermination(Throwable failure) {
            heard.add("ends with " + (failure == null ? null : failure.getMessage()));
            fail(end, "end");
        }
    }

    static String answer(Thread thread) {
        var handler = thread.getUncaughtExceptionHandler();
        return handler == null ? "null" : handler == thread.getThreadGroup() ? "group" : handler.toString();
    }

    static void run(String start, String task, String end, String poolHandler, String own)
            throws Exception {
        heard.clear();
        var workers = new ArrayList<Worker>();
        var handler = poolHandler.equals("none") ? null : named("pool", poolHandler.equals("throws"));
        // Only the first worker fails on starting, so that its replacement runs the tasks.
        var pool = new ForkJoinPool(1, p -> {
            var worker = new Worker(p, workers.isEmpty() ? start : "none", end, own);
            worker.before = workers.isEmpty() ? null : workers.getLast();
            workers.add(worker);
            return worker;
        }, handler, false);
        var answered = pool.submit(() -> answer(Thread.currentThread())).get(5, TimeUnit.SECONDS);
        if (!task.equals("none")) {
            pool.execute(() -> fail(task, "task"));
        }
        pool.submit(() -> 1).get(5, TimeUnit.SECONDS);
        pool.shutdown();
        boolean done = pool.awaitTermination(5, TimeUnit.SECONDS);
        for (var worker : workers) {
            worker.join();
        }
        var lines = new ArrayList<String>();
        heard.drainTo(lines);
        lines.sort(null);
        System.out.println("start " + start + " task " + task + " end " + end + " pool " + poolHandler
                + " own " + own + ": answers " + answered + " " + done + " " + lines);
    }

    /** A pool whose getter the program overrides. */
    static final class Watched extends ForkJoinPool {
        boolean asked;

        Watched(Thread.UncaughtExceptionHandler handler) {
            super(1, ForkJoinPool.defaultForkJoinWorkerThreadFactory, handler, false);
        }

        @Override
        public Thread.UncaughtExceptionHandler getUncaughtExceptionHandler() {
            asked = true;
            return super.getUncaughtExceptionHandler();
        }
    }

    static void asksNothing(Thread.UncaughtExceptionHandler poolHandler) {
        var pool = new Watched(poolHandler);
        var worker = new Worker(pool, "none", "none", "unset");
        System.out.println("unset " + answer(worker) + " asked " + pool.asked);
        for (var chosen : new Thread.UncaughtExceptionHandler[] {named("chosen", false), null}) {
            worker.setUncaughtExceptionHandler(chosen);
            System.out.println("set " + answer(worker) + " asked " + pool.asked);
        }
        pool.shutdown();
    }

    /** The worker fails on starting, and the factory fails to make the next one. */
    static void factoryFails(String end) throws Exception {
        heard.clear();
        var made = new boolean[1];
        var pool = new ForkJoinPool(1, p -> {
            if (made[0]) {
                throw new IllegalArgumentException("factory");
            }
            made[0] = true;
            return new Worker(p, "runtime", end, "unset");
        }, named("pool", false), false);
        pool.execute(() -> {});
        System.out.println("factory fails, end " + end + ": " + heard.poll(5, TimeUnit.SECONDS) + ", "
                + heard.poll(5, TimeUnit.SECONDS));
        pool.shutdownNow();
    }

    public static void main(String[] args) throws Exception {
        factoryFails("none");
        factoryFails("error");
        asksNothing(null);
        asksNothing(named("pool", false));
        String[] kinds = {"none", "runtime", "error", "checked"};
        for (String byDefault : new String[] {"quiet", "throws"}) {
            Thread.setDefaultUncaughtExceptionHandler(named("default", byDefault.equals("throws")));
            System.out.println("default handler " + byDefault);
            for (String poolHandler : new String[] {"none", "quiet", "throws"}) {
                for (String own : new String[] {"unset", "quiet", "throws", "null"}) {
                    for (String end : kinds) {
                        run("none", "none", end, poolHandler, own);
                        run("runtime", "none", end, poolHandler, own);
                    }
                    run("error", "none", "none", poolHandler, own);
                    run("none", "runtime", "none", poolHandler, own);
                    run("none", "error", "runtime", poolHandler, own);
                }
            }
        }
        // Without a default handler the report is printed.
        Thread.setDefaultUncaughtExceptionHandler(null);
        // The stack is left out: its lines are the library's own.
        var printed = new ByteArrayOutputStream();
        var err = System.err;
        System.setErr(new PrintStream(printed, true));
        run("none", "none", "runtime", "none", "unset");
        run("none", "none", "error", "quiet", "null");
        System.setErr(err);
        printed.toString().lines().filter(line -> !line.startsWith("\tat ")).forEach(System.out::println);
    }
}

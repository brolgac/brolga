import java.io.IOException;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.RecursiveTask;

/**
 * Each kind of throwable through join, invoke, get and the state queries. A JVM throws a copy
 * across threads with the original as its cause, so what crosses threads is printed from the
 * deepest cause of the same class.
 */
public class ForkJoinExceptions {
    static Throwable thrown;

    @SuppressWarnings("unchecked")
    static <T extends Throwable> void sneak(Throwable t) throws T {
        throw (T) t;
    }

    static final class Thrower extends RecursiveTask<Object> {
        final Throwable what;
        Thrower(Throwable what) {
            this.what = what;
        }
        @Override
        protected Object compute() {
            thrown = what;
            ForkJoinExceptions.<RuntimeException>sneak(what);
            return null;
        }
    }

    static Throwable original(Throwable t) {
        while (t.getCause() != null && t.getCause().getClass() == t.getClass()) {
            t = t.getCause();
        }
        return t;
    }

    static String describe(Throwable t) {
        if (t == null) {
            return "null";
        }
        t = original(t);
        var text = t.getClass().getSimpleName() + "(" + t.getMessage() + ")" + (t == thrown ? " same" : "");
        return t.getCause() == null ? text : text + " cause=" + describe(t.getCause());
    }

    static void attempt(String what, Callable<Object> call) {
        try {
            System.out.println("  " + what + " = " + call.call());
        } catch (ExecutionException e) {
            System.out.println("  " + what + " ! ExecutionException > " + describe(e.getCause()));
        } catch (Throwable t) {
            System.out.println("  " + what + " ! " + describe(t));
        }
    }

    static void all(ForkJoinTask<?> task) {
        attempt("join", task::join);
        attempt("join again", task::join);
        attempt("invoke", task::invoke);
        attempt("get", task::get);
        attempt("getException", () -> describe(task.getException()));
        attempt("exceptionNow", () -> describe(task.exceptionNow()));
        attempt("resultNow", task::resultNow);
        attempt("state", () -> task.state() + " done=" + task.isDone() + " cancelled=" + task.isCancelled()
                + " normal=" + task.isCompletedNormally() + " abnormal=" + task.isCompletedAbnormally()
                + " raw=" + task.getRawResult());
        attempt("quietlyJoin", () -> {
            task.quietlyJoin();
            return "returned";
        });
    }

    static RecursiveAction action(String name, boolean fails, StringBuilder ran) {
        return new RecursiveAction() {
            @Override
            protected void compute() {
                ran.append(name);
                if (fails) {
                    throw new Error(name);
                }
            }
        };
    }

    public static void main(String[] args) throws Exception {
        var pool = new ForkJoinPool(1);
        Throwable[] kinds = {new IllegalStateException("u"), new Error("e"), new IOException("c"),
            new CancellationException("mine")};
        for (var kind : kinds) {
            var name = kind.getClass().getSimpleName();
            System.out.println(name + " across threads");
            var crossed = new Thrower(kind);
            pool.execute(crossed);
            crossed.quietlyJoin();
            all(crossed);
            System.out.println(name + " by invoke on main");
            var here = new Thrower(kind);
            attempt("invoke", here::invoke);
            attempt("getException", () -> describe(here.getException()));
            System.out.println(name + " joined by the worker that forked it");
            var forked = new Thrower(kind);
            pool.submit(() -> {
                forked.fork();
                attempt("join", forked::join);
            }).get();
            System.out.println(name + " completeExceptionally");
            var completed = new Thrower(kind);
            completed.completeExceptionally(kind);
            thrown = kind;
            all(completed);
        }

        System.out.println("adapters");
        Callable<Object> io = () -> {
            throw new IOException("c");
        };
        attempt("adapt invoke", () -> ForkJoinTask.adapt(io).invoke());
        attempt("adaptInterruptible invoke", () -> ForkJoinTask.adaptInterruptible(io).invoke());
        attempt("submit from outside", () -> pool.submit(io).get());
        attempt("invokeAll", () -> pool.invokeAll(List.of(io)).get(0).get());
        attempt("invokeAny", () -> pool.invokeAny(List.of(io)));
        pool.submit(() -> {
            var inside = pool.submit(io);
            attempt("submit from a worker, get", inside::get);
            attempt("submit from a worker, join", inside::join);
        }).get();

        for (int bad = 0; bad < 3; bad++) {
            int failing = bad;
            attempt("invokeAll failing " + bad, () -> pool.submit(() -> {
                var ran = new StringBuilder();
                var tasks = new RecursiveAction[] {action("a", failing == 0, ran),
                    action("b", failing == 1, ran), action("c", failing == 2, ran)};
                try {
                    ForkJoinTask.invokeAll(tasks);
                    return "no";
                } catch (Error e) {
                    return e.getMessage() + " ran " + ran + " " + tasks[0].state() + " " + tasks[1].state()
                            + " " + tasks[2].state();
                }
            }).get());
        }
        attempt("invokeAll null", () -> {
            ForkJoinTask.invokeAll(action("a", false, new StringBuilder()), null);
            return "no";
        });
        attempt("completeExceptionally(null)", () -> {
            var task = new Thrower(null);
            task.completeExceptionally(null);
            return task.getException().getClass().getSimpleName() + " " + task.getException().getCause();
        });
        pool.close();
    }
}

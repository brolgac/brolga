import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/** Cancellation, interrupts, completing by hand, reinitialize, tags and adapters. */
public class ForkJoinCancelAndComplete {
    static final ForkJoinPool pool = new ForkJoinPool(1);

    static void attempt(String what, Callable<Object> call) {
        try {
            System.out.println("  " + what + " = " + call.call());
        } catch (Throwable t) {
            System.out.println("  " + what + " ! " + t.getClass().getSimpleName() + "(" + t.getMessage() + ")");
        }
    }

    static void queries(ForkJoinTask<?> task) {
        attempt("join", task::join);
        attempt("invoke", task::invoke);
        attempt("get", task::get);
        attempt("getException", () -> task.getException() == null ? null
                : task.getException().getClass().getSimpleName());
        attempt("exceptionNow", () -> task.exceptionNow().getClass().getSimpleName());
        attempt("resultNow", task::resultNow);
        attempt("state", () -> task.state() + " done=" + task.isDone() + " cancelled=" + task.isCancelled());
    }

    /** Whether cancel(true) on a running task interrupts it. */
    static String interrupts(Function<Runnable, Future<?>> submit) throws InterruptedException {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        var ended = new CountDownLatch(1);
        var seen = new AtomicReference<>("not interrupted");
        var future = submit.apply(() -> {
            started.countDown();
            try {
                gate.await();
            } catch (InterruptedException e) {
                seen.set("interrupted");
            }
            ended.countDown();
        });
        started.await();
        boolean cancelled = future.cancel(true);
        if (!ended.await(300, TimeUnit.MILLISECONDS)) {
            gate.countDown();
            ended.await();
        }
        return cancelled + " " + seen.get() + " " + future.state();
    }

    public static void main(String[] args) throws Exception {
        System.out.println("cancelled");
        var cancelled = ForkJoinTask.adapt(() -> "never");
        System.out.println("  cancel " + cancelled.cancel(true) + " " + cancelled.cancel(false));
        queries(cancelled);

        System.out.println("done normally");
        var task = ForkJoinTask.adapt(() -> "v");
        task.invoke();
        System.out.println("  cancel " + task.cancel(true));
        task.completeExceptionally(new Error("late"));
        queries(task);
        task.complete("w");
        System.out.println("  completed again " + task.join() + " " + task.state());
        task.reinitialize();
        System.out.println("  reinitialized " + task.isDone() + " raw=" + task.getRawResult() + " "
                + task.getException());
        task.complete("z");
        System.out.println("  completed by hand " + task.invoke());
        task.reinitialize();
        task.quietlyComplete();
        System.out.println("  quietly completed " + task.join());
        System.out.println("  tags " + task.setForkJoinTaskTag((short) 7) + " "
                + task.compareAndSetForkJoinTaskTag((short) 1, (short) 2) + " "
                + task.compareAndSetForkJoinTaskTag((short) 7, (short) 8) + " " + task.getForkJoinTaskTag());
        task.reinitialize();
        System.out.println("  tag after reinitialize " + task.getForkJoinTaskTag());

        System.out.println("adapters");
        var count = new int[1];
        var counting = ForkJoinTask.adapt(() -> count[0]++);
        counting.invoke();
        counting.invoke();
        counting.join();
        System.out.println("  runs once " + count[0]);
        System.out.println("  " + ForkJoinTask.adapt(() -> {}).invoke() + " "
                + ForkJoinTask.adapt(() -> {}, "r").invoke() + " "
                + ForkJoinTask.adaptInterruptible(() -> {}, "s").invoke() + " "
                + ForkJoinTask.adaptInterruptible(() -> {}).invoke() + " "
                + ForkJoinTask.adaptInterruptible(() -> "c").invoke());

        var held = new ForkJoinTask<Integer>() {
            Integer value;
            @Override
            public Integer getRawResult() {
                return value;
            }
            @Override
            protected void setRawResult(Integer result) {
                value = result;
            }
            @Override
            protected boolean exec() {
                return false;
            }
        };
        pool.execute(held);
        pool.awaitQuiescence(1, TimeUnit.HOURS);
        System.out.println("  exec false, done " + held.isDone());
        held.complete(4);
        System.out.println("  then " + held.join());

        attempt("cancel queued", () -> pool.submit(() -> {
            var ran = new boolean[1];
            var queued = ForkJoinTask.adapt(() -> ran[0] = true);
            queued.fork();
            queued.cancel(false);
            ForkJoinTask.helpQuiesce();
            return "ran " + ran[0] + " unfork " + queued.tryUnfork();
        }).get());

        System.out.println("cancel(true) of a running task");
        attempt("submit callable", () -> interrupts(body -> pool.submit(() -> {
            body.run();
            return 1;
        })));
        attempt("submit runnable", () -> interrupts(body -> pool.submit(body)));
        attempt("submit with result", () -> interrupts(body -> pool.submit(body, 1)));
        attempt("adaptInterruptible", () -> interrupts(body -> pool.submit(ForkJoinTask.adaptInterruptible(body))));
        attempt("adapt", () -> interrupts(body -> pool.submit(ForkJoinTask.adapt(body))));

        System.out.println("interrupts while waiting");
        attempt("get from main", () -> {
            Thread.currentThread().interrupt();
            return ForkJoinTask.adapt(() -> 1).get();
        });
        System.out.println("  status " + Thread.interrupted());
        attempt("get of a done task", () -> {
            var done = ForkJoinTask.adapt(() -> 2);
            done.invoke();
            Thread.currentThread().interrupt();
            return done.get() + " " + done.quietlyJoin(1, TimeUnit.HOURS) + " " + Thread.interrupted();
        });
        attempt("join from main", () -> {
            Thread.currentThread().interrupt();
            var joined = ForkJoinTask.adapt(() -> 5);
            pool.execute(joined);
            return joined.join() + " " + Thread.interrupted();
        });
        attempt("get in a worker", () -> pool.submit(() -> {
            var queued = ForkJoinTask.adapt(() -> 1);
            queued.fork();
            Thread.currentThread().interrupt();
            try {
                return "returned " + queued.get();
            } catch (InterruptedException e) {
                return "InterruptedException, done " + queued.isDone();
            }
        }).get());
        attempt("join in a worker", () -> pool.submit(() -> {
            var queued = ForkJoinTask.adapt(() -> 1);
            queued.fork();
            Thread.currentThread().interrupt();
            return queued.join() + " " + Thread.interrupted();
        }).get());
        attempt("next task's status", () -> {
            pool.submit(() -> Thread.currentThread().interrupt()).get();
            return pool.submit(() -> Thread.currentThread().isInterrupted()).get();
        });

        System.out.println("limits");
        attempt("never forked, timed get", () -> ForkJoinTask.adapt(() -> 1).get(10, TimeUnit.MILLISECONDS));
        attempt("never forked, quietlyJoin", () -> ForkJoinTask.adapt(() -> 1).quietlyJoin(10, TimeUnit.MILLISECONDS));
        attempt("never forked, uninterruptibly", () -> {
            Thread.currentThread().interrupt();
            var result = ForkJoinTask.adapt(() -> 1).quietlyJoinUninterruptibly(10, TimeUnit.MILLISECONDS);
            return result + " " + Thread.interrupted();
        });
        attempt("done, timed get", () -> {
            var done = ForkJoinTask.adapt(() -> 3);
            done.quietlyInvoke();
            return done.get(0, TimeUnit.SECONDS);
        });
        pool.shutdownNow();
    }
}

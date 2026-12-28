import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.TimeUnit;

/**
 * Every waiting method of a pool and of a task, interrupted before the call and during it, on the
 * common pool and on one of the program's own, from outside the pool and from a worker: which
 * throw, and which keep the status. Then what an adapter's own run sees of an interrupt.
 */
public class ForkJoinInterrupts {
    static final String[] METHODS = {
        "awaitTermination", "awaitQuiescence", "invoke", "invokeAll", "invokeAllTimed", "invokeAny",
        "invokeAnyTimed", "invokeAllUninterruptibly", "close", "managedBlock", "join", "quietlyJoin",
        "taskInvoke", "quietlyInvoke", "staticInvokeAll", "get", "getTimed", "quietlyJoinTimed",
        "quietlyJoinUninterruptibly", "helpQuiesce",
    };

    static void hold(CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try {
                latch.await();
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** A task another worker has begun, so that a wait for it waits. */
    static ForkJoinTask<String> running(ForkJoinPool pool, Callable<String> body) throws Exception {
        var entered = new CountDownLatch(1);
        var task = pool.submit(() -> {
            entered.countDown();
            return body.call();
        });
        entered.await();
        return task;
    }

    static void busy(ForkJoinPool pool, CountDownLatch release) throws InterruptedException {
        var entered = new CountDownLatch(1);
        pool.execute(() -> {
            entered.countDown();
            hold(release);
        });
        entered.await();
    }

    /** Makes ready what {@code method} waits for, and returns the call that waits. */
    static Callable<Object> prepare(String method, ForkJoinPool pool, CountDownLatch release)
            throws Exception {
        Callable<String> body = () -> {
            hold(release);
            return "v";
        };
        boolean common = pool == ForkJoinPool.commonPool();
        switch (method) {
            case "awaitTermination" -> {
                busy(pool, release);
                pool.shutdown();
                return () -> pool.awaitTermination(30, TimeUnit.SECONDS);
            }
            case "awaitQuiescence" -> {
                busy(pool, release);
                return () -> pool.awaitQuiescence(30, TimeUnit.SECONDS);
            }
            case "invoke" -> {
                return () -> pool.invoke(ForkJoinTask.adapt(body));
            }
            case "invokeAll" -> {
                return () -> pool.invokeAll(List.of(body)).get(0).state();
            }
            case "invokeAllTimed" -> {
                return () -> pool.invokeAll(List.of(body), 30, TimeUnit.SECONDS).get(0).state();
            }
            case "invokeAny" -> {
                return () -> pool.invokeAny(List.of(body));
            }
            case "invokeAnyTimed" -> {
                return () -> pool.invokeAny(List.of(body), 30, TimeUnit.SECONDS);
            }
            case "invokeAllUninterruptibly" -> {
                return () -> pool.invokeAllUninterruptibly(List.of(body)).get(0).state();
            }
            case "close" -> {
                if (!common) {
                    busy(pool, release);
                }
                return () -> {
                    pool.close();
                    return pool.isTerminated();
                };
            }
            case "managedBlock" -> {
                return () -> {
                    ForkJoinPool.managedBlock(new ForkJoinPool.ManagedBlocker() {
                        boolean done;
                        @Override
                        public boolean isReleasable() {
                            return done;
                        }
                        @Override
                        public boolean block() throws InterruptedException {
                            release.await();
                            done = true;
                            return true;
                        }
                    });
                    return "released";
                };
            }
            case "helpQuiesce" -> {
                busy(pool, release);
                return () -> {
                    ForkJoinTask.helpQuiesce();
                    return "quiet";
                };
            }
            default -> {
                var task = running(pool, body);
                return switch (method) {
                    case "join" -> () -> task.join();
                    case "quietlyJoin" -> () -> {
                        task.quietlyJoin();
                        return task.state();
                    };
                    case "taskInvoke" -> () -> task.invoke();
                    case "quietlyInvoke" -> () -> {
                        task.quietlyInvoke();
                        return task.state();
                    };
                    case "staticInvokeAll" -> () -> {
                        ForkJoinTask.invokeAll(List.of(task));
                        return task.state();
                    };
                    case "get" -> () -> task.get();
                    case "getTimed" -> () -> task.get(30, TimeUnit.SECONDS);
                    case "quietlyJoinTimed" -> () -> task.quietlyJoin(30, TimeUnit.SECONDS);
                    case "quietlyJoinUninterruptibly" ->
                            () -> task.quietlyJoinUninterruptibly(30, TimeUnit.SECONDS);
                    default -> throw new AssertionError(method);
                };
            }
        }
    }

    static String attempt(String method, ForkJoinPool pool, boolean before) {
        var release = new CountDownLatch(1);
        var returned = new CountDownLatch(1);
        var calling = new CountDownLatch(1);
        Thread caller = Thread.currentThread();
        var helper = new Thread(() -> {
            try {
                calling.await();
                if (!before) {
                    while (caller.getState() != Thread.State.WAITING
                            && caller.getState() != Thread.State.TIMED_WAITING) {
                        Thread.sleep(1);
                    }
                    Thread.sleep(20);
                    caller.interrupt();
                }
                // A wait that goes on past the interrupt is let go after a while.
                if (!returned.await(200, TimeUnit.MILLISECONDS)) {
                    release.countDown();
                }
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        String result;
        try {
            var call = prepare(method, pool, release);
            helper.start();
            if (before) {
                caller.interrupt();
            }
            calling.countDown();
            result = "returned " + call.call();
        } catch (Throwable thrown) {
            result = thrown.getClass().getSimpleName();
        }
        result += " status " + Thread.interrupted();
        returned.countDown();
        release.countDown();
        while (helper.isAlive()) {
            try {
                helper.join();
            } catch (InterruptedException e) {
                result += " (late)";
            }
        }
        Thread.interrupted();
        return result;
    }

    /** Where the JVM was seen to vary, or runs on the caller what this library runs elsewhere. */
    static boolean left(String method, boolean before, boolean common, boolean inside) {
        return switch (method) {
            // A worker that closed its own pool would wait for itself.
            case "close" -> inside && !common || common && !before;
            // A wait for quiescence may run queued tasks on the waiting thread.
            case "awaitQuiescence" -> before || inside;
            case "helpQuiesce" -> !inside || !before;
            // From a worker these run the task they made themselves, then there is no wait.
            case "invokeAll", "invokeAllTimed" -> inside && !before;
            default -> false;
        };
    }

    static void run(String method, ForkJoinPool pool, boolean before, boolean inside)
            throws Exception {
        boolean common = pool == ForkJoinPool.commonPool();
        String result;
        if (inside) {
            result = pool.submit(() -> attempt(method, pool, before)).get(20, TimeUnit.SECONDS);
        } else {
            result = attempt(method, pool, before);
        }
        System.out.println(method + (before ? " before" : " during") + (common ? " common" : " own")
                + (inside ? " inside" : " outside") + ": " + result);
    }

    static void adapters(String where) {
        var nobody = new ForkJoinPool(1, pool -> null, null, false);
        Callable<String> saw = () -> "saw " + Thread.currentThread().isInterrupted();
        var seen = new String[1];
        Runnable look = () -> seen[0] = "saw " + Thread.currentThread().isInterrupted();
        String[] names = {
            "adapt callable", "adaptInterruptible callable", "adapt runnable",
            "adaptInterruptible runnable", "submit callable", "submit runnable", "submit with result",
        };
        List<ForkJoinTask<?>> tasks = List.of(ForkJoinTask.adapt(saw),
                ForkJoinTask.adaptInterruptible(saw), ForkJoinTask.adapt(look),
                ForkJoinTask.adaptInterruptible(look), nobody.submit(saw), nobody.submit(look),
                nobody.submit(look, "r"));
        for (int i = 0; i < names.length; i++) {
            seen[0] = "";
            Thread.currentThread().interrupt();
            tasks.get(i).quietlyInvoke();
            System.out.println(where + " " + names[i] + ": " + tasks.get(i).getRawResult() + " "
                    + seen[0] + " status " + Thread.interrupted());
        }
        Thread.currentThread().interrupt();
        var all = ForkJoinPool.commonPool().invokeAllUninterruptibly(List.of(saw));
        System.out.println(where + " invokeAllUninterruptibly: status " + Thread.interrupted() + " "
                + all.get(0).isDone());
    }

    /** What answers without looking at the status, or throws with no time to wait. */
    static void noWait(String what, Callable<Object> call) {
        Thread.currentThread().interrupt();
        String result;
        try {
            result = "returned " + call.call();
        } catch (Exception e) {
            result = e.getClass().getSimpleName();
        }
        System.out.println(what + ": " + result + " status " + Thread.interrupted());
    }

    public static void main(String[] args) throws Exception {
        var common = ForkJoinPool.commonPool();
        for (String method : METHODS) {
            for (boolean before : new boolean[] {true, false}) {
                for (boolean isCommon : new boolean[] {true, false}) {
                    for (boolean inside : new boolean[] {false, true}) {
                        if (left(method, before, isCommon, inside)) {
                            continue;
                        }
                        var pool = isCommon ? common : new ForkJoinPool(3);
                        run(method, pool, before, inside);
                        common.awaitQuiescence(20, TimeUnit.SECONDS);
                        if (!isCommon) {
                            pool.shutdown();
                        }
                    }
                }
            }
        }
        adapters("outside");
        new ForkJoinPool(2).submit(() -> adapters("inside")).get();

        // A worker of any pool submits a plain adapter, which wraps a checked exception.
        var one = new ForkJoinPool(2);
        var other = new ForkJoinPool(2);
        Callable<String> fails = () -> {
            throw new java.io.IOException("checked");
        };
        System.out.println(one.submit(() -> {
            var same = one.submit(fails);
            var across = other.submit(fails);
            same.quietlyJoin();
            across.quietlyJoin();
            return same.getException().getClass().getSimpleName() + " "
                    + across.getException().getClass().getSimpleName();
        }).get());
        var outside = one.submit(fails);
        outside.quietlyJoin();
        System.out.println(outside.getException().getClass().getSimpleName());

        noWait("quiet common awaitTermination", () -> common.awaitTermination(1, TimeUnit.SECONDS));
        var release = new CountDownLatch(1);
        busy(common, release);
        noWait("busy common awaitTermination", () -> common.awaitTermination(0, TimeUnit.SECONDS));
        release.countDown();
        var fresh = new ForkJoinPool(2);
        noWait("running awaitTermination", () -> fresh.awaitTermination(0, TimeUnit.SECONDS));
        fresh.shutdown();
        noWait("terminated awaitTermination", () -> fresh.awaitTermination(1, TimeUnit.SECONDS));
        var done = ForkJoinTask.adapt(() -> "done");
        done.quietlyInvoke();
        noWait("done get", () -> done.get());
        noWait("done timed get", () -> done.get(1, TimeUnit.SECONDS));
        noWait("done quietlyJoin", () -> done.quietlyJoin(1, TimeUnit.SECONDS));
        noWait("done join", () -> done.join());
        var never = ForkJoinTask.adapt(() -> "never");
        noWait("get with no time", () -> never.get(0, TimeUnit.SECONDS));
        noWait("quietlyJoin with no time", () -> never.quietlyJoin(0, TimeUnit.SECONDS));
        System.out.println(Thread.currentThread() instanceof ForkJoinWorkerThread);
    }
}

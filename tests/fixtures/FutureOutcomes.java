import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/** {@code FutureTask} and {@code Future}'s own methods, on one thread and across two. */
public class FutureOutcomes {
    interface Call {
        Object call() throws Exception;
    }

    static void show(String label, Call call) {
        try {
            System.out.println(label + " = " + call.call());
        } catch (Exception e) {
            Throwable cause = e.getCause();
            System.out.println(label + " threw " + e.getClass().getName() + " " + e.getMessage()
                    + (cause == null ? "" : " (" + cause.getClass().getName() + ")"));
        }
    }

    static void states(String label, Future<?> future) {
        show(label + " done", () -> future.isDone() + " cancelled " + future.isCancelled());
        show(label + " state", future::state);
        show(label + " resultNow", future::resultNow);
        show(label + " exceptionNow", () -> future.exceptionNow().getMessage());
    }

    /** A future that is not a {@code FutureTask}, so the interface's defaults answer. */
    static Future<String> custom(boolean done, boolean cancelled, Throwable failure) {
        return new Future<String>() {
            @Override
            public boolean cancel(boolean interrupt) {
                return false;
            }

            @Override
            public boolean isCancelled() {
                return cancelled;
            }

            @Override
            public boolean isDone() {
                return done;
            }

            @Override
            public String get() throws ExecutionException {
                if (failure != null) {
                    throw new ExecutionException(failure);
                }
                return "value";
            }

            @Override
            public String get(long timeout, TimeUnit unit) throws ExecutionException {
                return get();
            }
        };
    }

    static Future<String> interruptedOnce(Throwable failure) {
        return new Future<String>() {
            boolean first = true;

            public boolean cancel(boolean interrupt) { return false; }
            public boolean isCancelled() { return false; }
            public boolean isDone() { return true; }
            public String get() throws InterruptedException, ExecutionException {
                if (first) {
                    first = false;
                    Thread.interrupted();
                    throw new InterruptedException();
                }
                if (failure != null) {
                    throw new ExecutionException(failure);
                }
                return "value";
            }
            public String get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException {
                return get();
            }
        };
    }

    /** A thread that counts the calls of its interrupt. */
    static final class Interrupted extends Thread {
        int calls;

        Interrupted(Runnable task) {
            super(task);
        }

        @Override
        public void interrupt() {
            calls++;
            super.interrupt();
        }
    }

    static Future<String> interruptedOften(int times, Throwable failure) {
        return new Future<String>() {
            int left = times;

            public boolean cancel(boolean interrupt) { return false; }
            public boolean isCancelled() { return false; }
            public boolean isDone() { return true; }
            public String get() throws InterruptedException, ExecutionException {
                if (left > 0) {
                    left--;
                    throw new InterruptedException();
                }
                if (failure instanceof Error error) {
                    throw error;
                }
                if (failure != null) {
                    throw new ExecutionException(failure);
                }
                return "value";
            }
            public String get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException {
                return get();
            }
        };
    }

    static void often(String label, Call call) throws InterruptedException {
        Interrupted thread = new Interrupted(() -> {
            try {
                show(label, call);
            } catch (Error e) {
                System.out.println(label + " threw " + e.getClass().getName());
            }
            System.out.println(label + " left interrupted " + Thread.currentThread().isInterrupted());
        });
        thread.start();
        thread.join();
        System.out.println(label + " calls of interrupt " + thread.calls);
    }

    /** Prints the hooks {@code FutureTask} calls. */
    static final class Traced extends FutureTask<String> {
        Traced(Runnable task) {
            super(task, "traced");
        }

        @Override
        protected void done() {
            System.out.println("done() cancelled " + isCancelled());
        }

        boolean again() {
            return runAndReset();
        }
    }

    public static void main(String[] args) throws Exception {
        show("retry result", interruptedOnce(null)::resultNow);
        System.out.println("retry result interrupted " + Thread.interrupted());
        show("retry failure", () -> interruptedOnce(new Exception("retry")).exceptionNow().getMessage());
        System.out.println("retry failure interrupted " + Thread.interrupted());
        show("retry state", interruptedOnce(new Exception("retry"))::state);
        System.out.println("retry state interrupted " + Thread.interrupted());
        for (int times : new int[] {3, 100_000}) {
            often("result after " + times, interruptedOften(times, null)::resultNow);
            often("failure after " + times, () -> interruptedOften(times, new Exception("often")).exceptionNow().getMessage());
            often("state after " + times, interruptedOften(times, null)::state);
        }
        often("error after 3", interruptedOften(3, new AssertionError())::resultNow);
        states("pending custom", custom(false, false, null));
        states("cancelled custom", custom(true, true, null));
        states("failed custom", custom(true, false, new Error("broke")));
        states("done custom", custom(true, false, null));

        FutureTask<String> task = new FutureTask<>(() -> "result");
        states("new task", task);
        show("timed get", () -> task.get(1, TimeUnit.MILLISECONDS));
        task.run();
        task.run();
        states("run task", task);
        show("cancel after", () -> task.cancel(true));
        show("toString", () -> task.toString().substring(task.toString().indexOf('[')));

        FutureTask<String> failing = new FutureTask<>(() -> {
            throw new IllegalStateException("no");
        });
        failing.run();
        states("failing task", failing);
        show("get", failing::get);
        show("toString", () -> failing.toString().substring(failing.toString().indexOf('[')));

        FutureTask<String> cancelled = new FutureTask<>(() -> "never");
        show("cancel", () -> cancelled.cancel(false));
        show("cancel again", () -> cancelled.cancel(false));
        cancelled.run();
        states("cancelled task", cancelled);
        show("get", cancelled::get);
        show("toString", () -> cancelled.toString().substring(cancelled.toString().indexOf('[')));

        Traced repeated = new Traced(() -> System.out.println("body"));
        System.out.println("again " + repeated.again() + " " + repeated.again() + " " + repeated.isDone());
        repeated.run();
        System.out.println(repeated.get());

        FutureTask<String> shared = new FutureTask<>(() -> "from the other thread");
        Thread waiter = new Thread(() -> show("waiter got", shared::get));
        waiter.start();
        while (waiter.getState() != Thread.State.WAITING) {
            Thread.sleep(1);
        }
        System.out.println("waiter is " + waiter.getState());
        shared.run();
        waiter.join();

        FutureTask<String> never = new FutureTask<>(() -> "never");
        Thread interrupted = new Thread(() -> show("interrupted get", never::get));
        interrupted.start();
        Thread.sleep(5);
        interrupted.interrupt();
        interrupted.join();

        Thread runner;
        AtomicBoolean started = new AtomicBoolean();
        AtomicBoolean wasInterrupted = new AtomicBoolean();
        FutureTask<String> running = new FutureTask<>(() -> {
            started.set(true);
            try {
                Thread.sleep(60_000);
                return "slept";
            } catch (InterruptedException e) {
                wasInterrupted.set(true);
                return "ignored";
            }
        });
        runner = new Thread(running);
        runner.start();
        while (!started.get()) {
            Thread.sleep(1);
        }
        show("cancel running", () -> running.cancel(true));
        runner.join();
        // Printed here, since the runner and this thread are not ordered after the cancel.
        System.out.println("running task interrupted " + wasInterrupted.get());
        show("its get", running::get);

        Thread.currentThread().interrupt();
        show("done get while interrupted", task::get);
        System.out.println("still interrupted " + Thread.interrupted());
        Thread.currentThread().interrupt();
        show("pending get while interrupted", () -> new FutureTask<>(() -> 1).get());
        System.out.println("still interrupted " + Thread.interrupted());
        try {
            new FutureTask<>(() -> 1).get(0, TimeUnit.SECONDS);
        } catch (TimeoutException | CancellationException e) {
            System.out.println("zero wait timed out");
        }
    }
}

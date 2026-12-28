import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.Future;
import java.util.concurrent.RecursiveTask;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Methods a program overrides on workers, tasks and blockers: which of them a pool calls, and
 * that one that throws leaves the pool whole. Also which of its own methods a subclass of the pool
 * sees called.
 */
public class ForkJoinProgramCode {
    static class Worker extends ForkJoinWorkerThread {
        Worker(ForkJoinPool pool) {
            super(pool);
        }
        @Override
        public boolean equals(Object other) {
            throw new IllegalStateException("equals called");
        }
        @Override
        public int hashCode() {
            throw new IllegalStateException("hashCode called");
        }
        @Override
        public String toString() {
            throw new IllegalStateException("toString called");
        }
        @Override
        public int getPoolIndex() {
            System.out.println("getPoolIndex called");
            return 0;
        }
    }

    @SuppressWarnings("serial")
    static final class Task extends RecursiveTask<Integer> {
        final int depth;
        Task(int depth) {
            this.depth = depth;
        }
        @Override
        protected Integer compute() {
            if (depth == 0) {
                return 1;
            }
            var left = new Task(depth - 1);
            var right = new Task(depth - 1);
            invokeAll(left, right);
            return left.join() + right.join();
        }
        @Override
        public boolean equals(Object other) {
            throw new IllegalStateException("equals called");
        }
        @Override
        public int hashCode() {
            throw new IllegalStateException("hashCode called");
        }
        @Override
        public String toString() {
            throw new IllegalStateException("toString called");
        }
    }

    static final class Blocker implements ForkJoinPool.ManagedBlocker {
        boolean released;
        @Override
        public boolean isReleasable() {
            return released;
        }
        @Override
        public boolean block() {
            released = true;
            return false;
        }
        @Override
        public boolean equals(Object other) {
            throw new IllegalStateException("equals called");
        }
        @Override
        public int hashCode() {
            throw new IllegalStateException("hashCode called");
        }
    }

    /** Records each of the pool's methods that is called. */
    static final class Recording extends ForkJoinPool {
        final Set<String> calls = new LinkedHashSet<>();
        boolean recording;

        Recording() {
            super(2);
        }
        private void called(String name) {
            if (recording) {
                calls.add(name);
            }
        }
        @Override
        public <T> T invoke(ForkJoinTask<T> task) {
            called("invoke");
            return super.invoke(task);
        }
        @Override
        public void execute(ForkJoinTask<?> task) {
            called("execute(task)");
            super.execute(task);
        }
        @Override
        public void execute(Runnable task) {
            called("execute(runnable)");
            super.execute(task);
        }
        @Override
        public <T> ForkJoinTask<T> submit(ForkJoinTask<T> task) {
            called("submit(task)");
            return super.submit(task);
        }
        @Override
        public <T> ForkJoinTask<T> submit(Callable<T> task) {
            called("submit(callable)");
            return super.submit(task);
        }
        @Override
        public <T> ForkJoinTask<T> submit(Runnable task, T value) {
            called("submit(runnable,value)");
            return super.submit(task, value);
        }
        @Override
        public ForkJoinTask<?> submit(Runnable task) {
            called("submit(runnable)");
            return super.submit(task);
        }
        @Override
        protected <T> RunnableFuture<T> newTaskFor(Callable<T> task) {
            called("newTaskFor(callable)");
            return super.newTaskFor(task);
        }
        @Override
        protected <T> RunnableFuture<T> newTaskFor(Runnable task, T value) {
            called("newTaskFor(runnable)");
            return super.newTaskFor(task, value);
        }
        @Override
        public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks)
                throws InterruptedException {
            called("invokeAll");
            return super.invokeAll(tasks);
        }
        @Override
        public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks, long timeout, 
                TimeUnit unit)
                throws InterruptedException {
            called("invokeAll(timed)");
            return super.invokeAll(tasks, timeout, unit);
        }
        @Override
        public void shutdown() {
            called("shutdown");
            super.shutdown();
        }
        @Override
        public List<Runnable> shutdownNow() {
            called("shutdownNow");
            return super.shutdownNow();
        }
        @Override
        public boolean isShutdown() {
            called("isShutdown");
            return super.isShutdown();
        }
        @Override
        public boolean isTerminating() {
            called("isTerminating");
            return super.isTerminating();
        }
        @Override
        public boolean isTerminated() {
            called("isTerminated");
            return super.isTerminated();
        }
        @Override
        public boolean isQuiescent() {
            called("isQuiescent");
            return super.isQuiescent();
        }
        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
            called("awaitTermination");
            return super.awaitTermination(timeout, unit);
        }
        @Override
        public boolean awaitQuiescence(long timeout, TimeUnit unit) {
            called("awaitQuiescence");
            return super.awaitQuiescence(timeout, unit);
        }
        @Override
        public void close() {
            called("close");
            super.close();
        }
    }

    interface Operation {
        void run(Recording pool) throws Exception;
    }

    /** Runs one operation on pools in several states, and lists the calls. */
    static void calls(String name, Operation operation) throws Exception {
        for (String state : new String[] {"fresh", "used", "busy", "shut", "interrupted"}) {
            var pool = new Recording();
            if (!state.equals("fresh")) {
                pool.submit(() -> { }).get();
            }
            if (state.equals("busy")) {
                pool.execute(() -> pause(50));
                pool.execute(() -> pause(50));
                pool.execute(() -> pause(1));
            }
            if (state.equals("shut")) {
                pool.shutdown();
            }
            pool.recording = true;
            if (state.equals("interrupted")) {
                Thread.currentThread().interrupt();
            }
            String outcome = "returned";
            try {
                operation.run(pool);
            } catch (Exception e) {
                outcome = e.getClass().getSimpleName();
            }
            boolean interrupted = Thread.interrupted();
            pool.recording = false;
            System.out.println(name + " " + state + ": " + outcome + " " + pool.calls
                    + " interrupted " + interrupted);
            pool.close();
        }
    }

    static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static void ownCalls() throws Exception {
        calls("close", pool -> pool.close());
        calls("shutdown", pool -> pool.shutdown());
        calls("shutdownNow", pool -> pool.shutdownNow());
        calls("awaitTermination", pool -> pool.awaitTermination(1, TimeUnit.MILLISECONDS));
        calls("awaitQuiescence", pool -> pool.awaitQuiescence(10, TimeUnit.SECONDS));
        Callable<Integer> slow = () -> {
            Thread.sleep(50);
            return 1;
        };
        List<Callable<Integer>> two = List.of(slow, slow);
        calls("invokeAll", pool -> pool.invokeAll(two));
        calls("invokeAll timed", pool -> pool.invokeAll(two, 10, TimeUnit.SECONDS));
        calls("invokeAll of none", pool -> pool.invokeAll(List.<Callable<Integer>>of()));
    }

    static void hold(CountDownLatch latch) {
        while (true) {
            try {
                latch.await();
                return;
            } catch (InterruptedException e) {
                // Held on.
            }
        }
    }

    static void ended(String what, ForkJoinPool pool) throws InterruptedException {
        pool.shutdown();
        System.out.println(what + " terminated " + pool.awaitTermination(10, TimeUnit.SECONDS)
                + " size " + pool.getPoolSize());
    }

    public static void main(String[] args) throws Exception {
        ownCalls();
        var pool = new ForkJoinPool(2, Worker::new, (thread, thrown) ->
                System.out.println("handler " + thrown.getMessage()), false);
        System.out.println("tasks " + pool.invoke(new Task(4)));
        pool.submit(() -> {
            ForkJoinPool.managedBlock(new Blocker());
            return null;
        }).get();
        System.out.println("blocked and released");
        var all = new ArrayList<Task>();
        for (int i = 0; i < 4; i++) {
            all.add(new Task(1));
        }
        pool.submit(() -> {
            ForkJoinTask.invokeAll(all);
        }).get();
        ended("overrides", pool);

        // A thread the factory started itself cannot be started again, and leaves the pool.
        var started = new ForkJoinPool(1, p -> {
            var worker = new Worker(p);
            worker.start();
            return worker;
        }, null, false);
        try {
            started.execute(new Task(0));
        } catch (IllegalThreadStateException e) {
            System.out.println("started by the factory: " + e.getClass().getSimpleName());
        }
        System.out.println("size " + started.getPoolSize());

        // shutdownNow cancels every queued task and interrupts every worker, whatever they throw.
        var stopped = new ForkJoinPool(2, p -> new ForkJoinWorkerThread(p) {
            @Override
            public void interrupt() {
                super.interrupt();
                throw new IllegalStateException("interrupt");
            }
        }, null, false);
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        for (int i = 0; i < 2; i++) {
            stopped.execute(() -> {
                entered.countDown();
                hold(release);
            });
        }
        entered.await();
        var queued = new ArrayList<ForkJoinTask<?>>();
        for (int i = 0; i < 3; i++) {
            ForkJoinTask<?> task = new RecursiveTask<Integer>() {
                @Override
                protected Integer compute() {
                    return 1;
                }
                @Override
                public boolean cancel(boolean interrupt) {
                    super.cancel(interrupt);
                    throw new IllegalStateException("cancel");
                }
            };
            queued.add(task);
            stopped.execute(task);
        }
        System.out.println("shutdownNow " + stopped.shutdownNow());
        for (var task : queued) {
            System.out.println("cancelled " + task.isCancelled());
        }
        release.countDown();
        ended("stopped", stopped);
    }
}

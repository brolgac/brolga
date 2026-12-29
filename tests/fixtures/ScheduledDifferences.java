import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Delayed;
import java.util.concurrent.RunnableScheduledFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Where scheduled tasks do something else than on OpenJDK 25. */
public class ScheduledDifferences {
    static final class Wrapped<V> extends FutureTask<V> implements RunnableScheduledFuture<V> {
        private final RunnableScheduledFuture<V> task;

        Wrapped(RunnableScheduledFuture<V> task) {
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
            return Long.compare(getDelay(TimeUnit.NANOSECONDS), other.getDelay(TimeUnit.NANOSECONDS));
        }

        @Override
        public boolean cancel(boolean interrupt) {
            return task.cancel(interrupt);
        }
    }

    static void decorated() {
        ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(1) {
            @Override
            protected <V> RunnableScheduledFuture<V> decorateTask(Runnable command, RunnableScheduledFuture<V> task) {
                return new Wrapped<>(task);
            }

            @Override
            public boolean remove(Runnable task) {
                System.out.println("remove gets the wrapped task: " + (task instanceof Wrapped<?>));
                return super.remove(task);
            }
        };
        pool.setRemoveOnCancelPolicy(true);
        ScheduledFuture<?> task = pool.schedule(() -> {}, 1, TimeUnit.HOURS);
        task.cancel(false);
        System.out.println("left in the queue: " + pool.getQueue().size());
        pool.shutdownNow();
    }

    static void noThread() throws Exception {
        ForkJoinPool pool = new ForkJoinPool(1, made -> null, null, false);
        ScheduledFuture<?> task = pool.schedule(() -> {}, 1, TimeUnit.MILLISECONDS);
        for (int i = 0; i < 300 && !task.isDone(); i++) {
            Thread.sleep(1);
        }
        System.out.println("no thread for a delayed task: " + task.state());
        pool.shutdownNow();
    }

    static void completedEarly() throws Exception {
        ForkJoinPool pool = new ForkJoinPool(1);
        ScheduledFuture<?> task = pool.schedule(() -> {}, 1, TimeUnit.HOURS);
        Thread.sleep(20);
        ((ForkJoinTask<?>) task).complete(null);
        Thread.sleep(20);
        System.out.println("counted after it was completed: " + pool.getDelayedTaskCount());
        pool.shutdownNow();
    }

    /** The task then has two waits, and each run begins another when it ends. */
    static void forked() throws Exception {
        ForkJoinPool pool = new ForkJoinPool(1);
        CountDownLatch ten = new CountDownLatch(10);
        ScheduledFuture<?> task = pool.scheduleWithFixedDelay(ten::countDown, 40, 1, TimeUnit.MILLISECONDS);
        pool.submit(() -> {
            ((ForkJoinTask<?>) task).fork();
        }).get();
        System.out.println("a forked periodic task goes on: " + ten.await(2, TimeUnit.SECONDS));
        pool.shutdown();
        System.out.println("it ends with the pool: " + pool.awaitTermination(2, TimeUnit.SECONDS) + " " + task.state());
        pool.shutdownNow();
    }

    static void forkedOften() throws Exception {
        ForkJoinPool pool = new ForkJoinPool(1);
        ScheduledFuture<?> task = pool.scheduleAtFixedRate(() -> {}, 1, 1, TimeUnit.HOURS);
        for (int i = 0; i < 3; i++) {
            pool.submit(() -> {
                ((ForkJoinTask<?>) task).fork();
            }).get();
            pool.submit(() -> {}).get();
        }
        long waits = pool.getDelayedTaskCount();
        task.cancel(false);
        pool.shutdown();
        System.out.println("waits after three forks: " + waits + ", then " + pool.getDelayedTaskCount() + ", ends "
                + pool.awaitTermination(2, TimeUnit.SECONDS));
        pool.shutdownNow();
    }

    public static void main(String[] args) throws Exception {
        decorated();
        noThread();
        completedEarly();
        forked();
        forkedOften();
    }
}

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A {@code ThreadPoolExecutor} in a program that never gives it a task or asks it for a thread:
 * its settings, counts, queue, a timed wait for termination and its shutdown stay in their
 * one-thread form, so the program links none of the scheduler.
 */
public class PoolWithoutTasks {
    public static void main(String[] args) throws Exception {
        ArrayBlockingQueue<Runnable> queue = new ArrayBlockingQueue<>(2);
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 2, 5, TimeUnit.SECONDS, queue,
                new ThreadPoolExecutor.DiscardPolicy());
        pool.setMaximumPoolSize(3);
        pool.setKeepAliveTime(1, TimeUnit.MINUTES);
        pool.allowCoreThreadTimeOut(true);
        System.out.println(pool.getCorePoolSize() + " " + pool.getMaximumPoolSize() + " "
                + pool.getKeepAliveTime(TimeUnit.SECONDS) + " " + pool.allowsCoreThreadTimeOut());
        Runnable task = () -> System.out.println("never run");
        queue.add(task);
        System.out.println("queued: " + pool.getPoolSize() + " " + pool.getActiveCount() + " " + pool.getTaskCount()
                + " " + pool.getCompletedTaskCount() + " " + pool.getLargestPoolSize());
        System.out.println("timed: " + pool.awaitTermination(2, TimeUnit.MILLISECONDS));
        pool.shutdown();
        System.out.println("shut down: " + pool.isShutdown() + " " + pool.isTerminating() + " " + pool.isTerminated());
        pool.purge();
        System.out.println("removed: " + pool.remove(task) + " " + pool.isTerminating() + " " + pool.isTerminated()
                + " " + pool.awaitTermination(1, TimeUnit.DAYS));
        pool.close();
        System.out.println("left: " + pool.shutdownNow());
    }
}

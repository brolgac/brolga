import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** When a cancelled task goes through the pool's remove: for each state of the task and each policy. */
public class ScheduledRemovals {
    static final class Pool extends ScheduledThreadPoolExecutor {
        int removes;
        Pool() { super(1); }
        @Override public boolean remove(Runnable task) { removes++; return super.remove(task); }
    }

    public static void main(String[] args) throws Exception {
        for (boolean policy : new boolean[] {false, true}) {
            for (String state : new String[] {"waiting", "running once", "running again and again", "between two runs", "ended"}) {
                Pool pool = new Pool();
                pool.setRemoveOnCancelPolicy(policy);
                CountDownLatch in = new CountDownLatch(1);
                CountDownLatch go = new CountDownLatch(1);
                Runnable body = () -> {
                    in.countDown();
                    try {
                        go.await();
                    } catch (InterruptedException e) {
                        // The test ends the task.
                    }
                };
                ScheduledFuture<?> task;
                switch (state) {
                    case "waiting" -> task = pool.schedule(body, 1, TimeUnit.HOURS);
                    case "running once" -> { task = pool.schedule(body, 0, TimeUnit.HOURS); in.await(); }
                    case "running again and again" -> { task = pool.scheduleAtFixedRate(body, 0, 1, TimeUnit.HOURS); in.await(); }
                    case "between two runs" -> {
                        task = pool.scheduleAtFixedRate(() -> in.countDown(), 0, 1, TimeUnit.HOURS);
                        in.await();
                        while (pool.getActiveCount() > 0) {
                            Thread.sleep(1);
                        }
                    }
                    default -> { task = pool.schedule(() -> { }, 0, TimeUnit.HOURS); task.get(); }
                }
                boolean cancelled = task.cancel(false);
                int calls = pool.removes;
                go.countDown();
                System.out.println("policy " + policy + ", " + state + ": cancelled " + cancelled + ", remove called " + calls
                        + ", queue " + pool.getQueue().size());
                pool.shutdownNow();
            }
        }
    }
}

import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** A scheduled pool that runs its one task and is never shut down. */
public class ScheduledPoolForgotten {
    public static void main(String[] args) throws Exception {
        ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(1);
        System.out.println(pool.schedule(() -> "ran", 2, TimeUnit.MILLISECONDS).get());
    }
}

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A cached pool that {@code main} never shuts down: its idle thread ends when the keep-alive
 * time is over, and the program ends with it. The time is set short through the cast to
 * {@code ThreadPoolExecutor}.
 */
public class ThreadPoolForgotten {
    public static void main(String[] args) throws Exception {
        ExecutorService cached = Executors.newCachedThreadPool();
        ((ThreadPoolExecutor) cached).setKeepAliveTime(50, TimeUnit.MILLISECONDS);
        System.out.println(cached.submit(() -> "ran").get(1, TimeUnit.MINUTES));
    }
}

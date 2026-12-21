import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class ThreadGroupPool {
    public static void main(String[] args) {
        CompletableFuture.runAsync(() -> {}).join();
        new CompletableFuture<String>().completeOnTimeout("later", 100, TimeUnit.SECONDS);
        boolean worker = false;
        boolean delayer = false;
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            String name = thread.getName();
            worker |= name.startsWith("ForkJoinPool.commonPool-worker-");
            delayer |= name.equals("ForkJoinPool.commonPool-delayScheduler");
        }
        System.out.println(worker);
        System.out.println(delayer);
    }
}

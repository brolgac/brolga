import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** The common pool in a program that names no fork/join class. */
public class AsyncPoolAlone {
    static String name() {
        return Thread.currentThread().getName().replaceAll("\\d+$", "N") + " " + Thread.currentThread().isDaemon();
    }

    public static void main(String[] args) throws Exception {
        System.out.println(CompletableFuture.supplyAsync(AsyncPoolAlone::name).get());
        var inner = CompletableFuture.supplyAsync(() -> CompletableFuture.supplyAsync(() -> 1).join() + 1);
        System.out.println("nested " + inner.get());
        var queue = new LinkedBlockingQueue<String>();
        var taker = CompletableFuture.supplyAsync(() -> {
            CompletableFuture.runAsync(() -> queue.add("given"));
            try {
                return queue.take();
            } catch (InterruptedException e) {
                return "interrupted";
            }
        });
        System.out.println(taker.get());
        var service = (ExecutorService) new CompletableFuture<>().defaultExecutor();
        var failed = new CountDownLatch(1);
        Thread.setDefaultUncaughtExceptionHandler((thread, thrown) -> {
            System.out.println("handler " + thrown.getMessage());
            failed.countDown();
        });
        service.execute(() -> {
            throw new IllegalStateException("boom");
        });
        failed.await();
        service.shutdown();
        System.out.println("shutdown " + service.isShutdown() + " " + service.shutdownNow() + " "
                + service.isTerminated());
        System.out.println("submit " + service.submit(() -> "still runs").get());
        System.out.println("awaitTermination " + service.awaitTermination(10, TimeUnit.MILLISECONDS));
        service.close();
        System.out.println("closed " + CompletableFuture.supplyAsync(() -> 2).get());
    }
}

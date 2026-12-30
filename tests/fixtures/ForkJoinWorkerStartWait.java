import java.util.ArrayList;
import java.util.concurrent.*;

/** A worker that waits in {@code onStart} for a task, which needs another worker to run it. */
public class ForkJoinWorkerStartWait {
    public static void main(String[] args) throws Exception {
        var needed = new CompletableFuture<String>();
        var got = new CompletableFuture<String>();
        var made = new ArrayList<ForkJoinWorkerThread>();
        var pool = new ForkJoinPool(1, p -> {
            boolean first = made.isEmpty();
            var worker = new ForkJoinWorkerThread(p) {
                @Override
                protected void onStart() {
                    if (first) {
                        got.complete(needed.join());
                    }
                }
            };
            made.add(worker);
            return worker;
        }, null, false);
        pool.execute(() -> needed.complete("it"));
        System.out.println("onStart got " + got.get(5, TimeUnit.SECONDS));
        pool.shutdown();
        System.out.println("ended " + pool.awaitTermination(5, TimeUnit.SECONDS));
        System.out.println("workers made " + made.size());
    }
}

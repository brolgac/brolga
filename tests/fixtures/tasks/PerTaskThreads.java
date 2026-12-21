import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** A thread-per-task executor keeps count of its tasks, whatever its factory's threads are. */
public class PerTaskThreads {
    public static void main(String[] args) throws Exception {
        ExecutorService unhashable = Executors.newThreadPerTaskExecutor(task -> new Thread(task) {
            @Override
            public int hashCode() {
                throw new Error("hashCode");
            }

            @Override
            public boolean equals(Object other) {
                throw new Error("equals");
            }
        });
        for (int i = 0; i < 2; i++) {
            try {
                unhashable.execute(() -> System.out.println("ran"));
            } catch (Error e) {
                System.out.println("execute threw " + e.getMessage());
            }
        }
        unhashable.shutdown();
        System.out.println("terminated " + unhashable.awaitTermination(1, TimeUnit.MINUTES));

        Thread[] one = new Thread[1];
        CompletableFuture<Void> release = new CompletableFuture<>();
        ExecutorService reusing = Executors.newThreadPerTaskExecutor(task -> {
            if (one[0] == null) {
                one[0] = new Thread(task);
            }
            return one[0];
        });
        reusing.execute(release::join);
        try {
            reusing.execute(() -> {});
        } catch (IllegalThreadStateException e) {
            System.out.println("second task refused");
        }
        reusing.shutdown();
        System.out.println("terminated " + reusing.awaitTermination(50, TimeUnit.MILLISECONDS));
        release.complete(null);
        System.out.println("terminated " + reusing.awaitTermination(1, TimeUnit.MINUTES));
    }
}

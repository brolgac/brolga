import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class DelayedExecutor {
    public static void main(String[] args) {
        CompletableFuture.delayedExecutor(1, TimeUnit.MILLISECONDS);
    }
}

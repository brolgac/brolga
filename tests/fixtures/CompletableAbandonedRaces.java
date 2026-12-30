import java.util.concurrent.CompletableFuture;

/**
 * An {@code anyOf} result that the program settles itself, against a future that never completes,
 * keeps no other source and nothing of it. The JVM runs out of memory here, so this runs only as
 * a built program.
 */
public class CompletableAbandonedRaces {
    public static void main(String[] args) {
        var stop = new CompletableFuture<byte[]>();
        for (int i = 0; i < 256; i++) {
            var page = new CompletableFuture<byte[]>();
            byte[] kept = new byte[256 * 1024];
            page.thenRun(() -> kept[0]++);
            var result = CompletableFuture.anyOf(stop, page);
            switch (i % 3) {
                case 0 -> result.cancel(false);
                case 1 -> result.completeExceptionally(new Error());
                default -> result.obtrudeValue(null);
            }
            if (i % 2 == 0) {
                page.complete(new byte[256 * 1024]);
            }
        }
        System.out.println(stop.getNumberOfDependents());
    }
}

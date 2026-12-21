import java.util.concurrent.CompletableFuture;
public class AsyncFuture {
    public static void main(String[] args) { System.out.println(CompletableFuture.supplyAsync(() -> 1).join()); }
}

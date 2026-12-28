import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

/** Missing: the scheduled methods of a fork/join pool. */
public class ForkJoinSchedule {
    public static void main(String[] args) {
        ForkJoinPool.commonPool().schedule(() -> {}, 1, TimeUnit.MILLISECONDS);
    }
}

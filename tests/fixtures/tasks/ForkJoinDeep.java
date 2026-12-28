import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RecursiveTask;

/** A chain of a million forks and joins ends in StackOverflowError, and the pool stays usable. */
public class ForkJoinDeep {
    static final class Chain extends RecursiveTask<Integer> {
        final int left;

        Chain(int left) {
            this.left = left;
        }

        @Override
        protected Integer compute() {
            if (left == 0) {
                return 0;
            }
            return new Chain(left - 1).fork().join() + 1;
        }
    }

    public static void main(String[] args) throws Exception {
        for (int parallelism : new int[] {1, 4}) {
            var pool = new ForkJoinPool(parallelism);
            try {
                System.out.println("depth " + pool.invoke(new Chain(1_000_000)));
            } catch (StackOverflowError e) {
                System.out.println("StackOverflowError");
            }
            // A thousand levels fit on any worker.
            System.out.println("then " + pool.invoke(new Chain(1000)));
            pool.close();
        }
    }
}

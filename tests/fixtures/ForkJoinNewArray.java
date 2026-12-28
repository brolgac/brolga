import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinWorkerThread;

/** A program that names a fork/join class only by making arrays of it, of several depths. */
public class ForkJoinNewArray {
    static boolean runs(Class<?> type) throws Exception {
        return CompletableFuture.supplyAsync(() -> type.isInstance(Thread.currentThread())).get();
    }

    public static void main(String[] args) throws Exception {
        Object one = new ForkJoinWorkerThread[args.length];
        Object two = new ForkJoinWorkerThread[args.length][];
        Object three = new ForkJoinWorkerThread[args.length][args.length][];
        System.out.println(runs(one.getClass().getComponentType()));
        System.out.println(runs(two.getClass().getComponentType().getComponentType()));
        System.out.println(runs(three.getClass().getComponentType().getComponentType()
                .getComponentType()));
    }
}

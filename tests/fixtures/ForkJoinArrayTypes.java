import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinWorkerThread;

/**
 * A program that names only arrays of a fork/join class, in class constants, casts and type
 * tests of any depth, can tell what the async stages run on. (ForkJoinNewArray makes one.)
 */
public class ForkJoinArrayTypes {
    static boolean runs(Class<?> type) throws Exception {
        return CompletableFuture.supplyAsync(() -> type.isInstance(Thread.currentThread())).get();
    }

    public static void main(String[] args) throws Exception {
        Class<?> one = ForkJoinWorkerThread[].class;
        Class<?> three = ForkJoinWorkerThread[][][].class;
        System.out.println(runs(one.getComponentType()));
        System.out.println(runs(three.getComponentType().getComponentType().getComponentType()));
        Object none = args.length == 0 ? "not an array" : null;
        System.out.println(none instanceof ForkJoinWorkerThread[]);
        System.out.println(none instanceof ForkJoinWorkerThread[][]);
        try {
            System.out.println((ForkJoinWorkerThread[]) none);
        } catch (ClassCastException e) {
            System.out.println("not cast");
        }
    }
}

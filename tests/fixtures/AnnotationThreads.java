import java.lang.annotation.*;
import java.util.concurrent.CountDownLatch;

public class AnnotationThreads {
    @Retention(RetentionPolicy.RUNTIME) @interface Data { int[] value(); }
    @Data({42}) static class Target {}

    public static void main(String[] args) throws InterruptedException {
        CountDownLatch gate = new CountDownLatch(1);
        Thread[] threads = new Thread[8];
        Data[] result = new Data[threads.length];
        for (int i = 0; i < threads.length; i++) {
            int slot = i;
            threads[i] = new Thread(() -> {
                try { gate.await(); }
                catch (InterruptedException ex) { throw new AssertionError(ex); }
                result[slot] = Target.class.getAnnotation(Data.class);
            });
            threads[i].start();
        }
        gate.countDown();
        for (Thread thread : threads) thread.join();
        for (Data data : result) {
            System.out.println((data == result[0]) + " " + data.value()[0]);
        }
    }
}

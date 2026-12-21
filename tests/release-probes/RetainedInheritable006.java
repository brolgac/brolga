/** Exercises dropped inheritable thread-local keys while the holding thread is alive. */
public class RetainedInheritable006 {
    static void run() {
        for (int i = 0; i < 5000; i++) {
            InheritableThreadLocal<byte[]> local = new InheritableThreadLocal<>();
            local.set(new byte[8192]);
            if (i % 100 == 0) {
                System.gc();
            }
        }
        System.out.println("finished");
    }

    public static void main(String[] args) throws Exception {
        Thread worker = new Thread(RetainedInheritable006::run);
        worker.start();
        worker.join();
    }
}

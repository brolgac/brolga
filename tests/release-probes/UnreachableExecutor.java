import java.util.concurrent.Executors;

// Whether a single-thread executor nobody holds ends its thread.
public class UnreachableExecutor {
    static Thread worker;

    static void use() throws Exception {
        Executors.newSingleThreadExecutor().submit(() -> worker = Thread.currentThread()).get();
    }

    public static void main(String[] args) throws Exception {
        use();
        for (int i = 0; i < 200 && worker.isAlive(); i++) {
            System.gc();
            Thread.sleep(10);
        }
        System.out.println("worker ended: " + !worker.isAlive());
    }
}

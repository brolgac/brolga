// A hook sets a flag and waits for main to finish its last work.
public class HookWaitsForMain {
    static volatile boolean stop;
    static volatile boolean done;

    public static void main(String[] args) throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            stop = true;
            long end = System.nanoTime() + 10_000_000_000L;
            while (!done) {
                if (System.nanoTime() > end) {
                    System.out.println("main did not finish");
                    return;
                }
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }
            System.out.println("hook done");
        }));
        System.out.println("ready");
        while (!stop) {
            Thread.sleep(10);
        }
        System.out.println("main's last work");
        done = true;
    }
}

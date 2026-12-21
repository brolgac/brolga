// A signal comes while main is inside a synchronized block, and a hook reads under the same lock.
public class HookReadsLocked {
    static final Object LOCK = new Object();
    static int first;
    static int second;

    public static void main(String[] args) throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            synchronized (LOCK) {
                System.out.println("hook read " + first + " " + second);
            }
        }));
        synchronized (LOCK) {
            first = 1;
            System.out.println("ready");
            Thread.sleep(1000);
            second = 1;
        }
    }
}

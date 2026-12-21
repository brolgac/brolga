// A signal comes inside a static initializer, and a hook reads the class.
public class HookReadsHalfInit {
    static volatile boolean hookReading;

    static class Holder {
        static int first;
        static int second;

        static {
            first = 1;
            System.out.println("ready");
            long end = System.nanoTime() + 10_000_000_000L;
            try {
                while (!hookReading) {
                    if (System.nanoTime() > end) {
                        throw new AssertionError("the hook never came");
                    }
                    Thread.sleep(10);
                }
                Thread.sleep(200);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            second = 1;
        }

        static void touch() {}
    }

    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            hookReading = true;
            System.out.println("hook read " + Holder.first + " " + Holder.second);
        }));
        Holder.touch();
    }
}

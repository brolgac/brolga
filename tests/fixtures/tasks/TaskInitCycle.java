/**
 * Two tasks initialize classes that need each other, and main then needs one of them. Every
 * task waits for another to finish an initialization, so the runtime reports a deadlock. The
 * JVM waits for good here (JLS 12.4.2), so only the native side runs.
 */
public class TaskInitCycle {
    static class P {
        static int p;

        static {
            Tasks.yieldNow();
            p = Q.q + 1;
        }
    }

    static class Q {
        static int q;

        static {
            Tasks.yieldNow();
            q = P.p + 1;
        }
    }

    public static void main(String[] args) {
        Tasks.start(() -> System.out.println(P.p));
        Tasks.start(() -> System.out.println(Q.q));
        Tasks.yieldNow();
        System.out.println("main needs P");
        System.out.println(P.p);
    }
}

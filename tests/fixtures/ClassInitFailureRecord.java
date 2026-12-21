// The error a later use of a failed class throws carries a cause that records the first failure.
// Its message names the thread that retried, and ends where the JVM's text buffer ends.
public class ClassInitFailureRecord {
    static class LongText {
        static int n = fail();
        static int fail() { throw new RuntimeException("x".repeat(5000)); }
    }

    static class Wide {
        static int n = fail();
        static int fail() { throw new RuntimeException("x" + "é".repeat(1500)); }
    }

    static class Hooked {
        static int x = fail();
        static int fail() { throw new IllegalStateException("bad"); }
    }

    static void retry(Runnable use, Runnable seen) {
        for (int i = 0; i < 2; i++) {
            try {
                use.run();
            } catch (ExceptionInInitializerError e) {
                System.out.println("  first: " + e.getCause().getClass().getSimpleName());
            } catch (NoClassDefFoundError e) {
                seen.run();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("long message");
        retry(() -> System.out.println(LongText.n), () -> {
        });
        try {
            System.out.println(LongText.n);
        } catch (NoClassDefFoundError e) {
            String m = e.getCause().getMessage();
            System.out.println("  length=" + m.length() + " ends=" + m.substring(m.length() - 12));
        }
        try {
            System.out.println(Wide.n);
        } catch (ExceptionInInitializerError e) {
        }
        try {
            System.out.println(Wide.n);
        } catch (NoClassDefFoundError e) {
            String m = e.getCause().getMessage();
            System.out.println("  wide length=" + m.length());
        }

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("hook " + Thread.currentThread().getName());
            for (int i = 0; i < 2; i++) {
                try {
                    System.out.println(Hooked.x);
                } catch (Throwable e) {
                    System.out.println("  " + e.getCause().getMessage());
                }
            }
        }, "cleanup"));
    }
}

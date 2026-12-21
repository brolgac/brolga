// One lambda instruction whose functional interface fails to initialize, run three times. The
// JVM's linkage throws `InternalError` each time. Compiled code initializes the lambda's class,
// so it throws `ExceptionInInitializerError`, then `NoClassDefFoundError`.

public class LambdaLinkFailure {
    static int fail() {
        System.out.println("init");
        throw new IllegalStateException();
    }

    interface F {
        int v = fail();

        default void d() {}

        void run();
    }

    static F make() {
        return () -> {};
    }

    public static void main(String[] args) {
        for (int i = 0; i < 3; i++) {
            try {
                make();
            } catch (Throwable e) {
                System.out.println(e.getClass().getSimpleName());
            }
        }
    }
}

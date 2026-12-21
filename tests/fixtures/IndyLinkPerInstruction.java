// Two method-reference instructions that share one constant-pool entry. The first links while
// `F` initializes; `F` then fails. The JVM links each instruction on its own, so the first keeps
// working and the second, first run after the failure, fails. Which error the second throws is
// a recorded difference (`InternalError` on the JVM), so only the failure is printed.

public class IndyLinkPerInstruction {
    static void body() {}

    interface F {
        int v = start();

        default void d() {}

        void run();
    }

    static int start() {
        System.out.println("init");
        first().run();
        throw new IllegalStateException();
    }

    static F first() {
        return IndyLinkPerInstruction::body;
    }

    static F second() {
        return IndyLinkPerInstruction::body;
    }

    public static void main(String[] args) {
        try {
            System.out.println(F.v);
        } catch (Error e) {
            System.out.println("failed " + e.getClass().getName());
        }
        try {
            first().run();
            System.out.println("first ok");
        } catch (Error e) {
            System.out.println("first failed");
        }
        try {
            second().run();
            System.out.println("second ok");
        } catch (Error e) {
            System.out.println("second failed");
        }
    }
}

/**
 * {@code assert} and {@code Class.desiredAssertionStatus}. The fixture runs with assertions
 * disabled, the JVM's default, and with {@code java -ea} against a program compiled with them.
 */
public class AssertStatements {
    private static int evaluations;

    private static boolean count(boolean result) {
        evaluations++;
        return result;
    }

    private static String describe(Object detail) {
        evaluations++;
        return "detail " + detail;
    }

    interface Marker {
    }

    static final class Nested {
        static boolean assertionsRun() {
            boolean ran = false;
            assert ran = true;
            return ran;
        }
    }

    enum Kind {
        ONE;

        boolean checked() {
            assert this != ONE : "constant " + name();
            return true;
        }
    }

    public static void main(String[] args) {
        System.out.println("status: " + AssertStatements.class.desiredAssertionStatus()
                + " nested " + Nested.class.desiredAssertionStatus()
                + " interface " + Marker.class.desiredAssertionStatus()
                + " library " + String.class.desiredAssertionStatus()
                + " primitive " + int.class.desiredAssertionStatus()
                + " array " + AssertStatements[].class.desiredAssertionStatus());
        System.out.println("nested assertions run: " + Nested.assertionsRun());

        try {
            assert count(true) : describe("unused");
            System.out.println("passing assert: evaluations " + evaluations);
        } catch (AssertionError e) {
            System.out.println("unexpected " + e);
        }

        try {
            assert count(false) : describe(42);
            System.out.println("failing assert skipped: evaluations " + evaluations);
        } catch (AssertionError e) {
            System.out.println("failing assert: " + e.getMessage() + ", evaluations " + evaluations);
        }

        IllegalStateException cause = new IllegalStateException("why");
        try {
            assert false : cause;
            System.out.println("throwable detail skipped");
        } catch (AssertionError e) {
            System.out.println("throwable detail: " + e.getMessage() + ", cause kept "
                    + (e.getCause() == cause));
        }

        try {
            assert false;
            System.out.println("bare assert skipped");
        } catch (AssertionError e) {
            System.out.println("bare assert: " + e.getMessage() + " " + e.getCause());
        }

        Object[] details = {7, 'c', 2.5, true, 9L, 1.5f, null};
        for (Object detail : details) {
            try {
                assert false : detail;
            } catch (AssertionError e) {
                System.out.println("detail " + e.getMessage());
            }
        }

        try {
            System.out.println("enum checked: " + Kind.ONE.checked());
        } catch (AssertionError e) {
            System.out.println("enum assert: " + e.getMessage());
        }
    }
}

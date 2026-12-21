/** A trace through a class compiled without some debug attributes. */
public class StackTraceDebugInfo {
    static void fail() {
        throw new IllegalStateException("no debug info");
    }

    public static void main(String[] args) {
        try {
            fail();
        } catch (IllegalStateException e) {
            e.printStackTrace(System.out);
            StackTraceElement top = e.getStackTrace()[0];
            System.out.println(top.getFileName() + " " + top.getLineNumber());
        }
    }
}

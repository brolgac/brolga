/** An uncaught exception prints through the current System.err, here System.out. */
public class IoUncaughtRedirected {
    public static void main(String[] args) {
        System.setErr(System.out);
        System.out.println("before");
        throw new IndexOutOfBoundsException("redirected");
    }
}

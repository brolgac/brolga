import java.util.concurrent.locks.LockSupport;

/** {@code setCurrentBlocker} as the program's first use of {@code Thread}. */
public class ThreadBlockerFirst {
    public static void main(String[] args) {
        LockSupport.setCurrentBlocker("first");
        System.out.println(LockSupport.getBlocker(Thread.currentThread()));
    }
}

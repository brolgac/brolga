/**
 * Synchronized methods whose bodies cannot throw: constant returns, instance and static, an
 * empty method and one that returns its argument. Asking who holds a monitor makes the program
 * cooperative, so each method is wrapped in its monitor, and with nothing to catch the wrapper
 * adds no handler.
 */
public class SyncNoThrow {
    synchronized int value() {
        return 42;
    }

    static synchronized int answer() {
        return 7;
    }

    synchronized void nothing() {
    }

    static synchronized long same(long x) {
        return x;
    }

    public static void main(String[] args) {
        SyncNoThrow s = new SyncNoThrow();
        System.out.println(s.value());
        System.out.println(answer());
        s.nothing();
        System.out.println(same(args.length + 5L));
        System.out.println(Thread.holdsLock(s) + " " + Thread.holdsLock(SyncNoThrow.class));
    }
}

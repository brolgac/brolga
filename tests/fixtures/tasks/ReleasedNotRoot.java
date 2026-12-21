/**
 * A lock that is released is no longer a root. Each of 2,000 arrays of 100 KB is hashed and
 * then locked, so its lock is inflated and has a monitor record, and is dropped after its
 * block. The test runs it under an 8 MiB heap, where keeping the arrays would run out.
 */
public class ReleasedNotRoot {
    public static void main(String[] args) {
        for (int i = 0; i < 2000; i++) {
            byte[] lock = new byte[100_000];
            System.identityHashCode(lock);
            synchronized (lock) {
                if (!Thread.holdsLock(lock)) {
                    throw new AssertionError();
                }
            }
            if ((i & 15) == 0) {
                System.gc();
            }
        }
        System.out.println("released");
    }
}

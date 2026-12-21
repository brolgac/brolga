/**
 * A lock held in a loop that never leaves its block: the inner {@code finally} continues the
 * loop, so no exit of the lock is reachable and its code has no further use of the lock. The
 * lock stays live while it is held, with what it references. {@code thin} locks the head of a
 * list; {@code inflated} locks a large array whose hash inflates the lock.
 */
public class HeldWithoutUse {
    static final class Node {
        Node next;
        int value;
    }

    public static void main(String[] args) {
        boolean thin = args[0].equals("thin");
        Object lock = thin ? list(1000) : new byte[100000];
        synchronized (lock) {
            if (!thin) {
                System.identityHashCode(lock);
            }
            System.out.println(Thread.holdsLock(lock));
            for (;;) {
                try {
                    for (int i = 0; i < 3; i++) {
                        System.gc();
                        list(2000);
                    }
                    System.out.println("collected");
                    System.exit(0);
                } finally {
                    continue;
                }
            }
        }
    }

    static Node list(int length) {
        Node head = null;
        for (int i = 0; i < length; i++) {
            Node n = new Node();
            n.next = head;
            n.value = i;
            head = n;
        }
        return head;
    }
}

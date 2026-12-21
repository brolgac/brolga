/**
 * A lock held in an endless loop when SIGTERM arrives. The loop's poll runs the shutdown hook,
 * whose collections find no further use of the lock in {@code main}'s code. The lock stays live
 * while it is held, with the list it heads.
 */
public class HeldAtSignal {
    static final class Node {
        Node next;
    }

    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            for (int i = 0; i < 3; i++) {
                System.gc();
                list(2000);
            }
            System.out.println("hook");
        }));
        Object lock = list(1000);
        synchronized (lock) {
            System.out.println(Thread.holdsLock(lock));
            for (;;) {
            }
        }
    }

    static Node list(int length) {
        Node head = null;
        for (int i = 0; i < length; i++) {
            Node n = new Node();
            n.next = head;
            head = n;
        }
        return head;
    }
}

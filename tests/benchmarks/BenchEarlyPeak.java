/**
 * A live set that peaks early and then stays small. It builds about 7 MB of linked nodes, drops
 * them, then allocates short-lived objects of other sizes for the rest of the run. A collector
 * that sizes its heap from the largest live set keeps a large threshold after the drop, and the
 * second phase's objects need slabs of their own, so this is the worst case for peak RSS.
 */
public class BenchEarlyPeak {
    static final class Node {
        final Node next;
        final int[] data;

        Node(Node next, int seed) {
            this.next = next;
            this.data = new int[8];
            for (int i = 0; i < data.length; i++) {
                data[i] = seed * 31 + i;
            }
        }
    }

    static final class Pair {
        final long a;
        final long b;

        Pair(long a, long b) {
            this.a = a;
            this.b = b;
        }
    }

    static long buildAndDrop(int count) {
        Node head = null;
        for (int i = 0; i < count; i++) {
            head = new Node(head, i);
        }
        long sum = 0;
        for (Node n = head; n != null; n = n.next) {
            sum += n.data[n.data.length - 1];
        }
        return sum;
    }

    static long churn(int count) {
        long sum = 0;
        for (int i = 0; i < count; i++) {
            long[] cell = new long[3];
            cell[i % 3] = i;
            Pair p = new Pair(cell[0] + cell[1] + cell[2], i & 7);
            sum += p.a ^ p.b;
        }
        return sum;
    }

    public static void main(String[] args) {
        System.out.println(buildAndDrop(50_000));
        System.out.println(churn(3_000_000));
    }
}

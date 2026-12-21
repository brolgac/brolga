/**
 * Allocations that reach their uses through an inlined callee's return. A callee with one
 * return passes the allocation along a single edge, so it can be scalar-replaced. Callees whose
 * returns meet at a join pass it along two edges, so the allocation stays.
 */
public class EscapeSingleEdge {
    static final class Point {
        final int x;
        final int y;

        Point(int x, int y) {
            this.x = x;
            this.y = y;
        }

        int sum() {
            return x + y;
        }
    }

    static final Point ORIGIN = new Point(0, 0);

    static Point make(int x, int y) {
        return new Point(x, y);
    }

    static Point pick(boolean first, int v) {
        return first ? new Point(v, 1) : new Point(1, v);
    }

    static Point orOrigin(boolean origin, int v) {
        return origin ? ORIGIN : new Point(v, v);
    }

    static Point clamp(int v) {
        if (v > 10) {
            return new Point(10, 0);
        }
        return new Point(v, 0);
    }

    static int singleReturn(int n) {
        int total = 0;
        for (int i = 0; i < n; i++) {
            total += make(i, i + 1).sum();
        }
        return total;
    }

    static int twoFresh(int n) {
        int total = 0;
        for (int i = 0; i < n; i++) {
            total += pick(i % 2 == 0, i).sum();
        }
        return total;
    }

    static int freshOrShared(int n) {
        int total = 0;
        for (int i = 0; i < n; i++) {
            total += orOrigin(i % 3 == 0, i).sum();
        }
        return total;
    }

    static int twoReturns(int n) {
        int total = 0;
        for (int i = 0; i < n; i++) {
            total += clamp(i).x;
        }
        return total;
    }

    public static void main(String[] args) {
        System.out.println(singleReturn(100));
        System.out.println(twoFresh(100));
        System.out.println(freshOrShared(100));
        System.out.println(twoReturns(100));
    }
}

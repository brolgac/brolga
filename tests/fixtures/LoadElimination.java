// Loads that look redundant but are not, and loads that are, for load elimination and hoisting.
public class LoadElimination {
    static final class Cell {
        int v;
        long w;
        byte b;
        Object ref;
        Cell next;

        Cell(int v) {
            this.v = v;
        }
    }

    // `fixed` is written only in constructors on `this`, so it cannot change during a call.
    static class Base {
        final int[] fixed;
        int moving;

        Base(int n) {
            fixed = new int[n];
        }
    }

    static final class Derived extends Base {
        Derived(int n) {
            super(n);
            moving = n;
        }
    }

    // A constructor that writes another object's field makes that field unstable.
    static final class Meddler {
        int tag;

        Meddler(Meddler other, int t) {
            tag = t;
            if (other != null) {
                other.tag = -t;
            }
        }
    }

    static int sink;
    static int counter;
    static final int[] TABLE = new int[4];
    static int clinitOnly;
    static int clinitAndMethod;

    static {
        clinitOnly = 41;
        clinitAndMethod = 7;
        TABLE[2] = 9;
    }

    static void bump(Cell c) {
        c.v += 100;
        c.next = new Cell(c.v);
    }

    static void bumpStatic() {
        counter++;
        clinitAndMethod++;
    }

    static int sameFieldThroughAlias(Cell a, Cell b) {
        int x = a.v;
        b.v = 5;
        int y = a.v;
        return x * 1000 + y;
    }

    static int calleeWritesField(Cell c) {
        int x = c.v;
        bump(c);
        int y = c.v;
        Cell n1 = c.next;
        bump(c);
        Cell n2 = c.next;
        return x + y * 10 + (n1 == n2 ? 1 : 0) + n2.v;
    }

    static int storeThenLoad(Cell c) {
        c.v = 3;
        c.w = 1L << 40;
        c.b = (byte) 300;
        c.ref = "r";
        return c.v + (int) (c.w >> 40) + c.b + c.ref.hashCode();
    }

    static int loopWritesArrayItReads(int[] a) {
        int s = 0;
        for (int i = 0; i + 1 < a.length; i++) {
            a[i + 1] = a[i] + a[0];
            s += a[0];
            if (i == 2) {
                a[0] = 10;
            }
        }
        return s;
    }

    static int aliasedArrays(int[] a, int[] b) {
        int x = a[1];
        b[1] = x + 7;
        return a[1] * 100 + x;
    }

    static String covariantArrays(Object[] objs, String[] strs) {
        Object first = objs[0];
        strs[0] = "changed";
        return first + "/" + objs[0];
    }

    static int lengthAfterReassign(Base b) {
        int n1 = b.fixed.length;
        Base other = new Derived(n1 + 3);
        int n2 = other.fixed.length;
        return n1 * 100 + n2;
    }

    static int stableFieldAcrossCalls(Base b, Cell c) {
        int[] f1 = b.fixed;
        int m1 = b.moving;
        bump(c);
        b.moving = m1 + 1;
        int[] f2 = b.fixed;
        f2[0] += 1;
        return (f1 == f2 ? 1 : 0) * 1000 + b.moving * 10 + b.fixed[0];
    }

    static int meddlerTag(Meddler m) {
        int t1 = m.tag;
        new Meddler(m, 9);
        return t1 * 100 + m.tag;
    }

    static int staticsAcrossCalls() {
        int a = clinitOnly;
        int b = clinitAndMethod;
        int c = TABLE[2];
        bumpStatic();
        return a * 10000 + (clinitOnly - a) * 1000 + (clinitAndMethod - b) * 100 + (TABLE[2] - c) * 10 + counter;
    }

    static int recursion(Cell c, int depth) {
        int before = c.v;
        if (depth > 0) {
            c.v = before + 1;
            recursion(c, depth - 1);
        }
        return c.v * 100 + before;
    }

    // Sums `cells[i].v` and clears each one; a null element throws after earlier cells changed.
    static int sumAndClear(Cell[] cells) {
        int s = 0;
        for (int i = 0; i < cells.length; i++) {
            s += cells[i].v;
            cells[i].v = 0;
            sink = s;
        }
        return s;
    }

    static int hoistFromLoopWithThrow(Cell holder, int n) {
        int s = 0;
        for (int i = 0; i < n; i++) {
            s += holder.next.v;
            if (i == 3) {
                holder.next = null;
            }
        }
        return s;
    }

    static int invariantInLoop(Base b, int n) {
        int s = 0;
        for (int i = 0; i < n; i++) {
            s += b.fixed.length + b.moving;
        }
        return s;
    }

    static int loopCallWritesField(Cell c, int n) {
        int s = 0;
        for (int i = 0; i < n; i++) {
            s += c.v;
            if ((i & 1) == 0) {
                bump(c);
            }
        }
        return s;
    }

    static int tryRegion(Cell c, Cell maybeNull) {
        int x = c.v;
        try {
            c.v = 11;
            x += maybeNull.v;
            c.v = 12;
        } catch (NullPointerException e) {
            x += c.v * 1000;
        }
        return x + c.v;
    }

    static int boundsMidLoop(int[] a, Cell c) {
        int s = 0;
        try {
            for (int i = 0; i <= a.length; i++) {
                c.v = i;
                s += a[i];
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            s += 1000 * c.v;
        }
        return s;
    }

    public static void main(String[] args) {
        Cell a = new Cell(1);
        System.out.println("alias distinct " + sameFieldThroughAlias(a, new Cell(2)));
        System.out.println("alias same " + sameFieldThroughAlias(a, a));
        System.out.println("callee " + calleeWritesField(new Cell(4)));
        System.out.println("store then load " + storeThenLoad(new Cell(0)));
        int[] arr = {1, 2, 3, 4, 5, 6};
        System.out.println("loop array " + loopWritesArrayItReads(arr) + " " + java.util.Arrays.toString(arr));
        int[] shared = {1, 2, 3};
        System.out.println("aliased arrays distinct " + aliasedArrays(shared, new int[3]));
        System.out.println("aliased arrays same " + aliasedArrays(shared, shared));
        String[] strs = {"orig"};
        System.out.println("covariant " + covariantArrays(strs, strs));
        System.out.println("length " + lengthAfterReassign(new Derived(2)));
        System.out.println("stable " + stableFieldAcrossCalls(new Derived(3), new Cell(0)));
        System.out.println("meddler " + meddlerTag(new Meddler(null, 4)));
        System.out.println("statics " + staticsAcrossCalls() + " " + staticsAcrossCalls());
        System.out.println("recursion " + recursion(new Cell(0), 3));

        Cell[] cells = {new Cell(1), new Cell(2), new Cell(3), null, new Cell(5)};
        try {
            System.out.println("sum " + sumAndClear(cells));
        } catch (NullPointerException e) {
            System.out.println("sum threw after " + sink + ": " + cells[0].v + " " + cells[1].v + " " + cells[2].v
                + " " + cells[4].v);
        }

        Cell holder = new Cell(0);
        holder.next = new Cell(6);
        try {
            System.out.println("hoist " + hoistFromLoopWithThrow(holder, 3));
            System.out.println("hoist " + hoistFromLoopWithThrow(holder, 10));
        } catch (NullPointerException e) {
            System.out.println("hoist threw, next " + holder.next);
        }
        System.out.println("hoist zero trips " + hoistFromLoopWithThrow(new Cell(0), 0));

        System.out.println("invariant " + invariantInLoop(new Derived(4), 5));
        System.out.println("loop call " + loopCallWritesField(new Cell(1), 5));
        System.out.println("try " + tryRegion(new Cell(1), null) + " " + tryRegion(new Cell(1), new Cell(2)));
        System.out.println("bounds " + boundsMidLoop(new int[] {1, 2, 3}, new Cell(0)));

        java.io.PrintStream original = System.out;
        java.io.ByteArrayOutputStream captured = new java.io.ByteArrayOutputStream();
        System.setOut(new java.io.PrintStream(captured, true));
        System.out.println("into the capture");
        System.setOut(original);
        System.out.println("captured " + captured.toString().trim());
    }
}

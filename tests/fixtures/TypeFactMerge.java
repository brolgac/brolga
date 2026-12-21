public class TypeFactMerge {
    static class Base {
        final int id;

        Base(int id) {
            this.id = id;
        }
    }

    static final class SubA extends Base {
        final int a;

        SubA(int id, int a) {
            super(id);
            this.a = a;
        }
    }

    static final class SubB extends Base {
        final int b;

        SubB(int id, int b) {
            super(id);
            this.b = b;
        }
    }

    static final class Unrelated {
        final int u;

        Unrelated(int u) {
            this.u = u;
        }
    }

    // Inlining Integer.valueOf produces a cache-hit / allocation join. Merging the type fact
    // across local slots and block arguments recovers Integer so both array stores are store-safe.
    static int boxIntoIntegerArray(int n) {
        Integer[] arr = new Integer[2];
        arr[0] = Integer.valueOf(n);
        arr[1] = Integer.valueOf(n + 200);
        return arr[0].intValue() + arr[1].intValue();
    }

    // Same Integer.valueOf join feeding a redundant cast to Integer.
    static int boxCastToInteger(int n) {
        Object o = Integer.valueOf(n);
        return ((Integer) o).intValue();
    }

    // Both branches allocate the same exact class: exact fact survives the join.
    static int sameExactClass(boolean cond) {
        Object o = cond ? new SubA(1, 10) : new SubA(2, 20);
        int isA = (o instanceof SubA) ? 1 : 0;
        int isB = (o instanceof SubB) ? 1 : 0;
        SubA s = (SubA) o;
        SubA[] arr = new SubA[1];
        arr[0] = s;
        return isA * 1000 + isB * 100 + arr[0].a;
    }

    // Branches allocate sibling subclasses of Base: merged fact is Subtype(Base, nonnull).
    static int commonSuperclass(boolean cond) {
        Object o = cond ? new SubA(3, 30) : new SubB(4, 40);
        int isBase = (o instanceof Base) ? 1 : 0;
        int isUnrelated = (o instanceof Unrelated) ? 1 : 0;
        Base b = (Base) o;
        Base[] arr = new Base[1];
        arr[0] = b;
        return isBase * 1000 + isUnrelated * 100 + arr[0].id;
    }

    // Branches disagree on SubA vs SubB: cast to SubA must stay checked.
    static int disagreeEdgesCast(boolean cond) {
        Object o = cond ? new SubA(1, 10) : new SubB(2, 20);
        return ((SubA) o).a;
    }

    // Branches disagree on SubA vs SubB: store into SubA[] must stay checked.
    static int disagreeEdgesStore(boolean cond) {
        Object[] arr = new SubA[1];
        Base x = cond ? new SubA(1, 10) : new SubB(2, 20);
        arr[0] = x;
        return ((SubA) arr[0]).a;
    }

    // One edge is null: instanceof must not fold to true.
    static int nullEdgeInstanceOf(boolean cond) {
        Object o = cond ? new SubA(5, 50) : null;
        return (o instanceof SubA) ? 1 : 0;
    }

    // One edge is null: cast must stay checked (null gives no fact).
    static int nullEdgeCast(boolean cond) {
        Object o = cond ? new SubA(5, 50) : null;
        SubA s = (SubA) o;
        return s == null ? -1 : s.a;
    }

    // Loop-carried reference starts as SubA and becomes `other` on the back-edge: cast must stay.
    static int loopCarriedCast(int n, Object other) {
        Object x = new SubA(6, 60);
        int acc = 0;
        for (int i = 0; i < n; i++) {
            acc += ((SubA) x).a;
            x = other;
        }
        return acc;
    }

    // Loop-carried reference starts as SubA and becomes `other` on the back-edge: store must stay.
    static int loopCarriedStore(int n, Object other) {
        Object[] arr = new SubA[2];
        Object x = new SubA(7, 70);
        for (int i = 0; i < n; i++) {
            arr[i] = x;
            x = other;
        }
        return ((SubA) arr[0]).a;
    }

    public static void main(String[] args) {
        boolean t = args.length == 0;
        boolean f = args.length != 0;

        System.out.println(boxIntoIntegerArray(5));
        System.out.println(boxIntoIntegerArray(500));
        System.out.println(boxCastToInteger(42));
        System.out.println(boxCastToInteger(1000));
        System.out.println(sameExactClass(t));
        System.out.println(sameExactClass(f));
        System.out.println(commonSuperclass(t));
        System.out.println(commonSuperclass(f));

        System.out.println(disagreeEdgesCast(t));
        try {
            System.out.println(disagreeEdgesCast(f));
        } catch (ClassCastException ex) {
            System.out.println("caught-disagree-cast");
        }

        System.out.println(disagreeEdgesStore(t));
        try {
            System.out.println(disagreeEdgesStore(f));
        } catch (ArrayStoreException ex) {
            System.out.println("caught-disagree-store");
        }

        System.out.println(nullEdgeInstanceOf(t));
        System.out.println(nullEdgeInstanceOf(f));
        System.out.println(nullEdgeCast(t));
        System.out.println(nullEdgeCast(f));

        System.out.println(loopCarriedCast(1, new SubB(9, 90)));
        try {
            System.out.println(loopCarriedCast(2, new SubB(9, 90)));
        } catch (ClassCastException ex) {
            System.out.println("caught-loop-cast");
        }

        System.out.println(loopCarriedStore(1, new SubB(9, 90)));
        try {
            System.out.println(loopCarriedStore(2, new SubB(9, 90)));
        } catch (ArrayStoreException ex) {
            System.out.println("caught-loop-store");
        }
    }
}

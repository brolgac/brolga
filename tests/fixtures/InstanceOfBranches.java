import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Every way a type test decides a branch, over every kind of type and with null. */
public class InstanceOfBranches {
    interface Shape { }
    interface Round extends Shape { }
    static class Base implements Shape { int n = 1; }
    static class Middle extends Base { }
    static final class Leaf extends Middle implements Round { }
    static final class Other implements Comparable<Other> {
        @Override public int compareTo(Other o) { return 0; }
        // The usual beginning of an equals method.
        @Override public boolean equals(Object o) { return o instanceof Other other && other.hashCode() == hashCode(); }
        @Override public int hashCode() { return 7; }
    }

    static final Object[] VALUES = {
        null, new Object(), new Base(), new Middle(), new Leaf(), new Other(), "text", 5, new int[1], new String[1],
        new Object[1], new Base[1], new Leaf[1][1], new ArrayList<String>(), (Supplier<String>) () -> "lambda", Thread.State.NEW,
    };

    static int count;

    static Object next(int i) {
        count++;
        return VALUES[i];
    }

    // Plain and negated.
    static String base(Object o) { if (o instanceof Base) return "yes"; return "no"; }
    static String notBase(Object o) { if (!(o instanceof Base)) return "not"; return "is"; }
    static String leaf(Object o) { if (o instanceof Leaf) return "yes"; return "no"; }
    static String notLeaf(Object o) { if (!(o instanceof Leaf)) return "not"; return "is"; }
    static String shape(Object o) { if (o instanceof Shape) return "yes"; return "no"; }
    static String notRound(Object o) { if (!(o instanceof Round)) return "not"; return "is"; }
    static String object(Object o) { if (o instanceof Object) return "yes"; return "no"; }
    static String notObject(Object o) { if (!(o instanceof Object)) return "not"; return "is"; }
    static String serial(Object o) { if (o instanceof Serializable) return "yes"; return "no"; }
    static String comparable(Object o) { if (o instanceof Comparable) return "yes"; return "no"; }
    static String ints(Object o) { if (o instanceof int[]) return "yes"; return "no"; }
    static String objects(Object o) { if (o instanceof Object[]) return "yes"; return "no"; }
    static String bases(Object o) { if (!(o instanceof Base[])) return "not"; return "is"; }

    // The two sides carry different values into the same place.
    static int carried(Object o, int a, int b) {
        int x = a, y = b;
        if (o instanceof Middle) { x = b; y = a; }
        return x * 10 + y;
    }

    static int carriedInterface(Object o, int a, int b) {
        int x = a, y = b;
        if (!(o instanceof Round)) { x = b; y = a; }
        return x * 10 + y;
    }

    // The answer is used again, so it has to be a number as well.
    static String kept(Object o) {
        boolean is = o instanceof Middle;
        String s = is ? "a" : "b";
        return s + is;
    }

    // Something happens between the test and the branch.
    static String between(Object o, int[] box) {
        boolean is = o instanceof Leaf;
        box[0]++;
        List<Object> made = new ArrayList<>();
        for (int i = 0; i < 3; i++) made.add(new int[10]);
        if (is) return "yes" + made.size() + box[0];
        return "no" + made.size() + box[0];
    }

    static String joined(Object a, Object b) {
        if (a instanceof Base && b instanceof Shape) return "both";
        if (a instanceof Leaf || b instanceof Round) return "one";
        if (!(a instanceof Base) && !(b instanceof Comparable)) return "neither";
        return "else";
    }

    static int loop(Object[] values) {
        int n = 0;
        for (Object o : values) {
            if (!(o instanceof Base b)) continue;
            n += b.n;
            if (o instanceof Round) break;
        }
        return n;
    }

    static int walk(int from) {
        int i = from;
        while (i < VALUES.length && !(next(i) instanceof Comparable)) i++;
        return i;
    }

    public static void main(String[] args) {
        for (Object o : VALUES) {
            System.out.println(base(o) + " " + notBase(o) + " " + leaf(o) + " " + notLeaf(o) + " " + shape(o) + " " + notRound(o)
                    + " " + object(o) + " " + notObject(o) + " " + serial(o) + " " + comparable(o) + " " + ints(o) + " " + objects(o)
                    + " " + bases(o) + " " + carried(o, 1, 2) + " " + carriedInterface(o, 1, 2) + " " + kept(o)
                    + " " + between(o, new int[] {4}) + " " + new Other().equals(o));
            StringBuilder line = new StringBuilder();
            for (Object p : VALUES) line.append(joined(o, p)).append(' ');
            System.out.println(line);
        }
        System.out.println(loop(VALUES) + " " + loop(new Object[] {null, "x"}));
        for (int i = 0; i < VALUES.length; i++) System.out.print(walk(i) + " ");
        System.out.println(count);
    }
}

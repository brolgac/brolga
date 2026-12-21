// Every Object method works on every array type, through an Object receiver, an interface
// receiver and the array type itself. Identity hash codes vary between runs, so only their
// consistency and the shape of toString are printed.
import java.io.Serializable;

public class ArrayObjectMethods {
    static String hex(int value) {
        String digits = "0123456789abcdef";
        String text = "";
        do {
            text = digits.charAt(value & 15) + text;
            value >>>= 4;
        } while (value != 0);
        return text;
    }

    static String describe(Object a, Object b) {
        String text = a.toString();
        int at = text.indexOf('@');
        String hex = text.substring(at + 1);
        boolean hexMatches = hex.equals(hex(a.hashCode()));
        return a.getClass().getSimpleName()
            + " equalsSelf=" + a.equals(a)
            + " equalsOther=" + a.equals(b)
            + " equalsNull=" + a.equals(null)
            + " hashStable=" + (a.hashCode() == a.hashCode())
            + " toStringPrefix=" + text.substring(0, at)
            + " hashInToString=" + hexMatches
            + " valueOfMatches=" + String.valueOf(a).equals(text)
            + " concatMatches=" + ("" + a).equals(text);
    }

    static boolean viaCloneable(Cloneable c, Object other) {
        return c.equals(other) || c.hashCode() != c.hashCode();
    }

    static boolean viaSerializable(Serializable s) {
        return s.equals(s) && s.toString().equals(s.toString());
    }

    public static void main(String[] args) {
        Object[] pairs = {
            new boolean[1], new boolean[1],
            new byte[2], new byte[2],
            new char[3], new char[3],
            new short[1], new short[1],
            new int[4], new int[4],
            new long[1], new long[1],
            new float[1], new float[1],
            new double[2], new double[2],
            new Object[1], new Object[1],
            new String[2], new String[2],
            new int[2][2], new int[2][2],
            new Runnable[0], new Runnable[0],
        };
        for (int i = 0; i < pairs.length; i += 2) {
            System.out.println(describe(pairs[i], pairs[i + 1]));
            System.out.println("  cloneable " + viaCloneable((Cloneable) pairs[i], pairs[i + 1])
                + " serializable " + viaSerializable((Serializable) pairs[i]));
        }

        int[] ints = {1, 2, 3};
        int[] cloned = ints.clone();
        System.out.println("clone " + (cloned != ints) + " " + cloned.getClass().getName() + " "
            + ints.equals(cloned) + " " + cloned[2]);
        String[][] grid = {{"a"}, {"b"}};
        Object gridClone = grid.clone();
        System.out.println("grid clone " + gridClone.getClass().getName() + " "
            + (((String[][]) gridClone)[1] == grid[1]));

        java.util.HashSet<Object> set = new java.util.HashSet<>();
        set.add(ints);
        set.add(cloned);
        set.add(ints);
        System.out.println("set " + set.size() + " " + set.contains(ints) + " " + set.contains(new int[] {1, 2, 3}));

        Object[] boxes = {ints, grid, args};
        int same = 0;
        for (Object o : boxes) {
            if (o.equals(o) && o.hashCode() == System.identityHashCode(o)) {
                same++;
            }
        }
        System.out.println("identity " + same);
    }
}

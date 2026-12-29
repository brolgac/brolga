import java.util.ArrayList;
import java.util.List;

/**
 * Comparisons near a branch or a loop that answers them, and near ones that only look so. Each
 * method reads {@link #table} first, as a method without a checked array access is left alone.
 */
public class AnsweredComparisons {
    static int calls;
    static int[] table = {0, 0};
    static int at = 1;

    static int next(int v) {
        calls++;
        return v;
    }

    /** The join is reached with and without the test, so nothing is known there. */
    static String join(int i, int n, boolean skip) {
        calls += table[at];
        String s = "";
        if (skip || i < n) {
            s += i < n ? "less" : "not less";
        }
        return s + (i < n) + (i >= n) + (i == n);
    }

    static String sameTarget(int i, int n) {
        calls += table[at];
        String s = "x";
        if (i < n) {
        }
        return s + (i < n) + (n > i);
    }

    /** The handler is reached from before the test and from inside it. */
    static String handler(int i, int n, int[] a) {
        calls += table[at];
        try {
            int first = a[next(0)];
            if (i < n) {
                return "in " + a[i] + (i < n) + first;
            }
            return "out " + a[i];
        } catch (ArrayIndexOutOfBoundsException | NullPointerException e) {
            return "caught " + (i < n) + (i >= n) + (i < 0);
        }
    }

    static String narrow() {
        calls += table[at];
        StringBuilder s = new StringBuilder();
        int steps = 0;
        for (byte i = 120; i < 200 && steps < 12; i++, steps++) {
            s.append(i < 0 ? '-' : '+');
        }
        steps = 0;
        for (short i = 32765; i < 40000 && steps < 6; i++, steps++) {
            s.append(i < 0 ? '-' : '+');
        }
        steps = 0;
        for (char i = 65533; i < 70000 && steps < 6; i++, steps++) {
            s.append(i < 0 ? '-' : '+').append((int) i);
        }
        return s.toString();
    }

    /** The counter changes between the test and the second comparison. */
    static String changed(int n) {
        calls += table[at];
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) {
            s.append(i < n);
            i += 2;
            s.append(i < n).append(i < 0).append(';');
        }
        for (int i = 0; i < n; i++) {
            i -= 3;
            s.append(i < 0).append(i >= 0);
            i += 4;
        }
        return s.toString();
    }

    /** Both variables have the same local slot. */
    static String shared(int n, int start) {
        calls += table[at];
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) {
            s.append(i < 0);
        }
        for (int j = start; j < n; j++) {
            s.append(j < 0).append(j >= 0);
        }
        return s.toString();
    }

    static String ends(int from) {
        calls += table[at];
        StringBuilder s = new StringBuilder();
        for (int i = from; i < Integer.MAX_VALUE; i++) {
            s.append(i < 0).append(i == Integer.MAX_VALUE).append(i + 1 < 0);
        }
        int steps = 0;
        for (int i = from; i <= Integer.MAX_VALUE && steps < 5; i++, steps++) {
            s.append(i < 0);
        }
        return s.toString();
    }

    static String zero(int n) {
        calls += table[at];
        int seen = 0;
        for (int i = 0; i < n; i++) {
            seen += (0 > i ? 1 : 0) + (0 <= i ? 2 : 0) + (i >= 0 ? 4 : 0) + (i < 0 ? 8 : 0)
                    + (i > 0 ? 16 : 0) + (i <= 0 ? 32 : 0) + (0 < i ? 64 : 0) + (0 == i ? 128 : 0);
        }
        return "" + seen;
    }

    @SuppressWarnings("SelfComparison")
    static String itself(int v) {
        calls += table[at];
        String s = v < v ? "less" : "same";
        if (v >= v) {
            s += (v < v) + "" + (v == v) + (v != v) + (v <= v);
        }
        return s;
    }

    static String constants(int x) {
        calls += table[at];
        StringBuilder s = new StringBuilder();
        if (-1 < x) s.append("a").append(x < 0).append(x >= 0);
        if (-2 < x) s.append("b").append(x < 0).append(x >= 0);
        if (x > -1) s.append("c").append(0 > x);
        if (x > -2) s.append("d").append(0 > x);
        if (x >= 0) s.append("e").append(x < 0);
        if (x >= -1) s.append("f").append(x < 0);
        if (Integer.MAX_VALUE > x) s.append("g").append(x == Integer.MAX_VALUE).append(x + 1 > x);
        if (x < Integer.MIN_VALUE + 1) s.append("h").append(x < 0).append(x == Integer.MIN_VALUE);
        s.append((x & 0x7fffffff) < 0).append((x & 0x80000000) < 0).append((x >>> 1) < 0);
        return s.toString();
    }

    static String wide(long v, long n) {
        calls += table[at];
        String s = "";
        if (v < n) {
            s += (v < n) + "" + (n > v) + (v >= n) + (v < 0);
        }
        for (long i = 0; i < n; i++) {
            s += i < 0 ? "-" : i < n ? "+" : "?";
        }
        return s;
    }

    /** The array accesses let this loop have a second form with its bounds tested once. */
    static int versioned(int[] a, int[] b, int n) {
        calls += table[at];
        int sum = 0;
        int last = -1;
        for (int i = 0; i < n; i++) {
            if (i >= 0 && i < n) {
                sum += a[i] - b[i];
            }
            last = i;
        }
        return last < n ? sum + (last < 0 ? 1000 : last) : -1;
    }

    static int choice(int i, int n) {
        calls += table[at];
        int r = 0;
        if (i < n) {
            r = i < n ? 5 : 7;
        }
        return r + (i < n ? 1 : 2);
    }

    /** More tests than are remembered, inside one on an array's length and one on the sign. */
    static String deep(int[] a, int i, int[] b) {
        calls += table[at];
        if (i >= 0 && i < a.length) {
            if (i < b[0]) if (i < b[1]) if (i < b[2]) if (i < b[3]) if (i < b[4]) if (i < b[5])
            if (i < b[6]) if (i < b[7]) if (i < b[8]) if (i < b[9]) if (i < b[10]) if (i < b[11])
            if (i < b[12]) if (i < b[13]) if (i < b[14]) if (i < b[15]) if (i < b[16]) if (i < b[17])
            if (i < b[18]) if (i < b[19]) if (i < b[20]) if (i < b[21]) if (i < b[22]) if (i < b[23])
            if (i < b[24]) if (i < b[25]) if (i < b[26]) if (i < b[27]) if (i < b[28]) if (i < b[29])
            if (i < b[30]) if (i < b[31]) if (i < b[32]) if (i < b[33]) if (i < b[34]) if (i < b[35])
                return a[i] + " " + (i < 0) + (i < a.length);
            return "shallow " + a[i];
        }
        return "outside";
    }

    /** The three-way result is kept and not only branched on. */
    static String kept() {
        calls += table[at];
        float f = Float.intBitsToFloat(0x7fa00001);
        double d = Double.longBitsToDouble(0xfff4000000000001L);
        return Float.compare(1f, 2f) + " " + Double.compare(-0.0, 0.0) + " " + (f == f) + (f < 1f) + (f >= 1f)
                + (d == d) + (d > 1.0) + (d <= 1.0) + (0f == -0f) + (0.0 > -0.0);
    }

    static String lists(List<Integer> list) {
        calls += table[at];
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            s.append(list.get(i)).append(',');
            if (list.get(i) == 3) {
                list.remove(i);
                s.append(i < list.size());
            }
        }
        try {
            for (int i = 0; i <= list.size(); i++) {
                s.append(list.get(i));
            }
        } catch (IndexOutOfBoundsException e) {
            s.append(" ended");
        }
        return s.toString();
    }

    public static void main(String[] args) {
        int[] values = {Integer.MIN_VALUE, -2, -1, 0, 1, 5, Integer.MAX_VALUE - 1, Integer.MAX_VALUE};
        for (int v : values) {
            System.out.println(v + " " + constants(v) + " " + itself(v) + " " + wide(v, 3));
            for (int n : new int[] {-1, 0, 1, 6, Integer.MAX_VALUE}) {
                System.out.println(join(v, n, false) + join(v, n, true) + sameTarget(v, n) + choice(v, n)
                        + handler(v, n, new int[] {7, 8}) + handler(v, n, null) + handler(v, n, new int[0]));
            }
        }
        System.out.println(narrow() + changed(7) + shared(3, -2));
        System.out.println(ends(Integer.MAX_VALUE - 3) + zero(4) + kept());
        System.out.println(versioned(new int[] {4, 5, 6}, new int[] {1, 1, 1}, 3) + " "
                + versioned(new int[0], new int[0], 0));
        try {
            versioned(new int[] {4, 5, 6}, new int[] {1, 1}, 3);
        } catch (ArrayIndexOutOfBoundsException e) {
            System.out.println(e.getMessage());
        }
        int[] bounds = new int[36];
        for (int cut = -1; cut < 36; cut += 6) {
            java.util.Arrays.fill(bounds, 9);
            if (cut >= 0) bounds[cut] = 0;
            System.out.println(deep(new int[] {1, 2, 3}, 2, bounds) + deep(new int[] {1}, 2, bounds)
                    + deep(new int[] {1}, -1, bounds));
        }
        System.out.println(lists(new ArrayList<>(List.of(1, 3, 3, 4, 3))) + " " + calls);
    }
}

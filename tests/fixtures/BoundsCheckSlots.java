// A length test proves a bound for the values it compares. A local that a diamond reassigns after
// the copy the test read holds a different value, so its access keeps the check. Each stale shape
// has a sibling where the test and the access read the same value, so the check is removed.
public class BoundsCheckSlots {
    static String attempt(Body body) {
        try {
            return "value " + body.run();
        } catch (ArrayIndexOutOfBoundsException e) {
            return "AIOOBE";
        } catch (NullPointerException e) {
            return "NPE";
        }
    }

    interface Body {
        int run();
    }

    /** The array slot is reassigned after the copy the length test reads. */
    static int staleArray(int[] big1, int[] big2, int[] small1, int[] small2, boolean f1, boolean f2,
            int idx) {
        int[] x;
        int[] y;
        if (f1) {
            x = big1;
            y = big1;
        } else {
            x = big2;
            y = big2;
        }
        y = x;
        if (f2) {
            x = small1;
        } else {
            x = small2;
        }
        if (idx >= 0 && idx < y.length) {
            return x[idx];
        }
        return -1;
    }

    static int sameArray(int[] a, int idx) {
        int[] y = a;
        if (idx >= 0 && idx < y.length) {
            return a[idx];
        }
        return -1;
    }

    /** The index slot is reassigned after the copy the length test reads. */
    static int staleIndex(int[] a, boolean f1, boolean f2, int small, int large) {
        int i;
        int j;
        if (f1) {
            i = small;
            j = small;
        } else {
            i = large;
            j = large;
        }
        j = i;
        if (f2) {
            i = large;
        } else {
            i = small;
        }
        if (j >= 0 && j < a.length) {
            return a[i];
        }
        return -1;
    }

    static int sameIndex(int[] a, int i) {
        int j = i;
        if (j >= 0 && j < a.length) {
            return a[i];
        }
        return -1;
    }

    /** A store between the tested load and the increment: the counter wraps to negative. */
    static int staleIncrement(int[] a, boolean jump) {
        int t = 0;
        for (int i = 0; i < a.length; ) {
            t += a[i];
            if (jump) {
                i = Integer.MAX_VALUE;
            }
            i = i + 1;
        }
        return t;
    }

    static int countedLoop(int[] a) {
        int t = 0;
        for (int i = 0; i < a.length; i++) {
            t += a[i];
        }
        return t;
    }

    /** A store before the access: the counter jumps past the length the loop test saw. */
    static int bumpBeforeRead(int[] a, boolean bump) {
        int i = 0;
        int s = 0;
        while (i < a.length) {
            if (bump) {
                i = Integer.MAX_VALUE;
            }
            s = a[i];
            i = i + 1;
        }
        return s;
    }

    /** The outer test bounds the counter once, and the inner loop advances it past the end. */
    static int nestedStale(int[] a, int k) {
        int i = 0;
        while (i < a.length) {
            int r = 0;
            while (r < k) {
                a[i] = 0;
                i++;
                r++;
            }
        }
        return i;
    }

    static int nestedTested(int[] a, int k) {
        int i = 0;
        while (i < a.length) {
            int r = 0;
            while (r < k && i < a.length) {
                a[i] = r;
                i++;
                r++;
            }
        }
        return i;
    }

    /** The write form: the array slot is reassigned after the copy the length test reads. */
    static int staleWrite(int[] big, int[] small, boolean f0, boolean f, int idx, int val) {
        int[] x;
        int[] y;
        if (f0) {
            x = big;
            y = big;
        } else {
            x = small;
            y = small;
        }
        y = x;
        if (f) {
            x = small;
        } else {
            x = big;
        }
        if (idx >= 0 && idx < y.length) {
            x[idx] = val;
            return idx;
        }
        return -1;
    }

    static int sameWrite(int[] a, int idx, int val) {
        int[] y = a;
        if (idx >= 0 && idx < y.length) {
            a[idx] = val;
            return a[idx];
        }
        return -1;
    }

    /** The array slot becomes null after the copy the length test reads. */
    static int staleNull(int[] a, int[] b, boolean f0, boolean f, int idx) {
        int[] x;
        int[] y;
        if (f0) {
            x = a;
            y = a;
        } else {
            x = b;
            y = b;
        }
        y = x;
        if (f) {
            x = null;
        } else {
            x = a;
        }
        if (idx >= 0 && idx < y.length) {
            return x[idx];
        }
        return -1;
    }

    public static void main(String[] args) {
        int[] big = new int[10];
        int[] small1 = {42};
        int[] small2 = {99};
        for (int k = 0; k < big.length; k++) {
            big[k] = k * 3;
        }
        System.out.println("stale array " + attempt(() -> staleArray(big, big, small1, small2, true, true, 5)));
        System.out.println("stale array in range " + attempt(() -> staleArray(big, big, small1, small2, true, false, 0)));
        System.out.println("same array " + attempt(() -> sameArray(big, 5)));
        System.out.println("stale index " + attempt(() -> staleIndex(small1, true, true, 0, 5)));
        System.out.println("stale index in range " + attempt(() -> staleIndex(big, false, true, 0, 5)));
        System.out.println("same index " + attempt(() -> sameIndex(big, 7)));
        System.out.println("stale increment " + attempt(() -> staleIncrement(big, true)));
        System.out.println("stale increment no jump " + attempt(() -> staleIncrement(big, false)));
        System.out.println("counted loop " + attempt(() -> countedLoop(big)));
        System.out.println("bump before read " + attempt(() -> bumpBeforeRead(big, true)));
        System.out.println("no bump " + attempt(() -> bumpBeforeRead(big, false)));
        int[] pair = {5, 5};
        int[] after = {8, 8, 8, 8};
        System.out.println("nested stale " + attempt(() -> nestedStale(pair, 5)));
        System.out.println("after nested " + pair[0] + " " + pair[1] + " " + after[0]);
        System.out.println("nested tested " + attempt(() -> nestedTested(big, 3)));
        int[] target = {1};
        int[] guard = {7, 7, 7, 7};
        System.out.println("stale write " + attempt(() -> staleWrite(big, target, true, true, 5, -1)));
        System.out.println("after write " + target[0] + " " + guard[0] + " " + big[5]);
        System.out.println("same write " + attempt(() -> sameWrite(big, 4, 11)));
        System.out.println("stale null " + attempt(() -> staleNull(big, small1, true, true, 3)));
        System.out.println("stale null not taken " + attempt(() -> staleNull(big, small1, true, false, 3)));
    }
}

// References live around a loop while another reference, defined in the loop body, is kept
// alive across allocations only on a path that throws. Each pair must get its own spill slot:
// sharing one makes the next iteration read the loop's array through the other reference.
public class LoopSpillSlots {
    static int bounded(String s, int max) {
        if (s.length() > max) {
            throw new IllegalArgumentException(s);
        }
        return s.length();
    }

    static void fail(String message) {
        throw new AssertionError(message);
    }

    static void check(String message, boolean condition) {
        if (!condition) {
            fail(message);
        }
    }

    static int direct(String[] xs) {
        int n = 0;
        for (String s : xs) {
            String t = s + "!";
            if (t.length() > 10) {
                throw new IllegalArgumentException(t);
            }
            n += t.length();
        }
        return n;
    }

    static int inlined(String[] xs) {
        int n = 0;
        for (String s : xs) {
            n += bounded(s + "!", 10);
        }
        return n;
    }

    static int asserted(int[] xs) {
        int want = xs[0];
        int last = -1;
        for (int x : xs) {
            check("got " + x + " want " + want, x == want);
            want--;
            last = x;
        }
        return last;
    }

    public static void main(String[] args) {
        String[] words = {"a", "bb", "ccc", "dddd"};
        System.out.println(direct(words));
        System.out.println(inlined(words));
        System.out.println(asserted(new int[] {5, 4, 3, 2, 1}));
        try {
            direct(new String[] {"a", "much too long"});
        } catch (IllegalArgumentException e) {
            System.out.println("direct threw " + e.getMessage());
        }
        try {
            asserted(new int[] {3, 2, 7});
        } catch (AssertionError e) {
            System.out.println("asserted threw " + e.getMessage());
        }
    }
}

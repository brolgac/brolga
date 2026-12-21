/**
 * Exceptions from calls the compiler expands inline into several operations, such as
 * String.isEmpty, must reach the enclosing handler. An exception from an unguarded operation
 * just before a guarded one must still skip that guarded handler.
 */
public class InlineCallExceptions {
    static String pick(String[] args, int which) {
        return args.length > 5 ? "x" : which == 0 ? null : which == 1 ? "" : "abc";
    }

    static String emptiness(String s) {
        try {
            return s.isEmpty() ? "empty" : "not empty";
        } catch (NullPointerException e) {
            return "caught NPE";
        }
    }

    static int countEmpty(String[] values) {
        int empty = 0;
        int failures = 0;
        for (String v : values) {
            try {
                if (v.isEmpty()) {
                    empty++;
                }
            } catch (NullPointerException e) {
                failures++;
            }
        }
        return empty * 100 + failures;
    }

    static boolean inFinally(String s, StringBuilder log) {
        try {
            boolean b = s.isEmpty();
            log.append("computed;");
            return b;
        } finally {
            log.append("finally;");
        }
    }

    static String unguardedThenGuarded(String s, int[] a, int i) {
        int x = a[i];
        try {
            if (s.isEmpty()) {
                x++;
            }
        } catch (RuntimeException e) {
            return "guarded handler: " + e.getClass().getSimpleName();
        }
        return "x=" + x;
    }

    // The argument is evaluated before checking the receiver. The body must
    // not execute on null, even though it never reads any instance field.
    static int effects;

    static final class Receiver {
        int add(int n) {
            effects += n;
            return effects;
        }
    }

    static int through(Receiver r) {
        return r.add(++effects);
    }

    public static void main(String[] args) {
        Receiver receiver = new Receiver();
        try {
            System.out.println(through(args.length == 0 ? null : receiver));
        } catch (NullPointerException e) {
            System.out.println(e.getStackTrace()[0].getMethodName() + " " + effects);
        }
        System.out.println(through(receiver));
        String nul = pick(args, 0);
        String empty = pick(args, 1);
        String text = pick(args, 2);

        System.out.println(emptiness(nul));
        System.out.println(emptiness(empty));
        System.out.println(emptiness(text));

        System.out.println(countEmpty(new String[] {empty, nul, text, nul, empty, empty}));

        StringBuilder log = new StringBuilder();
        try {
            inFinally(nul, log);
            System.out.println("no exception");
        } catch (NullPointerException e) {
            System.out.println("outer caught NPE after " + log);
        }
        log.setLength(0);
        System.out.println(inFinally(empty, log) + " " + log);

        int[] a = {7};
        System.out.println(unguardedThenGuarded(nul, a, 0));
        System.out.println(unguardedThenGuarded(text, a, 0));
        try {
            System.out.println(unguardedThenGuarded(nul, a, 3));
        } catch (ArrayIndexOutOfBoundsException e) {
            System.out.println("caller caught AIOOBE");
        }
    }
}

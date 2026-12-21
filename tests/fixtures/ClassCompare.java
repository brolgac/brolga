public class ClassCompare {
    enum Choice {
        PLAIN,
        SPECIAL { @Override int code() { return 2; } };
        int code() { return 1; }
    }

    static boolean same(Object a, Object b) {
        return a.getClass() == b.getClass();
    }

    static boolean different(Object a, Object b) {
        return a.getClass() != b.getClass();
    }

    static void show(Object a, Object b) {
        System.out.println(same(a, b) + " " + different(a, b));
    }

    static void nullCase(Object a, Object b) {
        try {
            System.out.println(same(a, b));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            System.out.println(different(a, b));
        } catch (NullPointerException ex) {
            trace(ex);
        }
    }

    static void trace(NullPointerException ex) {
        StringBuilder out = new StringBuilder("NPE");
        for (StackTraceElement frame : ex.getStackTrace()) {
            if (frame.getClassName().startsWith("ClassCompare")) {
                out.append(' ').append(frame.getClassName()).append('.')
                    .append(frame.getMethodName()).append(':').append(frame.getLineNumber());
            }
        }
        System.out.println(out);
    }

    static boolean splitLines(Object a, Object b) {
        return a.getClass() ==
            b.getClass();
    }

    static boolean viaInline(Object a, Object b) {
        return same(a, b);
    }

    static boolean proven() {
        Object a = new Object();
        Object b = new Object();
        return a.getClass() == b.getClass();
    }

    static boolean join(boolean chooseA, Object a, Object b, Object c) {
        return (chooseA ? a.getClass() : b.getClass()) == c.getClass();
    }

    static Object collect(Object value) {
        System.gc();
        return value;
    }

    static boolean collectBetween(Object a, Object b) {
        return a.getClass() == collect(b).getClass();
    }

    static void shared(Object a, Object b) {
        Class<?> type = a.getClass();
        System.out.println(type.getName() + " " + (type == b.getClass()));
    }

    public static void main(String[] args) {
        show(new Object(), new Object());
        show(new Object(), "text");
        show("a", "b");
        show(new int[0], new int[1]);
        show(new int[0], new long[0]);
        show(new String[0], new Object[0]);
        show(new String[0], new String[1]);
        show(new int[0][0], new int[0][1]);
        show(new int[0][0], new long[0][0]);
        show(new String[0][0], new Object[0][0]);
        show(String.class, Integer.class);
        show(String.class, String.class);
        show(Choice.PLAIN, Choice.SPECIAL);
        show(Choice.SPECIAL, Choice.SPECIAL);
        Runnable a = () -> { };
        Runnable b = () -> { };
        show(a, a);
        show(a, b);
        shared("a", "b");
        System.out.println("proven " + proven());
        System.out.println("join " + join(true, "a", new Object(), "b"));
        System.out.println("join " + join(false, "a", new Object(), "b"));
        System.out.println("collect " + collectBetween(new String("a"), new String("b")));
        System.out.println("inline " + viaInline("a", "b"));
        try {
            System.out.println(splitLines(null, null));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            System.out.println(viaInline(null, "b"));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        nullCase(null, new Object());
        nullCase(new Object(), null);
        nullCase(null, null);
        nullCase(null, String.class);
        nullCase(String.class, null);
    }
}

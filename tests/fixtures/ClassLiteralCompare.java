/** `getClass()` compared with a class literal, by `==` and `!=`. */
public class ClassLiteralCompare {
    interface Shape {
    }

    static class Base implements Shape {
    }

    static final class Derived extends Base {
    }

    abstract static class Root {
    }

    static final class Leaf extends Root {
    }

    record Pair(int a, int b) {
    }

    enum Choice {
        PLAIN,
        SPECIAL {
            @Override
            int code() {
                return 2;
            }
        };

        int code() {
            return 1;
        }
    }

    /** No object of this class is made. */
    static final class Never {
        static {
            System.out.println("Never was initialized");
        }
    }

    /** Made only after it has been compared. */
    static final class Later {
        static {
            System.out.println("Later is initialized");
        }
    }

    interface Unimplemented {
    }

    static boolean same(Object o) {
        return o.getClass() == Base.class;
    }

    static boolean different(Object o) {
        return o.getClass() != Base.class;
    }

    static boolean literalFirst(Object o) {
        return Base.class == o.getClass();
    }

    static boolean literalFirstDifferent(Object o) {
        return Base.class != o.getClass();
    }

    static int branch(Object o) {
        if (o.getClass() == Base.class) {
            return 1;
        }
        if (Derived.class != o.getClass()) {
            return 2;
        }
        return 3;
    }

    static boolean is(Object o, Class<?> type) {
        return o.getClass() == type;
    }

    static boolean literalArgument(Object o) {
        return is(o, Base.class);
    }

    static boolean primitiveArgument(Object o) {
        return is(o, int.class);
    }

    static Class<?> wanted() {
        return Base.class;
    }

    static boolean returnedLiteral(Object o) {
        return o.getClass() == wanted();
    }

    static Class<?> unwanted() {
        return int.class;
    }

    static boolean returnedPrimitive(Object o) {
        return o.getClass() != unwanted();
    }

    static Class<?> typeOf(Object o) {
        return o.getClass();
    }

    static boolean returnedType(Object o) {
        return typeOf(o) == Base.class;
    }

    static boolean ofInterface(Shape shape) {
        return shape.getClass() == Base.class;
    }

    static boolean interfaceLiteral(Shape shape) {
        return shape.getClass() == Shape.class;
    }

    static boolean never(Object o) {
        return o.getClass() == Never.class;
    }

    static boolean later(Object o) {
        return o.getClass() == Later.class;
    }

    static int counted(Object[] objects) {
        int found = 0;
        for (Object o : objects) {
            if (o.getClass() == Derived.class) {
                found++;
            }
        }
        return found;
    }

    static boolean twoLiterals() {
        return (Class<?>) Base.class == Derived.class;
    }

    static boolean kept(Object o) {
        Class<?> type = o.getClass();
        boolean base = type == Base.class;
        System.out.println(type.getName());
        return base;
    }

    static boolean chosenLiteral(Object o, boolean derived) {
        return o.getClass() == (derived ? Derived.class : Base.class);
    }

    static boolean splitLines(Object o) {
        return Base.class
            == o
            .getClass();
    }

    static Object announced(String what, Object value) {
        System.out.println("evaluated " + what);
        return value;
    }

    static boolean announce(String what) {
        System.out.println("evaluated " + what);
        return true;
    }

    static void trace(NullPointerException ex) {
        StringBuilder out = new StringBuilder("NPE");
        for (StackTraceElement frame : ex.getStackTrace()) {
            if (frame.getClassName().startsWith("ClassLiteralCompare")) {
                out.append(' ').append(frame.getMethodName()).append(':')
                    .append(frame.getLineNumber());
            }
        }
        System.out.println(out);
    }

    static void nulls() {
        try {
            System.out.println(same(null));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            System.out.println(literalFirstDifferent(null));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            System.out.println(branch(null));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            System.out.println(literalArgument(null));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            System.out.println(returnedType(null));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            System.out.println(ofInterface(null));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            System.out.println(splitLines(null));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            Object none = null;
            System.out.println(none.getClass() == int.class);
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            System.out.println(announced("receiver", null).getClass() == Base.class
                & announce("right side"));
        } catch (NullPointerException ex) {
            trace(ex);
        }
        try {
            System.out.println(announce("left side")
                & Base.class == announced("receiver", null).getClass());
        } catch (NullPointerException ex) {
            trace(ex);
        } finally {
            System.out.println("finally");
        }
    }

    static void arrays(String[] args) {
        Object ints = new int[1];
        Object strings = new String[1];
        Object grid = new int[1][1];
        System.out.println("int[] " + (ints.getClass() == int[].class)
            + " " + (ints.getClass() == long[].class)
            + " " + (ints.getClass() == Object.class));
        System.out.println("String[] " + (strings.getClass() == String[].class)
            + " " + (strings.getClass() == Object[].class)
            + " " + (strings.getClass() != String.class));
        System.out.println("int[][] " + (grid.getClass() == int[][].class)
            + " " + (grid.getClass() == int[].class)
            + " " + (grid.getClass() == Object[].class));
        System.out.println("args " + (args.getClass() == String[].class));
        System.out.println("clone " + (new Base[2].clone().getClass() == Base[].class));
        System.out.println("never made " + (strings.getClass() == Unimplemented[].class));
        Object[] texts = {"a", "b"};
        Object copied = java.util.Arrays.copyOf(texts, 1, String[].class);
        System.out.println("copied " + (copied.getClass() == String[].class)
            + " " + (copied.getClass() == Object[].class));
        java.util.List<String> list = java.util.List.of("a", "b");
        System.out.println("list " + (list.toArray().getClass() == Object[].class)
            + " " + (list.toArray(new String[0]).getClass() == String[].class)
            + " " + (list.toArray(String[]::new).getClass() == String[].class));
    }

    static void primitives() {
        Object boxed = Integer.valueOf(1);
        System.out.println("primitive " + (boxed.getClass() == int.class)
            + " " + (boxed.getClass() != Integer.TYPE)
            + " " + (void.class == boxed.getClass())
            + " " + (boxed.getClass() == Integer.class));
    }

    static void runtimeObjects(int zero, Object[] objects) {
        System.out.println("string " + ("a".getClass() == String.class)
            + " " + (("a" + zero).getClass() == String.class));
        System.out.println("class " + (Base.class.getClass() == Class.class)
            + " " + (new Object().getClass() == Object.class));
        try {
            System.out.println(1 / zero);
        } catch (ArithmeticException ex) {
            System.out.println("divide " + (ex.getClass() == ArithmeticException.class));
        }
        try {
            System.out.println(objects[objects.length]);
        } catch (ArrayIndexOutOfBoundsException ex) {
            System.out.println("index " + (ex.getClass() == ArrayIndexOutOfBoundsException.class));
        }
        try {
            System.out.println((String) objects[0]);
        } catch (ClassCastException ex) {
            System.out.println("cast " + (ex.getClass() == ClassCastException.class));
        }
        try {
            nothing().hashCode();
        } catch (NullPointerException ex) {
            System.out.println("null " + (ex.getClass() == NullPointerException.class));
            System.out.println("frames "
                + (ex.getStackTrace().getClass() == StackTraceElement[].class));
            System.out.println("suppressed "
                + (ex.getSuppressed().getClass() == Throwable[].class));
        }
    }

    static Object nothing() {
        return null;
    }

    public static void main(String[] args) {
        Shape base = new Base();
        Shape derived = new Derived();
        Object[] objects = {base, derived, new Leaf(), new Pair(1, 2), Choice.PLAIN, "text"};
        for (Object o : objects) {
            System.out.println(same(o) + " " + different(o) + " " + literalFirst(o) + " "
                + literalFirstDifferent(o) + " " + branch(o) + " " + literalArgument(o) + " "
                + returnedType(o) + " " + primitiveArgument(o) + " " + returnedLiteral(o) + " "
                + returnedPrimitive(o));
        }
        System.out.println("shape " + ofInterface(base) + " " + ofInterface(derived));
        System.out.println("interface " + interfaceLiteral(base) + " " + interfaceLiteral(derived));
        Shape lambda = new Shape() {
        };
        Runnable task = () -> { };
        System.out.println("anonymous " + interfaceLiteral(lambda) + " "
            + (task.getClass() == Runnable.class) + " " + (task.getClass() != (Class<?>) Object.class));
        System.out.println("abstract " + (objects[2].getClass() == Root.class)
            + " " + (objects[2].getClass() == Leaf.class));
        System.out.println("record " + (objects[3].getClass() == Pair.class)
            + " " + (objects[3].getClass() == Record.class));
        System.out.println("enum " + (objects[4].getClass() == Choice.class)
            + " " + (Choice.SPECIAL.getClass() == Choice.class)
            + " " + (objects[4].getClass() == Enum.class));
        System.out.println("never " + never(base));
        System.out.println("before " + later(base));
        Object made = new Later();
        System.out.println("after " + later(made) + " " + later(base));
        System.out.println("counted " + counted(objects));
        System.out.println("literals " + twoLiterals());
        System.out.println("kept " + kept(base) + " " + kept(derived));
        System.out.println("chosen " + chosenLiteral(base, false) + " "
            + chosenLiteral(derived, true) + " " + chosenLiteral(base, true));
        arrays(args);
        primitives();
        runtimeObjects(args.length, objects);
        nulls();
    }
}

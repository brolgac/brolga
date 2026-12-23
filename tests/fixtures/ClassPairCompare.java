import java.io.Serializable;

/** {@code getClass()} of two receivers, one or both of interface type, compared by {@code ==} and {@code !=}. */
public class ClassPairCompare {
    interface Shape {
    }

    static class Square implements Shape {
    }

    static final class Tile extends Square {
    }

    static final class Circle implements Shape {
    }

    record Dot(int size) implements Shape {
    }

    enum Choice implements Shape {
        PLAIN,
        SPECIAL {
        }
    }

    static boolean same(Shape a, Shape b) {
        return a.getClass() == b.getClass();
    }

    static boolean different(Shape a, Shape b) {
        return a.getClass() != b.getClass();
    }

    static boolean interfaceFirst(Shape a, Object b) {
        return a.getClass() == b.getClass();
    }

    static boolean interfaceSecond(Object a, Shape b) {
        return a.getClass() != b.getClass();
    }

    static int branch(Shape a, Shape b, Shape c) {
        if (a.getClass() == b.getClass()) {
            return 1;
        }
        if (a.getClass() != c.getClass()) {
            return 2;
        }
        return 3;
    }

    static boolean serializables(Serializable a, Serializable b) {
        return a.getClass() == b.getClass();
    }

    static boolean cloneables(Cloneable a, Cloneable b) {
        return a.getClass() == b.getClass();
    }

    static boolean runnables(Runnable a, Runnable b) {
        return a.getClass() == b.getClass();
    }

    static boolean sequences(CharSequence a, CharSequence b) {
        return a.getClass() == b.getClass();
    }

    static boolean kept(Shape a, Shape b) {
        Class<?> type = a.getClass();
        return type == b.getClass() && type.getName().length() > 0;
    }

    static Class<?> typeOf(Shape shape) {
        return shape.getClass();
    }

    /** Two results that arrive from inlined calls stay runtime calls. */
    static boolean inlinedKept(Shape a, Shape b) {
        return typeOf(a) == typeOf(b);
    }

    static Runnable task() {
        return () -> {
        };
    }

    static Runnable otherTask() {
        return () -> {
        };
    }

    static Runnable capturing(int value) {
        return () -> System.out.println(value);
    }

    static Shape first(Shape shape) {
        System.out.println("  first");
        return shape;
    }

    static Shape second(Shape shape) {
        System.out.println("  second");
        return shape;
    }

    static boolean ordered(Shape a, Shape b) {
        return first(a).getClass() == second(b).getClass();
    }

    static boolean orderedMixed(Shape a, Object b) {
        return first(a).getClass() != ((Object) second((Shape) b)).getClass();
    }

    static boolean orderedOtherWay(Object a, Shape b) {
        return ((Object) first((Shape) a)).getClass() == second(b).getClass();
    }

    interface Comparison {
        boolean run();
    }

    static void nullCase(String name, Comparison comparison) {
        System.out.println(name);
        try {
            System.out.println("  " + comparison.run());
        } catch (NullPointerException e) {
            StackTraceElement top = e.getStackTrace()[0];
            System.out.println("  NPE in " + top.getMethodName() + " at line " + top.getLineNumber());
        } finally {
            System.out.println("  finally");
        }
    }

    public static void main(String[] args) {
        Shape[] shapes = {
            new Square(), new Square(), new Tile(), new Circle(), new Dot(1), new Dot(2),
            Choice.PLAIN, Choice.SPECIAL,
        };
        for (int i = 0; i < shapes.length; i++) {
            StringBuilder line = new StringBuilder();
            for (int j = 0; j < shapes.length; j++) {
                Shape a = shapes[i];
                Shape b = shapes[j];
                line.append(same(a, b) ? '1' : '0');
                line.append(different(a, b) ? '1' : '0');
                line.append(interfaceFirst(a, b) ? '1' : '0');
                line.append(interfaceSecond(a, b) ? '1' : '0');
                line.append(branch(a, b, shapes[(j + 1) % shapes.length]));
                line.append(kept(a, b) ? '1' : '0');
                line.append(inlinedKept(a, b) ? '1' : '0');
                line.append(' ');
            }
            System.out.println(line);
        }

        Serializable[] serializables = {
            new int[0], new int[3], new long[0], new String[0], new Object[0], new int[0][0],
            "text", new StringBuilder().append("built").toString(), Integer.valueOf(3),
            new RuntimeException("a"), Choice.PLAIN, ClassPairCompare.class,
        };
        for (Serializable a : serializables) {
            StringBuilder line = new StringBuilder("serializable ");
            for (Serializable b : serializables) {
                line.append(serializables(a, b) ? '1' : '0');
                line.append(interfaceFirst(Choice.PLAIN, b) ? '1' : '0');
            }
            System.out.println(line);
        }
        System.out.println("cloneable " + cloneables(new int[1], new int[2]) + " "
                + cloneables(new int[1], new char[1]) + " " + cloneables(new String[1], new Object[1]));
        System.out.println("lambdas " + runnables(task(), task()) + " " + runnables(task(), otherTask()) + " "
                + runnables(capturing(1), capturing(2)) + " " + runnables(capturing(1), task()));
        System.out.println("sequences " + sequences("a", "b") + " " + sequences("a", new StringBuilder("a")) + " "
                + sequences(new StringBuilder(), new StringBuilder("b")));

        Shape shape = new Square();
        nullCase("none null", () -> ordered(shape, shape));
        nullCase("first null", () -> ordered(null, shape));
        nullCase("second null", () -> ordered(shape, null));
        nullCase("both null", () -> ordered(null, null));
        nullCase("mixed first null", () -> orderedMixed(null, shape));
        nullCase("mixed second null", () -> orderedMixed(shape, null));
        nullCase("other way first null", () -> orderedOtherWay(null, shape));
        nullCase("other way second null", () -> orderedOtherWay(shape, null));
        nullCase("plain first null", () -> same(null, shape));
        nullCase("plain second null", () -> same(shape, null));
        nullCase("array null", () -> serializables(new int[0], null));
    }
}

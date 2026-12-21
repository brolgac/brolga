// Class type queries: getModifiers and isInterface for top-level, member, local, anonymous, enum,
// record, annotation, lambda, library, primitive and array classes, isAssignableFrom across
// classes, interfaces, primitives and arrays, and which core objects are Serializable, Comparable,
// CharSequence or Cloneable.
import java.io.Serializable;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import java.util.function.Function;
import java.util.function.Supplier;

public class ClassQueries {
    public static class PublicStatic {}

    private static class PrivateStatic {}

    protected static class ProtectedStatic {}

    static class PackageStatic {}

    class Inner {}

    private final class PrivateFinalInner {}

    abstract static class AbstractNested {}

    interface NestedInterface {}

    private interface PrivateInterface extends NestedInterface {}

    enum Op {
        PLUS,
        MINUS {
            @Override
            int apply(int a, int b) {
                return a - b;
            }
        };

        int apply(int a, int b) {
            return a + b;
        }
    }

    record Point(int x, int y) {}

    @interface Marker {}

    sealed interface Shape permits Square {}

    static final class Square implements Shape, PrivateInterface {}

    static class Base implements Comparable<Base> {
        public int compareTo(Base other) {
            return 0;
        }
    }

    static class Derived extends Base implements Cloneable {}

    static String mods(Class<?> c) {
        int m = c.getModifiers();
        return c.getName() + ": 0x" + Integer.toHexString(m) + " interface=" + c.isInterface();
    }

    static String viaSerializable(Serializable s) {
        return String.valueOf(s);
    }

    /** Which of four interfaces each object is an instance of, starting with the runtime's own classes. */
    static void coreSupertypes(Runnable lambda) {
        Object[] objects = {String.class, int.class, void.class, int[].class, String[].class, Class.class,
                Object.class, Runnable.class, new Object(), new Throwable(), new Error(), new RuntimeException(),
                new IllegalStateException(), new NullPointerException(), "text", new StringBuilder(), 1, 2L, 'c', true,
                (byte) 1, (short) 2, 1.5f, 2.5, Op.PLUS, Op.MINUS, new Point(1, 2), lambda, new int[0], new Class<?>[0],
                new StackTraceElement("a", "b", "c", 1)};
        for (Object o : objects) {
            String label = o instanceof Class<?> c ? c.getName() + ".class" : o == lambda ? "lambda" : o.getClass().getName();
            System.out.println(label + ": " + (o instanceof Serializable) + " " + (o instanceof Comparable<?>) + " "
                    + (o instanceof CharSequence) + " " + (o instanceof Cloneable) + " "
                    + Serializable.class.isInstance(o));
        }

        Object type = String.class;
        System.out.println("cast " + (Serializable) type);
        Function<Class<?>, String> reference = ClassQueries::viaSerializable;
        System.out.println("reference " + reference.apply(Point.class));
        Serializable[] stored = new Serializable[1];
        stored[0] = long.class;
        System.out.println("stored " + stored[0]);
        Object classes = new Class<?>[] {int.class};
        System.out.println("array " + (classes instanceof Serializable[]) + " " + ((Serializable[]) classes)[0]);
        System.out.println("pattern " + switch (type) {
            case Comparable<?> c -> "comparable";
            case Serializable s -> "serializable " + s;
            default -> "neither";
        });
    }

    public static void main(String[] args) {
        Runnable lambda = () -> {};
        Supplier<String> capturing = () -> args.toString();
        Object anonymous = new Object() {};
        class Local {}

        Class<?>[] shapes = {ClassQueries.class, PublicStatic.class, PrivateStatic.class, ProtectedStatic.class,
                PackageStatic.class, Inner.class, PrivateFinalInner.class, AbstractNested.class, NestedInterface.class,
                PrivateInterface.class, Op.class, Op.MINUS.getClass(), Point.class, Marker.class, Shape.class,
                Square.class, TopLevel.class, TopLevelInterface.class, TopLevelEnum.class, anonymous.getClass(),
                Local.class, Object.class, String.class, Integer.class, Number.class, Record.class, Enum.class,
                Class.class, Throwable.class, RuntimeException.class, IllegalStateException.class, MatchException.class,
                List.class, Map.Entry.class, Comparable.class, Runnable.class, CharSequence.class,
                Serializable.class, Iterator.class, ArrayList.class, AbstractList.class, int.class, void.class,
                int[].class, PrivateStatic[].class, PrivateInterface[][].class, List[].class, String[].class,
                Point[].class, boolean[][].class};
        for (Class<?> c : shapes) {
            System.out.println(mods(c));
        }
        System.out.println("lambda: 0x" + Integer.toHexString(lambda.getClass().getModifiers()) + " interface="
                + lambda.getClass().isInterface());
        System.out.println("capturing lambda: 0x" + Integer.toHexString(capturing.getClass().getModifiers()));

        Class<?>[] types = {Object.class, String.class, CharSequence.class, Comparable.class, Integer.class,
                Number.class, Serializable.class, Cloneable.class, Iterable.class, Collection.class, List.class,
                ArrayList.class, AbstractList.class, RandomAccess.class, HashMap.class, Map.class, Base.class,
                Derived.class, NestedInterface.class, PrivateInterface.class, Shape.class, Square.class, Op.class,
                Op.MINUS.getClass(), Enum.class, Point.class, Record.class, Runnable.class, lambda.getClass(),
                anonymous.getClass(), int.class, long.class, void.class, Integer.TYPE, int[].class, long[].class,
                int[][].class, Object[].class, String[].class, CharSequence[].class, Comparable[].class,
                Integer[][].class, Number[][].class, Object[][].class, Serializable[].class, Cloneable[].class,
                List[].class, Base[].class, Derived[].class, NestedInterface[].class, Class.class, Class[].class};
        for (Class<?> to : types) {
            StringBuilder row = new StringBuilder();
            for (Class<?> from : types) {
                row.append(to.isAssignableFrom(from) ? '1' : '.');
            }

            // A lambda class's name is the implementation's own.
            System.out.println(row + " " + (to == lambda.getClass() ? "lambda" : to.getName()));
        }

        coreSupertypes(lambda);

        try {
            Object.class.isAssignableFrom(null);
            System.out.println("null accepted");
        } catch (NullPointerException e) {
            System.out.println("null: NullPointerException " + e.getMessage());
        }
    }
}

class TopLevel {}

interface TopLevelInterface {}

enum TopLevelEnum {
    X
}

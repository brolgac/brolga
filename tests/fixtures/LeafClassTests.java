import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Casts and type tests against classes with and without subclasses, for objects of the class
 * itself, of a relative, of an array type and for null.
 */
public class LeafClassTests {
    static class Animal {
        int legs = 4;
    }

    static class Dog extends Animal {
    }

    static class Puppy extends Dog {
    }

    static final class Cat extends Animal {
    }

    /** Named by casts, but no object of it is ever made. */
    static class Unicorn extends Animal {
    }

    enum Size {
        SMALL,
        LARGE {
            @Override
            int weight() {
                return 9;
            }
        };

        int weight() {
            return 1;
        }
    }

    enum Color {
        RED
    }

    abstract static class Ghost {
    }

    record Point(int x, int y) {
    }

    interface Named {
        default String name() {
            return "named " + getClass().getSimpleName();
        }
    }

    static final class Rock implements Named, Serializable {
        private static final long serialVersionUID = 1L;
    }

    static String show(Serializable s) {
        return s.getClass().getSimpleName() + " " + s.equals(s);
    }

    static String named(Named n) {
        return n.name();
    }

    static String attempt(Supplier<Object> cast) {
        try {
            Object result = cast.get();
            return result == null ? "null" : "yes";
        } catch (ClassCastException e) {
            return "no";
        }
    }

    static String tests(Object o) {
        return (o instanceof Animal ? "A" : "-")
            + (o instanceof Dog ? "D" : "-")
            + (o instanceof Puppy ? "P" : "-")
            + (o instanceof Cat ? "C" : "-")
            + (o instanceof Unicorn ? "U" : "-")
            + (o instanceof Point ? "p" : "-")
            + (o instanceof Size ? "S" : "-")
            + (o instanceof String ? "s" : "-")
            + (o instanceof Integer ? "I" : "-")
            + (o instanceof Class<?> ? "K" : "-")
            + (o instanceof LeafClassTests ? "L" : "-")
            + (o instanceof Cat[] ? "[" : "-")
            + (o instanceof int[] ? "i" : "-")
            + (o instanceof Color ? "c" : "-")
            + (o instanceof Ghost ? "G" : "-")
            + (o instanceof ArithmeticException ? "a" : "-");
    }

    static String casts(Object o) {
        return attempt(() -> (Animal) o)
            + " " + attempt(() -> (Dog) o)
            + " " + attempt(() -> (Puppy) o)
            + " " + attempt(() -> (Cat) o)
            + " " + attempt(() -> (Unicorn) o)
            + " " + attempt(() -> (Point) o)
            + " " + attempt(() -> (Size) o)
            + " " + attempt(() -> (String) o)
            + " " + attempt(() -> (Integer) o)
            + " " + attempt(() -> (Class<?>) o)
            + " " + attempt(() -> (LeafClassTests) o)
            + " " + attempt(() -> (Cat[]) o)
            + " " + attempt(() -> (Color) o)
            + " " + attempt(() -> (Ghost) o)
            + " " + attempt(() -> (ArithmeticException) o);
    }

    static String chosen(Object o) {
        return switch (o) {
            case null -> "nothing";
            case Puppy p -> "puppy " + p.legs;
            case Dog d -> "dog " + d.legs;
            case Cat c -> "cat " + c.legs;
            case Point(int x, int y) when x > y -> "falling point";
            case Point p -> "point " + p.x();
            case Size s -> "size " + s.weight();
            case String s -> "text " + s.length();
            case Class<?> c -> "class " + c.getSimpleName();
            default -> "other";
        };
    }

    static String single(Object o) {
        return switch (o) {
            case Cat c -> "cat " + c.legs;
            default -> "no cat";
        };
    }

    static Object thrown(int divisor) {
        try {
            return 1 / divisor;
        } catch (ArithmeticException e) {
            return e;
        }
    }

    /** The compiler knows the class of each object here. */
    static String known() {
        Object cat = new Cat();
        Object rock = new Rock();
        return ((Cat) cat).legs + " " + (cat instanceof Cat) + " " + (cat instanceof Dog) + " " + (rock instanceof Rock);
    }

    static int sum(List<Point> points) {
        int sum = 0;
        for (Point p : points) {
            sum += p.x() - p.y();
        }
        return sum;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void spoiledList() {
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            points.add(new Point(i, 3));
        }
        System.out.println(sum(points));
        ((List) points).set(17, new Cat());
        try {
            System.out.println(sum(points));
        } catch (ClassCastException e) {
            System.out.println(e.getMessage().startsWith("class LeafClassTests$Cat cannot be cast to class LeafClassTests$Point"));
        }
    }

    public static void main(String[] args) {
        Object[] objects = {
            new Animal(), new Dog(), new Puppy(), new Cat(), new Point(1, 2), new Point(2, 1),
            Size.SMALL, Size.LARGE, "text", 7, Cat.class, int.class, new LeafClassTests(),
            new Cat[1], new Cat[1][1], new Animal[] {new Cat()}, new int[2], new Object(), null,
            Color.RED, new Rock(), "te" + args.length, thrown(args.length),
            (Supplier<Object>) () -> "lambda",
        };
        for (Object o : objects) {
            System.out.println(tests(o) + " | " + casts(o) + " | " + chosen(o) + " | " + (o == null ? "nothing" : single(o)));
        }
        System.out.println(known());
        for (Serializable s : new Serializable[] {new int[1], new Rock[1], new Rock(), "text", 7, Color.RED}) {
            System.out.println(show(s));
        }
        System.out.println(named(new Rock()) + ", " + named(new Named() { }));
        spoiledList();
    }
}

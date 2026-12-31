import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Small general methods that get an object of a more exact type than they declare. Copied into
 * their callers, they may call the method of that type directly.
 */
public class DeclaredReceivers {
    static class Animal {
        final String name;
        Animal(String name) { this.name = name; }
        @Override public String toString() { return "animal " + name; }
        @Override public int hashCode() { return name.length(); }
        @Override public boolean equals(Object o) { return o instanceof Animal a && a.name.equals(name); }
    }
    static class Dog extends Animal {
        Dog(String name) { super(name); }
        @Override public String toString() { return "dog " + name; }
        @Override public int hashCode() { return 100 + name.length(); }
    }
    static class Puppy extends Dog {
        Puppy(String name) { super(name); }
        @Override public String toString() { return "puppy " + name; }
    }
    // Inherits everything.
    static final class Cat extends Animal {
        Cat(String name) { super(name); }
    }
    // Declares nothing, so Object's methods run.
    static final class Plain { }
    // No object of these is ever made.
    static class Ghost extends Animal {
        Ghost() { super("ghost"); }
        @Override public int hashCode() { return -1; }
    }
    abstract static class Shape {
        abstract double area();
        @Override public int hashCode() { return (int) area(); }
    }
    static final class Square extends Shape {
        final double side;
        Square(double side) { this.side = side; }
        @Override double area() { return side * side; }
        @Override public boolean equals(Object o) { return o instanceof Square s && s.side == side; }
    }
    static final class Circle extends Shape {
        final double r;
        Circle(double r) { this.r = r; }
        @Override double area() { return 3 * r * r; }
        @Override public int hashCode() { return 7; }
    }
    record Point(int x, int y) implements Comparable<Point> {
        @Override public int compareTo(Point o) { return Integer.compare(x, o.x); }
    }
    enum Level { LOW, HIGH { @Override public String toString() { return "high!"; } } }

    static int hash(Object o) { return o == null ? 0 : o.hashCode(); }
    static boolean same(Object a, Object b) { return a == b || a != null && a.equals(b); }
    static String text(Object o) { return "<" + o.toString() + ">"; }
    static <T extends Comparable<T>> int order(T a, T b) { return a.compareTo(b); }
    static <T> T pass(T t) { return t; }

    static Animal pick(int i) {
        return switch (i % 5) {
            case 0 -> new Animal("a");
            case 1 -> new Dog("bb");
            case 2 -> new Puppy("ccc");
            case 3 -> new Cat("dddd");
            default -> null;
        };
    }

    static Ghost ghost() { return null; }

    static String attempt(Runnable r) {
        try {
            r.run();
            return "fine";
        } catch (RuntimeException e) {
            return e.getClass().getName();
        }
    }

    public static void main(String[] args) {
        long sum = 0;
        for (int i = 0; i < 40; i++) {
            Integer boxed = i * 100;
            Long wide = i * 1_000_000_007L;
            String s = "s" + i;
            Character c = (char) ('a' + i % 26);
            Double d = i / 4.0;
            sum += hash(boxed) + hash(wide) + hash(s) + hash(c) + hash(d) + hash(i % 2 == 0);
            sum += (same(boxed, i * 100) ? 1 : 0) + (same(s, "s7") ? 2 : 0) + (same(wide, boxed) ? 4 : 0) + (same(boxed, null) ? 8 : 0);
            Animal animal = pick(i);
            sum += hash(animal) + (same(animal, pick(i + 1)) ? 16 : 0) + (same(animal, pick(i)) ? 32 : 0);
            if (animal != null) sum += text(animal).length();
            Dog dog = i % 2 == 0 ? new Dog("x" + i) : new Puppy("y" + i);
            sum += hash(dog) + text(dog).length();
            Cat cat = new Cat("z" + i);
            sum += hash(cat) + text(cat).length();
            Shape shape = i % 3 == 0 ? new Square(i) : new Circle(i);
            sum += hash(shape) + (same(shape, new Square(i)) ? 64 : 0);
            sum += order(new Point(i, 1), new Point(20, 2)) + order(s, "s2") + order(boxed, 2000);
            sum += Objects.hash(boxed, s) % 1000;
        }
        System.out.println(sum);
        for (int i = 0; i < 5; i++) System.out.println(pick(i) == null ? "null" : text(pick(i)) + hash(pick(i)));
        System.out.println(text(Level.LOW) + text(Level.HIGH) + text(new Point(1, 2)));
        Plain plain = new Plain();
        System.out.println(same(plain, plain) + " " + same(plain, new Plain()) + " " + (hash(plain) == System.identityHashCode(plain)) + " " + text(plain).startsWith("<DeclaredReceivers$Plain@"));
        int[] numbers = {1};
        String[] words = {"w"};
        System.out.println(same(numbers, numbers) + " " + same(words, new String[] {"w"}) + " " + text(numbers).startsWith("<[I@") + " " + (hash(words) == System.identityHashCode(words)));
        System.out.println(hash(ghost()) + " " + same(ghost(), ghost()) + " " + attempt(() -> text(ghost())));
        Integer none = null;
        String noText = null;
        System.out.println(attempt(() -> text(none)) + " " + attempt(() -> order(noText, "a")) + " " + attempt(() -> order("a", noText)) + " " + attempt(() -> text(pick(4))));
        List<Object> mixed = new ArrayList<>(List.of(1, "one", 1L, new Dog("q"), new Point(3, 4), 'c'));
        for (Object o : mixed) {
            // The cast tells the type after it.
            if (o instanceof Integer n) System.out.print(hash(n) + "i ");
            else if (o instanceof String t) System.out.print(hash(t) + "s ");
            else if (o instanceof Animal a) System.out.print(hash(a) + text(a) + " ");
            else System.out.print(hash(pass(o)) + "o ");
        }
        System.out.println();
        List<Animal> zoo = new ArrayList<>(List.of(new Puppy("p"), new Cat("c"), new Dog("d"), new Animal("b")));
        zoo.sort(Comparator.comparing(a -> a.toString()));
        System.out.println(zoo + " " + zoo.indexOf(new Animal("d")) + " " + zoo.contains(new Dog("p")));
        try {
            @SuppressWarnings("unchecked") List<Integer> wrong = (List<Integer>) (List<?>) List.of("not a number");
            System.out.println(hash(wrong.get(0)));
            Integer first = wrong.get(0);
            System.out.println(hash(first));
        } catch (ClassCastException e) {
            System.out.println("ClassCastException");
        }
    }
}

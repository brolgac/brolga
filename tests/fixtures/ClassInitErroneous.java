// A static access to a class whose initialization failed throws NoClassDefFoundError, even where
// the program already holds an instance of the class, has run a guard for a subclass, or entered
// a method of the class. Each shape has a sibling where a guard is legitimately dominated by a
// guard on the same class, so the compiler still erases it.
public class ClassInitErroneous {
    static Object saved;
    static Body bound;
    static Body unbound;

    interface Body {
        int getAsInt();
    }

    static String attempt(Body body) {
        try {
            return String.valueOf(body.getAsInt());
        } catch (NoClassDefFoundError e) {
            return "erroneous";
        } catch (ExceptionInInitializerError e) {
            return "failed";
        }
    }

    /** An instance published by a failing initializer: its instance method's loop reads a static. */
    static class Escaped {
        static int value = 7;

        static {
            saved = new Escaped();
            if (value == 7) {
                throw new RuntimeException();
            }
        }

        int sum(int n) {
            int total = 0;
            for (int i = 0; i < n; i++) {
                total += value;
            }
            return total;
        }
    }

    /** The sibling: the first read's guard dominates the loop's. */
    static class Healthy {
        static int value = Integer.parseInt("7");

        int sum(int n) {
            int total = value;
            for (int i = 0; i < n; i++) {
                total += value;
            }
            return total;
        }
    }

    /** A subclass that completes inside its superclass's initializer, which then fails. */
    static class Parent {
        static int value = 7;

        static {
            if (Child.flag == 1) {
                throw new RuntimeException();
            }
        }
    }

    static class Child extends Parent {
        static int flag = 1;
    }

    static int subclassThenParent(int n) {
        int total = Child.flag;
        for (int i = 0; i < n; i++) {
            total += Parent.value;
        }
        return total;
    }

    static class HealthyParent {
        static int value = Integer.parseInt("5");
    }

    /** The sibling: the superclass's own guard dominates the loop's. */
    static int parentThenParent(int n) {
        int total = HealthyParent.value;
        for (int i = 0; i < n; i++) {
            total += HealthyParent.value;
        }
        return total;
    }

    /** An interface with a default method fails after a class implementing it has completed. */
    interface Defaults {
        int X = Fails.mark();

        default int x() {
            return X;
        }
    }

    static class Fails {
        static int mark() {
            saved = new Implementor();
            if (Implementor.done) {
                throw new RuntimeException();
            }
            return 3;
        }
    }

    static class Implementor implements Defaults {
        static boolean done = Boolean.parseBoolean("true");

        int both() {
            return (done ? 1 : 0) + X;
        }
    }

    /** An instance method reached through an interface it implements. */
    interface Reader {
        int read();
    }

    static class Behind implements Reader {
        static int value = 9;

        static {
            saved = new Behind();
            if (value == 9) {
                throw new RuntimeException();
            }
        }

        public int read() {
            return value;
        }
    }

    /** A constructor reached through a subclass's constructor, after its own class has failed. */
    static class Base {
        static int value = 4;
        final int copy;

        static {
            Derived.touch();
            if (value == 4) {
                throw new RuntimeException();
            }
        }

        Base() {
            copy = value;
        }
    }

    static class Derived extends Base {
        static void touch() {
        }
    }

    /** Lambdas made while the class is in progress, run after it has failed. */
    static class Capturing {
        static int value = 6;
        final int own = 1;

        static {
            Capturing self = new Capturing();
            bound = () -> self.own + value;
            unbound = Capturing::read;
            if (value == 6) {
                throw new RuntimeException();
            }
        }

        static int read() {
            return value;
        }
    }

    /**
     * A qualified enum label matches through its enum's constant table. `Bad` fails after a field
     * read, which builds no table, so its label throws NoClassDefFoundError.
     */
    enum Color {
        RED,
        GREEN;

        static {
            System.out.println("Color init");
        }
    }

    enum Bad {
        ONE;

        static {
            saved = ONE;
            if (ONE != null) {
                throw new RuntimeException();
            }
        }
    }

    static int count(Object x, int n) {
        int hits = 0;
        for (int i = 0; i < n; i++) {
            hits += switch (x) {
                case Color.RED -> 1;
                case Bad.ONE -> 2;
                case String s -> 3;
                default -> 0;
            };
        }
        return hits;
    }

    /** The sibling: a read of the enum's constant comes first, so the label finds it done. */
    static int labelAfterRead(Object x) {
        Color first = Color.GREEN;
        return switch (x) {
            case Color.RED -> 1;
            default -> first.ordinal() + 10;
        };
    }

    /** A class initializer's reads of its own statics need no guard. */
    static class SelfReading {
        static int a = Integer.parseInt("2");
        static int b = a * a;
    }

    public static void main(String[] args) {
        System.out.println("escaped init " + attempt(() -> new Escaped().sum(1)));
        Escaped escaped = (Escaped) saved;
        System.out.println("escaped zero trips " + attempt(() -> escaped.sum(0)));
        System.out.println("escaped one trip " + attempt(() -> escaped.sum(1)));
        System.out.println("healthy " + attempt(() -> new Healthy().sum(3)));

        System.out.println("parent init " + attempt(() -> Parent.value));
        System.out.println("subclass zero trips " + attempt(() -> subclassThenParent(0)));
        System.out.println("subclass one trip " + attempt(() -> subclassThenParent(1)));
        System.out.println("healthy parent " + attempt(() -> parentThenParent(2)));

        System.out.println("defaults init " + attempt(() -> Defaults.X));
        Implementor implementor = (Implementor) saved;
        System.out.println("implementor default " + attempt(implementor::x));
        System.out.println("implementor both " + attempt(implementor::both));
        System.out.println("implementor static " + attempt(() -> Implementor.done ? 1 : 0));

        System.out.println("behind init " + attempt(() -> new Behind().read()));
        Reader reader = (Reader) saved;
        System.out.println("behind read " + attempt(reader::read));

        System.out.println("base init " + attempt(() -> new Base().copy));
        System.out.println("derived " + attempt(() -> new Derived().copy));

        System.out.println("capturing init " + attempt(() -> Capturing.read()));
        System.out.println("capturing bound " + attempt(bound));
        System.out.println("capturing unbound " + attempt(unbound));
        System.out.println("selfreading " + SelfReading.b);

        System.out.println("label string " + attempt(() -> count("s", 2)));
        System.out.println("label other " + attempt(() -> count(4, 2)));
        System.out.println("bad init " + attempt(() -> Bad.ONE.ordinal()));
        Object bad = saved;
        System.out.println("label bad zero trips " + attempt(() -> count(bad, 0)));
        System.out.println("label bad " + attempt(() -> count(bad, 1)));
        System.out.println("label red " + attempt(() -> count(Color.RED, 3)));
        System.out.println("label after read " + attempt(() -> labelAfterRead(Color.RED)));
        System.out.println("label after read green " + attempt(() -> labelAfterRead(Color.GREEN)));
    }
}

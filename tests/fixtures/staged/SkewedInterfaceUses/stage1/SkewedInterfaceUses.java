import java.util.Arrays;
import java.util.Comparator;
import java.util.function.Function;
import java.util.function.Supplier;

public class SkewedInterfaceUses {
    static Greets held;

    static Greets greeter() {
        return new Greeter();
    }

    static Greets other() {
        return new Other();
    }

    static Greets none() {
        return null;
    }

    static Alone alone() {
        return new Stray();
    }

    static Comparator<String> backwards() {
        return new Backwards();
    }

    static String argument() {
        System.out.println("argument evaluated");
        return "you";
    }

    static void twice(Greets g) {
        for (int i = 0; i < 2; i++) {
            try {
                System.out.println(g.greet());
            } catch (IncompatibleClassChangeError e) {
                System.out.println("caught " + i);
            }
        }
        System.out.println(g.greet());
    }

    static String both(Greets g) {
        return g.greet() + ", " + g.hi();
    }

    interface Case {
        Object run();
    }

    static void report(String name, Case body) {
        try {
            System.out.println(name + ": " + body.run());
        } catch (NullPointerException e) {
            System.out.println(name + " threw NullPointerException");
        } catch (Throwable e) {
            System.out.println(name + " threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        report("still an implementer", () -> both(other()));
        report("abstract", () -> greeter().greet());
        report("default", () -> greeter().hi());
        report("private", () -> Greets.callSecret(greeter()));
        report("toString", () -> greeter().toString());
        report("hashCode", () -> greeter().hashCode());
        report("equals", () -> greeter().equals(null));
        report("getClass", () -> greeter().getClass().getName());
        report("field", () -> {
            held = greeter();
            return held.greet();
        });
        report("merge", () -> {
            Greets g = args.length > 0 ? other() : greeter();
            return g.greet();
        });
        report("argument first", () -> greeter().greetTo(argument()));
        report("null receiver", () -> none().greetTo(argument()));
        report("twice", () -> {
            twice(greeter());
            return "returned";
        });
        report("instanceof", () -> (Object) greeter() instanceof Greets);
        report("array", () -> new Greets[] {greeter()}[0].greet());
        report("bound reference", () -> {
            Supplier<String> s = greeter()::greet;
            System.out.println("captured");
            return s.get();
        });
        report("unbound reference", () -> {
            Function<Greets, String> f = Greets::greet;
            return f.apply(greeter());
        });
        report("no implementer, abstract", () -> alone().must());
        report("no implementer, default", () -> alone().may());
        report("called by the library", () -> {
            String[] words = {"b", "c", "a"};
            Arrays.sort(words, backwards());
            return words[0];
        });
    }
}

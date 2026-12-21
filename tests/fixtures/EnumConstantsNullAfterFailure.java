// `getEnumConstants` returns null inside an enum's constructor. When the initializer then fails,
// the null is kept: `getEnumConstants` returns null and `Enum.valueOf` throws
// IllegalArgumentException, instead of NoClassDefFoundError. A second enum builds its table
// later in the same initializer, once the constants are assigned, and then fails; the table
// wins.

import java.util.function.Supplier;

public class EnumConstantsNullAfterFailure {
    static class Failure extends RuntimeException {}

    static String during, rebuilt;

    static boolean yes() {
        return true;
    }

    enum E {
        A, B;

        E() {
            if (ordinal() == 1) {
                during = String.valueOf(E.class.getEnumConstants());
            }
        }

        static {
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum Late {
        A, B;

        Late() {
            if (ordinal() == 1) {
                rebuilt = String.valueOf(Late.class.getEnumConstants());
            }
        }

        static {
            rebuilt += " " + Late.class.getEnumConstants().length;
            if (yes()) {
                throw new Failure();
            }
        }
    }

    static String label(Object o) {
        return switch (o) {
            case Late.A -> "A";
            default -> "default";
        };
    }

    static void show(String label, Supplier<Object> sup) {
        try {
            System.out.println(label + ": " + sup.get());
        } catch (Throwable t) {
            System.out.println(label + ": " + t.getClass().getName());
        }
    }

    public static void main(String[] args) {
        show("fail", () -> E.A);
        System.out.println("during constructor: " + during);
        show("getEnumConstants after failure", () -> String.valueOf(E.class.getEnumConstants()));
        show("Enum.valueOf after failure", () -> Enum.valueOf(E.class, "A"));
        show("getEnumConstants again", () -> String.valueOf(E.class.getEnumConstants()));
        show("valueOf after failure", () -> E.valueOf("A"));

        show("fail late", () -> Late.A);
        System.out.println("late during init: " + rebuilt);
        show("late getEnumConstants after failure", () -> Late.class.getEnumConstants().length);
        show("late Enum.valueOf after failure", () -> Enum.valueOf(Late.class, "B"));
    }
}

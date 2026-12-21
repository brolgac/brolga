// A label matched before an enum's constants array is assigned finds no constant table, so no
// label of that enum matches, even one whose constant is already stored. After the initializer
// then fails, labels still match nothing and `getEnumConstants` returns null, rather than
// throwing NoClassDefFoundError.
//
// `Helper` reads one of its constants from a static method that its own initializer calls: the
// read returns normally while the initializer runs, but a label after it still finds no table.

import java.util.function.Supplier;

public class EnumLabelInConstructor {
    static class Failure extends RuntimeException {}

    static Object first;
    static String during;

    static boolean yes() {
        return true;
    }

    enum E {
        A, B;

        E() {
            if (first == null) {
                first = this;
            } else {
                during = s(first);
            }
        }

        static {
            if (yes()) {
                throw new Failure();
            }
        }
    }

    static String other(Object o) {
        return switch (o) {
            case E.A -> "A";
            default -> "default";
        };
    }

    static String s(Object o) {
        return switch (o) {
            case E.A -> "A";
            case E.B -> "B";
            default -> "default";
        };
    }

    enum Helper {
        A,
        B(probe(Helper.A)),
        C;

        final String note;

        Helper() {
            note = "plain";
        }

        Helper(String note) {
            this.note = note;
        }
    }

    static String probe(Object o) {
        Object c = Helper.C;
        String matched = switch (o) {
            case Helper.A -> "A";
            default -> "default";
        };
        return o + " " + c + " " + matched;
    }

    static String later(Object o) {
        return switch (o) {
            case Helper.A -> "A";
            case Helper.C -> "C";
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
        show("after failure", () -> s(first));
        show("after failure again", () -> s(first));
        show("other site after failure", () -> other(first));
        show("getEnumConstants after failure", () -> String.valueOf(E.class.getEnumConstants()));
        show("Enum.valueOf after failure", () -> Enum.valueOf(E.class, "A"));
        show("values after failure", () -> E.values().length);

        System.out.println("helper: " + Helper.B.note);
        System.out.println("helper later: " + later(Helper.A) + " " + later(Helper.C));
        System.out.println("helper constants: " + Helper.class.getEnumConstants().length);
    }
}

// A label matched while its enum initializes builds the enum's constant table. After the
// initializer fails, the same switch, another `typeSwitch` and an `enumSwitch` all still match,
// so the table belongs to the enum rather than to one switch.

import java.util.function.Supplier;

public class EnumLabelSites {
    static class Failure extends RuntimeException {}

    static Object a1, a2;
    static String r1, r2;

    static boolean yes() {
        return true;
    }

    enum E1 {
        A, B;

        static {
            a1 = A;
            r1 = s1(A);
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum E2 {
        A, B;

        static {
            a2 = A;
            r2 = t2(A);
            if (yes()) {
                throw new Failure();
            }
        }
    }

    static String s1(Object o) {
        return switch (o) {
            case E1.A -> "A";
            case E1.B -> "B";
            default -> "default";
        };
    }

    static String t2(E2 o) {
        return switch (o) {
            case A -> "A";
            case E2 x when x.ordinal() > 0 -> "late";
            default -> "default";
        };
    }

    static String other1(Object o) {
        return switch (o) {
            case E1.A -> "A";
            default -> "default";
        };
    }

    static String otherB(Object o) {
        return switch (o) {
            case E1.B -> "B";
            default -> "default";
        };
    }

    static final class Cache {
        static Color RED;
        static Color[] $VALUES;
    }

    /** Stores to another class's fields of the same name and type leave the enum's shape as javac wrote it. */
    enum Color {
        RED, GREEN;

        static {
            Cache.RED = RED;
            Cache.$VALUES = new Color[0];
        }
    }

    static String color(Object o) {
        return switch (o) {
            case Color.RED -> "red";
            case Color.GREEN -> "green";
            default -> "other";
        };
    }

    static void show(String label, Supplier<Object> s) {
        try {
            System.out.println(label + ": " + s.get());
        } catch (Throwable t) {
            System.out.println(label + ": " + t.getClass().getName());
        }
    }

    public static void main(String[] args) {
        show("fail E1", () -> E1.A);
        show("fail E2", () -> E2.A);
        System.out.println("during init: " + r1 + " " + r2);
        show("same typeSwitch site after failure", () -> s1(a1));
        show("other typeSwitch site after failure", () -> other1(a1));
        show("other label, other site after failure", () -> otherB(a1));
        show("same enumSwitch site after failure", () -> t2((E2) a2));
        show("getEnumConstants after failure", () -> E1.class.getEnumConstants().length);
        System.out.println(color(Color.RED) + " " + color(Color.GREEN) + " " + color("x") + " " + Cache.RED + " " + Cache.$VALUES.length);
    }
}

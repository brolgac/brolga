// A qualified enum label of a pattern switch matches through the enum's constant table, as
// `getEnumConstants` returns it. Each enum's initializer fails after one way of reaching a
// constant. `valueOf`, `Enum.valueOf` and `getEnumConstants` build the table, so a label still
// matches after the failure; `values()` and a field read do not, so the label throws
// NoClassDefFoundError. A failed enum with no table throws for every lookup.

import java.util.function.Supplier;

public class EnumLabelVia {
    static class Failure extends RuntimeException {}

    static Object a1, a2, a3, a4, a5, a6;

    static boolean yes() {
        return true;
    }

    enum V1 {
        A, B;

        static {
            a1 = V1.valueOf("A");
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum V2 {
        A, B;

        static {
            a2 = V2.values()[0];
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum V3 {
        A, B;

        static {
            a3 = Enum.valueOf(V3.class, "A");
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum V4 {
        A, B;

        static {
            a4 = V4.class.getEnumConstants()[0];
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum V5 {
        A, B;

        static {
            a5 = A;
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum V6 {
        A, B;

        static {
            a6 = A;
            if (yes()) {
                throw new Failure();
            }
        }
    }

    static String s1(Object o) {
        return switch (o) {
            case V1.A -> "A";
            case V1.B -> "B";
            default -> "default";
        };
    }

    static String s2(Object o) {
        return switch (o) {
            case V2.A -> "A";
            case V2.B -> "B";
            default -> "default";
        };
    }

    static String s3(Object o) {
        return switch (o) {
            case V3.A -> "A";
            case V3.B -> "B";
            default -> "default";
        };
    }

    static String s4(Object o) {
        return switch (o) {
            case V4.A -> "A";
            case V4.B -> "B";
            default -> "default";
        };
    }

    static String s5(Object o) {
        return switch (o) {
            case V5.A -> "A";
            case V5.B -> "B";
            default -> "default";
        };
    }

    static String s6(Object o) {
        return switch (o) {
            case V6.A -> "A";
            case V6.B -> "B";
            default -> "default";
        };
    }

    /** A switch on the enum type with a guard compiles to `enumSwitch`. */
    static String t1(V1 o) {
        return switch (o) {
            case A -> "A";
            case V1 x when x.ordinal() > 0 -> "late";
            default -> "default";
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
        show("fail V1", () -> V1.A);
        show("fail V2", () -> V2.A);
        show("fail V3", () -> V3.A);
        show("fail V4", () -> V4.A);
        show("fail V5", () -> V5.A);
        show("fail V6", () -> V6.A);
        show("valueOf during init, label", () -> s1(a1));
        show("valueOf during init, label again", () -> s1(a1));
        show("values() during init, label", () -> s2(a2));
        show("Enum.valueOf during init, label", () -> s3(a3));
        show("getEnumConstants during init, label", () -> s4(a4));
        show("field during init, label", () -> s5(a5));
        show("field during init, label again", () -> s5(a5));
        show("Enum.valueOf after failure", () -> Enum.valueOf(V6.class, "B"));
        show("getEnumConstants after failure", () -> V6.class.getEnumConstants().length);
        show("field during init, label after Enum.valueOf", () -> s6(a6));
        show("enumSwitch after valueOf during init", () -> t1((V1) a1));
        show("V1.valueOf after failure", () -> V1.valueOf("B"));
        show("V1 getEnumConstants after failure", () -> V1.class.getEnumConstants().length);
        show("label with another class", () -> s1("x"));
    }
}

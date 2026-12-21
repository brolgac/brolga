// Enums that fail after a constant was read from a field, which builds no constant table: every
// label match on an instance throws NoClassDefFoundError, whether its switch ran before or after
// the failure and whether it also has labels of a healthy enum. A selector of another class
// passes the label without touching the enum. One switch has labels of two failed enums, one
// with a table and one without; a label inside a `try` throws to its own handler.

import java.util.function.Supplier;

public class EnumLabelOrder {
    static class Failure extends RuntimeException {}

    static Object a1, a2, a3, a4, a5, a6;

    static boolean yes() {
        return true;
    }

    enum E1 {
        A;

        static {
            a1 = A;
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum E2 {
        A;

        static {
            a2 = A;
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum E3 {
        A;

        static {
            a3 = A;
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum E4 {
        A;

        static {
            a4 = A;
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum Tabled {
        A;

        static {
            a5 = Tabled.valueOf("A");
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum Untabled {
        A;

        static {
            a6 = A;
            if (yes()) {
                throw new Failure();
            }
        }
    }

    enum Ok {
        R
    }

    static String early(Object o) {
        return switch (o) {
            case E1.A -> "A";
            case Integer i -> "int";
            default -> "default";
        };
    }

    static String late(Object o) {
        return switch (o) {
            case E2.A -> "A";
            case Integer i -> "int";
            default -> "default";
        };
    }

    static String mixedLate(Object o) {
        return switch (o) {
            case Ok.R -> "R";
            case E3.A -> "A";
            default -> "default";
        };
    }

    static String mixedEarly(Object o) {
        return switch (o) {
            case Ok.R -> "R";
            case E4.A -> "A";
            default -> "default";
        };
    }

    static String twoFailed(Object o) {
        return switch (o) {
            case Tabled.A -> "tabled";
            case Untabled.A -> "untabled";
            default -> "default";
        };
    }

    static String handled(Object o) {
        try {
            return switch (o) {
                case E1.A -> "A";
                default -> "default";
            };
        } catch (NoClassDefFoundError e) {
            return "handled";
        }
    }

    static String healthyInTry(Object o) {
        try {
            return switch (o) {
                case Ok.R -> "R";
                default -> "default";
            };
        } catch (NoClassDefFoundError e) {
            return "handled";
        }
    }

    static void show(String label, Supplier<Object> s) {
        try {
            System.out.println(label + ": " + s.get());
        } catch (Throwable t) {
            System.out.println(label + ": " + t.getClass().getName());
        }
    }

    public static void main(String[] args) {
        show("early 5", () -> early(5));
        show("mixedEarly 5", () -> mixedEarly(5));
        show("fail E1", () -> E1.A);
        show("fail E2", () -> E2.A);
        show("fail E3", () -> E3.A);
        show("fail E4", () -> E4.A);
        show("fail Tabled", () -> Tabled.A);
        show("fail Untabled", () -> Untabled.A);
        show("early a1", () -> early(a1));
        show("early a1 again", () -> early(a1));
        show("late a2", () -> late(a2));
        show("late a2 again", () -> late(a2));
        show("mixedLate a3", () -> mixedLate(a3));
        show("mixedLate a3 again", () -> mixedLate(a3));
        show("mixedLate R", () -> mixedLate(Ok.R));
        show("mixedEarly a4", () -> mixedEarly(a4));
        show("mixedEarly a4 again", () -> mixedEarly(a4));
        show("early 5 after", () -> early(5));
        show("twoFailed tabled", () -> twoFailed(a5));
        show("twoFailed untabled", () -> twoFailed(a6));
        show("twoFailed string", () -> twoFailed("x"));
        show("handled a1", () -> handled(a1));
        show("handled string", () -> handled("x"));
        show("healthyInTry R", () -> healthyInTry(Ok.R));
        show("healthyInTry string", () -> healthyInTry("x"));
    }
}

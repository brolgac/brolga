// `getEnumConstants` returns null inside an enum's constructor, and the initializer then
// completes. The null is not kept: `getEnumConstants`, a label and `Enum.valueOf` all see the
// constants afterwards.

public class EnumConstantsNullThenInit {
    static String during;

    enum E {
        A, B;

        E() {
            if (ordinal() == 1) {
                during = String.valueOf(E.class.getEnumConstants());
            }
        }
    }

    static String s(Object o) {
        return switch (o) {
            case E.A -> "A";
            case E.B -> "B";
            default -> "default";
        };
    }

    public static void main(String[] args) {
        System.out.println("init ok " + E.B);
        System.out.println("during constructor: " + during);
        E[] constants = E.class.getEnumConstants();
        System.out.println("after success: " + (constants == null ? "null" : constants.length));
        System.out.println("label after success: " + s(E.A) + " " + s(E.B) + " " + s("x"));
        try {
            System.out.println(Enum.valueOf(E.class, "A"));
        } catch (Throwable t) {
            System.out.println("valueOf " + t);
        }
        System.out.println("values: " + E.values().length);
    }
}

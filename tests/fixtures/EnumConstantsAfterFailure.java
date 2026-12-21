// An enum whose initializer fails after a lookup returned its constants. `Enum.valueOf` and
// `getEnumConstants` keep returning them, as the JVM caches them on the class; `values()` and
// `valueOf(String)` go through the failed initializer and throw. A second enum fails with no
// earlier lookup, so every call fails.

public class EnumConstantsAfterFailure {
    static Object saved;

    enum Looked {
        ONE;

        static {
            saved = ONE;
            System.out.println(Enum.valueOf(Looked.class, "ONE") == ONE);
            if (saved != null) {
                throw new IllegalStateException();
            }
        }
    }

    enum Unlooked {
        ONE;

        static {
            if (saved != null) {
                throw new IllegalStateException();
            }
        }
    }

    static void report(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable e) {
            System.out.println(what + " " + e.getClass().getName());
        }
    }

    public static void main(String[] args) {
        report("Looked.ONE", () -> System.out.println(Looked.ONE));
        report("Enum.valueOf", () -> System.out.println(Enum.valueOf(Looked.class, "ONE") == saved));
        report("getEnumConstants",
                () -> System.out.println(Looked.class.getEnumConstants()[0] == saved));
        report("values", () -> System.out.println(Looked.values().length));
        report("valueOf", () -> System.out.println(Looked.valueOf("ONE")));
        report("Unlooked getEnumConstants",
                () -> System.out.println(Unlooked.class.getEnumConstants().length));
        report("Unlooked Enum.valueOf",
                () -> System.out.println(Enum.valueOf(Unlooked.class, "ONE")));
    }
}

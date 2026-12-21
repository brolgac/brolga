// A qualified enum label matches while its class is being initialized, and the class then fails.
// The match builds the enum's constant table, as `getEnumConstants` does, and later matches go
// through that table, so they still succeed on the JVM. Compiled code matches the same way;
// the fixture `EnumLabelSites` covers this case.
public class EnumLabelCache {
    static Object saved;

    enum Bad {
        ONE;

        static {
            saved = ONE;
            System.out.println("inside " + pick(ONE));
            if (ONE != null) {
                throw new RuntimeException();
            }
        }
    }

    static int pick(Object x) {
        return switch (x) {
            case Bad.ONE -> 2;
            default -> 0;
        };
    }

    public static void main(String[] args) {
        try {
            Bad.ONE.hashCode();
        } catch (ExceptionInInitializerError e) {
            System.out.println("init failed");
        }
        try {
            System.out.println("after " + pick(saved));
        } catch (NoClassDefFoundError e) {
            System.out.println("after erroneous");
        }
    }
}

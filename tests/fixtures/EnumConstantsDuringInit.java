// `getEnumConstants` and `Enum.valueOf` called from an enum's constructor, before its constants
// are assigned: the first returns null and the second throws `IllegalArgumentException`. Once
// initialization ends both work, and two calls return different arrays.

public class EnumConstantsDuringInit {
    enum Phase {
        ONE,
        TWO;

        Phase() {
            try {
                System.out.println("constants null " + (Phase.class.getEnumConstants() == null));
            } catch (Throwable t) {
                System.out.println("constants " + t.getClass().getName());
            }
            try {
                System.out.println(Enum.valueOf(Phase.class, "ONE"));
            } catch (Throwable t) {
                System.out.println("valueOf " + t);
            }
        }
    }

    enum Healthy {
        RED,
        GREEN
    }

    public static void main(String[] args) {
        System.out.println(Phase.TWO);
        Phase[] a = Phase.class.getEnumConstants();
        Phase[] b = Phase.class.getEnumConstants();
        System.out.println(a.length + " " + (a != b) + " " + (a[1] == Phase.TWO));
        System.out.println(Enum.valueOf(Healthy.class, "GREEN"));
        try {
            Enum.valueOf(Healthy.class, "BLUE");
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage());
        }
        System.out.println(Healthy.valueOf("RED").ordinal());
        System.out.println(Healthy.class.getEnumConstants().length);
    }
}

// A qualified enum label matched from the enum's constructor, before the constants array is
// assigned, with an initializer that succeeds. The enum has no constant table yet, so nothing
// matches. On the JVM that switch then never matches the enum's labels again, while another
// switch does; compiled code matches once the table exists.

public class EarlySwitch {
    enum E {
        ONE;

        E() {
            try {
                System.out.println(pick(this));
            } catch (Throwable t) {
                System.out.println(t.getClass().getSimpleName());
            }
        }
    }

    static int pick(Object o) {
        return switch (o) {
            case E.ONE -> 1;
            default -> 0;
        };
    }

    public static void main(String[] args) {
        System.out.println(pick(E.ONE));
    }
}

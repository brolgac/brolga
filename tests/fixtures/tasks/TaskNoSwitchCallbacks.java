/**
 * Methods that switch only through a call the runtime makes back into Java, for the compiler's
 * proof of which methods cannot switch. String concatenation calls {@code toString}, and
 * {@code Enum.valueOf} initializes the enum and reads its constants.
 */
public class TaskNoSwitchCallbacks {
    static class Noisy {
        @Override
        public String toString() {
            Tasks.yieldNow();
            return "noisy";
        }
    }

    enum Color {
        RED,
        GREEN;

        static {
            Tasks.yieldNow();
        }
    }

    static int initialized;

    static class Quiet {
        static int value;

        static {
            initialized++;
            value = 10;
        }
    }

    static int quietInit() {
        return Quiet.value;
    }

    static int twice(int n) {
        return n * 2;
    }

    static String text(Object o) {
        return "text " + o;
    }

    static <E extends Enum<E>> E lookUp(Class<E> type, String name) {
        return Enum.valueOf(type, name);
    }

    public static void main(String[] args) {
        Tasks.start(() -> System.out.println("other ran"));
        System.out.println(twice(21) + " " + quietInit() + " " + initialized);
        System.out.println(text(new Noisy()));
        System.out.println(lookUp(Color.class, "GREEN").ordinal());
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
    }
}

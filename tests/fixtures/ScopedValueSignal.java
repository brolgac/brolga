/** A signal arrives while {@code main} is inside a binding, and the hook runs beside it. */
public class ScopedValueSignal {
    static final ScopedValue<String> KEY = ScopedValue.newInstance();
    static volatile boolean hookBound;
    static volatile boolean mainDone;

    static String describe() {
        return KEY.isBound() ? "bound to " + KEY.get() : "unbound";
    }

    static void hook() {
        System.out.println("hook starts " + describe());
        ScopedValue.where(KEY, "hook's").run(() -> {
            hookBound = true;
            while (!mainDone) {
                Thread.onSpinWait();
            }
            System.out.println("hook still " + describe());
        });
        System.out.println("hook ends " + describe());
    }

    public static void main(String[] args) {
        ScopedValue.where(KEY, "main's").run(() -> {
            // Registered inside the binding, which the hook's thread does not take.
            Runtime.getRuntime().addShutdownHook(new Thread(ScopedValueSignal::hook));
            System.out.println("ready");
            System.out.flush();
            int changed = 0;
            while (!hookBound) {
                if (!"main's".equals(KEY.get())) {
                    changed++;
                }
            }
            System.out.println("main still " + describe() + ", changed " + changed);
        });
        System.out.println("main left " + describe());
        mainDone = true;
    }
}

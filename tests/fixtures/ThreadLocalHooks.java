/**
 * A program that starts no thread: a shutdown hook takes the inheritable values main has when it
 * constructs the hook, through childValue, and starts every other ThreadLocal empty.
 */
public class ThreadLocalHooks {
    static final InheritableThreadLocal<String> inherited = new InheritableThreadLocal<>() {
        @Override
        protected String childValue(String parent) {
            return parent + "+child";
        }

        @Override
        protected String initialValue() {
            return "initial";
        }
    };
    static final ThreadLocal<String> plain = ThreadLocal.withInitial(() -> "plain initial");
    static final InheritableThreadLocal<String> unset = new InheritableThreadLocal<>();

    public static void main(String[] args) {
        inherited.set("at construction");
        plain.set("main's");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("hook " + Thread.currentThread().getName() + " sees "
                    + inherited.get() + ", " + plain.get() + ", " + unset.get());
            plain.set("the hook's");
            String stored = plain.get();
            plain.remove();
            System.out.println("hook's own: " + stored + ", removed: " + plain.get());
            inherited.set("the hook's");
        }));
        inherited.set("after construction");
        System.out.println("main sees " + inherited.get() + ", " + plain.get());
    }
}

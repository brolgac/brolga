/**
 * Values stored before a program's first thread starts, which the threads of the program find
 * where the JVM has them: main keeps its own, and a new thread copies the inheritable ones.
 */
public class ThreadLocalsBeforeStart {
    static final ThreadLocal<String> PLAIN = new ThreadLocal<>();
    static final ThreadLocal<String> SUPPLIED = ThreadLocal.withInitial(() -> "initial");
    static final InheritableThreadLocal<String> INHERITABLE = new InheritableThreadLocal<>() {
        @Override
        protected String childValue(String parent) {
            return parent + "+child";
        }
    };
    static final ThreadLocal<int[]> COUNTED = ThreadLocal.withInitial(() -> new int[1]);

    static void show(String when) {
        System.out.println(when + ": " + PLAIN.get() + ", " + SUPPLIED.get() + ", "
                + INHERITABLE.get() + ", " + ++COUNTED.get()[0]);
    }

    public static void main(String[] args) throws InterruptedException {
        ThreadLocal<String> local = new ThreadLocal<>();
        local.set("local");
        PLAIN.set("plain");
        SUPPLIED.set("set");
        INHERITABLE.set("inherited");
        show("before any thread");

        Thread child = new Thread(() -> {
            show("child");
            System.out.println("child's local: " + local.get());
            PLAIN.set("the child's");
            show("child after set");
        });
        show("after construction");
        child.start();
        child.join();
        show("after the thread");
        System.out.println("main's local: " + local.get());
    }
}

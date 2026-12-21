import java.util.ArrayList;
import java.util.List;

/**
 * Shutdown hooks in programs that end by themselves. `MODE` picks the scenario. No scenario
 * prints from two hooks, whose order the JVM leaves open, except where the driver sorts the lines.
 */
public class ShutdownHooks {
    static final Runtime RUNTIME = Runtime.getRuntime();
    static final ThreadLocal<String> LOCAL = ThreadLocal.withInitial(() -> "initial");
    static final InheritableThreadLocal<String> INHERITED = new InheritableThreadLocal<>();

    public static void main(String[] args) {
        switch (System.getenv("MODE")) {
            case "return" -> {
                hook(() -> System.out.println("hook"));
                System.out.println("main returns");
            }
            case "exit" -> {
                hook(() -> System.out.println("hook"));
                System.out.println("main exits");
                System.exit(7);
            }
            case "runtimeExit" -> {
                hook(() -> System.out.println("hook"));
                RUNTIME.exit(4);
            }
            case "uncaught" -> {
                hook(() -> System.out.println("hook"));
                throw new IllegalStateException("main failed");
            }
            case "halt" -> {
                hook(() -> System.out.println("hook"));
                System.out.println("halting");
                RUNTIME.halt(9);
            }
            case "haltInHook" -> {
                hook(() -> {
                    System.out.println("hook");
                    RUNTIME.halt(11);
                });
                System.exit(7);
            }
            case "api" -> api();
            case "during" -> during();
            case "many" -> many();
            case "throwing" -> hook(() -> {
                throw new IllegalArgumentException("from the hook");
            });
            case "threadLocals" -> threadLocals();
            case "allocating" -> {
                hook(() -> {
                    List<String> kept = new ArrayList<>();
                    for (int i = 0; i < 20_000; i++) {
                        kept.add("item " + i);
                    }
                    System.out.println("hook kept " + kept.size() + " ending " + kept.get(19_999));
                });
                System.exit(0);
            }
            case "deep" -> {
                Thread last = new Thread(new Runnable() {
                    public void run() {
                        System.out.println("hook " + sum(500));
                    }
                });
                RUNTIME.addShutdownHook(last);
                descend();
            }
            case "inInitializer" -> System.out.println(Exiting.VALUE);
            case "exitDeepInHook" -> {
                // The first hook calls `exit` from the bottom of its stack and blocks for good.
                // The second still runs, with a stack of its own, and ends the process.
                hook(ShutdownHooks::exhaust);
                hook(() -> {
                    System.gc();
                    RUNTIME.halt(27);
                });
                System.exit(23);
            }
            default -> throw new AssertionError("unknown mode");
        }
    }

    static Thread hook(Runnable task) {
        Thread thread = new Thread(task);
        RUNTIME.addShutdownHook(thread);
        return thread;
    }

    static void api() {
        System.out.println(Runtime.getRuntime() == RUNTIME);
        Thread first = new Thread(() -> System.out.println("first ran"));
        Thread named = new Thread("named");
        Thread plain = new Thread();
        Thread both = new Thread(() -> System.out.println("removed hook ran"), "both");
        System.out.println(first.getName() + " " + named.getName() + " " + plain.getName() + " " + both.getName());
        System.out.println(RUNTIME.removeShutdownHook(first));
        RUNTIME.addShutdownHook(first);
        try {
            RUNTIME.addShutdownHook(first);
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage());
        }
        RUNTIME.addShutdownHook(both);
        RUNTIME.addShutdownHook(plain);
        System.out.println(RUNTIME.removeShutdownHook(both));
        System.out.println(RUNTIME.removeShutdownHook(both));
        System.out.println(RUNTIME.removeShutdownHook(plain));
        try {
            RUNTIME.addShutdownHook(null);
        } catch (NullPointerException e) {
            System.out.println("add null");
        }
        try {
            RUNTIME.removeShutdownHook(null);
        } catch (NullPointerException e) {
            System.out.println("remove null");
        }
        // A direct call runs the task on the caller, hooked or not.
        first.run();
        plain.run();
    }

    static void during() {
        Thread other = new Thread();
        Thread[] self = new Thread[1];
        self[0] = hook(() -> {
            for (Runnable attempt : new Runnable[] {
                () -> RUNTIME.addShutdownHook(other),
                () -> RUNTIME.removeShutdownHook(other),
                () -> RUNTIME.addShutdownHook(self[0]),
                () -> RUNTIME.removeShutdownHook(self[0]),
                () -> RUNTIME.addShutdownHook(null),
            }) {
                try {
                    attempt.run();
                    System.out.println("allowed");
                } catch (IllegalStateException e) {
                    System.out.println(e.getMessage());
                }
            }
        });
    }

    static void many() {
        for (int i = 0; i < 5; i++) {
            int n = i;
            hook(() -> System.out.println("hook " + n));
        }
        hook(() -> {
            throw new RuntimeException("one hook fails");
        });
        RUNTIME.addShutdownHook(new Thread("subclass") {
            @Override
            public void run() {
                System.out.println("run of " + getName());
            }
        });
        hook(() -> System.out.println("hook after the failing one"));
        System.exit(3);
    }

    static void threadLocals() {
        LOCAL.set("main");
        INHERITED.set("handed down");
        hook(() -> {
            System.out.println("hook reads " + LOCAL.get() + ", " + INHERITED.get());
            LOCAL.set("hook");
            System.out.println("hook reads " + LOCAL.get());
            LOCAL.remove();
            System.out.println("hook reads " + LOCAL.get());
        });
        System.out.println("main reads " + LOCAL.get() + ", " + INHERITED.get());
    }

    /** Recurses until the stack overflows, then exits from 2000 frames above that. */
    static int descend() {
        int below;
        try {
            below = descend();
        } catch (StackOverflowError e) {
            return 0;
        }
        // The JVM can lose its hooks if `exit` itself overflows.
        if (below == 2000) {
            System.exit(5);
        }
        return below + 1;
    }

    static void exhaust() {
        try {
            exhaust();
        } catch (StackOverflowError exhausted) {
            System.exit(25);
        }
    }

    static int sum(int n) {
        return n == 0 ? 0 : n + sum(n - 1);
    }

    /**
     * A hook whose code is outside the class being initialized. On the JVM, one that needs that
     * class waits for the initialization, which waits for the hook.
     */
    static Thread reporter() {
        return new Thread(() -> System.out.println("hook"));
    }

    static class Exiting {
        static final int VALUE;

        static {
            RUNTIME.addShutdownHook(reporter());
            System.exit(6);
            VALUE = 1;
        }
    }
}

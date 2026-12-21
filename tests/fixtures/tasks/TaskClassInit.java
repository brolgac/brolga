import java.util.Arrays;

/**
 * Two tasks request a class while the first initializes it and yields: a direct class, a
 * superclass and an interface with a default method, each once succeeding and once failing. The
 * second requester waits, then sees the initialized class or a NoClassDefFoundError. An Error an
 * initializer throws reaches its owner unchanged, a cycle on one task reads default values, a
 * waiter's objects survive a collection the initializer forces, and each later use of a failed
 * class gets a fresh error with the one recorded cause. Each task records its result, and main
 * prints them in order once all have ended.
 */
public class TaskClassInit {
    static boolean fail = true;

    static class Slow {
        static int value;

        static {
            Tasks.yieldNow();
            Tasks.yieldNow();
            value = 42;
        }
    }

    static class Bad {
        static int value;

        static {
            Tasks.yieldNow();
            if (fail) {
                throw new IllegalStateException("bad");
            }
        }
    }

    static class SlowBase {
        static int base;

        static {
            Tasks.yieldNow();
            base = 5;
        }
    }

    static class SlowDerived extends SlowBase {
        static int derived = base + 1;
    }

    static class BadBase {
        static int base;

        static {
            Tasks.yieldNow();
            if (fail) {
                throw new IllegalStateException("base");
            }
        }
    }

    static class BadDerived extends BadBase {
        static int derived = 1;
    }

    static Object made(String what) {
        Tasks.yieldNow();
        if (what == null) {
            throw new IllegalArgumentException("interface");
        }
        return what;
    }

    interface Greeter {
        Object TOKEN = made("token");

        default String greet() {
            return "hi " + TOKEN;
        }
    }

    static class Polite implements Greeter {
    }

    interface BadGreeter {
        Object TOKEN = made(fail ? null : "token");

        default String greet() {
            return "never";
        }
    }

    static class Rude implements BadGreeter {
    }

    static class Holder {
        static final AssertionError ERROR = new AssertionError("mine");
    }

    static class Erring {
        static int value;

        static {
            Tasks.yieldNow();
            if (fail) {
                throw Holder.ERROR;
            }
        }
    }

    static class Collecting {
        static int value;

        static {
            Tasks.yieldNow();
            System.gc();
            int[][] filler = new int[300][];
            for (int i = 0; i < filler.length; i++) {
                filler[i] = new int[256];
                Arrays.fill(filler[i], 9);
            }
            System.gc();
            value = filler.length;
        }
    }

    static class Ping {
        static int a = Pong.b + 1;
    }

    static class Pong {
        static int b = Ping.a + 1;
    }

    interface Request {
        String run();
    }

    static String outcome(Request request) {
        try {
            return request.run();
        } catch (NoClassDefFoundError e) {
            Throwable cause = e.getCause();
            return e.getMessage() + " <- " + (cause == null ? null : cause.getClass().getName());
        } catch (ExceptionInInitializerError e) {
            return "ExceptionInInitializerError <- " + e.getCause();
        } catch (Throwable t) {
            return t.toString();
        }
    }

    static String[] results = new String[16];
    static int next;

    /** Starts two tasks that make one request each; results go to two slots in order. */
    static void pair(Request first, Request second) {
        int at = next;
        next += 2;
        Tasks.start(() -> results[at] = outcome(first));
        Tasks.start(() -> results[at + 1] = outcome(second));
    }

    public static void main(String[] args) {
        pair(() -> "direct " + Slow.value, () -> "direct " + Slow.value);
        pair(() -> "failing " + Bad.value, () -> "failing " + Bad.value);
        pair(() -> "derived " + SlowDerived.derived, () -> "base " + SlowBase.base);
        pair(() -> "derived " + BadDerived.derived, () -> "base " + BadBase.base);
        pair(() -> new Polite().greet(), () -> "token " + Greeter.TOKEN);
        pair(() -> new Rude().greet(), () -> "token " + BadGreeter.TOKEN);
        pair(() -> {
            try {
                return "erring " + Erring.value;
            } catch (AssertionError e) {
                return "same error " + (e == Holder.ERROR);
            }
        }, () -> "erring " + Erring.value);
        pair(() -> "collected " + Collecting.value, () -> {
            int[] mine = new int[256];
            Arrays.fill(mine, 3);
            int value = Collecting.value;
            return "kept " + Arrays.stream(mine).sum() + " after " + value;
        });
        Tasks.start(() -> System.out.println("cycle " + Ping.a + " " + Pong.b));
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
        for (int i = 0; i < next; i++) {
            System.out.println(results[i]);
        }
        Throwable[] later = new Throwable[2];
        for (int i = 0; i < later.length; i++) {
            try {
                System.out.println(Bad.value);
            } catch (NoClassDefFoundError e) {
                later[i] = e;
            }
        }
        System.out.println("fresh " + (later[0] != later[1]) + ", one cause "
                + (later[0].getCause() == later[1].getCause()));
        System.out.println(outcome(() -> "derived again " + BadDerived.derived));
    }
}

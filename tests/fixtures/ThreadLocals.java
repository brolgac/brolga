import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * ThreadLocal and InheritableThreadLocal on the main thread: initial values, set, remove, and an
 * initialValue that throws. An implicit NullPointerException prints without its message.
 */
public class ThreadLocals {
    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            System.out.println(label + ": " + step.run());
        } catch (Exception e) {
            boolean implicit = e instanceof NullPointerException && (e.getMessage() == null || e.getMessage().startsWith("Cannot "));
            System.out.println(label + ": " + e.getClass().getName() + (implicit ? "" : ": " + e.getMessage()));
        }
    }

    static final List<String> log = new ArrayList<>();

    static class Counting extends ThreadLocal<Integer> {
        int calls;

        @Override
        protected Integer initialValue() {
            calls++;
            log.add("initialValue " + calls);
            return calls * 10;
        }
    }

    static class Failing extends ThreadLocal<String> {
        int calls;

        @Override
        protected String initialValue() {
            calls++;
            if (calls == 1) {
                throw new IllegalStateException("first call fails");
            }
            return "second";
        }
    }

    static class Child extends InheritableThreadLocal<StringBuilder> {
        @Override
        protected StringBuilder childValue(StringBuilder parent) {
            return new StringBuilder("child of " + parent);
        }

        StringBuilder callChildValue(StringBuilder parent) {
            return childValue(parent);
        }
    }

    static final ThreadLocal<int[]> COUNTER = ThreadLocal.withInitial(() -> new int[1]);

    static int next() {
        return ++COUNTER.get()[0];
    }

    public static void main(String[] args) {
        show("plain", () -> {
            ThreadLocal<String> t = new ThreadLocal<>();
            String first = t.get();
            t.set("x");
            String second = t.get();
            t.remove();
            return first + " " + second + " " + t.get();
        });
        show("counting", () -> {
            Counting t = new Counting();
            Integer a = t.get();
            Integer b = t.get();
            t.set(99);
            Integer c = t.get();
            t.remove();
            Integer d = t.get();
            t.remove();
            t.remove();
            Integer e = t.get();
            return a + " " + b + " " + c + " " + d + " " + e + " calls=" + t.calls + " " + log;
        });
        show("set before get", () -> {
            Counting t = new Counting();
            t.set(5);
            return t.get() + " calls=" + t.calls;
        });
        show("set null", () -> {
            Counting t = new Counting();
            t.set(null);
            return t.get() + " calls=" + t.calls;
        });
        show("remove before get", () -> {
            Counting t = new Counting();
            t.remove();
            return t.get() + " calls=" + t.calls;
        });
        show("failing first", () -> new Failing().get());
        show("failing retried", () -> {
            Failing t = new Failing();
            try {
                t.get();
            } catch (IllegalStateException e) {
                // the value stays unset, so the next get asks again
            }
            return t.get() + " calls=" + t.calls;
        });
        show("withInitial", () -> {
            int[] supplied = {0};
            ThreadLocal<String> t = ThreadLocal.withInitial(() -> "made " + (++supplied[0]));
            String a = t.get();
            String b = t.get();
            t.remove();
            return a + " " + b + " " + t.get() + " supplied=" + supplied[0];
        });
        show("withInitial null result", () -> {
            int[] supplied = {0};
            ThreadLocal<Object> t = ThreadLocal.withInitial(() -> {
                supplied[0]++;
                return null;
            });
            return t.get() + " " + t.get() + " supplied=" + supplied[0];
        });
        show("withInitial null supplier", () -> ThreadLocal.withInitial((Supplier<String>) null) != null);
        show("withInitial throwing supplier", () -> ThreadLocal.withInitial(() -> {
            throw new UnsupportedOperationException("no value");
        }).get());
        show("static counter", () -> next() + " " + next() + " " + next());
        show("independent", () -> {
            ThreadLocal<String> a = new ThreadLocal<>();
            ThreadLocal<String> b = ThreadLocal.withInitial(() -> "b0");
            a.set("a1");
            b.set("b1");
            a.remove();
            return a.get() + " " + b.get();
        });
        show("inheritable", () -> {
            InheritableThreadLocal<String> t = new InheritableThreadLocal<>();
            String first = t.get();
            t.set("v");
            String second = t.get();
            t.remove();
            return first + " " + second + " " + t.get();
        });
        show("inheritable childValue", () -> {
            Child t = new Child();
            t.set(new StringBuilder("p"));
            return t.get() + " / " + t.callChildValue(t.get());
        });
        show("inheritable default childValue", () -> {
            class Exposed extends InheritableThreadLocal<String> {
                String child(String parent) {
                    return childValue(parent);
                }
            }
            return new Exposed().child("same");
        });
        show("inheritable is ThreadLocal", () -> {
            ThreadLocal<Integer> t = new InheritableThreadLocal<>() {
                @Override
                protected Integer initialValue() {
                    return 7;
                }
            };
            return t.get() + " " + (t instanceof InheritableThreadLocal);
        });
    }
}

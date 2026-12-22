import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.function.Supplier;

/** Scoped values on one thread: binding, rebinding, leaving a binding and misuse. */
public class ScopedValueBindings {
    static final ScopedValue<String> KEY = ScopedValue.newInstance();
    static final ScopedValue<String> OTHER = ScopedValue.newInstance();
    static final ScopedValue<Integer> DEPTH = ScopedValue.newInstance();
    static int restoredAtTheLimit;
    static int wrongAtTheLimit;

    interface Body {
        void run() throws Throwable;
    }

    static final class Lazy {
        static {
            System.out.println("initialized while " + describe(KEY));
        }

        static void touch() {
        }
    }

    static String describe(ScopedValue<String> key) {
        return key.isBound() ? "bound to " + key.get() : "unbound";
    }

    static void show(String label) {
        System.out.println(label + ": " + describe(KEY) + ", other " + describe(OTHER));
    }

    static void attempt(String label, Body body) {
        try {
            body.run();
            System.out.println(label + ": returned");
        } catch (NoSuchElementException | IOException | AssertionError e) {
            System.out.println(label + ": " + e.getClass().getName() + ": " + e.getMessage());
        } catch (Throwable t) {
            System.out.println(label + ": " + t.getClass().getName());
        }
    }

    static void unbound() {
        show("start");
        attempt("get", () -> KEY.get());
        attempt("orElse value", () -> System.out.println(KEY.orElse("fallback")));
        attempt("orElse null", () -> System.out.println(KEY.orElse(null)));
        attempt("orElseThrow", () -> KEY.orElseThrow(() -> new IOException("mine")));
        attempt("orElseThrow null supplier", () -> KEY.orElseThrow(null));
        attempt("orElseThrow supplier of null", () -> KEY.orElseThrow(() -> null));
    }

    static void bound() {
        ScopedValue.where(KEY, "x").run(() -> {
            attempt("get", () -> System.out.println(KEY.get()));
            attempt("orElse value", () -> System.out.println(KEY.orElse("fallback")));
            attempt("orElse null", () -> System.out.println(KEY.orElse(null)));
            Supplier<IOException> unused = () -> {
                System.out.println("supplier called");
                return new IOException("unused");
            };
            attempt("orElseThrow", () -> System.out.println(KEY.orElseThrow(unused)));
            attempt("orElseThrow null supplier", () -> KEY.orElseThrow(null));
        });
        ScopedValue.where(KEY, null).run(() -> {
            show("bound to null");
            attempt("get null", () -> System.out.println(KEY.get()));
            attempt("orElse over null", () -> System.out.println(KEY.orElse("fallback")));
            attempt("orElseThrow over null", () -> System.out.println(
                    KEY.orElseThrow(() -> new IOException("unused"))));
        });
    }

    static void nesting() {
        ScopedValue.where(KEY, "outer").run(() -> {
            show("outer");
            ScopedValue.where(OTHER, "second").run(() -> {
                show("two keys");
                ScopedValue.where(KEY, "inner").run(() -> show("rebound"));
                show("rebound left");
                ScopedValue.where(KEY, null).run(() -> show("rebound to null"));
                show("null left");
            });
            show("second left");
        });
        show("outer left");
    }

    static void carriers() {
        var first = ScopedValue.where(KEY, "1");
        var second = first.where(KEY, "2");
        var third = second.where(OTHER, "o").where(KEY, "3");
        System.out.println(first.get(KEY) + second.get(KEY) + third.get(KEY) + third.get(OTHER));
        third.run(() -> show("same key twice"));
        show("carrier left");
        first.run(() -> show("kept, first run"));
        first.run(() -> show("kept, second run"));
        first.run(() -> first.run(() -> show("kept, run inside itself")));
        show("carriers left");
        attempt("absent from carrier", () -> first.get(OTHER));
        attempt("null held by carrier",
                () -> System.out.println(ScopedValue.where(KEY, null).get(KEY)));
        ScopedValue.where(KEY, "thread's").run(
                () -> System.out.println(first.get(KEY) + " beside " + KEY.get()));
    }

    static void nulls() {
        var carrier = ScopedValue.where(KEY, "x");
        attempt("where null key", () -> ScopedValue.where(null, "x"));
        attempt("carrier where null key", () -> carrier.where(null, "x"));
        attempt("carrier get null", () -> carrier.get(null));
        attempt("run null", () -> carrier.run(null));
        attempt("call null", () -> carrier.call(null));
        show("after nulls");
    }

    static void calls() throws Exception {
        String result = ScopedValue.where(KEY, "called").call(() -> KEY.get() + "!");
        System.out.println(result);
        Object nothing = ScopedValue.where(KEY, "called").call(() -> null);
        System.out.println(nothing);
        ScopedValue.CallableOp<Integer, RuntimeException> length = () -> KEY.get().length();
        System.out.println(ScopedValue.where(KEY, "seven!!").call(length));
        try {
            ScopedValue.where(KEY, "failing").call(() -> {
                throw new IOException(KEY.get());
            });
        } catch (IOException e) {
            System.out.println("caught " + e.getMessage());
        }
        show("after a checked exception");
    }

    /** Leaves a {@code call} each way inside a binding, and shows what is bound right after. */
    static void callsInsideBinding() {
        ScopedValue.where(KEY, "outer").run(() -> {
            var inner = ScopedValue.where(KEY, "inner").where(OTHER, "second");
            attempt("call returning", () -> inner.call(() -> {
                show("inside a call");
                return null;
            }));
            show("after a returning call");
            attempt("call throwing checked", () -> inner.call(() -> {
                throw new IOException(KEY.get() + OTHER.get());
            }));
            show("after a checked exception from a call");
            attempt("call throwing an error", () -> inner.call(() -> {
                throw new AssertionError(KEY.get() + OTHER.get());
            }));
            show("after an error from a call");
        });
    }

    static void abrupt() {
        ScopedValue.where(KEY, "kept").run(() -> {
            RuntimeException thrown = new IllegalStateException("the same");
            try {
                ScopedValue.where(KEY, "thrown from").run(() -> {
                    throw thrown;
                });
            } catch (IllegalStateException e) {
                System.out.println("same object " + (e == thrown));
            }
            show("after an exception");
            attempt("error", () -> ScopedValue.where(KEY, "erring").run(() -> {
                throw new AssertionError(KEY.get());
            }));
            show("after an error");
            attempt("null dereference", () -> ScopedValue.where(KEY, "faulting").run(() -> {
                Object nothing = null;
                nothing.hashCode();
            }));
            show("after a fault");
            attempt("through two bindings", () -> ScopedValue.where(KEY, "a").run(
                    () -> ScopedValue.where(OTHER, "b").run(() -> {
                        throw new AssertionError(KEY.get() + OTHER.get());
                    })));
            show("after unwinding two");
        });
        show("abrupt left");
    }

    /** Overflows with one more binding at each level, and checks each binding left behind. */
    static void dive(int level) {
        try {
            ScopedValue.where(DEPTH, level).run(() -> dive(level + 1));
        } catch (StackOverflowError e) {
            if (DEPTH.get() == level - 1) {
                restoredAtTheLimit++;
            } else {
                wrongAtTheLimit++;
            }
        }
    }

    static void recurse(int level) {
        recurse(level + 1);
    }

    static void overflows() {
        ScopedValue.where(DEPTH, -1).run(() -> {
            dive(0);
            System.out.println("outermost " + DEPTH.get());
        });
        System.out.println("restored " + (restoredAtTheLimit > 0) + ", wrong " + wrongAtTheLimit);
        System.out.println("depth bound " + DEPTH.isBound());
        ScopedValue.where(KEY, "beneath").run(() -> {
            try {
                ScopedValue.where(KEY, "overflowing").run(() -> recurse(0));
            } catch (StackOverflowError e) {
                show("after an overflow");
            }
        });
        show("overflows left");
    }

    public static void main(String[] args) throws Exception {
        unbound();
        bound();
        nesting();
        carriers();
        nulls();
        calls();
        callsInsideBinding();
        abrupt();
        ScopedValue.where(KEY, "initializing").run(Lazy::touch);
        overflows();
        ScopedValue<String> fresh = ScopedValue.newInstance();
        System.out.println(fresh.equals(fresh) + " " + fresh.equals(ScopedValue.newInstance()));
        System.out.println(fresh.hashCode() == fresh.hashCode());
    }
}

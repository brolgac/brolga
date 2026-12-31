// The parameters that `runtime-checks` tests on entry. Each comment `check…:…` stands where
// the check comes: the test replaces it with calls of `Objects.requireNonNull`, on the same
// line, and the JVM's output of that program is what this one must print with the setting.
// `check-super` adds the `super()` that `javac` would add after the calls, and `check-compact`
// puts them in the compact constructor of the record it names, which has none of its own here.

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public class ArgumentChecks {
    static final List<String> log = new ArrayList<>();

    static void say(String text) {
        /*check:text*/ System.out.println(text);
    }

    /** The message and the frames, without the ones of `Objects` that only the JVM's has. */
    static void attempt(String what, Runnable call) {
        /*check:what,call*/ try {
            call.run();
            say(what + ": returned");
        } catch (RuntimeException | Error e) {
            say(what + ": " + e.getClass().getName() + ": " + e.getMessage());
            var shown = 0;
            for (var frame : e.getStackTrace()) {
                if (frame.getClassName().startsWith("java.")) {
                    continue;
                }
                if (shown++ == 1) {
                    break;
                }
                say("    at " + frame.getClassName() + "." + frame.getMethodName()
                        + ":" + frame.getLineNumber());
            }
        }
    }

    static void two(String first, int between, long wide, String second) {
        /*check:first,second*/ say(first + between + wide + second);
    }

    static void varargs(String... parts) {
        /*check:parts*/ say("parts " + parts.length);
    }

    static void arrays(@Nullable String[] elements, String @Nullable [] array) {
        /*check:elements*/ say("arrays " + elements.length + (array == null));
    }

    static <T> void bounded(T value) {
        /*check:value*/ say("bounded " + value);
    }

    static <T extends @Nullable Object> void unbounded(T value) {
        say("unbounded " + value);
    }

    static void nullable(@Nullable String value) {
        say("nullable " + value);
    }

    @NullUnmarked
    static void unmarked(String value, @NonNull String declared) {
        say("unmarked " + value + declared);
    }

    // What the author tests first gets no check.
    static void thrown(String name) {
        if (name == null) {
            throw new IllegalArgumentException("thrown: no name");
        }
        say("thrown " + name);
    }

    static void either(String a, String b) {
        if (a == null || b == null) {
            throw new IllegalStateException("either");
        }
        say("either " + a + b);
    }

    static void ifEmpty(String name) {
        if (name == null || name.isEmpty()) {
            throw new IllegalStateException("empty");
        }
        say("ifEmpty " + name);
    }

    // Throws where the value is there, so this is not its test.
    static void unless(String name) {
        /*check:name*/ if (name != null) {
            throw new IllegalStateException("unless");
        }
        throw new IllegalStateException("unreachable with the check");
    }

    // Both conditions must hold, so a null name gets past the throw.
    static void both(String name, int count) {
        /*check:name*/ if (name == null && count > 0) {
            throw new IllegalStateException("both");
        }
        say("both " + name);
    }

    static void required(String a, String b, String c) {
        Objects.requireNonNull(c);
        Objects.requireNonNull(b, "b is needed");
        Objects.requireNonNull(a, () -> "a is needed for " + b);
        say("required " + a + b + c);
    }

    static void helped(String name) {
        notNull(name);
        say("helped " + name);
    }

    static void notNull(@Nullable Object value) {
        if (value == null) {
            throw new IllegalStateException("notNull");
        }
    }

    // The helper does more than test, so it isn't the method's test.
    static void helpedAndMore(String name) {
        /*check:name*/ noisy(name);
        say("helpedAndMore " + name);
    }

    private static void noisy(@Nullable Object value) {
        Objects.requireNonNull(value, "noisy");
        say("noisy");
    }

    static void chained(String name) {
        twice(name, "chained");
        say("chained " + name);
    }

    private static void twice(@Nullable Object value, String why) {
        notNull(value);
    }

    static void reassigned(String name) {
        name = Objects.requireNonNull(name, "reassigned");
        say("reassigned " + name);
    }

    // The test comes after something else, so the check comes first.
    static void late(String name) {
        /*check:name*/ say("late");
        Objects.requireNonNull(name, "late test");
    }

    static void inTry(String name) {
        /*check:name*/ try { Objects.requireNonNull(name, "in try");
        } catch (NullPointerException e) {
            say("caught " + e.getMessage());
        }
    }

    static void returns(String name) {
        /*check:name*/ if (name == null) {
            return;
        }
        say("returns " + name);
    }

    static void ownHandler(String name) {
        /*check:name*/ try { say("ownHandler " + name.length());
        } catch (NullPointerException e) {
            say("caught inside");
        }
    }

    static void loop(String name) {
        /*check:name*/ do { say("loop " + name);
        } while (log.add(name) && log.size() % 3 != 0);
    }

    static class Base {
        Base() {
            say("Base()");
        }

        Base(int ignored) {
            say("Base(int)");
        }
    }

    static class Child extends Base {
        Child(String name) {
            /*check:name*/ super(1);
            say("Child " + name);
        }

        Child(String name, int delegate) {
            /*check:name*/ this(name);
        }
    }

    // `super()` of this class does something, so the author's test isn't the first thing.
    static class After extends Base {
        After(String name) {
            /*check:name*/ super();
            Objects.requireNonNull(name, "after super");
        }
    }

    static class Plain {
        final String name;
        final List<String> items = new ArrayList<>();
        int count = 3;

        Plain(String name) { /*check-super:name*/
            this.name = name;
        }
    }

    static class Kept {
        final String name;
        final String other;
        final List<String> items = new ArrayList<>();
        int count = 3;

        Kept(String name, String other) {
            this.name = Objects.requireNonNull(name);
            this.other = Objects.requireNonNull(other, "other");
        }
    }

    record Pair(String left, @Nullable String right) {/*check-compact(Pair):left*/}

    record Compact(String name) {
        Compact {
            Objects.requireNonNull(name, "compact");
        }
    }

    record Replaced(String name) {
        Replaced {
            name = Objects.requireNonNull(name);
        }
    }

    enum Color {
        RED("r");

        final String code;

        Color(String code) {
            /*check:code*/ this.code = code;
        }
    }

    /** Its only constant can't be made, so the class fails to initialize. */
    @NullUnmarked
    enum Broken {
        ONE(null);

        @NullMarked
        Broken(String code) { /*check:code*/
            say("broken " + code);
        }
    }

    interface Greeter {
        default void greet(String name) {
            /*check:name*/ say("greet " + name);
            hidden(name);
        }

        default void pass(@Nullable String name) {
            hidden(name);
        }

        private void hidden(String name) {
            /*check:name*/ say("hidden " + name);
        }
    }

    abstract static class Shape<T> {
        abstract void take(T value);
    }

    static class Text extends Shape<String> {
        @Override
        void take(String value) {
            /*check:value*/ say("take " + value);
        }
    }

    static class Value {
        @Override
        public boolean equals(Object other) {
            return other instanceof Value;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }

    static class Locked {
        synchronized void use(String name) {
            /*check:name*/ say("use " + name);
        }

        static synchronized void all(String name) {
            /*check:name*/ say("all " + name);
        }
    }

    static class Lazy {
        static {
            say("Lazy initializes");
        }

        static void use(String name) {
            /*check:name*/ say("lazy " + name);
        }
    }

    static class ByReference {
        static {
            say("ByReference initializes");
        }

        static void use(String name) {
            /*check:name*/ say("reference " + name);
        }
    }

    class Inner {
        Inner(String name) { /*check:name*/ super();
            say("Inner " + name);
        }
    }

    static void anonymous(String captured) {
        /*check:captured*/ new Object() {
            void show(String own) {
                /*check:own*/ say("anonymous " + captured + own);
            }
        }.show(maybe());
    }

    static void local(String captured) {
        class Local {
            Local(String own) { /*check:own*/ super();
                say("local " + captured + own);
            }
        }
        /*check:captured*/ new Local("x");
        new Local(maybe());
    }

    static Consumer<String> declaredLambda() {
        return (@NonNull String s) -> {
            /*check:s*/ say("lambda " + s);
        };
    }

    /** Null every time, without the declaration saying so. */
    @NullUnmarked
    static String maybe() {
        return null;
    }

    @NullUnmarked
    static void run() {
        String none = null;
        attempt("two first", () -> two(none, 1, 2L, none));
        attempt("two second", () -> two("a", 1, 2L, none));
        attempt("two fine", () -> two("a", 1, 2L, "b"));
        attempt("varargs", () -> varargs((String[]) null));
        attempt("varargs element", () -> varargs(none, none));
        attempt("arrays", () -> arrays(null, null));
        attempt("bounded", () -> bounded(null));
        attempt("unbounded", () -> unbounded(null));
        attempt("nullable", () -> nullable(null));
        attempt("unmarked", () -> unmarked(null, null));
        attempt("thrown", () -> thrown(none));
        attempt("either", () -> either("a", none));
        attempt("ifEmpty", () -> ifEmpty(none));
        attempt("unless", () -> unless(none));
        attempt("both", () -> both(none, 0));
        attempt("required c", () -> required(none, none, none));
        attempt("required b", () -> required(none, none, "c"));
        attempt("required a", () -> required(none, "b", "c"));
        attempt("helped", () -> helped(none));
        attempt("helpedAndMore", () -> helpedAndMore(none));
        attempt("chained", () -> chained(none));
        attempt("reassigned", () -> reassigned(none));
        attempt("late", () -> late(none));
        attempt("inTry", () -> inTry(none));
        attempt("returns", () -> returns(none));
        attempt("ownHandler", () -> ownHandler(none));
        attempt("loop", () -> loop(none));
        attempt("loop fine", () -> loop("x"));
        attempt("Child", () -> new Child(none));
        attempt("Child delegating", () -> new Child(none, 1));
        attempt("Child fine", () -> new Child("c", 1));
        attempt("After", () -> new After(none));
        attempt("Plain", () -> new Plain(none));
        attempt("Kept name", () -> new Kept(none, none));
        attempt("Kept other", () -> new Kept("n", none));
        attempt("Pair", () -> new Pair(none, none));
        attempt("Pair right", () -> say(new Pair("l", none).toString()));
        attempt("Pair equals", () -> say("" + new Pair("l", none).equals(null)));
        attempt("Compact", () -> new Compact(none));
        attempt("Replaced", () -> new Replaced(none));
        attempt("Color", () -> say(Color.RED.code));
        attempt("valueOf", () -> Color.valueOf(none));
        attempt("Broken", () -> {
            try {
                say(Broken.ONE.toString());
            } catch (ExceptionInInitializerError e) {
                throw (NullPointerException) e.getCause();
            }
        });
        attempt("greet", () -> new Greeter() {}.greet(none));
        attempt("greet fine", () -> new Greeter() {}.greet("g"));
        attempt("private", () -> new Greeter() {}.pass(none));
        attempt("take", () -> new Text().take("t"));
        @SuppressWarnings("unchecked")
        Shape<Object> shape = (Shape<Object>) (Shape<?>) new Text();
        attempt("bridge", () -> shape.take(null));
        attempt("equals", () -> say("" + new Value().equals(null)));
        attempt("contains", () -> say("" + List.of(new Value()).contains(new Value())));
        attempt("use", () -> new Locked().use(none));
        attempt("all", () -> Locked.all(none));
        attempt("Lazy", () -> Lazy.use(none));
        Consumer<String> reference = ByReference::use;
        attempt("reference", () -> reference.accept(none));
        attempt("Inner", () -> new ArgumentChecks().new Inner(none));
        attempt("anonymous captured", () -> anonymous(none));
        attempt("anonymous own", () -> anonymous("c"));
        attempt("local captured", () -> local(none));
        attempt("local own", () -> local("c"));
        attempt("lambda", () -> declaredLambda().accept(none));
        Consumer<String> unjudged = (@NonNull String s) -> say("unmarked lambda " + s);
        attempt("unmarked lambda", () -> unjudged.accept(none));
        Consumer<String> plain = s -> say("plain lambda " + s);
        attempt("plain lambda", () -> plain.accept(none));
        BiConsumer<Text, String> unbound = Text::take;
        attempt("unbound reference", () -> unbound.accept(new Text(), none));
        attempt("handle", () -> {
            try {
                MethodHandle handle = MethodHandles.lookup().findStatic(ArgumentChecks.class,
                        "late", MethodType.methodType(void.class, String.class));
                handle.invokeExact((String) null);
            } catch (RuntimeException e) {
                throw e;
            } catch (Throwable t) {
                throw new AssertionError(t);
            }
        });
    }

    public static void main(String[] args) {
        /*check:args*/ run();
        attempt("main", () -> main(maybeArgs()));
    }

    @NullUnmarked
    static String[] maybeArgs() {
        return null;
    }
}

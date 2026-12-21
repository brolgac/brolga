import java.util.function.Function;

/**
 * The {@code toString} methods that only setting a cause reaches: through a constructor, through
 * {@code initCause} and its "Can't overwrite cause" message, called directly, through an
 * interface and through method references. Nothing here prints a cause, so each override stays
 * in the program only through those calls. A raw-typed lambda cannot pass anything but a
 * {@code Throwable} as a cause.
 */
public class ReachCauseToString {
    static class FromConstructor extends Exception {
        @Override
        public String toString() {
            return "from a constructor";
        }
    }

    static class FromInitCause extends Exception {
        @Override
        public String toString() {
            return "from initCause";
        }
    }

    static class FromSecondInitCause extends Exception {
        @Override
        public String toString() {
            return "from a second initCause";
        }
    }

    static class FromReference extends Error {
        @Override
        public String toString() {
            return "from a constructor reference";
        }
    }

    interface Causable {
        Throwable initCause(Throwable cause);
    }

    static class Wrapper extends RuntimeException implements Causable {
    }

    static void overwrite(Causable target, Throwable cause) {
        try {
            target.initCause(cause);
        } catch (IllegalStateException e) {
            System.out.println(e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    static void misuse(Function<?, ?> function) {
        try {
            ((Function<Object, Object>) function).apply("not a Throwable");
            System.out.println("accepted");
        } catch (ClassCastException e) {
            System.out.println("refused");
        }
    }

    public static void main(String[] args) {
        System.out.println(new RuntimeException(new FromConstructor()).getMessage());

        Wrapper wrapper = new Wrapper();
        wrapper.initCause(new FromInitCause());
        overwrite(wrapper, new FromSecondInitCause());

        Function<Throwable, RuntimeException> wrap = RuntimeException::new;
        System.out.println(wrap.apply(new FromReference()).getMessage());

        Function<Throwable, Throwable> init = new Exception()::initCause;
        misuse(wrap);
        misuse(init);
    }
}

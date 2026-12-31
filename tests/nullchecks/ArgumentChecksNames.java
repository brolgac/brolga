// The exception's message is the parameter's name where the class file has it, from `javac -g`
// or `-parameters`, and its position in the source where it doesn't. A comment `check:name=2`
// marks a test of `name`, the second parameter that the source declares.

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public class ArgumentChecksNames {
    static void say(String text) {
        /*check:text=1*/ System.out.println(text);
    }

    static void first(String name) {
        /*check:name=1*/ say(name);
    }

    static void later(long wide, @Nullable String maybe, String name) {
        /*check:name=3*/ say(name + maybe + wide);
    }

    void instance(double wide, String name) {
        /*check:name=2*/ say(name + wide);
    }

    class Inner {
        Inner(int number, String name) { /*check:name=2*/ super();
            say(name + number);
        }
    }

    enum Color {
        RED("r", "s");

        Color(String code, String other) {
            /*check:code=1,other=2*/ say(code + other);
        }
    }

    /** The hidden name and number of a constant aren't counted. */
    @NullUnmarked
    enum Broken {
        ONE("r", null);

        @NullMarked
        Broken(String code, String other) {
            /*check:code=1,other=2*/ say(code + other);
        }
    }

    @NullUnmarked
    static void attempt(Runnable call) {
        try {
            call.run();
        } catch (NullPointerException e) {
            say(e.getMessage());
        }
    }

    @NullUnmarked
    static void run() {
        attempt(() -> first(null));
        attempt(() -> later(1, null, null));
        attempt(() -> new ArgumentChecksNames().instance(1, null));
        attempt(() -> new ArgumentChecksNames().new Inner(1, null));
        say(Color.RED.toString());
        try {
            say(Broken.ONE.toString());
        } catch (ExceptionInInitializerError e) {
            say(e.getCause().getMessage());
        }
    }

    public static void main(String[] args) {
        /*check:args=1*/ run();
    }
}

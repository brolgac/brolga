import java.util.Objects;

// The message of a NullPointerException the program did not write, beside ones it did.
public class ImplicitNpeMessage {
    static class Node {
        int value;
    }

    // Static fields, so that a message naming one does not depend on javac's debug flags.
    static String text;
    static Node node;
    static int[] numbers;
    static Integer boxed;
    static Object lock;
    static RuntimeException failure;

    static void say(String name, Runnable action) {
        try {
            action.run();
            System.out.println(name + ": no exception");
        } catch (NullPointerException e) {
            // Brackets tell a message that reads "null" from no message.
            String message = e.getMessage();
            System.out.println(name + ": " + (message == null ? "<null>" : "[" + message + "]"));
        }
    }

    public static void main(String[] args) {
        say("invoke", () -> System.out.println(text.length()));
        say("field read", () -> System.out.println(node.value));
        say("field write", () -> node.value = 1);
        say("array load", () -> System.out.println(numbers[0]));
        say("array store", () -> numbers[0] = 1);
        say("array length", () -> System.out.println(numbers.length));
        say("unboxing", () -> System.out.println(boxed + 1));
        say("synchronized", () -> {
            synchronized (lock) {
                System.out.println();
            }
        });
        say("throw", () -> {
            throw failure;
        });
        // Messages the program or the library chose.
        say("explicit", () -> {
            throw new NullPointerException("own text");
        });
        say("explicit none", () -> {
            throw new NullPointerException();
        });
        say("requireNonNull", () -> Objects.requireNonNull(null, "named"));
    }
}

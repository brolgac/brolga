import java.io.IOException;
import java.util.*;

/** Optional.orElseThrow with a supplier: which exception comes out, and when the supplier runs. */
public class OptionalOrElseThrow {
    static int calls;

    static void run(String label, Optional<String> o, java.util.function.Supplier<? extends RuntimeException> s) {
        calls = 0;
        try {
            System.out.println(label + ": " + o.orElseThrow(() -> { calls++; return s == null ? null : s.get(); }) + " calls=" + calls);
        } catch (RuntimeException e) {
            String message = e instanceof NullPointerException ? "" : " " + e.getMessage();
            System.out.println(label + ": " + e.getClass().getSimpleName() + message + " calls=" + calls);
        }
    }

    public static void main(String[] args) throws Exception {
        run("present", Optional.of("v"), IllegalStateException::new);
        run("empty", Optional.empty(), () -> new IllegalStateException("none"));
        run("empty, supplier gives null", Optional.empty(), null);
        System.out.println("present, null supplier: " + Optional.of("w").orElseThrow((java.util.function.Supplier<RuntimeException>) null));
        try {
            Optional.empty().orElseThrow((java.util.function.Supplier<RuntimeException>) null);
        } catch (NullPointerException e) {
            System.out.println("empty, null supplier: NullPointerException");
        }
        try {
            Optional.<String>empty().orElseThrow(() -> new IOException("checked"));
        } catch (IOException e) {
            System.out.println("checked: " + e.getMessage());
        }
        try {
            Optional.ofNullable((String) null).map(String::length).orElseThrow(NoSuchElementException::new);
        } catch (NoSuchElementException e) {
            System.out.println("method reference: " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
    }
}

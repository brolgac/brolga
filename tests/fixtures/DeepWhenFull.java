import java.util.*;

/** Fills the address space the driver allows, keeps it full, and recurses to the stack limit. */
public class DeepWhenFull {
    static int depth;

    static int down(int n) {
        depth = n;
        return down(n + 1) + 1;
    }

    static void recurse(String when) {
        try {
            down(0);
        } catch (StackOverflowError e) {
            System.out.println(when + ": StackOverflowError, deep " + (depth > 1000));
        }
    }

    public static void main(String[] a) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook 1")));
        if (a.length > 0) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook 2")));
        }
        List<byte[]> kept = new ArrayList<>(1 << 20);
        for (int size = 1 << 20; size >= 1 << 10; size >>= 2) {
            try {
                while (true) {
                    kept.add(new byte[size]);
                }
            } catch (OutOfMemoryError e) {
                // Smaller arrays fill what is left.
            }
        }
        // Room for the strings and the error below.
        for (int i = 0; i < 20; i++) {
            kept.remove(kept.size() - 1);
        }
        System.out.println("full " + (kept.size() > 10));
        recurse("full");
        System.out.println("kept " + (kept.size() > 10));
    }
}

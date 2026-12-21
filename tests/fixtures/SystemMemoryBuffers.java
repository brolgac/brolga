import java.util.ArrayList;
import java.util.List;

// The runtime's own buffer-taking work, under an address space limit and no maximum heap. Each
// phase runs until the allocation that fails, which is a buffer's or the heap's, and throws
// OutOfMemoryError as the JVM does. Interning comes first. The runtime keeps every interned
// string, so the later phases start with no memory to spare and the system allocator refuses
// their buffers as often as it refuses the heap.
public class SystemMemoryBuffers {
    static Object keep;
    static int phases;

    static void phase(String name, Runnable work) {
        try {
            work.run();
            System.out.println(name + ": finished without running out");
        } catch (OutOfMemoryError e) {
            keep = null;
            System.out.println(name + ": " + e.getMessage());
        }
        phases++;
        // The heap is usable again after each phase.
        byte[] probe = new byte[1 << 12];
        System.out.println("after " + name + " " + probe.length);
    }

    static void chain(Object value) {
        Object[] node = new Object[2];
        node[0] = keep;
        node[1] = value;
        keep = node;
    }

    public static void main(String[] args) {
        phase("intern", () -> {
            List<String> kept = new ArrayList<>();
            for (long n = 0; ; n++) {
                kept.add(("interned " + n).intern());
            }
        });
        phase("Double.toString", () -> {
            for (double d = 0.5; ; d += 1.0) {
                chain(Double.toString(d * 1e-5));
            }
        });
        phase("Float.toString", () -> {
            for (float f = 0.5f; ; f += 1.0f) {
                chain(Float.toString(f * 1e-3f));
            }
        });
        phase("Long.toString", () -> {
            for (long n = 1L << 40; ; n++) {
                chain(Long.toString(n));
            }
        });
        phase("Object.toString", () -> {
            while (true) {
                chain(new Object().toString());
            }
        });
        phase("Class names", () -> {
            Class<?>[] classes = {String.class, int[][].class, SystemMemoryBuffers.class, Thread.State.class};
            for (int i = 0; ; i++) {
                Class<?> c = classes[i % classes.length];
                chain(c.getName());
                chain(c.getSimpleName());
                chain(c.toString());
            }
        });
        phase("string concatenation", () -> {
            String s = "ab";
            while (true) {
                s = s + s;
            }
        });
        phase("String.concat", () -> {
            String s = "ab";
            while (true) {
                s = s.concat(s);
            }
        });
        phase("multi-operand concatenation", () -> {
            String s = "ab";
            while (true) {
                s = s + s + "ab" + 1;
            }
        });
        phase("case mapping", () -> {
            String s = "mixed Case \u00df text ".repeat(1 << 10);
            while (true) {
                chain(s.toUpperCase());
                chain(s.toLowerCase());
            }
        });
        phase("String.replace and new String(char[])", () -> {
            String s = "a-b-c-d-".repeat(1 << 10);
            char[] chars = s.toCharArray();
            while (true) {
                chain(s.replace('-', '+'));
                chain(new String(chars));
            }
        });
        phase("Throwable.toString", () -> {
            Exception e = new IllegalStateException("state ".repeat(1 << 8));
            while (true) {
                chain(e.toString());
            }
        });
        System.out.println("phases " + phases);
    }
}

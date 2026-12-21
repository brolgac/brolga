import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Runs with a small maximum heap on both sides. Each operation runs while the heap is full, is
// retried after the filler is dropped until it succeeds, and the state it changed is printed.
// An operation that left part of its work visible when it failed would show up twice. The heap
// is filled with few, large objects, so the run stays fast when every allocation collects.
public class HeapLimit {
    static List<Object> filler = new ArrayList<>();

    // Fills the heap with ever smaller chunks until even a small one does not fit.
    static void fill() {
        filler = new ArrayList<>(1 << 10);
        for (int size = 1 << 20; size >= 16; size >>= 2) {
            try {
                while (true) {
                    filler.add(new byte[size]);
                }
            } catch (OutOfMemoryError e) {
                // The next, smaller size fills what is left.
            }
        }
    }

    static void release() {
        filler = null;
    }

    interface Op {
        void run();
    }

    static int failures;

    // Runs `op` with the heap full, then again with room until it completes once.
    static void underPressure(Op op) {
        fill();
        boolean done = false;
        try {
            op.run();
            done = true;
        } catch (OutOfMemoryError e) {
            failures++;
        }
        release();
        while (!done) {
            try {
                op.run();
                done = true;
            } catch (OutOfMemoryError e) {
                failures++;
            }
        }
    }

    static class Node {
        int value;
        Node next;
        Node(int value, Node next) {
            this.value = value;
            this.next = next;
        }
    }

    static class Point implements Cloneable {
        int x = 3;
        int y = 4;
        public Point clone() {
            try {
                return (Point) super.clone();
            } catch (CloneNotSupportedException e) {
                throw new AssertionError(e);
            }
        }
    }

    static class HungryInit {
        static final long[][] HOG = grab();

        static long[][] grab() {
            List<long[]> keep = new ArrayList<>();
            while (true) {
                keep.add(new long[1 << 14]);
            }
        }
    }

    static long checksum(String s) {
        long h = 17;
        for (int i = 0; i < s.length(); i++) {
            h = h * 31 + s.charAt(i);
        }
        return h;
    }

    /** What {@code addSuppressed} and two calls of {@code initCause} do to {@code e}. */
    static void sealed(String what, Throwable e) {
        e.addSuppressed(new RuntimeException("s"));
        System.out.println(what + " suppressed " + e.getSuppressed().length);
        for (int i = 0; i < 2; i++) {
            try {
                e.initCause(new RuntimeException("c" + i));
                System.out.println(what + " initCause " + e.getCause());
            } catch (IllegalStateException x) {
                System.out.println(what + " " + x + " cause is e " + (x.getCause() == e));
            }
        }
    }

    public static void main(String[] args) {
        // The error is catchable, says what it is, and the program goes on.
        try {
            List<long[]> keep = new ArrayList<>();
            while (true) {
                keep.add(new long[1 << 16]);
            }
        } catch (OutOfMemoryError e) {
            System.out.println("caught " + e + " cause=" + e.getCause());
            sealed("OutOfMemoryError", e);
        }
        System.out.println("continued " + new long[1 << 16].length);
        sealed("constructed", new OutOfMemoryError("mine"));

        // The same, in a loop, ten times.
        int caught = 0;
        for (int round = 0; round < 10; round++) {
            try {
                List<long[]> keep = new ArrayList<>();
                while (true) {
                    keep.add(new long[1 << 12]);
                }
            } catch (OutOfMemoryError e) {
                caught++;
            }
        }
        System.out.println("caught in a loop " + caught);

        Node[] list = {null};
        underPressure(() -> list[0] = new Node(1, list[0]));
        int[][] grid = new int[1][];
        underPressure(() -> grid[0] = new int[1000]);
        Object[] multi = new Object[1];
        underPressure(() -> multi[0] = new int[40][50]);
        String[] concat = {"a"};
        underPressure(() -> concat[0] = concat[0] + "b" + concat[0].length());
        StringBuilder sb = new StringBuilder("start");
        underPressure(() -> sb.append("-0123456789abcdef"));
        String[] built = new String[1];
        underPressure(() -> built[0] = sb.toString());
        String[] number = new String[1];
        underPressure(() -> number[0] = String.valueOf(123456789L) + Integer.toString(42));
        String source = "the quick brown fox";
        String[] sub = new String[1];
        underPressure(() -> sub[0] = source.substring(4, 9).trim().toUpperCase());
        String[] interned = new String[1];
        underPressure(() -> interned[0] = new String("unique-string-" + 7).intern());
        int[] original = {1, 2, 3, 4, 5};
        int[][] copies = new int[2][];
        underPressure(() -> copies[0] = Arrays.copyOf(original, 9));
        underPressure(() -> copies[1] = original.clone());
        Point[] points = new Point[1];
        underPressure(() -> points[0] = new Point().clone());
        Exception primary = new Exception("primary");
        underPressure(() -> primary.addSuppressed(new RuntimeException("second")));
        List<Integer> grown = new ArrayList<>();
        underPressure(() -> {
            // The heap can run out after some adds, and where it does depends on everything else
            // on the heap, down to the locale's encoding name. Starting empty makes a retry give
            // the same list wherever that is.
            grown.clear();
            for (int i = 0; i < 100; i++) {
                grown.add(i);
            }
        });
        Map<String, Integer> map = new HashMap<>();
        underPressure(() -> {
            for (int i = 0; i < 50; i++) {
                map.put("k" + i, i);
            }
        });

        int length = 0;
        for (Node n = list[0]; n != null; n = n.next) {
            length++;
        }
        System.out.println("list " + length);
        System.out.println("grid " + grid[0].length);
        System.out.println("multi " + ((int[][]) multi[0]).length + "x" + ((int[][]) multi[0])[39].length);
        System.out.println("concat " + concat[0]);
        System.out.println("builder " + sb + " " + checksum(built[0]));
        System.out.println("number " + number[0]);
        System.out.println("substring " + sub[0]);
        System.out.println("interned " + (interned[0] == "unique-string-7"));
        System.out.println("copies " + Arrays.toString(copies[0]) + " " + Arrays.toString(copies[1]));
        System.out.println("point " + points[0].x + "," + points[0].y);
        System.out.println("suppressed " + primary.getSuppressed().length + " " + primary.getSuppressed()[0].getMessage());
        System.out.println("grown " + grown.size() + " " + grown.get(99));
        System.out.println("map " + map.size() + " " + map.get("k49"));
        System.out.println("some operation failed " + (failures > 0));

        // A class initializer that runs out of heap: the error itself first, then
        // NoClassDefFoundError with the recorded cause.
        for (int i = 0; i < 2; i++) {
            try {
                System.out.println(HungryInit.HOG.length);
            } catch (Throwable t) {
                System.out.println("HungryInit: " + t + " cause=" + t.getCause());
            }
        }
    }
}

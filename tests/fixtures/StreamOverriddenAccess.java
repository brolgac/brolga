import java.util.*;
import java.util.stream.Stream;

/**
 * Subclasses that override iterator(), get() or size() and no spliterator(). Whether a stream reads
 * the override or the elements the class holds is the superclass's choice.
 */
public class StreamOverriddenAccess {
    /** The overrides answer for the class only while this is set, so that filling it is ordinary. */
    static boolean overriding;

    static Iterator<String> mine() {
        return List.of("i1", "i2", "i3").iterator();
    }

    static List<String> filled() {
        return List.of("c", "a", "b");
    }

    static void report(String label, Collection<String> c) {
        System.out.println(label);
        attempt("stream", () -> c.stream().toList());
        attempt("parallel", () -> c.parallelStream().toList());
        attempt("count", () -> c.stream().map(s -> s).count());
        attempt("size", () -> c.stream().count());
        attempt("first", () -> c.stream().findFirst().orElse("none"));
        attempt("sorted", () -> c.stream().sorted().toList());
        attempt("spliterator", () -> {
            List<String> seen = new ArrayList<>();
            Spliterator<String> s = c.spliterator();
            long estimate = s.estimateSize();
            s.forEachRemaining(seen::add);
            return estimate + " " + seen;
        });
    }

    interface Read {
        Object get();
    }

    static void attempt(String label, Read read) {
        try {
            System.out.println("  " + label + " " + read.get());
        } catch (RuntimeException e) {
            System.out.println("  " + label + " " + e.getClass().getSimpleName());
        }
    }

    static <C extends Collection<String>> void both(String label, C c) {
        overriding = false;
        c.addAll(filled());
        overriding = true;
        report(label, c);
    }

    public static void main(String[] args) {
        both("ArrayList iterator", new ArrayList<>() {
            public Iterator<String> iterator() { return overriding ? mine() : super.iterator(); }
        });
        both("ArrayList get", new ArrayList<>() {
            public String get(int i) { return overriding ? "get" : super.get(i); }
        });
        both("ArrayList size", new ArrayList<>() {
            public int size() { return overriding ? 2 : super.size(); }
        });
        both("HashSet iterator", new HashSet<>() {
            public Iterator<String> iterator() { return overriding ? mine() : super.iterator(); }
        });
        both("HashSet size", new HashSet<>() {
            public int size() { return overriding ? 2 : super.size(); }
        });
        both("LinkedHashSet iterator", new LinkedHashSet<>() {
            public Iterator<String> iterator() { return overriding ? mine() : super.iterator(); }
        });
        both("LinkedList iterator", new LinkedList<>() {
            public Iterator<String> iterator() { return overriding ? mine() : super.iterator(); }
        });
        both("LinkedList get", new LinkedList<>() {
            public String get(int i) { return overriding ? "get" : super.get(i); }
        });
        both("LinkedList size", new LinkedList<>() {
            public int size() { return overriding ? 2 : super.size(); }
        });
        both("TreeSet iterator", new TreeSet<>() {
            public Iterator<String> iterator() { return overriding ? mine() : super.iterator(); }
        });
        both("TreeSet size", new TreeSet<>() {
            public int size() { return overriding ? 2 : super.size(); }
        });
        both("ArrayDeque iterator", new ArrayDeque<>() {
            public Iterator<String> iterator() { return overriding ? mine() : super.iterator(); }
        });
        both("ArrayDeque size", new ArrayDeque<>() {
            public int size() { return overriding ? 2 : super.size(); }
        });
        both("PriorityQueue iterator", new PriorityQueue<>() {
            public Iterator<String> iterator() { return overriding ? mine() : super.iterator(); }
        });
        both("PriorityQueue size", new PriorityQueue<>() {
            public int size() { return overriding ? 2 : super.size(); }
        });
        both("Vector iterator", new Vector<>() {
            public Iterator<String> iterator() { return overriding ? mine() : super.iterator(); }
        });
        both("Vector get", new Vector<>() {
            public String get(int i) { return overriding ? "get" : super.get(i); }
        });
        both("Vector size", new Vector<>() {
            public int size() { return overriding ? 2 : super.size(); }
        });
        both("Stack iterator", new Stack<>() {
            public Iterator<String> iterator() { return overriding ? mine() : super.iterator(); }
        });
        both("Stack get", new Stack<>() {
            public String get(int i) { return overriding ? "get" : super.get(i); }
        });
        both("Stack size", new Stack<>() {
            public int size() { return overriding ? 2 : super.size(); }
        });

        report("AbstractList iterator", new AbstractList<>() {
            public String get(int i) { return filled().get(i); }
            public int size() { return 3; }
            public Iterator<String> iterator() { return mine(); }
        });
        report("AbstractList get and size", new AbstractList<>() {
            public String get(int i) { return "get " + i; }
            public int size() { return 2; }
        });
        class Positions extends AbstractList<String> implements RandomAccess {
            public String get(int i) { return "get " + i; }
            public int size() { return 2; }
            public Iterator<String> iterator() { return mine(); }
        }
        report("RandomAccess AbstractList iterator", new Positions());
    }
}

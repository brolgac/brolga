import java.util.*;

/** Collections' list algorithms on virtual lists longer than 2^30, where int index sums can overflow. */
public class HugeListProbe {
    static final int N = (1 << 30) + 1;
    static final int LIMIT = 100_000;

    static final class Stop extends RuntimeException {
        Stop() { super(null, null, false, false); }
    }

    /** Element i is i; set checks its index and stops the run after LIMIT calls. */
    static class Huge extends AbstractList<Integer> {
        int sets;
        boolean stopping = true;
        @Override public int size() { return N; }
        @Override public Integer get(int i) {
            if (i < 0 || i >= N) throw new IllegalStateException("get at " + i);
            return i;
        }
        @Override public Integer set(int i, Integer v) {
            if (i < 0 || i >= N) throw new IllegalStateException("set at " + i);
            if (stopping && ++sets >= LIMIT) throw new Stop();
            return i;
        }
    }

    static final class HugeRA extends Huge implements RandomAccess {}

    interface Body { Object run(); }

    static void show(String name, Body b) {
        try {
            System.out.println(name + ": " + b.run());
        } catch (Stop s) {
            System.out.println(name + ": stopped");
        } catch (RuntimeException | OutOfMemoryError e) {
            System.out.println(name + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        int[] distances = {1, -1, 1 << 30, (1 << 30) - 1, N - 1, Integer.MAX_VALUE, Integer.MIN_VALUE};
        for (int d : distances) {
            show("rotate RA " + d, () -> { Collections.rotate(new HugeRA(), d); return "done"; });
            show("rotate seq " + d, () -> { Collections.rotate(new Huge(), d); return "done"; });
        }
        show("reverse RA", () -> { Collections.reverse(new HugeRA()); return "done"; });
        show("reverse seq", () -> { Collections.reverse(new Huge()); return "done"; });
        show("swap ends", () -> { Huge h = new HugeRA(); h.stopping = false; Collections.swap(h, 0, N - 1); return "done"; });
        show("swap past end", () -> { Huge h = new HugeRA(); h.stopping = false; Collections.swap(h, N - 1, N); return "done"; });
        show("swap first past end", () -> { Huge h = new HugeRA(); h.stopping = false; Collections.swap(h, N, 0); return "done"; });
        show("swap negative second", () -> { Huge h = new HugeRA(); h.stopping = false; Collections.swap(h, 0, -1); return "done"; });
        show("fill RA", () -> { Collections.fill(new HugeRA(), 3); return "done"; });
        show("fill seq", () -> { Collections.fill(new Huge(), 3); return "done"; });
        show("copy RA", () -> { Collections.copy(new HugeRA(), new HugeRA()); return "done"; });
        show("copy seq", () -> { Collections.copy(new Huge(), new Huge()); return "done"; });
        show("copy small", () -> { Huge h = new HugeRA(); h.stopping = false; Collections.copy(h, List.of(7, 8, 9)); return "done"; });
        for (int key : new int[] {0, N / 2, N - 1, N, -5, Integer.MAX_VALUE}) {
            show("binarySearch RA " + key, () -> Collections.binarySearch(new HugeRA(), key));
            show("binarySearch RA cmp " + key, () -> Collections.binarySearch(new HugeRA(), key, Comparator.naturalOrder()));
        }
        show("binarySearch seq " + (N - 1), () -> Collections.binarySearch(new Huge(), N - 1));
        show("indexOfSubList RA early", () -> Collections.indexOfSubList(new HugeRA(), List.of(5, 6, 7)));
        show("indexOfSubList seq early", () -> Collections.indexOfSubList(new Huge(), List.of(5, 6, 7)));
        show("lastIndexOfSubList RA late", () -> Collections.lastIndexOfSubList(new HugeRA(), List.of(N - 3, N - 2)));
        show("lastIndexOfSubList seq late", () -> Collections.lastIndexOfSubList(new Huge(), List.of(N - 3, N - 2)));
        show("indexOfSubList empty target", () -> Collections.indexOfSubList(new HugeRA(), List.of()));
        show("lastIndexOfSubList empty target", () -> Collections.lastIndexOfSubList(new HugeRA(), List.of()));

        // Small lists: null elements and which side's equals runs.
        List<Object> withNull = Arrays.asList(1, null, 2, null);
        show("indexOfSubList null in target", () -> Collections.indexOfSubList(withNull, Arrays.asList(null, 2)));
        show("lastIndexOfSubList null in target", () -> Collections.lastIndexOfSubList(withNull, Arrays.asList((Object) null)));
        show("indexOfSubList null source only", () -> Collections.indexOfSubList(withNull, List.of(2)));
        show("indexOfSubList seq null", () -> Collections.indexOfSubList(new LinkedList<>(withNull), Arrays.asList(null, 2)));
        List<String> calls = new ArrayList<>();
        class Probe {
            final String side;
            Probe(String side) { this.side = side; }
            @Override public boolean equals(Object o) { calls.add(side); return o instanceof Probe; }
            @Override public int hashCode() { return 0; }
        }
        show("equals side", () -> { calls.clear(); Collections.indexOfSubList(List.of(new Probe("source")), List.of(new Probe("target"))); return calls; });
        show("equals side last", () -> { calls.clear(); Collections.lastIndexOfSubList(List.of(new Probe("source")), List.of(new Probe("target"))); return calls; });
        show("equals side null source", () -> { calls.clear(); return Collections.indexOfSubList(Arrays.asList(null, new Probe("source")), List.of(new Probe("target"))) + " " + calls; });
        show("equals side null source last", () -> { calls.clear(); return Collections.lastIndexOfSubList(Arrays.asList(new Probe("source"), null), List.of(new Probe("target"))) + " " + calls; });
        show("equals side seq", () -> { calls.clear(); Collections.indexOfSubList(new LinkedList<>(List.of(new Probe("source"))), List.of(new Probe("target"))); return calls; });
    }
}

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;

/** Lookups in maps, in loops and outside, with every kind of key and with keys that misbehave. */
public class MapLookups {
    record Cell(int x, int y) { }
    enum Kind { A, B, C }
    static class Name {
        final String text;
        Name(String text) { this.text = text; }
        @Override public int hashCode() { return text.length(); }
        @Override public boolean equals(Object o) { return o instanceof Name n && n.text.equals(text); }
    }
    static final class Loud extends Name {
        static boolean asked;
        Loud(String text) { super(text); }
        @Override public int hashCode() { asked = true; return super.hashCode(); }
        @Override public boolean equals(Object o) { return super.equals(o); }
    }
    // Every object is its own key.
    static final class Token { }
    static final class Failing {
        final int hash;
        Failing(int hash) { this.hash = hash; }
        @Override public int hashCode() { if (hash < 0) throw new IllegalStateException("hash"); return hash; }
        @Override public boolean equals(Object o) { throw new IllegalArgumentException("equals"); }
    }

    static long integers(HashMap<Integer, Integer> map, int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) {
            Integer found = map.get(i);
            sum += found == null ? -1 : found;
        }
        return sum;
    }

    static long longs(HashMap<Long, Integer> map, int n) {
        long sum = 0;
        for (long i = 0; i < n; i++) sum += map.containsKey(i << 30) ? i : -1;
        return sum;
    }

    static long cells(HashMap<Cell, Integer> map, int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) sum += map.getOrDefault(new Cell(i % 7, i / 7), 1000);
        return sum;
    }

    static long names(Map<Name, Integer> map, int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) {
            Name key = i % 2 == 0 ? new Name("n" + i) : new Loud("n" + i);
            Integer found = map.get(key);
            sum = sum * 3 + (found == null ? 1 : found);
        }
        return sum;
    }

    static int once(HashMap<Integer, Integer> map, Integer key) {
        Integer found = map.get(key);
        return found == null ? -1 : found;
    }

    static String attempt(HashMap<Object, Integer> map, Object... keys) {
        StringBuilder out = new StringBuilder();
        for (Object key : keys) {
            try {
                out.append(map.get(key)).append(' ');
            } catch (RuntimeException e) {
                out.append(e.getMessage()).append(' ');
            }
        }
        return out.toString();
    }

    public static void main(String[] args) {
        HashMap<Integer, Integer> ints = new HashMap<>();
        HashMap<Long, Integer> longs = new HashMap<>();
        HashMap<Cell, Integer> cells = new HashMap<>();
        for (int i = 0; i < 300; i += 3) {
            ints.put(i, i * 2);
            longs.put((long) i << 30, i);
            cells.put(new Cell(i % 7, i / 7), i);
        }
        System.out.println(integers(ints, 400) + " " + longs(longs, 400) + " " + cells(cells, 400));
        System.out.println(once(ints, 3) + " " + once(ints, 4) + " " + once(ints, null));
        ints.put(null, 77);
        // Keys that share a bucket.
        for (int i = 1; i < 20; i++) ints.put(i << 20, i);
        System.out.println(once(ints, null) + " " + once(ints, 5 << 20) + " " + once(ints, 25 << 20) + " " + integers(ints, 50));
        System.out.println(integers(new HashMap<>(), 5) + " " + integers(new HashMap<>(ints), 50));

        Map<Name, Integer> names = new HashMap<>();
        for (int i = 0; i < 60; i += 4) names.put(i % 8 == 0 ? new Name("n" + i) : new Loud("n" + i), i);
        System.out.println(names(names, 60) + " " + names(new TreeMap<>(Map.of()) { private static final long serialVersionUID = 1; @Override public Integer get(Object key) { return 5; } }, 6) + " " + Loud.asked);

        Token token = new Token();
        HashMap<Object, Integer> mixed = new HashMap<>();
        mixed.put(token, 1);
        mixed.put("one", 2);
        mixed.put(1, 3);
        mixed.put(1L, 4);
        mixed.put(Kind.B, 5);
        mixed.put('c', 6);
        mixed.put(0.0, 7);
        mixed.put(Double.NaN, 8);
        mixed.put(new Failing(5), 9);
        System.out.println(attempt(mixed, token, new Token(), "one", new String("one"), 1, 1L, (short) 1, Kind.A, Kind.B, 'c', 0.0, -0.0, Double.NaN,
                null, new Failing(-1), new Failing(5), new Failing(6), Integer.class));

        HashSet<String> words = new HashSet<>();
        for (int i = 0; i < 50; i++) words.add("w" + i * 2);
        int hits = 0;
        for (int i = 0; i < 100; i++) if (words.contains("w" + i)) hits++;
        TreeMap<Integer, Integer> sorted = new TreeMap<>(Map.of(1, 2, 3, 4));
        for (int i = 0; i < 5; i++) hits += sorted.getOrDefault(i, 100);
        System.out.println(hits);

        HashMap<Integer, Integer> none = null;
        try {
            System.out.println(integers(none, 1));
        } catch (NullPointerException e) {
            System.out.println("no map");
        }
    }
}

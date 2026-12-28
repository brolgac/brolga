import java.io.IOException;
import java.nio.CharBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Spliterator;
import java.util.TimeZone;
import java.util.function.Supplier;

/**
 * Whether each characteristic these library streams report is true of what they give, before and
 * after a split and a half read. Not compared with the JVM, whose BitSet spliterator keeps its
 * first count after it has given an element.
 */
public class StreamPromises {
    static int broken;

    static void check(boolean holds, String label, String promise) {
        if (!holds) {
            broken++;
            System.out.println(label + ": " + promise);
        }
    }

    static <T> List<T> drain(Spliterator<T> s) {
        var items = new ArrayList<T>();
        s.forEachRemaining(items::add);
        return items;
    }

    /** Checks what {@code s} claims against the elements it then gives, and returns them. */
    @SuppressWarnings("unchecked")
    static <T> List<T> verify(String label, Spliterator<T> s) {
        int flags = s.characteristics();
        long exact = s.getExactSizeIfKnown();
        var items = drain(s);
        check((flags & Spliterator.SIZED) == 0 || exact == items.size(), label,
                "SIZED " + exact + " for " + items.size());
        check((flags & Spliterator.DISTINCT) == 0 || new HashSet<>(items).size() == items.size(), label, "DISTINCT");
        check((flags & Spliterator.NONNULL) == 0 || !items.contains(null), label, "NONNULL");
        if ((flags & Spliterator.SORTED) != 0) {
            check(s.getComparator() == null, label, "comparator");
            for (int i = 1; i < items.size(); i++) {
                check(((Comparable<T>) items.get(i - 1)).compareTo(items.get(i)) <= 0, label, "SORTED");
            }
        }
        return items;
    }

    static <T> void stream(String label, Supplier<Spliterator<T>> source) {
        var all = verify(label, source.get());
        var again = drain(source.get());
        check((source.get().characteristics() & Spliterator.ORDERED) == 0 || all.equals(again), label, "ORDERED");

        var half = source.get();
        half.tryAdvance(x -> { });
        half.tryAdvance(x -> { });
        verify(label + " half read", half);

        var rest = source.get();
        int before = rest.characteristics();
        var prefix = rest.trySplit();
        var parts = new ArrayList<T>();
        if (prefix != null) {
            if ((before & Spliterator.SUBSIZED) != 0) {
                check(prefix.hasCharacteristics(Spliterator.SIZED | Spliterator.SUBSIZED)
                        && rest.hasCharacteristics(Spliterator.SIZED | Spliterator.SUBSIZED), label, "SUBSIZED");
            }
            parts.addAll(verify(label + " prefix", prefix));
        }
        parts.addAll(verify(label + " rest", rest));
        var sortedParts = parts.stream().map(String::valueOf).sorted().toList();
        check(sortedParts.equals(all.stream().map(String::valueOf).sorted().toList()), label, "parts");
    }

    static void bits(String label, int... indexes) {
        var set = new BitSet();
        for (int i : indexes) {
            set.set(i);
        }
        stream("bit set " + label, () -> set.stream().spliterator());
    }

    public static void main(String[] args) throws IOException {
        bits("empty");
        bits("one", 3);
        bits("two", 3, 1000);
        bits("word edges", 0, 63, 64, 127, 128);
        bits("sparse", 1, 2, 3, 70, 500, 501, 502, 503, 504, 505, 1000);
        stream("bit set dense", () -> BitSet.valueOf(new long[] {-1, -1, -1, 0xff}).stream().spliterator());

        stream("zones", () -> TimeZone.availableIDs().spliterator());
        for (int minutes = -18 * 60; minutes <= 18 * 60; minutes += 15) {
            int offset = minutes * 60_000;
            stream("zones at " + offset, () -> TimeZone.availableIDs(offset).spliterator());
        }

        stream("chars", () -> CharBuffer.wrap("abcdef").chars().spliterator());
        stream("no chars", () -> CharBuffer.wrap("").chars().spliterator());

        Path folder = Files.createTempDirectory("promises");
        var made = new ArrayList<Path>();
        for (String name : new String[] {"", "b", "a", "c"}) {
            if (!name.isEmpty()) {
                made.add(Files.createFile(folder.resolve(name)));
            }
            stream("list " + name, () -> {
                try {
                    return Files.list(folder).spliterator();
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            });
            stream("walk " + name, () -> {
                try {
                    return Files.walk(folder).spliterator();
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            });
            stream("find " + name, () -> {
                try {
                    return Files.find(folder, 1, (path, attributes) -> true).spliterator();
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            });
        }
        for (Path path : made) {
            Files.delete(path);
        }
        Files.delete(folder);
        System.out.println(broken + " broken");
    }
}

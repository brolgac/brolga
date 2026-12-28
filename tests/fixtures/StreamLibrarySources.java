import java.io.IOException;
import java.net.http.HttpResponse.BodySubscribers;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Spliterator;
import java.util.SplittableRandom;
import java.util.TimeZone;
import java.util.concurrent.Flow;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import java.util.stream.BaseStream;
import java.util.stream.Stream;

/**
 * What spliterator() reports for the streams that library classes outside java.util.stream hand
 * out: characteristics, and whether the size is known; then, for the file, bit set and time zone
 * sources, what their terminal operations, split and half-read spliterators do.
 * {@code StreamSpliterators} has the rest, {@code CollectionSpliterators} the collections, and
 * {@code ScannerStreams}, {@code SecurityPermissionStreams} and {@code TimeLaterMembers} their own.
 * {@code services/ServiceStream} asks {@code ServiceLoader}, which needs a build by the command line.
 *
 * <p>The size estimate of {@code Files.lines} is left out: the JVM gives the file's size in bytes.
 */
public class StreamLibrarySources {
    static String flags(Spliterator<?> s) {
        int c = s.characteristics();
        int[] bits = {Spliterator.ORDERED, Spliterator.DISTINCT, Spliterator.SORTED, Spliterator.SIZED,
                Spliterator.NONNULL, Spliterator.IMMUTABLE, Spliterator.CONCURRENT, Spliterator.SUBSIZED};
        String[] names = {"ORD", "DIS", "SOR", "SIZ", "NN", "IMM", "CON", "SUB"};
        var text = new StringBuilder();
        for (int i = 0; i < bits.length; i++) {
            if ((c & bits[i]) != 0) {
                text.append(names[i]).append(' ');
            }
        }
        return text.toString().trim();
    }

    static void show(String label, BaseStream<?, ?> stream) {
        show(label, stream, true);
    }

    static void show(String label, BaseStream<?, ?> stream, boolean estimates) {
        boolean parallel = stream.isParallel();
        Spliterator<?> s = stream.spliterator();
        System.out.println(label + " | " + flags(s) + " | "
                + (!estimates ? "-" : s.estimateSize() == Long.MAX_VALUE ? "unknown" : "estimate")
                + " | " + (s.getExactSizeIfKnown() >= 0) + " | " + parallel);
        stream.close();
    }

    static void files() throws IOException {
        Path folder = Files.createTempDirectory("sources");
        Path file = Files.writeString(folder.resolve("a.txt"), "one\ntwo\n");
        show("Files.list", Files.list(folder));
        show("Files.walk", Files.walk(folder));
        show("Files.walk depth", Files.walk(folder, 1));
        show("Files.find", Files.find(folder, 1, (path, attributes) -> true));
        show("Files.lines", Files.lines(file), false);
        show("Files.lines ASCII", Files.lines(file, StandardCharsets.US_ASCII), false);
        show("Files.lines UTF-16", Files.lines(file, StandardCharsets.UTF_16LE));
        Path empty = Files.createFile(folder.resolve("empty"));
        show("Files.lines empty", Files.lines(empty));
        Files.delete(empty);
        Files.delete(file);
        show("Files.list empty", Files.list(folder));
        Files.delete(folder);
    }

    static void random(String name, RandomGenerator random) {
        show(name + " ints", random.ints());
        show(name + " ints sized", random.ints(5));
        show(name + " ints bounded", random.ints(1, 9));
        show(name + " ints sized bounded", random.ints(5, 1, 9));
        show(name + " longs", random.longs());
        show(name + " longs sized", random.longs(5));
        show(name + " longs bounded", random.longs(1, 9));
        show(name + " longs sized bounded", random.longs(5, 1, 9));
        show(name + " doubles", random.doubles());
        show(name + " doubles sized", random.doubles(5));
        show(name + " doubles bounded", random.doubles(1, 9));
        show(name + " doubles sized bounded", random.doubles(5, 1, 9));
    }

    static void splits() {
        var random = new SplittableRandom(1);
        show("splits", random.splits());
        show("splits sized", random.splits(5));
        show("splits source", random.splits(new SplittableRandom(2)));
        show("splits sized source", random.splits(5, new SplittableRandom(2)));
        show("rngs", random.rngs());
        show("rngs sized", random.rngs(5));
    }

    static void optionals() {
        show("Optional", Optional.of(1).stream());
        show("Optional empty", Optional.empty().stream());
        show("OptionalInt", OptionalInt.of(1).stream());
        show("OptionalInt empty", OptionalInt.empty().stream());
        show("OptionalLong", OptionalLong.of(1).stream());
        show("OptionalLong empty", OptionalLong.empty().stream());
        show("OptionalDouble", OptionalDouble.of(1).stream());
        show("OptionalDouble empty", OptionalDouble.empty().stream());
    }

    interface Source<T> {
        Stream<T> get() throws IOException;
    }

    static <T> List<String> texts(Spliterator<T> s) {
        var texts = new ArrayList<String>();
        s.forEachRemaining(x -> texts.add(String.valueOf(x)));
        return texts;
    }

    static List<String> ordered(List<?> items) {
        return items.stream().map(String::valueOf).sorted().toList();
    }

    /**
     * Terminal operations, a sort, a split and a half-read spliterator of one source. Elements
     * print in sorted order, since a directory may give them in any. A source whose parts differ
     * from the JVM's prints only that the parts together hold every element.
     */
    static <T> void ask(String label, Source<T> source, boolean parts) throws IOException {
        System.out.println("-- " + label);
        var seen = new int[1];
        try (var s = source.get()) {
            long count = s.peek(x -> seen[0]++).count();
            System.out.println("count " + count + " saw " + seen[0]);
        }
        try (var s = source.get()) {
            var array = s.toArray();
            System.out.println("array " + array.length + " " + ordered(Arrays.asList(array)));
        }
        try (var s = source.get()) {
            System.out.println("list " + ordered(s.toList()));
        }
        try (var s = source.get()) {
            System.out.println("sorted " + s.sorted().spliterator().getComparator());
        }
        try (var s = source.get()) {
            var rest = s.spliterator();
            if (rest.hasCharacteristics(Spliterator.SORTED)) {
                System.out.println("comparator " + rest.getComparator());
            }
            var prefix = rest.trySplit();
            var all = prefix == null ? new ArrayList<String>() : texts(prefix);
            if (parts) {
                System.out.println("split " + (prefix == null ? "none" : flags(prefix)) + " / " + flags(rest));
            }
            all.addAll(texts(rest));
            System.out.println("split gives " + ordered(all));
        }
        try (var s = source.get()) {
            var rest = s.spliterator();
            boolean took = rest.tryAdvance(x -> { });
            System.out.println("first " + took + " | " + flags(rest) + " | " + (rest.getExactSizeIfKnown() >= 0));
            var prefix = rest.trySplit();
            int left = prefix == null ? 0 : texts(prefix).size();
            if (parts) {
                System.out.println("split " + (prefix == null ? "none" : flags(prefix)) + " / " + flags(rest));
            }
            System.out.println("left " + (left + texts(rest).size()));
        }
    }

    static String sizes(Spliterator<?> s) {
        return s == null ? "none" : flags(s) + " " + s.estimateSize() + " " + s.getExactSizeIfKnown();
    }

    /** The elements of the parts, three splits deep, and the sizes where {@code parts} says so. */
    static void splitDeep(Spliterator<Integer> s, int depth, boolean parts, List<String> into) {
        var prefix = depth < 3 ? s.trySplit() : null;
        if (prefix != null) {
            if (parts) {
                System.out.println("split " + depth + ": " + sizes(prefix) + " / " + sizes(s));
            }
            splitDeep(prefix, depth + 1, parts, into);
            splitDeep(s, depth + 1, parts, into);
            return;
        }
        into.addAll(texts(s));
    }

    /** A set whose bits are spread unevenly splits at other places here, so {@code dense} says. */
    static void bits(String label, BitSet set, boolean dense) throws IOException {
        System.out.println("== bit set " + label);
        ask("boxed", () -> set.stream().boxed(), false);
        var seen = new int[1];
        System.out.println("count " + set.stream().peek(i -> seen[0]++).count() + " saw " + seen[0]);
        System.out.println("array " + Arrays.toString(set.stream().toArray()));
        System.out.println("comparator " + set.stream().spliterator().getComparator());
        var whole = set.stream().spliterator();
        System.out.println("whole " + sizes(whole));
        var all = new ArrayList<String>();
        splitDeep(set.stream().spliterator(), 0, dense, all);
        System.out.println("parts give " + all);
        var half = set.stream().spliterator();
        // No size here: the JVM still counts the bit it gave. StreamPromises checks ours.
        System.out.println("first " + half.tryAdvance((int i) -> System.out.println("took " + i))
                + " " + flags(half));
        var prefix = half.trySplit();
        var left = prefix == null ? new ArrayList<String>() : texts(prefix);
        if (dense) {
            System.out.println("split " + (prefix == null ? "none" : flags(prefix)) + " / " + flags(half));
        }
        left.addAll(texts(half));
        System.out.println("left " + left);
    }

    /** The bits are read when the stream runs, not when it is made. */
    static void binding() {
        var set = new BitSet();
        set.set(1);
        var stream = set.stream();
        set.set(9);
        var spliterator = stream.spliterator();
        set.set(11);
        System.out.println("bound " + sizes(spliterator));
        set.set(12);
        System.out.println("gives " + texts(spliterator));
        var later = set.stream();
        set.set(20);
        System.out.println("later " + later.count());
    }

    static BitSet of(int... indexes) {
        var set = new BitSet();
        for (int i : indexes) {
            set.set(i);
        }
        return set;
    }

    static void bitSets() throws IOException {
        bits("empty", new BitSet(), true);
        bits("one", of(3), true);
        bits("two", of(3, 1000), true);
        bits("ends", of(0, 63), true);
        bits("dense", BitSet.valueOf(new long[] {-1, -1, -1, 0xff}), true);
        bits("sparse", of(1, 2, 3, 70, 500, 501, 502, 503, 504, 505, 1000), false);
        binding();
    }

    static void zones() throws IOException {
        ask("zones", TimeZone::availableIDs, false);
        for (int offset : new int[] {1, 31_500_000, 3_600_000, -25_200_000, 19_800_000, 0}) {
            ask("zones at " + offset, () -> TimeZone.availableIDs(offset), true);
            var ids = TimeZone.availableIDs(offset).toList();
            var array = Arrays.asList(TimeZone.getAvailableIDs(offset));
            System.out.println("in order " + ids.equals(ids.stream().sorted().toList())
                    + " as the array " + ids.equals(array));
        }
    }

    static void fileSources() throws IOException {
        Path folder = Files.createTempDirectory("asked");
        ask("list nothing", () -> Files.list(folder).map(folder::relativize), true);
        ask("walk one", () -> Files.walk(folder).map(folder::relativize), true);
        ask("find nothing", () -> Files.find(folder, 1, (path, a) -> false).map(folder::relativize), true);
        Path file = Files.createFile(folder.resolve("a"));
        ask("list one", () -> Files.list(folder).map(folder::relativize), true);
        ask("find one", () -> Files.find(folder, 1, (path, a) -> a.isRegularFile()).map(folder::relativize), true);
        ask("lines nothing", () -> Files.lines(file), false);
        Files.writeString(file, "one\n");
        ask("lines one", () -> Files.lines(file), false);
        Files.writeString(file, "two\none\nthree\n");
        ask("lines", () -> Files.lines(file), false);
        Path second = Files.createFile(folder.resolve("b"));
        Path third = Files.createFile(folder.resolve("c"));
        ask("list", () -> Files.list(folder).map(folder::relativize), false);
        ask("walk", () -> Files.walk(folder).map(folder::relativize), true);
        ask("find", () -> Files.find(folder, 1, (path, a) -> true).map(folder::relativize), true);
        // Unmapped, so the parts are the listing's own: two, then a split of the rest.
        try (var s = Files.list(folder)) {
            var rest = s.spliterator();
            var prefix = rest.trySplit();
            System.out.println("list parts " + sizes(prefix) + " / " + sizes(rest));
            var again = rest.trySplit();
            System.out.println("list again " + sizes(again) + " / " + sizes(rest));
        }
        for (Path path : new Path[] {third, second, file, folder}) {
            Files.delete(path);
        }
    }

    static void otherSources() {
        show("equiDoubles", new Random(1).equiDoubles(0, 1, true, false));
        RandomGenerator own = () -> 4;
        show("own generator equiDoubles", own.equiDoubles(0, 1, true, false));
        show("CharBuffer chars", CharBuffer.wrap("abc").chars());
        show("CharBuffer codePoints", CharBuffer.wrap("abc").codePoints());
        show("StringBuffer chars", new StringBuffer("abc").chars());
        StackWalker.getInstance().walk(frames -> {
            show("stack frames", frames);
            return null;
        });
        var lines = BodySubscribers.ofLines(StandardCharsets.UTF_8);
        lines.onSubscribe(new Flow.Subscription() {
            @Override
            public void request(long n) {
            }

            @Override
            public void cancel() {
            }
        });
        lines.onComplete();
        show("body lines", lines.getBody().toCompletableFuture().join());
        charBuffer(CharBuffer.wrap("abcdef".toCharArray()));
        charBuffer(CharBuffer.wrap("abcdef"));
        charBuffer(CharBuffer.wrap("xxabcdefxx".toCharArray(), 2, 6).slice());
    }

    /** A buffer's position and limit are read when its stream of chars runs. */
    static void charBuffer(CharBuffer buffer) {
        var made = buffer.chars();
        buffer.position(1);
        System.out.println(Arrays.toString(made.toArray()) + " position " + buffer.position());
        var spliterator = buffer.position(0).chars().spliterator();
        buffer.position(2);
        System.out.println("bound " + sizes(spliterator));
        buffer.position(3);
        spliterator.forEachRemaining((int c) -> System.out.print((char) c));
        System.out.println();
        var limited = buffer.position(0).chars();
        buffer.limit(2);
        var seen = new int[1];
        System.out.println("limited " + limited.count() + " " + buffer.chars().peek(c -> seen[0]++).count()
                + " saw " + seen[0]);
        System.out.println("nothing " + Arrays.toString(buffer.position(2).chars().toArray()));
    }

    public static void main(String[] args) throws IOException {
        show("zone names", TimeZone.availableIDs());
        show("zone names at an offset", TimeZone.availableIDs(3_600_000));
        show("bit set", BitSet.valueOf(new long[] {5}).stream());
        show("bit set empty", new BitSet().stream());
        files();
        optionals();
        random("Random", new Random(1));
        random("SplittableRandom", new SplittableRandom(1));
        random("SecureRandom", new SecureRandom());
        random("ThreadLocalRandom", ThreadLocalRandom.current());
        RandomGenerator own = () -> 4;
        random("own generator", own);
        splits();
        otherSources();
        bitSets();
        zones();
        fileSources();
    }
}

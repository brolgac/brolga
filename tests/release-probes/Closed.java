import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.stream.*;

// One line for each of a set of library behaviours. The output equals the JVM's.
public class Closed {
    public static void main(String[] args) throws IOException {
        files();

        HexFormat hex = HexFormat.of();
        System.out.println("hex " + hex.formatHex(new byte[] {1, 2, (byte) 255}) + " " + Arrays.toString(hex.parseHex("cafe")));
        System.out.println("console null " + (System.console() == null));

        LocalDate day = LocalDate.of(2026, 12, 11);
        for (Locale locale : List.of(Locale.US, Locale.UK)) {
            for (FormatStyle style : FormatStyle.values()) {
                System.out.println(locale + " " + style + " " + DateTimeFormatter.ofLocalizedDate(style).withLocale(locale).format(day));
            }
        }

        ZonedDateTime paris = ZonedDateTime.of(2026, 7, 15, 12, 0, 0, 0, ZoneId.of("Europe/Paris"));
        System.out.println(DateTimeFormatter.ofPattern("HH:mm z, zzzz", Locale.US).format(paris));
        System.out.println(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.FULL).withLocale(Locale.US).format(paris));

        System.out.println("toMap " + combine(Collectors.toMap((String s) -> s.length(), s -> s, String::concat),
                List.of("a", "bb"), List.of("c", "ddd")));
        System.out.println("groupingBy " + combine(Collectors.groupingBy((String s) -> s.length()),
                List.of("a", "bb"), List.of("c", "ddd")));

        Runtime runtime = Runtime.getRuntime();
        runtime.gc();
        long free = runtime.freeMemory(), total = runtime.totalMemory(), max = runtime.maxMemory();
        System.out.println("memory ordered " + (free <= total && total <= max));
        System.out.println("processors " + runtime.availableProcessors());
    }

    static void files() throws IOException {
        Path dir = Files.createTempDirectory("closed-");
        Path a = Files.createFile(dir.resolve("a.txt"));
        Files.writeString(a, "one\ntwo\n");
        try (Stream<String> lines = Files.lines(a)) {
            System.out.println("lines " + lines.toList());
        }
        Path b = Files.copy(a, dir.resolve("b.txt"));
        Path c = Files.move(b, dir.resolve("c.txt"));
        Path temp = Files.createTempFile(dir, "x", ".tmp");
        try (Stream<Path> walk = Files.walk(dir)) {
            System.out.println("walk " + walk.count());
        }
        System.out.println("copied " + Files.readString(c).length() + " moved " + !Files.exists(b));
        System.out.println("modified " + (Files.getLastModifiedTime(c).toMillis() > 0));
        for (Path path : List.of(temp, c, a, dir)) {
            Files.delete(path);
        }
    }

    static <T, A, R> R combine(Collector<T, A, R> collector, List<T> left, List<T> right) {
        A first = collector.supplier().get();
        for (T item : left) {
            collector.accumulator().accept(first, item);
        }
        A second = collector.supplier().get();
        for (T item : right) {
            collector.accumulator().accept(second, item);
        }
        return collector.finisher().apply(collector.combiner().apply(first, second));
    }
}

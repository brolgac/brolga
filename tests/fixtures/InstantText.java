import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.util.Random;
import java.util.function.Supplier;

public class InstantText {
    public static void main(String[] args) {
        edges();
        random();
        unsupported();
        millis();
        now();
    }

    static void show(Instant instant) {
        String text = instant.toString();
        String formatted = DateTimeFormatter.ISO_INSTANT.format(instant);
        System.out.println(instant.getEpochSecond() + " " + instant.getNano() + " " + text
                + (text.equals(formatted) ? "" : " formatted as " + formatted));
    }

    static void around(Instant instant) {
        if (!instant.equals(Instant.MIN)) {
            show(instant.minusNanos(1));
        }
        show(instant);
        if (!instant.equals(Instant.MAX)) {
            show(instant.plusSeconds(1));
        }
    }

    static void edges() {
        around(Instant.MIN);
        around(Instant.MAX);
        around(Instant.EPOCH);
        for (String year : new String[] {"0000", "0001", "-0001", "-0009", "-0099", "-0999", "-9999", "-10000",
                "-10001", "-20000", "-100000", "-999999999", "0010", "0100", "1000", "9999", "+10000", "+10001",
                "+20000", "+100000", "+999999999", "+1000000000", "-999999600", "+999999600"}) {
            around(Instant.parse(year + "-01-01T00:00:00Z"));
        }
        for (String year : new String[] {"0000", "0004", "0100", "0400", "1600", "1900", "1996", "2000", "2023",
                "2024", "2100", "2400", "-0001", "-0004", "-0100", "-0400", "+10000", "-10000"}) {
            Instant march = Instant.parse(year + "-03-01T00:00:00Z");
            show(march.minusSeconds(1));
            show(march);
            show(march.minus(1, ChronoUnit.DAYS));
        }
        for (int nanos : new int[] {0, 1, 10, 100, 999, 1000, 1001, 100_000, 999_000, 1_000_000, 1_000_001,
                1_001_000, 10_000_000, 100_000_000, 123_000_000, 123_456_000, 123_456_789, 999_999_999}) {
            show(Instant.ofEpochSecond(1_700_000_000L, nanos));
            show(Instant.ofEpochSecond(-1_700_000_000L, nanos));
        }
    }

    static void random() {
        var random = new Random(1010);
        long first = Instant.MIN.getEpochSecond();
        long last = Instant.MAX.getEpochSecond();
        for (int i = 0; i < 1500; i++) {
            int nanos = random.nextBoolean() ? random.nextInt(1_000_000_000) : random.nextInt(1000) * 1_000_000;
            show(Instant.ofEpochSecond(random.nextLong(first, last + 1), nanos));
            show(Instant.ofEpochSecond(random.nextLong(-70_000_000_000L, 260_000_000_000L), nanos));
            show(Instant.ofEpochSecond(random.nextLong(-3_000_000_000L, 5_000_000_000L)));
        }
    }

    static void attempt(String name, Supplier<?> call) {
        try {
            System.out.println(name + ": " + call.get());
        } catch (RuntimeException e) {
            System.out.println(name + ": " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static void unsupported() {
        Instant instant = Instant.ofEpochSecond(1_700_000_000L, 123_456_789);
        for (ChronoField field : ChronoField.values()) {
            attempt("isSupported " + field, () -> instant.isSupported(field));
            attempt("get " + field, () -> instant.get(field));
            attempt("getLong " + field, () -> instant.getLong(field));
            attempt("range " + field, () -> instant.range(field));
            attempt("with " + field, () -> instant.with(field, 1));
        }
        for (ChronoUnit unit : ChronoUnit.values()) {
            attempt("isSupported " + unit, () -> instant.isSupported(unit));
            attempt("plus " + unit, () -> instant.plus(1, unit));
            attempt("minus " + unit, () -> instant.minus(1, unit));
            attempt("until " + unit, () -> instant.until(Instant.EPOCH, unit));
            attempt("truncatedTo " + unit, () -> instant.truncatedTo(unit));
        }
    }

    static void millis() {
        long limit = Long.MAX_VALUE / 1000;
        long[] seconds = {0, 1, -1, 2, -2, limit - 1, limit, limit + 1, -limit + 1, -limit, -limit - 1, -limit - 2,
                Long.MAX_VALUE, Long.MIN_VALUE};
        int[] nanos = {0, 1, 999_999, 1_000_000, 191_999_999, 192_000_000, 807_000_000, 807_999_999, 808_000_000,
                999_000_000, 999_999_999};
        for (long second : seconds) {
            for (int nano : nanos) {
                Duration duration = Duration.ofSeconds(second, nano);
                attempt("toMillis " + second + " " + nano, duration::toMillis);
            }
        }
        var random = new Random(907);
        for (int i = 0; i < 500; i++) {
            Duration duration = Duration.ofSeconds(random.nextLong(-limit - 5, limit + 5), random.nextInt(1_000_000_000));
            attempt("toMillis " + duration.getSeconds() + " " + duration.getNano(), duration::toMillis);
        }
    }

    static void now() {
        long before = System.currentTimeMillis();
        Instant now = Instant.now();
        long after = System.currentTimeMillis();
        System.out.println(now.toEpochMilli() >= before && now.toEpochMilli() <= after);
    }
}

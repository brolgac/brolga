// Duration's JDK 9 members, the exception classes of unit checks, and Year.parse's widths, on
// the values the TimeLocal and TimeOffsets fixtures do not reach: custom units, null and zero
// divisors, the ends of the long range. Each line prints a value or the exception's class and
// message.
//
// Run: java tests/probes/DurationJdk9.java
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Period;
import java.time.Year;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalUnit;
import java.util.function.Supplier;

public class DurationJdk9 {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static TemporalUnit unit(String name, Duration length, boolean estimated) {
        return new TemporalUnit() {
            public Duration getDuration() { return length; }
            public boolean isDurationEstimated() { return estimated; }
            public boolean isDateBased() { return false; }
            public boolean isTimeBased() { return true; }
            public <R extends Temporal> R addTo(R temporal, long amount) { throw new UnsupportedOperationException(); }
            public long between(Temporal a, Temporal b) { throw new UnsupportedOperationException(); }
            public String toString() { return name; }
        };
    }

    public static void main(String[] args) {
        Duration[] values = {Duration.ZERO, Duration.ofSeconds(-90061, 5), Duration.ofSeconds(90061, 123_456_789), Duration.ofNanos(-1),
                Duration.ofSeconds(-1, 1), Duration.ofSeconds(Long.MAX_VALUE, 999_999_999), Duration.ofSeconds(Long.MIN_VALUE),
                Duration.ofNanos(Long.MIN_VALUE), Duration.ofDays(-3).plusMillis(1)};
        for (Duration d : values) {
            show("parts " + d, () -> d.toDaysPart() + " " + d.toHoursPart() + " " + d.toMinutesPart() + " " + d.toSecondsPart()
                    + " " + d.toMillisPart() + " " + d.toNanosPart() + " " + d.isPositive());
        }

        TemporalUnit[] units = {ChronoUnit.NANOS, ChronoUnit.MICROS, ChronoUnit.MILLIS, ChronoUnit.SECONDS, ChronoUnit.HOURS,
                ChronoUnit.HALF_DAYS, ChronoUnit.DAYS, ChronoUnit.WEEKS, ChronoUnit.MONTHS, ChronoUnit.FOREVER,
                unit("7min", Duration.ofMinutes(7), false), unit("25h", Duration.ofHours(25), false),
                unit("24h1ns", Duration.ofDays(1).plusNanos(1), false), unit("3ns", Duration.ofNanos(3), false),
                unit("estimated1h", Duration.ofHours(1), true), unit("zero", Duration.ZERO, false),
                unit("minus1h", Duration.ofHours(-1), false)};
        Duration[] truncated = {Duration.ofSeconds(-90061, 5), Duration.ofSeconds(90061, 123_456_789), Duration.ofNanos(-1_500_000_001L),
                Duration.ofSeconds(Long.MAX_VALUE, 999_999_999), Duration.ofSeconds(Long.MIN_VALUE)};
        for (TemporalUnit u : units) {
            for (Duration d : truncated) {
                show("truncated " + d + " " + u, () -> d.truncatedTo(u));
            }
        }
        show("truncated null", () -> Duration.ZERO.truncatedTo(null));

        Duration[][] divisions = {{Duration.ofMinutes(1), Duration.ofSeconds(7)}, {Duration.ofSeconds(-10), Duration.ofSeconds(3)},
                {Duration.ofNanos(10), Duration.ofNanos(-3)}, {Duration.ofSeconds(-1, 1), Duration.ofNanos(-3)},
                {Duration.ofSeconds(1), Duration.ZERO}, {Duration.ZERO, Duration.ZERO},
                {Duration.ofSeconds(Long.MAX_VALUE), Duration.ofNanos(1)}, {Duration.ofNanos(Long.MIN_VALUE), Duration.ofNanos(-1)},
                {Duration.ofNanos(Long.MIN_VALUE), Duration.ofNanos(1)}, {Duration.ofSeconds(Long.MIN_VALUE), Duration.ofSeconds(Long.MIN_VALUE)}};
        for (Duration[] p : divisions) {
            show("divided " + p[0] + " / " + p[1], () -> p[0].dividedBy(p[1]));
        }
        show("divided null", () -> Duration.ZERO.dividedBy(null));

        for (Duration d : new Duration[] {Duration.ofNanos(Long.MIN_VALUE), Duration.ofNanos(Long.MIN_VALUE).minusNanos(1),
                Duration.ofNanos(Long.MAX_VALUE), Duration.ofNanos(Long.MAX_VALUE).plusNanos(1), Duration.ofSeconds(-9_223_372_036L),
                Duration.ofSeconds(-9_223_372_037L), Duration.ofSeconds(-1, 999_999_999)}) {
            show("nanos " + d, d::toNanos);
        }

        show("of months", () -> Duration.of(1, ChronoUnit.MONTHS));
        show("of forever", () -> Duration.of(1, ChronoUnit.FOREVER));
        show("of estimated custom", () -> Duration.of(1, unit("estimated1h", Duration.ofHours(1), true)));
        show("of zero months", () -> Duration.of(0, ChronoUnit.MONTHS));
        show("plus years", () -> Duration.ZERO.plus(1, ChronoUnit.YEARS));
        show("minus years", () -> Duration.ZERO.minus(1, ChronoUnit.YEARS));
        show("from period", () -> Duration.from(Period.ofMonths(1)));
        show("from period days", () -> Duration.from(Period.ofDays(2)));

        show("instant weeks", () -> Instant.EPOCH.truncatedTo(ChronoUnit.WEEKS));
        show("instant 7min", () -> Instant.EPOCH.truncatedTo(unit("7min", Duration.ofMinutes(7), false)));
        show("local time weeks", () -> LocalTime.NOON.truncatedTo(ChronoUnit.WEEKS));
        show("local time 7min", () -> LocalTime.NOON.truncatedTo(unit("7min", Duration.ofMinutes(7), false)));
        show("local date-time weeks", () -> LocalDateTime.of(2024, 1, 1, 0, 0).truncatedTo(ChronoUnit.WEEKS));
        show("offset time weeks", () -> OffsetTime.of(LocalTime.NOON, ZoneOffset.UTC).truncatedTo(ChronoUnit.WEEKS));
        show("offset date-time weeks", () -> OffsetDateTime.of(2024, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC).truncatedTo(ChronoUnit.WEEKS));
        show("zoned date-time weeks", () -> ZonedDateTime.of(2024, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC).truncatedTo(ChronoUnit.WEEKS));

        for (String text : new String[] {"-1", "+12345", "1", "12", "123", "+1", "-0", "0", "+0", "00001", "-0001", "12345",
                "123456789", "+999999999", "+1000000000", "-999999999", "-1000000000", "1234567890", "+12345678901", "", "+", "-", "1a"}) {
            show("year parse [" + text + "]", () -> Year.parse(text));
        }
    }
}

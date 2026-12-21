import static java.time.temporal.ChronoField.AMPM_OF_DAY;
import static java.time.temporal.ChronoField.CLOCK_HOUR_OF_AMPM;
import static java.time.temporal.ChronoField.CLOCK_HOUR_OF_DAY;
import static java.time.temporal.ChronoField.HOUR_OF_AMPM;
import static java.time.temporal.ChronoField.INSTANT_SECONDS;
import static java.time.temporal.ChronoField.MICRO_OF_DAY;
import static java.time.temporal.ChronoField.MICRO_OF_SECOND;
import static java.time.temporal.ChronoField.MILLI_OF_DAY;
import static java.time.temporal.ChronoField.MILLI_OF_SECOND;
import static java.time.temporal.ChronoField.MINUTE_OF_DAY;
import static java.time.temporal.ChronoField.MINUTE_OF_HOUR;
import static java.time.temporal.ChronoField.NANO_OF_DAY;
import static java.time.temporal.ChronoField.NANO_OF_SECOND;
import static java.time.temporal.ChronoField.PROLEPTIC_MONTH;
import static java.time.temporal.ChronoField.SECOND_OF_DAY;

import java.text.ParsePosition;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.chrono.ThaiBuddhistChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.format.TextStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalField;
import java.time.temporal.TemporalQueries;
import java.time.temporal.TemporalUnit;
import java.time.temporal.ValueRange;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The texts of a parse that fails: two fields that disagree, and parsed fields that do not make the
 * type asked for. A parsed object prints its fields in an order the JVM does not specify, so every
 * line here has at most one field left to print.
 */
public class TimeParseMessages {
    static void show(String label, Supplier<?> action) {
        try {
            System.out.println(label + " -> " + action.get());
        } catch (RuntimeException e) {
            System.out.println(label + " -> " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    static DateTimeFormatter pattern(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.US);
    }

    /** Fields and patterns separated by spaces. */
    static DateTimeFormatter of(Object... parts) {
        DateTimeFormatterBuilder builder = new DateTimeFormatterBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                builder.appendLiteral(' ');
            }
            if (parts[i] instanceof TemporalField field) {
                builder.appendValue(field);
            } else {
                builder.appendPattern((String) parts[i]);
            }
        }
        return builder.toFormatter(Locale.US);
    }

    static void conflict(String text, Object... parts) {
        show(text, () -> of(parts).parse(text));
    }

    /** A user's field that only a date-time supports. */
    static final class OfDateTime implements TemporalField {
        @Override
        public TemporalUnit getBaseUnit() {
            return ChronoUnit.DAYS;
        }

        @Override
        public TemporalUnit getRangeUnit() {
            return ChronoUnit.FOREVER;
        }

        @Override
        public ValueRange range() {
            return ValueRange.of(0, 100);
        }

        @Override
        public boolean isDateBased() {
            return false;
        }

        @Override
        public boolean isTimeBased() {
            return false;
        }

        @Override
        public boolean isSupportedBy(TemporalAccessor temporal) {
            System.out.println("  asked about " + temporal);
            return temporal instanceof LocalDateTime;
        }

        @Override
        public ValueRange rangeRefinedBy(TemporalAccessor temporal) {
            return range();
        }

        @Override
        public long getFrom(TemporalAccessor temporal) {
            return 7;
        }

        @Override
        public <R extends Temporal> R adjustInto(R temporal, long value) {
            return temporal;
        }

        @Override
        public String toString() {
            return "Seven";
        }
    }

    static void conflicts() {
        show("weekday", () -> LocalDate.parse("Monday 2024-03-05", pattern("EEEE uuuu-MM-dd")));
        show("RFC 1123", () -> ZonedDateTime.parse("Mon, 5 Mar 2024 10:00:00 GMT", DateTimeFormatter.RFC_1123_DATE_TIME));
        show("day of year", () -> LocalDate.parse("2024-03-05 100", pattern("uuuu-MM-dd D")));
        show("quarter", () -> LocalDate.parse("2024-03-05 3", pattern("uuuu-MM-dd Q")));
        show("era", () -> LocalDate.parse("2024-03-05 BC", pattern("uuuu-MM-dd G")));
        show("year of era", () -> LocalDate.parse("2024-03-05 2023", pattern("uuuu-MM-dd yyyy")));
        show("proleptic month", () -> of("uuuu-MM-dd", PROLEPTIC_MONTH).parse("2024-03-05 5"));
        show("month twice", () -> LocalDate.parse("2024-03-05 04", pattern("uuuu-MM-dd MM")));
        show("hour twice", () -> LocalTime.parse("10:15 11", pattern("HH:mm HH")));
        show("am pm", () -> LocalTime.parse("10:15 PM", pattern("HH:mm a")));
        show("hour of am pm", () -> LocalTime.parse("10:15 3", pattern("HH:mm K")));
        show("date and time", () -> LocalDateTime.parse("Mon 2024-03-05 10:15", pattern("EEE uuuu-MM-dd HH:mm")));
        for (String text : new String[] {"2024-03-05 10 5", "2024-03-05 10 7"}) {
            show("user field " + text, () -> of("uuuu-MM-dd", "HH", new OfDateTime()).parse(text));
        }
        show("user field date only", () -> of("uuuu-MM-dd", new OfDateTime()).parse("2024-03-05 5"));

        conflict("10 3", "HH", CLOCK_HOUR_OF_DAY);
        conflict("10 3", HOUR_OF_AMPM, CLOCK_HOUR_OF_AMPM);
        conflict("10 1 3", "HH", AMPM_OF_DAY, HOUR_OF_AMPM);
        conflict("10 5", NANO_OF_SECOND, NANO_OF_DAY);
        conflict("10 5", SECOND_OF_DAY, MICRO_OF_DAY);
        conflict("10 5", MICRO_OF_SECOND, MICRO_OF_DAY);
        conflict("10 5", SECOND_OF_DAY, MILLI_OF_DAY);
        conflict("10 5", MILLI_OF_SECOND, MILLI_OF_DAY);
        conflict("10 5", "HH", SECOND_OF_DAY);
        conflict("10 5", "mm", SECOND_OF_DAY);
        conflict("10 5", "ss", SECOND_OF_DAY);
        conflict("10 5", "mm", MINUTE_OF_DAY);
        conflict("5 7000", MILLI_OF_SECOND, MICRO_OF_SECOND);
        conflict("5 7000000", MICRO_OF_SECOND, NANO_OF_SECOND);
        conflict("5 7000000", MILLI_OF_SECOND, NANO_OF_SECOND);
        conflict("2024-03-05 5 +00:00 0", "uuuu-MM-dd", SECOND_OF_DAY, "xxx", INSTANT_SECONDS);
        conflict("2024-03-05 +00:00 0", "uuuu-MM-dd", "xxx", INSTANT_SECONDS);
        conflict("5 +00:00 0", MINUTE_OF_HOUR, "xxx", INSTANT_SECONDS);
    }

    static void unresolved() {
        show("year", () -> LocalDate.parse("2024", pattern("uuuu")));
        show("minute", () -> LocalTime.parse("15", pattern("mm")));
        show("hour", () -> LocalDate.parse("10:00", pattern("HH:mm")));
        show("date", () -> LocalDateTime.parse("2024-03-05", pattern("uuuu-MM-dd")));
        show("zoned", () -> ZonedDateTime.parse("2024-03-05T10:00", DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        show("offset", () -> OffsetDateTime.parse("2024-03-05T10:00", DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        show("offset time", () -> OffsetTime.parse("10:00", pattern("HH:mm")));
        show("instant", () -> pattern("uuuu-MM-dd").parse("2024-03-05", Instant::from));
        show("year month", () -> YearMonth.parse("05", pattern("MM")));
        show("month day", () -> MonthDay.parse("2024", pattern("uuuu")));
        show("year of month", () -> Year.parse("05", pattern("MM")));
        show("nothing", () -> LocalDate.parse("x", pattern("'x'")));
        show("offset only", () -> LocalDate.parse("+01:00", pattern("xxx")));
        show("zone", () -> LocalDate.parse("2024 Europe/Paris", pattern("uuuu VV")));
        show("override zone", () -> LocalDate.parse("2024", pattern("uuuu").withZone(ZoneId.of("Europe/Paris"))));
        show("chronology", () -> LocalTime.parse("2567", pattern("uuuu").withChronology(ThaiBuddhistChronology.INSTANCE)));
        show("long text", () -> LocalDate.parse("2024 " + "x".repeat(80), pattern("uuuu '" + "x".repeat(80) + "'")));
        show("best", () -> pattern("uuuu").parseBest("2024", LocalDate::from, LocalDateTime::from));

        TemporalAccessor year = pattern("uuuu").parse("2024");
        System.out.println(year.getClass().getName());
        System.out.println(year);
        System.out.println(pattern("uuuu-MM-dd VV").parse("2024-03-05 Europe/Paris"));
        System.out.println(pattern("HH VV").parse("10 Europe/Paris"));
        System.out.println(pattern("HH").withResolverStyle(ResolverStyle.LENIENT).parse("49"));
        System.out.println(pattern("uuuu-MM-dd HH").withResolverStyle(ResolverStyle.LENIENT).parse("2024-03-05 49"));
        show("get missing", () -> year.get(ChronoField.DAY_OF_MONTH));
        show("getLong missing", () -> year.getLong(ChronoField.DAY_OF_MONTH));
        show("LocalDate", () -> LocalDate.from(year));
        show("LocalDateTime", () -> LocalDateTime.from(year));
        show("OffsetDateTime", () -> OffsetDateTime.from(year));
        show("Month", () -> Month.from(year));
        show("DayOfWeek", () -> DayOfWeek.from(year));
        show("ZoneId", () -> ZoneId.from(year));
        show("ZoneOffset", () -> ZoneOffset.from(year));
        show("Month of a time", () -> Month.from(LocalTime.NOON));
        show("ZoneId of a date", () -> ZoneId.from(LocalDate.of(1970, 1, 1)));
    }

    /** Zone names parse to the zone the JDK picks for them, and a standard name takes the later offset of an overlap. */
    static void zoneNames() {
        for (String name : new String[] {"EST", "EDT", "ET", "PST", "CST", "BST", "IST", "JST", "CET", "GMT", "UTC", "Z",
                "Eastern Standard Time", "Eastern Daylight Time", "Eastern Time", "Central European Time", "Europe/Paris",
                "Coordinated Universal Time", "Cuba", "EST5EDT", "UTC+1", "Etc/GMT+1", "ESTx", "est", "QQQ", ""}) {
            for (String pattern : new String[] {"z", "zzzz"}) {
                show(pattern + " [" + name + "]", () -> {
                    ParsePosition position = new ParsePosition(0);
                    TemporalAccessor parsed = pattern(pattern).parseUnresolved(name, position);
                    return parsed + " " + position.getIndex() + " " + position.getErrorIndex();
                });
            }
        }
        show("lower case", () -> new DateTimeFormatterBuilder().parseCaseInsensitive().appendZoneText(TextStyle.SHORT)
                .toFormatter(Locale.US).parse("est").query(TemporalQueries.zoneId()));
        show("preferred", () -> new DateTimeFormatterBuilder()
                .appendZoneText(TextStyle.SHORT, Set.of(ZoneId.of("America/Havana"))).toFormatter(Locale.US).parse("CST")
                .query(TemporalQueries.zoneId()));
        for (String name : new String[] {"EST", "EDT", "ET", "America/New_York"}) {
            show("overlap " + name, () -> ZonedDateTime.parse("2020-11-01 01:30 " + name, pattern("uuuu-MM-dd HH:mm z")));
            show("july " + name, () -> ZonedDateTime.parse("2020-07-01 12:00 " + name, pattern("uuuu-MM-dd HH:mm z")));
        }
        DateTimeFormatter instantAndZone = new DateTimeFormatterBuilder().appendInstant().appendLiteral(' ')
                .appendZoneId().toFormatter(Locale.US);
        for (String text : new String[] {"2020-11-01T05:30:00Z America/New_York", "2020-11-01T06:30:00Z America/New_York",
                "2020-07-01T00:00:00Z +03:00"}) {
            show("instant and zone " + text, () -> {
                TemporalAccessor parsed = instantAndZone.parse(text);
                return Instant.from(parsed) + " " + ZoneOffset.from(parsed) + " " + ZonedDateTime.from(parsed);
            });
        }
        show("instant and wrong offset", () -> new DateTimeFormatterBuilder().appendInstant().appendLiteral(' ')
                .appendPattern("xxx VV").toFormatter(Locale.US).parse("2020-07-01T00:00:00Z +05:00 Europe/Paris"));
        for (long second : new long[] {7, 3600}) {
            show("nano of day and second of day " + second,
                    () -> of(NANO_OF_DAY, SECOND_OF_DAY).parse("1 " + second));
        }
        show("nano of day and minute", () -> of(NANO_OF_DAY, MINUTE_OF_HOUR).parse("3723000000001 9"));
        show("nano of day and hour", () -> of(NANO_OF_DAY, CLOCK_HOUR_OF_DAY).parse("3723000000001 9"));
    }

    public static void main(String[] args) {
        conflicts();
        unresolved();
        zoneNames();
    }
}

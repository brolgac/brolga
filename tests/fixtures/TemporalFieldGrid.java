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
import java.time.chrono.ChronoLocalDate;
import java.time.chrono.IsoEra;
import java.time.chrono.JapaneseDate;
import java.time.chrono.JapaneseEra;
import java.time.chrono.MinguoDate;
import java.time.chrono.ThaiBuddhistDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.time.temporal.JulianFields;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalField;
import java.time.temporal.TemporalQueries;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/** Every date and time class asked for every field: whether it has it, its value both ways, and its range. */
public class TemporalFieldGrid {
    /** Has the seconds of an instant and nothing else, on the interface's own default methods. */
    record Seconds(long seconds) implements TemporalAccessor {
        @Override
        public boolean isSupported(TemporalField field) {
            return field == ChronoField.INSTANT_SECONDS || field == ChronoField.SECOND_OF_DAY;
        }

        @Override
        public long getLong(TemporalField field) {
            return seconds;
        }
    }

    static String answer(Supplier<Object> question) {
        try {
            return String.valueOf(question.get());
        } catch (RuntimeException e) {
            return e.toString();
        }
    }

    public static void main(String[] args) {
        LocalDateTime when = LocalDateTime.of(2024, 2, 29, 13, 45, 30, 123_456_789);
        LocalDate date = when.toLocalDate();
        ZoneOffset offset = ZoneOffset.ofHoursMinutes(-3, -30);
        TemporalAccessor[] all = {date, when.toLocalTime(), when, when.toInstant(offset), when.atOffset(offset),
            when.atOffset(offset).toOffsetTime(), when.atZone(ZoneId.of("Europe/Paris")), Year.of(2024), YearMonth.from(when),
            MonthDay.from(when), offset, DayOfWeek.THURSDAY, Month.FEBRUARY, IsoEra.CE, JapaneseEra.REIWA, MinguoDate.from(date),
            ThaiBuddhistDate.from(date), JapaneseDate.from(date), MinguoDate.from(date).atTime(LocalTime.NOON),
            ThaiBuddhistDate.from(date).atTime(LocalTime.NOON).atZone(offset), LocalDate.of(-44, 3, 15), Year.of(-5),
            Instant.ofEpochSecond(-1, 1), new Seconds(86_401), new Seconds(5_000_000_000L)};
        List<TemporalField> fields = new ArrayList<>(List.of(ChronoField.values()));
        fields.addAll(List.of(IsoFields.DAY_OF_QUARTER, IsoFields.QUARTER_OF_YEAR, IsoFields.WEEK_OF_WEEK_BASED_YEAR,
                IsoFields.WEEK_BASED_YEAR, JulianFields.JULIAN_DAY, JulianFields.MODIFIED_JULIAN_DAY, JulianFields.RATA_DIE));
        for (TemporalAccessor each : all) {
            System.out.println("== " + each.getClass().getSimpleName() + " " + each);
            for (TemporalField field : fields) {
                System.out.println(field + " " + each.isSupported(field) + " | " + answer(() -> each.get(field)) + " | "
                        + answer(() -> each.getLong(field)) + " | " + answer(() -> each.range(field)));
            }
        }
        // The same fields set on dates of other calendars, and read from text.
        for (ChronoLocalDate each : new ChronoLocalDate[] {date, MinguoDate.from(date), ThaiBuddhistDate.from(date),
                JapaneseDate.from(date)}) {
            System.out.println(each + " | " + answer(() -> each.with(IsoFields.DAY_OF_QUARTER, 90)) + " | "
                    + answer(() -> each.with(IsoFields.QUARTER_OF_YEAR, 3)) + " | "
                    + answer(() -> each.with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, 30)) + " | "
                    + answer(() -> each.with(IsoFields.WEEK_BASED_YEAR, 2020)) + " | " + answer(() -> each.with(JulianFields.RATA_DIE, 738_000)));
            System.out.println(each + " | " + answer(() -> each.plus(3, IsoFields.QUARTER_YEARS)) + " | "
                    + answer(() -> each.plus(1, IsoFields.WEEK_BASED_YEARS)) + " | "
                    + answer(() -> each.until(each.plus(400, ChronoUnit.DAYS), IsoFields.QUARTER_YEARS)) + " | "
                    + answer(() -> each.until(each.plus(400, ChronoUnit.DAYS), IsoFields.WEEK_BASED_YEARS)));
            for (ResolverStyle style : ResolverStyle.values()) {
                DateTimeFormatter quarters = new DateTimeFormatterBuilder().appendValue(ChronoField.YEAR).appendLiteral('/')
                        .appendValue(IsoFields.QUARTER_OF_YEAR).appendLiteral('/').appendValue(IsoFields.DAY_OF_QUARTER)
                        .toFormatter(Locale.ROOT).withChronology(each.getChronology()).withResolverStyle(style);
                DateTimeFormatter weeks = new DateTimeFormatterBuilder().appendValue(IsoFields.WEEK_BASED_YEAR).appendLiteral('/')
                        .appendValue(IsoFields.WEEK_OF_WEEK_BASED_YEAR).appendLiteral('/').appendValue(ChronoField.DAY_OF_WEEK)
                        .toFormatter(Locale.ROOT).withChronology(each.getChronology()).withResolverStyle(style);
                System.out.println(style + " " + answer(() -> quarters.parse("113/1/91").query(TemporalQueries.localDate())) + " | "
                        + answer(() -> weeks.parse("2024/9/4").query(TemporalQueries.localDate())));
                System.out.println(style + " " + answer(() -> quarters.parse("113/9/200").query(TemporalQueries.localDate())) + " | "
                        + answer(() -> weeks.parse("2024/99/9").query(TemporalQueries.localDate())));
            }
        }
    }
}

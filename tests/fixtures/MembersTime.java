import java.text.ParsePosition;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.chrono.Chronology;
import java.time.chrono.IsoChronology;
import java.time.chrono.IsoEra;
import java.time.chrono.JapaneseChronology;
import java.time.chrono.JapaneseEra;
import java.time.chrono.MinguoChronology;
import java.time.chrono.MinguoEra;
import java.time.chrono.ThaiBuddhistChronology;
import java.time.chrono.ThaiBuddhistDate;
import java.time.chrono.ThaiBuddhistEra;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.ValueRange;
import java.util.Arrays;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;

/** Members of java.time, Calendar, ParsePosition and Pattern, called by their own type. */
public class MembersTime {
    static void show(String label, Callable<?> action) {
        try {
            System.out.println(label + ": " + action.call());
        } catch (NullPointerException e) {
            System.out.println(label + ": NullPointerException");
        } catch (Exception e) {
            System.out.println(label + ": " + e);
        }
    }

    static void ranges() {
        ValueRange range = ValueRange.of(1, 28, 31);
        System.out.println(range + " " + range.checkValidValue(1, ChronoField.DAY_OF_MONTH) + " "
                + range.checkValidValue(31, ChronoField.DAY_OF_MONTH));
        show("above", () -> range.checkValidValue(32, ChronoField.DAY_OF_MONTH));
        show("below", () -> range.checkValidValue(0, ChronoField.DAY_OF_MONTH));
        show("no field", () -> range.checkValidValue(Long.MIN_VALUE, null));
        show("another field", () -> range.checkValidValue(-5, IsoFields.QUARTER_OF_YEAR));
        TemporalAccessor[] all = {LocalDate.of(2024, 2, 10), LocalDate.of(2023, 2, 10), LocalTime.NOON, LocalDateTime.of(-4, 2, 1, 0, 0),
            Year.of(2024), YearMonth.of(2023, 2), DayOfWeek.MONDAY, Instant.EPOCH, ZoneOffset.UTC};
        ChronoField[] fields = {ChronoField.DAY_OF_MONTH, ChronoField.DAY_OF_YEAR, ChronoField.ALIGNED_WEEK_OF_MONTH,
            ChronoField.YEAR_OF_ERA, ChronoField.HOUR_OF_DAY, ChronoField.EPOCH_DAY, ChronoField.DAY_OF_WEEK,
            ChronoField.NANO_OF_SECOND, ChronoField.OFFSET_SECONDS};
        for (TemporalAccessor each : all) {
            for (ChronoField field : fields) {
                show(each.getClass().getSimpleName() + " " + each + " " + field, () -> each.range(field));
            }
        }
    }

    static void epochDay() {
        ChronoField field = ChronoField.EPOCH_DAY;
        System.out.println(field + " " + field.range() + " " + field.getBaseUnit() + " " + field.getRangeUnit() + " "
                + field.isDateBased() + " " + field.isTimeBased() + " " + field.ordinal());
        System.out.println(LocalDate.of(1969, 12, 31).getLong(field) + " " + LocalDate.MIN.getLong(field) + " "
                + LocalDate.EPOCH.with(field, 19000) + " " + LocalDate.MAX.getLong(field));
        show("get", () -> LocalDate.EPOCH.get(field));
        show("with past the end", () -> LocalDate.EPOCH.with(field, 365241780472L));
    }

    static void chronologies() {
        Chronology[] all = {IsoChronology.INSTANCE, MinguoChronology.INSTANCE, ThaiBuddhistChronology.INSTANCE,
            JapaneseChronology.INSTANCE};
        long[][] years = {{-4, 0, 4, 1900, 2000, 2023, 2024, 999999999L}, {-1911, 89, 112, 113, 0}, {2543, 2566, 2567, 0, 543},
            {1900, 2000, 2023, 2024}};
        for (int i = 0; i < all.length; i++) {
            StringBuilder line = new StringBuilder(all[i].getId());
            for (long year : years[i]) {
                line.append(' ').append(year).append(all[i].isLeapYear(year) ? "+" : "-");
            }
            System.out.println(line);
        }
        Chronology iso = IsoChronology.INSTANCE;
        System.out.println(iso.prolepticYear(IsoEra.CE, 2024) + " " + iso.prolepticYear(IsoEra.BCE, 1) + " "
                + iso.prolepticYear(IsoEra.BCE, 5));
        System.out.println(all[1].prolepticYear(MinguoEra.ROC, 113) + " " + all[1].prolepticYear(MinguoEra.BEFORE_ROC, 1));
        System.out.println(all[2].prolepticYear(ThaiBuddhistEra.BE, 2567) + " " + all[2].prolepticYear(ThaiBuddhistEra.BEFORE_BE, 1));
        System.out.println(all[3].prolepticYear(JapaneseEra.REIWA, 6) + " " + all[3].prolepticYear(JapaneseEra.SHOWA, 64));
        show("the era of another calendar", () -> iso.prolepticYear(MinguoEra.ROC, 1));
        show("a year past the era", () -> all[3].prolepticYear(JapaneseEra.SHOWA, 65));
    }

    static void comparisons() {
        LocalDate date = LocalDate.of(2024, 3, 1);
        System.out.println(date.compareTo(LocalDate.of(2024, 3, 1)) + " " + date.compareTo(LocalDate.of(2020, 3, 1)) + " "
                + date.compareTo(LocalDate.of(2024, 5, 1)) + " " + date.compareTo(LocalDate.of(2024, 3, 31)) + " "
                + Integer.signum(date.compareTo(ThaiBuddhistDate.from(date))) + " "
                + Integer.signum(date.compareTo(ThaiBuddhistDate.from(date.plusDays(1)))));
        Instant instant = Instant.ofEpochSecond(5, 10);
        System.out.println(instant.compareTo(Instant.ofEpochSecond(5, 10)) + " "
                + Integer.signum(instant.compareTo(Instant.ofEpochSecond(5, 11))) + " "
                + Integer.signum(instant.compareTo(Instant.ofEpochSecond(4, 999_999_999))) + " "
                + Integer.signum(Instant.MIN.compareTo(Instant.MAX)) + " " + instant.compareTo(Instant.ofEpochSecond(5, 4)));
    }

    static void parseExceptions() {
        DateTimeParseException e = new DateTimeParseException("bad text", new StringBuilder("12:xx"), 3);
        System.out.println(e + " | " + e.getParsedString() + " | " + e.getErrorIndex() + " | " + e.getCause());
        DateTimeException parent = e;
        System.out.println(parent.getMessage());
        show("no text", () -> new DateTimeParseException("m", null, 0));
        ParsePosition position = new ParsePosition(2);
        position.setIndex(7);
        position.setErrorIndex(3);
        System.out.println(position + " " + position.getIndex());
        position.setIndex(-1);
        ParsePosition same = new ParsePosition(-1);
        System.out.println(position.equals(same) + " " + same + " " + position.hashCode());
        same.setErrorIndex(3);
        System.out.println(position.equals(same) + " " + (position.hashCode() == same.hashCode()));
    }

    static void calendars() {
        Calendar calendar = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        calendar.clear();
        calendar.set(2024, Calendar.JANUARY, 31, 23, 30, 0);
        int[][] steps = {{Calendar.MONTH, 1}, {Calendar.MONTH, -2}, {Calendar.YEAR, -1}, {Calendar.DAY_OF_MONTH, 70},
            {Calendar.HOUR, 13}, {Calendar.WEEK_OF_YEAR, -6}, {Calendar.MILLISECOND, -1}, {Calendar.AM_PM, 3},
            {Calendar.DAY_OF_WEEK, 0}, {Calendar.ERA, 0}, {Calendar.MINUTE, Integer.MAX_VALUE}};
        for (int[] step : steps) {
            calendar.add(step[0], step[1]);
            System.out.println(step[0] + " " + step[1] + " " + Instant.ofEpochMilli(calendar.getTimeInMillis()));
        }
        show("add to the zone", () -> {
            calendar.add(Calendar.ZONE_OFFSET, 1);
            return "added";
        });
        show("add to no field", () -> {
            calendar.add(Calendar.FIELD_COUNT, 1);
            return "added";
        });
    }

    static void patterns() {
        String[][] cases = {{",", "a,b,,c,,"}, {",", ",a"}, {",", ""}, {"", "abc"}, {"\\s*[;|]\\s*", "a ; b|c  |"},
            {"(x)|y", "1x2y3"}, {"(?=b)", "abab"}, {"b*", "abbbac"}, {",", ",,,"}};
        for (String[] each : cases) {
            String[] parts = Pattern.compile(each[0]).split(each[1]);
            System.out.println(each[0] + " on " + each[1] + " " + parts.length + " " + Arrays.toString(parts));
        }
        System.out.println(Arrays.toString(Pattern.compile("-").split(new StringBuilder("1-2-3"))));
    }

    public static void main(String[] args) {
        ranges();
        epochDay();
        chronologies();
        comparisons();
        parseExceptions();
        calendars();
        patterns();
    }
}

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.chrono.ThaiBuddhistDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalField;
import java.time.temporal.TemporalUnit;
import java.time.temporal.UnsupportedTemporalTypeException;
import java.time.temporal.ValueRange;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * A user field and a user unit that rely on the interfaces' default methods: a field that parses
 * and formats dates, and a unit asked which temporals it supports.
 */
public class TimeUserTemporals {
    static final class DecadeOfCentury implements TemporalField {
        @Override
        public TemporalUnit getBaseUnit() {
            return ChronoUnit.DECADES;
        }

        @Override
        public TemporalUnit getRangeUnit() {
            return ChronoUnit.CENTURIES;
        }

        @Override
        public ValueRange range() {
            return ValueRange.of(0, 9);
        }

        @Override
        public boolean isDateBased() {
            return true;
        }

        @Override
        public boolean isTimeBased() {
            return false;
        }

        @Override
        public boolean isSupportedBy(TemporalAccessor temporal) {
            return temporal.isSupported(ChronoField.YEAR);
        }

        @Override
        public ValueRange rangeRefinedBy(TemporalAccessor temporal) {
            return range();
        }

        @Override
        public long getFrom(TemporalAccessor temporal) {
            return Math.floorMod(temporal.getLong(ChronoField.YEAR), 100) / 10;
        }

        @SuppressWarnings("unchecked")
        @Override
        public <R extends Temporal> R adjustInto(R temporal, long newValue) {
            long year = temporal.getLong(ChronoField.YEAR);
            return (R) temporal.with(ChronoField.YEAR, year + (newValue - getFrom(temporal)) * 10);
        }

        @Override
        public String toString() {
            return "DecadeOfCentury";
        }
    }

    /** A fortnight, which answers {@code isSupportedBy} with the default. */
    static final class Fortnights implements TemporalUnit {
        @Override
        public Duration getDuration() {
            return Duration.ofDays(14);
        }

        @Override
        public boolean isDurationEstimated() {
            return false;
        }

        @Override
        public boolean isDateBased() {
            System.out.println("  isDateBased");
            return true;
        }

        @Override
        public boolean isTimeBased() {
            System.out.println("  isTimeBased");
            return false;
        }

        @SuppressWarnings("unchecked")
        @Override
        public <R extends Temporal> R addTo(R temporal, long amount) {
            System.out.println("  addTo " + temporal + " " + amount);
            return (R) temporal.plus(14 * amount, ChronoUnit.DAYS);
        }

        @Override
        public long between(Temporal start, Temporal end) {
            return start.until(end, ChronoUnit.DAYS) / 14;
        }

        @Override
        public String toString() {
            return "Fortnights";
        }
    }

    /** A temporal whose {@code plus} fails as told, in each direction. */
    static final class Failing implements Temporal {
        private final RuntimeException forwards;
        private final RuntimeException backwards;

        Failing(RuntimeException forwards, RuntimeException backwards) {
            this.forwards = forwards;
            this.backwards = backwards;
        }

        @Override
        public boolean isSupported(TemporalUnit unit) {
            return false;
        }

        @Override
        public boolean isSupported(TemporalField field) {
            return false;
        }

        @Override
        public long getLong(TemporalField field) {
            throw new UnsupportedTemporalTypeException("no fields");
        }

        @Override
        public Temporal with(TemporalField field, long value) {
            return this;
        }

        @Override
        public Temporal plus(long amount, TemporalUnit unit) {
            System.out.println("  plus " + amount + " " + unit);
            RuntimeException failure = amount > 0 ? forwards : backwards;
            if (failure != null) {
                throw failure;
            }
            return this;
        }

        @Override
        public long until(Temporal end, TemporalUnit unit) {
            return 0;
        }

        @Override
        public String toString() {
            return "Failing(" + forwards + ", " + backwards + ")";
        }
    }

    static void print(String label, Supplier<Object> body) {
        System.out.println(label);
        try {
            System.out.println(" -> " + body.get());
        } catch (DateTimeParseException e) {
            System.out.println(" threw " + e.getClass().getName());
        } catch (DateTimeException e) {
            System.out.println(" threw " + e.getClass().getName() + ": " + e.getMessage());
        } catch (NullPointerException e) {
            System.out.println(" threw NullPointerException " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        TemporalField decade = new DecadeOfCentury();
        DateTimeFormatter dated = new DateTimeFormatterBuilder()
                .appendPattern("yyyy-MM-dd ")
                .appendValue(decade)
                .toFormatter(Locale.US);
        print("parse date", () -> LocalDate.parse("2024-03-04 2", dated));
        print("parse date, any decade", () -> LocalDate.parse("2024-03-04 7", dated));
        DateTimeFormatter alone = new DateTimeFormatterBuilder().appendValue(decade).toFormatter(Locale.US);
        print("parse field alone", () -> alone.parse("5").getLong(decade));
        print("parse field alone as a date", () -> LocalDate.parse("5", alone));
        print("format", () -> dated.format(LocalDate.of(1987, 6, 5)));
        print("get", () -> LocalDate.of(1987, 6, 5).get(decade));
        print("with", () -> LocalDate.of(1987, 6, 5).with(decade, 1));
        print("display name", () -> decade.getDisplayName(Locale.FRANCE));
        print("display name of null", () -> decade.getDisplayName(null));
        print("resolve", () -> {
            Map<TemporalField, Long> values = new HashMap<>();
            values.put(decade, 5L);
            TemporalAccessor resolved = decade.resolve(values, LocalDate.of(2000, 1, 1), ResolverStyle.STRICT);
            return resolved + " " + values;
        });
        print("resolve nulls", () -> decade.resolve(null, null, null));

        TemporalUnit fortnights = new Fortnights();
        Temporal[] temporals = {
            LocalDate.of(2024, 1, 31),
            ThaiBuddhistDate.of(2500, 1, 1),
            LocalTime.of(23, 0),
            LocalDateTime.of(2024, 1, 1, 0, 0),
            ZonedDateTime.of(2024, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
            ThaiBuddhistDate.of(2500, 1, 1).atTime(LocalTime.NOON),
            ThaiBuddhistDate.of(2500, 1, 1).atTime(LocalTime.NOON).atZone(ZoneOffset.UTC),
            OffsetDateTime.of(2024, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
            OffsetTime.of(1, 0, 0, 0, ZoneOffset.UTC),
            Instant.EPOCH,
            Year.of(2024),
            YearMonth.of(2024, 2),
        };
        for (Temporal temporal : temporals) {
            print("supported by " + temporal, () -> fortnights.isSupportedBy(temporal));
            print("isSupported " + temporal, () -> temporal.isSupported(fortnights));
        }
        RuntimeException unsupported = new UnsupportedTemporalTypeException("unit");
        RuntimeException invalid = new DateTimeException("range");
        RuntimeException arithmetic = new ArithmeticException("overflow");
        Temporal[] failing = {
            new Failing(null, null),
            new Failing(unsupported, null),
            new Failing(invalid, null),
            new Failing(invalid, invalid),
            new Failing(invalid, unsupported),
            new Failing(arithmetic, null),
            new Failing(arithmetic, arithmetic),
        };
        for (Temporal temporal : failing) {
            print("supported by " + temporal, () -> fortnights.isSupportedBy(temporal));
        }
        print("supported by null", () -> fortnights.isSupportedBy(null));
        print("plus", () -> LocalDate.of(2024, 1, 1).plus(2, fortnights));
        print("between", () -> fortnights.between(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 3, 1)));
    }
}

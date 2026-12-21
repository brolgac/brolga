import java.time.DateTimeException;
import java.time.Instant;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;
import java.time.OffsetTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.chrono.ChronoPeriod;
import java.time.chrono.Chronology;
import java.time.chrono.IsoChronology;
import java.time.chrono.IsoEra;
import java.time.chrono.JapaneseChronology;
import java.time.chrono.JapaneseEra;
import java.time.chrono.MinguoChronology;
import java.time.chrono.MinguoDate;
import java.time.chrono.MinguoEra;
import java.time.chrono.ThaiBuddhistChronology;
import java.time.chrono.ThaiBuddhistEra;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.TemporalUnit;
import java.time.temporal.WeekFields;
import java.time.zone.ZoneRules;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Spliterator;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// java.time members added after Java 8 outside InstantSource: LocalDate.datesUntil, getEra,
// isSupported and toEpochSecond, the chronology epochSecond and isIsoBased, Period.getChronology,
// Era.range, TemporalAdjusters.ofDateAdjuster, WeekFields.WEEK_BASED_YEARS and ZoneRules.toString.
public class TimeLaterMembers {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            String message = e.getMessage();
            boolean helpful = e instanceof NullPointerException && (message == null || message.startsWith("Cannot invoke"));
            System.out.println(label + ": threw " + e.getClass().getName() + (helpful ? "" : ": " + message));
        }
    }

    static String spliterator(Stream<LocalDate> stream) {
        Spliterator<LocalDate> s = stream.spliterator();
        Spliterator<LocalDate> half = s.trySplit();
        return Integer.toHexString(s.characteristics()) + " estimate=" + s.estimateSize() + " exact=" + s.getExactSizeIfKnown()
                + " split=" + (half == null ? "none" : Integer.toHexString(half.characteristics()) + " " + half.estimateSize());
    }

    public static void main(String[] args) {
        LocalDate d = LocalDate.of(2024, 1, 31);

        show("until", () -> d.datesUntil(LocalDate.of(2024, 2, 3)).toList());
        show("until empty", () -> d.datesUntil(d).toList());
        show("until before", () -> d.datesUntil(LocalDate.of(2024, 1, 1)).toList());
        show("until null", () -> d.datesUntil(null));
        show("until big count", () -> LocalDate.MIN.datesUntil(LocalDate.MAX).count());
        show("until step months", () -> d.datesUntil(LocalDate.of(2024, 6, 1), Period.ofMonths(1)).toList());
        show("until step negative months", () -> d.datesUntil(LocalDate.of(2023, 8, 1), Period.ofMonths(-1)).toList());
        show("until step zero", () -> d.datesUntil(LocalDate.of(2024, 6, 1), Period.ZERO));
        show("until step zero same", () -> d.datesUntil(d, Period.ZERO));
        show("until step wrong sign", () -> d.datesUntil(LocalDate.of(2024, 6, 1), Period.ofDays(-1)));
        show("until step wrong sign 2", () -> d.datesUntil(LocalDate.of(2023, 6, 1), Period.ofDays(1)));
        show("until step opposite", () -> d.datesUntil(LocalDate.of(2024, 6, 1), Period.of(0, 1, -3)));
        show("until step opposite before", () -> d.datesUntil(LocalDate.of(2023, 6, 1), Period.of(0, 1, -3)));
        show("until step opposite same", () -> d.datesUntil(d, Period.of(0, -1, 3)));
        show("until step years months", () -> d.datesUntil(LocalDate.of(2025, 6, 1), Period.of(1, -11, 0)).toList());
        show("until step null end", () -> d.datesUntil(null, Period.ofDays(1)));
        show("until step null end zero", () -> d.datesUntil(null, Period.ZERO));
        show("until step null end opposite", () -> d.datesUntil(null, Period.of(0, 1, -1)));
        show("until step both null", () -> d.datesUntil(null, null));
        show("until step null step", () -> d.datesUntil(d, null));
        show("until step same", () -> d.datesUntil(d, Period.ofDays(1)).toList());
        show("until step same negative", () -> d.datesUntil(d, Period.ofDays(-1)).toList());
        show("until step leap years", () -> LocalDate.of(2020, 2, 29).datesUntil(LocalDate.of(2030, 1, 1), Period.ofYears(1)).toList());
        show("until step months and days", () -> d.datesUntil(LocalDate.of(2025, 6, 1), Period.of(0, 1, 15)).toList());
        show("until step negative months and days", () -> d.datesUntil(LocalDate.of(2023, 1, 1), Period.of(0, -1, -15)).toList());
        show("until step big years", () -> LocalDate.MIN.datesUntil(LocalDate.MAX, Period.ofYears(100000000)).toList());
        show("until step big days count", () -> LocalDate.MIN.datesUntil(LocalDate.MAX, Period.ofDays(1000000000)).count());
        show("until step big months count", () -> LocalDate.MIN.datesUntil(LocalDate.MAX, Period.ofMonths(1)).count());
        show("until step big negative count", () -> LocalDate.MAX.datesUntil(LocalDate.MIN, Period.ofDays(-7)).count());
        show("until step big mixed count", () -> LocalDate.MIN.datesUntil(LocalDate.MAX, Period.of(100, 100, 100)).count());
        for (Period step : new Period[] {Period.of(1, -12, 0), Period.of(-1, 12, 0), Period.of(1, -12, 5), Period.of(1, -12, -5)}) {
            for (LocalDate end : new LocalDate[] {LocalDate.of(2023, 1, 1), d, LocalDate.of(2025, 6, 1)}) {
                show("until step " + step + " to " + end, () -> d.datesUntil(end, step).limit(4).toList());
            }
        }
        LocalDate march = LocalDate.of(2024, 3, 1);
        show("spliterator until", () -> spliterator(d.datesUntil(march)));
        show("spliterator until step days", () -> spliterator(d.datesUntil(march, Period.ofDays(1))));
        show("spliterator until step week", () -> spliterator(d.datesUntil(march, Period.ofDays(7))));
        show("spliterator until step month", () -> spliterator(d.datesUntil(LocalDate.of(2024, 6, 1), Period.ofMonths(1))));
        show("spliterator until empty", () -> spliterator(d.datesUntil(d)));
        show("spliterator until step empty", () -> spliterator(d.datesUntil(d, Period.ofDays(2))));
        show("until parallel", () -> d.datesUntil(march).parallel().map(LocalDate::toString).collect(Collectors.joining(",")));
        show("until step parallel", () -> d.datesUntil(march, Period.ofDays(3)).parallel().map(LocalDate::toString).collect(Collectors.joining(",")));
        show("until skip limit", () -> d.datesUntil(march, Period.ofDays(3)).skip(3).limit(2).toList());
        show("until sorted", () -> d.datesUntil(LocalDate.of(2024, 2, 3)).sorted(Comparator.reverseOrder()).toList());
        show("until toArray", () -> d.datesUntil(LocalDate.of(2024, 2, 3)).toArray().length);

        show("Instant.until", () -> Instant.parse("2020-01-01T00:00:00.1Z").until(Instant.parse("2024-03-05T10:15:30.9Z")));
        show("Instant.until back", () -> Instant.parse("2024-03-05T10:15:30.9Z").until(Instant.parse("2020-01-01T00:00:00.1Z")));
        show("Instant.until extremes", () -> Instant.MIN.until(Instant.MAX) + " " + Instant.MAX.until(Instant.MIN));
        show("Instant.until nanos", () -> Instant.ofEpochSecond(5, 100).until(Instant.ofEpochSecond(4, 200)));
        show("Instant.until null", () -> Instant.EPOCH.until(null));

        show("era", d::getEra);
        show("era bce", () -> LocalDate.of(-5, 1, 1).getEra());
        show("era class", () -> d.getEra().getClass());
        show("isSupported", () -> {
            List<String> r = new ArrayList<>();
            for (ChronoUnit u : ChronoUnit.values()) {
                r.add(u + "=" + d.isSupported(u));
            }
            r.add(String.valueOf(d.isSupported((TemporalUnit) null)));
            r.add(String.valueOf(d.isSupported(IsoFields.QUARTER_YEARS)));
            r.add(String.valueOf(d.isSupported(IsoFields.WEEK_BASED_YEARS)));
            return r;
        });
        show("LocalDate.toEpochSecond", () -> d.toEpochSecond(LocalTime.of(10, 20, 30), ZoneOffset.ofHours(2)));
        show("LocalDate.toEpochSecond min", () -> LocalDate.MIN.toEpochSecond(LocalTime.MIN, ZoneOffset.MAX));
        show("LocalDate.toEpochSecond max", () -> LocalDate.MAX.toEpochSecond(LocalTime.MAX, ZoneOffset.MIN));
        show("LocalDate.toEpochSecond null time", () -> d.toEpochSecond(null, ZoneOffset.UTC));
        show("LocalDate.toEpochSecond null offset", () -> d.toEpochSecond(LocalTime.NOON, null));
        show("LocalTime.toEpochSecond", () -> LocalTime.of(10, 20, 30).toEpochSecond(d, ZoneOffset.ofHoursMinutesSeconds(-3, -30, -15)));
        show("LocalTime.toEpochSecond null date", () -> LocalTime.NOON.toEpochSecond(null, ZoneOffset.UTC));
        show("LocalTime.toEpochSecond null offset", () -> LocalTime.NOON.toEpochSecond(d, null));
        show("OffsetTime.toEpochSecond", () -> OffsetTime.of(10, 20, 30, 5, ZoneOffset.ofHours(2)).toEpochSecond(d));
        show("OffsetTime.toEpochSecond null", () -> OffsetTime.of(10, 20, 30, 5, ZoneOffset.ofHours(2)).toEpochSecond(null));

        show("Period.getChronology", () -> Period.ofDays(3).getChronology());
        show("Period.getChronology type", () -> {
            IsoChronology c = Period.ofDays(3).getChronology();
            return c.getId();
        });
        show("IsoChronology.period", () -> IsoChronology.INSTANCE.period(1, 2, 3));
        show("IsoChronology.period class", () -> IsoChronology.INSTANCE.period(1, 2, 3).getClass());
        show("Chronology.period", () -> {
            Chronology c = IsoChronology.INSTANCE;
            ChronoPeriod p = c.period(1, 2, 3);
            return p + " " + p.getChronology();
        });
        show("IsoChronology.epochSecond", () -> IsoChronology.INSTANCE.epochSecond(2024, 2, 29, 23, 59, 58, ZoneOffset.ofHours(-5)));
        show("IsoChronology.epochSecond bad date", () -> IsoChronology.INSTANCE.epochSecond(2023, 2, 29, 23, 59, 58, ZoneOffset.ofHours(-5)));
        show("IsoChronology.epochSecond bad hour", () -> IsoChronology.INSTANCE.epochSecond(2023, 2, 28, 24, 59, 58, ZoneOffset.ofHours(-5)));
        show("IsoChronology.epochSecond bad date and hour", () -> IsoChronology.INSTANCE.epochSecond(2023, 2, 29, 24, 0, 0, ZoneOffset.UTC));
        show("IsoChronology.epochSecond year range", () -> IsoChronology.INSTANCE.epochSecond(1000000000, 2, 3, 4, 5, 6, null));
        show("IsoChronology.epochSecond month range", () -> IsoChronology.INSTANCE.epochSecond(2000, 13, 3, 24, 5, 6, ZoneOffset.UTC));
        show("IsoChronology.epochSecond day range null", () -> IsoChronology.INSTANCE.epochSecond(2000, 2, 32, 4, 5, 6, null));
        show("IsoChronology.epochSecond hour range null", () -> IsoChronology.INSTANCE.epochSecond(2000, 2, 3, 24, 5, 6, null));
        show("IsoChronology.epochSecond invalid date null", () -> IsoChronology.INSTANCE.epochSecond(2023, 2, 29, 4, 5, 6, null));
        show("IsoChronology.epochSecond null", () -> IsoChronology.INSTANCE.epochSecond(2023, 2, 28, 23, 59, 58, null));
        show("IsoChronology.epochSecond era", () -> IsoChronology.INSTANCE.epochSecond(IsoEra.BCE, 5, 2, 28, 23, 59, 58, ZoneOffset.UTC));
        show("IsoChronology.epochSecond wrong era", () -> IsoChronology.INSTANCE.epochSecond(JapaneseEra.HEISEI, 5, 2, 28, 23, 59, 58, ZoneOffset.UTC));
        show("IsoChronology.epochSecond wrong era null offset", () -> IsoChronology.INSTANCE.epochSecond(JapaneseEra.HEISEI, 5, 2, 28, 24, 59, 58, null));
        show("IsoChronology.epochSecond era year range", () -> IsoChronology.INSTANCE.epochSecond(IsoEra.CE, 1000000000, 2, 3, 4, 5, 6, ZoneOffset.UTC));
        show("IsoChronology.epochSecond era bad day", () -> IsoChronology.INSTANCE.epochSecond(IsoEra.CE, 2000, 2, 32, 24, 5, 6, null));
        show("IsoChronology.epochSecond null era", () -> IsoChronology.INSTANCE.epochSecond(null, 5, 2, 28, 23, 59, 58, ZoneOffset.UTC));
        for (Chronology c : new Chronology[] {IsoChronology.INSTANCE, JapaneseChronology.INSTANCE, MinguoChronology.INSTANCE,
                ThaiBuddhistChronology.INSTANCE}) {
            String id = c.getId();
            int year = 2000;
            int yearOfEra = 30;
            show(id + " isIsoBased", c::isIsoBased);
            show(id + " epochSecond", () -> c.epochSecond(year, 5, 6, 7, 8, 9, ZoneOffset.ofHours(1)));
            show(id + " epochSecond era", () -> c.epochSecond(c.eras().get(c.eras().size() - 1), yearOfEra, 5, 6, 7, 8, 9, ZoneOffset.ofHours(1)));
            show(id + " epochSecond bad day", () -> c.epochSecond(year, 5, 32, 7, 8, 9, ZoneOffset.ofHours(1)));
            show(id + " epochSecond bad second", () -> c.epochSecond(year, 5, 3, 7, 8, 61, ZoneOffset.ofHours(1)));
            show(id + " epochSecond bad date and hour", () -> c.epochSecond(year, 2, 32, 24, 0, 0, ZoneOffset.UTC));
            show(id + " epochSecond bad date null offset", () -> c.epochSecond(year, 2, 32, 24, 0, 0, null));
            show(id + " epochSecond null era", () -> c.epochSecond(null, yearOfEra, 2, 3, 2, 0, 0, null));
            show(id + " epochSecond other era", () -> c.epochSecond(IsoEra.CE, yearOfEra, 2, 3, 2, 0, 0, ZoneOffset.UTC));
            show(id + " epochSecond bad minute", () -> c.epochSecond(year, 5, 3, 7, 60, 1, ZoneOffset.ofHours(1)));
        }

        show("Era.range", () -> IsoEra.CE.range(ChronoField.ERA));
        show("Era.range year", () -> IsoEra.CE.range(ChronoField.YEAR));
        show("Era.range Japanese", () -> JapaneseEra.HEISEI.range(ChronoField.ERA));
        show("Era.range Japanese year", () -> JapaneseEra.HEISEI.range(ChronoField.YEAR));
        show("Era.range Thai", () -> ThaiBuddhistEra.BE.range(ChronoField.ERA));
        show("Era.range Minguo", () -> MinguoEra.ROC.range(ChronoField.ERA));
        show("Era.range null", () -> IsoEra.CE.range(null));
        show("Era.range iso field", () -> IsoEra.CE.range(IsoFields.QUARTER_OF_YEAR));
        show("Era.range week based year", () -> IsoEra.CE.range(IsoFields.WEEK_BASED_YEAR));
        show("Era.range day of quarter", () -> IsoEra.CE.range(IsoFields.DAY_OF_QUARTER));
        show("Era.range week field", () -> IsoEra.CE.range(WeekFields.ISO.weekOfYear()) + " " + IsoEra.CE.range(WeekFields.ISO.dayOfWeek()));
        show("LocalTime.range quarter", () -> LocalTime.NOON.range(IsoFields.QUARTER_OF_YEAR));
        show("quarter range LocalDate", () -> IsoFields.QUARTER_OF_YEAR.rangeRefinedBy(d) + " " + IsoFields.WEEK_BASED_YEAR.rangeRefinedBy(d));
        show("quarter range LocalTime", () -> IsoFields.QUARTER_OF_YEAR.rangeRefinedBy(LocalTime.NOON));
        show("week based year range LocalTime", () -> IsoFields.WEEK_BASED_YEAR.rangeRefinedBy(LocalTime.NOON));
        show("Month.range quarter", () -> Month.JANUARY.range(IsoFields.QUARTER_OF_YEAR));
        show("DayOfWeek.range quarter", () -> DayOfWeek.MONDAY.range(IsoFields.QUARTER_OF_YEAR));

        show("ofDateAdjuster", () -> LocalDate.of(2024, 2, 27).with(TemporalAdjusters.ofDateAdjuster(x -> x.plusDays(5))));
        show("ofDateAdjuster datetime", () -> LocalDateTime.of(2024, 2, 27, 1, 2, 3).with(TemporalAdjusters.ofDateAdjuster(x -> x.plusDays(5))));
        show("ofDateAdjuster null", () -> TemporalAdjusters.ofDateAdjuster(null));
        show("ofDateAdjuster null result", () -> LocalDate.of(2024, 2, 27).with(TemporalAdjusters.ofDateAdjuster(x -> null)));
        show("ofDateAdjuster time", () -> LocalTime.NOON.with(TemporalAdjusters.ofDateAdjuster(x -> x.plusDays(5))));
        show("ofDateAdjuster minguo", () -> MinguoDate.of(100, 1, 1).with(TemporalAdjusters.ofDateAdjuster(x -> x.plusDays(5))));
        show("ofDateAdjuster zoned", () -> ZonedDateTime.of(2024, 2, 27, 1, 2, 3, 0, ZoneId.of("Europe/Paris"))
                .with(TemporalAdjusters.ofDateAdjuster(x -> x.plusDays(5))));

        show("WEEK_BASED_YEARS", () -> WeekFields.WEEK_BASED_YEARS);
        show("WEEK_BASED_YEARS same", () -> WeekFields.WEEK_BASED_YEARS == IsoFields.WEEK_BASED_YEARS);
        show("WEEK_BASED_YEARS duration", () -> WeekFields.WEEK_BASED_YEARS.getDuration());
        show("weekBasedYear units", () -> WeekFields.ISO.weekOfWeekBasedYear().getBaseUnit() + " "
                + WeekFields.ISO.weekOfWeekBasedYear().getRangeUnit() + " " + WeekFields.ISO.weekBasedYear().getRangeUnit());

        for (String zone : new String[] {"Europe/Paris", "Asia/Tokyo", "America/Argentina/Buenos_Aires", "UTC", "Europe/Dublin",
                "Australia/Lord_Howe", "+02:00", "Z"}) {
            show("ZoneRules " + zone, () -> ZoneId.of(zone).getRules().toString());
        }
        show("ZoneRules.of", () -> ZoneRules.of(ZoneOffset.ofHours(3)).toString());
        show("ZoneRules.of transitions", () -> ZoneRules.of(ZoneOffset.ofHours(1), ZoneOffset.ofHours(2), List.of(), List.of(), List.of()).toString());
        show("field toString", () -> ChronoField.YEAR + " " + WeekFields.ISO.dayOfWeek() + " " + IsoFields.DAY_OF_QUARTER);
    }
}

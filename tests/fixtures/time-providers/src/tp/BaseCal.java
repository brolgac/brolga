package tp;

import java.time.chrono.AbstractChronology;
import java.time.chrono.ChronoLocalDate;
import java.time.chrono.Era;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalField;
import java.time.temporal.ValueRange;
import java.util.List;
import java.util.Map;

/** A chronology with no dates, enough to be found by ID or calendar type. */
public abstract class BaseCal extends AbstractChronology {
    protected BaseCal() {
        System.out.println("  new " + getClass().getSimpleName());
    }

    public ChronoLocalDate date(int year, int month, int day) { throw new UnsupportedOperationException(); }
    public ChronoLocalDate dateYearDay(int year, int day) { throw new UnsupportedOperationException(); }
    public ChronoLocalDate dateEpochDay(long day) { throw new UnsupportedOperationException(); }
    public ChronoLocalDate date(TemporalAccessor temporal) { throw new UnsupportedOperationException(); }
    public boolean isLeapYear(long year) { return false; }
    public int prolepticYear(Era era, int year) { return year; }
    public Era eraOf(int value) { throw new UnsupportedOperationException(); }
    public List<Era> eras() { return List.of(); }
    public ValueRange range(ChronoField field) { return field.range(); }
    public ChronoLocalDate resolveDate(Map<TemporalField, Long> values, ResolverStyle style) { return null; }
}

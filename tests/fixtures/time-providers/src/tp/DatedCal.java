package tp;

import java.time.LocalDate;
import java.time.chrono.AbstractChronology;
import java.time.chrono.ChronoLocalDate;
import java.time.chrono.Era;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.ValueRange;
import java.util.List;

/** A chronology with ISO dates, whose eras and calendar type are its own. */
public class DatedCal extends AbstractChronology {
    private final String type;

    public DatedCal(String type) {
        this.type = type;
    }

    public String getId() { return "Dated-" + type; }
    public String getCalendarType() { return type; }
    public ChronoLocalDate date(int year, int month, int day) { return new DatedDate(LocalDate.of(year, month, day), this); }
    public ChronoLocalDate dateYearDay(int year, int day) { return new DatedDate(LocalDate.ofYearDay(year, day), this); }
    public ChronoLocalDate dateEpochDay(long day) { return new DatedDate(LocalDate.ofEpochDay(day), this); }
    public ChronoLocalDate date(TemporalAccessor temporal) { return new DatedDate(LocalDate.from(temporal), this); }
    public boolean isLeapYear(long year) { return LocalDate.of((int) year, 1, 1).isLeapYear(); }
    public int prolepticYear(Era era, int year) { return year; }
    public Era eraOf(int value) { return CalEra.values()[value]; }
    public List<Era> eras() { return List.of(CalEra.values()); }
    public ValueRange range(ChronoField field) { return field.range(); }
}

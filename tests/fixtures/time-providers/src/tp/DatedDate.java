package tp;

import java.time.LocalDate;
import java.time.chrono.ChronoLocalDate;
import java.time.chrono.ChronoPeriod;
import java.time.chrono.Chronology;
import java.time.temporal.ChronoField;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalField;
import java.time.temporal.TemporalUnit;

/** An ISO date in a {@link DatedCal}. Its era is 1 from 2000 on and 0 before, unless fixed. */
public final class DatedDate implements ChronoLocalDate {
    private final LocalDate iso;
    private final Chronology chronology;
    private final long era;

    DatedDate(LocalDate iso, Chronology chronology) {
        this(iso, chronology, iso.getYear() >= 2000 ? 1 : 0);
    }

    private DatedDate(LocalDate iso, Chronology chronology, long era) {
        this.iso = iso;
        this.chronology = chronology;
        this.era = era;
    }

    /** 2020-03-04 in {@code chronology}, in era {@code era}, which need not exist. */
    static DatedDate withEra(DatedCal chronology, long era) {
        return new DatedDate(LocalDate.of(2020, 3, 4), chronology, era);
    }

    public Chronology getChronology() { return chronology; }
    public int lengthOfMonth() { return iso.lengthOfMonth(); }
    public long getLong(TemporalField field) { return field == ChronoField.ERA ? era : iso.getLong(field); }
    public ChronoLocalDate with(TemporalField field, long value) { return new DatedDate(iso.with(field, value), chronology); }
    public ChronoLocalDate plus(long amount, TemporalUnit unit) { return new DatedDate(iso.plus(amount, unit), chronology); }
    public long until(Temporal end, TemporalUnit unit) { return iso.until(LocalDate.from(end), unit); }
    public ChronoPeriod until(ChronoLocalDate end) { return iso.until(end); }
    public long toEpochDay() { return iso.toEpochDay(); }
    public String toString() { return chronology.getId() + " " + iso; }
}

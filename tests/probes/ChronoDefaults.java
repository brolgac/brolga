import java.time.LocalDate;
import java.time.chrono.ChronoLocalDate;
import java.time.chrono.ChronoPeriod;
import java.time.chrono.Chronology;
import java.time.chrono.IsoChronology;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalField;
import java.time.temporal.TemporalUnit;
import java.time.temporal.ValueRange;
import java.util.function.Supplier;

// Shows what ChronoLocalDate's default with(TemporalField, long) and plus(long, TemporalUnit) do,
// which their Javadoc leaves open for a ChronoField or ChronoUnit. The date below implements only
// the abstract methods and delegates them to a LocalDate. classlib's defaults follow this output
// on OpenJDK 25.
//
// Run: java tests/probes/ChronoDefaults.java
public class ChronoDefaults {
    record Minimal(LocalDate date) implements ChronoLocalDate {
        public Chronology getChronology() { return IsoChronology.INSTANCE; }
        public int lengthOfMonth() { return date.lengthOfMonth(); }
        public long getLong(TemporalField field) { return date.getLong(field); }
        public long until(Temporal end, TemporalUnit unit) { return date.until(end, unit); }
        public ChronoPeriod until(ChronoLocalDate end) { return date.until(end); }
        public ValueRange range(TemporalField field) { return date.range(field); }
        public String toString() { return "Minimal[" + date + "]"; }
    }

    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        Minimal m = new Minimal(LocalDate.of(2024, 2, 29));
        show("with ChronoField", () -> m.with(ChronoField.YEAR, 2025));
        show("with IsoFields", () -> m.with(IsoFields.QUARTER_OF_YEAR, 3));
        show("plus ChronoUnit", () -> m.plus(1, ChronoUnit.DAYS));
        show("plus ChronoUnit FOREVER", () -> m.plus(1, ChronoUnit.FOREVER));
        show("plus IsoFields", () -> m.plus(1, IsoFields.QUARTER_YEARS));
        show("minus ChronoUnit", () -> m.minus(1, ChronoUnit.DAYS));
        show("isSupported", () -> m.isSupported(ChronoField.YEAR) + " " + m.isSupported(ChronoField.HOUR_OF_DAY)
                + " " + m.isSupported(ChronoUnit.DAYS) + " " + m.isSupported(ChronoUnit.FOREVER) + " " + m.isSupported((TemporalUnit) null));
    }
}

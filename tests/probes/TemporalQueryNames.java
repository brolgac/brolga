// The names TemporalQueries' queries print, and the message for a value a formatter cannot
// extract. classlib's TemporalQueries and DateTimePrintContext follow this output on OpenJDK 25.
//
// Run: java tests/probes/TemporalQueryNames.java
import java.time.*;
import java.time.format.*;
import java.time.temporal.*;
public class TemporalQueryNames {
    public static void main(String[] a) {
        System.out.println(TemporalQueries.zoneId() + " " + TemporalQueries.zone() + " " + TemporalQueries.chronology() + " " + TemporalQueries.precision()
            + " " + TemporalQueries.offset() + " " + TemporalQueries.localDate() + " " + TemporalQueries.localTime());
        for (String p : new String[] {"VV", "z", "O", "x"}) {
            try { System.out.println(DateTimeFormatter.ofPattern(p).format(LocalDateTime.of(2024, 2, 29, 1, 2))); }
            catch (DateTimeException e) { System.out.println(p + ": " + e.getMessage()); }
        }
    }
}

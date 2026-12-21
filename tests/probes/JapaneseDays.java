import java.time.LocalDate;
import java.time.chrono.JapaneseDate;
import java.time.temporal.ChronoField;

// Prints the Japanese date, year length, ranges and field values of every day from 1872-12-25 to
// 2100, of four whole years near +292278994, and of LocalDate.MAX. classlib's JapaneseDate and
// JapaneseChronology follow its output on OpenJDK 25 up to +292278993-12-31. OpenJDK's results
// for later days come from an overflow, follow no documented rule and change with the default
// time zone, so classlib refuses them. On August 17 of current-era years, the year-of-era range
// also changes with the zone: classlib gives the answer for zones up to UTC+07:00.
//
// Run: java tests/probes/JapaneseDays.java > jdk.txt, then the same on the patched JVM, and diff.
public class JapaneseDays {
    static void line(LocalDate d) {
        String s;
        try {
            JapaneseDate j = JapaneseDate.from(d);
            s = j + " len " + j.lengthOfYear() + " doy " + j.range(ChronoField.DAY_OF_YEAR) + " yoe " + j.range(ChronoField.YEAR_OF_ERA)
                    + " month " + j.range(ChronoField.MONTH_OF_YEAR) + " dom " + j.range(ChronoField.DAY_OF_MONTH)
                    + " get " + j.get(ChronoField.DAY_OF_YEAR) + "/" + j.get(ChronoField.YEAR_OF_ERA);
        } catch (RuntimeException x) {
            s = x.toString();
        }
        System.out.println(d + " " + s);
    }
    public static void main(String[] args) {
        for (LocalDate d = LocalDate.of(1872, 12, 25); d.getYear() <= 2100; d = d.plusDays(1)) line(d);
        for (int y : new int[] {292278992, 292278993, 292278994, 292278995}) {
            for (LocalDate d = LocalDate.of(y, 1, 1); d.getYear() == y; d = d.plusDays(1)) line(d);
        }
        line(LocalDate.MAX);
    }
}

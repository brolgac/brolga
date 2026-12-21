import java.time.LocalDate;
import java.time.chrono.JapaneseDate;
import java.time.temporal.ChronoField;

// JapaneseDate.with(DAY_OF_YEAR, n) from dates whose era-year starts after January 1 or ends
// before December 31, printing the result's era, year of era and day of year.
//
// Run: java tests/probes/JapaneseWithDayOfYear.java > jdk.txt, then the same on the patched JVM, and diff.
public class JapaneseWithDayOfYear {
    static void line(LocalDate from, long doy) {
        String s;
        try {
            JapaneseDate j = JapaneseDate.from(from).with(ChronoField.DAY_OF_YEAR, doy);
            s = j.getEra() + " " + j.get(ChronoField.YEAR_OF_ERA) + " doy " + j.get(ChronoField.DAY_OF_YEAR) + " iso " + LocalDate.from(j);
        } catch (RuntimeException x) {
            s = x.toString();
        }
        System.out.println(JapaneseDate.from(from) + " with doy " + doy + ": " + s);
    }

    public static void main(String[] args) {
        line(LocalDate.of(1989, 1, 1), 100);
        for (long doy : new long[] {1, 7, 8, 100, 358, 365, 366}) {
            line(LocalDate.of(1989, 1, 7), doy);
            line(LocalDate.of(1989, 1, 8), doy);
            line(LocalDate.of(2019, 4, 30), doy);
            line(LocalDate.of(2019, 5, 1), doy);
            line(LocalDate.of(1912, 7, 29), doy);
            line(LocalDate.of(1912, 7, 30), doy);
            line(LocalDate.of(1926, 12, 25), doy);
            line(LocalDate.of(1926, 12, 26), doy);
        }
        for (long doy : new long[] {0, -1, 367, 400, Integer.MAX_VALUE + 1L}) {
            line(LocalDate.of(1989, 1, 8), doy);
            line(LocalDate.of(1912, 7, 30), doy);
        }
        line(LocalDate.of(1873, 1, 1), 2);
        line(LocalDate.of(1873, 6, 1), 1);
    }
}

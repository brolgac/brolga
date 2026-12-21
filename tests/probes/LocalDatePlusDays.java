// LocalDate.plusDays near the end of the range. The JDK reports some overflows against Year and
// others against EpochDay; classlib reports EpochDay for all of them (a known difference).
//
// Run: java tests/probes/LocalDatePlusDays.java
import java.time.*;
public class LocalDatePlusDays {
    static void t(LocalDate d, long n) {
        try { System.out.println(d + " +" + n + " = " + d.plusDays(n)); }
        catch (RuntimeException e) { System.out.println(d + " +" + n + " ! " + e.getMessage()); }
    }
    public static void main(String[] a) {
        LocalDate max = LocalDate.MAX;
        for (long n : new long[] {1, 2, 31, 59, 60, 400}) t(max, n);
        for (long n : new long[] {1, 2, 3, 28, 29, 30, 31, 32, 59, 60}) t(LocalDate.of(999999999, 12, 1), n);
        for (long n : new long[] {-1, -2, -31, -32}) t(LocalDate.MIN, n);
        for (long n : new long[] {1, 15, 30, 31, 59, 60, 61}) t(LocalDate.of(2023, 1, 31), n);
    }
}

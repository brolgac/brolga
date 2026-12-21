// Period.parse on edge inputs, including which overflows the JDK wraps in
// DateTimeParseException and which escape as ArithmeticException. classlib's Period.parse follows
// this output on OpenJDK 25.
//
// Run: java tests/probes/PeriodParse.java
import java.time.Period;
import java.time.format.DateTimeParseException;
public class PeriodParse {
    public static void main(String[] a) {
        String[] in = {"P9Y", "P19D", "p1y2m3w4d", "P-1Y+2M", "-P1Y-2M", "+P3W", "P1W1D", "P2147483647D", "P2147483648D", "P306783379W", "P306783378W",
            "P1D1Y", "P", "PT1D", "P1Y ", "P1.5Y", "P0D", "P-0D", "P99Y", "P1M9D", "P1Y1Y", "P1WY", "P-2147483648D", "-P-2147483648D", "P1W2147483647D", "P1Y2147483647M", "P-1W-2147483647D", "P+9Y", "P1y", "P0W", "P3W-21D", "-P", "P1YT", "P--1D"};
        for (String s : in) {
            try { System.out.println("[" + s + "] " + Period.parse(s)); }
            catch (RuntimeException e0) { if (!(e0 instanceof DateTimeParseException e)) { System.out.println("[" + s + "] ! " + e0.getClass().getSimpleName() + ": " + e0.getMessage()); continue; }
                System.out.println("[" + s + "] ! " + e.getMessage() + " @" + e.getErrorIndex() + (e.getCause() == null ? "" : " cause " + e.getCause().getClass().getSimpleName() + ": " + e.getCause().getMessage()));
            }
        }
    }
}

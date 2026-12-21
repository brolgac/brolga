// Duration.parse on edge inputs: case, comma, signs, fraction digits, and the message and
// index of each failure. classlib's Duration.parse follows this output on OpenJDK 25.
//
// Run: java tests/probes/DurationParse.java
import java.time.Duration;
import java.time.format.DateTimeParseException;
public class DurationParse {
    public static void main(String[] a) {
        String[] in = {"PT20.345S", "pt1h", "p2dt3h4m", "PT1,5S", "PT-0.5S", "-PT-0.5S", "PT+0.5S", "PT-1.5S", "PT0.S", "PT1.S", "PT.5S",
            "PT1.123456789S", "PT1.1234567890S", "PT9S", "P9D", "-PT-6H+3M", "P1Y", "P", "PT", "P1DT", "T1H", "PT1S1M", "PT1H1H", "P1D1D",
            "PT9223372036854775807S", "PT9223372036854775808S", "P99999999999999999999D", "-PT-9223372036854775808S", "PT-9223372036854775808S", "PT-9223372036854775808.5S", "P106751991167300D",
            "P106751991167301D", "PT2562047788015215H", "PT2562047788015216H", "PT153722867280912930M", "PT153722867280912931M",
            "PT9223372036854775807.999999999S", "P1DT9223372036854775807S", " PT1S", "PT1S ", "+P1D", "--P1D", "P-1D", "P- 1D", "PT1M-0.5S", "PT0.000000001S", "PT-0.000000001S", "PT1.5M"};
        for (String s : in) {
            try { System.out.println("[" + s + "] " + Duration.parse(s)); }
            catch (DateTimeParseException e) {
                System.out.println("[" + s + "] ! " + e.getMessage() + " @" + e.getErrorIndex() + (e.getCause() == null ? "" : " cause " + e.getCause().getClass().getSimpleName() + ": " + e.getCause().getMessage()));
            }
        }
    }
}

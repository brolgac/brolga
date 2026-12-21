import java.time.Duration;
import java.time.format.DateTimeParseException;

// Duration.toString for negative durations with a fraction, and Duration.parse on a trailing T,
// empty fractions, and overflow in text that is otherwise invalid. classlib's Duration follows
// this output on OpenJDK 25.
//
// Run: java tests/probes/DurationEdges.java
public class DurationEdges {
    public static void main(String[] args) {
        long[][] cases = {{-600, 877077490}, {-60, 881251000}, {-60, 1}, {-3600, 500000000}, {-3600, 0}, {-1, 500000000}, {-90061, 5},
            {-86400, 1}, {-61, 999999999}, {-119, 1}, {-120, 1}, {Long.MIN_VALUE, 1}, {Long.MIN_VALUE, 0}, {-7200, 999999999}, {0, 1}, {59, 999999999}};
        for (long[] c : cases) System.out.println("toString " + c[0] + " " + c[1] + " = " + Duration.ofSeconds(c[0], c[1]));
        String[] texts = {"PT", "P1DT", "PDT", "P1DTs", "PT1.S", "PT.5S", "PT-.5S", "PT+1.5S", "PT1,S", "P1DT1H", "-P1DT", "P1D T",
            "P306783375146518518D999S", "P306783375146518518D", "P306783375146518518DT", "P306783375146518518DT1H",
            "PT99999999999999999999H99999999999999999999M", "PT99999999999999999999H1M", "PT1H99999999999999999999S",
            "P99999999999999999999DT99999999999999999999H", "PT99999999999999999999H1MX", "PT99999999999999999999S.5",
            "P1Dt", "P1DT", "Pt", "p1dt", "P1dT", "-P1Dt", "P1Dt1H", "PT1Ht", "P1DtT"};
        for (String t : texts) {
            String out;
            try { out = "= " + Duration.parse(t); } catch (DateTimeParseException e) { out = "rejected at " + e.getErrorIndex() + ": " + e.getMessage(); }
            System.out.println("parse [" + t + "] " + out);
        }
    }
}

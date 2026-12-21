// ZoneId.of on IDs of one character or fewer, and Instant.parse with offsets. classlib's
// ZoneId.of and the instant parser follow this output on OpenJDK 25.
//
// Run: java tests/probes/ZoneIdShortIds.java
import java.time.*;
public class ZoneIdShortIds {
    public static void main(String[] a) {
        for (String id : new String[] {"", "U", "+", "-", "Z", "z", "1", "UT", "Ab", "+5", "-05:30"}) {
            try { System.out.println("'" + id + "' " + ZoneId.of(id)); }
            catch (RuntimeException e) { System.out.println("'" + id + "' " + e.getClass().getSimpleName() + ": " + e.getMessage()); }
        }
        for (String s : new String[] {"2024-02-29T12:34:56+05", "2024-02-29T12:34:56+05:30:15", "2024-02-29T12:34:56-0530", "2024-02-29T24:00:00Z", "2024-02-29T12:34:56.1+01:00"}) {
            try { System.out.println(s + " " + Instant.parse(s)); }
            catch (RuntimeException e) { System.out.println(s + " " + e.getMessage()); }
        }
    }
}

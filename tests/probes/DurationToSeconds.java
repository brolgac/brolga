// Duration.toSeconds on negative fractions. classlib's toSeconds follows this output on
// OpenJDK 25.
//
// Run: java tests/probes/DurationToSeconds.java
public class DurationToSeconds { public static void main(String[] a) { for (long ms : new long[] {-500, -1500, 500, 1500, -1000}) System.out.print(java.time.Duration.ofMillis(ms).toSeconds() + " " + java.time.Duration.ofMillis(ms).getSeconds() + "; "); System.out.println(); } }

import java.time.Duration;

// Duration.toMillis on negative durations and at the overflow edges, beside the formula
// classlib's imported ThreeTen body used (seconds * 1000 + nano / 1,000,000, both exact).
//
// Run: java tests/probes/DurationMillis.java
public class DurationMillis {
    static String jvm(Duration d) {
        try {
            return Long.toString(d.toMillis());
        } catch (ArithmeticException e) {
            return "ArithmeticException: " + e.getMessage();
        }
    }

    static String threeTen(Duration d) {
        try {
            return Long.toString(Math.addExact(Math.multiplyExact(d.getSeconds(), 1000), d.getNano() / 1_000_000));
        } catch (ArithmeticException e) {
            return "ArithmeticException: " + e.getMessage();
        }
    }

    public static void main(String[] args) {
        Duration[] cases = {
            Duration.ofSeconds(-90061, 5), Duration.ofNanos(-1), Duration.ofNanos(-1_500_000), Duration.ofSeconds(-1, 1),
            Duration.ofMillis(-1), Duration.ofSeconds(2, 999_999_999),
            Duration.ofMillis(Long.MIN_VALUE), Duration.ofMillis(Long.MIN_VALUE).minusNanos(1), Duration.ofMillis(Long.MIN_VALUE).plusNanos(1),
            Duration.ofMillis(Long.MIN_VALUE).minusMillis(1), Duration.ofMillis(Long.MAX_VALUE), Duration.ofMillis(Long.MAX_VALUE).plusNanos(999_999),
            Duration.ofMillis(Long.MAX_VALUE).plusMillis(1), Duration.ofSeconds(Long.MAX_VALUE), Duration.ofSeconds(Long.MIN_VALUE),
        };
        for (Duration d : cases) {
            System.out.println(d + ": jvm " + jvm(d) + " | threeten " + threeTen(d));
        }
    }
}

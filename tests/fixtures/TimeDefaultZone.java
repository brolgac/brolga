import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.function.Supplier;

// The default time zone under the TZ and /etc/localtime the test sets up, asked for twice, with
// the forms that use it. No line prints the current time.
public class TimeDefaultZone {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        Instant fixed = Instant.parse("2024-07-01T12:00:00Z");
        show("systemDefault", () -> {
            ZoneId z = ZoneId.systemDefault();
            return z + " " + z.getClass().getSimpleName() + " " + z.normalized() + " " + z.getRules().getOffset(fixed);
        });
        show("again", ZoneId::systemDefault);
        show("clock", () -> Clock.systemDefaultZone().getZone());
        show("at fixed", () -> ZonedDateTime.ofInstant(fixed, ZoneId.systemDefault()));
        show("now consistent", () -> {
            ZonedDateTime now = ZonedDateTime.now();
            return now.getZone() + " " + now.getOffset().equals(now.getZone().getRules().getOffset(now.toInstant()))
                    + " " + (Math.abs(java.time.Duration.between(LocalDateTime.now(), now.toLocalDateTime()).toMinutes()) < 2);
        });
    }
}

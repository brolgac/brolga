import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Dates, time zones, durations and text formatting. */
public class Timesheet {
    record Shift(LocalDateTime start, LocalDateTime end) {
        Duration length() {
            return Duration.between(start, end);
        }
    }

    public static void main(String[] args) {
        Shift[] shifts = {
            new Shift(LocalDateTime.parse("2026-03-02T09:00"), LocalDateTime.parse("2026-03-02T17:30")),
            new Shift(LocalDateTime.parse("2026-03-03T08:15"), LocalDateTime.parse("2026-03-03T16:00")),
            new Shift(LocalDateTime.parse("2026-03-05T12:00"), LocalDateTime.parse("2026-03-05T21:45")),
        };
        var day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US);
        var clock = DateTimeFormatter.ofPattern("HH:mm");
        Duration total = Duration.ZERO;
        for (Shift s : shifts) {
            Duration d = s.length();
            total = total.plus(d);
            System.out.printf("%-11s %s-%s  %2dh %02dm%n",
                    s.start().format(day), s.start().format(clock), s.end().format(clock),
                    d.toHours(), d.toMinutesPart());
        }
        System.out.println("total " + total);

        BigDecimal hours = BigDecimal.valueOf(total.toMinutes())
                .divide(BigDecimal.valueOf(60), 4, RoundingMode.HALF_UP);
        BigDecimal pay = hours.multiply(new BigDecimal("31.50")).setScale(2, RoundingMode.HALF_EVEN);
        System.out.println("pay: " + NumberFormat.getCurrencyInstance(Locale.US).format(pay));

        LocalDate payday = LocalDate.of(2026, 3, 31);
        var full = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US);
        System.out.println("payday: " + payday.format(full));

        ZonedDateTime meeting = ZonedDateTime.of(LocalDateTime.parse("2026-03-09T09:00"), ZoneId.of("America/Vancouver"));
        for (String zone : new String[] {"UTC", "Europe/London", "Asia/Tokyo"}) {
            System.out.println(zone + ": " + meeting.withZoneSameInstant(ZoneId.of(zone)));
        }
    }
}

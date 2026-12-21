import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.chrono.ChronoZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.function.Supplier;

// Instants, offsets and the zones that need no rules, then every now() form under the TZ the
// test sets. The now() lines print the zone and a consistency check, never the time itself.
public class TimeOffsets {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        Instant i = Instant.ofEpochSecond(1_709_210_096L, 7_000);
        show("instant", () -> i + " " + Instant.EPOCH + " " + Instant.ofEpochMilli(-1) + " " + Instant.MIN + " " + Instant.MAX);
        show("instant math", () -> i.plus(Duration.ofDays(400)) + " " + i.minusNanos(8_000) + " " + i.truncatedTo(ChronoUnit.HOURS)
                + " " + i.toEpochMilli() + " " + i.until(Instant.EPOCH, ChronoUnit.DAYS));
        show("instant parse", () -> Instant.parse("2024-02-29T12:34:56.789Z") + " " + Instant.parse("2024-02-29T12:34:56+05:30"));
        show("instant parse bad", () -> Instant.parse("2024-02-29T12:34:56"));
        show("instant overflow", () -> Instant.MAX.plusSeconds(1));
        show("instant truncate weeks", () -> i.truncatedTo(ChronoUnit.WEEKS));

        show("offset", () -> ZoneOffset.of("+5") + " " + ZoneOffset.of("-0330") + " " + ZoneOffset.of("+01:02:03") + " "
                + ZoneOffset.ofHoursMinutes(-1, -30) + " " + ZoneOffset.UTC + " " + ZoneOffset.MAX + " " + ZoneOffset.MIN);
        show("offset bad", () -> ZoneOffset.of("+19:00"));
        show("offset bad text", () -> ZoneOffset.of("5"));
        for (int seconds : new int[] {Integer.MIN_VALUE, Integer.MIN_VALUE + 1, -64801, -64800, 64800, 64801, Integer.MAX_VALUE}) {
            show("offset of seconds " + seconds, () -> ZoneOffset.ofTotalSeconds(seconds) + " " + ZoneOffset.ofTotalSeconds(seconds).getId());
        }
        show("offset seconds", () -> ZoneOffset.of("-05:30").getTotalSeconds() + " " + ZoneOffset.of("+5").compareTo(ZoneOffset.UTC));

        show("zones", () -> ZoneId.of("Z") + " " + ZoneId.of("UTC") + " " + ZoneId.of("GMT+2") + " " + ZoneId.of("UT-05:30")
                + " " + ZoneId.of("UTC+0") + " " + ZoneId.of("UTC").normalized() + " " + ZoneId.of("+03:00").getClass().getSimpleName());
        show("zone bad", () -> ZoneId.of("U"));
        show("zone bad format", () -> ZoneId.of("not a zone!"));
        show("zone rules", () -> ZoneId.of("UTC").getRules() + " " + ZoneOffset.ofHours(3).getRules().getOffset(i)
                + " " + ZoneOffset.ofHours(3).getRules().isFixedOffset());

        OffsetDateTime odt = OffsetDateTime.ofInstant(i, ZoneOffset.of("-08:00"));
        show("odt", () -> odt + " " + odt.withOffsetSameInstant(ZoneOffset.of("+09:00")) + " " + odt.toInstant());
        show("odt parse", () -> OffsetDateTime.parse("2024-02-29T23:00-02:00").toLocalDate());
        show("odt compare", () -> odt.compareTo(odt.withOffsetSameInstant(ZoneOffset.UTC)) + " "
                + odt.isEqual(odt.withOffsetSameInstant(ZoneOffset.UTC)));
        show("odt format", () -> odt.format(DateTimeFormatter.RFC_1123_DATE_TIME) + " | " + odt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        show("odt pattern", () -> odt.format(DateTimeFormatter.ofPattern("XXX xx Z ZZZZ ZZZZZ O OOOO")));
        show("offset time", () -> OffsetTime.of(LocalTime.NOON, ZoneOffset.of("+14:00")) + " "
                + OffsetTime.parse("10:15:30+01:00").withOffsetSameInstant(ZoneOffset.UTC));

        ZonedDateTime z = ZonedDateTime.ofInstant(i, ZoneId.of("UTC"));
        show("zdt", () -> z + " " + z.withZoneSameInstant(ZoneOffset.of("+05:45")) + " " + z.plusMonths(1));
        show("zdt fixed", () -> ZonedDateTime.of(LocalDateTime.of(2024, 3, 10, 2, 30), ZoneId.of("GMT-05:00")));
        show("zdt parse", () -> ZonedDateTime.parse("2024-02-29T10:00:00+01:00[UTC+01:00]") + " " + ZonedDateTime.parse("2024-02-29T10:00Z"));
        show("zdt format", () -> z.format(DateTimeFormatter.ISO_ZONED_DATE_TIME) + " " + z.format(DateTimeFormatter.ofPattern("VV")));
        show("zone names by id", () -> ZoneId.of("UT").getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US) + " "
                + ZoneId.of("UTC+01:00").getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ROOT) + " "
                + odt.atZoneSameInstant(ZoneId.of("GMT-03:30")).format(DateTimeFormatter.ofPattern("z zzzz", java.util.Locale.US)));
        show("zone text without zone", () -> odt.format(DateTimeFormatter.ofPattern("z zzzz")));
        show("zone id without zone", () -> LocalDateTime.of(2024, 2, 29, 1, 2).format(DateTimeFormatter.ofPattern("VV")));
        show("queries", () -> java.time.temporal.TemporalQueries.zoneId() + " " + java.time.temporal.TemporalQueries.zone() + " "
                + java.time.temporal.TemporalQueries.chronology() + " " + java.time.temporal.TemporalQueries.precision() + " "
                + java.time.temporal.TemporalQueries.offset() + " " + java.time.temporal.TemporalQueries.localDate() + " "
                + java.time.temporal.TemporalQueries.localTime());
        ChronoZonedDateTime<LocalDate> cz = z;
        show("czdt", () -> cz.toLocalDate() + " " + cz.toEpochSecond() + " " + cz.getOffset() + " " + cz.getChronology()
                + " " + cz.isBefore(z.plusNanos(1)) + " " + ChronoZonedDateTime.timeLineOrder().compare(z, odt.toZonedDateTime()));

        Clock fixed = Clock.fixed(i, ZoneOffset.of("+02:00"));
        show("clock fixed", () -> fixed + " " + LocalDateTime.now(fixed) + " " + fixed.millis());
        show("clock offset", () -> Clock.offset(fixed, Duration.ofHours(-3)).instant());
        show("clock tick", () -> Clock.tick(fixed, Duration.ofMinutes(15)).instant() + " " + Clock.tickSeconds(ZoneOffset.UTC).getZone());
        show("clock utc", () -> Clock.systemUTC().getZone() + " " + Clock.systemUTC().equals(Clock.systemUTC()));

        // now() under the TZ the test sets. Each line checks the value against Instant.now().
        Instant before = Instant.now();
        show("now instant", () -> !Instant.now().isBefore(before));
        show("now zone", () -> ZoneId.systemDefault() + " " + ZoneId.systemDefault().normalized());
        show("now clock", () -> Clock.systemDefaultZone().getZone());
        show("now LocalDate", () -> LocalDate.now().equals(LocalDate.ofInstant(Instant.now(), ZoneId.systemDefault())));
        show("now LocalTime", () -> Math.abs(Duration.between(LocalTime.now(), LocalTime.ofInstant(Instant.now(), ZoneId.systemDefault())).toMinutes()) <= 1);
        show("now LocalDateTime", () -> Math.abs(Duration.between(LocalDateTime.now(),
                LocalDateTime.ofInstant(Instant.now(), ZoneId.systemDefault())).toMinutes()) < 1);
        show("now ZonedDateTime", () -> ZonedDateTime.now().getZone());
        show("now OffsetDateTime", () -> OffsetDateTime.now().getOffset());
        show("now OffsetTime", () -> OffsetTime.now().getOffset());
        show("now Year", () -> Year.now().getValue() >= 2026);
        show("now YearMonth", () -> YearMonth.now().getYear() >= 2026);
        show("now MonthDay", () -> MonthDay.now().equals(MonthDay.from(LocalDate.now())));
        show("now with zone", () -> LocalDate.now(ZoneOffset.UTC).equals(LocalDate.ofInstant(Instant.now(), ZoneOffset.UTC))
                + " " + ZonedDateTime.now(ZoneId.of("UTC")).getZone());
    }
}

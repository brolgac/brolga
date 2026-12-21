import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.TimeZone;

public class FarZones {
    public static void main(String[] args) {
        for (String id : new String[] {"Asia/Gaza", "Asia/Hebron", "Africa/Windhoek"}) {
            TimeZone zone = TimeZone.getTimeZone(id);
            long minutes = 0;
            for (LocalDate day = LocalDate.of(2101, 1, 1); day.getYear() <= 2110; day = day.plusDays(1)) {
                minutes += zone.getOffset(day.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()) / 60_000;
            }
            System.out.println(id + " offset minutes " + minutes);
        }
    }
}

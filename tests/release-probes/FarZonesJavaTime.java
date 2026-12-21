import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

public class FarZonesJavaTime {
    public static void main(String[] args) {
        for (String id : new String[] {"Asia/Gaza", "Asia/Hebron", "Africa/Windhoek"}) {
            long minutes = 0;
            for (LocalDate day = LocalDate.of(2101, 1, 1); day.getYear() <= 2110; day = day.plusDays(1)) {
                var noon = day.atTime(12, 0).toInstant(ZoneOffset.UTC);
                minutes += ZoneId.of(id).getRules().getOffset(noon).getTotalSeconds() / 60;
            }
            System.out.println(id + " offset minutes " + minutes);
        }
    }
}

import java.time.LocalDate;
import java.time.chrono.HijrahDate;

public class HijrahDates {
    public static void main(String[] args) {
        for (LocalDate day = LocalDate.of(2000, 1, 1); day.getYear() < 2040; day = day.plusDays(1)) {
            System.out.println(day + " " + HijrahDate.from(day));
        }
    }
}

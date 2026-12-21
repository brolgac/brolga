import java.time.LocalDate;
import java.time.chrono.HijrahDate;

public class HijrahCalendar {
    public static void main(String[] args) {
        System.out.println(HijrahDate.from(LocalDate.of(2024, 1, 1)));
    }
}

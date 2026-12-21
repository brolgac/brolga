import java.time.LocalDate;
import java.time.chrono.MinguoDate;
import java.time.chrono.ThaiBuddhistDate;
import java.time.temporal.WeekFields;

public class WeekOfWeekYear {
    public static void main(String[] args) {
        LocalDate day = LocalDate.of(2020, 12, 31);
        var week = WeekFields.ISO.weekOfWeekBasedYear();
        System.out.println("iso " + day.get(week));
        System.out.println("thai " + ThaiBuddhistDate.from(day).get(week));
        System.out.println("minguo " + MinguoDate.from(day).get(week));
    }
}

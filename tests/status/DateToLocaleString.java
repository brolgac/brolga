// java.util.Date's locale-formatted text.
import java.util.Date;

public class DateToLocaleString {
    @SuppressWarnings("deprecation")
    public static void main(String[] args) {
        System.out.println(new Date(0).toLocaleString());
    }
}

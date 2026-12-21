import java.text.MessageFormat;
import java.util.Date;

public class BritishMessageDate {
    public static void main(String[] args) {
        System.out.println(MessageFormat.format("at {0}", new Date(0)));
    }
}

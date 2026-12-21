import java.text.MessageFormat;
import java.util.Date;

public class MessageDate {
    public static void main(String[] args) {
        System.out.println(MessageFormat.format("{0,date}", new Date(0)));
    }
}

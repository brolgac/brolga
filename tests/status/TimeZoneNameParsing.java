// Parsing a zone name in British English.
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class TimeZoneNameParsing {
    public static void main(String[] args) {
        try {
            DateTimeFormatter names = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm z", Locale.UK);
            System.out.println(ZonedDateTime.parse("2025-07-15 12:00 BST", names));
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}

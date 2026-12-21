import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class ZoneNameParsing {
    public static void main(String[] args) {
        for (Locale locale : new Locale[] {Locale.US, Locale.UK, Locale.ROOT}) {
            try {
                DateTimeFormatter names = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm z", locale);
                String name = locale == Locale.UK ? "BST" : "EDT";
                System.out.println("[" + locale + "] " + ZonedDateTime.parse("2025-07-15 12:00 " + name, names));
            } catch (RuntimeException e) {
                System.out.println("[" + locale + "] " + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }
    }
}

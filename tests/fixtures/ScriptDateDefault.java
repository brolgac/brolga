import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

public class ScriptDateDefault {
    public static void main(String[] args) {
        Locale locale = Locale.getDefault(Locale.Category.FORMAT);
        System.out.println(locale.toLanguageTag());
        LocalDate day = LocalDate.of(2024, 3, 11);
        boolean named = true;
        try {
            String text = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).format(day);
            if (locale.getScript().isEmpty() || locale.getScript().equals("Latn")) {
                System.out.println(text);
            } else {
                String root = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
                        .withLocale(Locale.ROOT).format(day);
                System.out.println(text.equals(root) ? "ok" : "bad");
            }
        } catch (UnsupportedOperationException e) {
            System.out.println("ok");
            named = e.getMessage().contains(locale.toString());
        }
        System.out.println(named ? "named" : "unnamed");
        System.out.println(DateTimeFormatter.ofPattern("yyyy-MM-dd").format(day));
    }
}

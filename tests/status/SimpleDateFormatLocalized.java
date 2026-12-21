// Localized patterns and the attributed text of a formatted date.
import java.text.AttributedCharacterIterator;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class SimpleDateFormatLocalized {
    public static void main(String[] args) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        try {
            System.out.println(format.toLocalizedPattern());
            format.applyLocalizedPattern("dd.MM.yyyy");
            System.out.println(format.toPattern());
        } catch (RuntimeException e) {
            System.out.println(e);
        }
        try {
            AttributedCharacterIterator text = format.formatToCharacterIterator(new Date(0));
            System.out.println(text.getEndIndex() + " " + text.getAllAttributeKeys().size());
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}

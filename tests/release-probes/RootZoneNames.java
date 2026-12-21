import java.text.DateFormatSymbols;
import java.util.Locale;
import java.util.TimeZone;

// Time zone names in the root locale, which the library has no table for.
public class RootZoneNames {
    public static void main(String[] args) {
        try {
            System.out.println("zone rows " + (new DateFormatSymbols(Locale.ROOT).getZoneStrings().length > 0));
        } catch (UnsupportedOperationException e) {
            System.out.println("zone rows unsupported");
        }
        try {
            String name = TimeZone.getTimeZone("Europe/Paris").getDisplayName(Locale.ROOT);
            System.out.println("zone name " + !name.isEmpty());
        } catch (UnsupportedOperationException e) {
            System.out.println("zone name unsupported");
        }
    }
}

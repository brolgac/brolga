import java.time.chrono.Chronology;
import java.time.format.TextStyle;
import java.util.Locale;

// Prints each built-in chronology's display name in every style, in the root locale and three
// English ones. classlib's chronology names in DateTimeFormatterBuilder come from this output on
// OpenJDK 25.
//
// Run: java tests/probes/ChronologyNames.java
public class ChronologyNames {
    public static void main(String[] args) {
        for (Locale locale : new Locale[] {Locale.ROOT, Locale.ENGLISH, Locale.US, Locale.UK}) {
            for (String id : new String[] {"ISO", "Hijrah-umalqura", "Japanese", "Minguo", "ThaiBuddhist"}) {
                StringBuilder sb = new StringBuilder();
                for (TextStyle style : TextStyle.values()) {
                    sb.append(sb.length() == 0 ? "" : " | ").append(Chronology.of(id).getDisplayName(style, locale));
                }
                System.out.println("[" + locale + "] " + id + ": " + sb);
            }
        }
        System.out.println("[fr_FR] Japanese: " + Chronology.of("Japanese").getDisplayName(TextStyle.FULL, Locale.FRANCE));
    }
}

// The Hijrah calendar is not in this build: Chronology.of and ofLocale throw
// UnsupportedOperationException for its names, and getAvailableChronologies omits it.
import java.time.chrono.Chronology;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

public class TimeHijrah {
    public static void main(String[] args) {
        for (String id : new String[] {"Hijrah", "Hijrah-umalqura", "islamic", "islamic-umalqura"}) {
            print("of(" + id + ")", () -> Chronology.of(id).getId());
        }
        Locale hijrah = Locale.forLanguageTag("en-US-u-ca-islamic-umalqura");
        print("ofLocale(" + hijrah.toLanguageTag() + ")", () -> Chronology.ofLocale(hijrah).getId());
        print("available", () -> {
            List<String> ids = new ArrayList<>();
            for (Chronology c : Chronology.getAvailableChronologies()) {
                ids.add(c.getId());
            }
            ids.sort(null);
            return ids;
        });
    }

    private static void print(String label, Supplier<Object> step) {
        try {
            System.out.println(label + " " + step.get());
        } catch (RuntimeException e) {
            System.out.println(label + " " + e.getClass().getName() + ": " + e.getMessage());
        }
    }
}

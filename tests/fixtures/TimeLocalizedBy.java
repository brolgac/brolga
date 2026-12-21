import java.time.LocalDate;
import java.time.ZoneId;
import java.time.chrono.IsoChronology;
import java.time.chrono.ThaiBuddhistChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DecimalStyle;
import java.time.format.FormatStyle;
import java.util.Locale;
import java.util.function.Supplier;

public class TimeLocalizedBy {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            String message = e.getMessage();
            boolean helpful = e instanceof NullPointerException && (message == null || message.startsWith("Cannot invoke"));
            System.out.println(label + ": threw " + e.getClass().getName() + (helpful ? "" : ": " + message));
        }
    }

    public static void main(String[] args) {
        LocalDate date = LocalDate.of(2024, 3, 5);
        Locale[] locales = {Locale.ROOT, Locale.ENGLISH, Locale.US};
        DateTimeFormatter[] bases = {
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy G", Locale.US),
            DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG),
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy G", Locale.US).withChronology(ThaiBuddhistChronology.INSTANCE),
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK).withZone(ZoneId.of("Europe/Paris")),
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK).withDecimalStyle(DecimalStyle.STANDARD),
        };
        for (int b = 0; b < bases.length; b++) {
            DateTimeFormatter base = bases[b];
            for (Locale locale : locales) {
                int index = b;
                show("base " + index + " " + locale, () -> {
                    DateTimeFormatter localized = base.localizedBy(locale);
                    return localized.getLocale() + " " + localized.getChronology() + " " + localized.getZone() + " "
                            + localized.getDecimalStyle() + " " + localized.format(date) + " same=" + (localized == base);
                });
            }
        }
        DateTimeFormatter us = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US);
        show("same locale returns this", () -> us.localizedBy(Locale.US) == us);
        show("null", () -> us.localizedBy(null));
        show("keeps resolver style", () -> us.withResolverStyle(java.time.format.ResolverStyle.STRICT)
                .localizedBy(Locale.ENGLISH).getResolverStyle());
        show("keeps zone", () -> us.withZone(ZoneId.of("Asia/Tokyo")).localizedBy(Locale.ENGLISH).getZone());
        show("chronology replaced", () -> us.withChronology(ThaiBuddhistChronology.INSTANCE).localizedBy(Locale.US).getChronology());
        show("chronology kept for ISO", () -> us.withChronology(IsoChronology.INSTANCE).localizedBy(Locale.US).getChronology());
    }
}

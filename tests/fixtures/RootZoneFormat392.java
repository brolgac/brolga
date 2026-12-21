import java.text.AttributedCharacterIterator;
import java.text.CharacterIterator;
import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.SimpleTimeZone;
import java.util.TimeZone;

// Formatting z and zzzz with the root locale's DateFormatSymbols across zones, seasons,
// SimpleTimeZone instances, caller zone strings, and formatToCharacterIterator.
public class RootZoneFormat392 {
    private static final Date WINTER = new Date(1_736_942_400_000L); // 2025-01-15T12:00:00Z
    private static final Date SUMMER = new Date(1_752_580_800_000L); // 2025-07-15T12:00:00Z

    private static String text(AttributedCharacterIterator it) {
        StringBuilder out = new StringBuilder();
        for (char c = it.first(); c != CharacterIterator.DONE; c = it.next()) {
            out.append(c);
        }
        return out.toString();
    }

    public static void main(String[] args) {
        String[] zoneIds = {
            "America/Los_Angeles",
            "America/New_York",
            "America/Indiana/Indianapolis",
            "Europe/London",
            "Europe/Paris",
            "Asia/Tokyo",
            "Asia/Kolkata",
            "America/St_Johns",
            "Pacific/Chatham",
            "UTC",
            "Etc/UTC",
            "GMT",
            "Etc/GMT",
            "GMT+05:30",
            "GMT-03:00",
            "GMT+05:30:15",
        };
        for (Locale defaultLocale : new Locale[] {Locale.US, Locale.ROOT}) {
            Locale.setDefault(defaultLocale);
            for (String id : zoneIds) {
                TimeZone tz = TimeZone.getTimeZone(id);
                for (String pattern : new String[] {"z", "zzzz"}) {
                    SimpleDateFormat rootSym = new SimpleDateFormat(pattern, new DateFormatSymbols(Locale.ROOT));
                    rootSym.setTimeZone(tz);
                    SimpleDateFormat rootLoc = new SimpleDateFormat(pattern, Locale.ROOT);
                    rootLoc.setTimeZone(tz);
                    SimpleDateFormat usSym = new SimpleDateFormat(pattern, new DateFormatSymbols(Locale.US));
                    usSym.setTimeZone(tz);
                    System.out.println(defaultLocale + "|" + id + "|" + pattern
                            + "|rootSym=" + rootSym.format(WINTER) + "/" + rootSym.format(SUMMER)
                            + "|rootLoc=" + rootLoc.format(WINTER) + "/" + rootLoc.format(SUMMER)
                            + "|usSym=" + usSym.format(WINTER) + "/" + usSym.format(SUMMER));
                }
            }
        }
        Locale.setDefault(Locale.US);
        TimeZone[] customZones = {
            new SimpleTimeZone(-8 * 3600_000, "CustomPlain"),
            new SimpleTimeZone(
                    -8 * 3600_000, "CustomDST",
                    Calendar.MARCH, 8, -Calendar.SUNDAY, 2 * 3600_000,
                    Calendar.NOVEMBER, 1, -Calendar.SUNDAY, 2 * 3600_000,
                    3600_000),
            new SimpleTimeZone(5 * 3600_000 + 30 * 60_000, "CustomHalf"),
            new SimpleTimeZone(0, "CustomZero"),
            new SimpleTimeZone(5 * 3600_000 + 30 * 60_000 + 15_000, "CustomSec"),
            new SimpleTimeZone(-5 * 3600_000 - 45_000, "CustomNegSec"),
        };
        for (TimeZone tz : customZones) {
            for (String pattern : new String[] {"z", "zzzz"}) {
                SimpleDateFormat f = new SimpleDateFormat(pattern, new DateFormatSymbols(Locale.ROOT));
                f.setTimeZone(tz);
                System.out.println("simple|" + tz.getID() + "|" + pattern
                        + "=" + f.format(WINTER) + "/" + f.format(SUMMER));
            }
        }
        DateFormatSymbols custom = new DateFormatSymbols(Locale.ROOT);
        custom.setZoneStrings(new String[][] {{"America/Los_Angeles", "MyLongStd", "MyShortStd", "MyLongDst", "MyShortDst"}});
        for (String id : new String[] {"America/Los_Angeles", "Asia/Tokyo"}) {
            SimpleDateFormat f = new SimpleDateFormat("z / zzzz", custom);
            f.setTimeZone(TimeZone.getTimeZone(id));
            System.out.println("custom|" + id + "=" + f.format(WINTER) + "|" + f.format(SUMMER));
        }
        SimpleDateFormat switched = new SimpleDateFormat("z / zzzz", Locale.US);
        switched.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
        System.out.println("switched-before=" + switched.format(WINTER) + "|" + switched.format(SUMMER));
        switched.setDateFormatSymbols(new DateFormatSymbols(Locale.ROOT));
        System.out.println("switched-after=" + switched.format(WINTER) + "|" + switched.format(SUMMER));

        SimpleDateFormat iter = new SimpleDateFormat("yyyy z zzzz", new DateFormatSymbols(Locale.ROOT));
        iter.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
        System.out.println("iter=" + text(iter.formatToCharacterIterator(WINTER))
                + "|" + text(iter.formatToCharacterIterator(SUMMER)));
    }
}

import java.text.DateFormatSymbols;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.Supplier;

// Empty caller zone names request locale data this build does not supply.
public class CallerZoneStringGaps {
    private static final String LA = "America/Los_Angeles";
    private static final Date WINTER = new Date(1704067200000L);
    private static final Date SUMMER = new Date(1719792000000L);

    private static SimpleDateFormat format(Locale locale, String pattern, String[][] rows, String zone) {
        DateFormatSymbols symbols = new DateFormatSymbols(Locale.US);
        symbols.setZoneStrings(rows);
        SimpleDateFormat format = new SimpleDateFormat(pattern, locale);
        format.setDateFormatSymbols(symbols);
        format.setTimeZone(TimeZone.getTimeZone(zone));
        return format;
    }

    private static void show(String label, Supplier<String> call) {
        try {
            System.out.println(label + "=" + call.get());
        } catch (UnsupportedOperationException e) {
            System.out.println(label + "=refused");
        } catch (RuntimeException e) {
            System.out.println(label + "=" + e.getClass().getSimpleName());
        }
    }

    private static String parse(SimpleDateFormat format, String text) {
        ParsePosition position = new ParsePosition(0);
        Date date = format.parse(text, position);
        return date != null && position.getIndex() > 0 ? "parsed" : "failed";
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        String[][] emptyStandard = {{LA, "", "WS", "West daylight", "WD"}};
        SimpleDateFormat longStandard = format(Locale.US, "zzzz", emptyStandard, LA);
        show("empty standard format", () -> longStandard.format(WINTER));
        SimpleDateFormat shortStandard = format(Locale.US, "z", emptyStandard, LA);
        show("unread empty standard", () -> shortStandard.format(WINTER));
        show("empty before daylight", () -> parse(longStandard, "WD"));
        String[][] afterEmpty = longStandard.getDateFormatSymbols().getZoneStrings();
        System.out.println("empty unchanged=" + afterEmpty[0][1].isEmpty());

        String[][] emptyDaylight = {{LA, "West standard", "WS", "", "WD"}};
        SimpleDateFormat longDaylight = format(Locale.US, "zzzz", emptyDaylight, LA);
        show("unread empty daylight", () -> longDaylight.format(WINTER));
        show("empty daylight format", () -> longDaylight.format(SUMMER));
        show("empty before short daylight", () -> parse(longDaylight, "WD"));

        String[][] nullStandard = {{LA, null, "WS", "West daylight", "WD"}};
        SimpleDateFormat nullFormat = format(Locale.US, "zzzz", nullStandard, LA);
        show("null standard format", () -> nullFormat.format(WINTER));
        show("null before daylight", () -> parse(nullFormat, "WD"));
        System.out.println("null unchanged=" + (nullFormat.getDateFormatSymbols().getZoneStrings()[0][1] == null));

        String[][] emptyPair = {{LA, "West standard", "WS", "", "WD"}};
        SimpleDateFormat pairedLong = format(Locale.US, "z", emptyPair, "UTC");
        show("empty paired long", () -> parse(pairedLong, "West standard"));
        System.out.println("empty paired zone unchanged=" + pairedLong.getTimeZone().getID().equals("UTC"));
        System.out.println("empty paired cell unchanged="
                + pairedLong.getDateFormatSymbols().getZoneStrings()[0][3].isEmpty());
        String[][] nullPair = {{LA, "West standard", "WS", "West daylight", null}};
        SimpleDateFormat pairedShort = format(Locale.US, "Z", nullPair, "UTC");
        show("null paired short", () -> parse(pairedShort, "WS"));
        System.out.println("null paired zone unchanged=" + pairedShort.getTimeZone().getID().equals("UTC"));
        System.out.println("null paired cell unchanged="
                + (pairedShort.getDateFormatSymbols().getZoneStrings()[0][4] == null));
        String[][] unreadPair = {{LA, "West standard", "WS", "West daylight", ""}};
        SimpleDateFormat unreadShortDaylight = format(Locale.US, "z", unreadPair, "UTC");
        show("unread later cell", () -> parse(unreadShortDaylight, "West standard"));

        String[][] custom = {{"GMT+03:00", "", "", "", ""},
                {"Asia/Tokyo", "Tokyo standard", "X", "Tokyo daylight", "XD"}};
        SimpleDateFormat customFormat = format(Locale.US, "z", custom, "GMT+03:00");
        show("custom before later name", () -> parse(customFormat, "X"));
        show("custom before later column", () -> parse(customFormat, "WD"));
        show("GMT bypass", () -> parse(customFormat, "GMT"));
        show("numeric bypass", () -> parse(customFormat, "+0300"));
        System.out.println("custom unchanged=" + customFormat.getDateFormatSymbols().getZoneStrings()[0][1].isEmpty());

        SimpleDateFormat root = format(Locale.ROOT, "z", emptyStandard, LA);
        show("root empty", () -> parse(root, "WD"));
        SimpleDateFormat script = format(Locale.forLanguageTag("en-Dsrt-US"), "z", emptyStandard, LA);
        show("script empty", () -> parse(script, "WD"));
        SimpleDateFormat numeric = format(Locale.US, "Z", emptyStandard, LA);
        show("numeric format bypass", () -> numeric.format(WINTER));
        show("numeric parse reads name", () -> parse(numeric, "WD"));
        SimpleDateFormat missing = format(Locale.US, "z", emptyStandard, "UTC");
        show("missing zone bypass", () -> missing.format(WINTER));
    }
}

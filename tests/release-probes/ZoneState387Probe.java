import java.text.AttributedCharacterIterator;
import java.text.DateFormatSymbols;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class ZoneState387Probe {
    private static DateFormatSymbols symbols(Locale locale) {
        DateFormatSymbols symbols = new DateFormatSymbols(locale);
        symbols.setZoneStrings(new String[][] {
                {"America/New_York", "East standard", "ES", "East daylight", "ED"},
                {"America/Los_Angeles", "West standard", "WS", "West daylight", "WD"},
                {"Europe/London", "London standard", "LS", "London daylight", "LD"},
                {"UTC", "Zero standard", "ZS", "Zero daylight", "ZD"}
        });
        return symbols;
    }

    private static String iteratorText(AttributedCharacterIterator it) {
        StringBuilder text = new StringBuilder();
        for (char c = it.first(); c != AttributedCharacterIterator.DONE; c = it.next()) {
            text.append(c);
        }
        return text.toString();
    }

    private static void attempt(String kind, Locale locale, String own, boolean caller,
                                String pattern, String input) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SimpleDateFormat format = new SimpleDateFormat(pattern, locale);
        if (caller) {
            format.setDateFormatSymbols(symbols(locale));
        }
        format.setTimeZone(TimeZone.getTimeZone(own));
        ParsePosition position = new ParsePosition(0);
        try {
            Date date = format.parse(input, position);
            String rendered = date == null ? "null" : format.format(date);
            String iterator = date == null ? "null" : iteratorText(format.formatToCharacterIterator(date));
            System.out.println(kind + "|" + locale.toLanguageTag() + "|" + own + "|" + caller
                    + "|" + pattern + "|" + input + "|" + position.getIndex() + "|"
                    + position.getErrorIndex() + "|" + format.getTimeZone().getID() + "|"
                    + (date == null ? "null" : date.getTime()) + "|" + rendered + "|" + iterator);
        } catch (RuntimeException e) {
            System.out.println(kind + "|" + locale.toLanguageTag() + "|" + own + "|" + caller
                    + "|" + pattern + "|" + input + "|" + e.getClass().getSimpleName() + "|"
                    + format.getTimeZone().getID());
        }
    }

    private static void externalCalendar() {
        for (boolean caller : new boolean[] {false, true}) {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd z", Locale.US);
            if (caller) {
                format.setDateFormatSymbols(symbols(Locale.US));
            }
            format.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            Date date = new Date(1704067200000L);
            format.getCalendar().setTime(date);
            format.getCalendar().set(Calendar.ZONE_OFFSET, 0);
            format.getCalendar().set(Calendar.DST_OFFSET, 0);
            System.out.println("external|" + caller + "|" + format.format(date));
        }
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        for (Locale locale : new Locale[] {Locale.ROOT, Locale.ENGLISH, Locale.US}) {
            for (String own : new String[] {"America/New_York", "America/Los_Angeles", "Europe/London", "UTC"}) {
                for (boolean caller : new boolean[] {false, true}) {
                    attempt("reformat", locale, own, caller, "yyyy-MM-dd z", "2024-01-01 GMT");
                    attempt("reformat", locale, own, caller, "yyyy-MM-dd z", "2024-07-01 GMT");
                    attempt("reformat", locale, own, caller, "yyyy-MM-dd Z", "2024-01-01 +0200");
                    attempt("reformat", locale, own, caller, "yyyy-MM-dd X", "2024-01-01 Z");
                }
            }
            for (boolean caller : new boolean[] {false, true}) {
                if (!caller && locale == Locale.ROOT) {
                    continue;
                }
                String standard = caller ? "WS" : "PST";
                String daylight = caller ? "WD" : "PDT";
                for (String pattern : new String[] {"z z", "Z zzzz", "z Z"}) {
                    for (String input : new String[] {"GMT " + standard, "+0200 " + daylight,
                            standard + " GMT", daylight + " +0200", daylight + " " + standard,
                            standard + " " + daylight}) {
                        attempt("two", locale, "America/Los_Angeles", caller, pattern, input);
                    }
                }
            }
        }
        externalCalendar();
    }
}

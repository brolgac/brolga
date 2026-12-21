import java.text.DateFormatSymbols;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class RootZone384 {
    private static SimpleDateFormat format(String pattern, boolean explicitSymbols) {
        SimpleDateFormat format = explicitSymbols
                ? new SimpleDateFormat(pattern, new DateFormatSymbols(Locale.ROOT))
                : new SimpleDateFormat(pattern, Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format;
    }

    private static void offsets() {
        for (String pattern : new String[] {"z", "zzzz", "Z", "ZZZZ"}) {
            for (boolean explicitSymbols : new boolean[] {false, true}) {
                for (String input : new String[] {"GMT", "GMT0", "GMT+5:30", "GMT+24:00",
                        "GMT+01:60", "+2400", "+0260", "-0800", " +1234"}) {
                    SimpleDateFormat format = format(pattern, explicitSymbols);
                    ParsePosition position = new ParsePosition(0);
                    Date date = format.parse(input, position);
                    System.out.println(pattern + "|" + explicitSymbols + "|" + input + "|"
                            + position.getIndex() + "|" + position.getErrorIndex() + "|"
                            + format.getTimeZone().getID() + "|"
                            + (date == null ? "null" : date.getTime()));
                }
            }
        }

        DateFormatSymbols symbols = new DateFormatSymbols(Locale.US);
        symbols.setZoneStrings(new String[][] {{"America/Los_Angeles", "Pacific", "PT", "Pacific", "PT"}});
        SimpleDateFormat caller = new SimpleDateFormat("z", Locale.ROOT);
        caller.setDateFormatSymbols(symbols);
        caller.setTimeZone(TimeZone.getTimeZone("UTC"));
        ParsePosition position = new ParsePosition(0);
        Date date = caller.parse("PT", position);
        System.out.println("caller|PT|" + position.getIndex() + "|" + position.getErrorIndex() + "|"
                + caller.getTimeZone().getID() + "|" + (date == null ? "null" : date.getTime()));

        String[][] zones = {{"UTC", "Asia/Tokyo"}, {"UTC", "Europe/London"},
                {"Europe/London", "Asia/Tokyo"}};
        for (String pattern : new String[] {"z", "zzzz", "Z", "ZZZZ"}) {
            for (boolean explicitSymbols : new boolean[] {false, true}) {
                for (String[] pair : zones) {
                    TimeZone.setDefault(TimeZone.getTimeZone(pair[0]));
                    SimpleDateFormat format = format(pattern, explicitSymbols);
                    format.setTimeZone(TimeZone.getTimeZone(pair[1]));
                    ParsePosition directPosition = new ParsePosition(0);
                    Date directDate = format.parse("GMT+01:30", directPosition);
                    System.out.println("zone|" + pair[0] + "|" + pair[1] + "|" + pattern + "|"
                            + explicitSymbols + "|GMT+01:30|" + directPosition.getIndex() + "|"
                            + directPosition.getErrorIndex() + "|" + format.getTimeZone().getID()
                            + "|" + (directDate == null ? "null" : directDate.getTime()));
                }
            }
        }
    }

    private static void refusals() {
        for (String pattern : new String[] {"z", "zzzz", "Z", "ZZZZ"}) {
            for (boolean explicitSymbols : new boolean[] {false, true}) {
                for (String input : new String[] {"EST", "EDT", "UTC", "PDT", "Kyiv (+1)",
                        "bogus", " EST", " GMT", " GMT+01:30", " GMT+24:00", " GMT+5:30"}) {
                    SimpleDateFormat format = format(pattern, explicitSymbols);
                    try {
                        format.parse(input, new ParsePosition(0));
                        System.out.println(pattern + "|" + explicitSymbols + "|" + input + "=accepted");
                    } catch (UnsupportedOperationException e) {
                        System.out.println(pattern + "|" + explicitSymbols + "|" + input + "=refused");
                    }
                }
            }
        }

        String[][] zones = {{"UTC", "Asia/Tokyo"}, {"UTC", "Europe/London"},
                {"Europe/London", "Asia/Tokyo"}};
        for (String pattern : new String[] {"z", "zzzz", "Z", "ZZZZ"}) {
            for (boolean explicitSymbols : new boolean[] {false, true}) {
                for (String[] pair : zones) {
                    TimeZone.setDefault(TimeZone.getTimeZone(pair[0]));
                    SimpleDateFormat format = format(pattern, explicitSymbols);
                    format.setTimeZone(TimeZone.getTimeZone(pair[1]));
                    try {
                        format.parse(" GMT+01:30", new ParsePosition(0));
                        System.out.println("zone|" + pair[0] + "|" + pair[1] + "|" + pattern + "|"
                                + explicitSymbols + "| GMT+01:30=accepted|"
                                + format.getTimeZone().getID());
                    } catch (UnsupportedOperationException e) {
                        System.out.println("zone|" + pair[0] + "|" + pair[1] + "|" + pattern + "|"
                                + explicitSymbols + "| GMT+01:30=refused|"
                                + format.getTimeZone().getID());
                    }
                }
            }
        }
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        if ("refusals".equals(System.getenv("ROOT_ZONE_CASES"))) {
            refusals();
        } else {
            offsets();
        }
    }
}

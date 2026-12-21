import java.text.DateFormatSymbols;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Where a date parse ends, and the index it reports when a field fails after blanks. */
public class DateFormatPositions {
    static final String LOS_ANGELES = "America/Los_Angeles";
    static final String[] BLANKS = {"", " ", "  ", "\t", " \t ", "\n", "\u00a0"};
    static final String[] ZONES = {"", "bogus", "GMT", "gmt", "GMTx", "GMT+", "GMT+x", "GMT+1", "GMT+1:", "GMT+1:0", "GMT+1:00", "GMT+10:5",
            "GMT+10:60", "GMT+24:00", "GMT+25", "GMT-", "GMT 1", "+", "-", "+x", "+1", "+123", "+0100", "+0160", "+2400", "+01:00", "+1:00",
            "-0800", "-08", "+01000", "PST", "pst", "PS", "PSTx", "PDT", "Pacific Standard Time", "Pacific", "UTC", "Z", "+01x", "+010x", "5"};
    static final String[] FIELDS = {"G", "y", "yyyy", "Y", "M", "MMM", "MMMM", "L", "w", "W", "D", "d", "F", "E", "EEEE", "u", "a", "H", "k",
            "K", "h", "m", "s", "S", "z", "Z", "X", "XX", "XXX", "'q'", "d z", "z d", "HHmm", "yyyyMMdd", "MMM d"};
    static final String[] TEXTS = {"", " ", "  ", "\t", " x", "x", "  x", " 5", "5", "5 ", "5  ", "5 x", "51", "5 1", "5x", "Jan", " Jan",
            "Jan ", "Jan x", "AD", " AD", "am", " am", "Mon", " Mon", "q", " q", "-", " -", "+", " +", "2024 1 2", "2024  x"};

    static String outcome(SimpleDateFormat format, String text, int start) {
        ParsePosition position = new ParsePosition(start);
        try {
            Date date = format.parse(text, position);
            return (date == null ? "null" : Long.toString(date.getTime())) + " " + position.getIndex() + "/" + position.getErrorIndex();
        } catch (RuntimeException e) {
            return e.getClass().getName();
        }
    }

    static void zones() {
        for (String table : new String[] {"stock", "custom", "empty"}) {
            DateFormatSymbols symbols = new DateFormatSymbols(Locale.US);
            if (table.equals("custom")) {
                symbols.setZoneStrings(new String[][] {{LOS_ANGELES, "Pacific", "PS", "Summer", "PD"}});
            } else if (table.equals("empty")) {
                symbols.setZoneStrings(new String[0][]);
            }
            for (String pattern : new String[] {"z", "Z", "yyyy z", "yyyyz", "X", "XXX"}) {
                for (int i = 0; i < BLANKS.length; i++) {
                    StringBuilder line = new StringBuilder(table + " " + pattern + " " + i);
                    for (String zone : ZONES) {
                        SimpleDateFormat format = new SimpleDateFormat(pattern, symbols);
                        format.setTimeZone(TimeZone.getTimeZone(LOS_ANGELES));
                        String year = !pattern.startsWith("yyyy") ? "" : pattern.contains(" ") ? "2024 " : "2024";
                        line.append(" | ").append(outcome(format, "zz" + year + BLANKS[i] + zone, 2));
                        if (!format.getTimeZone().getID().equals(LOS_ANGELES)) {
                            line.append(' ').append(format.getTimeZone().getID());
                        }
                    }
                    System.out.println(line);
                }
            }
        }
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        for (String field : FIELDS) {
            StringBuilder line = new StringBuilder(field);
            for (String text : TEXTS) {
                line.append(" | ").append(outcome(new SimpleDateFormat(field, Locale.US), text, 0));
            }
            System.out.println(line + " | " + outcome(new SimpleDateFormat(field, Locale.US), "5", 1));
        }
        zones();
    }
}

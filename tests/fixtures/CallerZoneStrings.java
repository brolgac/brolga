import java.text.AttributedCharacterIterator;
import java.text.DateFormatSymbols;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class CallerZoneStrings {
    private static final String LA = "America/Los_Angeles";
    private static final String NY = "America/New_York";
    private static final TimeZone PACIFIC = TimeZone.getTimeZone(LA);
    private static final Date WINTER = new Date(1704067200000L);
    private static final Date SUMMER = new Date(1719792000000L);
    private static final String[][] PARTIAL = {{LA, "my standard", "MYS", "my daylight", "MYD"}};
    private static final String[][] MISSING = {{NY, "east standard", "EAS", "east daylight", "EAD"}};
    private static final String[][] EXTRA = {{LA, "my standard", "MYS", "my daylight", "MYD",
            "my generic", "MYG"}};
    private static final String[] INPUTS = {"MYS", "MYD", "my standard", "my daylight", "PST",
            "Pacific Standard Time", "EAS", "east standard", "MYG", "my generic"};

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        DateFormatSymbols us = new DateFormatSymbols(Locale.US);
        String[][] full = us.getZoneStrings();
        int found = 0;
        for (String[] row : full) {
            if (row[0].equals(LA)) {
                row[1] = "my standard";
                row[2] = "MYS";
                row[3] = "my daylight";
                row[4] = "MYD";
                found++;
            }
        }
        System.out.println("TABLE\tfullRows\t" + full.length + "\tlaRows\t" + found);
        table("full", Locale.US, full, false);
        table("partial", Locale.US, PARTIAL, false);
        table("root-caller", Locale.ROOT, PARTIAL, false);
        table("missing", Locale.US, MISSING, false);
        table("extra", Locale.US, EXTRA, false);
        table("setter", Locale.US, PARTIAL, true);
        table("scripted", Locale.forLanguageTag("en-Dsrt-US"), PARTIAL, false);
        cloneCase();
        edgeCases();
        seasonalNames();
        reformatAfterParse();
    }

    private static void table(String label, Locale locale, String[][] rows, boolean setter) {
        for (String pattern : new String[] {"z", "zzzz"}) {
            try {
                DateFormatSymbols symbols = new DateFormatSymbols(locale);
                symbols.setZoneStrings(rows);
                SimpleDateFormat format;
                if (setter) {
                    format = new SimpleDateFormat(pattern, Locale.US);
                    format.setDateFormatSymbols(symbols);
                } else {
                    format = new SimpleDateFormat(pattern, symbols);
                }
                show(label, pattern, format);
            } catch (RuntimeException e) {
                System.out.println("ERROR\t" + label + "\t" + pattern + "\t" + e.getClass().getSimpleName());
            }
        }
    }

    private static void show(String label, String pattern, SimpleDateFormat format) {
        format.setTimeZone(PACIFIC);
        for (Date date : new Date[] {WINTER, SUMMER}) {
            try {
                System.out.println("FORMAT\t" + label + "\t" + pattern + "\t" + date.getTime()
                        + "\t" + format.format(date));
            } catch (RuntimeException e) {
                System.out.println("FORMAT\t" + label + "\t" + pattern + "\tTHROW\t"
                        + e.getClass().getSimpleName());
            }
        }
        for (String input : INPUTS) {
            format.setTimeZone(PACIFIC);
            ParsePosition position = new ParsePosition(0);
            try {
                Date date = format.parse(input, position);
                System.out.println("PARSE\t" + label + "\t" + pattern + "\t" + input + "\t"
                        + position.getIndex() + "\t" + position.getErrorIndex() + "\t"
                        + (date == null ? "null" : date.getTime()) + "\t" + format.getTimeZone().getID());
            } catch (RuntimeException e) {
                System.out.println("PARSE\t" + label + "\t" + pattern + "\t" + input + "\tTHROW\t"
                        + e.getClass().getSimpleName());
            }
        }
    }

    private static void cloneCase() {
        DateFormatSymbols symbols = new DateFormatSymbols(Locale.US);
        symbols.setZoneStrings(PARTIAL);
        SimpleDateFormat original = new SimpleDateFormat("z", symbols);
        SimpleDateFormat clone = (SimpleDateFormat) original.clone();
        original.setDateFormatSymbols(new DateFormatSymbols(Locale.US));
        show("clone-before-change", "z", clone);
        show("original-after-change", "z", original);
        DateFormatSymbols extracted = clone.getDateFormatSymbols();
        extracted.setZoneStrings(EXTRA);
        show("clone-after-extracted-change", "z", clone);
    }

    private static void edgeCases() {
        String[][] duplicates = {
            {NY, "east standard", "DUP", "east daylight", "DUD"},
            {LA, "west standard", "DUP", "west daylight", "DUD"}
        };
        for (String pattern : new String[] {"z", "zzzz", "Z", "ZZZZ"}) {
            DateFormatSymbols missingSymbols = new DateFormatSymbols(Locale.US);
            missingSymbols.setZoneStrings(PARTIAL);
            SimpleDateFormat missing = new SimpleDateFormat(pattern, missingSymbols);
            missing.setTimeZone(TimeZone.getTimeZone("UTC"));
            System.out.println("ZERO\t" + pattern + "\t" + missing.format(WINTER));
            for (String own : new String[] {"UTC", LA, NY}) {
                for (String fallback : new String[] {"UTC", LA, NY}) {
                    TimeZone.setDefault(TimeZone.getTimeZone(fallback));
                    DateFormatSymbols duplicateSymbols = new DateFormatSymbols(Locale.US);
                    duplicateSymbols.setZoneStrings(duplicates);
                    SimpleDateFormat format = new SimpleDateFormat(pattern, duplicateSymbols);
                    format.setTimeZone(TimeZone.getTimeZone(own));
                    ParsePosition position = new ParsePosition(0);
                    Date date = format.parse("DUP", position);
                    System.out.println("DUP\t" + pattern + "\t" + own + "\t" + fallback + "\t"
                            + position.getIndex() + "\t" + position.getErrorIndex() + "\t"
                            + (date == null ? "null" : date.getTime()) + "\t" + format.getTimeZone().getID());
                }
            }
        }
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    }

    private static void seasonalNames() {
        String[][] distinct = {{LA, "standard", "STD", "daylight", "DST"}};
        String[][] shared = {{LA, "Pacific", "PT", "PACIFIC", "pt"}};
        String[][] crossWidth = {{LA, "Pacific", "STD", "daylight", "Pacific"}};
        for (String pattern : new String[] {"yyyy-MM-dd z", "yyyy-MM-dd zzzz", "yyyy-MM-dd Z",
                "yyyy-MM-dd ZZZZ"}) {
            for (String day : new String[] {"2024-01-01", "2024-07-01"}) {
                seasonal("distinct", pattern, distinct, day, "STD");
                seasonal("distinct", pattern, distinct, day, "DST");
                seasonal("shared", pattern, shared, day, "PT");
                seasonal("shared", pattern, shared, day, "Pacific");
                seasonal("cross-width", pattern, crossWidth, day, "Pacific");
            }
        }
    }

    private static void seasonal(String label, String pattern, String[][] rows, String day, String name) {
        DateFormatSymbols symbols = new DateFormatSymbols(Locale.US);
        symbols.setZoneStrings(rows);
        SimpleDateFormat format = new SimpleDateFormat(pattern, symbols);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        String input = day + " " + name;
        ParsePosition position = new ParsePosition(0);
        Date date = format.parse(input, position);
        System.out.println("SEASONAL\t" + label + "\t" + pattern + "\t" + input + "\t"
                + position.getIndex() + "\t" + position.getErrorIndex() + "\t"
                + (date == null ? "null" : date.getTime()) + "\t" + format.getTimeZone().getID());
    }

    private static void reformatAfterParse() {
        String[][] rows = {{LA, "West standard", "WS", "West daylight", "WD"}};
        for (String pattern : new String[] {"z", "zzzz", "Z", "ZZZZ"}) {
            for (String input : new String[] {"2024-01-01 WD", "2024-07-01 WS"}) {
                DateFormatSymbols symbols = new DateFormatSymbols(Locale.US);
                symbols.setZoneStrings(rows);
                SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd " + pattern, symbols);
                format.setTimeZone(PACIFIC);
                ParsePosition position = new ParsePosition(0);
                Date date = format.parse(input, position);
                String iteratorText = "null";
                if (date != null) {
                    AttributedCharacterIterator iterator = format.formatToCharacterIterator(date);
                    StringBuilder text = new StringBuilder();
                    for (char c = iterator.first(); c != AttributedCharacterIterator.DONE; c = iterator.next()) {
                        text.append(c);
                    }
                    iteratorText = text.toString();
                }
                System.out.println("REFORMAT\t" + pattern + "\t" + input + "\t"
                        + position.getIndex() + "\t" + position.getErrorIndex() + "\t"
                        + (date == null ? "null" : date.getTime()) + "\t"
                        + iteratorText + "\t" + (date == null ? "null" : format.format(date)));
            }
        }
    }
}

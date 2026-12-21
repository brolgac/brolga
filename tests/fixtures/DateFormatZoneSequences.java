import java.text.DateFormatSymbols;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/** What a date formatter writes after random steps that leave a zone or an offset in its calendar. */
public class DateFormatZoneSequences {
    static final Date WINTER = new Date(1704067200000L); // 2024-01-01T00:00Z
    static final Date SUMMER = new Date(1719792000000L); // 2024-07-01T00:00Z
    static final String[] PATTERNS = {"yyyy-MM-dd HH:mm z", "yyyy-MM-dd HH:mm Z", "yyyy-MM-dd HH:mm XXX", "yyyy-MM-dd HH:mm z 'end'"};
    static final String[] STEPS = {"parse-gmt", "parse-offset", "parse-standard", "parse-daylight", "parse-none", "parse-fails", "format",
        "clone", "setCalendar", "setTimeZone", "read-field", "read-time", "set-hour", "set-zone", "set-saving", "set-time", "clear",
        "two-digit", "symbols"};

    static String parse(SimpleDateFormat format, String text) {
        ParsePosition at = new ParsePosition(0);
        Date date = format.parse(text, at);
        return (date == null ? "null@" + at.getErrorIndex() : date.getTime() + "@" + at.getIndex());
    }

    static SimpleDateFormat apply(SimpleDateFormat format, String step, StringBuilder log) {
        Calendar calendar = format.getCalendar();
        switch (step) {
            case "parse-gmt" -> log.append(parse(format, "2024-03-05 06:07 GMT end"));
            case "parse-offset" -> log.append(parse(format, "2024-03-05 06:07 +0930 end"));
            case "parse-standard" -> log.append(parse(format, "2024-07-05 06:07 PST end"));
            case "parse-daylight" -> log.append(parse(format, "2024-01-05 06:07 PDT end"));
            case "parse-none" -> log.append(parse(format, "2024-01-05 06:07"));
            case "parse-fails" -> log.append(parse(format, "2024-01-05 06:07 PST start"));
            case "format" -> log.append(format.format(SUMMER));
            case "clone" -> format = (SimpleDateFormat) format.clone();
            case "setCalendar" -> {
                Calendar paris = new GregorianCalendar(TimeZone.getTimeZone("Europe/Paris"), Locale.US);
                paris.setTime(WINTER);
                format.setCalendar(paris);
            }
            case "setTimeZone" -> format.setTimeZone(TimeZone.getTimeZone("Asia/Tokyo"));
            case "read-field" -> log.append(calendar.get(Calendar.HOUR_OF_DAY));
            case "read-time" -> calendar.getTime();
            case "set-hour" -> calendar.set(Calendar.HOUR_OF_DAY, 5);
            case "set-zone" -> calendar.set(Calendar.ZONE_OFFSET, 3_600_000);
            case "set-saving" -> calendar.set(Calendar.DST_OFFSET, 1_800_000);
            case "set-time" -> calendar.setTime(WINTER);
            case "clear" -> calendar.clear();
            case "two-digit" -> format.set2DigitYearStart(WINTER);
            case "symbols" -> {
                DateFormatSymbols symbols = new DateFormatSymbols(Locale.US);
                symbols.setZoneStrings(new String[][] {
                    {"America/New_York", "East standard", "EST", "East daylight", "EDT"},
                    {"America/Los_Angeles", "West standard", "PST", "West daylight", "PDT"},
                    {"Europe/Paris", "Paris standard", "PAS", "Paris daylight", "PAD"},
                    {"Asia/Tokyo", "Tokyo standard", "TOS", "Tokyo daylight", "TOD"},
                    {"UTC", "Zero standard", "UTC", "Zero daylight", "UTC"}});
                format.setDateFormatSymbols(symbols);
            }
            default -> throw new AssertionError(step);
        }
        return format;
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        Random random = new Random(3870);
        for (int i = 0; i < 3000; i++) {
            SimpleDateFormat format = new SimpleDateFormat(PATTERNS[i % PATTERNS.length], Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            format.getCalendar().setTime(WINTER); // a new formatter's calendar holds the current time
            StringBuilder log = new StringBuilder("#" + i + " " + format.toPattern());
            try {
                for (int n = 0; n < 4; n++) {
                    String step = STEPS[random.nextInt(STEPS.length)];
                    log.append(" | ").append(step).append(' ');
                    format = apply(format, step, log);
                }
                log.append(" | ").append(format.getTimeZone().getID()).append(" | ").append(format.format(WINTER)).append(" | ")
                        .append(format.format(SUMMER)).append(" | ").append(format.format(WINTER));
            } catch (RuntimeException e) {
                log.append(" ! ").append(e.getClass().getName());
            }
            System.out.println(log);
        }
    }
}

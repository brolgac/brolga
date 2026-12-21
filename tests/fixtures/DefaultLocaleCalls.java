import java.text.DateFormatSymbols;
import java.text.DecimalFormat;
import java.text.MessageFormat;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DecimalStyle;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.Calendar;
import java.util.Currency;
import java.util.Date;
import java.util.Locale;
import java.util.Scanner;
import java.util.TimeZone;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.SimpleFormatter;

/**
 * Ordinary calls that use the default locale, which the environment sets. A call prints its
 * result or the class of the exception it throws. Each line names the locale its result depends
 * on. Where this library has no data for that locale, the call may throw
 * UnsupportedOperationException where the JVM prints a result; a call whose locale has data, or
 * that needs none, prints the JVM's result, and nothing prints a different result.
 */
public class DefaultLocaleCalls {
    /** The locale a call's result depends on. */
    enum Needs {
        /** No locale data: every environment prints the JVM's result. */
        NONE,
        /** The default format locale. */
        FORMAT,
        /** The default display locale, which also names the default locale. */
        DISPLAY,
        /** A locale the program names, which the library has no data for. */
        MISSING
    }

    static void show(Needs needs, String label, Supplier<Object> call) {
        String head = "[" + needs.name().charAt(0) + "] " + label + " | ";
        try {
            System.out.println(head + call.get());
        } catch (RuntimeException e) {
            System.out.println(head + "THROWS " + e.getClass().getSimpleName());
        }
    }

    /** The token with every character outside ASCII written as an escape, for a label. */
    static String escaped(String token) {
        StringBuilder text = new StringBuilder();
        for (char c : token.toCharArray()) {
            text.append(c < 128 ? String.valueOf(c) : String.format("\\u%04x", (int) c));
        }
        return text.toString();
    }

    static String scanInt(String token) {
        Scanner scanner = new Scanner(token);
        return scanner.hasNextInt() ? "" + scanner.nextInt() : "-";
    }

    static String scanDouble(String token) {
        Scanner scanner = new Scanner(token);
        return scanner.hasNextDouble() ? "" + scanner.nextDouble() : "-";
    }

    static String logged(String pattern, Object parameter) {
        LogRecord record = new LogRecord(Level.INFO, pattern);
        record.setParameters(new Object[] {parameter});
        return new SimpleFormatter().formatMessage(record);
    }

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        LocalDate day = LocalDate.of(2026, 12, 11);
        ZonedDateTime moment = ZonedDateTime.of(2026, 7, 4, 15, 30, 0, 0, ZoneId.of("Europe/Paris"));

        show(Needs.NONE, "default", () -> Locale.getDefault());
        show(Needs.NONE, "format", () -> Locale.getDefault(Locale.Category.FORMAT));
        show(Needs.NONE, "display", () -> Locale.getDefault(Locale.Category.DISPLAY));
        show(Needs.NONE, "properties", () -> System.getProperty("user.language") + "," + System.getProperty("user.script")
                + "," + System.getProperty("user.country") + "," + System.getProperty("user.variant") + ","
                + System.getProperty("user.language.format") + "," + System.getProperty("user.script.format")
                + "," + System.getProperty("user.country.format") + "," + System.getProperty("user.variant.format")
                + "," + System.getProperty("user.language.display"));
        show(Needs.NONE, "tag", () -> Locale.getDefault().toLanguageTag() + " " + Locale.getDefault().hashCode()
                + " " + Locale.getDefault().getScript());
        show(Needs.NONE, "tag format", () -> Locale.getDefault(Locale.Category.FORMAT).toLanguageTag() + " "
                + Locale.getDefault(Locale.Category.FORMAT).hashCode());
        show(Needs.NONE, "round trip", () -> Locale.forLanguageTag(Locale.getDefault().toLanguageTag()).equals(Locale.getDefault()));

        show(Needs.NONE, "println(1.5)", () -> 1.5);
        show(Needs.NONE, "LocalDate.toString", () -> day.toString());
        show(Needs.NONE, "format %s", () -> String.format("%s files", "three"));
        show(Needs.NONE, "format %b %c %x %o", () -> String.format("%b %c %08x %o", true, 'x', 255, 8));
        show(Needs.NONE, "format %S", () -> String.format("%S", "title"));
        show(Needs.FORMAT, "format %d", () -> String.format("%d files", 3));
        show(Needs.FORMAT, "format %.2f", () -> String.format("%.2f", 1234.5));
        show(Needs.FORMAT, "format %,d", () -> String.format("%,d", 1234567));
        show(Needs.FORMAT, "format %e", () -> String.format("%e", 1234.5));
        show(Needs.NONE, "format Locale.ROOT", () -> String.format(Locale.ROOT, "%d %.2f", 1234567, 1234.5));
        show(Needs.NONE, "MessageFormat text", () -> MessageFormat.format("{0} files", "three"));
        show(Needs.FORMAT, "MessageFormat {0}", () -> MessageFormat.format("{0} files", 1234));
        show(Needs.FORMAT, "NumberFormat", () -> NumberFormat.getInstance().format(1234.5));
        show(Needs.FORMAT, "percent", () -> NumberFormat.getPercentInstance().format(0.25));
        show(Needs.FORMAT, "currency", () -> NumberFormat.getCurrencyInstance().format(1.5));
        show(Needs.FORMAT, "DecimalFormat #.00", () -> new DecimalFormat("#.00").format(1.5));
        show(Needs.FORMAT, "DecimalStyle", () -> DecimalStyle.ofDefaultLocale().getDecimalSeparator());
        show(Needs.NONE, "ofPattern yyyy-MM-dd", () -> DateTimeFormatter.ofPattern("yyyy-MM-dd").format(day));
        show(Needs.FORMAT, "ofPattern d MMMM", () -> DateTimeFormatter.ofPattern("d MMMM").format(day));
        show(Needs.FORMAT, "ofPattern EEE", () -> DateTimeFormatter.ofPattern("EEE").format(day));
        show(Needs.FORMAT, "ofPattern h a", () -> DateTimeFormatter.ofPattern("h a").format(moment));
        show(Needs.FORMAT, "ofPattern zone name", () -> DateTimeFormatter.ofPattern("zzzz").format(moment));
        show(Needs.FORMAT, "ofPattern offset O", () -> DateTimeFormatter.ofPattern("O").format(moment));
        show(Needs.FORMAT, "ofPattern week", () -> DateTimeFormatter.ofPattern("YYYY-'W'ww-e").format(day));
        show(Needs.FORMAT, "ofLocalizedDate SHORT", () -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).format(day));
        show(Needs.NONE, "ISO_LOCAL_DATE", () -> DateTimeFormatter.ISO_LOCAL_DATE.format(day));
        show(Needs.NONE, "RFC_1123", () -> DateTimeFormatter.RFC_1123_DATE_TIME.format(moment));
        show(Needs.NONE, "parse ISO", () -> LocalDateTime.parse("2026-12-11T10:15:30"));
        show(Needs.DISPLAY, "Month name", () -> Month.MAY.getDisplayName(TextStyle.FULL, Locale.getDefault()));
        show(Needs.DISPLAY, "DayOfWeek name", () -> DayOfWeek.MONDAY.getDisplayName(TextStyle.SHORT, Locale.getDefault()));
        show(Needs.DISPLAY, "WeekFields", () -> WeekFields.of(Locale.getDefault()));
        show(Needs.FORMAT, "SimpleDateFormat yyyy-MM-dd", () -> new SimpleDateFormat("yyyy-MM-dd").format(new Date(0)));
        show(Needs.FORMAT, "SimpleDateFormat MMM", () -> new SimpleDateFormat("MMM").format(new Date(0)));
        show(Needs.NONE, "Date.toString", () -> new Date(0));
        show(Needs.FORMAT, "Calendar", () -> Calendar.getInstance().get(Calendar.YEAR));
        show(Needs.FORMAT, "Calendar first day", () -> Calendar.getInstance().getFirstDayOfWeek());
        show(Needs.DISPLAY, "TimeZone name", () -> TimeZone.getDefault().getDisplayName());
        show(Needs.DISPLAY, "Locale name", () -> Locale.getDefault().getDisplayName());
        show(Needs.DISPLAY, "Locale.US name", () -> Locale.US.getDisplayName());
        show(Needs.DISPLAY, "Currency of locale", () -> Currency.getInstance(Locale.getDefault()));
        // A token that no locale reads as a number needs no data; one that some locale reads
        // as a number does.
        for (String token : new String[] {"5", "-5", "007", "1e5", "NaN", "abc", "12abc", "1..2", "1,,2"}) {
            show(Needs.NONE, "Scanner int " + escaped(token), () -> scanInt(token));
            show(Needs.NONE, "Scanner double " + escaped(token), () -> scanDouble(token));
        }
        for (String token : new String[] {"1.5", "1,5", "1.234", "1,234", "1\u060c234", "\u200e-5", "1\u202f234"}) {
            show(Needs.FORMAT, "Scanner int " + escaped(token), () -> scanInt(token));
            show(Needs.FORMAT, "Scanner double " + escaped(token), () -> scanDouble(token));
        }
        show(Needs.FORMAT, "logging {0}", () -> logged("n={0}", 42));
        show(Needs.NONE, "logging text", () -> logged("n={0}", "x"));
        show(Needs.FORMAT, "SimpleDateFormat given symbols",
                () -> new SimpleDateFormat("yyyy", DateFormatSymbols.getInstance(Locale.US)).format(new Date(0)));
        show(Needs.NONE, "SimpleDateFormat US calendar",
                () -> new SimpleDateFormat("yyyy", Locale.US).getCalendar().getCalendarType());
        show(Needs.NONE, "MessageFormat nested choice US",
                () -> new MessageFormat("{0,choice,0#{1,number}}", Locale.US).format(new Object[] {0, 1234}));
        show(Needs.MISSING, "MessageFormat explicit UK",
                () -> new MessageFormat("{0,number}", Locale.UK).format(new Object[] {1234}));
        show(Needs.MISSING, "offset parse explicit UK",
                () -> ZoneOffset.from(DateTimeFormatter.ofPattern("O").withLocale(Locale.UK).parse("GMT")));
        show(Needs.FORMAT, "offset parse default",
                () -> ZoneOffset.from(DateTimeFormatter.ofPattern("O").parse("GMT")));
        show(Needs.NONE, "toUpperCase", () -> "title".toUpperCase());
        show(Needs.NONE, "toUpperCase i", () -> "i".toUpperCase());
        show(Needs.NONE, "compare", () -> "b".compareTo("a") + " " + "ä".compareToIgnoreCase("Ä"));
    }
}

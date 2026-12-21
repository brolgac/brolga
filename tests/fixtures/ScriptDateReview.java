import java.text.DateFormatSymbols;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.chrono.MinguoChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.time.temporal.ChronoField;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.Supplier;

public class ScriptDateReview {
    private static final Locale US_SCRIPT = Locale.forLanguageTag("en-Dsrt-US");
    private static final Locale GB_SCRIPT = Locale.forLanguageTag("en-Dsrt-GB");
    private static final Locale ROOT_SCRIPT = Locale.forLanguageTag("und-Dsrt");
    private static final LocalDateTime SEPTEMBER = LocalDateTime.of(2024, 9, 11, 15, 0);

    private static void sharedOrRefused(String label, Supplier<String> actual, Supplier<String> shared) {
        try {
            System.out.println(label + ":" + (actual.get().equals(shared.get()) ? "ok" : "bad"));
        } catch (UnsupportedOperationException e) {
            System.out.println(label + ":ok");
        }
    }

    private static void acceptedOrRefused(String label, Runnable parse) {
        try {
            parse.run();
            System.out.println(label + ":ok");
        } catch (UnsupportedOperationException e) {
            System.out.println(label + ":ok");
        } catch (DateTimeParseException e) {
            System.out.println(label + ":bad");
        }
    }

    private static void rejectedOrRefused(String label, Runnable parse) {
        try {
            parse.run();
            System.out.println(label + ":bad");
        } catch (DateTimeParseException | UnsupportedOperationException e) {
            System.out.println(label + ":ok");
        }
    }

    private static void coveredOrRefused(String label, Supplier<String> value) {
        try {
            value.get();
            System.out.println(label + ":ok");
        } catch (UnsupportedOperationException e) {
            System.out.println(label + ":ok");
        }
    }

    private static void printOrException(String label, Supplier<String> value) {
        try {
            System.out.println(label + ":" + value.get());
        } catch (UnsupportedOperationException e) {
            System.out.println(label + ":UOE");
        }
    }

    private static String legacyParse(Locale locale, String pattern, String input) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, locale);
        ParsePosition position = new ParsePosition(0);
        format.parse(input, position);
        return position.getIndex() + ":" + position.getErrorIndex();
    }

    private static String legacyFormat(Locale locale, String pattern) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, locale);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        Date date = Date.from(LocalDate.of(2024, 3, 11).atStartOfDay(ZoneId.of("UTC")).toInstant());
        return format.format(date);
    }

    private static String[] customMonths() {
        return new String[] {"mine", "February", "March", "April", "May", "June", "July", "August",
                "September", "October", "November", "December", ""};
    }

    public static void main(String[] args) {
        DateTimeFormatter shortGb = DateTimeFormatter.ofPattern("MMM", GB_SCRIPT);
        DateTimeFormatter standaloneGb = DateTimeFormatter.ofPattern("LLL", GB_SCRIPT);
        sharedOrRefused("gb-september", () -> shortGb.format(SEPTEMBER),
                () -> DateTimeFormatter.ofPattern("MMM", Locale.US).format(SEPTEMBER));
        sharedOrRefused("gb-september-standalone", () -> standaloneGb.format(SEPTEMBER),
                () -> DateTimeFormatter.ofPattern("LLL", Locale.US).format(SEPTEMBER));
        rejectedOrRefused("gb-reject-sept", () -> shortGb.parse("Sept"));
        acceptedOrRefused("gb-accept-sep", () -> shortGb.parse("Sep"));
        printOrException("gb-march", () -> shortGb.format(LocalDate.of(2024, 3, 11)));

        for (Locale locale : new Locale[] {US_SCRIPT, ROOT_SCRIPT}) {
            String tag = locale.toLanguageTag();
            for (String pattern : new String[] {"z", "zzzz"}) {
                coveredOrRefused(tag + "-" + pattern + "-daylight",
                        () -> legacyParse(locale, pattern, "Pacific Daylight Time"));
                coveredOrRefused(tag + "-" + pattern + "-short",
                        () -> legacyParse(locale, pattern, "PDT"));
                coveredOrRefused(tag + "-" + pattern + "-utc",
                        () -> legacyParse(locale, pattern, "UTC"));
                coveredOrRefused(tag + "-" + pattern + "-offset",
                        () -> legacyParse(locale, pattern, "GMT+01:00"));
            }
        }

        DateFormatSymbols englishMonths = new DateFormatSymbols(Locale.US);
        for (String pattern : new String[] {"MMMM", "LLLL"}) {
            String[] full = englishMonths.getMonths();
            String[] shortNames = englishMonths.getShortMonths();
            for (int month = 0; month < 12; month++) {
                int value = month;
                sharedOrRefused("root-" + pattern + "-full-" + value,
                        () -> legacyParse(ROOT_SCRIPT, pattern, full[value]),
                        () -> legacyParse(Locale.US, pattern, full[value]));
                printOrException("root-" + pattern + "-short-" + value,
                        () -> legacyParse(ROOT_SCRIPT, pattern, shortNames[value]));
            }
            printOrException("english-" + pattern + "-full-prefix",
                    () -> legacyParse(US_SCRIPT, pattern, full[0]));
        }
        sharedOrRefused("root-context-mmmm-alone",
                () -> legacyFormat(ROOT_SCRIPT, "MMMM"), () -> legacyFormat(Locale.US, "MMMM"));
        printOrException("root-context-mmmm-embedded",
                () -> legacyFormat(ROOT_SCRIPT, "y MMMM d"));
        sharedOrRefused("root-context-llll-embedded",
                () -> legacyFormat(ROOT_SCRIPT, "y LLLL d"),
                () -> legacyFormat(Locale.US, "y LLLL d"));
        printOrException("root-context-mmmm-parse-full",
                () -> legacyParse(ROOT_SCRIPT, "y MMMM d", "2024 March 11"));
        printOrException("root-context-mmmm-parse-short",
                () -> legacyParse(ROOT_SCRIPT, "y MMMM d", "2024 Mar 11"));
        sharedOrRefused("root-context-llll-parse-full",
                () -> legacyParse(ROOT_SCRIPT, "y LLLL d", "2024 March 11"),
                () -> legacyParse(Locale.US, "y LLLL d", "2024 March 11"));

        for (Locale locale : new Locale[] {US_SCRIPT, GB_SCRIPT, ROOT_SCRIPT}) {
            String tag = locale.toLanguageTag();
            DateTimeFormatter narrow = new DateTimeFormatterBuilder()
                    .appendText(ChronoField.AMPM_OF_DAY, TextStyle.NARROW).toFormatter(locale);
            Supplier<String> reference = locale.getLanguage().isEmpty()
                    ? () -> new DateTimeFormatterBuilder()
                            .appendText(ChronoField.AMPM_OF_DAY, TextStyle.NARROW)
                            .toFormatter(Locale.US).format(SEPTEMBER)
                    : () -> DateTimeFormatter.ofPattern("a", Locale.US).format(SEPTEMBER);
            sharedOrRefused(tag + "-narrow-pm", () -> narrow.format(SEPTEMBER), reference);
            if (locale.getLanguage().isEmpty()) {
                acceptedOrRefused(tag + "-narrow-parse-p", () -> narrow.parse("p"));
            } else {
                rejectedOrRefused(tag + "-narrow-reject-p", () -> narrow.parse("p"));
            }
        }

        for (Locale locale : new Locale[] {US_SCRIPT, GB_SCRIPT}) {
            DateTimeFormatter minguo = DateTimeFormatter.ofPattern("G", locale)
                    .withChronology(MinguoChronology.INSTANCE);
            DateTimeFormatter rootMinguo = DateTimeFormatter.ofPattern("G", Locale.ROOT)
                    .withChronology(MinguoChronology.INSTANCE);
            sharedOrRefused(locale.toLanguageTag() + "-minguo",
                    () -> minguo.format(SEPTEMBER), () -> rootMinguo.format(SEPTEMBER));
            rejectedOrRefused(locale.toLanguageTag() + "-minguo-reject", () -> minguo.parse("Minguo"));
        }

        for (Locale locale : new Locale[] {US_SCRIPT, ROOT_SCRIPT}) {
            String tag = locale.toLanguageTag();
            DateFormatSymbols symbols = new DateFormatSymbols(locale);
            sharedOrRefused(tag + "-stock-symbols",
                    () -> new SimpleDateFormat("MMMM", symbols).format(new Date(0)),
                    () -> new DateFormatSymbols(Locale.ROOT).getMonths()[0]);
            symbols.setMonths(customMonths());
            printOrException(tag + "-custom-get", () -> symbols.getMonths()[0]);
            printOrException(tag + "-custom-clone", () -> ((DateFormatSymbols) symbols.clone()).getMonths()[0]);
            printOrException(tag + "-custom-format",
                    () -> new SimpleDateFormat("MMMM", symbols).format(new Date(0)));
        }

        DateFormatSymbols rootSymbols = new DateFormatSymbols(ROOT_SCRIPT);
        printOrException("root-stock-era", () -> rootSymbols.getEras()[1]);
        printOrException("root-stock-weekday", () -> rootSymbols.getWeekdays()[5]);
        printOrException("root-legacy-weekday-locale",
                () -> new SimpleDateFormat("EEEE", ROOT_SCRIPT).format(new Date(0)));
        printOrException("root-legacy-weekday-symbols",
                () -> new SimpleDateFormat("EEEE", rootSymbols).format(new Date(0)));
        printOrException("root-legacy-era-symbols",
                () -> new SimpleDateFormat("G", rootSymbols).format(new Date(0)));
        sharedOrRefused("root-legacy-era-locale",
                () -> new SimpleDateFormat("G", ROOT_SCRIPT).format(new Date(0)),
                () -> new SimpleDateFormat("G", Locale.US).format(new Date(0)));
        printOrException("root-legacy-era-parse-ce", () -> legacyParse(ROOT_SCRIPT, "G", "CE"));
        printOrException("root-legacy-era-parse-bce", () -> legacyParse(ROOT_SCRIPT, "G", "BCE"));
        sharedOrRefused("root-legacy-era-parse-ad",
                () -> legacyParse(ROOT_SCRIPT, "G", "AD"),
                () -> legacyParse(Locale.US, "G", "AD"));

        for (Locale locale : new Locale[] {US_SCRIPT, ROOT_SCRIPT}) {
            String tag = locale.toLanguageTag();
            coveredOrRefused(tag + "-utc-zone", () -> DateTimeFormatter.ofPattern("z", locale)
                    .format(SEPTEMBER.atZone(ZoneId.of("UTC"))));
            if (locale.getLanguage().equals("en")) {
                coveredOrRefused(tag + "-utc-legacy",
                        () -> TimeZone.getTimeZone("UTC").getDisplayName(false, TimeZone.SHORT, locale));
            }
            printOrException(tag + "-full-may", () -> DateTimeFormatter.ofPattern("MMMM", locale)
                    .format(LocalDate.of(2024, 5, 11)));
            SimpleDateFormat may = new SimpleDateFormat("MMMM", locale);
            may.setTimeZone(TimeZone.getTimeZone("UTC"));
            printOrException(tag + "-legacy-may", () -> may.format(Date.from(
                    LocalDate.of(2024, 5, 11).atStartOfDay(ZoneId.of("UTC")).toInstant())));
            if (locale.getLanguage().equals("en")) {
                Calendar calendar = Calendar.getInstance(locale);
                calendar.set(2024, Calendar.MAY, 11);
                printOrException(tag + "-calendar-may",
                        () -> calendar.getDisplayName(Calendar.MONTH, Calendar.LONG, locale));
            }
        }
    }
}

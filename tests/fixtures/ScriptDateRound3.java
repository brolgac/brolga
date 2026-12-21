import java.text.DateFormatSymbols;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.chrono.Chronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.Supplier;

public class ScriptDateRound3 {
    private static void line(String label, Supplier<String> value) {
        try {
            System.out.println(label + "=" + value.get());
        } catch (UnsupportedOperationException e) {
            System.out.println(label + "=refused");
        }
    }

    private static void reject(String label, Runnable operation) {
        try {
            operation.run();
            System.out.println(label + "=accepted");
        } catch (DateTimeParseException | UnsupportedOperationException e) {
            System.out.println(label + "=rejected");
        }
    }

    private static void month(String label, String pattern, Locale locale, String input) {
        try {
            SimpleDateFormat format = new SimpleDateFormat(pattern, locale);
            ParsePosition position = new ParsePosition(0);
            format.parse(input, position);
            System.out.println(label + "=" + (position.getIndex() == input.length() ? "covered" : "partial"));
        } catch (UnsupportedOperationException e) {
            System.out.println(label + "=covered");
        }
    }

    private static void coveredOrRefused(String label, Supplier<String> value) {
        try {
            System.out.println(label + "=" + (value.get().equals("wrong") ? "wrong" : "covered"));
        } catch (UnsupportedOperationException e) {
            System.out.println(label + "=covered");
        }
    }

    private static void rejectedOrRefused(String label, Supplier<Integer> consumed) {
        try {
            System.out.println(label + "=" + (consumed.get() == 0 ? "covered" : "wrong"));
        } catch (UnsupportedOperationException e) {
            System.out.println(label + "=covered");
        }
    }

    private static void matchesOrRefused(String label, Supplier<String> actual, Supplier<String> reference) {
        String value;
        try {
            value = actual.get();
        } catch (UnsupportedOperationException e) {
            System.out.println(label + "=covered");
            return;
        }
        try {
            System.out.println(label + "=" + (value.equals(reference.get()) ? "covered" : "wrong"));
        } catch (UnsupportedOperationException e) {
            System.out.println(label + "=wrong");
        }
    }

    public static void main(String[] args) {
        Locale us = Locale.forLanguageTag("en-Dsrt-US");
        Locale gb = Locale.forLanguageTag("en-Dsrt-GB");
        Locale root = Locale.forLanguageTag("und-Dsrt");
        LocalDateTime winter = LocalDateTime.of(2024, 1, 1, 12, 0);
        LocalDateTime summer = LocalDateTime.of(2024, 7, 1, 12, 0);

        for (Locale locale : new Locale[] {us, gb}) {
            String tag = locale.toLanguageTag();
            for (int quarter = 1; quarter <= 4; quarter++) {
                int value = quarter;
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("qqq", locale);
                line(tag + "/quarter/" + value,
                        () -> formatter.format(LocalDate.of(2024, value * 3, 1)));
                reject(tag + "/quarter/reject/" + value, () -> formatter.parse("Q" + value));
            }
            for (String id : new String[] {"ISO", "Japanese", "Minguo", "ThaiBuddhist"}) {
                Chronology chronology = Chronology.of(id);
                line(tag + "/chronology/" + id,
                        () -> chronology.getDisplayName(TextStyle.FULL, locale));
                line(tag + "/chronology-pattern/" + id,
                        () -> new DateTimeFormatterBuilder().appendChronologyText(TextStyle.SHORT)
                                .toFormatter(locale).withChronology(chronology).format(LocalDate.of(2024, 1, 1)));
            }
            coveredOrRefused(tag + "/zone/short", () -> DateTimeFormatter.ofPattern("z", locale)
                    .format(winter.atZone(ZoneId.of("Africa/Addis_Ababa"))));
            coveredOrRefused(tag + "/zone/fixed-long", () -> DateTimeFormatter.ofPattern("zzzz", locale)
                    .format(winter.atZone(ZoneId.of("Etc/GMT+1"))));
            coveredOrRefused(tag + "/zone/troll", () -> DateTimeFormatter.ofPattern("z", locale)
                    .format(summer.atZone(ZoneId.of("Antarctica/Troll"))));
            coveredOrRefused(tag + "/zone/shared", () -> DateTimeFormatter.ofPattern("z", locale)
                    .format(winter.atZone(ZoneId.of("Asia/Famagusta"))));
            coveredOrRefused(tag + "/zone/offset", () -> DateTimeFormatter.ofPattern("OOOO", locale)
                    .format(winter.atZone(ZoneId.of("Etc/GMT+1"))));
            line(tag + "/zone/id", () -> DateTimeFormatter.ofPattern("VV", locale)
                    .format(winter.atZone(ZoneId.of("Etc/GMT+1"))));
            coveredOrRefused(tag + "/zone/display", () -> TimeZone.getTimeZone("CET")
                    .getDisplayName(false, TimeZone.SHORT, locale));
            coveredOrRefused(tag + "/zone/display-daylight", () -> TimeZone.getTimeZone("Africa/Johannesburg")
                    .getDisplayName(true, TimeZone.SHORT, locale));
            coveredOrRefused(tag + "/zone/display-fixed-daylight", () -> TimeZone.getTimeZone("SystemV/AST4")
                    .getDisplayName(true, TimeZone.SHORT, locale));
            coveredOrRefused(tag + "/zone/strings", () -> {
                String shortName = TimeZone.getTimeZone("CET").getDisplayName(false, TimeZone.SHORT, locale);
                for (String[] row : new DateFormatSymbols(locale).getZoneStrings()) {
                    if (row[0].equals("CET")) {
                        return row[2].equals(shortName) ? "covered" : "wrong";
                    }
                }
                return "wrong";
            });
            if (locale.equals(us)) {
                coveredOrRefused(tag + "/legacy-zone", () -> {
                SimpleDateFormat format = new SimpleDateFormat("z", locale);
                format.setTimeZone(TimeZone.getTimeZone("CET"));
                return format.format(new Date(0));
                });
            }
        }

        String[] fullMonths = new DateFormatSymbols(Locale.US).getMonths();
        for (String pattern : new String[] {"MMM", "LLL"}) {
            for (int i = 0; i < 12; i++) {
                int value = i;
                month("root/short-month/" + pattern + "/" + value, pattern, root, fullMonths[value]);
            }
        }
        for (Locale locale : new Locale[] {us, gb, root}) {
            line(locale.toLanguageTag() + "/calendar-all", () -> Calendar.getInstance(locale)
                    .getDisplayNames(Calendar.AM_PM, Calendar.ALL_STYLES, locale).toString());
            for (String pattern : new String[] {"z", "v"}) {
                for (String name : new String[] {"EDT", "EEST", "EST", "ET", "MSK"}) {
                    coveredOrRefused(locale.toLanguageTag() + "/zone/parse/" + pattern + "/" + name,
                            () -> DateTimeFormatter.ofPattern(pattern, locale).parse(name).toString());
                }
            }
        }
        coveredOrRefused("root/zone/display-daylight", () -> TimeZone.getTimeZone("Africa/Johannesburg")
                .getDisplayName(true, TimeZone.SHORT, root));
        Locale serbian = Locale.forLanguageTag("sr-Cyrl");
        coveredOrRefused("serbian/zone/parse", () -> DateTimeFormatter.ofPattern("v", serbian)
                .parse("CET").toString());
        for (String tag : new String[] {"en-Dsrt-US", "und-Dsrt", "en-Shaw",
                "en-Cyrl-US-u-nu-latn"}) {
            Locale locale = Locale.forLanguageTag(tag);
            for (String pattern : new String[] {"Z", "ZZZZ"}) {
                rejectedOrRefused(tag + "/legacy/" + pattern + "/PDT", () -> {
                    ParsePosition position = new ParsePosition(0);
                    new SimpleDateFormat(pattern, locale).parse("PDT", position);
                    return position.getIndex();
                });
            }
        }
        line("script/legacy/Z/numeric", () -> {
            ParsePosition position = new ParsePosition(0);
            new SimpleDateFormat("Z", us).parse("+0100", position);
            return position.getIndex() + ":" + position.getErrorIndex();
        });
        Locale.setDefault(Locale.US);
        matchesOrRefused("script/stock-zone/format", () -> {
            SimpleDateFormat format = new SimpleDateFormat("z", new DateFormatSymbols(us));
            format.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
            return format.format(new Date(0));
        }, () -> TimeZone.getTimeZone("America/Los_Angeles").getDisplayName(false, TimeZone.SHORT, us));
        rejectedOrRefused("script/stock-zone/parse", () -> {
            ParsePosition position = new ParsePosition(0);
            new SimpleDateFormat("z", new DateFormatSymbols(us)).parse("PDT", position);
            return position.getIndex();
        });
        DateFormatSymbols custom = new DateFormatSymbols(us);
        custom.setZoneStrings(new String[][] {{"UTC", "custom", "custom", "custom", "custom"}});
        line("script/custom-zone-strings", () -> custom.getZoneStrings()[0][1]);
        Locale latinBritish = Locale.forLanguageTag("en-Latn-GB");
        matchesOrRefused("latin-british/calendar-all", () -> Calendar.getInstance(Locale.US)
                        .getDisplayNames(Calendar.AM_PM, Calendar.ALL_STYLES, latinBritish).toString(),
                () -> Calendar.getInstance(Locale.US)
                        .getDisplayNames(Calendar.AM_PM, Calendar.ALL_STYLES, Locale.UK).toString());
    }
}

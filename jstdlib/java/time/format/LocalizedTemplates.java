package java.time.format;

import java.time.DateTimeException;
import java.util.Locale;

/**
 * Resolves the requested templates of {@link DateTimeFormatter#ofLocalizedPattern}, such as
 * {@code yMMMd}, to a pattern for a locale.
 *
 * A template is a series of pattern letters from the largest unit to the smallest, and the pattern
 * is the one the locale's available formats give for the closest skeleton. The formats exist for
 * the locales that have date-time text: the root locale, English, US English and British English.
 * The pattern does not depend on the chronology.
 */
final class LocalizedTemplates {
    // BEGIN generated: localized-templates
    // Written by scripts/text_tables.py; do not edit.
    // CLDR 47 (Unicode License v3): main/root.xml, main/en.xml, main/en_001.xml, main/en_GB.xml,
    // supplemental/supplementalData.xml, supplemental/dayPeriods.xml
    // cldr-common-47.zip sha256 d5ee2abac64158c04884a722f8ef4830ea22b6c74aac20185be2838db8eda788
    // Each row is skeleton, pattern pairs for the root locale, English and British English, and
    // then the English the British locale reads when a template pairs a day period with `j` or `C`.
    // A calendar's formats lie over the generic calendar's, and a locale's over its parent's. The
    // hour letters are the ones `j` and `C` stand for, alone and beside a day period.
    private static final String[][] FORMATS = {
        {"Bh", "h B", "Bhm", "h:mm B", "Bhms", "h:mm:ss B", "d", "d", "E", "ccc", "EBhm", "E h:mm B", "EBhms",
            "E h:mm:ss B", "Ed", "d, E", "Ehm", "E h:mm a", "EHm", "E HH:mm", "Ehms", "E h:mm:ss a", "EHms",
            "E HH:mm:ss", "Gy", "G y", "GyMd", "GGGGG y-MM-dd", "GyMMM", "G y MMM", "GyMMMd", "G y MMM d",
            "GyMMMEd", "G y MMM d, E", "h", "h\u202fa", "H", "HH", "hm", "h:mm a", "Hm", "HH:mm", "hms",
            "h:mm:ss a", "Hms", "HH:mm:ss", "M", "L", "Md", "MM-dd", "MEd", "MM-dd, E", "MMM", "LLL", "MMMd",
            "MMM d", "MMMEd", "MMM d, E", "MMMMd", "MMMM d", "ms", "mm:ss", "y", "y", "yyyy", "G y", "yyyyM",
            "GGGGG y-MM", "yyyyMd", "GGGGG y-MM-dd", "yyyyMEd", "GGGGG y-MM-dd, E", "yyyyMMM", "G y MMM",
            "yyyyMMMd", "G y MMM d", "yyyyMMMEd", "G y MMM d, E", "yyyyMMMM", "G y MMMM", "yyyyQQQ",
            "G y QQQ", "yyyyQQQQ", "G y QQQQ", "hmsv", "h:mm:ss a v", "Hmsv", "HH:mm:ss v", "hmv", "h:mm a v",
            "Hmv", "HH:mm v", "MMMMW", "'week' W 'of' MMMM", "yM", "y-MM", "yMd", "y-MM-dd", "yMEd",
            "y-MM-dd, E", "yMMM", "y MMM", "yMMMd", "y MMM d", "yMMMEd", "y MMM d, E", "yMMMM", "y MMMM",
            "yQQQ", "y QQQ", "yQQQQ", "y QQQQ", "yw", "'week' w 'of' Y"},
        {"Bh", "h B", "Bhm", "h:mm B", "Bhms", "h:mm:ss B", "d", "d", "E", "ccc", "EBhm", "E h:mm B", "EBhms",
            "E h:mm:ss B", "Ed", "d E", "Ehm", "E h:mm\u202fa", "EHm", "E HH:mm", "Ehms", "E h:mm:ss\u202fa",
            "EHms", "E HH:mm:ss", "Gy", "y G", "GyMd", "M/d/y G", "GyMMM", "MMM y G", "GyMMMd", "MMM d, y G",
            "GyMMMEd", "E, MMM d, y G", "h", "h\u202fa", "H", "HH", "hm", "h:mm\u202fa", "Hm", "HH:mm", "hms",
            "h:mm:ss\u202fa", "Hms", "HH:mm:ss", "M", "L", "Md", "M/d", "MEd", "E, M/d", "MMM", "LLL", "MMMd",
            "MMM d", "MMMEd", "E, MMM d", "MMMMd", "MMMM d", "ms", "mm:ss", "y", "y", "yyyy", "y G", "yyyyM",
            "M/y GGGGG", "yyyyMd", "M/d/y GGGGG", "yyyyMEd", "E, M/d/y GGGGG", "yyyyMMM", "MMM y G",
            "yyyyMMMd", "MMM d, y G", "yyyyMMMEd", "E, MMM d, y G", "yyyyMMMM", "MMMM y G", "yyyyQQQ",
            "QQQ y G", "yyyyQQQQ", "QQQQ y G", "hmsv", "h:mm:ss\u202fa v", "Hmsv", "HH:mm:ss v", "hmv",
            "h:mm\u202fa v", "Hmv", "HH:mm v", "MMMMW", "'week' W 'of' MMMM", "yM", "M/y", "yMd", "M/d/y",
            "yMEd", "E, M/d/y", "yMMM", "MMM y", "yMMMd", "MMM d, y", "yMMMEd", "E, MMM d, y", "yMMMM",
            "MMMM y", "yQQQ", "QQQ y", "yQQQQ", "QQQQ y", "yw", "'week' w 'of' Y"},
        {"Bh", "h B", "Bhm", "h:mm B", "Bhms", "h:mm:ss B", "d", "d", "E", "ccc", "EBhm", "E h:mm B", "EBhms",
            "E h:mm:ss B", "Ed", "E d", "Ehm", "E h:mm\u202fa", "EHm", "E HH:mm", "Ehms", "E h:mm:ss\u202fa",
            "EHms", "E HH:mm:ss", "Gy", "y G", "GyMd", "dd/MM/y G", "GyMMM", "MMM y G", "GyMMMd", "d MMM y G",
            "GyMMMEd", "E, d MMM y G", "h", "h\u202fa", "H", "HH", "hm", "h:mm\u202fa", "Hm", "HH:mm", "hms",
            "h:mm:ss\u202fa", "Hms", "HH:mm:ss", "M", "LL", "Md", "dd/MM", "MEd", "E dd/MM", "MMM", "LLL",
            "MMMd", "d MMM", "MMMEd", "E d MMM", "MMMMd", "d MMMM", "ms", "mm:ss", "y", "y", "yyyy", "y G",
            "yyyyM", "MM/y GGGGG", "yyyyMd", "dd/MM/y GGGGG", "yyyyMEd", "E, dd/MM/y GGGGG", "yyyyMMM",
            "MMM y G", "yyyyMMMd", "d MMM y G", "yyyyMMMEd", "E, d MMM y G", "yyyyMMMM", "MMMM y G",
            "yyyyQQQ", "QQQ y G", "yyyyQQQQ", "QQQQ y G", "hmsv", "h:mm:ss\u202fa v", "Hmsv", "HH:mm:ss v",
            "hmv", "h:mm\u202fa v", "Hmv", "HH:mm v", "MMMMW", "'week' W 'of' MMMM", "yM", "MM/y", "yMd",
            "dd/MM/y", "yMEd", "E, dd/MM/y", "yMMM", "MMM y", "yMMMd", "d MMM y", "yMMMEd", "E, d MMM y",
            "yMMMM", "MMMM y", "yQQQ", "QQQ y", "yQQQQ", "QQQQ y", "yw", "'week' w 'of' Y", "MMdd", "dd/MM",
            "GyMMMEEEEd", "EEEE, d MMM y G", "MMMEEEEd", "EEEE d MMM", "MMMMEEEEd", "EEEE d MMMM",
            "yyyyMMMEEEEd", "EEEE, d MMM y G", "yyyyMMMMEEEEd", "EEEE, d MMMM y G", "yMMMEEEEd",
            "EEEE, d MMM y", "yMMMMEEEEd", "EEEE, d MMMM y"},
        {"Bh", "h B", "Bhm", "h:mm B", "Bhms", "h:mm:ss B", "d", "d", "E", "ccc", "EBhm", "E h:mm B", "EBhms",
            "E h:mm:ss B", "Ed", "E d", "Ehm", "E h:mm\u202fa", "EHm", "E HH:mm", "Ehms", "E h:mm:ss\u202fa",
            "EHms", "E HH:mm:ss", "Gy", "y G", "GyMd", "d/M/y G", "GyMMM", "MMM y G", "GyMMMd", "d MMM y G",
            "GyMMMEd", "E, d MMM y G", "h", "h\u202fa", "H", "HH", "hm", "h:mm\u202fa", "Hm", "HH:mm", "hms",
            "h:mm:ss\u202fa", "Hms", "HH:mm:ss", "M", "LL", "Md", "dd/MM", "MEd", "E, dd/MM", "MMM", "LLL",
            "MMMd", "d MMM", "MMMEd", "E, d MMM", "MMMMd", "d MMMM", "ms", "mm:ss", "y", "y", "yyyy", "y G",
            "yyyyM", "MM/y GGGGG", "yyyyMd", "dd/MM/y GGGGG", "yyyyMEd", "E, dd/MM/y GGGGG", "yyyyMMM",
            "MMM y G", "yyyyMMMd", "d MMM y G", "yyyyMMMEd", "E, d MMM y G", "yyyyMMMM", "MMMM y G",
            "yyyyQQQ", "QQQ y G", "yyyyQQQQ", "QQQQ y G", "hmsv", "h:mm:ss\u202fa v", "Hmsv", "HH:mm:ss v",
            "hmv", "h:mm\u202fa v", "Hmv", "HH:mm v", "MMMMW", "'week' W 'of' MMMM", "yM", "MM/y", "yMd",
            "dd/MM/y", "yMEd", "E, dd/MM/y", "yMMM", "MMM y", "yMMMd", "d MMM y", "yMMMEd", "E, d MMM y",
            "yMMMM", "MMMM y", "yQQQ", "QQQ y", "yQQQQ", "QQQQ y", "yw", "'week' w 'of' Y", "MMdd", "dd/MM"},
    };
    // The patterns that differ for the JDK's own calendars (Gregorian, Japanese, Buddhist, Minguo,
    // and the Hijrah calendars Umm al-Qura and civil), by row.
    private static final String[][] OWN_CALENDAR_FORMATS = {
        {},
        {},
        {"M", "L"},
        {"M", "L"},
    };
    private static final String HOUR = "HhHH";
    private static final String HOUR_WITH_DAY_PERIOD = "Hhhh";
    // END generated: localized-templates

    /** The letter groups of a template in order, and how many letters of each it takes. */
    private static final String[] GROUPS = {"G", "y", "Q", "M", "w", "E", "d", "B", "hHjC", "m", "s", "vz"};
    private static final int[] LIMITS = {5, Integer.MAX_VALUE, 5, 5, Integer.MAX_VALUE, 5, 2, 5, 2, 2, 2, 4};

    /** The letters of the date part of a template that no format covers whole. */
    private static final String DATE_LETTERS = "GyQMwEd";

    private static final String[] NONE = {};

    /** What a locale puts between a date and a time, by row. */
    private static final String[] SEPARATORS = {" ", ", ", ", ", ", "};

    private LocalizedTemplates() {
    }

    /** Whether the text is a series of pattern letters in the order a template takes them. */
    static boolean isValid(String template) {
        int at = 0;
        for (int group = 0; group < GROUPS.length; group++) {
            int taken = 0;
            while (at < template.length() && taken < LIMITS[group]
                    && GROUPS[group].indexOf(template.charAt(at)) >= 0) {
                at++;
                taken++;
            }
        }
        return at == template.length();
    }

    /** Whether the JDK has formats of its own for a calendar type, which lay over the generic ones. */
    private static boolean hasOwnFormats(String calendarType) {
        return switch (calendarType) {
            case "gregory", "japanese", "buddhist", "roc", "islamic-umalqura", "islamic-civil" -> true;
            default -> false;
        };
    }

    /**
     * The pattern of a valid template in a locale, for a calendar type.
     *
     * @throws DateTimeException if no available format covers the template
     */
    static String resolve(String template, Locale locale, String calendarType) {
        int row = locale.getLanguage().isEmpty() ? 0 : locale.getCountry().equals("GB") ? 2 : 1;
        boolean dayPeriod = template.indexOf('B') >= 0;
        if (row == 2 && dayPeriod && (template.indexOf('j') >= 0 || template.indexOf('C') >= 0)) {
            row = 3;
        }
        char hour = (dayPeriod ? HOUR_WITH_DAY_PERIOD : HOUR).charAt(row);
        int count = 0;
        char[] letters = new char[template.length()];
        int[] widths = new int[template.length()];
        for (int at = 0; at < template.length(); count++) {
            char letter = template.charAt(at);
            int end = at;
            while (end < template.length() && template.charAt(end) == letter) {
                end++;
            }
            letters[count] = letter == 'j' || letter == 'C' ? hour : letter;
            widths[count] = end - at;
            at = end;
        }
        String[] formats = FORMATS[row];
        String[] overrides = hasOwnFormats(calendarType) ? OWN_CALENDAR_FORMATS[row] : NONE;
        String whole = best(formats, overrides, letters, widths, 0, count);
        if (whole == null) {
            int split = 0;
            while (split < count && DATE_LETTERS.indexOf(letters[split]) >= 0) {
                split++;
            }
            if (split > 0 && split < count) {
                String date = best(formats, overrides, letters, widths, 0, split);
                String time = best(formats, overrides, letters, widths, split, count);
                if (date != null && time != null) {
                    whole = date + SEPARATORS[row] + time;
                }
            }
        }
        if (whole == null) {
            throw new DateTimeException("Requested template \"" + template
                    + "\" cannot be resolved in the locale \"" + locale + "\"");
        }
        return whole;
    }

    /**
     * The pattern of the format closest to the letters from {@code from} to {@code to}, or null.
     * A format covers them when it has the same letters in the same order. Months and weekdays may
     * differ in width, a month more heavily than a weekday, and every other letter must match
     * exactly.
     */
    private static String best(String[] formats, String[] overrides, char[] letters, int[] widths,
            int from, int to) {
        String found = null;
        int foundDistance = 0;
        for (int at = 0; at < formats.length; at += 2) {
            String skeleton = formats[at];
            int distance = distance(skeleton, letters, widths, from, to);
            if (distance >= 0 && (found == null || distance < foundDistance)) {
                found = formats[at + 1];
                for (int over = 0; over < overrides.length; over += 2) {
                    if (overrides[over].equals(skeleton)) {
                        found = overrides[over + 1];
                    }
                }
                foundDistance = distance;
            }
        }
        return found;
    }

    /** How far a skeleton is from the letters, or -1 if it does not cover them. */
    private static int distance(String skeleton, char[] letters, int[] widths, int from, int to) {
        int distance = 0;
        int at = 0;
        for (int i = from; i < to; i++) {
            if (at >= skeleton.length() || skeleton.charAt(at) != letters[i]) {
                return -1;
            }
            char letter = letters[i];
            int end = at;
            while (end < skeleton.length() && skeleton.charAt(end) == letter) {
                end++;
            }
            int width = end - at;
            if (width != widths[i]) {
                if (letter == 'M') {
                    distance += 100 * Math.abs(monthClass(widths[i]) - monthClass(width));
                } else if (letter == 'E') {
                    distance += Math.abs(weekdayClass(widths[i]) - weekdayClass(width));
                } else {
                    return -1;
                }
            }
            at = end;
        }
        return at == skeleton.length() ? distance : -1;
    }

    /** The numeric forms are one class, then abbreviated, wide and narrow. */
    private static int monthClass(int width) {
        return width <= 2 ? 1 : width - 1;
    }

    /** The three shortest forms are one class, then wide and narrow. */
    private static int weekdayClass(int width) {
        return width <= 3 ? 1 : width - 2;
    }
}

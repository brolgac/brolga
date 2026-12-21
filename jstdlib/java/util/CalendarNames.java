package java.util;

import brolga.internal.LocaleSupport;

/**
 * Calendar's English display names for {@code en} and {@code en_US}, which
 * tests/fixtures/UtilCalendars.java compares with the JDK. Standalone styles give the same names as
 * format styles, but for the long era names, which in format style are the short ones. The maps are
 * ordered as on the JDK: a HashMap for the format long style and the format short style outside the
 * era, and otherwise longest name first, then alphabetically.
 */
final class CalendarNames {
    static final int STANDALONE = 0x8000;

    // BEGIN generated: calendar-names
    // Written by scripts/text_tables.py; do not edit.
    // CLDR 47 (Unicode License v3): main/root.xml, main/en.xml, main/en_001.xml, main/en_GB.xml,
    // supplemental/supplementalData.xml, supplemental/dayPeriods.xml
    // cldr-common-47.zip sha256 d5ee2abac64158c04884a722f8ef4830ea22b6c74aac20185be2838db8eda788
    private static final String[][] ERA = {
        {"BC", "AD"},
        {"Before Christ", "Anno Domini"},
        {"B", "A"},
    };
    private static final String[][] MONTH = {
        {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"},
        {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
            "November", "December"},
        {"J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D"},
    };
    private static final String[][] DAY_OF_WEEK = {
        {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"},
        {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"},
        {"S", "M", "T", "W", "T", "F", "S"},
    };
    private static final String[][] AM_PM = {
        {"AM", "PM"},
        {"AM", "PM"},
        {"a", "p"},
    };
    // END generated: calendar-names

    private static final Comparator<String> LONGEST_FIRST =
            Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder());

    private CalendarNames() {
    }

    /** Only ordinary English names and the measured shared scripted AM/PM map are available. */
    static void checkLocale(Locale locale, int field, int style) {
        if (field == Calendar.AM_PM && style == Calendar.ALL_STYLES
                && LocaleSupport.hasUnmatchedDateScript(locale)) {
            return;
        }
        if (!locale.getLanguage().equals("en") || !locale.getCountry().isEmpty() && !locale.getCountry().equals("US")
                || !locale.getVariant().isEmpty()) {
            throw LocaleSupport.missing("Calendar names for locale " + locale
                    + " need locale data, which is not in this build yet", locale);
        }
    }

    static void requireData(Locale locale, int field, int style) {
        if (field == Calendar.AM_PM && style == Calendar.ALL_STYLES
                && LocaleSupport.hasUnmatchedDateScript(locale)) {
            return;
        }
        LocaleSupport.DateTimeItem item = item(field, style);
        if (item != null) {
            LocaleSupport.requireDateTimeItem(locale, item);
        }
    }

    static void requireData(Locale locale, int field, int style, int value) {
        LocaleSupport.DateTimeItem item = item(field, style);
        if (item != null) {
            LocaleSupport.requireDateTimeValue(locale, item, field == Calendar.MONTH ? value + 1 : value);
        }
    }

    private static LocaleSupport.DateTimeItem item(int field, int style) {
        int width = style & ~STANDALONE;
        return switch (field) {
            case Calendar.MONTH -> width == Calendar.SHORT ? LocaleSupport.DateTimeItem.MONTH_SHORT
                    : width == Calendar.NARROW_FORMAT ? LocaleSupport.DateTimeItem.MONTH_NARROW
                    : LocaleSupport.DateTimeItem.MONTH_FULL;
            case Calendar.DAY_OF_WEEK -> width == Calendar.SHORT ? LocaleSupport.DateTimeItem.DAY_SHORT
                    : width == Calendar.NARROW_FORMAT ? LocaleSupport.DateTimeItem.DAY_NARROW
                    : LocaleSupport.DateTimeItem.DAY_FULL;
            case Calendar.ERA -> LocaleSupport.DateTimeItem.ERA_SHORT;
            case Calendar.AM_PM -> width == Calendar.NARROW_FORMAT
                    ? LocaleSupport.DateTimeItem.AM_PM_NARROW : LocaleSupport.DateTimeItem.AM_PM;
            default -> null;
        };
    }

    /** The names of a field's values in a style without the standalone bit, or null. */
    static String[] names(int field, int style, boolean standalone) {
        if (field == Calendar.ERA && style == Calendar.LONG && !standalone) {
            style = Calendar.SHORT;
        }
        String[][] table = switch (field) {
            case Calendar.ERA -> ERA;
            case Calendar.MONTH -> MONTH;
            case Calendar.DAY_OF_WEEK -> DAY_OF_WEEK;
            case Calendar.AM_PM -> AM_PM;
            default -> null;
        };
        if (table == null) {
            return null;
        }
        return table[style == Calendar.SHORT ? 0 : style == Calendar.LONG ? 1 : 2];
    }

    /**
     * The names of a field's values mapped to the values, or null. Narrow month names map from the
     * month's number, because the letters repeat; narrow day names repeat and give null. All styles
     * join short and long names, and narrow ones where they are unique. The standalone bit alone
     * gives the format long names.
     */
    static Map<String, Integer> map(int field, int style, boolean standalone, Locale locale) {
        if (names(field, Calendar.SHORT, false) == null || style == Calendar.NARROW_FORMAT && field == Calendar.DAY_OF_WEEK) {
            return null;
        }
        boolean hashed = !standalone && (style == Calendar.LONG || style == Calendar.SHORT && field != Calendar.ERA);
        Map<String, Integer> map = hashed ? new HashMap<>() : new TreeMap<>(LONGEST_FIRST);
        if (style == Calendar.ALL_STYLES && standalone) {
            put(map, field, Calendar.LONG, false);
        } else if (style == Calendar.ALL_STYLES) {
            put(map, field, Calendar.SHORT, false);
            put(map, field, Calendar.LONG, true);
            if (field == Calendar.ERA || field == Calendar.AM_PM
                    && (locale.getScript().isEmpty() || locale.getScript().equals("Latn")
                            || locale.getLanguage().isEmpty())) {
                put(map, field, Calendar.NARROW_FORMAT, false);
            }
        } else if (style == Calendar.NARROW_FORMAT && field == Calendar.MONTH) {
            for (int month = 0; month < 12; month++) {
                map.put(Integer.toString(month + 1), month);
            }
        } else {
            put(map, field, style, standalone);
        }
        return map;
    }

    private static void put(Map<String, Integer> map, int field, int style, boolean standalone) {
        String[] names = names(field, style, standalone);
        int first = field == Calendar.DAY_OF_WEEK ? 1 : 0;
        for (int i = 0; i < names.length; i++) {
            map.put(names[i], i + first);
        }
    }
}

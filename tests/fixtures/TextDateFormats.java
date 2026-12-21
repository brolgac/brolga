import java.text.DateFormat;
import java.text.DateFormatSymbols;
import java.text.FieldPosition;
import java.text.ParseException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.Supplier;

// java.text.SimpleDateFormat, DateFormat and DateFormatSymbols in the root locale, English and US
// English: every pattern letter formatted in several zones, pattern errors, the style patterns, a
// grid of patterns by inputs parsed lenient and strict with the parsed time, index and error index,
// two-digit years around the century start, GMT, RFC 822, ISO 8601 and named zones, custom symbols,
// field positions, and the zone names of every row. The zone-name sweep prints a checksum;
// TEXTDATE_VERBOSE=1 prints every line instead, and TEXTDATE_STEP=n thins it.
public class TextDateFormats {
    static final boolean VERBOSE = System.getenv("TEXTDATE_VERBOSE") != null;
    static final int STEP = Integer.parseInt(System.getenv().getOrDefault("TEXTDATE_STEP", "1"));
    static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    static String attempt(Supplier<Object> step) {
        try {
            return String.valueOf(step.get());
        } catch (RuntimeException e) {
            return "threw " + e.getClass().getName() + ": " + e.getMessage();
        }
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c > 0x7e) {
                b.append(String.format("\\u%04x", (int) c));
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    static SimpleDateFormat utc(String pattern, Locale locale) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, locale);
        f.setTimeZone(UTC);
        return f;
    }

    static String parse(SimpleDateFormat f, String text) {
        String zone = f.getTimeZone().getID();
        ParsePosition p = new ParsePosition(0);
        Date d = f.parse(text, p);
        String tz = f.getTimeZone().getID().equals(zone) ? "" : " tz=" + f.getTimeZone().getID();
        return (d == null ? "null" : Long.toString(d.getTime())) + " " + p.getIndex() + "/" + p.getErrorIndex() + tz;
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        System.out.println("default zone " + TimeZone.getDefault().getID());
        patterns();
        formats();
        styles();
        parseGrid();
        twoDigitYears();
        zones();
        symbols();
        api();
        zoneNames();
    }

    static void patterns() {
        String[] patterns = {"b", "yyyy-MM-dd b", "'abc", "XXXX", "XXX", "''", "'", "abc'", "q", "c", "yyyyé",
            "#", "yа", "'o''clock' h", "''''", "'a''", "yyyy'T'HH", "GyYMLwWDdFEuaHkKhmsSzZX"};
        for (String p : patterns) {
            System.out.println("pattern " + esc(p) + ": " + attempt(() -> esc(new SimpleDateFormat(p, Locale.US).toPattern())));
        }
        SimpleDateFormat f = new SimpleDateFormat("yyyy", Locale.US);
        System.out.println("applyPattern b: " + attempt(() -> {
            f.applyPattern("b");
            return "applied";
        }) + ", pattern now " + f.toPattern());
        f.applyPattern("MM/dd");
        System.out.println("applyPattern MM/dd: " + f.toPattern() + " " + f.format(new Date(0)));
        System.out.println("null pattern: " + attempt(() -> new SimpleDateFormat(null, Locale.US) != null));
    }

    static void formats() {
        long[] times = {1704447015123L, 0L, -62198928000000L, -126039628800000L, 1720197000000L, 253402300799999L,
            -61410009600000L, 951782400000L, -12219292800001L, -12219292800000L};
        String[] patterns = {"G GG GGGG GGGGG", "y yy yyy yyyy yyyyy", "Y YY YYYY", "M MM MMM MMMM MMMMM",
            "L LL LLL LLLL", "w ww W WW", "D DD DDD DDDD", "d dd", "F FF", "E EE EEE EEEE EEEEE", "u uu uuu",
            "a aa aaaa", "H HH k kk", "K KK h hh", "m mm s ss", "S SS SSS SSSS", "z zz zzz zzzz zzzzz",
            "Z ZZ ZZZZ", "X XX XXX", "'o''clock' '' 'a''b'"};
        String[] zones = {"UTC", "America/Los_Angeles", "Asia/Kolkata", "GMT+05:30", "America/St_Johns",
            "Pacific/Chatham", "Africa/Monrovia", "Europe/London"};
        for (String zone : zones) {
            for (String p : patterns) {
                SimpleDateFormat f = new SimpleDateFormat(p, Locale.US);
                f.setTimeZone(TimeZone.getTimeZone(zone));
                StringBuilder line = new StringBuilder("format " + zone + " [" + p + "]");
                for (long t : times) {
                    line.append(" | ").append(f.format(new Date(t)));
                }
                System.out.println(line);
            }
        }
        SimpleDateFormat root = utc("G GGGG MMM MMMM EEE EEEE a yy", Locale.ROOT);
        System.out.println("format root " + root.format(new Date(1704447015123L)) + " / " + root.format(new Date(-62198928000000L)));
        SimpleDateFormat english = utc("G GGGG MMMM EEEE", Locale.ENGLISH);
        System.out.println("format en " + english.format(new Date(1704447015123L)));
        SimpleDateFormat d = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss zzzz", Locale.US);
        System.out.println("format default zone " + d.format(new Date(1704447015123L)) + " | " + d.format(new Date(1720197000000L)));
        System.out.println("format(Object) Long: " + attempt(() -> utc("yyyy-MM-dd", Locale.US).format(Long.valueOf(86_400_000L))));
        System.out.println("format(Object) String: " + attempt(() -> utc("yyyy-MM-dd", Locale.US).format("x")));
    }

    static void styles() {
        Date when = new Date(1704447015123L);
        for (Locale locale : new Locale[] {Locale.ROOT, Locale.ENGLISH, Locale.US}) {
            for (int s = DateFormat.FULL; s <= DateFormat.SHORT; s++) {
                SimpleDateFormat date = (SimpleDateFormat) DateFormat.getDateInstance(s, locale);
                SimpleDateFormat time = (SimpleDateFormat) DateFormat.getTimeInstance(s, locale);
                date.setTimeZone(UTC);
                time.setTimeZone(TimeZone.getTimeZone("America/New_York"));
                boolean names = !(locale.equals(Locale.ROOT) && s <= DateFormat.LONG);
                System.out.println("style " + locale.toLanguageTag() + " " + s + " date " + esc(date.toPattern()) + " = "
                        + esc(date.format(when)) + " | time " + esc(time.toPattern()) + " = " + (names ? esc(time.format(when)) : "-"));
                for (int t = DateFormat.FULL; t <= DateFormat.SHORT; t++) {
                    System.out.println("style " + locale.toLanguageTag() + " " + s + t + " "
                            + esc(((SimpleDateFormat) DateFormat.getDateTimeInstance(s, t, locale)).toPattern()));
                }
            }
        }
        System.out.println("style defaults " + esc(((SimpleDateFormat) DateFormat.getInstance()).toPattern()) + " | "
                + esc(((SimpleDateFormat) DateFormat.getDateInstance()).toPattern()) + " | "
                + esc(((SimpleDateFormat) DateFormat.getTimeInstance()).toPattern()) + " | "
                + esc(((SimpleDateFormat) DateFormat.getDateTimeInstance()).toPattern()) + " | "
                + esc(((SimpleDateFormat) DateFormat.getDateInstance(DateFormat.LONG)).toPattern()) + " | "
                + esc(((SimpleDateFormat) DateFormat.getTimeInstance(DateFormat.SHORT)).toPattern()) + " | "
                + esc(((SimpleDateFormat) DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.SHORT)).toPattern()) + " | "
                + esc(new SimpleDateFormat().toPattern()));
        for (int s : new int[] {-1, 4}) {
            System.out.println("style " + s + ": " + attempt(() -> DateFormat.getDateInstance(s, Locale.US)) + " / "
                    + attempt(() -> DateFormat.getTimeInstance(s, Locale.US)) + " / "
                    + attempt(() -> DateFormat.getDateTimeInstance(s, 7, Locale.US)) + " / "
                    + attempt(() -> DateFormat.getDateTimeInstance(2, s, Locale.US)));
        }
    }

    static final String[][] GRID = {
        {"yyyy-MM-dd", "2024-01-05", "2024-1-5", "2024-13-01", "2024-02-30", "2024-01-05xyz", "2024-01", "", "x",
            " 2024-01-05", "2024- 01-05", "+2024-01-05", "-2024-01-05", "2024-01--5", "02024-01-05", "2024-1a-05",
            "2024 -05", "\t2024-01-05", "2024- 05", "2024-+05", "2024-٥-01", "- 2024-01-05", "-x"},
        {"yyyyMMdd", "20240105", "2024015", "202415", "2024010", "240105", "202401051", "2024-01-05", "20241301",
            "2024 0105", "2024a"},
        {"yyMMdd", "240105", "2401051", "24015", "1240105"},
        {"HHmm", "0930", "930", "93", "09300", "2460"},
        {"Hmm", "930", "0930", "93"},
        {"HHmmss", "093015", "93015"},
        {"yy", "24", "4", "124", "-1", "07", "99", "46", "47", "0024", "2024", "٢٤", "-24"},
        {"y", "24", "4", "124", "2024"},
        {"yyy", "24", "124"},
        {"yyyy", "24", "124", "-5", "0"},
        {"MM/dd/yy", "01/05/46", "12/31/46", "01/05/47", "1/5/2024"},
        {"MMM d yyyy", "Jan 5 2024", "jan 5 2024", "JANUARY 5 2024", "January 5 2024", "Janu 5 2024", "Ja 5 2024",
            "May 5 2024", "Sept 5 2024", "Jan5 2024", " Jan 5 2024", "01 5 2024"},
        {"MMMM d yyyy", "Jan 5 2024", "January 5 2024"},
        {"MM yyyy", "Jan 2024", "01 2024"},
        {"EEE, d MMM yyyy", "Fri, 5 Jan 2024", "Mon, 5 Jan 2024", "Friday, 5 Jan 2024", "fri, 5 Jan 2024"},
        {"EEEE yyyy-MM-dd", "Friday 2024-01-05", "Fri 2024-01-05", "Thurs 2024-01-05", "F 2024-01-05"},
        {"h:mm a", "9:30 AM", "9:30 PM", "12:00 AM", "12:00 PM", "9:30 am", "9:30 A", "13:30 PM", "0:30 AM",
            "9:30AM", "9:30 AM", "9:30 AM", "9:30 AM", "9:30 AM", "9:30\tAM", "9:30 p", "9:30  PM"},
        {"h:mm a", "9:30 AM", "9:30 AM", "9:30AM"},
        {"hh:mm a", "09:30 PM"},
        {"K:mm a", "0:30 PM", "12:30 PM", "11:30 PM"},
        {"k:mm", "24:00", "0:00", "1:00", "25:00"},
        {"G yyyy", "AD 2024", "BC 2024", "ad 2024", "Anno Domini 2024", "BCE 2024", "Before Christ 1", "A 2024"},
        {"yyyy G", "0001 BC", "0000 AD"},
        {"yyyy-MM-dd'T'HH:mm:ss.SSS", "2024-01-05T09:30:15.123", "2024-01-05T09:30:15.1", "2024-01-05T09:30:15.12345",
            "2024-01-05T09:30:15", "2024-01-05t09:30:15.123"},
        {"yyyy-MM-dd'T'HH:mm:ssZ", "2024-01-05T09:30:15-0800", "2024-01-05T09:30:15+0530", "2024-01-05T09:30:15-08:00",
            "2024-01-05T09:30:15Z", "2024-01-05T09:30:15PST", "2024-01-05T09:30:15GMT-08:00", "2024-01-05T09:30:15-08",
            "2024-01-05T09:30:15-800", "2024-01-05T09:30:15+2500", "2024-01-05T09:30:15+0160", "2024-01-05T09:30:15 +0100"},
        {"yyyy-MM-dd HH:mm X", "2024-01-05 09:30 -08", "2024-01-05 09:30 Z", "2024-01-05 09:30 -0800",
            "2024-01-05 09:30 -08:00", "2024-01-05 09:30 z", "2024-01-05 09:30 PST", "2024-01-05 09:30 +5",
            "2024-01-05 09:30 ", "2024-01-05 09:30", "2024-01-05 09:30 +25"},
        {"yyyy-MM-dd HH:mm XX", "2024-01-05 09:30 -0800", "2024-01-05 09:30 -08", "2024-01-05 09:30 Z",
            "2024-01-05 09:30 -08:00", "2024-01-05 09:30 +0060"},
        {"yyyy-MM-dd HH:mm XXX", "2024-01-05 09:30 -08:00", "2024-01-05 09:30 -0800", "2024-01-05 09:30 Z",
            "2024-01-05 09:30 -08"},
        {"HH:mmX", "09:30 Z", "09:30 +01", "09:30  -02"},
        {"dd.MM.yyyy", "05.01.2024", "5.1.2024", "05,01,2024", "05.01.2024 ", "05 .01.2024", "05. 01.2024"},
        {"yyyy MM dd", "2024 01 05", "2024  01 05", "2024 01  05", "2024\t01 05", "2024 \t01 05", "2024  01 05",
            "2024 01 05", "2024　01 05"},
        {"HH:mm", "09:30", "25:00", "-1:30", "09: 30", "\n09:30", " 09:30", " 09:30", "０９:30"},
        {"D yyyy", "60 2024", "366 2024", "367 2024", "0 2024"},
        {"yyyy-'W'ww-u", "2024-W01-1", "2024-W53-7", "2024-W01-0"},
        {"YYYY-'W'ww-u", "2024-W01-1", "2025-W01-1", "2020-W53-5"},
        {"YYYY-'W'ww", "2025-W01", "2024-W10"},
        {"YYYY-MM-dd", "2024-12-30", "2025-01-01"},
        {"YYYY", "2024", "25"},
        {"yyyy MMM F EEE", "2024 Jan 2 Fri"},
        {"yyyy-MM W EEE", "2024-01 2 Fri"},
        {"MM-dd", "01-05", "02-29"},
        {"''yyyy''", "'2024'", "2024"},
        {"yyyy 'at' HH", "2024 at 09", "2024 AT 09", "2024 at09"},
        {"MMyyyy", "012024", "12024"},
        {"dMMyyyy", "5012024", "05012024", "15012024"},
        {"yyyyMMddHHmmssSSS", "20240105093015123", "2024010509301512"},
        {"SSS", "5", "005", "12345"},
        {"EEEEMMM", "FridayJan"},
        {"MMMyyyy", "Jan2024"},
        {"u", "-1", "0", "1", "4", "7", "8", "10"},
        {"LLL yyyy", "Jan 2024"},
        {"z", "PST", "XYZ", ""},
    };

    static void parseGrid() {
        Date epoch = new Date(0);
        for (String[] row : GRID) {
            for (int i = 1; i < row.length; i++) {
                StringBuilder line = new StringBuilder("parse " + esc(row[0]) + " | " + esc(row[i]) + " ->");
                for (boolean lenient : new boolean[] {true, false}) {
                    SimpleDateFormat f = utc(row[0], Locale.US);
                    f.set2DigitYearStart(epoch);
                    f.setLenient(lenient);
                    line.append(lenient ? " L " : " S ").append(parse(f, row[i]));
                }
                System.out.println(line);
            }
        }
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        for (String s : new String[] {"2024-01-05", "x", "2024-01", "", "2024-01-05 trailing"}) {
            try {
                System.out.println("parse(String) " + esc(s) + " -> " + f.parse(s).getTime());
            } catch (ParseException e) {
                System.out.println("parse(String) " + esc(s) + " -> " + e.getMessage() + " @" + e.getErrorOffset());
            }
        }
        System.out.println("parse null: " + attempt(() -> f.parse(null, new ParsePosition(0))).replaceAll(":.*", ""));
        ParsePosition p = new ParsePosition(3);
        Date d = f.parse("xx 2024-01-05", p);
        System.out.println("parse from 3: " + d.getTime() + " " + p.getIndex());
        p = new ParsePosition(3);
        System.out.println("parse from 3 bad: " + f.parse("xx 2024-0x", p) + " " + p.getIndex() + "/" + p.getErrorIndex());
        System.out.println("parseObject: " + attempt(() -> ((Date) f.parseObject("2024-01-05", new ParsePosition(0))).getTime()));
        try {
            f.parseObject("x");
        } catch (ParseException e) {
            System.out.println("parseObject x: " + e.getMessage() + " @" + e.getErrorOffset());
        }
    }

    static void twoDigitYears() {
        SimpleDateFormat base = utc("yyyy-MM-dd HH:mm", Locale.US);
        for (String start : new String[] {"1970-06-15 12:00", "1999-12-31 23:59", "2000-01-01 00:00"}) {
            Date st = base.parse(start, new ParsePosition(0));
            for (String in : new String[] {"06/14/70 00:00", "06/15/70 11:59", "06/15/70 12:00", "06/16/70 00:00",
                "12/31/99 23:58", "12/31/99 23:59", "01/01/00 00:00", "12/31/69 00:00", "12/31/00 00:00"}) {
                SimpleDateFormat f = utc("MM/dd/yy HH:mm", Locale.US);
                f.set2DigitYearStart(st);
                System.out.println("window " + start + " " + in + " -> " + parse(f, in) + " start " + f.get2DigitYearStart().getTime());
            }
        }
        SimpleDateFormat w = utc("yy MMM", Locale.US);
        w.set2DigitYearStart(new Date(0));
        System.out.println("window yy MMM " + parse(w, "69 Jan") + " / " + parse(w, "69 Dec") + " / " + parse(w, "70 Jan"));
        SimpleDateFormat wd = utc("yy D", Locale.US);
        wd.set2DigitYearStart(new Date(86_400_000L * 100));
        System.out.println("window yy D " + parse(wd, "70 100") + " / " + parse(wd, "70 101") + " / " + parse(wd, "70 102"));
        SimpleDateFormat strict = utc("yy", Locale.US);
        strict.set2DigitYearStart(new Date(0));
        strict.setLenient(false);
        System.out.println("window strict " + parse(strict, "70") + " / " + parse(strict, "69"));
        SimpleDateFormat now = utc("yy", Locale.US);
        System.out.println("window default " + parse(now, "30").replaceAll("^-?\\d+", "y") + " year "
                + yearOf(now, "30") + " " + yearOf(now, "99") + " " + yearOf(now, "00"));
    }

    static int yearOf(SimpleDateFormat f, String text) {
        Calendar c = new GregorianCalendar(UTC, Locale.US);
        c.setTime(f.parse(text, new ParsePosition(0)));
        return c.get(Calendar.YEAR);
    }

    static void zones() {
        String[] inputs = {"GMT-8:00", "GMT+2:00", "GMT+23:59", "GMT+08:60", "GMT+8:5", "GMT+08:5", "GMT+0", "GMT-",
            "gmt-08:00", "UT", "GMT+08:00:00", "UTC+01:00", "CET", "CEST", "Central European Standard Time", "PST",
            "PDT", "Pacific Standard Time", "EST", "Eastern Standard Time", "IST", "India Standard Time", "BST", "MSK",
            "JST", "Coordinated Universal Time", "Greenwich Mean Time", "HST", "AKST", "Z", "-08:00", "+0100", "-1",
            "+01", "+1:00", "-0800x", "GMT", " GMT", " GMT+01:00", "  PST", " +0100", "GMT+24:00", "Pacific Time", "PT",
            "Istanbul Standard Time", "West Africa Standard Time", "WITA", "pst", "America/New_York", "GMT-8"};
        for (String formatter : new String[] {"UTC", "Europe/Berlin", "America/Los_Angeles", "GMT+05:30"}) {
            for (String in : inputs) {
                SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.US);
                f.setTimeZone(TimeZone.getTimeZone(formatter));
                SimpleDateFormat g = new SimpleDateFormat("yyyy-MM-dd HH:mm Z", Locale.US);
                g.setTimeZone(TimeZone.getTimeZone(formatter));
                System.out.println("zone[" + formatter + "] " + esc(in) + " -> z " + parse(f, "2024-01-05 09:30 " + in)
                        + " | Z " + parse(g, "1970-07-05 09:30 " + in));
            }
        }
        SimpleDateFormat july = utc("yyyy-MM-dd HH:mm z", Locale.US);
        System.out.println("zone PST in July " + parse(july, "2024-07-05 09:30 PST") + " PDT in January "
                + parse(utc("yyyy-MM-dd HH:mm z", Locale.US), "2024-01-05 09:30 PDT"));
        SimpleDateFormat then = utc("HH:mm z", Locale.US);
        System.out.println("zone then format " + parse(then, "09:30 EST") + " " + then.format(new Date(0)));
        SimpleDateFormat failing = utc("HH:mm z yyyy", Locale.US);
        System.out.println("zone kept after failure " + parse(failing, "09:30 CET x"));
    }

    static void symbols() {
        for (Locale locale : new Locale[] {Locale.ROOT, Locale.ENGLISH, Locale.US}) {
            DateFormatSymbols s = DateFormatSymbols.getInstance(locale);
            System.out.println("symbols " + locale.toLanguageTag() + " months " + Arrays.toString(s.getMonths()) + " short "
                    + Arrays.toString(s.getShortMonths()) + " weekdays " + Arrays.toString(s.getWeekdays()) + " short "
                    + Arrays.toString(s.getShortWeekdays()) + " eras " + Arrays.toString(s.getEras()) + " ampm "
                    + Arrays.toString(s.getAmPmStrings()) + " chars " + s.getLocalPatternChars());
        }
        DateFormatSymbols us = DateFormatSymbols.getInstance(Locale.US);
        String[][] zones = us.getZoneStrings();
        System.out.println("symbols zone rows " + zones.length + " first " + Arrays.toString(zones[0]) + " last "
                + Arrays.toString(zones[zones.length - 1]));
        zones[0][1] = "changed";
        System.out.println("symbols zone copy " + us.getZoneStrings()[0][1]);
        System.out.println("symbols equal en en-US " + us.equals(new DateFormatSymbols(Locale.ENGLISH)) + " root "
                + us.equals(new DateFormatSymbols(Locale.ROOT)) + " clone " + us.equals(us.clone()) + " hash "
                + (us.hashCode() == new DateFormatSymbols(Locale.ENGLISH).hashCode()) + " default " + us.equals(new DateFormatSymbols()));
        DateFormatSymbols custom = DateFormatSymbols.getInstance(Locale.US);
        custom.setMonths(new String[] {"Foo", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec", ""});
        custom.setShortMonths(new String[] {"Fo", "Fe", "Ma", "Ap", "My", "Jn", "Jl", "Au", "Se", "Oc", "No", "De", ""});
        custom.setEras(new String[] {"before", "after"});
        custom.setAmPmStrings(new String[] {"morning", "evening"});
        custom.setWeekdays(new String[] {"", "Sol", "Lun", "Mar", "Mer", "Jeu", "Ven", "Sam"});
        custom.setLocalPatternChars("abc");
        System.out.println("symbols custom chars " + custom.getLocalPatternChars() + " clone chars "
                + ((DateFormatSymbols) custom.clone()).getLocalPatternChars() + " setMonths(null): "
                + attempt(() -> {
                    ((DateFormatSymbols) custom.clone()).setMonths(null);
                    return "set";
                }).replaceAll(":.*", ""));
        String[][] own = {{"My/Zone", "My Standard Time", "MST", "My Daylight Time", "MDT"}};
        DateFormatSymbols zoned = DateFormatSymbols.getInstance(Locale.US);
        zoned.setZoneStrings(own);
        own[0][1] = "edited after set";
        zoned.getZoneStrings()[0][2] = "edited after get";
        System.out.println("symbols set zone strings " + Arrays.deepToString(zoned.getZoneStrings()) + " clone "
                + Arrays.deepToString(((DateFormatSymbols) zoned.clone()).getZoneStrings()));
        SimpleDateFormat c = new SimpleDateFormat("G MMM MMMM EEEE a", custom);
        c.setTimeZone(UTC);
        System.out.println("symbols custom format " + c.format(new Date(1704447015123L)));
        SimpleDateFormat cm = utc("MMM yyyy", Locale.US);
        cm.setDateFormatSymbols(custom);
        for (String in : new String[] {"Foo 2024", "Fo 2024", "Jan 2024", "January 2024"}) {
            System.out.println("symbols custom parse " + in + " -> " + parse(cm, in));
        }
        SimpleDateFormat cg = new SimpleDateFormat("G yyyy", custom);
        cg.setTimeZone(UTC);
        for (String in : new String[] {"after 2024", "AD 2024", "Anno Domini 2024"}) {
            System.out.println("symbols custom era " + in + " -> " + parse(cg, in));
        }
        SimpleDateFormat root = utc("MMMM yyyy G", Locale.ROOT);
        for (String in : new String[] {"Jan 2024 CE", "January 2024 AD", "Jan 2024 BCE", "Jan 2024 Common Era"}) {
            System.out.println("symbols root parse " + in + " -> " + parse(root, in));
        }
    }

    static void api() {
        String letters = "GyYMLwWDdFEuaHkKhmsSzZX";
        DateFormat.Field[] fields = {DateFormat.Field.ERA, DateFormat.Field.YEAR, DateFormat.Field.MONTH,
            DateFormat.Field.DAY_OF_WEEK, DateFormat.Field.TIME_ZONE, DateFormat.Field.HOUR0, DateFormat.Field.HOUR1,
            DateFormat.Field.HOUR_OF_DAY0, DateFormat.Field.HOUR_OF_DAY1, DateFormat.Field.DAY_OF_MONTH,
            DateFormat.Field.WEEK_OF_YEAR, DateFormat.Field.WEEK_OF_MONTH, DateFormat.Field.DAY_OF_YEAR,
            DateFormat.Field.DAY_OF_WEEK_IN_MONTH, DateFormat.Field.AM_PM, DateFormat.Field.MINUTE,
            DateFormat.Field.SECOND, DateFormat.Field.MILLISECOND};
        for (char c : letters.toCharArray()) {
            StringBuilder line = new StringBuilder("field " + c + ":");
            for (int id = 0; id <= 17; id++) {
                FieldPosition fp = new FieldPosition(id);
                utc("'..'" + c + " " + c, Locale.US).format(new Date(0), new StringBuffer("x"), fp);
                if (fp.getEndIndex() > 0) {
                    line.append(" ").append(id).append("=").append(fp.getBeginIndex()).append("-").append(fp.getEndIndex());
                }
            }
            for (DateFormat.Field field : fields) {
                FieldPosition fp = new FieldPosition(field);
                utc("'..'" + c, Locale.US).format(new Date(0), new StringBuffer(), fp);
                if (fp.getEndIndex() > 0) {
                    line.append(" ").append(field).append("=").append(fp.getBeginIndex()).append("-").append(fp.getEndIndex());
                }
            }
            System.out.println(line);
        }
        FieldPosition both = new FieldPosition(DateFormat.Field.YEAR, DateFormat.MONTH_FIELD);
        utc("MM yyyy", Locale.US).format(new Date(0), new StringBuffer(), both);
        System.out.println("field both " + both.getBeginIndex() + "-" + both.getEndIndex());
        System.out.println("field calendar " + DateFormat.Field.ofCalendarField(Calendar.HOUR_OF_DAY) + " "
                + DateFormat.Field.YEAR.getCalendarField() + " " + DateFormat.Field.TIME_ZONE.getCalendarField());

        SimpleDateFormat m = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        SimpleDateFormat copy = (SimpleDateFormat) m.clone();
        System.out.println("api equals clone " + m.equals(copy) + " hash " + m.hashCode() + " other locale "
                + m.equals(new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)) + " other pattern "
                + m.equals(new SimpleDateFormat("yyyy-MM", Locale.US)));
        copy.setLenient(false);
        System.out.println("api clone separate " + m.isLenient() + " " + copy.isLenient() + " equals " + m.equals(copy));
        SimpleDateFormat zoned = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        zoned.setTimeZone(UTC);
        System.out.println("api equals other zone " + m.equals(zoned));
        SimpleDateFormat tokyo = new SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.US);
        tokyo.setCalendar(new GregorianCalendar(TimeZone.getTimeZone("Asia/Tokyo"), Locale.US));
        System.out.println("api setCalendar " + tokyo.getTimeZone().getID() + " " + tokyo.format(new Date(0)) + " "
                + tokyo.getCalendar().getClass().getName());
        System.out.println("api lenient " + m.isLenient() + " symbols " + m.getDateFormatSymbols().getEras()[1]);
        Date start = new Date(123_456_789L);
        m.set2DigitYearStart(start);
        Date got = m.get2DigitYearStart();
        got.setTime(0);
        System.out.println("api start " + m.get2DigitYearStart().getTime());
    }

    static void zoneNames() {
        String[][] rows = DateFormatSymbols.getInstance(Locale.US).getZoneStrings();
        long hash = 17;
        int lines = 0;
        for (int r = 0; r < rows.length; r += STEP) {
            for (int col = 1; col < rows[r].length; col++) {
                SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.US);
                f.setTimeZone(TimeZone.getTimeZone("Asia/Tokyo"));
                String line = rows[r][0] + " " + col + " " + esc(rows[r][col]) + " -> "
                        + parse(f, "2024-07-05 09:30 " + rows[r][col]);
                if (VERBOSE) {
                    System.out.println("  " + line);
                }
                hash = hash * 1_000_003 + line.hashCode();
                lines++;
            }
        }
        System.out.println("zone names: " + lines + " lines, hash " + hash);
    }
}

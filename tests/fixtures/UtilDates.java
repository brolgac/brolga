import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.TimeZone;
import java.util.function.Supplier;

// java.util.Date in several default zones: the fields, strings and offsets of instants across
// the Julian-Gregorian cutover, 1900 and DST changes; the lenient field constructors and setters
// around the cutover, gaps and overlaps; Date.UTC, Date.from and the Comparable methods. No line
// prints the current time. Windhoek after 2100, and daylight saving time in the last two years a
// long millisecond count reaches, differ on purpose (the status page's note). UTILDATES_STEP=n
// makes the sweep's stride n times longer.
@SuppressWarnings("deprecation")
public class UtilDates {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (NullPointerException e) {
            System.out.println(label + ": threw NullPointerException");
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static long hash;

    static void mix(long value) {
        hash = hash * 1_000_003 + value;
    }

    static void mix(String value) {
        mix(value.hashCode());
    }

    static long millis(int year, int month, int day, int hour, int minute) {
        return LocalDateTime.of(year, month, day, hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    static String fields(Date d) {
        return d + " | y=" + d.getYear() + " m=" + d.getMonth() + " d=" + d.getDate() + " day=" + d.getDay()
                + " h=" + d.getHours() + " mi=" + d.getMinutes() + " s=" + d.getSeconds() + " tzo=" + d.getTimezoneOffset();
    }

    static final long[] INSTANTS = {
        0L, -1L, 1719835200000L, 1704067200000L, 1710054000000L, 1710050400000L, 1730597400000L,
        -12219292800000L, -12219292800001L, -12220156800000L, -12219379200000L,
        -62135596800000L, -62135769600000L, -62198755200000L, -62167392000000L, -100000000000000L,
        -2208988800000L, -2208988800001L, -2208985761000L, -2035541361000L, millis(1905, 7, 1, 12, 0) + 13456,
        253402300800000L, 4102444800000L + 86400000L * 180, Long.MIN_VALUE, 1712000000000L,
    };

    static final String[] ZONES = {
        "UTC", "Europe/Paris", "America/Los_Angeles", "Asia/Kolkata", "America/St_Johns", "Australia/Lord_Howe",
        "Africa/Casablanca", "Europe/Dublin", "Pacific/Apia", "Europe/Moscow", "GMT+05:30",
        "GMT-00:00", "Etc/GMT+5", "SystemV/PST8",
    };

    static final int STEP = Integer.parseInt(System.getenv().getOrDefault("UTILDATES_STEP", "1"));

    public static void main(String[] args) {
        show("default", () -> TimeZone.getDefault().getID() + " " + new Date(1719835200000L));
        show("now", () -> Math.abs(new Date().getTime() - System.currentTimeMillis()) < 60_000);

        for (String id : ZONES) {
            TimeZone.setDefault(TimeZone.getTimeZone(id));
            System.out.println("== " + id);
            for (long t : INSTANTS) {
                Date d = new Date(t);
                show("  " + t, () -> fields(d));
            }
            // An instant every 9 days and 7 hours from 1500 to 2200, each one's string and fields.
            hash = 17;
            long stride = (86_400_000L * 9 + 3_600_000L * 7 + 1234) * STEP;
            for (long t = millis(1500, 1, 1, 0, 0); t < millis(2200, 1, 1, 0, 0); t += stride) {
                Date d = new Date(t);
                mix(d.toString());
                mix(d.getYear());
                mix(d.getMonth());
                mix(d.getDate());
                mix(d.getDay());
                mix(d.getHours() * 3600 + d.getMinutes() * 60 + d.getSeconds());
                mix(d.getTimezoneOffset());
            }
            System.out.println("  sweep " + hash);
            // Field constructors around the cutover, the month and day overflowing both ways.
            hash = 17;
            for (int y = 1580; y <= 1584; y++) {
                for (int m = -13; m <= 26; m += 3) {
                    for (int day = -70; day <= 70; day += 7) {
                        mix(new Date(y - 1900, m, day).getTime());
                    }
                }
            }
            System.out.println("  cutover grid " + hash);
            show("  ctor", () -> new Date(124, 6, 1).getTime() + " " + new Date(124, 13, 32) + " " + new Date(124, -1, 0));
            show("  ctor time", () -> new Date(124, 0, 1, 25, 61, 61) + " " + new Date(124, 0, 1, 0, -1));
            show("  ctor cutover", () -> new Date(-318, 9, 10) + " " + new Date(-318, 9, 4).getTime() + " "
                    + new Date(-318, 9, 14, 24, 0, 0) + " " + new Date(-318, 9, 15, -1, 0, 0) + " " + new Date(-318, 9, 4, 48, 0, 0)
                    + " " + new Date(-318, 9, 16, -48, 0, 0) + " " + new Date(-318, 9, 15, 0, 0, -1));
            show("  ctor ancient", () -> new Date(-1899, 0, 1) + " " + new Date(-1900, 0, 1).getTime() + " y="
                    + new Date(-1900, 0, 1).getYear() + " " + new Date(-1901, 0, 1).getTime() + " " + new Date(-6900, 5, 15).getTime());
            show("  ctor 1900", () -> new Date(-1, 11, 31, 23, 59).getTime() + " " + new Date(0, 0, 1, 0, 0).getTime() + " "
                    + new Date(0, 0, 1, 0, 9, 21).getTime() + " " + new Date(0, 0, 1, 1, 0).getTime() + " " + new Date(5, 6, 1, 12, 0).getTime());
            show("  ctor far", () -> new Date(8100, 0, 1).getTime() + " " + new Date(200, 6, 1, 12, 0).getTime());
            show("  setters", () -> {
                Date base = new Date(1719835200123L);
                StringBuilder s = new StringBuilder();
                Date x = (Date) base.clone();
                x.setYear(100);
                s.append(x.getTime()).append(' ');
                x = (Date) base.clone();
                x.setMonth(13);
                s.append(x.getTime()).append(' ');
                x = (Date) base.clone();
                x.setDate(-3);
                s.append(x.getTime()).append(' ');
                x = (Date) base.clone();
                x.setHours(-1);
                s.append(x.getTime()).append(' ');
                x = (Date) base.clone();
                x.setMinutes(100);
                s.append(x.getTime()).append(' ');
                x = (Date) base.clone();
                x.setSeconds(-5);
                s.append(x.getTime()).append(' ');
                x = new Date(124, 1, 29);
                x.setYear(123);
                s.append(x).append(' ');
                x = new Date(124, 1, 1);
                x.setDate(31);
                return s.append(x);
            });
            show("  setters cutover", () -> {
                StringBuilder s = new StringBuilder();
                Date x = new Date(-318, 9, 15);
                x.setDate(4);
                s.append(x).append(' ');
                x = new Date(-318, 9, 15);
                x.setDate(14);
                s.append(x).append(' ');
                x = new Date(-318, 9, 15);
                x.setHours(-1);
                s.append(x).append(' ');
                x = new Date(-318, 9, 4);
                x.setHours(24);
                s.append(x).append(' ');
                x = new Date(-318, 9, 4);
                x.setMonth(10);
                s.append(x).append(' ');
                x = new Date(-1900, 0, 1);
                x.setYear(x.getYear());
                s.append(x.getTime()).append(' ');
                x = new Date(-1901, 0, 1);
                x.setMonth(3);
                return s.append(x.getTime()).append(" y=").append(x.getYear());
            });
        }

        // Local times in gaps and overlaps, the 1900 change from the raw offset included.
        String[][] locals = {
            {"America/Los_Angeles", "2024-11-03T01:30"}, {"America/Los_Angeles", "2024-03-10T02:30"},
            {"Europe/Moscow", "2014-10-26T01:30"}, {"Europe/Moscow", "2011-03-27T02:30"},
            {"Europe/Dublin", "2024-10-27T01:30"}, {"Europe/Dublin", "2024-03-31T01:30"},
            {"Europe/Paris", "2024-10-27T02:30"}, {"Europe/Paris", "1900-01-01T00:05"}, {"Europe/Paris", "1900-01-01T00:30"},
            {"Australia/Lord_Howe", "2024-04-07T01:45"}, {"Australia/Lord_Howe", "2024-10-06T02:15"},
            {"Africa/Casablanca", "2024-04-14T02:30"}, {"Africa/Casablanca", "2024-03-10T02:30"},
            {"Pacific/Apia", "2011-12-30T12:00"}, {"Pacific/Kiritimati", "1994-12-31T12:00"},
            {"Asia/Kolkata", "1899-12-31T23:50"}, {"America/St_Johns", "1900-01-01T00:00"},
        };
        for (String[] c : locals) {
            TimeZone.setDefault(TimeZone.getTimeZone(c[0]));
            LocalDateTime l = LocalDateTime.parse(c[1]);
            show("local " + c[0] + " " + c[1], () -> {
                Date d = new Date(l.getYear() - 1900, l.getMonthValue() - 1, l.getDayOfMonth(), l.getHour(), l.getMinute(), 0);
                return d + " " + d.getTime();
            });
        }

        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
        show("modified default", () -> {
            TimeZone t = TimeZone.getTimeZone("Asia/Tokyo");
            t.setRawOffset(0);
            TimeZone.setDefault(t);
            String a = new Date(0) + " " + new Date(70, 0, 1).getTime();
            t.setID("Foo");
            TimeZone.setDefault(t);
            return a + " " + new Date(0) + " " + new Date(1719835200000L).getTimezoneOffset();
        });
        TimeZone.setDefault(TimeZone.getTimeZone("Africa/Windhoek"));
        show("windhoek", () -> fields(new Date(1719835200000L)) + " | " + fields(new Date(-3000000000000L)) + " | "
                + fields(new Date(millis(2099, 6, 30, 0, 0))) + " | " + new Date(117, 8, 3, 2, 30).getTime());
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        show("max", () -> fields(new Date(Long.MAX_VALUE)));
        show("UTC", () -> Date.UTC(124, 6, 1, 12, 0, 0) + " " + Date.UTC(-318, 9, 4, 0, 0, 0) + " " + Date.UTC(124, 12, 1, 0, 0, 0)
                + " " + Date.UTC(-318, 9, 14, 24, 0, 0) + " " + Date.UTC(124, 0, 1, -1, 0, 0) + " " + Date.UTC(-1900, 0, 1, 0, 0, 0));
        show("toGMTString", () -> new Date(0).toGMTString() + " | " + new Date(-12219292800001L).toGMTString() + " | "
                + new Date(-62198755200000L).toGMTString() + " | " + new Date(Long.MIN_VALUE).toGMTString());
        show("from", () -> Date.from(Instant.parse("2024-07-01T12:00:00.123456789Z")).getTime() + " "
                + Date.from(Instant.parse("-1000-07-01T12:00:00.999Z")).getTime() + " " + Date.from(Instant.ofEpochMilli(Long.MIN_VALUE)).getTime());
        show("from max", () -> Date.from(Instant.MAX));
        show("from min", () -> Date.from(Instant.MIN));
        show("from null", () -> Date.from(null));
        show("toInstant", () -> new Date(-1).toInstant() + " " + new Date(Long.MAX_VALUE).toInstant() + " " + new Date(Long.MIN_VALUE).toInstant());
        show("compare", () -> new Date(1).before(new Date(2)) + " " + new Date(1).after(new Date(2)) + " " + new Date(5).compareTo(new Date(3))
                + " " + new Date(3).compareTo(new Date(5)) + " " + new Date(5).compareTo(new Date(5)) + " " + new Date(5).equals(new Date(5))
                + " " + new Date(5).equals(new Date(6)) + " " + new Date(5).equals("x") + " " + new Date(5).equals(null));
        show("compareTo null", () -> new Date(1).compareTo(null));
        show("before null", () -> new Date(1).before(null));
        show("hash", () -> new Date(0).hashCode() + " " + new Date(-1).hashCode() + " " + new Date(1719835200000L).hashCode() + " "
                + new Date(Long.MIN_VALUE).hashCode() + " " + new Date(-12219292800001L).hashCode());
        show("clone", () -> {
            Date d = new Date(42);
            Date c = (Date) d.clone();
            c.setTime(43);
            return d.getTime() + " " + c.getTime() + " " + c.getClass().getName();
        });
        show("sort", () -> {
            java.util.List<Date> list = new java.util.ArrayList<>(java.util.List.of(new Date(3), new Date(-1), new Date(2)));
            java.util.Collections.sort(list);
            return list.stream().map(Date::getTime).toList();
        });
    }
}

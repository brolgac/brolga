import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.TreeSet;
import java.util.function.Supplier;

// java.util.TimeZone: the default zone and setDefault with ZoneId.systemDefault(); every
// available ID's offsets, daylight saving facts and English names, as one line per ID; ID
// parsing, custom IDs and zones from ZoneIds; the offset from date fields; hasSameRules; and a
// subclass that leaves the defaults alone. Under UTILTZ_STEP=n only every nth ID gets its line.
// Gaza, Hebron and Windhoek after 2100 differ on purpose (the status page's note), so the
// offsets stop at 2100.
@SuppressWarnings("deprecation")
public class UtilTimeZones {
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

    static long millis(int year, int month, int day) {
        return LocalDateTime.of(year, month, day, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    static final long SUMMER = 1719835200000L;
    static final long WINTER = 1704067200000L;

    static String facts(TimeZone tz) {
        return tz.getID() + " raw=" + tz.getRawOffset() + " dst=" + tz.getDSTSavings() + " use=" + tz.useDaylightTime()
                + " obs=" + tz.observesDaylightTime() + " off=" + tz.getOffset(SUMMER) + "/" + tz.getOffset(WINTER)
                + " in=" + tz.inDaylightTime(new Date(SUMMER)) + "/" + tz.inDaylightTime(new Date(WINTER));
    }

    static String names(TimeZone tz) {
        return tz.getDisplayName() + " | " + tz.getDisplayName(true, TimeZone.LONG) + " | " + tz.getDisplayName(false, TimeZone.SHORT)
                + " | " + tz.getDisplayName(true, TimeZone.SHORT, Locale.ENGLISH) + " | " + tz.getDisplayName(Locale.US);
    }

    // Offsets and daylight saving at noon on 1 January and 1 July of every year from 1850 to
    // 2099, and one millisecond each side of every transition from 1890 to 2100.
    static long offsets(TimeZone tz) {
        hash = 17;
        for (int y = 1850; y < 2100; y++) {
            for (int month : new int[] {1, 7}) {
                long t = millis(y, month, 1);
                mix(tz.getOffset(t));
                mix(tz.inDaylightTime(new Date(t)) ? 1 : 0);
            }
        }
        ZoneRules rules = tz.toZoneId().getRules();
        long end = millis(2100, 1, 1);
        for (ZoneOffsetTransition t = rules.nextTransition(Instant.ofEpochMilli(millis(1890, 1, 1)));
                t != null && t.toEpochSecond() * 1000 < end; t = rules.nextTransition(t.getInstant())) {
            long at = t.toEpochSecond() * 1000;
            mix(tz.getOffset(at - 1));
            mix(tz.getOffset(at));
            mix(tz.inDaylightTime(new Date(at)) ? 1 : 0);
        }
        return hash;
    }

    public static void main(String[] args) {
        show("default", () -> facts(TimeZone.getDefault()) + " | " + ZoneId.systemDefault());
        show("default names", () -> names(TimeZone.getDefault()));
        show("default copies", () -> (TimeZone.getDefault() != TimeZone.getDefault()) + " " + TimeZone.getDefault().equals(TimeZone.getDefault()));
        show("mutate copy", () -> {
            TimeZone d = TimeZone.getDefault();
            d.setID("Bar");
            return TimeZone.getDefault().getID();
        });
        show("set", () -> {
            TimeZone t = TimeZone.getTimeZone("Asia/Tokyo");
            TimeZone.setDefault(t);
            t.setID("Baz");
            return TimeZone.getDefault().getID() + " " + ZoneId.systemDefault() + " " + new Date(0);
        });
        show("set renamed", () -> {
            TimeZone t = TimeZone.getTimeZone("Asia/Tokyo");
            t.setID("Foo");
            TimeZone.setDefault(t);
            return TimeZone.getDefault().getID() + " " + new Date(0);
        });
        show("  systemDefault", ZoneId::systemDefault);
        show("set raw", () -> {
            TimeZone t = TimeZone.getTimeZone("Asia/Tokyo");
            t.setRawOffset(0);
            TimeZone.setDefault(t);
            return TimeZone.getDefault().getRawOffset() + " " + new Date(0) + " " + ZoneId.systemDefault();
        });
        show("set custom", () -> {
            TimeZone.setDefault(TimeZone.getTimeZone("GMT+19"));
            return TimeZone.getDefault().getID() + " " + new Date(0);
        });
        show("  systemDefault", ZoneId::systemDefault);
        show("set null", () -> {
            TimeZone.setDefault(null);
            return TimeZone.getDefault().getID() + " " + ZoneId.systemDefault();
        });

        int step = Integer.parseInt(System.getenv().getOrDefault("UTILTZ_STEP", "1"));
        String[] ids = TimeZone.getAvailableIDs();
        int regions = 0;
        while (regions + 1 < ids.length && ids[regions].compareTo(ids[regions + 1]) < 0) {
            regions++;
        }
        regions++;
        int sorted = regions;
        show("ids", () -> ids.length + " regions sorted=" + sorted + " then " + new TreeSet<>(Arrays.asList(ids).subList(sorted, ids.length)));
        // The JDK lists the three-letter IDs in an order that changes from run to run.
        String[] order = ids.clone();
        Arrays.sort(order, sorted, order.length);
        for (int i = 0; i < order.length; i += step) {
            TimeZone tz = TimeZone.getTimeZone(order[i]);
            System.out.println(facts(tz) + " zid=" + tz.toZoneId() + " | " + names(tz) + " | " + offsets(tz));
        }
        for (int raw : new int[] {0, 3_600_000, -28_800_000, 19_800_000, 1, -12 * 3_600_000, 14 * 3_600_000}) {
            show("ids at " + raw, () -> new TreeSet<>(Arrays.asList(TimeZone.getAvailableIDs(raw))));
        }
        show("id streams", () -> TimeZone.availableIDs().count() + " " + TimeZone.availableIDs(3_600_000).sorted().toList());

        String[] parsed = {
            "UTC", "GMT", "Z", "UT", "PST", "EST", "MST", "HST", "IST", "ECT", "GMT+5", "GMT-5:30", "GMT+0530", "GMT+05:30:15",
            "GMT+24", "GMT+23:59", "GMT+5:3", "GMT+053", "GMT+005", "GMT-00:00", "GMT0", "gmt+5", "UTC+5", "Mars/Base", "",
            "Europe/paris", "SystemV/PST8", "EST5EDT", "Asia/Calcutta", "America/Buenos_Aires", "Antarctica/Troll",
        };
        for (String id : parsed) {
            show("[" + id + "]", () -> {
                TimeZone tz = TimeZone.getTimeZone(id);
                return facts(tz) + " | " + names(tz);
            });
            show("  zid", () -> TimeZone.getTimeZone(id).toZoneId());
        }
        show("null id", () -> TimeZone.getTimeZone((String) null));
        String[] zoneIds = {"Europe/Paris", "UTC", "Z", "UT", "UTC+00:00", "UT+01:00", "GMT+00:00", "GMT-02:00", "Etc/UTC", "+18:00", "-18:00",
            "+00:00:01", "+05:30", "SystemV/PST8"};
        for (String id : zoneIds) {
            show("of zid " + id, () -> {
                TimeZone tz = TimeZone.getTimeZone(ZoneId.of(id));
                return tz.getID() + " " + tz.getRawOffset() + " " + tz.toZoneId();
            });
        }
        show("of null zid", () -> TimeZone.getTimeZone((ZoneId) null));

        TimeZone la = TimeZone.getTimeZone("America/Los_Angeles");
        int[][] fields = {
            {1, 2024, 6, 1, 2, 0}, {0, 2024, 6, 1, 2, 0}, {2, 2024, 6, 1, 2, 0}, {1, 2024, -1, 1, 2, 0}, {1, 2024, 12, 1, 2, 0},
            {1, 2024, 1, 29, 2, 0}, {1, 2023, 1, 29, 2, 0}, {1, 2024, 6, 0, 2, 0}, {1, 2024, 6, 32, 2, 0}, {1, 2024, 6, 1, 0, 0},
            {1, 2024, 6, 1, 8, 0}, {1, 2024, 6, 1, 3, -1}, {1, 2024, 6, 1, 3, 86_400_000}, {1, 2024, 6, 1, 7, 86_399_999},
            {1, 2024, 2, 10, 1, 7_200_000}, {1, 2024, 2, 10, 1, 7_199_999}, {1, 2024, 10, 3, 1, 3_600_000},
            {1, 2024, 10, 3, 1, 7_200_000}, {1, 1850, 6, 1, 1, 0}, {0, 1, 6, 1, 1, 0}, {1, 1900, 1, 29, 1, 0}, {1, 1700, 1, 29, 1, 0},
            {1, 2000, 1, 29, 1, 0}, {1, 1, 6, 31, 1, 0},
        };
        for (int[] f : fields) {
            show("fields " + Arrays.toString(f), () -> la.getOffset(f[0], f[1], f[2], f[3], f[4], f[5]));
        }
        TimeZone paris = TimeZone.getTimeZone("Europe/Paris");
        show("fields paris", () -> paris.getOffset(1, 1905, 6, 1, 1, 0) + " " + paris.getOffset(1, 1899, 11, 31, 1, 23 * 3_600_000 + 1_800_000));
        show("fields custom", () -> TimeZone.getTimeZone("GMT+5").getOffset(1, 2024, 6, 1, 2, 0));
        show("fields custom bad", () -> TimeZone.getTimeZone("GMT+5").getOffset(1, 2024, 12, 1, 1, 0));

        // hasSameRules: each ID against the next three, and named pairs.
        hash = 17;
        List<String> same = new ArrayList<>();
        for (int i = 0; i < order.length; i += step) {
            TimeZone a = TimeZone.getTimeZone(order[i]);
            for (int j = i + 1; j < Math.min(order.length, i + 4); j++) {
                boolean s = a.hasSameRules(TimeZone.getTimeZone(order[j]));
                mix(s ? 1 : 0);
                if (s) {
                    same.add(order[i] + "=" + order[j]);
                }
            }
        }
        System.out.println("same rules " + hash + " " + same.size() + " " + same.subList(0, Math.min(40, same.size())));
        String[][] pairs = {
            {"UTC", "Etc/UTC"}, {"Asia/Kolkata", "Asia/Calcutta"}, {"Europe/Paris", "Europe/Berlin"}, {"Antarctica/DumontDUrville", "Etc/GMT-10"},
            {"Atlantic/South_Georgia", "Etc/GMT+2"}, {"Pacific/Port_Moresby", "Etc/GMT-10"}, {"GMT+5", "Etc/GMT-5"}, {"GMT", "GMT+00:00"},
            {"UTC", "GMT"}, {"Asia/Kolkata", "GMT+05:30"}, {"Asia/Tokyo", "GMT+9"}, {"GMT+9", "Asia/Tokyo"}, {"Etc/GMT-9", "GMT+9"},
            {"PST", "America/Los_Angeles"},
        };
        for (String[] p : pairs) {
            show("same " + p[0] + " " + p[1], () -> TimeZone.getTimeZone(p[0]).hasSameRules(TimeZone.getTimeZone(p[1])));
        }
        show("same null", () -> paris.hasSameRules(null));
        show("same shifted", () -> {
            TimeZone t = TimeZone.getTimeZone("Europe/Paris");
            t.setRawOffset(0);
            return t.hasSameRules(TimeZone.getTimeZone("Europe/Paris")) + " " + t.hasSameRules(TimeZone.getTimeZone("Europe/London"));
        });

        show("setID", () -> {
            TimeZone t = TimeZone.getTimeZone("Europe/Paris");
            t.setID("Foo");
            return t.getID() + " " + t.getOffset(SUMMER) + " " + names(t);
        });
        show("setID zid", () -> {
            TimeZone t = TimeZone.getTimeZone("Europe/Paris");
            t.setID("Foo");
            return t.toZoneId();
        });
        show("setID null", () -> {
            TimeZone.getTimeZone("Europe/Paris").setID(null);
            return "no throw";
        });
        show("setRawOffset", () -> {
            TimeZone t = TimeZone.getTimeZone("Europe/Paris");
            t.setRawOffset(0);
            return facts(t) + " " + t.getOffset(millis(1980, 7, 1)) + " " + t.getOffset(millis(1850, 7, 1)) + " " + t.toZoneId() + " " + names(t);
        });
        show("custom setRawOffset", () -> {
            TimeZone t = TimeZone.getTimeZone("GMT+5");
            t.setRawOffset(-3_600_000);
            return facts(t) + " " + names(t);
        });
        show("renamed names", () -> {
            StringBuilder s = new StringBuilder();
            String[][] renames = {{"UTC", "Q"}, {"GMT+5", "GMT+6"}, {"GMT+5", "Europe/Paris"}, {"GMT+05:30:15", "Q"}, {"GMT-00:30", "Q"},
                {"America/Los_Angeles", "Foo"}, {"Asia/Tokyo", "Foo"}};
            for (String[] r : renames) {
                TimeZone t = TimeZone.getTimeZone(r[0]);
                t.setID(r[1]);
                s.append(names(t)).append(" || ");
            }
            return s;
        });
        show("clone", () -> {
            TimeZone t = TimeZone.getTimeZone("Europe/Paris");
            TimeZone c = (TimeZone) t.clone();
            c.setID("X");
            return t.getID() + " " + c.getID() + " " + (c != t) + " " + c.getOffset(SUMMER);
        });
        show("equals", () -> TimeZone.getTimeZone("UTC").equals(TimeZone.getTimeZone("UTC")) + " "
                + TimeZone.getTimeZone("UTC").equals(TimeZone.getTimeZone("Etc/UTC")) + " "
                + TimeZone.getTimeZone("GMT+5").equals(TimeZone.getTimeZone("GMT+05:00")) + " "
                + TimeZone.getTimeZone("PST").equals(TimeZone.getTimeZone("America/Los_Angeles")) + " "
                + TimeZone.getTimeZone("UTC").equals("UTC"));
        show("style 2", () -> la.getDisplayName(false, 2, Locale.US));
        show("style -1", () -> la.getDisplayName(true, -1, Locale.US));
        show("locale null", () -> la.getDisplayName(false, TimeZone.LONG, null));
        // An English locale's variant does not change the names.
        for (Locale variant : new Locale[] {new Locale("en", "US", "POSIX"), new Locale("en", "", "FOO"), new Locale("en", "US", "X")}) {
            show("variant " + variant, () -> la.getDisplayName(true, TimeZone.LONG, variant) + " | "
                    + la.getDisplayName(false, TimeZone.SHORT, variant) + " | "
                    + TimeZone.getTimeZone("GMT+5").getDisplayName(false, TimeZone.LONG, variant));
        }

        TimeZone sub = new TimeZone() {
            @Override
            public int getOffset(int era, int year, int month, int day, int dayOfWeek, int milliseconds) {
                return 7;
            }

            @Override
            public void setRawOffset(int offsetMillis) {
            }

            @Override
            public int getRawOffset() {
                return 3_600_000;
            }

            @Override
            public boolean useDaylightTime() {
                return true;
            }

            @Override
            public boolean inDaylightTime(Date date) {
                return date.getTime() > 0;
            }
        };
        show("subclass", () -> sub.getID() + " " + sub.getOffset(5L) + " " + sub.getOffset(-5L) + " " + sub.getDSTSavings() + " "
                + sub.observesDaylightTime() + " " + sub.hasSameRules(paris) + " " + sub.hasSameRules(TimeZone.getTimeZone("Europe/London")));
        show("subclass names", () -> sub.getDisplayName(true, TimeZone.SHORT));
        show("subclass renamed", () -> {
            sub.setID("Europe/Paris");
            return names(sub) + " " + sub.toZoneId();
        });
        show("subclass custom name", () -> {
            sub.setID("Q");
            return names(sub);
        });
        show("subclass default", () -> {
            TimeZone.setDefault(sub);
            return new Date(1000) + " " + new Date(-1000) + " " + new Date(70, 0, 1).getTime();
        });
        show("  systemDefault", ZoneId::systemDefault);
        TimeZone.setDefault(null);
    }
}

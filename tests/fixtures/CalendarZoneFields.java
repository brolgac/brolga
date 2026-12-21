import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/** What a calendar's fields say after its offset fields were set, with no formatter involved. */
public class CalendarZoneFields {
    static final long T = 1704067200000L; // 2024-01-01T00:00Z
    static final long SUMMER = 1719792000000L; // 2024-07-01T00:00Z
    static final String[] CHANGES = {"zone", "dst", "both", "parse", "zone-clear", "tz", "tz-zone", "zone-tz", "hour"};
    static final String[] COMPLETIONS = {"-", "getTime", "getHour", "getZone", "clone", "getTime-clone", "clone-getTime", "add0", "equals",
        "compare", "hash", "max", "lenient"};
    static final String[] TIMES = {"same", "other", "summer", "same-twice"};

    static GregorianCalendar fresh() {
        GregorianCalendar c = new GregorianCalendar(TimeZone.getTimeZone("America/New_York"), Locale.US);
        c.setTimeInMillis(T);
        return c;
    }

    static Calendar apply(Calendar c, String op) {
        switch (op) {
            case "zone" -> c.set(Calendar.ZONE_OFFSET, 3_600_000);
            case "dst" -> c.set(Calendar.DST_OFFSET, 1_800_000);
            case "both" -> {
                c.set(Calendar.ZONE_OFFSET, 0);
                c.set(Calendar.DST_OFFSET, 0);
            }
            case "parse" -> {
                c.clear();
                c.set(2024, Calendar.JANUARY, 1);
                c.set(Calendar.ZONE_OFFSET, 0);
                c.set(Calendar.DST_OFFSET, 0);
            }
            case "zone-clear" -> {
                c.set(Calendar.ZONE_OFFSET, 3_600_000);
                c.clear(Calendar.ZONE_OFFSET);
            }
            case "tz" -> c.setTimeZone(TimeZone.getTimeZone("Asia/Tokyo"));
            case "tz-zone" -> {
                c.setTimeZone(TimeZone.getTimeZone("Asia/Tokyo"));
                c.set(Calendar.ZONE_OFFSET, 3_600_000);
            }
            case "zone-tz" -> {
                c.set(Calendar.ZONE_OFFSET, 3_600_000);
                c.setTimeZone(TimeZone.getTimeZone("Asia/Tokyo"));
            }
            case "hour" -> c.set(Calendar.HOUR_OF_DAY, 5);
            case "-" -> { }
            case "getTime" -> c.getTime();
            case "getHour" -> c.get(Calendar.HOUR_OF_DAY);
            case "getZone" -> c.get(Calendar.ZONE_OFFSET);
            case "clone" -> c = (Calendar) c.clone();
            case "getTime-clone" -> {
                c.getTime();
                c = (Calendar) c.clone();
            }
            case "clone-getTime" -> {
                c = (Calendar) c.clone();
                c.getTime();
            }
            case "add0" -> c.add(Calendar.DAY_OF_MONTH, 1);
            case "equals" -> c.equals(fresh());
            case "compare" -> c.compareTo(fresh());
            case "hash" -> c.hashCode();
            case "max" -> c.getActualMaximum(Calendar.DAY_OF_MONTH);
            case "lenient" -> c.setLenient(!c.isLenient());
            case "same" -> c.setTime(new Date(T));
            case "other" -> c.setTime(new Date(T + 7_200_000));
            case "summer" -> c.setTimeInMillis(SUMMER);
            case "same-twice" -> {
                c.setTime(new Date(T));
                c.setTime(new Date(T));
            }
            case "own" -> c.setTimeInMillis(c.getTimeInMillis());
            case "clear" -> c.clear();
            default -> throw new AssertionError(op);
        }
        return c;
    }

    /** The fields as they stand, without completing the calendar, and then completed. */
    static String state(Calendar c) {
        StringBuilder s = new StringBuilder();
        for (int field : new int[] {Calendar.DAY_OF_MONTH, Calendar.HOUR_OF_DAY, Calendar.ZONE_OFFSET, Calendar.DST_OFFSET}) {
            s.append(c.isSet(field) ? '+' : '-');
        }
        try {
            s.append(' ').append(c.get(Calendar.MONTH)).append('/').append(c.get(Calendar.DAY_OF_MONTH)).append(' ')
                    .append(c.get(Calendar.HOUR_OF_DAY)).append(':').append(c.get(Calendar.MINUTE)).append(' ')
                    .append(c.get(Calendar.ZONE_OFFSET) / 60_000).append('+').append(c.get(Calendar.DST_OFFSET) / 60_000).append(' ')
                    .append(c.getTimeInMillis() - T);
        } catch (IllegalArgumentException e) {
            s.append(' ').append(e);
        }
        return s.toString();
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        for (String change : CHANGES) {
            for (String completion : COMPLETIONS) {
                System.out.println(change + "|" + completion + "|none|" + state(apply(apply(fresh(), change), completion)));
                for (String next : new String[] {"tz", "clone", "zone", "dst", "hour"}) {
                    System.out.println(change + "|" + completion + "|tz " + next + "|"
                            + state(apply(apply(apply(apply(fresh(), change), completion), "tz"), next)));
                }
                for (String time : TIMES) {
                    Calendar c = apply(apply(apply(fresh(), change), completion), time);
                    String first = state(c);
                    System.out.println(change + "|" + completion + "|" + time + "|" + first + "|" + state(apply(c, "other")));
                }
            }
        }
        // A strict calendar with an hour that does not exist can still be compared.
        GregorianCalendar strict = fresh();
        strict.setLenient(false);
        strict.set(Calendar.HOUR_OF_DAY, 99);
        System.out.println("strict " + strict.equals(fresh()) + " " + strict.equals(strict) + " " + strict.compareTo(fresh()) + " "
                + fresh().compareTo(strict) + " " + strict.before(fresh()) + " " + strict.after(fresh()) + " "
                + (strict.hashCode() == fresh().hashCode()) + " " + strict.getActualMaximum(Calendar.DAY_OF_MONTH) + " "
                + strict.isSet(Calendar.HOUR_OF_DAY));
        String[] all = new String[CHANGES.length + COMPLETIONS.length + TIMES.length + 2];
        System.arraycopy(CHANGES, 0, all, 0, CHANGES.length);
        System.arraycopy(COMPLETIONS, 0, all, CHANGES.length, COMPLETIONS.length);
        System.arraycopy(TIMES, 0, all, CHANGES.length + COMPLETIONS.length, TIMES.length);
        all[all.length - 2] = "own";
        all[all.length - 1] = "clear";
        Random random = new Random(387);
        for (int i = 0; i < 2000; i++) {
            Calendar c = fresh();
            StringBuilder ops = new StringBuilder();
            String end;
            try {
                for (int step = 0; step < 5; step++) {
                    String op = all[random.nextInt(all.length)];
                    ops.append(op).append(' ');
                    c = apply(c, op);
                }
                end = state(c);
            } catch (IllegalArgumentException e) {
                end = e.toString();
            }
            System.out.println("#" + i + "|" + ops.toString().trim() + "|" + end);
        }
    }
}

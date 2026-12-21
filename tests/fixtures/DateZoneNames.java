import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Date.toString's zone name for every available ID, standard and daylight, and for the unlisted kinds. */
public class DateZoneNames {
    private static final long JANUARY = 1_705_320_000_000L;
    private static final long JULY = 1_721_044_800_000L;

    /** A zone of the program's own, which Date must ask for its name. */
    static final class Named extends TimeZone {
        Named() {
            setID("Europe/Paris");
        }

        @Override
        public int getOffset(int era, int year, int month, int day, int dayOfWeek, int milliseconds) {
            return 3_600_000;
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
            return false;
        }

        @Override
        public boolean inDaylightTime(Date date) {
            return false;
        }

        @Override
        public String getDisplayName(boolean daylight, int style, Locale locale) {
            return "own/" + daylight + "/" + style + "/" + locale;
        }
    }

    private static void print(String label, TimeZone zone) {
        TimeZone.setDefault(zone);
        System.out.println(label + " | " + new Date(JANUARY) + " | " + new Date(JULY) + " | " + new Date(JANUARY));
    }

    public static void main(String[] args) {
        String[] ids = TimeZone.getAvailableIDs();
        Arrays.sort(ids);
        // Every ID's names, on one zone's rules so that a run builds few of them.
        TimeZone renamed = TimeZone.getTimeZone("Europe/Paris");
        for (String id : ids) {
            renamed.setID(id);
            print(id, renamed);
        }
        for (int i = 0; i < ids.length; i += 40) {
            print(ids[i], TimeZone.getTimeZone(ids[i]));
        }
        for (String id : new String[] {"GMT+05:30", "GMT-8", "No/Such_Zone", ""}) {
            print(id, TimeZone.getTimeZone(id));
        }
        for (String id : new String[] {"nonsense", "Africa/Abidjan Africa/Accra", "EAT,EAT=", "GMT+01:00", "Asia/Tokyo", ""}) {
            TimeZone region = TimeZone.getTimeZone("Europe/Paris");
            region.setID(id);
            print("region as " + id, region);
            TimeZone custom = TimeZone.getTimeZone("GMT-03:30");
            custom.setID(id);
            print("custom as " + id, custom);
        }
        print("own", new Named());
        for (String id : new String[] {"Europe/Paris", "GMT+05:30", "PST"}) {
            TimeZone zone = TimeZone.getTimeZone(id);
            System.out.println(zone.getDisplayName(false, TimeZone.SHORT, Locale.US) + " "
                    + zone.getDisplayName(true, TimeZone.LONG, Locale.US));
        }
    }
}

// Which zones the JDK names by their ID in every locale. classlib's zone text prints those
// IDs and refuses the rest, which need zone name data.
//
// Run: java tests/probes/ZoneNamesById.java
import java.time.*;
import java.time.format.*;
import java.util.Locale;
public class ZoneNamesById {
    public static void main(String[] a) {
        for (String id : new String[] {"UTC+01:00", "UT-05:30", "UTC+0", "GMT0", "UT", "GMT-0"}) {
            ZoneId z = ZoneId.of(id);
            System.out.println(id + " -> " + z + ": " + z.getDisplayName(TextStyle.FULL, Locale.US) + " | " + z.getDisplayName(TextStyle.SHORT, Locale.US)
                + " | root " + z.getDisplayName(TextStyle.FULL, Locale.ROOT) + " | " + z.getDisplayName(TextStyle.SHORT, Locale.ROOT));
        }
    }
}

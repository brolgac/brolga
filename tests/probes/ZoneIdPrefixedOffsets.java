import java.time.ZoneId;

// ZoneId.of on prefixed offset IDs that ZoneOffset rejects, printing the exception, its cause and
// the cause's class.
//
// Run: java tests/probes/ZoneIdPrefixedOffsets.java > jdk.txt, then the same on the patched JVM, and diff.
public class ZoneIdPrefixedOffsets {
    public static void main(String[] args) {
        for (String id : new String[] {"GMT+19:00", "GMT-18:00:01", "UTC+19", "UT+19", "UT-5:3", "GMT+5:3", "GMT+",
                "UTC-", "UT+", "GMT+x", "UTC+05:30:60", "GMT+18", "UT-18:00", "GMT+0", "UTC-00:00", "UT+00"}) {
            try {
                ZoneId z = ZoneId.of(id);
                System.out.println(id + " = " + z + " " + z.getClass().getSimpleName());
            } catch (RuntimeException e) {
                Throwable c = e.getCause();
                System.out.println(id + " threw " + e + (c == null ? "" : " cause " + c));
            }
        }
    }
}

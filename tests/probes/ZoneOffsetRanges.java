import java.time.ZoneOffset;

// ZoneOffset factories outside their ranges or with mixed signs, printing each exception.
//
// Run: java tests/probes/ZoneOffsetRanges.java > jdk.txt, then the same on the patched JVM, and diff.
public class ZoneOffsetRanges {
    interface Make {
        ZoneOffset make();
    }

    static void show(String label, Make m) {
        try {
            System.out.println(label + " = " + m.make());
        } catch (RuntimeException e) {
            System.out.println(label + " threw " + e);
        }
    }

    public static void main(String[] args) {
        for (String id : new String[] {"+05:60", "+05:30:60", "-05:30:60", "+19", "-18:00:01", "+18:00:00", "+05:59:59",
                "+5:30", "+0560", "+053060"}) {
            show("of " + id, () -> ZoneOffset.of(id));
        }
        int[][] hms = {{5, 30, 60}, {5, 30, -1}, {5, -30, 0}, {-5, 30, 0}, {0, 60, 0}, {0, -60, 0}, {0, 0, 60}, {0, 0, -60},
            {19, 0, 0}, {-19, 0, 0}, {18, 0, 1}, {0, 30, -10}, {0, -30, 10}};
        for (int[] t : hms) {
            show("ofHoursMinutesSeconds " + t[0] + " " + t[1] + " " + t[2], () -> ZoneOffset.ofHoursMinutesSeconds(t[0], t[1], t[2]));
        }
        show("ofHoursMinutes 0 60", () -> ZoneOffset.ofHoursMinutes(0, 60));
        show("ofTotalSeconds 64801", () -> ZoneOffset.ofTotalSeconds(64801));
    }
}

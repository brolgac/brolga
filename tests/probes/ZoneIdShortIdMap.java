import java.time.ZoneId;
import java.util.TreeMap;

// ZoneId.SHORT_IDS, sorted. On OpenJDK 25, EST, HST and MST map to America/Panama,
// Pacific/Honolulu and America/Phoenix, not to fixed offsets.
//
// Run: java tests/probes/ZoneIdShortIdMap.java > jdk.txt, then the same on the patched JVM, and diff.
public class ZoneIdShortIdMap {
    public static void main(String[] args) {
        new TreeMap<>(ZoneId.SHORT_IDS).forEach((k, v) -> System.out.println(k + " " + v));
    }
}

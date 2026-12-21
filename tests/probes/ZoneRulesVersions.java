import java.time.zone.ZoneRulesProvider;
import java.util.NavigableMap;

// ZoneRulesProvider.getVersions on OpenJDK 25 returns a new java.util.TreeMap that the caller may
// change; a second call is unaffected. Unknown IDs throw ZoneRulesException from both methods.
//
// Run: java tests/probes/ZoneRulesVersions.java
public class ZoneRulesVersions {
    public static void main(String[] args) {
        NavigableMap<String, ?> m = ZoneRulesProvider.getVersions("Europe/Paris");
        System.out.println(m.getClass().getName());
        try {
            m.put("x", null);
            System.out.println("put ok " + m.keySet());
        } catch (RuntimeException e) {
            System.out.println(e);
        }
        System.out.println(ZoneRulesProvider.getVersions("Europe/Paris").keySet());
        try {
            ZoneRulesProvider.getVersions("Mars/Base");
        } catch (RuntimeException e) {
            System.out.println(e);
        }
        try {
            ZoneRulesProvider.getRules("Mars/Base", false);
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}

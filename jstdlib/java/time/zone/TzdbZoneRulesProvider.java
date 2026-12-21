package java.time.zone;

import java.util.HashSet;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import brolga.internal.ZoneTable;

/** The IANA time zone database, from the table {@link ZoneTable} reads. */
final class TzdbZoneRulesProvider extends ZoneRulesProvider {
    @Override
    protected Set<String> provideZoneIds() {
        return new HashSet<>(ZoneTable.ids());
    }

    @Override
    protected ZoneRules provideRules(String zoneId, boolean forCaching) {
        ZoneRules rules = ZoneTable.rules(zoneId);
        if (rules == null) {
            throw new ZoneRulesException("Unknown time-zone ID: " + zoneId);
        }
        return rules;
    }

    // A new, modifiable map, as OpenJDK 25 returns (tests/probes/ZoneRulesVersions.java).
    @Override
    protected NavigableMap<String, ZoneRules> provideVersions(String zoneId) {
        TreeMap<String, ZoneRules> map = new TreeMap<>();
        map.put(ZoneTable.version(), provideRules(zoneId, false));
        return map;
    }
}

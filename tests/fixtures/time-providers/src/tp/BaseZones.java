package tp;

import java.time.ZoneOffset;
import java.time.zone.ZoneRules;
import java.time.zone.ZoneRulesProvider;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;

/** A provider of one zone, three hours east of UTC. */
public abstract class BaseZones extends ZoneRulesProvider {
    protected BaseZones() {
        System.out.println("  new " + getClass().getSimpleName());
    }

    abstract String zone();

    @Override
    protected Set<String> provideZoneIds() {
        System.out.println("  " + getClass().getSimpleName() + ".provideZoneIds");
        return Set.of(zone());
    }

    @Override
    protected ZoneRules provideRules(String zoneId, boolean forCaching) {
        System.out.println("  provideRules " + zoneId + " " + forCaching);
        return ZoneRules.of(ZoneOffset.ofHours(3));
    }

    @Override
    protected NavigableMap<String, ZoneRules> provideVersions(String zoneId) {
        TreeMap<String, ZoneRules> versions = new TreeMap<>();
        versions.put("v1", ZoneRules.of(ZoneOffset.ofHours(3)));
        return versions;
    }
}

package java.time.zone;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import brolga.internal.ZoneData;
import brolga.internal.ZoneTable;

/** The IANA time zone database, from the table {@link ZoneTable} reads. */
final class TzdbZoneRulesProvider extends ZoneRulesProvider {
    private static final Map<String, ZoneRules> RULES = new HashMap<>();

    @Override
    protected Set<String> provideZoneIds() {
        return new HashSet<>(ZoneTable.ids());
    }

    @Override
    protected ZoneRules provideRules(String zoneId, boolean forCaching) {
        ZoneRules rules = RULES.get(zoneId);
        if (rules == null) {
            ZoneData data = ZoneTable.data(zoneId);
            if (data == null) {
                throw new ZoneRulesException("Unknown time-zone ID: " + zoneId);
            }
            rules = rules(data);
            RULES.put(zoneId, rules);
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

    private static ZoneRules rules(ZoneData data) {
        ZoneOffset[] standard = offsets(data.standardOffsets());
        ZoneOffset[] wall = offsets(data.offsets());
        int[] numbers = data.rules();
        List<ZoneOffsetTransitionRule> lastRules = new ArrayList<>();
        for (int at = 0; at < numbers.length; at += ZoneData.RULE) {
            lastRules.add(rule(numbers, at));
        }
        return ZoneRules.of(standard[0], wall[0], transitions(data.standardTransitions(), standard),
                transitions(data.transitions(), wall), lastRules);
    }

    private static ZoneOffset[] offsets(int[] seconds) {
        ZoneOffset[] offsets = new ZoneOffset[seconds.length];
        for (int i = 0; i < seconds.length; i++) {
            offsets[i] = ZoneOffset.ofTotalSeconds(seconds[i]);
        }
        return offsets;
    }

    private static List<ZoneOffsetTransition> transitions(long[] epochSeconds, ZoneOffset[] offsets) {
        List<ZoneOffsetTransition> list = new ArrayList<>(epochSeconds.length);
        for (int i = 0; i < epochSeconds.length; i++) {
            list.add(ZoneOffsetTransition.of(LocalDateTime.ofEpochSecond(epochSeconds[i], 0, offsets[i]),
                    offsets[i], offsets[i + 1]));
        }
        return list;
    }

    private static ZoneOffsetTransitionRule rule(int[] numbers, int at) {
        int weekday = numbers[at + ZoneData.WEEKDAY];
        return ZoneOffsetTransitionRule.of(Month.of(numbers[at + ZoneData.MONTH]), numbers[at + ZoneData.DAY],
                weekday == 0 ? null : DayOfWeek.of(weekday),
                LocalTime.ofSecondOfDay(numbers[at + ZoneData.TIME]), numbers[at + ZoneData.END_OF_DAY] != 0,
                ZoneOffsetTransitionRule.TimeDefinition.values()[numbers[at + ZoneData.DEFINITION]],
                ZoneOffset.ofTotalSeconds(numbers[at + ZoneData.STANDARD]),
                ZoneOffset.ofTotalSeconds(numbers[at + ZoneData.BEFORE]),
                ZoneOffset.ofTotalSeconds(numbers[at + ZoneData.AFTER]));
    }
}

// Dumps a generated document of 200 records to YAML once, then loads it and dumps it again the
// given number of times. Prints a checksum of what it read and wrote.

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.snakeyaml.engine.v2.api.Dump;
import org.snakeyaml.engine.v2.api.DumpSettings;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

public final class YamlLoop {
    private static final int RECORDS = 200;

    public static void main(String[] args) {
        int iterations = Integer.parseInt(args[0]);
        List<Object> records = new ArrayList<>();
        for (int i = 0; i < RECORDS; i++) {
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("id", i);
            record.put("name", "item-" + i);
            record.put("price", i * 0.25);
            record.put("active", i % 3 == 0);
            record.put("note", i % 4 == 0 ? null : "line one\nline two " + i);
            record.put("tags", Arrays.asList("t" + (i % 7), "x\ty\"" + i, i % 2 == 0 ? "yes" : "123"));
            Map<String, Object> nested = new LinkedHashMap<>();
            nested.put("depth", i % 6);
            nested.put("path", "/a/" + i + "/b");
            record.put("nested", nested);
            records.add(record);
        }
        Load load = new Load(LoadSettings.builder().build());
        Dump dump = new Dump(DumpSettings.builder().build());
        String text = dump.dumpToString(records);
        long checksum = 0;
        for (int k = 0; k < iterations; k++) {
            List<?> parsed = (List<?>) load.loadFromString(text);
            long sum = 0;
            for (Object value : parsed) {
                Map<?, ?> record = (Map<?, ?>) value;
                sum += (Integer) record.get("id") + ((String) record.get("name")).length();
            }
            checksum = checksum * 31 + sum + dump.dumpToString(parsed).length();
        }
        System.out.println(RECORDS + " records, " + text.length() + " chars, checksum " + checksum);
    }
}

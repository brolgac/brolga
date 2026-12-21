// Builds a document of 200 records, then parses it and serializes it again the given number of
// times. Prints a checksum of what it read and wrote.

import com.eclipsesource.json.Json;
import com.eclipsesource.json.JsonArray;
import com.eclipsesource.json.JsonObject;
import com.eclipsesource.json.JsonValue;

public final class JsonLoop {
    private static final int RECORDS = 200;

    public static void main(String[] args) {
        int iterations = Integer.parseInt(args[0]);
        JsonArray records = Json.array();
        for (int i = 0; i < RECORDS; i++) {
            records.add(Json.object()
                    .add("id", i)
                    .add("name", "item-" + i)
                    .add("price", i * 0.25)
                    .add("tags", Json.array().add("t" + (i % 7)).add("x\ty\"" + i))
                    .add("active", i % 3 == 0));
        }
        String text = records.toString();
        long checksum = 0;
        for (int k = 0; k < iterations; k++) {
            JsonArray parsed = Json.parse(text).asArray();
            long sum = 0;
            for (JsonValue value : parsed) {
                JsonObject record = value.asObject();
                sum += record.get("id").asInt() + record.get("name").asString().length();
            }
            checksum = checksum * 31 + sum + parsed.toString().length();
        }
        System.out.println(RECORDS + " records, " + text.length() + " chars, checksum " + checksum);
    }
}

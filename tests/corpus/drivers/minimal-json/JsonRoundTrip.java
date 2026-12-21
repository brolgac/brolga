// Parses fixed JSON, reads values from it, builds a new document and prints both serializations.

import com.eclipsesource.json.Json;
import com.eclipsesource.json.JsonArray;
import com.eclipsesource.json.JsonObject;
import com.eclipsesource.json.JsonValue;
import com.eclipsesource.json.WriterConfig;

public final class JsonRoundTrip {
    private static final String INPUT =
            "{\"name\":\"Alice\",\"age\":23,\"tags\":[\"a\",\"b\\\"c\",\"\\u00e9\"],"
                    + "\"nested\":{\"ok\":true,\"none\":null,\"ratio\":0.25,\"big\":-12345678901}}";

    public static void main(String[] args) {
        JsonObject object = Json.parse(INPUT).asObject();
        System.out.println(object.get("name").asString());
        System.out.println(object.get("age").asInt());
        JsonArray tags = object.get("tags").asArray();
        System.out.println(tags.size());
        for (JsonValue tag : tags) {
            System.out.println(tag.asString());
        }
        JsonObject nested = object.get("nested").asObject();
        System.out.println(nested.get("ok").asBoolean() + " " + nested.get("none").isNull());
        System.out.println(object.toString());

        JsonObject built = Json.object()
                .add("count", 3)
                .add("label", "x\ty")
                .add("flag", false)
                .add("items", Json.array().add(1).add(2).add(3));
        System.out.println(built.toString());
        System.out.println(built.toString(WriterConfig.PRETTY_PRINT));
    }
}

// Parses, builds, reads, mutates, and prints JSON trees with Gson's tree API, including missing members, wrong types, and malformed input.

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;
import java.math.BigDecimal;

public final class TreeJson {
    private static void tryCase(String label, Runnable action) {
        System.out.println("== " + label + " ==");
        try {
            action.run();
        } catch (RuntimeException e) {
            System.out.println(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        String input = "{\"name\":\"Alice\",\"age\":23,\"active\":true,\"none\":null,"
                + "\"tags\":[\"a\",\"b\\\"c\",\"caf\\u00e9\"],"
                + "\"amount\":12345.67890123456789}";
        JsonObject parsed = JsonParser.parseString(input).getAsJsonObject();
        System.out.println("name=" + parsed.get("name").getAsString());
        System.out.println("age=" + parsed.get("age").getAsInt());
        System.out.println("active=" + parsed.get("active").getAsBoolean());
        System.out.println("noneIsNull=" + parsed.get("none").isJsonNull());
        System.out.println("amount=" + parsed.get("amount").getAsBigDecimal().toPlainString());
        System.out.println("missingHas=" + parsed.has("missing") + " missingGet=" + parsed.get("missing"));

        JsonArray tags = parsed.getAsJsonArray("tags");
        tags.add("delta");
        tags.set(0, new JsonPrimitive("alpha"));
        parsed.addProperty("updated", true);
        parsed.addProperty("count", new BigDecimal("42.5"));
        parsed.remove("none");
        System.out.println("mutated=" + parsed);

        JsonObject built = new JsonObject();
        built.addProperty("label", "x\ty");
        built.add("items", new JsonArray());
        built.getAsJsonArray("items").add(new JsonPrimitive(1));
        built.getAsJsonArray("items").add(new JsonPrimitive(2));
        built.add("flag", new JsonPrimitive(false));
        System.out.println("built=" + built);

        tryCase("wrong-type-int", () -> System.out.println(parsed.get("name").getAsInt()));
        tryCase("wrong-type-object", () -> {
            JsonElement elem = parsed.get("tags");
            System.out.println(elem.getAsJsonObject());
        });
        tryCase("malformed", () -> {
            try {
                System.out.println(JsonParser.parseString("{\"a\":1,"));
            } catch (JsonSyntaxException e) {
                System.out.println(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        });
    }
}

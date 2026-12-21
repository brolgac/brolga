// Writes and reads nested JSON with Gson's streaming API, covering every token type, escapes, indentation, large numbers, skipValue, and malformed input.

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.BigInteger;

public final class StreamJson {
    private static String writeSample() throws IOException {
        StringWriter out = new StringWriter();
        try (JsonWriter writer = new JsonWriter(out)) {
            writer.setIndent("  ");
            writer.setStrictness(Strictness.STRICT);
            writer.beginObject();
            writer.name("text").value("quote:\" slash:\\ nl:\n tab:\t bell:\u0007");
            writer.name("unicode").value("caf\u00e9 \u65e5\u672c\u8a9e \uD83D\uDE00");
            writer.name("flag").value(true);
            writer.name("other").value(false);
            writer.name("empty").nullValue();
            writer.name("numbers").beginArray();
            writer.value(0);
            writer.value(Long.MIN_VALUE);
            writer.value(new BigInteger("123456789012345678901234567890"));
            writer.value(new BigDecimal("12345.67890123456789"));
            writer.value(1.25e-10);
            writer.endArray();
            writer.name("nested").beginObject();
            writer.name("skip").beginObject();
            writer.name("deep").beginArray().value(1).value("x").endArray();
            writer.endObject();
            writer.name("kept").value("yes");
            writer.endObject();
            writer.endObject();
        }
        return out.toString();
    }

    private static void readTokens(String json) throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.setStrictness(Strictness.STRICT);
            boolean skipNext = false;
            while (true) {
                JsonToken token = reader.peek();
                switch (token) {
                    case BEGIN_OBJECT:
                        reader.beginObject();
                        System.out.println("BEGIN_OBJECT");
                        break;
                    case END_OBJECT:
                        reader.endObject();
                        System.out.println("END_OBJECT");
                        break;
                    case BEGIN_ARRAY:
                        reader.beginArray();
                        System.out.println("BEGIN_ARRAY");
                        break;
                    case END_ARRAY:
                        reader.endArray();
                        System.out.println("END_ARRAY");
                        break;
                    case NAME:
                        String name = reader.nextName();
                        System.out.println("NAME " + name);
                        skipNext = "skip".equals(name);
                        break;
                    case STRING:
                        System.out.println("STRING " + reader.nextString());
                        break;
                    case NUMBER:
                        System.out.println("NUMBER " + reader.nextString());
                        break;
                    case BOOLEAN:
                        System.out.println("BOOLEAN " + reader.nextBoolean());
                        break;
                    case NULL:
                        reader.nextNull();
                        System.out.println("NULL");
                        break;
                    case END_DOCUMENT:
                        System.out.println("END_DOCUMENT");
                        return;
                }
                if (skipNext) {
                    reader.skipValue();
                    System.out.println("SKIPPED");
                    skipNext = false;
                }
            }
        }
    }

    private static void readMalformed(String label, String input) {
        System.out.println("== malformed:" + label + " ==");
        try (JsonReader reader = new JsonReader(new StringReader(input))) {
            reader.setStrictness(Strictness.STRICT);
            reader.beginObject();
            while (reader.hasNext()) {
                reader.nextName();
                reader.skipValue();
            }
            reader.endObject();
        } catch (IOException | RuntimeException e) {
            System.out.println(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) throws IOException {
        String json = writeSample();
        System.out.println("== indented ==");
        System.out.print(json);
        System.out.println("== tokens ==");
        readTokens(json);
        readMalformed("trailing-comma", "{\"a\":1,}");
        readMalformed("unclosed", "{\"a\":[1,2");
    }
}

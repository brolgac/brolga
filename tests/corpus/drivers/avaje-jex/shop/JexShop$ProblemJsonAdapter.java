package shop;

import io.avaje.json.JsonAdapter;
import io.avaje.json.JsonReader;
import io.avaje.json.JsonWriter;
import io.avaje.json.PropertyNames;
import io.avaje.json.view.ViewBuilder;
import io.avaje.json.view.ViewBuilderAware;
import io.avaje.jsonb.AdapterFactory;
import io.avaje.jsonb.Jsonb;
import io.avaje.jsonb.Types;
import io.avaje.jsonb.spi.Generated;
import java.io.IOException;
import java.util.function.UnaryOperator;
import shop.JexShop.Problem;

@Generated("io.avaje.jsonb.generator")
public final class JexShop$ProblemJsonAdapter implements JsonAdapter<Problem>, ViewBuilderAware {

  // naming convention Match
  // message [java.lang.String] name:message constructor

  private final JsonAdapter<String> stringJsonAdapter;
  private final PropertyNames names;

  // hash of each json property name (FNV-1a), used to switch on in fromJson()
  private static final int MESSAGE = 619841764;

  public JexShop$ProblemJsonAdapter(Jsonb jsonb) {
    this.stringJsonAdapter = jsonb.adapter(String.class);
    this.names = jsonb.properties("message");
  }

  @Override
  public void toJson(JsonWriter writer, Problem _problem) {
    writer.beginObject(names);
    writer.name(0);
    writer.value(_problem.message());
    writer.endObject();
  }

  @Override
  public Problem fromJson(JsonReader reader) {
    // variables to read json values into, constructor params don't need _set$ flags
    String     _val$message = null;

    // read json
    reader.beginObject();
    while (reader.hasNextField()) {
      final int fieldHash = reader.nextFieldHash(names);
      switch (fieldHash) {
        case MESSAGE: 
          _val$message = reader.isNullValue() ? null : reader.readString();
          break;

        default:
          reader.unmappedField(reader.lastFieldName());
          reader.skipValue();
      }
    }
    reader.endObject();

    // direct return
    return new Problem(_val$message);
  }

  @SuppressWarnings("unchecked")
  @Override
  public boolean isViewBuilderAware() {
    return true;
  }

  @Override
  public ViewBuilderAware viewBuild() {
    return this;
  }

  @Override
  public void build(ViewBuilder builder, String name, UnaryOperator<Object> accessor) {
    builder.beginObject(name, accessor);
    builder.add("message", stringJsonAdapter, o -> ((Problem) o).message());
    builder.endObject();
  }
}

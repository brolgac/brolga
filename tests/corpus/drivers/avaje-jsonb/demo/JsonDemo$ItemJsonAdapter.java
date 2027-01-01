package demo;

import demo.JsonDemo.Item;
import demo.JsonDemo.Rarity;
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

@Generated("io.avaje.jsonb.generator")
public final class JsonDemo$ItemJsonAdapter implements JsonAdapter<Item>, ViewBuilderAware {

  // naming convention Match
  // name [java.lang.String] name:name constructor
  // count [int] name:count constructor
  // weight [double] name:weight constructor
  // rarity [demo.JsonDemo.Rarity] name:rarity constructor

  private final JsonAdapter<String> stringJsonAdapter;
  private final JsonAdapter<Integer> pintJsonAdapter;
  private final JsonAdapter<Double> pdoubleJsonAdapter;
  private final JsonAdapter<Rarity> rarityJsonAdapter;
  private final PropertyNames names;

  // hash of each json property name (FNV-1a), used to switch on in fromJson()
  private static final int NAME = -1925595674;
  private static final int COUNT = 967958004;
  private static final int WEIGHT = 1352703673;
  private static final int RARITY = 1266615690;

  public JsonDemo$ItemJsonAdapter(Jsonb jsonb) {
    this.stringJsonAdapter = jsonb.adapter(String.class);
    this.pintJsonAdapter = jsonb.adapter(Integer.TYPE);
    this.pdoubleJsonAdapter = jsonb.adapter(Double.TYPE);
    this.rarityJsonAdapter = jsonb.adapter(Rarity.class);
    this.names = jsonb.properties("name", "count", "weight", "rarity");
  }

  @Override
  public void toJson(JsonWriter writer, Item _item) {
    writer.beginObject(names);
    writer.name(0);
    writer.value(_item.name());
    writer.name(1);
    writer.value(_item.count());
    writer.name(2);
    writer.value(_item.weight());
    writer.name(3);
    rarityJsonAdapter.toJson(writer, _item.rarity());
    writer.endObject();
  }

  @Override
  public Item fromJson(JsonReader reader) {
    // variables to read json values into, constructor params don't need _set$ flags
    String     _val$name = null;
    int        _val$count = 0;
    double     _val$weight = 0;
    Rarity     _val$rarity = null;

    // read json
    reader.beginObject();
    while (reader.hasNextField()) {
      final int fieldHash = reader.nextFieldHash(names);
      switch (fieldHash) {
        case NAME: 
          _val$name = reader.isNullValue() ? null : reader.readString();
          break;

        case COUNT: 
          _val$count = reader.readInt();
          break;

        case WEIGHT: 
          _val$weight = reader.readDouble();
          break;

        case RARITY: 
          _val$rarity = rarityJsonAdapter.fromJson(reader);
          break;

        default:
          reader.unmappedField(reader.lastFieldName());
          reader.skipValue();
      }
    }
    reader.endObject();

    // direct return
    return new Item(_val$name, _val$count, _val$weight, _val$rarity);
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
    builder.add("name", stringJsonAdapter, o -> ((Item) o).name());
    builder.add("count", pintJsonAdapter, o -> ((Item) o).count());
    builder.add("weight", pdoubleJsonAdapter, o -> ((Item) o).weight());
    builder.add("rarity", rarityJsonAdapter, o -> ((Item) o).rarity());
    builder.endObject();
  }
}

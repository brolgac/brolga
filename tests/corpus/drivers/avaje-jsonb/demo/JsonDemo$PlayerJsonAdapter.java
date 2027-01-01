package demo;

import demo.JsonDemo.Item;
import demo.JsonDemo.Player;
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
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

@Generated("io.avaje.jsonb.generator")
public final class JsonDemo$PlayerJsonAdapter implements JsonAdapter<Player>, ViewBuilderAware {

  // naming convention Match
  // id [long] name:id constructor
  // name [java.lang.String] name:name constructor
  // online [boolean] name:online constructor
  // items [java.util.List<demo.JsonDemo.Item>] name:items constructor
  // scores [java.util.Map<java.lang.String,java.lang.Integer>] name:scores constructor

  private final JsonAdapter<Long> plongJsonAdapter;
  private final JsonAdapter<String> stringJsonAdapter;
  private final JsonAdapter<Boolean> pbooleanJsonAdapter;
  private final JsonAdapter<List<Item>> listItemJsonAdapter;
  private final JsonAdapter<Map<String,Integer>> mapStringIntegerJsonAdapter;
  private final PropertyNames names;

  // hash of each json property name (FNV-1a), used to switch on in fromJson()
  private static final int ID = 926444256;
  private static final int NAME = -1925595674;
  private static final int ONLINE = -1888276342;
  private static final int ITEMS = 981021583;
  private static final int SCORES = -958326254;

  public JsonDemo$PlayerJsonAdapter(Jsonb jsonb) {
    this.plongJsonAdapter = jsonb.adapter(Long.TYPE);
    this.stringJsonAdapter = jsonb.adapter(String.class);
    this.pbooleanJsonAdapter = jsonb.adapter(Boolean.TYPE);
    this.listItemJsonAdapter = jsonb.adapter(Types.listOf(Item.class));
    this.mapStringIntegerJsonAdapter = jsonb.adapter(Types.newParameterizedType(Map.class, String.class, Integer.class));
    this.names = jsonb.properties("id", "name", "online", "items", "scores");
  }

  @Override
  public void toJson(JsonWriter writer, Player _player) {
    writer.beginObject(names);
    writer.name(0);
    writer.value(_player.id());
    writer.name(1);
    writer.value(_player.name());
    writer.name(2);
    writer.value(_player.online());
    writer.name(3);
    listItemJsonAdapter.toJson(writer, _player.items());
    writer.name(4);
    mapStringIntegerJsonAdapter.toJson(writer, _player.scores());
    writer.endObject();
  }

  @Override
  public Player fromJson(JsonReader reader) {
    // variables to read json values into, constructor params don't need _set$ flags
    long       _val$id = 0;
    String     _val$name = null;
    boolean    _val$online = false;
    List<Item> _val$items = null;
    Map<String,Integer> _val$scores = null;

    // read json
    reader.beginObject();
    while (reader.hasNextField()) {
      final int fieldHash = reader.nextFieldHash(names);
      switch (fieldHash) {
        case ID: 
          _val$id = reader.readLong();
          break;

        case NAME: 
          _val$name = reader.isNullValue() ? null : reader.readString();
          break;

        case ONLINE: 
          _val$online = reader.readBoolean();
          break;

        case ITEMS: 
          _val$items = listItemJsonAdapter.fromJson(reader);
          break;

        case SCORES: 
          _val$scores = mapStringIntegerJsonAdapter.fromJson(reader);
          break;

        default:
          reader.unmappedField(reader.lastFieldName());
          reader.skipValue();
      }
    }
    reader.endObject();

    // direct return
    return new Player(_val$id, _val$name, _val$online, _val$items, _val$scores);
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
    builder.add("id", plongJsonAdapter, o -> ((Player) o).id());
    builder.add("name", stringJsonAdapter, o -> ((Player) o).name());
    builder.add("online", pbooleanJsonAdapter, o -> ((Player) o).online());
    builder.add("items", listItemJsonAdapter, o -> ((Player) o).items());
    builder.add("scores", mapStringIntegerJsonAdapter, o -> ((Player) o).scores());
    builder.endObject();
  }
}

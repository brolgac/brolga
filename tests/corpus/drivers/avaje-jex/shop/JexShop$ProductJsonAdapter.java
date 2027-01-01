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
import java.util.List;
import java.util.function.UnaryOperator;
import shop.JexShop.Product;

@Generated("io.avaje.jsonb.generator")
public final class JexShop$ProductJsonAdapter implements JsonAdapter<Product>, ViewBuilderAware {

  // naming convention Match
  // id [long] name:id constructor
  // name [java.lang.String] name:name constructor
  // price [double] name:price constructor
  // tags [java.util.List<java.lang.String>] name:tags constructor

  private final JsonAdapter<Long> plongJsonAdapter;
  private final JsonAdapter<String> stringJsonAdapter;
  private final JsonAdapter<Double> pdoubleJsonAdapter;
  private final JsonAdapter<List<String>> listStringJsonAdapter;
  private final PropertyNames names;

  // hash of each json property name (FNV-1a), used to switch on in fromJson()
  private static final int ID = 926444256;
  private static final int NAME = -1925595674;
  private static final int PRICE = 189023530;
  private static final int TAGS = -199824480;

  public JexShop$ProductJsonAdapter(Jsonb jsonb) {
    this.plongJsonAdapter = jsonb.adapter(Long.TYPE);
    this.stringJsonAdapter = jsonb.adapter(String.class);
    this.pdoubleJsonAdapter = jsonb.adapter(Double.TYPE);
    this.listStringJsonAdapter = jsonb.adapter(Types.listOf(String.class));
    this.names = jsonb.properties("id", "name", "price", "tags");
  }

  @Override
  public void toJson(JsonWriter writer, Product _product) {
    writer.beginObject(names);
    writer.name(0);
    writer.value(_product.id());
    writer.name(1);
    writer.value(_product.name());
    writer.name(2);
    writer.value(_product.price());
    writer.name(3);
    listStringJsonAdapter.toJson(writer, _product.tags());
    writer.endObject();
  }

  @Override
  public Product fromJson(JsonReader reader) {
    // variables to read json values into, constructor params don't need _set$ flags
    long       _val$id = 0;
    String     _val$name = null;
    double     _val$price = 0;
    List<String> _val$tags = null;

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

        case PRICE: 
          _val$price = reader.readDouble();
          break;

        case TAGS: 
          _val$tags = listStringJsonAdapter.fromJson(reader);
          break;

        default:
          reader.unmappedField(reader.lastFieldName());
          reader.skipValue();
      }
    }
    reader.endObject();

    // direct return
    return new Product(_val$id, _val$name, _val$price, _val$tags);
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
    builder.add("id", plongJsonAdapter, o -> ((Product) o).id());
    builder.add("name", stringJsonAdapter, o -> ((Product) o).name());
    builder.add("price", pdoubleJsonAdapter, o -> ((Product) o).price());
    builder.add("tags", listStringJsonAdapter, o -> ((Product) o).tags());
    builder.endObject();
  }
}

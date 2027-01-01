package demo.jsonb;

import demo.JsonDemo;
import demo.JsonDemo$ItemJsonAdapter;
import demo.JsonDemo$PlayerJsonAdapter;
import io.avaje.jsonb.Jsonb;
import io.avaje.jsonb.spi.Generated;
import io.avaje.jsonb.spi.GeneratedComponent;
import io.avaje.jsonb.spi.MetaData;

@Generated("io.avaje.jsonb.generator")
@MetaData({JsonDemo$ItemJsonAdapter.class, JsonDemo$PlayerJsonAdapter.class})
public class GeneratedJsonComponent implements GeneratedComponent {

  @Override
  public void register(Jsonb.Builder builder) {
    builder.add(JsonDemo.Item.class, JsonDemo$ItemJsonAdapter::new);
    builder.add(JsonDemo.Player.class, JsonDemo$PlayerJsonAdapter::new);
  }
}

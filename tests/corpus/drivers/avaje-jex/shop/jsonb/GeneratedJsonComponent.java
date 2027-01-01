package shop.jsonb;

import io.avaje.jsonb.Jsonb;
import io.avaje.jsonb.spi.Generated;
import io.avaje.jsonb.spi.GeneratedComponent;
import io.avaje.jsonb.spi.MetaData;
import shop.JexShop;
import shop.JexShop$ProblemJsonAdapter;
import shop.JexShop$ProductJsonAdapter;

@Generated("io.avaje.jsonb.generator")
@MetaData({JexShop$ProductJsonAdapter.class, JexShop$ProblemJsonAdapter.class})
public class GeneratedJsonComponent implements GeneratedComponent {

  @Override
  public void register(Jsonb.Builder builder) {
    builder.add(JexShop.Product.class, JexShop$ProductJsonAdapter::new);
    builder.add(JexShop.Problem.class, JexShop$ProblemJsonAdapter::new);
  }
}

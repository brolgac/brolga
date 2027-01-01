package demo;

import io.avaje.inject.spi.Builder;
import io.avaje.inject.spi.Generated;
import java.util.List;

@SuppressWarnings("all")
@Generated("io.avaje.inject.generator")
public final class DiDemo$Service$DI  {

  public static void build(Builder builder) {
    if (builder.isBeanAbsent(DiDemo.Service.class)) {
      var bean = new DiDemo.Service(builder.list(DiDemo.Greeter.class), builder.get(String.class,"who"));
      var $bean = builder.register(bean);
      builder.addPostConstruct($bean::start);
      builder.addPreDestroy($bean::stop);
    }
  }

}

package demo;

import io.avaje.inject.spi.Builder;
import io.avaje.inject.spi.Generated;

@SuppressWarnings("all")
@Generated("io.avaje.inject.generator")
public final class DiDemo$Casual$DI  {

  public static void build(Builder builder) {
    if (builder.isBeanAbsent(DiDemo.Casual.class, DiDemo.Greeter.class)) {
      var bean = new DiDemo.Casual();
      builder.register(bean);
    }
  }

}

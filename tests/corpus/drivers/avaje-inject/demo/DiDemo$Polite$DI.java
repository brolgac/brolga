package demo;

import io.avaje.inject.spi.Builder;
import io.avaje.inject.spi.Generated;

@SuppressWarnings("all")
@Generated("io.avaje.inject.generator")
public final class DiDemo$Polite$DI  {

  public static void build(Builder builder) {
    if (builder.isBeanAbsent(DiDemo.Polite.class, DiDemo.Greeter.class)) {
      var bean = new DiDemo.Polite();
      builder.register(bean);
    }
  }

}

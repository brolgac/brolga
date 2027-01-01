package demo;

import io.avaje.inject.spi.Builder;
import io.avaje.inject.spi.Generated;

@SuppressWarnings("all")
@Generated("io.avaje.inject.generator")
public final class Settings$DI  {

  public static void build(Builder builder) {
    if (builder.isBeanAbsent(Settings.class)) {
      var bean = new Settings();
      builder.register(bean);
    }
  }

  /**
   * Create and register String via factory bean method Settings#who().
   */
  public static void build_who(Builder builder) {
    if (builder.isBeanAbsent("who", String.class)) {
      var factory = builder.get(Settings.class);
      var bean = factory.who();
      builder.register(bean);
    }
  }

}

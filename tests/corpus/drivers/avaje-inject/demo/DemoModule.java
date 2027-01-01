package demo;

import io.avaje.inject.BeanScope;
import io.avaje.inject.InjectModule;
import io.avaje.inject.spi.AvajeModule;
import io.avaje.inject.spi.Builder;
import io.avaje.inject.spi.DependencyMeta;
import io.avaje.inject.spi.Generated;
import io.avaje.inject.spi.GenericType;
import java.lang.reflect.Type;

/**
 * Avaje Inject module for Demo.
 * 
 * When using the Java module system, this generated class should be explicitly
 * registered in module-info via a <code>provides</code> clause like:
 * 
 * <pre>{@code
 * 
 *   module example {
 *     requires io.avaje.inject;
 *     
 *     provides io.avaje.inject.spi.InjectExtension with demo.DemoModule;
 *     
 *   }
 * 
 * }</pre>
 */
@Generated("io.avaje.inject.generator")
@InjectModule()
@SuppressWarnings("all")
public final class DemoModule implements AvajeModule {

  /**
   * Creates all the beans in order based on constructor dependencies.
   * The beans are registered into the builder along with callbacks for
   * field/method injection, and lifecycle support.
   */
  @Override
  public void build(Builder builder) {
    // create beans in order based on constructor dependencies
    // i.e. "provides" followed by "dependsOn"
    build_demo_DiDemo$Casual(builder);
    build_demo_DiDemo$Polite(builder);
    build_demo_Settings(builder);
    build_lang_String_who(builder);
    build_demo_DiDemo$Service(builder);
  }

  @Override
  public String[] providesBeans() {
    return new String[] {
      "demo.DiDemo.Casual",
      "demo.DiDemo.Greeter",
      "demo.DiDemo.Polite",
      "demo.DiDemo.Service",
      "java.lang.String",
    };
  }

  @Override
  public String[] softRequiresBeans() {
    return new String[] {
      "demo.DiDemo.Greeter",
    };
  }

  @Override
  public Class<?>[] classes() {
    return new Class<?>[] {
      demo.Settings.class,
      java.lang.String.class,
    };
  }

  @DependencyMeta(
      type = "demo.DiDemo$Casual",
      provides = {
        "demo.DiDemo.Greeter",
        "demo.DiDemo.Casual"
      })
  public static void build_demo_DiDemo$Casual(Builder builder) {
    DiDemo$Casual$DI.build(builder);
  }

  @DependencyMeta(
      type = "demo.DiDemo$Polite",
      provides = {
        "demo.DiDemo.Greeter",
        "demo.DiDemo.Polite"
      })
  public static void build_demo_DiDemo$Polite(Builder builder) {
    DiDemo$Polite$DI.build(builder);
  }

  @DependencyMeta(type = "demo.Settings")
  public static void build_demo_Settings(Builder builder) {
    Settings$DI.build(builder);
  }

  @DependencyMeta(
      type = "java.lang.String",
      name = "who",
      method = "demo.Settings$DI.build_who",
      provides = {"java.lang.String"},
      dependsOn = {"demo.Settings"})
  public static void build_lang_String_who(Builder builder) {
    Settings$DI.build_who(builder);
  }

  @DependencyMeta(
      type = "demo.DiDemo$Service",
      provides = {"demo.DiDemo.Service"},
      dependsOn = {
        "soft:demo.DiDemo.Greeter",
        "java.lang.String:who"
      })
  public static void build_demo_DiDemo$Service(Builder builder) {
    DiDemo$Service$DI.build(builder);
  }

}

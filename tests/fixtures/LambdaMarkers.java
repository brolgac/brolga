import java.util.function.Supplier;

/**
 * Lambdas whose target is an intersection type or that need bridge methods. javac creates them
 * with {@code LambdaMetafactory.altMetafactory}, which adds marker interfaces and extra
 * descriptors of the functional method. Serializable lambdas are in gaps/SerializableLambdas.
 */
public class LambdaMarkers {
    interface Marker {}

    interface Greeter {
        default String greet() {
            return "hello from " + (this instanceof Supplier<?> s ? s.get() : "nothing");
        }
    }

    interface ObjectSource {
        Object get();
    }

    interface StringSource {
        String get();
    }

    /** Inherits get() as both ()Object and ()String, so a lambda needs a bridge. */
    interface BothSources extends ObjectSource, StringSource {}

    interface Box<T> {
        T open(T value);
    }

    interface StringBox extends Box<String> {
        String open(String value);
    }

    static String describe(Object o) {
        return "Marker=" + (o instanceof Marker) + " Runnable=" + (o instanceof Runnable);
    }

    public static void main(String[] args) {
        Runnable plain = () -> {};
        Runnable marked = (Runnable & Marker) () -> {};
        System.out.println("plain: " + describe(plain));
        System.out.println("marked: " + describe(marked));

        Object m = marked;
        Marker asMarker = (Marker) m;
        System.out.println("cast to Marker: " + (asMarker == m));
        try {
            Marker x = (Marker) (Object) plain;
            System.out.println("plain cast to Marker: none");
        } catch (ClassCastException e) {
            System.out.println("plain cast to Marker: ClassCastException");
        }

        Supplier<String> named = (Supplier<String> & Greeter) () -> "supplier";
        Greeter greeter = (Greeter) named;
        System.out.println(greeter.greet() + " / " + named.get());

        BothSources sources = () -> "bridged";
        ObjectSource asObject = sources;
        StringSource asString = sources;
        System.out.println("as Object: " + asObject.get() + ", as String: " + asString.get());

        StringBox upper = String::toUpperCase;
        @SuppressWarnings({"unchecked", "rawtypes"})
        Box<Object> raw = (Box) upper;
        System.out.println("generic box: " + raw.open("quiet"));
        try {
            raw.open(42);
            System.out.println("box of Integer: none");
        } catch (ClassCastException e) {
            System.out.println("box of Integer: ClassCastException");
        }
    }
}

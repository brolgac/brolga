import java.io.Serializable;
import java.util.function.Supplier;

/**
 * Serializable lambdas implement Serializable, alone or with other markers. javac gives the
 * class a $deserializeLambda$ method that reads SerializedLambda; nothing calls it unless the
 * lambda is deserialized.
 */
public class SerializableLambdas {
    interface Marker {}

    static String describe(Object o) {
        return "Marker=" + (o instanceof Marker) + " Serializable=" + (o instanceof Serializable);
    }

    static Runnable serializable() {
        return (Runnable & Serializable) () -> {};
    }

    public static void main(String[] args) {
        Runnable serial = (Runnable & Serializable) () -> {};
        Runnable both = (Runnable & Marker & Serializable) () -> {};
        Runnable plain = () -> {};
        System.out.println("serial: " + describe(serial));
        System.out.println("both: " + describe(both));
        System.out.println("plain: " + describe(plain));

        Serializable asSerializable = (Serializable) (Object) serial;
        System.out.println("cast to Serializable: " + (asSerializable == serial));
        try {
            Serializable x = (Serializable) (Object) plain;
            System.out.println("plain cast to Serializable: none");
        } catch (ClassCastException e) {
            System.out.println("plain cast to Serializable: ClassCastException");
        }

        Supplier<Integer> supplier = (Supplier<Integer> & Serializable) () -> 7;
        System.out.println("supplier: " + supplier.get() + " " + (supplier instanceof Serializable));
        System.out.println("one object per site: " + (serializable() == serializable()));
    }
}

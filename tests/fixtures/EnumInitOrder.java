import java.util.EnumSet;

public class EnumInitOrder {
    enum Early { X;
        @SuppressWarnings({"rawtypes", "unchecked"})
        Early() {
            try {
                EnumSet.of((Enum) this, (Enum) null);
            } catch (RuntimeException e) {
                System.out.println("element " + e.getClass().getSimpleName());
            }
            try {
                EnumSet.of((Enum) this, (Enum[]) null);
            } catch (RuntimeException e) {
                System.out.println("array " + e.getClass().getSimpleName());
            }
        }
    }

    enum Other { Y }
    enum Cached { X;
        @SuppressWarnings({"rawtypes", "unchecked"})
        static void compare() {
            try {
                EnumSet.of((Enum) X, (Enum) Other.Y);
            } catch (ClassCastException e) {
                System.out.println("caught");
            }
        }
        static {
            compare();
            if (X != null) {
                throw new IllegalStateException();
            }
        }
    }

    public static void main(String[] args) {
        System.out.println(Early.X);
        try {
            System.out.println(Cached.X);
        } catch (Throwable e) {
            System.out.println(e.getClass().getSimpleName());
        }
        try {
            System.out.println(Cached.class.getEnumConstants()[0]);
        } catch (Throwable e) {
            System.out.println(e.getClass().getSimpleName());
        }
    }
}

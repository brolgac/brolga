// Native methods with no library to bind them. The JVM throws UnsatisfiedLinkError at each call;
// a compiled program has no way to load one.
import java.util.function.IntSupplier;

public class UnboundNatives {
    static native int s();

    native int m();

    private native int hidden();

    abstract static class Db {
        abstract int open();
    }

    static final class NativeDb extends Db {
        @Override
        native int open();
    }

    static final class JavaDb extends Db {
        @Override
        int open() {
            return 7;
        }
    }

    interface Reader {
        int read();
    }

    static final class NativeReader implements Reader {
        @Override
        public native int read();
    }

    static class Base {
        native int inherited();
    }

    static final class Derived extends Base {
        int viaSuper() {
            return super.inherited();
        }
    }

    static int use(Db db) {
        return db.open();
    }

    static int read(Reader reader) {
        return reader.read();
    }

    static int reference() {
        IntSupplier supplier = UnboundNatives::s;
        return supplier.getAsInt();
    }

    public static void main(String[] args) {
        System.out.println(s());
        System.out.println(new UnboundNatives().m());
        System.out.println(new UnboundNatives().hidden());
        System.out.println(use(new JavaDb()) + use(new NativeDb()));
        System.out.println(read(new NativeReader()));
        System.out.println(new Derived().viaSuper());
        System.out.println(reference());
    }
}

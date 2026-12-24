package java.lang.invoke;

/**
 * The lookup of method handles and {@code VarHandle}s. The compiler answers {@link #lookup} and a
 * lookup's {@code find} methods itself, so the bodies here run only for a use it
 * does not see.
 */
public class MethodHandles {
    private MethodHandles() {
    }

    public static Lookup lookup() {
        throw new UnsupportedOperationException("lookup() is answered where it is called");
    }

    /** What looks methods up, with the access of the class that asked for it. */
    public static final class Lookup {
        private final Class<?> lookupClass;

        private Lookup(Class<?> lookupClass) {
            this.lookupClass = lookupClass;
        }

        /** For the compiler: the lookup of a call of {@code lookup()} in {@code lookupClass}. */
        public static Lookup __jrtOf(Class<?> lookupClass) {
            return new Lookup(lookupClass);
        }

        public Class<?> lookupClass() {
            return lookupClass;
        }

        public MethodHandle findStatic(Class<?> refc, String name, MethodType type)
                throws NoSuchMethodException, IllegalAccessException {
            throw new UnsupportedOperationException("findStatic is answered where it is called");
        }

        public MethodHandle findVirtual(Class<?> refc, String name, MethodType type)
                throws NoSuchMethodException, IllegalAccessException {
            throw new UnsupportedOperationException("findVirtual is answered where it is called");
        }

        public VarHandle findVarHandle(Class<?> recv, String name, Class<?> type)
                throws NoSuchFieldException, IllegalAccessException {
            throw new UnsupportedOperationException("findVarHandle is answered where it is called");
        }

        public VarHandle findStaticVarHandle(Class<?> decl, String name, Class<?> type)
                throws NoSuchFieldException, IllegalAccessException {
            throw new UnsupportedOperationException("findStaticVarHandle is answered where it is called");
        }

        @Override
        public String toString() {
            return lookupClass.getName();
        }
    }
}

package java.lang.reflect;

/** See {@link Executable}. */
public final class Constructor<T> extends Executable {
    private Constructor(Class<T> declaring, String text, TypeVariable<?>[] parameters) {
        super(declaring, text, parameters);
    }

    /** For the signature table's reader, in another package. */
    public static <T> Constructor<T> __jrtOf(
            Class<T> declaring, String text, TypeVariable<?>[] parameters) {
        return new Constructor<>(declaring, text, parameters);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Class<T> getDeclaringClass() {
        return (Class<T>) super.getDeclaringClass();
    }

    @Override
    public TypeVariable<?>[] getTypeParameters() {
        return super.getTypeParameters();
    }

    /** There is one object for each, so identity is equality. */
    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public String toString() {
        return super.toString();
    }

    /** The declaring class's binary name, as a probe of the JVM shows. */
    @Override
    public String getName() {
        return getDeclaringClass().getName();
    }

    /** The documented hash code: the declaring class name's. */
    @Override
    public int hashCode() {
        return getName().hashCode();
    }
}

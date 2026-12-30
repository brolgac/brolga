package java.lang.reflect;

/** See {@link Executable}. */
public final class Method extends Executable {
    private final String name;

    private Method(Class<?> declaring, String name, String text, TypeVariable<?>[] parameters) {
        super(declaring, text, parameters);
        this.name = name;
    }

    /** For the signature table's reader, in another package. */
    public static Method __jrtOf(
            Class<?> declaring, String name, String text, TypeVariable<?>[] parameters) {
        return new Method(declaring, name, text, parameters);
    }

    @Override
    public Class<?> getDeclaringClass() {
        return super.getDeclaringClass();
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

    @Override
    public String getName() {
        return name;
    }

    /** The documented formula. */
    @Override
    public int hashCode() {
        return getDeclaringClass().getName().hashCode() ^ name.hashCode();
    }
}

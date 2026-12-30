package java.lang.reflect;

/**
 * A method or constructor that declares a type variable, which is how a program comes by one:
 * {@code TypeVariable.getGenericDeclaration}. It answers for its name, its class and its type
 * parameters, and cannot be called.
 *
 * <p>There is one object for each method or constructor, so equal ones are identical.
 */
public abstract class Executable extends AccessibleObject implements Member, GenericDeclaration {
    private final Class<?> declaring;
    private final String text;
    private final TypeVariable<?>[] parameters;

    Executable(Class<?> declaring, String text, TypeVariable<?>[] parameters) {
        this.declaring = declaring;
        this.text = text;
        this.parameters = parameters;
    }

    @Override
    public abstract String getName();

    @Override
    public Class<?> getDeclaringClass() {
        return declaring;
    }

    @Override
    public TypeVariable<?>[] getTypeParameters() {
        return parameters.clone();
    }

    /** The documented form, which the compiler writes from the class file. */
    @Override
    public String toString() {
        return text;
    }
}

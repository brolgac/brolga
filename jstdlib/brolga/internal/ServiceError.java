package brolga.internal;

import java.util.ServiceConfigurationError;

/**
 * A service file entry the JVM rejects, found by the compiler. {@code ServiceLoader} throws the
 * error where the JVM throws it: lookup errors when the entry is reached, the others when the
 * provider is instantiated.
 */
public final class ServiceError {
    /** No class has the provider's name. */
    public static final int NOT_FOUND = 0;
    /** The provider class does not implement the service. */
    public static final int NOT_SUBTYPE = 1;
    /** The provider class has no public no-arg constructor. */
    public static final int NO_CONSTRUCTOR = 2;
    /** The provider class is not public; it fails when instantiated. */
    public static final int INACCESSIBLE = 3;
    /** The provider class is abstract; it fails when instantiated. */
    public static final int ABSTRACT = 4;
    /** The service file breaks the file format, so none of its entries is used. */
    public static final int MALFORMED = 5;

    private final int kind;
    private final String detail;
    private final Class<?> type;

    /**
     * {@code detail} is the provider's binary name, or for {@link #MALFORMED} the file, line and
     * reason. {@code type} is the provider class for {@link #INACCESSIBLE} and {@link #ABSTRACT},
     * and null for the others.
     */
    public ServiceError(int kind, String detail, Class<?> type) {
        this.kind = kind;
        this.detail = detail;
        this.type = type;
    }

    /** Whether the provider is found, and fails only when instantiated. */
    public boolean failsAtInstantiation() {
        return type != null;
    }

    public Class<?> type() {
        return type;
    }

    /** The error {@code ServiceLoader} throws for this entry of {@code service}. */
    public ServiceConfigurationError error(Class<?> service) {
        String prefix = service.getName() + ": ";
        return switch (kind) {
            case NOT_FOUND -> new ServiceConfigurationError(prefix + "Provider " + detail + " not found");
            case NOT_SUBTYPE -> new ServiceConfigurationError(prefix + detail + " not a subtype");
            case NO_CONSTRUCTOR -> new ServiceConfigurationError(
                    prefix + detail + " Unable to get public no-arg constructor",
                    new NoSuchMethodException(detail + ".<init>()"));
            case INACCESSIBLE -> new ServiceConfigurationError(
                    prefix + "Provider " + detail + " could not be instantiated",
                    new IllegalAccessException("class java.util.ServiceLoader$ProviderImpl (in module java.base) "
                            + "cannot access a member of class " + detail + " with modifiers \"public\""));
            case ABSTRACT -> new ServiceConfigurationError(
                    prefix + "Provider " + detail + " could not be instantiated", new InstantiationException());
            case MALFORMED -> new ServiceConfigurationError(prefix + detail);
            default -> throw new AssertionError("service error kind " + kind);
        };
    }
}

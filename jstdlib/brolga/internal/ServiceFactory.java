package brolga.internal;

/**
 * One service provider the compiler found on the class path. The compiler generates an
 * implementation per provider, whose {@code create} runs the provider's public no-arg
 * constructor.
 */
public interface ServiceFactory {
    Object create();

    Class<?> type();
}

package brolga.internal;

/** The factory of a bundle class, which can initialize the class before it constructs it. */
public interface BundleFactory extends ServiceFactory {
    void initialize();
}

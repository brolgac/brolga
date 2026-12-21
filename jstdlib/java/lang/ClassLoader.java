package java.lang;

import java.io.InputStream;
import brolga.internal.Resources;

/**
 * Loads nothing at run time: every class is compiled in. What remains is the resource lookup,
 * over the class path resources embedded in the binary.
 */
public abstract class ClassLoader {
    protected ClassLoader() {
    }

    /** The resource named exactly {@code name}, or null. A leading {@code /} finds nothing. */
    public InputStream getResourceAsStream(String name) {
        return Resources.open(name);
    }

    public static ClassLoader getSystemClassLoader() {
        return Resources.systemClassLoader();
    }

    public static InputStream getSystemResourceAsStream(String name) {
        return Resources.open(name);
    }
}

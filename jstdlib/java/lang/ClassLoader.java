package java.lang;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.util.Collections;
import java.util.Enumeration;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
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

    /** The embedded resource's address, or else what {@link #findResource} gives. */
    public URL getResource(String name) {
        URL found = Resources.url(name);
        return found != null ? found : findResource(name);
    }

    /**
     * The embedded resources' addresses, then what {@link #findResources} gives, which is taken
     * from it one element at a time.
     */
    public Enumeration<URL> getResources(String name) throws IOException {
        Enumeration<URL> embedded = Resources.urls(name);
        Enumeration<URL> own = findResources(name);
        return new Enumeration<>() {
            @Override
            public boolean hasMoreElements() {
                return embedded.hasMoreElements() || own.hasMoreElements();
            }

            @Override
            public URL nextElement() {
                if (embedded.hasMoreElements()) {
                    return embedded.nextElement();
                }
                if (own.hasMoreElements()) {
                    return own.nextElement();
                }
                throw new NoSuchElementException();
            }
        };
    }

    /** What {@link #getResources} finds, asked for when the stream is evaluated. */
    public Stream<URL> resources(String name) {
        Objects.requireNonNull(name);
        // As on a JVM (fixture ResourceUrls).
        int flags = Spliterator.NONNULL | Spliterator.IMMUTABLE;
        return StreamSupport.stream(() -> {
            try {
                return Spliterators.spliteratorUnknownSize(getResources(name).asIterator(), flags);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, flags, false);
    }

    protected URL findResource(String name) {
        return null;
    }

    protected Enumeration<URL> findResources(String name) throws IOException {
        return Collections.emptyEnumeration();
    }

    public static URL getSystemResource(String name) {
        return getSystemClassLoader().getResource(name);
    }

    public static Enumeration<URL> getSystemResources(String name) throws IOException {
        return getSystemClassLoader().getResources(name);
    }

    public static ClassLoader getSystemClassLoader() {
        return Resources.systemClassLoader();
    }

    public static InputStream getSystemResourceAsStream(String name) {
        return Resources.open(name);
    }
}

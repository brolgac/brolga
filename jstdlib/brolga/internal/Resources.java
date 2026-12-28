package brolga.internal;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;

/**
 * Class path resources embedded in the binary, their {@code resource:} addresses, and the static
 * methods that implement {@code Class.getResource}, {@code getResourceAsStream} and
 * {@code getClassLoader}.
 */
public final class Resources {
    private static ClassLoader system;

    private Resources() {
    }

    private static native int find(byte[] name);

    private static native int size(int index);

    private static native void copy(int index, byte[] out);

    /** The embedded resource with this exact name, or null. */
    public static InputStream open(String name) {
        int index = find(Objects.requireNonNull(name).getBytes(StandardCharsets.UTF_8));
        if (index < 0) {
            return null;
        }
        byte[] bytes = new byte[size(index)];
        copy(index, bytes);
        return stream(bytes);
    }

    /**
     * The stream of a resource's bytes: what the JVM gives for one in a folder, which refuses
     * reads once closed (fixture {@code ResourceStreams}).
     */
    @Inline
    public static InputStream stream(byte[] bytes) {
        return new BufferedInputStream(new ByteArrayInputStream(bytes));
    }

    /**
     * The bytes of the file {@code name} of class path entry {@code entry}, or of the first file
     * of the name where {@code entry} is null; null when it is not embedded. A table key with an
     * entry number follows the name with the byte 0xFF, which UTF-8 never holds.
     */
    public static byte[] bytes(String name, String entry) {
        byte[] key = name.getBytes(StandardCharsets.UTF_8);
        if (entry != null) {
            byte[] number = entry.getBytes(StandardCharsets.UTF_8);
            int end = key.length;
            key = Arrays.copyOf(key, end + 1 + number.length);
            key[end] = (byte) 0xFF;
            System.arraycopy(number, 0, key, end + 1, number.length);
        }
        int index = find(key);
        if (index < 0) {
            return null;
        }
        byte[] bytes = new byte[size(index)];
        copy(index, bytes);
        return bytes;
    }

    /** The address of the first file named {@code name}, or null. */
    public static URL url(String name) {
        return find(Objects.requireNonNull(name).getBytes(StandardCharsets.UTF_8)) < 0
                ? null : address(null, name);
    }

    /** The addresses of every file named {@code name}, in class path order. */
    public static Enumeration<URL> urls(String name) {
        List<URL> found = new ArrayList<>();
        URL first = url(name);
        if (first != null) {
            found.add(first);
            // Under the empty entry number: the entries of the later files, four bytes each.
            byte[] later = bytes(name, "");
            for (int i = 0; later != null && i < later.length; i += 4) {
                int entry = later[i] & 0xFF | (later[i + 1] & 0xFF) << 8
                        | (later[i + 2] & 0xFF) << 16 | (later[i + 3] & 0xFF) << 24;
                found.add(address(Integer.toString(entry), name));
            }
        }
        return Collections.enumeration(found);
    }

    /**
     * The path holds the name's UTF-8 bytes, escaped in lower case except for those the JVM
     * leaves plain in the address of a jar's entry (tests/probes/ResourceAddressCharacters.java).
     */
    private static URL address(String entry, String name) {
        StringBuilder path = new StringBuilder("/");
        for (byte b : name.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xFF);
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || "!$&'()*+,-./:@_~".indexOf(c) >= 0) {
                path.append(c);
            } else {
                path.append('%').append(Character.forDigit(c >> 4, 16))
                        .append(Character.forDigit(c & 0xF, 16));
            }
        }
        return URL.__jrtResource(entry, path.toString());
    }

    /**
     * {@code cls.getResource(name)}, naming the file as {@link #getResourceAsStream} does. The two
     * share no helper, so that a program that only reads streams has the code it had.
     */
    public static URL getResource(Class<?> cls, String name) {
        Objects.requireNonNull(name);
        Class<?> base = cls;
        while (base.getComponentType() != null) {
            base = base.getComponentType();
        }
        if (name.startsWith("/")) {
            name = name.substring(1);
        } else {
            String className = base.getName();
            int dot = className.lastIndexOf('.');
            if (dot >= 0) {
                name = className.substring(0, dot).replace('.', '/') + "/" + name;
            }
        }
        return bootstrap(base) ? null : url(name);
    }

    /** The class path's loader, which every class outside {@code java.*} reports. */
    public static ClassLoader systemClassLoader() {
        if (system == null) {
            system = new ClassLoader() {
            };
        }
        return system;
    }

    private static boolean bootstrap(Class<?> cls) {
        return cls.isPrimitive() || cls.getName().startsWith("java.");
    }

    /** {@code cls.getClassLoader()}: null for the classes the JVM's bootstrap loader defines. */
    public static ClassLoader getClassLoader(Class<?> cls) {
        Class<?> base = cls;
        while (base.getComponentType() != null) {
            base = base.getComponentType();
        }
        return bootstrap(base) ? null : systemClassLoader();
    }

    /**
     * {@code cls.getResourceAsStream(name)}: a name starting with {@code /} is absolute, any
     * other is relative to the class's package. Classes of {@code java.*} see no class path
     * resource, as on the JVM.
     */
    public static InputStream getResourceAsStream(Class<?> cls, String name) {
        Objects.requireNonNull(name);
        Class<?> base = cls;
        while (base.getComponentType() != null) {
            base = base.getComponentType();
        }
        if (name.startsWith("/")) {
            name = name.substring(1);
        } else {
            String className = base.getName();
            int dot = className.lastIndexOf('.');
            if (dot >= 0) {
                name = className.substring(0, dot).replace('.', '/') + "/" + name;
            }
        }
        return bootstrap(base) ? null : open(name);
    }
}

package brolga.internal;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Objects;

/** The shared libraries of C that a program opens while it runs, and the symbols in them. */
public final class NativeLibraries {
    /**
     * The libraries {@code System.load} and {@code loadLibrary} opened, in that order. It is made
     * on first use: a static initializer here would reorder the startup of programs that load
     * nothing.
     */
    private static ArrayList<Long> loaded;

    /** The longest name {@code mapLibraryName} takes. */
    private static final int LONGEST_NAME = 240;

    /** What {@code system} answers. */
    static final int LINUX = 0;
    static final int MACOS = 1;
    static final int WINDOWS = 2;

    private NativeLibraries() {
    }

    private static ArrayList<Long> loaded() {
        if (loaded == null) {
            loaded = new ArrayList<>();
        }
        return loaded;
    }

    private static native long open(byte[] path);

    public static native void close(long library);

    private static native long find(long library, byte[] symbol);

    private static native long findStandard(byte[] symbol);

    private static native int lastError(byte[] buffer);

    private static native int canonical(byte[] path, byte[] buffer);

    private static native int searchPath(byte[] buffer);

    /** The system the program was built for. */
    private static native int system();

    /** {@code text} as C reads a string, or null when C cannot: it holds a NUL. */
    private static byte[] cString(String text) {
        if (text.indexOf('\0') >= 0) {
            return null;
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        byte[] terminated = new byte[bytes.length + 1];
        System.arraycopy(bytes, 0, terminated, 0, bytes.length);
        return terminated;
    }

    /** Opens a library by name or path, or returns 0. */
    public static long tryOpen(String path) {
        byte[] name = cString(path);
        return name == null ? 0 : open(name);
    }

    /** The address of {@code name} in {@code library}, or 0. */
    public static long symbol(long library, String name) {
        byte[] symbol = cString(name);
        return symbol == null || symbol.length == 1 ? 0 : find(library, symbol);
    }

    /** The address of {@code name} in the C library and its mathematics library, or 0. */
    public static long standardSymbol(String name) {
        byte[] symbol = cString(Objects.requireNonNull(name));
        return symbol == null || symbol.length == 1 ? 0 : findStandard(symbol);
    }

    public static long loadedSymbol(String name) {
        Objects.requireNonNull(name);
        for (long library : loaded()) {
            long address = symbol(library, name);
            if (address != 0) {
                return address;
            }
        }
        return 0;
    }

    public static String mapName(String name) {
        return mapName(name, system());
    }

    static String mapName(String name, int system) {
        if (Objects.requireNonNull(name).length() > LONGEST_NAME) {
            throw new IllegalArgumentException("name too long");
        }
        return switch (system) {
            case WINDOWS -> name + ".dll";
            case MACOS -> "lib" + name + ".dylib";
            default -> "lib" + name + ".so";
        };
    }

    /**
     * Whether {@code path} is absolute. Windows also takes a path that starts with two
     * backslashes, as a network share's does, or with a drive's root.
     */
    static boolean isAbsolute(String path, int system) {
        return path.startsWith("/")
                || system == WINDOWS && (path.startsWith("\\\\") || startsWithDriveRoot(path, 0));
    }

    /** Whether {@code text} has a drive's letter and colon at {@code at}, as {@code C:}. */
    private static boolean startsWithDrive(String text, int at) {
        if (at + 1 >= text.length() || text.charAt(at + 1) != ':') {
            return false;
        }
        int letter = text.charAt(at) | 0x20;
        return letter >= 'a' && letter <= 'z';
    }

    /** Whether {@code text} has a drive and a separator at {@code at}, as {@code C:\\}. */
    private static boolean startsWithDriveRoot(String text, int at) {
        if (at + 2 >= text.length() || !startsWithDrive(text, at)) {
            return false;
        }
        char separator = text.charAt(at + 2);
        return separator == '\\' || separator == '/';
    }

    static boolean holdsSeparator(String name, int system) {
        return name.indexOf('/') >= 0 || system == WINDOWS && name.indexOf('\\') >= 0;
    }

    /**
     * The folders in {@code list}, where an empty entry is the current folder. A colon separates
     * them. On Windows a semicolon does in a list that has one, and otherwise the colon of a drive
     * that starts an entry does not.
     */
    static ArrayList<String> folders(String list, int system) {
        char separator = system == WINDOWS && list.indexOf(';') >= 0 ? ';' : ':';
        var folders = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= list.length(); i++) {
            if (i == list.length() || list.charAt(i) == separator
                    && !(system == WINDOWS && i == start + 1 && startsWithDriveRoot(list, start))) {
                folders.add(i == start ? "." : list.substring(start, i));
                start = i + 1;
            }
        }
        return folders;
    }

    /**
     * The path of {@code file} in {@code folder}. Windows reads two separators at the start as a
     * network share's, a drive with none after it as the drive's current folder, and no {@code /}
     * in a path that starts with {@code \\?\}.
     */
    static String inFolder(String folder, String file, int system) {
        boolean windows = system == WINDOWS;
        if (folder.endsWith("/") || windows
                && (folder.endsWith("\\") || folder.length() == 2 && startsWithDrive(folder, 0))) {
            return folder + file;
        }
        return folder + (windows && folder.startsWith("\\\\") ? "\\" : "/") + file;
    }

    public static void load(String filename) {
        if (!isAbsolute(Objects.requireNonNull(filename), system())) {
            throw new UnsatisfiedLinkError("Expecting an absolute path of the library: " + filename);
        }
        String file = canonical(filename);
        if (file == null) {
            throw new UnsatisfiedLinkError("Can't load library: " + filename);
        }
        keep(file);
    }

    public static void loadLibrary(String name) {
        int system = system();
        if (holdsSeparator(Objects.requireNonNull(name), system)) {
            throw new UnsatisfiedLinkError("Directory separator should not appear in library name: " + name);
        }
        String searched = searchPath();
        String file = mapName(name, system);
        for (String folder : folders(searched, system)) {
            String found = canonical(inFolder(folder, file, system));
            if (found != null) {
                keep(found);
                return;
            }
        }
        throw new UnsatisfiedLinkError("no " + name + " in java.library.path: " + searched);
    }

    /** Opens the file at {@code path} for good. */
    private static void keep(String path) {
        long library = tryOpen(path);
        if (library == 0) {
            byte[] message = new byte[1024];
            int length = lastError(message);
            throw new UnsatisfiedLinkError(path + ": " + new String(message, 0, length, StandardCharsets.UTF_8));
        }
        if (!loaded().contains(library)) {
            loaded().add(library);
        }
    }

    /** The absolute path of the file {@code path} names, with no links in it, or null if none. */
    private static String canonical(String path) {
        byte[] name = cString(path);
        if (name == null) {
            return null;
        }
        byte[] resolved = new byte[4096];
        int length = canonical(name, resolved);
        return length < 0 ? null : new String(resolved, 0, length, StandardCharsets.UTF_8);
    }

    /** The folders {@code loadLibrary} looks in: what a JVM calls {@code java.library.path}. */
    private static String searchPath() {
        byte[] buffer = new byte[1024];
        int length = searchPath(buffer);
        if (length > buffer.length) {
            buffer = new byte[length];
            length = searchPath(buffer);
        }
        return new String(buffer, 0, length, StandardCharsets.UTF_8);
    }
}

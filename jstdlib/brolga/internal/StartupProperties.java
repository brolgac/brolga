package brolga.internal;

/**
 * The properties a program started with whose later changes the library ignores, as the JDK
 * ignores them: the default charset's name, the temporary folder, and the date that
 * {@code Properties.store} writes in place of the current one.
 */
public final class StartupProperties {
    private static String fileEncoding;
    private static String temporaryDirectory;
    private static String propertiesDate;

    private StartupProperties() {
    }

    /** Records the values. {@code System} calls this before a program can reach its properties. */
    public static void set(String encoding, String temporary, String date) {
        fileEncoding = encoding;
        temporaryDirectory = temporary;
        propertiesDate = date;
    }

    public static String fileEncoding() {
        if (fileEncoding == null) {
            System.getProperties();
        }
        return fileEncoding;
    }

    public static String temporaryDirectory() {
        if (temporaryDirectory == null) {
            System.getProperties();
        }
        return temporaryDirectory;
    }

    /** {@code java.properties.date}, or null when it is absent or empty. */
    public static String propertiesDate() {
        if (fileEncoding == null) {
            System.getProperties();
        }
        return propertiesDate;
    }
}

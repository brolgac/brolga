package brolga.internal;

/**
 * The folder the program started in, which relative paths resolve against. It does not follow the
 * {@code user.dir} property when a program changes it. A {@code -Duser.dir} option can name a
 * folder other than the working directory. {@code java.nio.file} then resolves relative paths
 * against it, while the system calls behind {@code java.io} still use the working directory.
 */
public final class StartDirectory {
    private static String path;
    private static boolean redirected;

    private StartDirectory() {
    }

    /**
     * Records the folder, and whether it is not the working directory. {@code System} calls this
     * before a program can reach its properties.
     */
    public static void set(String directory, boolean differsFromWorkingDirectory) {
        path = directory;
        redirected = differsFromWorkingDirectory;
    }

    /** Whether the folder is not the working directory. */
    public static boolean redirected() {
        path();
        return redirected;
    }

    public static String path() {
        if (path == null) {
            System.getProperties();
        }
        return path;
    }
}

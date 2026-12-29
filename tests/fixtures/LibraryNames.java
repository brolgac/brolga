// How a library's name maps to a file, and the calls that refuse a name or a path.
public class LibraryNames {
    interface Action { Object run(); }

    static void t(String name, Action action) {
        try {
            System.out.println(name + " = " + action.run());
        } catch (NullPointerException e) {
            System.out.println(name + " ! NullPointerException");
        } catch (IllegalArgumentException | UnsatisfiedLinkError e) {
            System.out.println(name + " ! " + e.getClass().getSimpleName() + ": " + shown(e.getMessage()));
        }
    }

    /** The message without the folders it lists, which differ between builds of a JVM. */
    static String shown(String message) {
        int folders = message.indexOf(" in java.library.path: ");
        return folders < 0 ? message : message.substring(0, folders);
    }

    static void v(String name, Runnable action) {
        t(name, () -> { action.run(); return "ok"; });
    }

    public static void main(String[] args) {
        for (String name : new String[] {"probe", "", "a b", "probe.dll", "libprobe", "a/b", "a\\b", "é"}) {
            t("map <" + name + ">", () -> System.mapLibraryName(name));
        }
        t("map null", () -> System.mapLibraryName(null));
        t("map longest", () -> System.mapLibraryName("x".repeat(240)).length());
        t("map too long", () -> System.mapLibraryName("x".repeat(241)));

        v("library missing", () -> System.loadLibrary("no_such_library"));
        v("library null", () -> System.loadLibrary(null));
        v("library with a slash", () -> System.loadLibrary("a/b"));
        v("library with a backslash", () -> System.loadLibrary("a\\b"));

        v("load null", () -> System.load(null));
        for (String path : new String[] {"", "probe.dll", "C:probe.dll", "\\libs\\probe.dll",
                "/no/such/probe.dll", "C:\\no\\such\\probe.dll", "C:/no/such/probe.dll",
                "\\\\host.invalid\\share\\probe.dll"}) {
            v("load <" + path + ">", () -> System.load(path));
        }
    }
}

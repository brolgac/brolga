package brolga.internal;

import java.util.List;

/** How each system reads a library's name, a path to one, a list of folders and a folder in it. */
public class NativeLibraryRules {
    private static final int LINUX = NativeLibraries.LINUX;
    private static final int MACOS = NativeLibraries.MACOS;
    private static final int WINDOWS = NativeLibraries.WINDOWS;
    private static final int[] UNIX = {LINUX, MACOS};

    private static int checked;

    private static void check(String what, Object actual, Object expected) {
        checked++;
        if (!actual.equals(expected)) {
            System.out.println(what + ": " + actual + ", not " + expected);
        }
    }

    public static void main(String[] args) {
        check("name", NativeLibraries.mapName("probe", LINUX), "libprobe.so");
        check("name", NativeLibraries.mapName("probe", MACOS), "libprobe.dylib");
        check("name", NativeLibraries.mapName("probe", WINDOWS), "probe.dll");
        check("name", NativeLibraries.mapName("libprobe", WINDOWS), "libprobe.dll");

        // Absolute everywhere.
        path("/", true, true);
        path("/c/libs/probe.dll", true, true);
        path("//host/share/probe.dll", true, true);
        // Absolute on Windows only.
        path("C:\\libs\\probe.dll", false, true);
        path("C:/libs/probe.dll", false, true);
        path("z:\\probe.dll", false, true);
        path("C:\\", false, true);
        path("\\\\host\\share\\probe.dll", false, true);
        path("\\\\?\\C:\\probe.dll", false, true);
        // Absolute nowhere.
        path("", false, false);
        path("probe.dll", false, false);
        path("libs/probe.dll", false, false);
        path("C:", false, false);
        path("C:probe.dll", false, false);
        path("\\libs\\probe.dll", false, false);
        path("\\", false, false);
        path("1:\\probe.dll", false, false);
        path("é:\\probe.dll", false, false);
        path("CC:\\probe.dll", false, false);

        separator("probe", false, false);
        separator("", false, false);
        separator("C:probe", false, false);
        separator("a/b", true, true);
        separator("/", true, true);
        separator("a\\b", false, true);
        separator("\\", false, true);

        // One entry, and several.
        same("/libs", "/libs");
        same("/libs:/more", "/libs", "/more");
        same("a:b", "a", "b");
        same("a:b:c", "a", "b", "c");
        // Empty entries at the start, in the middle and at the end.
        same("", ".");
        same(":", ".", ".");
        same(":a", ".", "a");
        same("a:", "a", ".");
        same("a::b", "a", ".", "b");
        same("::a::", ".", ".", "a", ".", ".");
        // A drive letter alone.
        same("C", "C");
        same("C:", "C", ".");
        same(".:C:", ".", "C", ".");

        // Drives, where only Windows keeps the colon.
        differs("C:\\libs", List.of("C", "\\libs"), "C:\\libs");
        differs("C:/libs", List.of("C", "/libs"), "C:/libs");
        differs("c:\\", List.of("c", "\\"), "c:\\");
        differs("C:\\a:D:/b", List.of("C", "\\a", "D", "/b"), "C:\\a", "D:/b");
        differs(".:C:\\libs:", List.of(".", "C", "\\libs", "."), ".", "C:\\libs", ".");
        differs(":C:\\a", List.of(".", "C", "\\a"), ".", "C:\\a");
        differs("a:/b", List.of("a", "/b"), "a:/b");
        // Not at the start of an entry, or with no separator after it: the colon separates.
        same("/x/C:/y", "/x/C", "/y");
        same("ab:/y", "ab", "/y");
        same("C:libs", "C", "libs");
        same("1:/y", "1", "/y");

        // Semicolons, which separate only on Windows, and then alone.
        differs("C:\\libs;D:\\more", List.of("C", "\\libs;D", "\\more"), "C:\\libs", "D:\\more");
        differs("a;b", List.of("a;b"), "a", "b");
        differs(";", List.of(";"), ".", ".");
        differs(";a;;b;", List.of(";a;;b;"), ".", "a", ".", "b", ".");
        differs("C:;D:", List.of("C", ";D", "."), "C:", "D:");
        differs("a:b;c", List.of("a", "b;c"), "a:b", "c");

        // UNC paths.
        differs("\\\\host\\share", List.of("\\\\host\\share"), "\\\\host\\share");
        differs("\\\\host\\share;C:\\a", List.of("\\\\host\\share;C", "\\a"),
                "\\\\host\\share", "C:\\a");
        differs("\\\\host\\share:C:\\a", List.of("\\\\host\\share", "C", "\\a"),
                "\\\\host\\share", "C:\\a");
        same("/unc/host/share:/c/a", "/unc/host/share", "/c/a");

        // A root and a drive's root, in both spellings.
        join("/", "/probe.dll", "/probe.dll");
        join("\\", "\\/probe.dll", "\\probe.dll");
        join("C:\\", "C:\\/probe.dll", "C:\\probe.dll");
        join("C:/", "C:/probe.dll", "C:/probe.dll");
        // A bare drive, and a folder on one.
        join("C:", "C:/probe.dll", "C:probe.dll");
        join("C:\\libs", "C:\\libs/probe.dll", "C:\\libs/probe.dll");
        // Network shares.
        join("\\\\host\\share", "\\\\host\\share/probe.dll", "\\\\host\\share\\probe.dll");
        join("\\\\host\\share\\", "\\\\host\\share\\/probe.dll", "\\\\host\\share\\probe.dll");
        join("//host/share", "//host/share/probe.dll", "//host/share/probe.dll");
        join("//host/share/", "//host/share/probe.dll", "//host/share/probe.dll");
        join("\\\\?\\C:\\libs", "\\\\?\\C:\\libs/probe.dll", "\\\\?\\C:\\libs\\probe.dll");
        // The current folder, and relative ones.
        join(".", "./probe.dll", "./probe.dll");
        join("libs", "libs/probe.dll", "libs/probe.dll");
        join("libs/", "libs/probe.dll", "libs/probe.dll");
        join("libs\\", "libs\\/probe.dll", "libs\\probe.dll");
        // Folders as Linux and macOS have them.
        join("/usr/lib", "/usr/lib/probe.dll", "/usr/lib/probe.dll");

        System.out.println("checked " + checked);
    }

    private static void path(String path, boolean unix, boolean windows) {
        for (int system : UNIX) {
            check("absolute <" + path + "> " + system, NativeLibraries.isAbsolute(path, system), unix);
        }
        check("absolute <" + path + "> on Windows", NativeLibraries.isAbsolute(path, WINDOWS), windows);
    }

    private static void join(String folder, String unix, String windows) {
        for (int system : UNIX) {
            check("in <" + folder + "> " + system, NativeLibraries.inFolder(folder, "probe.dll", system), unix);
        }
        check("in <" + folder + "> on Windows", NativeLibraries.inFolder(folder, "probe.dll", WINDOWS), windows);
    }

    private static void separator(String name, boolean unix, boolean windows) {
        for (int system : UNIX) {
            check("separator <" + name + "> " + system, NativeLibraries.holdsSeparator(name, system), unix);
        }
        check("separator <" + name + "> on Windows", NativeLibraries.holdsSeparator(name, WINDOWS), windows);
    }

    /** A list every system reads the same way. */
    private static void same(String list, String... folders) {
        differs(list, List.of(folders), folders);
    }

    private static void differs(String list, List<String> unix, String... windows) {
        for (int system : UNIX) {
            check("folders <" + list + "> " + system, NativeLibraries.folders(list, system), unix);
        }
        check("folders <" + list + "> on Windows", NativeLibraries.folders(list, WINDOWS), List.of(windows));
    }
}

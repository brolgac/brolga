import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * File.getCanonicalPath, Path.toRealPath with and without NOFOLLOW_LINKS, and File.renameTo, on
 * existing paths, missing ones, and paths through symbolic links that dangle or loop. Runs in a
 * scratch directory that holds `real` (with `sub` and `f.txt`), links `ln` and `ln2` to it,
 * `ln3` to `real/sub`, `up` to `real/sub/..`, `abs` to `real` by absolute path, `real/sub/up` to
 * `../..`, the dangling `dangling` and `tonowhere`, the loops `loop1`, `loop2` and `self`, and
 * `noexec` (mode 000).
 */
public class FilePathResolution {
    interface Action {
        Object run() throws Exception;
    }

    static String here;

    static String fix(String text) {
        return text.replace(here, "<cwd>").replace(System.getProperty("user.dir"), "<cwd>");
    }

    static void t(String label, Action action) {
        try {
            System.out.println(label + " -> " + fix(String.valueOf(action.run())));
        } catch (NullPointerException e) {
            System.out.println(label + " !! NullPointerException");
        } catch (Exception e) {
            System.out.println(label + " !! " + e.getClass().getName() + ": " + fix(String.valueOf(e.getMessage())));
        }
    }

    public static void main(String[] args) throws Exception {
        here = new File(".").getCanonicalPath();
        String[] paths = {
            "ln/f.txt", "ln/../real/f.txt", "real/./sub/../f.txt", "real/nonexist/a/../b", "dangling",
            "dangling/y/../z", "loop1", "loop1/x", "real/f.txt/x", "real/f.txt/../g", ".", "real//sub/",
            "ln/nonexist/../..", "real/nonexist/../..", "loop1/x/y", "loop1/..", "loop1/../real",
            "real/../loop1/x", "dangling/../loop1/x", "self", "self/x", "tonowhere", "tonowhere/a/b/..",
            "abs/f.txt", "abs/zz", "up/f.txt", "up/zz/..", "noexec", "noexec/f", "noexec/zz",
            "noexec/zz/yy", "noexec/zz/..", "noexec/../real", "real/f.txt/x/y", "real/f.txt/..",
            "x".repeat(300), "real/" + "x".repeat(300), "real/" + "x".repeat(300) + "/..", "loop1/.",
            "./loop1/.", "dangling/.", "ln/..", "ln/../ln/..", "ln2/", "ln2/sub/..", "real/sub/..",
            "real/sub/../..", "ln/sub/../..", "dangling/..", "dangling/../real", "ln/./f.txt",
            "real/../real/../real", "ln/f.txt/..", "ln/../..", "ln/../real/..", "ln/../other",
            "ln/../ln/../..", "ln3/..", "ln3/../..", "real/sub/up/..", "real/sub/up/../other", "ln/../ln",
            "ln/../../x",
        };
        for (String p : paths) {
            String label = p.length() > 30 ? p.substring(0, 12) + "..(" + p.length() + ")" : p;
            File file = new File(here + "/" + p);
            Path path = Path.of(here + "/" + p);
            t("canonical " + label, () -> file.getCanonicalPath());
            t("real " + label, () -> path.toRealPath());
            t("real nofollow " + label, () -> path.toRealPath(LinkOption.NOFOLLOW_LINKS));
        }

        t("canonical empty", () -> new File("").getCanonicalPath().equals(here));
        t("canonical relative", () -> new File("a/../b").getCanonicalPath().equals(here + "/b"));
        t("canonical relative link", () -> new File("ln/f.txt").getCanonicalPath().equals(here + "/real/f.txt"));
        t("canonical root", () -> new File("/").getCanonicalPath());
        t("canonical above root", () -> new File("/../..").getCanonicalPath());
        t("canonical nul", () -> new File("a\0b").getCanonicalPath());
        t("canonical file", () -> new File("ln").getCanonicalFile().getPath().equals(here + "/real"));
        t("canonical absolute file", () -> new File("ln").getCanonicalFile().isAbsolute());
        t("real relative", () -> Path.of("").toRealPath().toString().equals(here));
        t("real relative missing", () -> Path.of("real/../nope").toRealPath());
        t("real relative through a link", () -> Path.of("real/../ln").toRealPath().toString().equals(here + "/real"));
        t("real relative nofollow", () -> Path.of("real/sub/..").toRealPath(LinkOption.NOFOLLOW_LINKS).toString().equals(here + "/real"));
        t("real relative nofollow missing", () -> Path.of("zz").toRealPath(LinkOption.NOFOLLOW_LINKS));
        t("real root", () -> Path.of("/").toRealPath());
        t("real above root", () -> Path.of("/../..").toRealPath());
        t("real nofollow root", () -> Path.of("/").toRealPath(LinkOption.NOFOLLOW_LINKS));
        t("real nofollow above root", () -> Path.of("/../..").toRealPath(LinkOption.NOFOLLOW_LINKS));
        t("real null options", () -> Path.of("zz").toRealPath((LinkOption[]) null));
        t("real null option", () -> Path.of("real").toRealPath(new LinkOption[] {null}));

        Files.createDirectory(Path.of("rn"));
        Files.writeString(Path.of("rn/x.txt"), "x");
        Files.createDirectory(Path.of("rn/sub"));
        Files.createDirectory(Path.of("rn/full"));
        Files.writeString(Path.of("rn/full/in"), "in");
        t("rename new", () -> new File("rn/x.txt").renameTo(new File("rn/y.txt")) + " " + new File("rn/x.txt").exists() + " " + new File("rn/y.txt").exists());
        t("rename missing", () -> new File("rn/x.txt").renameTo(new File("rn/z.txt")));
        t("rename over file", () -> {
            Files.writeString(Path.of("rn/a"), "a");
            return new File("rn/a").renameTo(new File("rn/y.txt")) + " " + Files.readString(Path.of("rn/y.txt"));
        });
        t("rename dir over file", () -> new File("rn/sub").renameTo(new File("rn/y.txt")));
        t("rename file over dir", () -> new File("rn/y.txt").renameTo(new File("rn/sub")));
        t("rename dir over empty dir", () -> {
            Files.createDirectory(Path.of("rn/e1"));
            Files.createDirectory(Path.of("rn/e2"));
            return new File("rn/e1").renameTo(new File("rn/e2")) + " " + new File("rn/e1").exists();
        });
        t("rename dir over full dir", () -> new File("rn/sub").renameTo(new File("rn/full")));
        t("rename dir with its contents", () -> new File("rn/full").renameTo(new File("rn/moved")) + " " + new File("rn/moved/in").exists());
        t("rename null", () -> new File("a").renameTo(null));
        t("rename nul from", () -> new File("a\0b").renameTo(new File("c")));
        t("rename nul to", () -> new File("a").renameTo(new File("c\0b")));
        t("rename onto itself", () -> new File("rn/y.txt").renameTo(new File("rn/y.txt")));
        t("rename into a missing folder", () -> new File("rn/y.txt").renameTo(new File("rn/no/y")));
        t("rename link", () -> new File("ln").renameTo(new File("rn/ln2")) + " " + new File("ln").exists() + " " + new File("rn/ln2/f.txt").exists());
        t("rename empty", () -> new File("").renameTo(new File("rn/q")));
        t("rename into itself", () -> new File("rn/moved").renameTo(new File("rn/moved/sub/in")));
        t("rename to the empty path", () -> new File("rn/y.txt").renameTo(new File("")));
        t("rename relative", () -> new File("rn/y.txt").renameTo(new File("y2.txt")) + " " + new File("y2.txt").length());
        t("rename read only folder", () -> new File("noexec").renameTo(new File("rn/noexec2")));
        t("rename out of a locked folder", () -> new File("noexec/f").renameTo(new File("rn/f")));
    }
}

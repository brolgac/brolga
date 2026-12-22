import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;

/**
 * Names that differ only in case or in Unicode form, links whose mode is set without following
 * them, and deletes of folders. {@code java MacNames FOLDER}, once for each volume, from the work
 * folder.
 */
public class MacNames {
    private static final LinkOption NOFOLLOW = LinkOption.NOFOLLOW_LINKS;
    private static Path root;
    private static int folders;

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory(Path.of(args[0]), "n");
        cases();
        forms();
        linkModes();
        folderDeletes();
    }

    private static Path fresh() throws IOException {
        return Files.createDirectory(root.resolve("n" + ++folders));
    }

    /** Which of two spellings a name has. */
    private static String spelled(String name, String stored, String asked) {
        return name.equals(stored) ? "stored" : name.equals(asked) ? "asked" : "other";
    }

    /** Which of two spellings a folder holds. */
    private static String holds(Path folder, String stored, String asked) throws IOException {
        List<String> names = MacProbe.names(folder);
        if (names.isEmpty()) {
            return "neither";
        }
        if (names.size() == 1) {
            return spelled(names.getFirst(), stored, asked);
        }
        return names.size() == 2 && names.contains(stored) && names.contains(asked) ? "both" : "other";
    }

    private interface Resolve {
        Path run() throws Exception;
    }

    private static String resolved(Resolve resolve, String stored, String asked) {
        try {
            return spelled(resolve.run().getFileName().toString(), stored, asked);
        } catch (Exception e) {
            return MacProbe.thrown(e);
        }
    }

    // ---- case ------------------------------------------------------------------

    private interface OnPair {
        Object run(Path stored, Path other) throws Exception;
    }

    /** A probe on a new folder that holds {@code Name.txt} and is asked about {@code name.txt}. */
    private static void pair(String name, OnPair ask) {
        MacProbe.probe(name, probe -> {
            Path folder = fresh();
            Path stored = Files.writeString(folder.resolve("Name.txt"), "data");
            MacProbe.require(MacProbe.names(folder).equals(List.of("Name.txt")), "stored name");
            probe.ready();
            probe.fact("", ask.run(stored, folder.resolve("name.txt")));
        });
    }

    private static void cases() {
        String stored = "Name.txt";
        String asked = "name.txt";
        pair("case.isSameFile", (a, b) -> MacProbe.outcome(() -> Files.isSameFile(a, b)));
        pair("case.toRealPath", (a, b) -> resolved(b::toRealPath, stored, asked));
        pair("case.toRealPath-nofollow", (a, b) -> resolved(() -> b.toRealPath(NOFOLLOW), stored, asked));

        caseChange("case.move", (from, to) -> Files.move(from, to));
        caseChange("case.move-replace", (from, to) -> Files.move(from, to, StandardCopyOption.REPLACE_EXISTING));
        caseChange("case.move-atomic", (from, to) -> Files.move(from, to, StandardCopyOption.ATOMIC_MOVE));
        caseChange("case.copy-replace", (from, to) -> Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING));
        caseChange("case.renameTo", (from, to) -> from.toFile().renameTo(to.toFile()));
    }

    private interface Change {
        Object apply(Path from, Path to) throws Exception;
    }

    private static void caseChange(String name, Change change) {
        MacProbe.probe(name, probe -> {
            Path folder = fresh();
            Path from = Files.writeString(folder.resolve("Name"), "data");
            MacProbe.require(MacProbe.names(folder).equals(List.of("Name")), "stored name");
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> change.apply(from, folder.resolve("name"))));
            probe.fact("names", holds(folder, "Name", "name"));
            List<String> names = MacProbe.names(folder);
            if (!names.isEmpty()) {
                boolean same = Files.readString(folder.resolve(names.getFirst())).equals("data");
                probe.fact("content", same ? "same" : "different");
            }
        });
    }

    // ---- Unicode form ----------------------------------------------------------

    private interface OnForm {
        Object run(Path folder, Path stored, Path other) throws Exception;
    }

    private static void forms() {
        String composed = "caf" + (char) 0xe9;
        String decomposed = "cafe" + (char) 0x301;
        for (String[] pair : new String[][] {{"nfc", composed, decomposed}, {"nfd", decomposed, composed}}) {
            String label = "form." + pair[0] + "-stored.";
            String stored = pair[1];
            String asked = pair[2];
            form(label + "directory-stream", stored, asked, (f, a, b) -> holds(f, stored, asked));
            form(label + "File.list", stored, asked, (f, a, b) -> {
                String[] names = f.toFile().list();
                return names.length == 1 ? spelled(names[0], stored, asked) : "other";
            });
            form(label + "glob-other", stored, asked, (f, a, b) -> {
                try (var stream = Files.newDirectoryStream(f, asked)) {
                    return MacProbe.yes(stream.iterator().hasNext());
                }
            });
            form(label + "matcher-other", stored, asked, (f, a, b) -> MacProbe.yes(
                    FileSystems.getDefault().getPathMatcher("glob:" + asked).matches(a.getFileName())));
            form(label + "toRealPath-other", stored, asked,
                    (f, a, b) -> resolved(b::toRealPath, stored, asked));
            form(label + "toRealPath-other-nofollow", stored, asked,
                    (f, a, b) -> resolved(() -> b.toRealPath(NOFOLLOW), stored, asked));
        }
        // Which composition listing applies, on names that Unicode's two forms treat differently.
        for (int code : new int[] {0x212b, 0x2126, 0xf900, 0x0958, 0x1e9b, 0xac00}) {
            String name = "x" + Character.toString(code);
            String parts = Normalizer.normalize(name, Normalizer.Form.NFD);
            String label = "form.File.list-of-" + Integer.toHexString(code);
            listed(label + ".stored-as-is", name);
            listed(label + ".stored-decomposed", parts);
        }
    }

    private static void listed(String label, String stored) {
        MacProbe.probe(label, probe -> {
            Path folder = fresh();
            MacProbe.createExactly(folder, stored);
            probe.ready();
            probe.fact("File.list", MacProbe.units(Arrays.asList(folder.toFile().list())));
            probe.fact("stream", MacProbe.units(MacProbe.names(folder)));
        });
    }

    private static void form(String name, String stored, String asked, OnForm ask) {
        MacProbe.probe(name, probe -> {
            Path folder = fresh();
            MacProbe.createExactly(folder, stored);
            MacProbe.require(MacProbe.names(folder).size() == 1, "one stored name");
            probe.ready();
            probe.fact("", ask.run(folder, folder.resolve(stored), folder.resolve(asked)));
        });
    }

    // ---- the mode of a link ----------------------------------------------------

    private interface SetMode {
        Object set(Path folder, Path link) throws Exception;
    }

    /** A folder with a link in it that leads outside, and the modes of both after one call. */
    private static void linkMode(String name, SetMode set) {
        MacProbe.probe(name, probe -> {
            Path folder = fresh();
            Path outside = Files.createDirectory(folder.resolve("outside"));
            Path target = Files.writeString(outside.resolve("kept"), "kept");
            MacProbe.chmod(target, "rw-r--r--");
            MacProbe.require(MacProbe.mode(target).equals("rw-r--r--"), "mode");
            Path inside = Files.createDirectory(folder.resolve("in"));
            Path link = Files.createSymbolicLink(inside.resolve("link"), target);
            probe.ready();
            probe.fact("link-before", MacProbe.mode(link, NOFOLLOW));
            probe.fact("result", MacProbe.outcome(() -> set.set(inside, link)));
            probe.fact("link-after", MacProbe.mode(link, NOFOLLOW));
            probe.fact("target-after", MacProbe.mode(target));
        });
    }

    /** The mode asked for is one that neither the link nor its target starts with. */
    private static void linkModes() {
        linkMode("link.chmod-nofollow", (folder, link) -> {
            Files.getFileAttributeView(link, PosixFileAttributeView.class, NOFOLLOW)
                    .setPermissions(PosixFilePermissions.fromString("rwx--x---"));
            return null;
        });
        linkMode("link.setAttribute-mode-nofollow",
                (folder, link) -> Files.setAttribute(link, "unix:mode", 0710, NOFOLLOW));
        linkMode("stream.chmod-link-nofollow", (folder, link) -> {
            try (var stream = Files.newDirectoryStream(folder)) {
                secure(stream).getFileAttributeView(link.getFileName(), PosixFileAttributeView.class, NOFOLLOW)
                        .setPermissions(PosixFilePermissions.fromString("rwx--x---"));
            }
            return null;
        });
    }

    private static SecureDirectoryStream<Path> secure(Iterable<Path> stream) {
        if (stream instanceof SecureDirectoryStream<Path> held) {
            return held;
        }
        throw new MacProbe.Unsupported();
    }

    // ---- deletes of folders ----------------------------------------------------

    private static void folderDeletes() {
        MacProbe.probe("folder.File.delete-empty", probe -> {
            Path empty = Files.createDirectory(fresh().resolve("empty"));
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> empty.toFile().delete()));
            probe.fact("folder-kept", MacProbe.there(empty));
        });
        MacProbe.probe("folder.File.delete-full", probe -> {
            Path full = Files.createDirectory(fresh().resolve("full"));
            Path file = Files.createFile(full.resolve("x"));
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> full.toFile().delete()));
            probe.fact("inside-kept", MacProbe.there(file));
        });
        MacProbe.probe("stream.deleteFile-folder", probe -> {
            Path folder = fresh();
            Path sub = Files.createDirectory(folder.resolve("sub"));
            try (var stream = Files.newDirectoryStream(folder)) {
                SecureDirectoryStream<Path> held = secure(stream);
                probe.ready();
                probe.fact("result", MacProbe.outcome(() -> {
                    held.deleteFile(Path.of("sub"));
                    return null;
                }));
            }
            probe.fact("folder-kept", MacProbe.there(sub));
        });
    }
}

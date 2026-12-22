import java.io.File;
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
 * Names that differ only in case or in Unicode form, directory streams, and links that must not be
 * followed out of a folder. {@code java MacNames FOLDER}, once for each volume, from the work
 * folder.
 */
public class MacNames {
    private static final LinkOption NOFOLLOW = LinkOption.NOFOLLOW_LINKS;
    private static Path root;
    private static int folders;

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory(MacProbe.folder(args[0]), "n");
        cases();
        forms();
        streams();
        links();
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
        pair("case.exists", (a, b) -> MacProbe.yes(Files.exists(b)));
        pair("case.equals", (a, b) -> MacProbe.yes(a.equals(b)));
        pair("case.compareTo", (a, b) -> Integer.signum(a.compareTo(b)));
        pair("case.isSameFile", (a, b) -> MacProbe.outcome(() -> Files.isSameFile(a, b)));
        pair("case.toRealPath", (a, b) -> resolved(b::toRealPath, stored, asked));
        pair("case.toRealPath-nofollow", (a, b) -> resolved(() -> b.toRealPath(NOFOLLOW), stored, asked));
        pair("case.getCanonicalPath",
                (a, b) -> resolved(() -> b.toFile().getCanonicalFile().toPath(), stored, asked));
        pair("case.createFile", (a, b) -> MacProbe.outcome(() -> Files.createFile(b)));
        pair("case.matcher", (a, b) -> MacProbe.yes(
                FileSystems.getDefault().getPathMatcher("glob:NAME.*").matches(b.getFileName())));

        caseChange("case.move", (from, to) -> Files.move(from, to));
        caseChange("case.move-replace", (from, to) -> Files.move(from, to, StandardCopyOption.REPLACE_EXISTING));
        caseChange("case.move-atomic", (from, to) -> Files.move(from, to, StandardCopyOption.ATOMIC_MOVE));
        caseChange("case.copy", (from, to) -> Files.copy(from, to));
        caseChange("case.copy-replace", (from, to) -> Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING));
        caseChange("case.renameTo", (from, to) -> from.toFile().renameTo(to.toFile()));

        MacProbe.probe("case.delete-other-case", probe -> {
            Path in = fresh();
            Files.writeString(in.resolve("Name"), "data");
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                Files.delete(in.resolve("name"));
                return null;
            }));
            probe.fact("names", holds(in, "Name", "name"));
        });
        MacProbe.probe("case.move-folder-into-itself", probe -> {
            Path in = fresh();
            Path outer = Files.createDirectory(in.resolve("Outer"));
            Files.writeString(outer.resolve("kept"), "data");
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> Files.move(outer, in.resolve("outer").resolve("in"))));
            probe.fact("names", holds(in, "Outer", "outer"));
            probe.fact("inside-kept", MacProbe.yes(Files.exists(outer.resolve("kept"))));
        });
        MacProbe.probe("case.hard-link-onto-other-name", probe -> {
            Path in = fresh();
            Path one = Files.writeString(in.resolve("one"), "data");
            Path two = Files.createLink(in.resolve("two"), one);
            probe.ready();
            probe.fact("result",
                    MacProbe.outcome(() -> Files.move(one, two, StandardCopyOption.REPLACE_EXISTING)));
            probe.fact("names", holds(in, "one", "two"));
        });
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
            form(label + "exists-other", stored, asked, (f, a, b) -> MacProbe.yes(Files.exists(b)));
            form(label + "createFile-other", stored, asked,
                    (f, a, b) -> MacProbe.outcome(() -> Files.createFile(b)));
            form(label + "directory-stream", stored, asked, (f, a, b) -> holds(f, stored, asked));
            form(label + "File.list", stored, asked, (f, a, b) -> {
                String[] names = f.toFile().list();
                return names.length == 1 ? spelled(names[0], stored, asked) : "other";
            });
            form(label + "File.listFiles", stored, asked, (f, a, b) -> {
                File[] files = f.toFile().listFiles();
                return files.length == 1 ? spelled(files[0].getName(), stored, asked) : "other";
            });
            form(label + "walk", stored, asked, (f, a, b) -> {
                try (var walk = Files.walk(f)) {
                    List<String> names = walk.skip(1).map(p -> p.getFileName().toString()).toList();
                    return names.size() == 1 ? spelled(names.getFirst(), stored, asked) : "other";
                }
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
            form(label + "equals", stored, asked, (f, a, b) -> MacProbe.yes(a.equals(b)));
            form(label + "compareTo", stored, asked, (f, a, b) -> Integer.signum(a.compareTo(b)));
            MacProbe.probe(label + "move-to-other", probe -> {
                Path folder = fresh();
                MacProbe.createExactly(folder, stored);
                probe.ready();
                probe.fact("result",
                        MacProbe.outcome(() -> Files.move(folder.resolve(stored), folder.resolve(asked))));
                probe.fact("names", holds(folder, stored, asked));
            });
        }
        // Which composition listing applies, on names that Unicode's two forms treat differently.
        for (int code : new int[] {0x212b, 0x2126, 0xf900, 0x0958, 0x1e9b, 0xac00}) {
            String name = "x" + Character.toString(code);
            String parts = Normalizer.normalize(name, Normalizer.Form.NFD);
            String label = "form.File.list-of-" + Integer.toHexString(code);
            MacProbe.probe(label + ".stored-as-is", probe -> {
                Path folder = fresh();
                MacProbe.createExactly(folder, name);
                probe.ready();
                probe.fact("File.list", MacProbe.units(Arrays.asList(folder.toFile().list())));
                probe.fact("stream", MacProbe.units(MacProbe.names(folder)));
            });
            MacProbe.probe(label + ".stored-decomposed", probe -> {
                Path folder = fresh();
                MacProbe.createExactly(folder, parts);
                probe.ready();
                probe.fact("File.list", MacProbe.units(Arrays.asList(folder.toFile().list())));
            });
        }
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

    // ---- directory streams -----------------------------------------------------

    /**
     * {@code inside}, with links {@code to-folder} and {@code to-file} that lead out of it, held as a
     * secure directory stream.
     */
    private record Held(Path folder, Path inside, Path outside, Path kept, SecureDirectoryStream<Path> stream) {
    }

    private interface OnStream {
        void run(MacProbe.Probe probe, Held held) throws Exception;
    }

    private static void secure(String name, OnStream ask) {
        MacProbe.probe(name, probe -> {
            Path folder = fresh();
            Path outside = Files.createDirectory(folder.resolve("outside"));
            Path kept = Files.writeString(outside.resolve("kept"), "kept");
            Files.setPosixFilePermissions(kept, PosixFilePermissions.fromString("rw-r--r--"));
            Path inside = Files.createDirectory(folder.resolve("inside"));
            Files.createSymbolicLink(inside.resolve("to-folder"), outside);
            Files.createSymbolicLink(inside.resolve("to-file"), kept);
            try (var stream = Files.newDirectoryStream(inside)) {
                if (!(stream instanceof SecureDirectoryStream<Path> held)) {
                    throw new MacProbe.Unsupported();
                }
                ask.run(probe, new Held(folder, inside, outside, kept, held));
            }
        });
    }

    private static void streams() {
        MacProbe.probe("stream.is-SecureDirectoryStream", probe -> {
            try (var stream = Files.newDirectoryStream(fresh())) {
                probe.ready();
                probe.fact("", MacProbe.yes(stream instanceof SecureDirectoryStream));
            }
        });
        secure("stream.open-link-nofollow", (probe, held) -> {
            probe.ready();
            probe.fact("result", MacProbe.outcome(
                    () -> held.stream().newDirectoryStream(Path.of("to-folder"), NOFOLLOW)));
        });
        secure("stream.chmod-link-nofollow", (probe, held) -> {
            Path link = held.inside().resolve("to-file");
            probe.ready();
            probe.fact("link-before", MacProbe.mode(link, NOFOLLOW));
            probe.fact("result", MacProbe.outcome(() -> {
                held.stream().getFileAttributeView(Path.of("to-file"), PosixFileAttributeView.class, NOFOLLOW)
                        .setPermissions(PosixFilePermissions.fromString("rwx--x---"));
                return null;
            }));
            probe.fact("link-after", MacProbe.mode(link, NOFOLLOW));
            probe.fact("target-after", MacProbe.mode(held.kept()));
        });
        secure("stream.deleteFile-folder", (probe, held) -> {
            Path sub = Files.createDirectory(held.inside().resolve("sub"));
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                held.stream().deleteFile(Path.of("sub"));
                return null;
            }));
            probe.fact("folder-kept", MacProbe.yes(Files.isDirectory(sub)));
        });
        secure("stream.deleteDirectory-link", (probe, held) -> {
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                held.stream().deleteDirectory(Path.of("to-folder"));
                return null;
            }));
            probe.fact("link-kept", MacProbe.yes(Files.exists(held.inside().resolve("to-folder"), NOFOLLOW)));
            probe.fact("target-kept", MacProbe.yes(Files.exists(held.kept())));
        });
        secure("stream.deleteFile-link", (probe, held) -> {
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                held.stream().deleteFile(Path.of("to-folder"));
                return null;
            }));
            probe.fact("link-kept", MacProbe.yes(Files.exists(held.inside().resolve("to-folder"), NOFOLLOW)));
            probe.fact("target-kept", MacProbe.yes(Files.exists(held.kept())));
        });
        secure("stream.deleteDirectory-full", (probe, held) -> {
            Path full = Files.createDirectory(held.inside().resolve("full"));
            Path file = Files.createFile(full.resolve("x"));
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                held.stream().deleteDirectory(Path.of("full"));
                return null;
            }));
            probe.fact("inside-kept", MacProbe.yes(Files.exists(file)));
        });
        secure("stream.after-rename-of-folder", (probe, held) -> {
            Files.createFile(held.inside().resolve("late"));
            Path moved = Files.move(held.inside(), held.folder().resolve("moved"));
            Files.createDirectory(held.inside());
            Files.createFile(held.inside().resolve("late"));
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                held.stream().deleteFile(Path.of("late"));
                return null;
            }));
            probe.fact("moved-folder-kept", MacProbe.yes(Files.exists(moved.resolve("late"))));
            probe.fact("new-folder-kept", MacProbe.yes(Files.exists(held.inside().resolve("late"))));
        });
    }

    // ---- links and folders -----------------------------------------------------

    private interface LinkUse {
        Object use(Path link, Path target) throws Exception;
    }

    /** A folder with a link in it that leads outside, and whether what the link names survives. */
    private static void withLink(String name, boolean modes, LinkUse use) {
        MacProbe.probe(name, probe -> {
            Path folder = fresh();
            Path outside = Files.createDirectory(folder.resolve("outside"));
            Path target = Files.writeString(outside.resolve("kept"), "kept");
            MacProbe.chmod(target, "rw-r--r--");
            Path inside = Files.createDirectory(folder.resolve("in"));
            Path link = Files.createSymbolicLink(inside.resolve("link"), target);
            probe.ready();
            if (modes) {
                probe.fact("link-before", MacProbe.mode(link, NOFOLLOW));
            }
            probe.fact("result", MacProbe.outcome(() -> use.use(link, target)));
            boolean kept = Files.exists(link, NOFOLLOW);
            probe.fact("link", kept ? "kept" : "gone");
            if (modes && kept) {
                probe.fact("link-after", MacProbe.mode(link, NOFOLLOW));
            }
            if (!Files.exists(target)) {
                probe.fact("target", "gone");
                return;
            }
            probe.fact("target", Files.readString(target).equals("kept") ? "intact" : "changed");
            probe.fact("target-after", MacProbe.mode(target));
        });
    }

    private static void links() {
        withLink("link.Files.delete", false, (link, target) -> {
            Files.delete(link);
            return null;
        });
        withLink("link.File.delete", false, (link, target) -> link.toFile().delete());
        withLink("link.move-over", false, (link, target) -> Files.move(
                Files.writeString(link.resolveSibling("new"), "new"), link, StandardCopyOption.REPLACE_EXISTING));
        withLink("link.walk-and-delete", false, (link, target) -> {
            List<Path> found;
            try (var walk = Files.walk(link.getParent())) {
                found = walk.toList();
            }
            for (Path path : found.reversed()) {
                Files.delete(path);
            }
            return null;
        });
        // The mode asked for is one that neither the link nor its target starts with.
        withLink("link.chmod-nofollow", true, (link, target) -> {
            Files.getFileAttributeView(link, PosixFileAttributeView.class, NOFOLLOW)
                    .setPermissions(PosixFilePermissions.fromString("rwx--x---"));
            return null;
        });
        withLink("link.setAttribute-mode-nofollow", true,
                (link, target) -> Files.setAttribute(link, "unix:mode", 0710, NOFOLLOW));
    }

    private static void folderDeletes() {
        MacProbe.probe("folder.File.delete-empty", probe -> {
            Path empty = Files.createDirectory(fresh().resolve("empty"));
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> empty.toFile().delete()));
            probe.fact("folder-kept", MacProbe.yes(Files.exists(empty)));
        });
        MacProbe.probe("folder.File.delete-full", probe -> {
            Path full = Files.createDirectory(fresh().resolve("full"));
            Path file = Files.createFile(full.resolve("x"));
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> full.toFile().delete()));
            probe.fact("inside-kept", MacProbe.yes(Files.exists(file)));
        });
        MacProbe.probe("folder.Files.delete-full", probe -> {
            Path full = Files.createDirectory(fresh().resolve("full"));
            Path file = Files.createFile(full.resolve("x"));
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                Files.delete(full);
                return null;
            }));
            probe.fact("inside-kept", MacProbe.yes(Files.exists(file)));
        });
        MacProbe.probe("folder.File.renameTo-empty-folder", probe -> {
            Path in = fresh();
            Path a = Files.createDirectory(in.resolve("a"));
            Path b = Files.createDirectory(in.resolve("b"));
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> a.toFile().renameTo(b.toFile())));
            probe.fact("names", holds(in, "a", "b"));
        });
    }
}

import java.io.File;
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
 * followed out of a folder. {@code java MacNames FOLDER}, once for each volume.
 */
public class MacNames {
    private static Path root;
    private static int folders;

    public static void main(String[] args) throws Exception {
        root = MacProbe.root(args[0], "ROOT");
        try {
            MacProbe.section("case", MacNames::cases);
            MacProbe.section("form", MacNames::forms);
            MacProbe.section("stream", MacNames::streams);
            MacProbe.section("link", MacNames::deletes);
        } finally {
            MacProbe.print();
            MacProbe.remove(root);
        }
    }

    private static Path fresh() throws Exception {
        return Files.createDirectory(root.resolve("n" + ++folders)).resolve("");
    }

    private static void cases() throws Exception {
        Path folder = fresh();
        Path stored = Files.writeString(folder.resolve("Name.txt"), "data");
        Path other = folder.resolve("name.txt");
        MacProbe.ask("case.exists", () -> Files.exists(other));
        MacProbe.ask("case.equals", () -> stored.equals(other));
        MacProbe.ask("case.compareTo", () -> Integer.signum(stored.compareTo(other)));
        MacProbe.ask("case.isSameFile", () -> Files.isSameFile(stored, other));
        MacProbe.ask("case.toRealPath", other::toRealPath);
        MacProbe.ask("case.toRealPath-nofollow", () -> other.toRealPath(LinkOption.NOFOLLOW_LINKS));
        MacProbe.ask("case.getCanonicalPath", () -> other.toFile().getCanonicalPath());
        MacProbe.ask("case.createFile", () -> Files.createFile(other));
        MacProbe.ask("case.matcher", () -> FileSystems.getDefault().getPathMatcher("glob:NAME.*")
                .matches(Path.of("name.txt")));

        caseChange("case.move", (from, to) -> Files.move(from, to));
        caseChange("case.move-replace", (from, to) -> Files.move(from, to, StandardCopyOption.REPLACE_EXISTING));
        caseChange("case.move-atomic", (from, to) -> Files.move(from, to, StandardCopyOption.ATOMIC_MOVE));
        caseChange("case.copy", (from, to) -> Files.copy(from, to));
        caseChange("case.copy-replace", (from, to) -> Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING));
        caseChange("case.renameTo", (from, to) -> from.toFile().renameTo(to.toFile()));

        MacProbe.ask("case.delete-other-case", () -> {
            Path in = fresh();
            Files.writeString(in.resolve("Name"), "data");
            Files.delete(in.resolve("name"));
            return MacProbe.names(in);
        });
        MacProbe.ask("case.move-folder-into-itself", () -> {
            Path in = fresh();
            Path outer = Files.createDirectory(in.resolve("Outer"));
            Files.writeString(outer.resolve("kept"), "data");
            String result = MacProbe.outcome(() -> Files.move(outer, in.resolve("outer").resolve("in")));
            return result + "; " + MacProbe.names(in) + " " + MacProbe.names(outer);
        });
        MacProbe.ask("case.hard-link-onto-other-name", () -> {
            Path in = fresh();
            Path one = Files.writeString(in.resolve("one"), "data");
            Path two = Files.createLink(in.resolve("two"), one);
            String result = MacProbe.outcome(() -> Files.move(one, two, StandardCopyOption.REPLACE_EXISTING));
            return result + "; " + MacProbe.names(in);
        });
    }

    private interface Change {
        Object apply(Path from, Path to) throws Exception;
    }

    private static void caseChange(String name, Change change) {
        MacProbe.ask(name, () -> {
            Path folder = fresh();
            Path from = Files.writeString(folder.resolve("Name"), "data");
            String result = MacProbe.outcome(() -> change.apply(from, folder.resolve("name")));
            List<String> names = MacProbe.names(folder);
            return result + "; now " + names + " holding "
                    + MacProbe.outcome(() -> Files.readString(folder.resolve(names.getFirst())));
        });
    }

    private static void forms() throws Exception {
        String composed = "caf" + (char) 0xe9;
        String decomposed = "cafe" + (char) 0x301;
        for (String[] pair : new String[][] {{"nfc", composed, decomposed}, {"nfd", decomposed, composed}}) {
            String label = "form." + pair[0] + "-stored";
            Path folder = fresh();
            Path stored = Files.createFile(folder.resolve(pair[1]));
            Path other = folder.resolve(pair[2]);
            MacProbe.ask(label + ".exists-other", () -> Files.exists(other));
            MacProbe.ask(label + ".createFile-other", () -> Files.createFile(other));
            MacProbe.ask(label + ".directory-stream", () -> MacProbe.names(folder));
            MacProbe.ask(label + ".File.list", () -> Arrays.toString(folder.toFile().list()));
            MacProbe.ask(label + ".File.listFiles", () -> Arrays.toString(folder.toFile().listFiles()));
            MacProbe.ask(label + ".walk", () -> {
                try (var walk = Files.walk(folder)) {
                    return walk.map(p -> p.getFileName().toString()).skip(1).toList();
                }
            });
            MacProbe.ask(label + ".glob-other", () -> {
                try (var stream = Files.newDirectoryStream(folder, pair[2])) {
                    return stream.iterator().hasNext();
                }
            });
            MacProbe.ask(label + ".matcher-other", () -> FileSystems.getDefault()
                    .getPathMatcher("glob:" + pair[2]).matches(stored.getFileName()));
            MacProbe.ask(label + ".toRealPath-other", other::toRealPath);
            MacProbe.ask(label + ".toRealPath-other-nofollow", () -> other.toRealPath(LinkOption.NOFOLLOW_LINKS));
            MacProbe.ask(label + ".equals", () -> stored.equals(other));
            MacProbe.ask(label + ".compareTo", () -> Integer.signum(stored.compareTo(other)));
            MacProbe.ask(label + ".move-to-other", () -> {
                Files.move(stored, other);
                return MacProbe.names(folder);
            });
        }
        // Which composition File.list applies: singletons and exclusions are unchanged or replaced.
        for (int code : new int[] {0x212b, 0x2126, 0xf900, 0x0958, 0x1e9b, 0xac00}) {
            MacProbe.ask("form.File.list-of-" + Integer.toHexString(code), () -> {
                String name = "x" + Character.toString(code);
                String parts = Normalizer.normalize(name, Normalizer.Form.NFD);
                Path one = fresh();
                Files.createFile(one.resolve(name));
                Path two = fresh();
                Files.createFile(two.resolve(parts));
                return "stored as is " + Arrays.toString(one.toFile().list()) + " stream " + MacProbe.names(one)
                        + "; stored decomposed " + Arrays.toString(two.toFile().list());
            });
        }
        MacProbe.ask("form.unpaired-surrogate", () -> Files.createFile(fresh().resolve("x" + (char) 0xd800)).getFileName());
        MacProbe.ask("form.noncharacter", () -> Files.createFile(fresh().resolve("x" + (char) 0xffff)).getFileName());
    }

    private static void streams() throws Exception {
        Path folder = fresh();
        Path outside = Files.createDirectory(folder.resolve("outside"));
        Path kept = Files.writeString(outside.resolve("kept"), "kept");
        Files.setPosixFilePermissions(kept, PosixFilePermissions.fromString("rw-r--r--"));
        Path inside = Files.createDirectory(folder.resolve("inside"));
        Files.createSymbolicLink(inside.resolve("to-folder"), outside);
        Files.createSymbolicLink(inside.resolve("to-file"), kept);

        try (var stream = Files.newDirectoryStream(inside)) {
            MacProbe.fact("stream.is-SecureDirectoryStream", stream instanceof SecureDirectoryStream);
            if (!(stream instanceof SecureDirectoryStream<Path> secure)) {
                return;
            }
            MacProbe.ask("stream.open-link-nofollow",
                    () -> secure.newDirectoryStream(Path.of("to-folder"), LinkOption.NOFOLLOW_LINKS).getClass() != null);
            MacProbe.ask("stream.chmod-link-nofollow", () -> {
                secure.getFileAttributeView(Path.of("to-file"), PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS)
                        .setPermissions(PosixFilePermissions.fromString("rwx------"));
                return "returned";
            });
            MacProbe.ask("stream.chmod-link-nofollow.target-after", () -> mode(kept));
            MacProbe.ask("stream.deleteFile-folder", () -> {
                Files.createDirectory(inside.resolve("sub"));
                secure.deleteFile(Path.of("sub"));
                return "deleted";
            });
            MacProbe.ask("stream.deleteDirectory-link", () -> {
                secure.deleteDirectory(Path.of("to-folder"));
                return "deleted";
            });
            MacProbe.ask("stream.deleteFile-link", () -> {
                secure.deleteFile(Path.of("to-folder"));
                return "deleted; outside has " + MacProbe.names(outside);
            });
            MacProbe.ask("stream.deleteDirectory-full", () -> {
                Path full = Files.createDirectory(inside.resolve("full"));
                Files.createFile(full.resolve("x"));
                secure.deleteDirectory(Path.of("full"));
                return "deleted";
            });
            MacProbe.ask("stream.after-rename-of-folder", () -> {
                Files.createFile(inside.resolve("late"));
                Path moved = Files.move(inside, folder.resolve("moved"));
                Files.createDirectory(inside);
                Files.createFile(inside.resolve("late"));
                secure.deleteFile(Path.of("late"));
                return "old " + Files.exists(moved.resolve("late")) + " new " + Files.exists(inside.resolve("late"));
            });
        }
    }

    /** Every way to delete or change a link or a folder, and whether what a link names survives. */
    private static void deletes() {
        MacProbe.ask("link.Files.delete", () -> withLink((link, target) -> {
            Files.delete(link);
            return "deleted";
        }));
        MacProbe.ask("link.File.delete", () -> withLink((link, target) -> link.toFile().delete()));
        MacProbe.ask("link.move-over", () -> withLink((link, target) -> Files.move(
                Files.writeString(link.resolveSibling("new"), "new"), link, StandardCopyOption.REPLACE_EXISTING)));
        MacProbe.ask("link.walk-and-delete", () -> withLink((link, target) -> {
            List<Path> found;
            try (var walk = Files.walk(link.getParent())) {
                found = walk.toList();
            }
            for (Path path : found.reversed()) {
                Files.delete(path);
            }
            return "deleted " + found.stream().map(p -> p.getFileName().toString()).toList();
        }));
        MacProbe.ask("link.chmod-nofollow", () -> withLink((link, target) -> {
            Files.getFileAttributeView(link, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS)
                    .setPermissions(PosixFilePermissions.fromString("rwx------"));
            return "returned, link " + mode(link, LinkOption.NOFOLLOW_LINKS) + " target " + mode(target);
        }));
        MacProbe.ask("link.setAttribute-mode-nofollow", () -> withLink((link, target) -> {
            Files.setAttribute(link, "unix:mode", 0700, LinkOption.NOFOLLOW_LINKS);
            return "returned, link " + mode(link, LinkOption.NOFOLLOW_LINKS) + " target " + mode(target);
        }));

        MacProbe.ask("folder.File.delete-empty", () -> {
            Path empty = Files.createDirectory(fresh().resolve("empty"));
            boolean deleted = empty.toFile().delete();
            return deleted + ", still there " + Files.exists(empty);
        });
        MacProbe.ask("folder.File.delete-full", () -> {
            Path full = Files.createDirectory(fresh().resolve("full"));
            Files.createFile(full.resolve("x"));
            boolean deleted = full.toFile().delete();
            return deleted + ", still there " + Files.exists(full.resolve("x"));
        });
        MacProbe.ask("folder.Files.delete-full", () -> {
            Path full = Files.createDirectory(fresh().resolve("full"));
            Files.createFile(full.resolve("x"));
            Files.delete(full);
            return "deleted";
        });
        MacProbe.ask("folder.File.renameTo-empty-folder", () -> {
            Path in = fresh();
            Path a = Files.createDirectory(in.resolve("a"));
            Path b = Files.createDirectory(in.resolve("b"));
            return a.toFile().renameTo(b.toFile()) + " " + MacProbe.names(in);
        });
    }

    private interface LinkUse {
        Object use(Path link, Path target) throws Exception;
    }

    /** A folder with a link in it that leads outside, and whether the outside file survives. */
    private static String withLink(LinkUse use) throws Exception {
        Path folder = fresh();
        Path outside = Files.createDirectory(folder.resolve("outside"));
        Path target = Files.writeString(outside.resolve("kept"), "kept");
        Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rw-r--r--"));
        Path inside = Files.createDirectory(folder.resolve("in"));
        Path link = Files.createSymbolicLink(inside.resolve("link"), target);
        String result = MacProbe.outcome(() -> use.use(link, target));
        return result + "; outside " + MacProbe.outcome(() -> Files.readString(target)) + " " + mode(target);
    }

    private static String mode(Path path, LinkOption... options) throws Exception {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(path, options));
    }
}

import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserDefinedFileAttributeView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What a copy and a move keep, within a volume and onto others. Run from the work folder:
 * {@code java MacCopy WORK [LABEL=FOLDER...]}, one label for each other volume.
 */
public class MacCopy {
    private static final FileTime OLD = FileTime.from(Instant.parse("2001-02-03T04:05:06.123456789Z"));
    private static final FileTime OLDER = FileTime.from(Instant.parse("1999-01-01T00:00:00.5Z"));
    private static Path root;
    private static int cases;

    private enum Kind {
        FILE, LOCKED, APPEND_ONLY, UNREADABLE, COMPRESSED, LINK, DANGLING_LINK, EMPTY_FOLDER,
        LOCKED_FOLDER, FULL_FOLDER, FIFO, SOCKET, HARD_LINKED
    }

    private enum Op {
        COPY, COPY_WITH_ATTRIBUTES, MOVE
    }

    public static void main(String[] args) throws Exception {
        root = MacProbe.root(args[0], "ROOT");
        List<String> labels = new ArrayList<>(List.of("same"));
        List<Path> volumes = new ArrayList<>(List.of(root));
        for (int i = 1; i < args.length; i++) {
            int equals = args[i].indexOf('=');
            String label = args[i].substring(0, equals);
            labels.add(label);
            volumes.add(MacProbe.root(args[i].substring(equals + 1), "VOL_" + label));
        }
        try {
            for (int v = 0; v < volumes.size(); v++) {
                for (Kind kind : Kind.values()) {
                    for (Op op : Op.values()) {
                        transfer("copy." + labels.get(v) + "." + kind + "." + op, kind, op, volumes.get(v));
                    }
                }
                replace("replace." + labels.get(v), volumes.get(v));
            }
        } finally {
            MacProbe.print();
            for (Path volume : volumes) {
                MacProbe.remove(volume);
            }
        }
    }

    private static Path fresh(Path volume) throws Exception {
        return Files.createDirectory(volume.resolve("c" + ++cases));
    }

    private static void transfer(String name, Kind kind, Op op, Path volume) {
        MacProbe.ask(name, () -> {
            Path from = fresh(root);
            Path to = fresh(volume);
            Path source = from.resolve("s");
            make(kind, source);
            Snapshot before = Snapshot.of(source);
            Path target = to.resolve("t");
            String result = MacProbe.releasing(source, () -> switch (op) {
                case COPY -> Files.copy(source, target, options(kind));
                case COPY_WITH_ATTRIBUTES -> Files.copy(source, target, options(kind, StandardCopyOption.COPY_ATTRIBUTES));
                case MOVE -> Files.move(source, target);
            });
            String left = "; source " + (Files.exists(source, LinkOption.NOFOLLOW_LINKS) ? "kept" : "gone")
                    + "; target folder " + MacProbe.names(to);
            if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                return result + left;
            }
            return result + left + "; " + Snapshot.of(target).against(before);
        });
    }

    private static CopyOption[] options(Kind kind, CopyOption... more) {
        List<CopyOption> options = new ArrayList<>(List.of(more));
        if (kind == Kind.LINK || kind == Kind.DANGLING_LINK) {
            options.add(LinkOption.NOFOLLOW_LINKS);
        }
        return options.toArray(new CopyOption[0]);
    }

    private static void make(Kind kind, Path path) throws Exception {
        Path folder = path.getParent();
        switch (kind) {
            case FILE -> {
                Files.writeString(path, "data");
                decorate(path);
            }
            case LOCKED -> {
                Files.writeString(path, "data");
                MacProbe.run("/usr/bin/chflags", "uchg", path.toString());
            }
            case APPEND_ONLY -> {
                Files.writeString(path, "data");
                MacProbe.run("/usr/bin/chflags", "uappnd", path.toString());
            }
            case UNREADABLE -> {
                Files.writeString(path, "data");
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("---------"));
            }
            case COMPRESSED -> {
                Path plain = Files.writeString(folder.resolve("plain"), "data".repeat(20000));
                if (!MacProbe.MAC
                        || MacProbe.run("/usr/bin/ditto", "--hfsCompression", plain.toString(), path.toString()) != 0) {
                    Files.copy(plain, path);
                }
                Files.delete(plain);
            }
            case LINK -> {
                Files.writeString(folder.resolve("linked"), "data");
                Files.createSymbolicLink(path, Path.of("linked"));
                decorateLink(path);
            }
            case DANGLING_LINK -> Files.createSymbolicLink(path, Path.of("nowhere"));
            case EMPTY_FOLDER -> {
                Files.createDirectory(path);
                decorate(path);
            }
            case LOCKED_FOLDER -> {
                Files.createDirectory(path);
                MacProbe.run("/usr/bin/chflags", "uchg", path.toString());
            }
            case FULL_FOLDER -> {
                Files.createDirectory(path);
                Files.writeString(path.resolve("inside"), "data");
            }
            case FIFO -> MacProbe.run("/usr/bin/mkfifo", path.toString());
            case SOCKET -> {
                // A relative name keeps the address within the system's short limit.
                Path relative = Path.of("").toAbsolutePath().relativize(path);
                ServerSocketChannel.open(StandardProtocolFamily.UNIX)
                        .bind(UnixDomainSocketAddress.of(relative)).close();
            }
            case HARD_LINKED -> {
                Files.writeString(path, "data");
                Files.createLink(folder.resolve("other"), path);
            }
        }
    }

    /** Permissions, extended attributes, an ACL, flags and old times. */
    private static void decorate(Path path) throws Exception {
        String name = path.toString();
        boolean folder = Files.isDirectory(path);
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwxr-x--x"));
        if (MacProbe.MAC) {
            MacProbe.run("/usr/bin/xattr", "-w", "org.example.note", "note", name);
            MacProbe.run("/usr/bin/xattr", "-w", "org.example.never#N", "note", name);
            MacProbe.run("/usr/bin/xattr", "-w", "com.apple.quarantine", "0081;00000000;Probe;", name);
            MacProbe.run("/usr/bin/xattr", "-wx", "com.apple.FinderInfo", "41".repeat(8) + "00".repeat(24), name);
            if (!folder) {
                MacProbe.run("/usr/bin/xattr", "-w", "com.apple.ResourceFork", "resource".repeat(20000 / 8), name);
            }
            MacProbe.run("/bin/chmod", "+a", "everyone deny chown", name);
            MacProbe.run("/usr/bin/chflags", "hidden,nodump", name);
        } else {
            Files.getFileAttributeView(path, UserDefinedFileAttributeView.class)
                    .write("note", ByteBuffer.wrap("note".getBytes(StandardCharsets.US_ASCII)));
        }
        Files.getFileAttributeView(path, java.nio.file.attribute.BasicFileAttributeView.class)
                .setTimes(OLD, OLD, OLDER);
    }

    private static void decorateLink(Path link) throws Exception {
        MacProbe.run("/usr/bin/xattr", "-s", "-w", "org.example.onlink", "note", link.toString());
        Files.getFileAttributeView(link, java.nio.file.attribute.BasicFileAttributeView.class,
                LinkOption.NOFOLLOW_LINKS).setTimes(OLD, OLD, OLDER);
    }

    /** What a path holds, read without following a link. */
    private record Snapshot(String type, String content, String mode, FileTime modified, FileTime accessed,
            FileTime created, String xattrs, String resource, boolean acl, String flags, String links) {
        static Snapshot of(Path path) throws Exception {
            BasicFileAttributes basic = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            PosixFileAttributes posix = Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            String type = basic.isSymbolicLink() ? "link" : basic.isDirectory() ? "folder"
                    : basic.isRegularFile() ? "file" : "other";
            String name = path.toString();
            String content = switch (type) {
                case "file" -> MacProbe.outcome(() -> {
                    String text = Files.readString(path);
                    return text.length() + " chars " + text.hashCode();
                });
                case "link" -> "to " + Files.readSymbolicLink(path);
                case "folder" -> MacProbe.outcome(() -> MacProbe.names(path));
                default -> "-";
            };
            // The listing names the owner and the path, so only its indented lines are used.
            String listing = MacProbe.output("/bin/ls", "-lde@", name);
            List<String> attributes = new ArrayList<>();
            boolean acl = false;
            for (String line : listing.split(" \\| ")) {
                if (line.startsWith("\t")) {
                    attributes.add(line.strip().replaceAll("\\s+", " "));
                } else if (line.matches(" \\d+: .*")) {
                    acl = true;
                }
            }
            // Reading attributes off Linux opens the path, which waits on a FIFO.
            String xattrs = MacProbe.MAC ? String.join(", ", attributes)
                    : type.equals("other") ? "-"
                    : MacProbe.outcome(() -> Files.getFileAttributeView(path, UserDefinedFileAttributeView.class,
                            LinkOption.NOFOLLOW_LINKS).list());
            String resource = xattrs.contains("com.apple.ResourceFork")
                    ? MacProbe.outcome(() -> Arrays.hashCode(Files.readAllBytes(path.resolve("..namedfork/rsrc"))))
                    : "-";
            String flags = MacProbe.output("/usr/bin/stat", "-f", "%Sf", name);
            String links = MacProbe.outcome(() -> Files.getAttribute(path, "unix:nlink", LinkOption.NOFOLLOW_LINKS));
            return new Snapshot(type, content, PosixFilePermissions.toString(posix.permissions()),
                    basic.lastModifiedTime(), basic.lastAccessTime(), basic.creationTime(), xattrs, resource, acl,
                    flags, links);
        }

        String against(Snapshot source) {
            return type
                    + "; content " + (content.equals(source.content) ? "same" : content)
                    + "; mode " + (mode.equals(source.mode) ? "same" : mode)
                    + "; modified " + (modified.equals(source.modified) ? "same" : "new")
                    + "; accessed " + (accessed.equals(source.accessed) ? "same" : "new")
                    + "; created " + (created.equals(source.created) ? "same"
                            : created.equals(modified) && modified.equals(source.modified) ? "as modified" : "new")
                    + "; xattrs [" + xattrs + "]"
                    + (source.resource.equals("-") ? ""
                            : "; resource fork " + (resource.equals(source.resource) ? "same" : "lost or changed"))
                    + "; acl " + (acl ? "yes" : "no") + "/" + (source.acl ? "yes" : "no")
                    + "; flags " + flags + "/" + source.flags
                    + (source.links.equals("1") || source.type.equals("folder") ? "" : "; links " + links);
        }
    }

    /** Replacing a target that is a link, a folder or a decorated file, and what survives beside it. */
    private static void replace(String name, Path volume) {
        for (String targetKind : List.of("decorated", "locked", "link-to-file", "link-to-folder", "empty-folder",
                "full-folder", "fifo")) {
            for (Op op : Op.values()) {
                MacProbe.ask(name + "." + targetKind + "." + op, () -> {
                    Path from = fresh(root);
                    Path to = fresh(volume);
                    Path source = Files.writeString(from.resolve("s"), "new");
                    Path victim = Files.createDirectory(to.resolve("victim"));
                    Path victimFile = Files.writeString(victim.resolve("kept"), "kept");
                    Path target = to.resolve("t");
                    switch (targetKind) {
                        case "decorated" -> {
                            Files.writeString(target, "old");
                            decorate(target);
                        }
                        case "locked" -> {
                            Files.writeString(target, "old");
                            MacProbe.run("/usr/bin/chflags", "uchg", target.toString());
                        }
                        case "link-to-file" -> Files.createSymbolicLink(target, victimFile);
                        case "link-to-folder" -> Files.createSymbolicLink(target, victim);
                        case "empty-folder" -> Files.createDirectory(target);
                        case "full-folder" -> {
                            Files.createDirectory(target);
                            Files.writeString(target.resolve("inside"), "old");
                        }
                        default -> MacProbe.run("/usr/bin/mkfifo", target.toString());
                    }
                    Snapshot before = Snapshot.of(source);
                    String result = MacProbe.releasing(source, () -> switch (op) {
                        case COPY -> Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                        case COPY_WITH_ATTRIBUTES -> Files.copy(source, target,
                                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                        case MOVE -> Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
                    });
                    String after = Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                            ? Snapshot.of(target).against(before) : "target gone";
                    return result + "; source " + (Files.exists(source) ? "kept" : "gone")
                            + "; folder " + MacProbe.names(to)
                            + "; victim " + MacProbe.outcome(() -> Files.readString(victimFile))
                            + "; " + after;
                });
            }
        }
    }
}

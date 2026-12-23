import java.io.IOException;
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
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.UserDefinedFileAttributeView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a copy and a move keep, within the work volume and onto another. {@code java MacCopy WORK
 * TARGET}, from the work folder. A source is never read before it is transferred, and a target's
 * times are read before its content.
 */
public class MacCopy {
    private static final FileTime OLD = FileTime.from(Instant.parse("2001-02-03T04:05:06.123456789Z"));
    private static final FileTime OLDER = FileTime.from(Instant.parse("1999-01-01T00:00:00.5Z"));
    private static final LinkOption NOFOLLOW = LinkOption.NOFOLLOW_LINKS;
    private static final String DATA = "data";
    private static final String BIG = DATA.repeat(20000);
    private static Path from;
    private static Path to;
    private static int cases;

    private enum Kind {
        FILE, LOCKED, APPEND_ONLY, UNREADABLE, COMPRESSED, LINK, EMPTY_FOLDER, FIFO, SOCKET
    }

    private enum Op {
        COPY, COPY_WITH_ATTRIBUTES, MOVE
    }

    /** An extended attribute a source is given, and its value in hexadecimal. */
    private enum Attribute {
        NOTE("org.example.note", "note"),
        NEVER("org.example.never#N", "note"),
        QUARANTINE("com.apple.quarantine", "0081;00000000;Probe;"),
        FINDERINFO("com.apple.FinderInfo", "AAAAAAAA" + "\0".repeat(24)),
        RESOURCEFORK("com.apple.ResourceFork", "resource".repeat(2500)),
        ONLINK("org.example.onlink", "note");

        final String name;
        final byte[] value;

        Attribute(String name, String value) {
            this.name = name;
            this.value = value.getBytes(StandardCharsets.US_ASCII);
        }

        String label() {
            return "xattr." + name().toLowerCase(java.util.Locale.ROOT);
        }

        String hex() {
            return HexFormat.of().formatHex(value);
        }
    }

    /** What a read of an attribute gave. Both parts are null when there is no such attribute. */
    private record Read(String hex, String failure) {
    }

    public static void main(String[] args) throws Exception {
        from = Files.createTempDirectory(Path.of(args[0]), "p");
        to = Files.createTempDirectory(Path.of(args[1]), "p");
        for (Kind kind : Kind.values()) {
            for (Op op : Op.values()) {
                MacProbe.probe("copy." + kind + "." + op, probe -> transfer(probe, kind, op));
            }
        }
    }

    private static void transfer(MacProbe.Probe probe, Kind kind, Op op) throws Exception {
        int number = ++cases;
        Path source = Files.createDirectory(from.resolve("c" + number)).resolve("s");
        Path target = Files.createDirectory(to.resolve("t" + number)).resolve("t");
        make(kind, source);
        List<Attribute> given = attributes(kind);
        Look before = Look.at(source, given);
        probe.ready();
        CopyOption[] options = options(kind, op);
        String result = MacProbe.releasing(probe,
                () -> op == Op.MOVE ? Files.move(source, target) : Files.copy(source, target, options),
                source, target);
        probe.fact("result", result);
        if (result.equals("unfinished")) {
            return;
        }
        probe.fact("source-kept", MacProbe.there(source));
        String type = type(target);
        probe.fact("target", type);
        if (type.equals("none") || type.equals("unknown")) {
            return;
        }
        Look after = Look.at(target, given);
        probe.fact("mode", after.mode.equals(before.mode) ? "same" : after.mode);
        probe.fact("modified", kept(after.modified, before.modified));
        probe.fact("accessed", kept(after.accessed, before.accessed));
        probe.fact("created", after.created.equals(before.created) ? "kept"
                : after.created.equals(after.modified) && after.modified.equals(before.modified) ? "as-modified"
                : kept(after.created, before.created));
        if (MacProbe.MAC) {
            probe.fact("source-flags", before.flags);
            probe.fact("flags", after.flags);
        }
        for (Attribute attribute : given) {
            compare(probe, attribute, before.attributes.get(attribute), after.attributes.get(attribute));
        }
        if (MacProbe.MAC && decorated(kind)) {
            probe.fact("acl", !denies(before.acl) ? "setup failed"
                    : after.acl.equals(before.acl) ? "kept"
                    : after.acl.isEmpty() ? "lost" : "changed to " + after.acl);
        }
        content(probe, kind, type, target);
    }

    private static void compare(MacProbe.Probe probe, Attribute attribute, Read source, Read target) {
        String label = attribute.label();
        if (source.hex == null) {
            probe.fact(label, "setup failed");
            return;
        }
        if (!source.hex.equals(attribute.hex())) {
            probe.fact(label + ".source", "not as given");
        }
        probe.fact(label, target.failure != null ? "unreadable: " + target.failure
                : target.hex == null ? "lost" : target.hex.equals(source.hex) ? "kept" : "changed");
    }

    private static void content(MacProbe.Probe probe, Kind kind, String type, Path target) {
        try {
            switch (type) {
                case "file" -> {
                    if (!Files.isReadable(target)) {
                        MacProbe.chmod(target, "rw-------");
                    }
                    String expected = kind == Kind.COMPRESSED ? BIG
                            : kind == Kind.FIFO || kind == Kind.SOCKET ? "" : DATA;
                    String text = Files.readString(target, StandardCharsets.ISO_8859_1);
                    probe.fact("content", text.equals(expected) ? "same" : text.isEmpty() ? "empty" : "different");
                }
                case "link" -> {
                    boolean same = Files.readSymbolicLink(target).toString().equals("linked");
                    probe.fact("content", same ? "same" : "different");
                }
                case "folder" -> probe.fact("content", MacProbe.names(target).isEmpty() ? "empty" : "different");
                default -> {
                }
            }
        } catch (IOException e) {
            probe.fact("content", "unreadable: " + MacProbe.thrown(e));
        }
    }

    /** Only an old time can be told apart from the time of the transfer, so only it may be rounded. */
    private static String kept(FileTime after, FileTime before) {
        if (after.equals(before)) {
            return "kept";
        }
        boolean old = before.toInstant().isBefore(Instant.now().minusSeconds(3600));
        return old && MacProbe.near(after, before) ? "kept-rounded" : "new";
    }

    private static String type(Path path) throws IOException {
        String there = MacProbe.there(path);
        if (!there.equals("yes")) {
            return there.equals("no") ? "none" : "unknown";
        }
        BasicFileAttributes basic = Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW);
        if (basic.isSymbolicLink()) {
            return "link";
        }
        if (basic.isDirectory()) {
            return "folder";
        }
        if (basic.isRegularFile()) {
            return "file";
        }
        return MacProbe.isFifo(path) ? "fifo" : "socket";
    }

    private static CopyOption[] options(Kind kind, Op op) {
        List<CopyOption> options = new ArrayList<>();
        if (op == Op.COPY_WITH_ATTRIBUTES) {
            options.add(StandardCopyOption.COPY_ATTRIBUTES);
        }
        if (kind == Kind.LINK) {
            options.add(NOFOLLOW);
        }
        return options.toArray(new CopyOption[0]);
    }

    /** Whether a case has permissions, attributes, an ACL and flags of its own. */
    private static boolean decorated(Kind kind) {
        return kind == Kind.FILE || kind == Kind.EMPTY_FOLDER;
    }

    /** The extended attributes a case sets on its source. */
    private static List<Attribute> attributes(Kind kind) {
        if (kind == Kind.LINK) {
            return MacProbe.MAC ? List.of(Attribute.ONLINK) : List.of();
        }
        if (!decorated(kind)) {
            return List.of();
        }
        if (!MacProbe.MAC) {
            return List.of(Attribute.NOTE);
        }
        List<Attribute> attributes = new ArrayList<>(
                List.of(Attribute.NOTE, Attribute.NEVER, Attribute.QUARANTINE, Attribute.FINDERINFO));
        if (kind == Kind.FILE) {
            attributes.add(Attribute.RESOURCEFORK);
        }
        return attributes;
    }

    private static boolean denies(List<String> acl) {
        return acl.stream().anyMatch(entry -> entry.contains("deny chown"));
    }

    private static void make(Kind kind, Path path) throws Exception {
        Path folder = path.getParent();
        switch (kind) {
            case FILE -> {
                Files.writeString(path, DATA);
                decorate(kind, path);
            }
            case LOCKED, APPEND_ONLY -> {
                Files.writeString(path, DATA);
                setTimes(path);
                MacProbe.setFlag(kind == Kind.LOCKED ? "uchg" : "uappnd", path);
            }
            case UNREADABLE -> {
                Files.writeString(path, DATA);
                setTimes(path);
                MacProbe.close(path);
            }
            case COMPRESSED -> {
                MacProbe.requireMac();
                Path plain = Files.writeString(folder.resolve("plain"), BIG);
                MacProbe.must("/usr/bin/ditto", "--hfsCompression", plain.toString(), path.toString());
                MacProbe.require(MacProbe.flags(path).contains("compressed"), "compressed");
                setTimes(path);
            }
            case LINK -> {
                Files.writeString(folder.resolve("linked"), DATA);
                Files.createSymbolicLink(path, Path.of("linked"));
                if (MacProbe.MAC) {
                    MacProbe.run("/usr/bin/xattr", "-s", "-wx", Attribute.ONLINK.name, Attribute.ONLINK.hex(),
                            path.toString());
                }
                setTimes(path);
            }
            case EMPTY_FOLDER -> {
                Files.createDirectory(path);
                decorate(kind, path);
            }
            case FIFO -> {
                MacProbe.must("/usr/bin/mkfifo", path.toString());
                MacProbe.require(MacProbe.isFifo(path), "fifo");
            }
            case SOCKET -> {
                // A relative name keeps the address within the system's short limit.
                Path relative = Path.of("").toAbsolutePath().relativize(path);
                ServerSocketChannel.open(StandardProtocolFamily.UNIX)
                        .bind(UnixDomainSocketAddress.of(relative)).close();
                MacProbe.require(type(path).equals("socket"), "socket");
            }
        }
    }

    /** Permissions, extended attributes, an ACL, flags and old times. */
    private static void decorate(Kind kind, Path path) throws Exception {
        String name = path.toString();
        MacProbe.chmod(path, "rwxr-x--x");
        MacProbe.require(MacProbe.mode(path).equals("rwxr-x--x"), "mode");
        if (MacProbe.MAC) {
            // An attribute or ACL entry that fails here shows as a failed setup of its own.
            for (Attribute attribute : attributes(kind)) {
                MacProbe.run("/usr/bin/xattr", "-wx", attribute.name, attribute.hex(), name);
            }
            MacProbe.run("/bin/chmod", "+a", "everyone deny chown", name);
            MacProbe.must("/usr/bin/chflags", "hidden,nodump", name);
            List<String> flags = List.of(MacProbe.flags(path).split(","));
            MacProbe.require(flags.contains("hidden") && flags.contains("nodump"), "flags");
        } else {
            Files.getFileAttributeView(path, UserDefinedFileAttributeView.class)
                    .write(Attribute.NOTE.name, ByteBuffer.wrap(Attribute.NOTE.value));
        }
        setTimes(path);
    }

    private static void setTimes(Path path) throws IOException {
        var view = Files.getFileAttributeView(path, BasicFileAttributeView.class, NOFOLLOW);
        view.setTimes(OLD, OLD, OLDER);
        MacProbe.require(MacProbe.near(view.readAttributes().lastModifiedTime(), OLD), "modified time");
    }

    /** What a path holds besides its content, read without following a link. */
    private record Look(String mode, FileTime modified, FileTime accessed, FileTime created, String flags,
            List<String> acl, Map<Attribute, Read> attributes) {
        static Look at(Path path, List<Attribute> given) throws Exception {
            BasicFileAttributes basic = Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW);
            String mode = MacProbe.mode(path, NOFOLLOW);
            Map<Attribute, Read> attributes = new LinkedHashMap<>();
            for (Attribute attribute : given) {
                attributes.put(attribute, read(path, attribute));
            }
            return new Look(mode, basic.lastModifiedTime(), basic.lastAccessTime(), basic.creationTime(),
                    MacProbe.MAC ? MacProbe.flags(path) : "-", MacProbe.MAC ? MacProbe.acl(path) : List.of(),
                    attributes);
        }

        private static Read read(Path path, Attribute attribute) throws Exception {
            if (MacProbe.MAC) {
                MacProbe.Ran ran = MacProbe.run("/usr/bin/xattr", "-s", "-px", attribute.name, path.toString());
                if (ran.status() == 0) {
                    return new Read(ran.output().replaceAll("\\s", "").toLowerCase(java.util.Locale.ROOT), null);
                }
                boolean none = ran.output().contains("No such xattr");
                return new Read(null, none ? null : "status " + ran.status() + " " + ran.output().strip());
            }
            try {
                var view = Files.getFileAttributeView(path, UserDefinedFileAttributeView.class, NOFOLLOW);
                ByteBuffer value = ByteBuffer.allocate(64);
                view.read(attribute.name, value);
                return new Read(HexFormat.of().formatHex(value.array(), 0, value.position()), null);
            } catch (IOException e) {
                MacProbe.detail(e);
                String reason = String.valueOf(MacProbe.reason(e));
                return new Read(null, reason.contains("No data available") ? null : reason);
            }
        }
    }
}

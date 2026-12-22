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
        FILE, LOCKED, APPEND_ONLY, UNREADABLE, COMPRESSED, LINK, DANGLING_LINK, EMPTY_FOLDER,
        LOCKED_FOLDER, FULL_FOLDER, FIFO, SOCKET, HARD_LINKED
    }

    private enum Op {
        COPY, COPY_WITH_ATTRIBUTES, MOVE
    }

    public static void main(String[] args) throws Exception {
        Path work = MacProbe.folder(args[0]);
        Path volume = MacProbe.folder(args[1]);
        from = Files.createTempDirectory(work, "p");
        to = Files.createTempDirectory(volume, "p");
        for (Kind kind : Kind.values()) {
            for (Op op : Op.values()) {
                MacProbe.probe("copy." + kind + "." + op, probe -> transfer(probe, kind, op));
            }
        }
        for (String target : List.of("decorated", "locked", "link-to-file", "link-to-folder", "empty-folder",
                "full-folder", "fifo")) {
            for (Op op : Op.values()) {
                MacProbe.probe("replace." + target + "." + op, probe -> replace(probe, target, op));
            }
        }
    }

    private static void transfer(MacProbe.Probe probe, Kind kind, Op op) throws Exception {
        int number = ++cases;
        Path source = Files.createDirectory(from.resolve("c" + number)).resolve("s");
        Path target = Files.createDirectory(to.resolve("t" + number)).resolve("t");
        make(kind, source);
        Look before = Look.at(source, names(kind));
        probe.ready();
        boolean link = kind == Kind.LINK || kind == Kind.DANGLING_LINK;
        String result = MacProbe.releasing(probe, () -> switch (op) {
            case COPY -> Files.copy(source, target, options(link));
            case COPY_WITH_ATTRIBUTES -> Files.copy(source, target,
                    options(link, StandardCopyOption.COPY_ATTRIBUTES));
            case MOVE -> Files.move(source, target);
        }, source, target);
        probe.fact("result", result);
        if (result.equals("unfinished")) {
            return;
        }
        probe.fact("source", Files.exists(source, NOFOLLOW) ? "kept" : "gone");
        String type = type(target);
        probe.fact("target", type);
        if (type.equals("none")) {
            return;
        }
        Look after = Look.at(target, names(kind));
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
        for (String name : names(kind)) {
            probe.fact("xattr." + name, compare(before.attributes.get(name), after.attributes.get(name)));
        }
        if (MacProbe.MAC && !names(kind).isEmpty() && kind != Kind.LINK) {
            probe.fact("acl", before.acl.isEmpty() ? "setup failed"
                    : after.acl.isEmpty() ? "lost" : after.acl.equals(before.acl) ? "kept" : "changed");
        }
        if (kind == Kind.HARD_LINKED) {
            probe.fact("links", Files.getAttribute(target, "unix:nlink", NOFOLLOW));
        }
        content(probe, kind, type, target);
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
                    String expected = kind == Kind.DANGLING_LINK ? "nowhere" : "linked";
                    boolean same = Files.readSymbolicLink(target).toString().equals(expected);
                    probe.fact("content", same ? "same" : "different");
                }
                case "folder" -> {
                    List<String> expected = kind == Kind.FULL_FOLDER ? List.of("inside") : List.of();
                    List<String> found = MacProbe.names(target);
                    probe.fact("content", found.equals(expected) ? "same" : found.isEmpty() ? "empty" : "different");
                }
                default -> {
                }
            }
        } catch (IOException e) {
            MacProbe.detail(e);
            probe.fact("content", "unreadable");
        }
    }

    /** Only an old time can be told apart from the time of the transfer, so only it may be rounded. */
    private static String kept(FileTime after, FileTime before) {
        if (after.equals(before)) {
            return "kept";
        }
        boolean old = before.toInstant().isBefore(Instant.now().minusSeconds(3600));
        return old && MacProbe.time(after, before, null, null).equals("as-set-rounded") ? "kept-rounded" : "new";
    }

    private static String compare(String source, String target) {
        return source == null ? "setup failed" : target == null ? "lost" : source.equals(target) ? "kept" : "changed";
    }

    private static String type(Path path) throws IOException {
        if (!Files.exists(path, NOFOLLOW)) {
            return "none";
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

    private static CopyOption[] options(boolean link, CopyOption... more) {
        List<CopyOption> options = new ArrayList<>(List.of(more));
        if (link) {
            options.add(NOFOLLOW);
        }
        return options.toArray(new CopyOption[0]);
    }

    /** The extended attributes a case sets on its source. */
    private static List<String> names(Kind kind) {
        if (kind == Kind.LINK) {
            return MacProbe.MAC ? List.of("onlink") : List.of();
        }
        if (kind != Kind.FILE && kind != Kind.EMPTY_FOLDER) {
            return List.of();
        }
        if (!MacProbe.MAC) {
            return List.of("note");
        }
        List<String> names = new ArrayList<>(List.of("note", "never", "quarantine", "finderinfo"));
        if (kind == Kind.FILE) {
            names.add("resourcefork");
        }
        return names;
    }

    private static String attributeName(String label) {
        return switch (label) {
            case "note" -> "org.example.note";
            case "never" -> "org.example.never#N";
            case "onlink" -> "org.example.onlink";
            case "quarantine" -> "com.apple.quarantine";
            case "finderinfo" -> "com.apple.FinderInfo";
            case "resourcefork" -> "com.apple.ResourceFork";
            default -> throw new AssertionError(label);
        };
    }

    private static void make(Kind kind, Path path) throws Exception {
        Path folder = path.getParent();
        switch (kind) {
            case FILE -> {
                Files.writeString(path, DATA);
                decorate(path);
            }
            case LOCKED, APPEND_ONLY -> {
                Files.writeString(path, DATA);
                setTimes(path);
                MacProbe.setFlag(kind == Kind.LOCKED ? "uchg" : "uappnd", path);
            }
            case UNREADABLE -> {
                Files.writeString(path, DATA);
                setTimes(path);
                MacProbe.chmod(path, "---------");
                MacProbe.require(MacProbe.mode(path).equals("---------") && !Files.isReadable(path), "mode 000");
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
                    MacProbe.run("/usr/bin/xattr", "-s", "-w", attributeName("onlink"), "note", path.toString());
                }
                setTimes(path);
            }
            case DANGLING_LINK -> Files.createSymbolicLink(path, Path.of("nowhere"));
            case EMPTY_FOLDER -> {
                Files.createDirectory(path);
                decorate(path);
            }
            case LOCKED_FOLDER -> {
                Files.createDirectory(path);
                setTimes(path);
                MacProbe.setFlag("uchg", path);
            }
            case FULL_FOLDER -> {
                Files.createDirectory(path);
                Files.writeString(path.resolve("inside"), DATA);
                setTimes(path);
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
            case HARD_LINKED -> {
                Files.writeString(path, DATA);
                Files.createLink(folder.resolve("other"), path);
                setTimes(path);
            }
        }
    }

    /**
     * Permissions, extended attributes, an ACL, flags and old times. A volume may refuse any of
     * them, and {@link Look} shows which ones took.
     */
    private static void decorate(Path path) throws Exception {
        String name = path.toString();
        try {
            MacProbe.chmod(path, "rwxr-x--x");
        } catch (IOException e) {
            MacProbe.detail(e);
        }
        if (MacProbe.MAC) {
            MacProbe.run("/usr/bin/xattr", "-w", attributeName("note"), "note", name);
            MacProbe.run("/usr/bin/xattr", "-w", attributeName("never"), "note", name);
            MacProbe.run("/usr/bin/xattr", "-w", attributeName("quarantine"), "0081;00000000;Probe;", name);
            MacProbe.run("/usr/bin/xattr", "-wx", attributeName("finderinfo"),
                    "41".repeat(8) + "00".repeat(24), name);
            if (!Files.isDirectory(path)) {
                MacProbe.run("/usr/bin/xattr", "-w", attributeName("resourcefork"),
                        "resource".repeat(2500), name);
            }
            MacProbe.run("/bin/chmod", "+a", "everyone deny chown", name);
            MacProbe.run("/usr/bin/chflags", "hidden,nodump", name);
        } else {
            Files.getFileAttributeView(path, UserDefinedFileAttributeView.class)
                    .write("note", ByteBuffer.wrap("note".getBytes(StandardCharsets.US_ASCII)));
        }
        setTimes(path);
    }

    private static void setTimes(Path path) {
        try {
            Files.getFileAttributeView(path, BasicFileAttributeView.class, NOFOLLOW).setTimes(OLD, OLD, OLDER);
        } catch (IOException e) {
            MacProbe.detail(e);
        }
    }

    /** What a path holds besides its content, read without following a link. */
    private record Look(String mode, FileTime modified, FileTime accessed, FileTime created, String flags,
            List<String> acl, Map<String, String> attributes) {
        static Look at(Path path, List<String> names) throws Exception {
            BasicFileAttributes basic = Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW);
            String mode = MacProbe.mode(path, NOFOLLOW);
            Map<String, String> attributes = new LinkedHashMap<>();
            for (String name : names) {
                String value = read(path, name);
                if (value != null) {
                    attributes.put(name, value);
                }
            }
            return new Look(mode, basic.lastModifiedTime(), basic.lastAccessTime(), basic.creationTime(),
                    MacProbe.MAC ? MacProbe.flags(path) : "-", MacProbe.MAC ? MacProbe.acl(path) : List.of(),
                    attributes);
        }

        /** An attribute's value, or null when the path has none that can be read. */
        private static String read(Path path, String label) throws Exception {
            if (MacProbe.MAC) {
                MacProbe.Ran ran = MacProbe.run("/usr/bin/xattr", "-s", "-px", attributeName(label), path.toString());
                return ran.status() == 0 ? ran.output().replaceAll("\\s", "") : null;
            }
            try {
                var view = Files.getFileAttributeView(path, UserDefinedFileAttributeView.class, NOFOLLOW);
                ByteBuffer value = ByteBuffer.allocate(64);
                view.read(label, value);
                return new String(value.array(), 0, value.position(), StandardCharsets.US_ASCII);
            } catch (IOException e) {
                MacProbe.detail(e);
                return null;
            }
        }
    }

    /** Replacing a target that is a link, a folder or a decorated file, and what survives beside it. */
    private static void replace(MacProbe.Probe probe, String kind, Op op) throws Exception {
        int number = ++cases;
        Path source = Files.createDirectory(from.resolve("c" + number)).resolve("s");
        Path folder = Files.createDirectory(to.resolve("t" + number));
        Path victim = Files.createDirectory(folder.resolve("victim"));
        Path victimFile = Files.writeString(victim.resolve("kept"), "kept");
        Path target = folder.resolve("t");
        Files.writeString(source, "new");
        List<String> attributes = kind.equals("decorated") ? names(Kind.FILE) : List.of();
        switch (kind) {
            case "decorated" -> {
                Files.writeString(target, "old");
                decorate(target);
            }
            case "locked" -> {
                Files.writeString(target, "old");
                MacProbe.setFlag("uchg", target);
            }
            case "link-to-file" -> Files.createSymbolicLink(target, victimFile);
            case "link-to-folder" -> Files.createSymbolicLink(target, victim);
            case "empty-folder" -> Files.createDirectory(target);
            case "full-folder" -> {
                Files.createDirectory(target);
                Files.writeString(target.resolve("inside"), "old");
            }
            case "fifo" -> {
                MacProbe.must("/usr/bin/mkfifo", target.toString());
                MacProbe.require(MacProbe.isFifo(target), "fifo");
            }
            default -> throw new AssertionError(kind);
        }
        Look old = Look.at(target, attributes);
        Look fresh = Look.at(source, List.of());
        probe.ready();
        String result = MacProbe.releasing(probe, () -> switch (op) {
            case COPY -> Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            case COPY_WITH_ATTRIBUTES -> Files.copy(source, target,
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            case MOVE -> Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }, source, target);
        probe.fact("result", result);
        if (result.equals("unfinished")) {
            return;
        }
        probe.fact("source", Files.exists(source, NOFOLLOW) ? "kept" : "gone");
        probe.fact("victim", !Files.exists(victimFile) ? "gone"
                : Files.readString(victimFile).equals("kept") ? "intact" : "changed");
        List<String> extra = new ArrayList<>(MacProbe.names(folder));
        extra.removeAll(List.of("t", "victim"));
        probe.fact("extra-files", MacProbe.yes(!extra.isEmpty()));
        String type = type(target);
        probe.fact("target", type);
        if (type.equals("none")) {
            return;
        }
        Look after = Look.at(target, attributes);
        probe.fact("mode", after.mode);
        probe.fact("created", after.created.equals(old.created) ? "old-target"
                : after.created.equals(fresh.created) ? "source" : "new");
        probe.fact("modified", after.modified.equals(fresh.modified) ? "source"
                : after.modified.equals(old.modified) ? "old-target" : "new");
        if (MacProbe.MAC) {
            probe.fact("flags", after.flags);
        }
        for (String name : attributes) {
            String value = after.attributes.get(name);
            probe.fact("xattr." + name, old.attributes.get(name) == null ? "setup failed"
                    : value == null ? "gone" : value.equals(old.attributes.get(name)) ? "old-target" : "changed");
        }
        if (MacProbe.MAC && kind.equals("decorated")) {
            probe.fact("acl", old.acl.isEmpty() ? "setup failed"
                    : after.acl.isEmpty() ? "gone" : after.acl.equals(old.acl) ? "old-target" : "changed");
        }
        if (type.equals("file") && Files.isReadable(target)) {
            String text = Files.readString(target, StandardCharsets.ISO_8859_1);
            probe.fact("content", text.equals("new") ? "new" : text.equals("old") ? "old"
                    : text.isEmpty() ? "empty" : "different");
        }
    }
}

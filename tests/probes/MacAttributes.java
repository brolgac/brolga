import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.file.FileStore;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Attributes and creation time, links, the file store, exceptions and name limits. {@code java
 * MacAttributes FOLDER}, once for each volume, from the work folder.
 */
public class MacAttributes {
    private static final FileTime OLD = FileTime.from(Instant.parse("2001-02-03T04:05:06.123456789Z"));
    private static final FileTime OLDER = FileTime.from(Instant.parse("1999-01-01T00:00:00.555555555Z"));
    private static final FileTime LATER = FileTime.from(Instant.parse("2010-01-01T00:00:00.25Z"));
    private static final LinkOption NOFOLLOW = LinkOption.NOFOLLOW_LINKS;
    private static final String EXTENSIONS =
            "txt htm html css csv js md markdown json xml pdf ps eps rtf wasm bin zip gz tar 7z rar jar "
            + "doc xls ppt docx xlsx pptx odt ods odp png jpg jpeg gif svg webp bmp tif tiff mp3 m4a ogg wav "
            + "flac mp4 mpg mpeg webm mov java class sh c h py rs toml yaml yml heic avif log TXT";
    private static Path root;
    private static int count;

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory(MacProbe.folder(args[0]), "a");
        times();
        links();
        stores();
        contentTypes();
        exceptions();
        limits();
    }

    /** A path in the probe folder that nothing uses yet. */
    private static synchronized Path unused() {
        return root.resolve("f" + ++count);
    }

    private static Path file() throws IOException {
        return Files.writeString(unused(), "data");
    }

    private static FileTime created(Path path) throws IOException {
        return (FileTime) Files.getAttribute(path, "creationTime", NOFOLLOW);
    }

    private static FileTime modified(Path path) throws IOException {
        return Files.getLastModifiedTime(path, NOFOLLOW);
    }

    private static BasicFileAttributeView view(Path path) {
        return Files.getFileAttributeView(path, BasicFileAttributeView.class, NOFOLLOW);
    }

    private interface OnFile {
        void run(MacProbe.Probe probe, Path file) throws Exception;
    }

    /** A probe on a new file. */
    private static void onFile(String name, OnFile ask) {
        MacProbe.probe(name, probe -> {
            ask.run(probe, file());
        });
    }

    // ---- times -----------------------------------------------------------------

    private static void times() {
        MacProbe.probe("view.names", probe -> {
            probe.ready();
            probe.fact("", String.join(",", new TreeSet<>(FileSystems.getDefault().supportedFileAttributeViews())));
        });
        onFile("time.created-equals-modified-when-new", (probe, f) -> {
            probe.ready();
            probe.fact("", MacProbe.yes(created(f).equals(modified(f))));
        });
        onFile("time.created-after-a-write", (probe, f) -> {
            FileTime before = created(f);
            probe.ready();
            Thread.sleep(1100);
            Files.writeString(f, "more");
            probe.fact("created", created(f).equals(before) ? "unchanged" : "other");
            probe.fact("modified", modified(f).equals(before) ? "unchanged" : "other");
        });
        onFile("time.set-modified-older", (probe, f) -> {
            FileTime before = created(f);
            probe.ready();
            Files.setLastModifiedTime(f, OLD);
            probe.fact("modified", MacProbe.time(modified(f), OLD, null, null));
            probe.fact("created", MacProbe.time(created(f), null, before, modified(f)));
        });
        onFile("time.setTimes-created-older", (probe, f) -> {
            FileTime before = created(f);
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                view(f).setTimes(null, null, OLDER);
                return null;
            }));
            probe.fact("created", MacProbe.time(created(f), OLDER, before, modified(f)));
        });
        onFile("time.setTimes-created-after-modified", (probe, f) -> {
            Files.setLastModifiedTime(f, OLD);
            FileTime before = created(f);
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                view(f).setTimes(null, null, LATER);
                return null;
            }));
            probe.fact("created", MacProbe.time(created(f), LATER, before, modified(f)));
            probe.fact("modified", MacProbe.time(modified(f), OLD, null, null));
        });
        onFile("time.setTimes-all-three", (probe, f) -> {
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                view(f).setTimes(LATER, OLD, OLDER);
                return null;
            }));
            BasicFileAttributes a = Files.readAttributes(f, BasicFileAttributes.class);
            probe.fact("modified", MacProbe.time(a.lastModifiedTime(), LATER, null, null));
            probe.fact("accessed", MacProbe.time(a.lastAccessTime(), OLD, null, null));
            probe.fact("created", MacProbe.time(a.creationTime(), OLDER, null, a.lastModifiedTime()));
        });
        onFile("time.setAttribute-creationTime", (probe, f) -> {
            FileTime before = created(f);
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> Files.setAttribute(f, "creationTime", OLDER)));
            probe.fact("created", MacProbe.time(created(f), OLDER, before, modified(f)));
        });
        onFile("time.before-1970", (probe, f) -> {
            FileTime time = FileTime.from(Instant.parse("1960-01-01T00:00:00.5Z"));
            FileTime before = created(f);
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> Files.setLastModifiedTime(f, time)));
            probe.fact("modified", MacProbe.time(modified(f), time, null, null));
            probe.fact("created", MacProbe.time(created(f), null, before, modified(f)));
        });
        onFile("time.link-setTimes-nofollow", (probe, f) -> {
            Path link = Files.createSymbolicLink(unused(), f);
            FileTime target = modified(f);
            FileTime before = created(link);
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                view(link).setTimes(OLD, null, OLDER);
                return null;
            }));
            probe.fact("link-modified", MacProbe.time(modified(link), OLD, null, null));
            probe.fact("link-created", MacProbe.time(created(link), OLDER, before, modified(link)));
            probe.fact("target", modified(f).equals(target) ? "unchanged" : "other");
        });
        MacProbe.probe("time.secure-stream-setTimes-created", probe -> {
            Path folder = Files.createDirectory(unused());
            Path f = Files.createFile(folder.resolve("f"));
            FileTime before = created(f);
            try (var stream = Files.newDirectoryStream(folder)) {
                if (!(stream instanceof SecureDirectoryStream<Path> secure)) {
                    throw new MacProbe.Unsupported();
                }
                probe.ready();
                probe.fact("result", MacProbe.outcome(() -> {
                    secure.getFileAttributeView(Path.of("f"), BasicFileAttributeView.class)
                            .setTimes(null, null, OLDER);
                    return null;
                }));
            }
            probe.fact("created", MacProbe.time(created(f), OLDER, before, modified(f)));
        });
        for (String[] device : new String[][] {{"dev-null", "/dev/null"}, {"dev", "/dev"}, {"root", "/"}}) {
            MacProbe.probe("time.of-" + device[0], probe -> {
                Path p = Path.of(device[1]);
                probe.ready();
                probe.fact("created-equals-modified", MacProbe.yes(created(p).equals(modified(p))));
                probe.fact("created-is-epoch", MacProbe.yes(created(p).toMillis() == 0));
            });
        }
        MacProbe.probe("time.of-fifo", probe -> {
            Path p = unused();
            MacProbe.must("/usr/bin/mkfifo", p.toString());
            MacProbe.require(MacProbe.isFifo(p), "fifo");
            probe.ready();
            String result = MacProbe.releasing(probe, () -> {
                view(p).setTimes(OLD, null, null);
                return null;
            }, p);
            probe.fact("result", result);
            if (!result.equals("unfinished")) {
                probe.fact("modified", MacProbe.time(modified(p), OLD, null, null));
            }
        });
        onFile("time.set-on-mode-000", (probe, f) -> {
            MacProbe.chmod(f, "---------");
            MacProbe.require(!Files.isReadable(f), "mode 000");
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> Files.setLastModifiedTime(f, OLD)));
            probe.fact("modified", MacProbe.time(modified(f), OLD, null, null));
        });
        onSocket("time.set-on-socket", (probe, socket) -> {
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> Files.setLastModifiedTime(socket, OLD)));
            probe.fact("modified", MacProbe.time(modified(socket), OLD, null, null));
        });
        onFile("time.chmod-on-mode-000", (probe, f) -> {
            MacProbe.chmod(f, "---------");
            MacProbe.require(!Files.isReadable(f), "mode 000");
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                MacProbe.chmod(f, "rw-------");
                return null;
            }));
            probe.fact("mode", MacProbe.mode(f));
        });
        onSocket("time.chmod-on-socket", (probe, socket) -> {
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> {
                MacProbe.chmod(socket, "rwx--x---");
                return null;
            }));
            probe.fact("mode", MacProbe.mode(socket));
        });
    }

    private static void onSocket(String name, OnFile ask) {
        MacProbe.probe(name, probe -> {
            Path socket = unused();
            // A relative name keeps the address within the system's short limit.
            ServerSocketChannel.open(StandardProtocolFamily.UNIX)
                    .bind(UnixDomainSocketAddress.of(Path.of("").toAbsolutePath().relativize(socket))).close();
            ask.run(probe, socket);
        });
    }

    // ---- links -----------------------------------------------------------------

    private static void links() {
        onFile("link.read", (probe, f) -> {
            Path link = Files.createSymbolicLink(unused(), f.getFileName());
            probe.ready();
            probe.fact("", Files.readSymbolicLink(link).equals(f.getFileName()) ? "as-made" : "other");
        });
        onFile("link.read-not-a-link", (probe, f) -> {
            probe.ready();
            probe.fact("", MacProbe.outcome(() -> Files.readSymbolicLink(f)));
        });
        onFile("link.permissions", (probe, f) -> {
            Path link = Files.createSymbolicLink(unused(), f.getFileName());
            probe.ready();
            probe.fact("", MacProbe.mode(link, NOFOLLOW));
        });
        onFile("link.createLink-to-link-is-link", (probe, f) -> {
            Path link = Files.createSymbolicLink(unused(), f.getFileName());
            Path hard = unused();
            probe.ready();
            probe.fact("result", MacProbe.outcome(() -> Files.createLink(hard, link)));
            if (Files.exists(hard, NOFOLLOW)) {
                probe.fact("is-link", MacProbe.yes(Files.isSymbolicLink(hard)));
            }
        });
        onFile("link.createLink-to-folder", (probe, f) -> {
            probe.ready();
            probe.fact("", MacProbe.outcome(() -> Files.createLink(unused(), root)));
        });
        onFile("link.isSameFile-hard", (probe, f) -> {
            Path hard = Files.createLink(unused(), f);
            probe.ready();
            probe.fact("", MacProbe.yes(Files.isSameFile(hard, f)));
        });
        onLoop("link.loop-toRealPath", (probe, loop) -> {
            probe.ready();
            probe.fact("", MacProbe.outcome(loop::toRealPath));
        });
        onLoop("link.loop-read", (probe, loop) -> {
            probe.ready();
            probe.fact("", MacProbe.outcome(() -> Files.readString(loop)));
        });
        onLoop("link.loop-exists", (probe, loop) -> {
            probe.ready();
            probe.fact("exists", MacProbe.yes(Files.exists(loop)));
            probe.fact("notExists", MacProbe.yes(Files.notExists(loop)));
        });
        onFile("link.chain-of-33", (probe, f) -> {
            Path at = f;
            for (int i = 0; i < 33; i++) {
                at = Files.createSymbolicLink(unused(), at.getFileName());
            }
            Path last = at;
            probe.ready();
            probe.fact("", MacProbe.outcome(() -> Files.readString(last)));
        });
        MacProbe.probe("link.tmp-toRealPath", probe -> {
            probe.ready();
            probe.fact("", Path.of("/tmp").toRealPath());
        });
        MacProbe.probe("link.tmp-getCanonicalPath", probe -> {
            probe.ready();
            probe.fact("", new File("/tmp").getCanonicalPath());
        });
        MacProbe.probe("link.dot-dot-after-link", probe -> {
            Path at = Files.createDirectory(unused());
            Path deep = Files.createDirectories(at.resolve("d1").resolve("d2"));
            Path to = Files.createSymbolicLink(at.resolve("ld"), deep);
            probe.ready();
            probe.fact("follow", parent(to.resolve("..").toRealPath(), at));
            probe.fact("nofollow", parent(to.resolve("..").toRealPath(NOFOLLOW), at));
        });
        onFile("hidden.dot", (probe, f) -> {
            Path dot = Files.createFile(root.resolve(".dot"));
            probe.ready();
            probe.fact("", MacProbe.yes(Files.isHidden(dot)));
        });
        MacProbe.probe("hidden.flag", probe -> {
            Path f = file();
            MacProbe.setFlag("hidden", f);
            probe.ready();
            probe.fact("", MacProbe.yes(Files.isHidden(f)));
        });
        MacProbe.probe("access.locked-file", probe -> {
            Path f = file();
            MacProbe.setFlag("uchg", f);
            probe.ready();
            probe.fact("readable", MacProbe.yes(Files.isReadable(f)));
            probe.fact("writable", MacProbe.yes(Files.isWritable(f)));
            probe.fact("canWrite", MacProbe.yes(f.toFile().canWrite()));
        });
    }

    private static String parent(Path resolved, Path at) throws IOException {
        Path real = at.toRealPath();
        return resolved.equals(real) ? "of-the-link"
                : resolved.equals(real.resolve("d1")) ? "of-the-target" : "other";
    }

    private static void onLoop(String name, OnFile ask) {
        MacProbe.probe(name, probe -> {
            Path loop = unused();
            Files.createSymbolicLink(loop, loop.getFileName());
            ask.run(probe, loop);
        });
    }

    // ---- file store ------------------------------------------------------------

    private static void stores() {
        for (String[] path : new String[][] {{"store.here", root.toString()}, {"store.dev", "/dev"}}) {
            MacProbe.probe(path[0], probe -> {
                FileStore store = Files.getFileStore(Path.of(path[1]));
                probe.ready();
                MacProbe.detail(store);
                probe.fact("type", store.type());
                probe.fact("name-is-device", MacProbe.yes(store.name().startsWith("/dev/")));
                probe.fact("toString-is-mount-then-name", MacProbe.yes(
                        store.toString().startsWith("/") && store.toString().endsWith(" (" + store.name() + ")")));
                probe.fact("read-only", MacProbe.yes(store.isReadOnly()));
            });
        }
        MacProbe.probe("store.sizes", probe -> {
            FileStore store = Files.getFileStore(root);
            probe.ready();
            probe.fact("usable-positive", MacProbe.yes(store.getUsableSpace() > 0));
            probe.fact("total-at-least-usable", MacProbe.yes(store.getTotalSpace() >= store.getUsableSpace()));
            probe.fact("block", store.getBlockSize());
            probe.fact("File-usable-matches", MacProbe.yes(
                    Math.abs(root.toFile().getUsableSpace() - store.getUsableSpace()) < 100_000_000L));
            // The report compares these with what the system call gives, and posts neither.
            MacProbe.fact("private.store.usable", store.getUsableSpace());
            MacProbe.fact("private.store.total", store.getTotalSpace());
        });
        MacProbe.probe("store.views", probe -> {
            FileStore store = Files.getFileStore(root);
            probe.ready();
            List<String> supported = new ArrayList<>();
            for (String view : List.of("acl", "basic", "dos", "owner", "posix", "unix", "user")) {
                if (store.supportsFileAttributeView(view)) {
                    supported.add(view);
                }
            }
            probe.fact("", String.join(",", supported));
        });
        MacProbe.probe("store.of-missing", probe -> {
            probe.ready();
            probe.fact("", MacProbe.outcome(() -> Files.getFileStore(root.resolve("missing"))));
        });
    }

    private static void contentTypes() {
        for (String extension : EXTENSIONS.split(" ")) {
            MacProbe.probe("content-type." + extension, probe -> {
                probe.ready();
                String type = Files.probeContentType(root.resolve("q." + extension));
                probe.fact("", type == null ? "none" : type);
            });
        }
    }

    // ---- exceptions ------------------------------------------------------------

    private interface OnFolder {
        Object run(Path folder) throws Throwable;
    }

    /**
     * A new folder that holds the file {@code x}, a folder {@code full} with a file in it, an empty
     * folder {@code empty}, and no {@code missing}.
     */
    private static void error(String name, OnFolder ask) {
        MacProbe.probe("error." + name, probe -> {
            Path folder = Files.createDirectory(unused());
            Files.writeString(folder.resolve("x"), "data");
            Files.createFile(Files.createDirectory(folder.resolve("full")).resolve("x"));
            Files.createDirectory(folder.resolve("empty"));
            probe.ready();
            probe.fact("", MacProbe.outcome(() -> ask.run(folder)));
        });
    }

    private static Object delete(Path path) throws IOException {
        Files.delete(path);
        return null;
    }

    private static void exceptions() {
        error("delete-full-folder", at -> delete(at.resolve("full")));
        error("delete-missing", at -> delete(at.resolve("missing")));
        error("deleteIfExists-under-a-file", at -> Files.deleteIfExists(at.resolve("x").resolve("y")));
        error("create-under-a-file", at -> Files.createFile(at.resolve("x").resolve("y")));
        error("create-existing", at -> Files.createFile(at.resolve("x")));
        error("read-folder", at -> Files.readString(at.resolve("full")));
        error("write-folder", at -> Files.writeString(at.resolve("full"), "y"));
        error("list-file", at -> Files.list(at.resolve("x")).toList());
        error("move-file-onto-folder", at -> Files.move(at.resolve("x"), at.resolve("empty")));
        error("move-folder-into-itself", at -> Files.move(at.resolve("full"), at.resolve("full").resolve("in")));
        error("FileInputStream-folder", at -> new FileInputStream(at.resolve("full").toFile()));
        error("FileInputStream-missing", at -> new FileInputStream(at.resolve("missing").toFile()));
        error("FileOutputStream-no-parent",
                at -> new FileOutputStream(at.resolve("missing").resolve("x").toFile()));
        error("createNewFile-no-parent", at -> at.resolve("missing").resolve("x").toFile().createNewFile());
        closedFolder("delete-in-read-only-folder", "r-x------", (probe, inside) ->
                probe.fact("", MacProbe.outcome(() -> delete(inside))));
        closedFolder("read-in-closed-folder", "---------", (probe, inside) ->
                probe.fact("", MacProbe.outcome(() -> Files.readString(inside))));
        closedFolder("exists-in-closed-folder", "---------", (probe, inside) -> {
            probe.fact("exists", MacProbe.yes(Files.exists(inside)));
            probe.fact("notExists", MacProbe.yes(Files.notExists(inside)));
        });
        MacProbe.probe("error.open-fifo-as-folder", probe -> {
            Path fifo = unused();
            MacProbe.must("/usr/bin/mkfifo", fifo.toString());
            MacProbe.require(MacProbe.isFifo(fifo), "fifo");
            probe.ready();
            probe.fact("", MacProbe.releasing(probe, () -> Files.newDirectoryStream(fifo), fifo));
        });
        for (String flag : List.of("uchg", "uappnd")) {
            locked(flag + ".write", flag, f -> Files.writeString(f, "y"));
            locked(flag + ".delete", flag, f -> delete(f));
            locked(flag + ".File.delete", flag, f -> f.toFile().delete());
        }
        MacProbe.probe("error.delete-acl-denied", probe -> {
            MacProbe.requireMac();
            Path denied = file();
            MacProbe.must("/bin/chmod", "+a", "everyone deny delete", denied.toString());
            MacProbe.require(!MacProbe.acl(denied).isEmpty(), "acl");
            probe.ready();
            probe.fact("", MacProbe.outcome(() -> delete(denied)));
        });
    }

    private static void locked(String name, String flag, OnFolder ask) {
        MacProbe.probe("error." + name, probe -> {
            Path f = file();
            MacProbe.setFlag(flag, f);
            probe.ready();
            probe.fact("", MacProbe.outcome(() -> ask.run(f)));
        });
    }

    private static void closedFolder(String name, String mode, OnFile ask) {
        MacProbe.probe("error." + name, probe -> {
            Path folder = Files.createDirectory(unused());
            Path inside = Files.writeString(folder.resolve("x"), "data");
            MacProbe.chmod(folder, mode);
            MacProbe.require(MacProbe.mode(folder).equals(mode), "folder mode");
            probe.ready();
            ask.run(probe, inside);
        });
    }

    // ---- limits ----------------------------------------------------------------

    private static void limits() {
        for (int[] name : new int[][] {{'a', 255}, {'a', 256}, {0xe9, 255}, {0xe9, 256}, {0x4e00, 255},
                {0x1f600, 127}, {0x1f600, 128}}) {
            MacProbe.probe("limit.name-" + Integer.toHexString(name[0]) + "x" + name[1], probe -> {
                Path folder = Files.createDirectory(unused());
                probe.ready();
                try {
                    Files.createFile(folder.resolve(Character.toString(name[0]).repeat(name[1])));
                    probe.fact("", "created");
                } catch (FileSystemException e) {
                    MacProbe.detail(e);
                    probe.fact("", "refused " + MacProbe.errno(e));
                }
            });
        }
        // The longest absolute path of a folder this volume lets us make, in bytes.
        MacProbe.probe("limit.path-bytes", probe -> {
            Path at = Files.createDirectory(unused());
            probe.ready();
            for (int size = 100; size > 0; size /= 2) {
                while (at.toString().length() < 20000) {
                    try {
                        at = Files.createDirectory(at.resolve("d".repeat(size)));
                    } catch (IOException e) {
                        break;
                    }
                }
            }
            probe.fact("", at.toString().length() >= 20000 ? "20000 or more" : at.toString().length());
        });
    }
}

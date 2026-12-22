import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.file.FileStore;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Attributes and creation time, links, the file store, exceptions and their messages. {@code java
 * MacAttributes FOLDER}, once for each volume, from the work folder.
 */
public class MacAttributes {
    private static final FileTime OLD = FileTime.from(Instant.parse("2001-02-03T04:05:06.123456789Z"));
    private static final FileTime OLDER = FileTime.from(Instant.parse("1999-01-01T00:00:00.555555555Z"));
    private static final FileTime LATER = FileTime.from(Instant.parse("2010-01-01T00:00:00.25Z"));
    private static final LinkOption NOFOLLOW = LinkOption.NOFOLLOW_LINKS;
    private static Path root;
    private static int count;

    public static void main(String[] args) throws Exception {
        root = MacProbe.root(args[0], "ROOT");
        try {
            MacProbe.section("time", MacAttributes::times);
            MacProbe.section("link", MacAttributes::links);
            MacProbe.section("store", MacAttributes::store);
            MacProbe.section("error", MacAttributes::exceptions);
            MacProbe.section("limit", MacAttributes::limits);
        } finally {
            MacProbe.print();
            MacProbe.remove(root);
        }
    }

    private static Path file() throws Exception {
        return Files.writeString(root.resolve("f" + ++count), "data");
    }

    private static FileTime created(Path path) throws Exception {
        return (FileTime) Files.getAttribute(path, "creationTime", NOFOLLOW);
    }

    private static FileTime modified(Path path) throws Exception {
        return Files.getLastModifiedTime(path, NOFOLLOW);
    }

    private static BasicFileAttributeView view(Path path) {
        return Files.getFileAttributeView(path, BasicFileAttributeView.class, NOFOLLOW);
    }

    private static void times() throws Exception {
        MacProbe.ask("view.names", () -> new TreeSet<>(FileSystems.getDefault().supportedFileAttributeViews()));
        MacProbe.ask("view.unix-keys", () -> new TreeSet<>(Files.readAttributes(file(), "unix:*").keySet()));
        MacProbe.ask("time.created-equals-modified-when-new", () -> {
            Path f = file();
            return created(f).equals(modified(f));
        });
        MacProbe.ask("time.created-after-a-write", () -> {
            Path f = file();
            FileTime before = created(f);
            Thread.sleep(1100);
            Files.writeString(f, "more");
            return "created " + (created(f).equals(before) ? "unchanged" : "changed")
                    + ", modified " + (modified(f).equals(before) ? "equals it" : "differs");
        });
        MacProbe.ask("time.set-modified-older", () -> {
            Path f = file();
            Files.setLastModifiedTime(f, OLD);
            return "modified " + modified(f) + " created " + created(f);
        });
        MacProbe.ask("time.setTimes-created-older", () -> {
            Path f = file();
            view(f).setTimes(null, null, OLDER);
            return "created " + created(f);
        });
        MacProbe.ask("time.setTimes-created-after-modified", () -> {
            Path f = file();
            Files.setLastModifiedTime(f, OLD);
            view(f).setTimes(null, null, LATER);
            return "created " + created(f) + " modified " + modified(f);
        });
        MacProbe.ask("time.setTimes-all-three", () -> {
            Path f = file();
            view(f).setTimes(LATER, OLD, OLDER);
            BasicFileAttributes a = Files.readAttributes(f, BasicFileAttributes.class);
            return "modified " + a.lastModifiedTime() + " accessed " + a.lastAccessTime() + " created " + a.creationTime();
        });
        MacProbe.ask("time.setAttribute-creationTime", () -> {
            Path f = file();
            Files.setAttribute(f, "creationTime", OLDER);
            return created(f);
        });
        MacProbe.ask("time.before-1970", () -> {
            Path f = file();
            FileTime time = FileTime.from(Instant.parse("1960-01-01T00:00:00.5Z"));
            Files.setLastModifiedTime(f, time);
            return modified(f) + " created " + created(f);
        });
        MacProbe.ask("time.link-setTimes-nofollow", () -> {
            Path f = file();
            Path link = Files.createSymbolicLink(root.resolve("tl"), f);
            view(link).setTimes(OLD, null, OLDER);
            return "link " + modified(link) + " " + created(link) + ", target changed " + modified(f).equals(OLD);
        });
        MacProbe.ask("time.secure-stream-setTimes-created", () -> {
            Path folder = Files.createDirectory(root.resolve("ts"));
            Path f = Files.createFile(folder.resolve("f"));
            try (var stream = Files.newDirectoryStream(folder)) {
                if (!(stream instanceof SecureDirectoryStream<Path> secure)) {
                    return "no SecureDirectoryStream";
                }
                secure.getFileAttributeView(Path.of("f"), BasicFileAttributeView.class).setTimes(null, null, OLDER);
            }
            return "created " + created(f);
        });
        for (String device : List.of("/dev/null", "/dev", "/")) {
            MacProbe.ask("time.of" + device, () -> {
                Path p = Path.of(device);
                return "created equals modified " + created(p).equals(modified(p)) + ", created is epoch "
                        + (created(p).toMillis() == 0);
            });
        }
        MacProbe.ask("time.of-fifo", () -> {
            Path p = root.resolve("tf");
            MacProbe.run("/usr/bin/mkfifo", p.toString());
            String result = MacProbe.releasing(p, () -> {
                view(p).setTimes(OLD, null, null);
                return "set";
            });
            return result + "; modified " + modified(p) + " created " + created(p);
        });
        MacProbe.ask("time.set-on-mode-000", () -> {
            Path f = file();
            Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("---------"));
            Files.setLastModifiedTime(f, OLD);
            return modified(f);
        });
        MacProbe.ask("time.set-on-socket", () -> {
            Path socket = root.resolve("so");
            ServerSocketChannel.open(StandardProtocolFamily.UNIX)
                    .bind(UnixDomainSocketAddress.of(Path.of("").toAbsolutePath().relativize(socket))).close();
            Files.setLastModifiedTime(socket, OLD);
            return modified(socket);
        });
        MacProbe.ask("time.chmod-on-mode-000", () -> {
            Path f = file();
            Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("---------"));
            Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rw-------"));
            return "set";
        });
    }

    private static void links() throws Exception {
        Path f = file();
        Path link = Files.createSymbolicLink(root.resolve("l"), f.getFileName());
        MacProbe.ask("link.read", () -> Files.readSymbolicLink(link));
        MacProbe.ask("link.read-not-a-link", () -> Files.readSymbolicLink(f));
        MacProbe.ask("link.permissions", () -> PosixFilePermissions.toString(Files.getPosixFilePermissions(link, NOFOLLOW)));
        MacProbe.ask("link.createLink-to-link-is-link",
                () -> Files.isSymbolicLink(Files.createLink(root.resolve("h"), link)));
        MacProbe.ask("link.createLink-to-folder", () -> Files.createLink(root.resolve("hd"), root));
        MacProbe.ask("link.isSameFile-hard", () -> Files.isSameFile(Files.createLink(root.resolve("h2"), f), f));
        Path loop = Files.createSymbolicLink(root.resolve("loop"), Path.of("loop"));
        MacProbe.ask("link.loop-toRealPath", loop::toRealPath);
        MacProbe.ask("link.loop-read", () -> Files.readString(loop));
        MacProbe.ask("link.loop-exists", () -> Files.exists(loop) + " notExists " + Files.notExists(loop));
        MacProbe.ask("link.chain-of-33", () -> {
            Path at = f;
            for (int i = 0; i < 33; i++) {
                at = Files.createSymbolicLink(root.resolve("chain" + i), at.getFileName());
            }
            return Files.readString(at);
        });
        MacProbe.ask("link.tmp-toRealPath", () -> Path.of("/tmp").toRealPath());
        MacProbe.ask("link.tmp-getCanonicalPath", () -> new File("/tmp").getCanonicalPath());
        MacProbe.ask("link.dot-dot-after-link", () -> {
            Path deep = Files.createDirectories(root.resolve("d1").resolve("d2"));
            Path to = Files.createSymbolicLink(root.resolve("ld"), deep);
            return to.resolve("..").toRealPath() + " nofollow " + to.resolve("..").toRealPath(NOFOLLOW);
        });
        MacProbe.ask("hidden.dot-and-flag", () -> {
            Path flagged = file();
            MacProbe.run("/usr/bin/chflags", "hidden", flagged.toString());
            return Files.isHidden(root.resolve(".x")) + " " + Files.isHidden(flagged);
        });
        MacProbe.ask("access.locked-file", () -> {
            Path locked = file();
            MacProbe.run("/usr/bin/chflags", "uchg", locked.toString());
            return "readable " + Files.isReadable(locked) + " writable " + Files.isWritable(locked) + " canWrite "
                    + locked.toFile().canWrite();
        });
    }

    private static void store() throws Exception {
        List<String> paths = new ArrayList<>(List.of(root.toString(), "/dev"));
        for (String path : paths) {
            String label = path.equals("/dev") ? "store.dev" : "store.here";
            MacProbe.ask(label + ".type", () -> Files.getFileStore(Path.of(path)).type());
            MacProbe.ask(label + ".name", () -> Files.getFileStore(Path.of(path)).name().replaceAll("disk\\d+(s\\d+)*", "diskN"));
            MacProbe.ask(label + ".toString", () -> {
                String text = Files.getFileStore(Path.of(path)).toString().replaceAll("disk\\d+(s\\d+)*", "diskN");
                return text.replace(root.getParent().toString(), "WORK");
            });
            MacProbe.ask(label + ".read-only", () -> Files.getFileStore(Path.of(path)).isReadOnly());
        }
        MacProbe.ask("store.here.sizes", () -> {
            FileStore store = Files.getFileStore(root);
            return "usable>0 " + (store.getUsableSpace() > 0) + " total>=usable "
                    + (store.getTotalSpace() >= store.getUsableSpace()) + " block " + store.getBlockSize();
        });
        MacProbe.ask("store.here.views", () -> {
            FileStore store = Files.getFileStore(root);
            List<String> supported = new ArrayList<>();
            for (String view : List.of("basic", "posix", "owner", "unix", "user", "acl", "dos")) {
                if (store.supportsFileAttributeView(view)) {
                    supported.add(view);
                }
            }
            return supported;
        });
        MacProbe.ask("store.of-missing", () -> Files.getFileStore(root.resolve("missing")));
        MacProbe.ask("store.File.usable-matches", () -> {
            long usable = root.toFile().getUsableSpace();
            long store = Files.getFileStore(root).getUsableSpace();
            return Math.abs(usable - store) < 100_000_000L;
        });
        MacProbe.ask("content-type", () -> {
            List<String> types = new ArrayList<>();
            for (String e : ("txt htm html css csv js md markdown json xml pdf ps eps rtf wasm bin zip gz tar 7z rar jar "
                    + "doc xls ppt docx xlsx pptx odt ods odp png jpg jpeg gif svg webp bmp tif tiff mp3 m4a ogg wav "
                    + "flac mp4 mpg mpeg webm mov java class sh c h py rs toml yaml yml heic avif log TXT").split(" ")) {
                types.add(e + "=" + Files.probeContentType(root.resolve("q." + e)));
            }
            return types;
        });
    }

    private static void exceptions() throws Exception {
        Path full = Files.createDirectory(root.resolve("full"));
        Path inside = Files.createFile(full.resolve("x"));
        Path empty = Files.createDirectory(root.resolve("empty"));
        Path f = file();
        Path missing = root.resolve("missing");
        Path under = f.resolve("x");
        MacProbe.ask("error.delete-full-folder", () -> {
            Files.delete(full);
            return "deleted";
        });
        MacProbe.ask("error.delete-missing", () -> {
            Files.delete(missing);
            return "deleted";
        });
        MacProbe.ask("error.delete-under-a-file", () -> Files.deleteIfExists(under));
        MacProbe.ask("error.create-under-a-file", () -> Files.createFile(under));
        MacProbe.ask("error.create-existing", () -> Files.createFile(f));
        MacProbe.ask("error.read-folder", () -> Files.readString(full));
        MacProbe.ask("error.write-folder", () -> Files.writeString(full, "x"));
        MacProbe.ask("error.list-file", () -> Files.list(f).toList());
        MacProbe.ask("error.move-file-onto-folder", () -> Files.move(f, empty));
        MacProbe.ask("error.move-folder-into-itself", () -> Files.move(full, full.resolve("in")));
        MacProbe.ask("error.FileInputStream-folder", () -> new FileInputStream(full.toFile()));
        MacProbe.ask("error.FileInputStream-missing", () -> new FileInputStream(missing.toFile()));
        MacProbe.ask("error.FileOutputStream-no-parent", () -> new FileOutputStream(missing.resolve("x").toFile()));
        MacProbe.ask("error.createNewFile-no-parent", () -> missing.resolve("x").toFile().createNewFile());
        Files.setPosixFilePermissions(full, PosixFilePermissions.fromString("r-x------"));
        MacProbe.ask("error.delete-in-read-only-folder", () -> {
            Files.delete(inside);
            return "deleted";
        });
        Files.setPosixFilePermissions(full, PosixFilePermissions.fromString("---------"));
        MacProbe.ask("error.read-in-closed-folder", () -> Files.readString(inside));
        MacProbe.ask("error.exists-in-closed-folder", () -> Files.exists(inside) + " notExists " + Files.notExists(inside));
        Files.setPosixFilePermissions(full, PosixFilePermissions.fromString("rwx------"));
        MacProbe.ask("error.open-fifo-as-folder", () -> {
            Path fifo = root.resolve("ef");
            MacProbe.run("/usr/bin/mkfifo", fifo.toString());
            return MacProbe.releasing(fifo, () -> Files.newDirectoryStream(fifo));
        });
        for (String flag : List.of("uchg", "uappnd")) {
            Path locked = file();
            MacProbe.run("/usr/bin/chflags", flag, locked.toString());
            MacProbe.ask("error." + flag + ".write", () -> Files.writeString(locked, "y"));
            MacProbe.ask("error." + flag + ".delete", () -> {
                Files.delete(locked);
                return "deleted";
            });
            MacProbe.ask("error." + flag + ".File.delete", () -> locked.toFile().delete());
        }
        MacProbe.ask("error.delete-acl-denied", () -> {
            Path denied = file();
            MacProbe.run("/bin/chmod", "+a", "everyone deny delete", denied.toString());
            Files.delete(denied);
            return "deleted";
        });
    }

    private static void limits() throws Exception {
        for (int[] name : new int[][] {{'a', 255}, {'a', 256}, {0xe9, 255}, {0xe9, 256}, {0x4e00, 255}, {0x1f600, 127},
                {0x1f600, 128}}) {
            MacProbe.ask("limit.name-" + Integer.toHexString(name[0]) + "x" + name[1], () -> {
                try {
                    Files.createFile(root.resolve(Character.toString(name[0]).repeat(name[1])));
                } catch (java.nio.file.FileSystemException e) {
                    return "refused, " + e.getReason();
                }
                return "created";
            });
        }
        MacProbe.ask("limit.path-bytes", () -> {
            Path at = root;
            try {
                for (int i = 0; i < 100; i++) {
                    at = Files.createDirectory(at.resolve("d".repeat(100)));
                }
            } catch (java.io.IOException e) {
                long below = at.toString().length();
                return "longest made " + (below / 100 * 100) + "+, then " + e.getClass().getSimpleName()
                        + " " + e.getMessage().replaceAll(".*: ", "");
            }
            return "10000 and more";
        });
    }
}

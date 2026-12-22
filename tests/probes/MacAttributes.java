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
import java.util.TreeSet;

/**
 * Times and modes, the file store, content types, the errors that depend on an error number, and
 * name limits. {@code java MacAttributes FOLDER}, once for each volume, from the work folder.
 * {@code -Dprobe.statfs} names the built MacFiles.c, which the store's sizes are compared with.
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
        root = Files.createTempDirectory(Path.of(args[0]), "a");
        times();
        stores();
        contentTypes();
        errors();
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
        MacProbe.probe(name, probe -> ask.run(probe, file()));
    }

    // ---- times and modes -------------------------------------------------------

    private static void times() {
        MacProbe.probe("view.names", probe -> {
            probe.ready();
            probe.fact("", String.join(",", new TreeSet<>(FileSystems.getDefault().supportedFileAttributeViews())));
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
            MacProbe.require(MacProbe.near(modified(f), OLD), "modified time");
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
        MacProbe.probe("time.set-on-fifo", probe -> {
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
            MacProbe.close(f);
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
            MacProbe.close(f);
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

    // ---- file store ------------------------------------------------------------

    private static void stores() {
        for (String[] path : new String[][] {{"store.here", root.toString()}, {"store.dev", "/dev"}}) {
            MacProbe.probe(path[0], probe -> {
                FileStore store = Files.getFileStore(Path.of(path[1]));
                probe.ready();
                probe.fact("toString", store);
                probe.fact("name", store.name());
                probe.fact("type", store.type());
                probe.fact("read-only", MacProbe.yes(store.isReadOnly()));
            });
        }
        MacProbe.probe("store.sizes", probe -> {
            FileStore store = Files.getFileStore(root);
            String statfs = System.getProperty("probe.statfs", "");
            probe.ready();
            long usable = store.getUsableSpace();
            long file = root.toFile().getUsableSpace();
            long total = store.getTotalSpace();
            long block = store.getBlockSize();
            probe.fact("usable", usable);
            probe.fact("File.usable", file);
            probe.fact("total", total);
            probe.fact("block", block);
            if (statfs.isEmpty()) {
                return;
            }
            MacProbe.Ran ran = MacProbe.run(statfs, "--space", root.toString());
            MacProbe.require(ran.status() == 0, "statfs");
            String[] system = ran.output().strip().split(" ");
            long systemTotal = Long.parseLong(system[0]);
            long systemUsable = Long.parseLong(system[1]);
            probe.fact("statfs.total", systemTotal);
            probe.fact("statfs.usable", systemUsable);
            probe.fact("total-matches-statfs", MacProbe.yes(Math.abs(total - systemTotal) <= block));
            // Free space moves, so the system's figure is bracketed by a reading on each side.
            probe.fact("usable-matches-statfs",
                    between(systemUsable, usable, store.getUsableSpace(), block));
            probe.fact("File.usable-matches-statfs",
                    between(systemUsable, file, root.toFile().getUsableSpace(), block));
        });
    }

    private static String between(long value, long before, long after, long slack) {
        return MacProbe.yes(value >= Math.min(before, after) - slack && value <= Math.max(before, after) + slack);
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

    // ---- errors that depend on an error number ---------------------------------

    private static void errors() {
        MacProbe.probe("error.delete-full-folder", probe -> {
            Path full = Files.createDirectory(unused());
            Files.createFile(full.resolve("x"));
            probe.ready();
            probe.fact("", MacProbe.outcome(() -> {
                Files.delete(full);
                return null;
            }));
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
    }

    private static void onLoop(String name, OnFile ask) {
        MacProbe.probe(name, probe -> {
            Path loop = unused();
            Files.createSymbolicLink(loop, loop.getFileName());
            ask.run(probe, loop);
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
                    probe.fact("", "refused: " + e.getReason());
                }
            });
        }
        // The longest absolute path of a folder this volume lets us make, in bytes.
        MacProbe.probe("limit.path-bytes", probe -> {
            Path at = Files.createDirectory(unused());
            probe.ready();
            for (int size = 100; size > 0; size /= 2) {
                while (at.toString().length() < 20000) {
                    Path deeper = at.resolve("d".repeat(size));
                    if (!made(deeper)) {
                        break;
                    }
                    at = deeper;
                }
            }
            // A new component adds two bytes at least. One more byte fits only in a longer last name.
            Path longer = at.resolveSibling(at.getFileName() + "d");
            if (at.toString().length() < 20000 && made(longer)) {
                at = longer;
            }
            probe.fact("", at.toString().length() >= 20000 ? "20000 or more" : at.toString().length());
        });
    }

    /** Whether the folder was made. Only a refusal for length is an answer. */
    private static boolean made(Path folder) throws IOException {
        try {
            Files.createDirectory(folder);
            return true;
        } catch (FileSystemException e) {
            if ("File name too long".equals(e.getReason())) {
                return false;
            }
            throw e;
        }
    }
}

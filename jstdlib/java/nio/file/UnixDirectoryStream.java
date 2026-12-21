package java.nio.file;

import java.io.IOException;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.FileOwnerAttributeView;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.Set;
import brolga.internal.NativeFiles;

class UnixDirectoryStream implements SecureDirectoryStream<Path> {
    private final Path dir;
    private final Filter<? super Path> filter;
    private final long handle;
    private boolean closed;
    private boolean iterated;

    UnixDirectoryStream(Path dir, Filter<? super Path> filter) throws IOException {
        this.dir = dir;
        this.filter = filter;
        handle = NativeFiles.openDirectory(UnixPath.of(dir).systemPath());
        if (handle < 0) {
            if (handle == -NativeFiles.ENOTDIR) {
                throw new NotDirectoryException(dir.toString());
            }
            throw NativeFiles.nioException((int) -handle, dir.toString(), null);
        }
    }

    private UnixDirectoryStream(Path dir, long handle) {
        this.dir = dir;
        this.filter = entry -> true;
        this.handle = handle;
    }

    private void checkOpen() {
        if (closed) {
            throw new ClosedDirectoryStreamException();
        }
    }

    private static byte[] name(Path path) {
        return NativeFiles.path(UnixPath.of(path).toString());
    }

    private static boolean follow(LinkOption[] options) {
        boolean follow = true;
        for (LinkOption option : options) {
            if (option == LinkOption.NOFOLLOW_LINKS) {
                follow = false;
            } else if (option == null) {
                throw new NullPointerException();
            } else {
                throw new AssertionError(option);
            }
        }
        return follow;
    }

    @Override
    public SecureDirectoryStream<Path> newDirectoryStream(Path path, LinkOption... options) throws IOException {
        byte[] bytes = name(path);
        boolean follow = follow(options);
        checkOpen();
        Path childPath = dir.resolve(path);
        long child = NativeFiles.openDirectoryAt(handle, bytes, follow ? 0 : 1);
        if (child < 0) {
            if (child == -NativeFiles.ENOTDIR) {
                throw new NotDirectoryException(path.toString());
            }
            throw NativeFiles.nioException((int) -child, path.toString(), null);
        }
        return new UnixDirectoryStream(childPath, child);
    }

    @Override
    public void deleteFile(Path path) throws IOException {
        byte[] bytes = name(path);
        checkOpen();
        int rc = NativeFiles.removeAt(handle, bytes, 0);
        if (rc < 0) {
            throw NativeFiles.nioException(-rc, path.toString(), null);
        }
    }

    @Override
    public void deleteDirectory(Path path) throws IOException {
        byte[] bytes = name(path);
        checkOpen();
        int rc = NativeFiles.removeAt(handle, bytes, 1);
        if (rc == -NativeFiles.ENOTEMPTY) {
            throw new DirectoryNotEmptyException(null);
        }
        if (rc < 0) {
            throw NativeFiles.nioException(-rc, path.toString(), null);
        }
    }

    @Override
    public void move(Path srcpath, SecureDirectoryStream<Path> targetdir, Path targetpath) throws IOException {
        byte[] source = name(srcpath);
        Objects.requireNonNull(targetdir);
        byte[] destination = name(targetpath);
        if (!(targetdir instanceof UnixDirectoryStream target)) {
            throw new ProviderMismatchException();
        }
        checkOpen();
        target.checkOpen();
        int rc = NativeFiles.moveAt(handle, source, target.handle, destination);
        if (rc == -NativeFiles.EXDEV) {
            throw new AtomicMoveNotSupportedException(srcpath.toString(), targetpath.toString(),
                    NativeFiles.message(-rc));
        }
        if (rc < 0) {
            throw NativeFiles.nioException(-rc, srcpath.toString(), targetpath.toString());
        }
    }

    @Override
    public <V extends FileAttributeView> V getFileAttributeView(Class<V> type) {
        return view(null, type, true);
    }

    @Override
    public <V extends FileAttributeView> V getFileAttributeView(Path path, Class<V> type, LinkOption... options) {
        name(path);
        return view(path, type, follow(options));
    }

    @SuppressWarnings("unchecked")
    private <V extends FileAttributeView> V view(Path path, Class<V> type, boolean follow) {
        Objects.requireNonNull(type);
        FileAttributeView view;
        if (type == BasicFileAttributeView.class) {
            view = new SecureBasicView(path, follow, "basic");
        } else if (type == PosixFileAttributeView.class) {
            view = new SecurePosixView(path, follow, "posix");
        } else if (type == FileOwnerAttributeView.class) {
            view = new SecurePosixView(path, follow, "owner");
        } else {
            return null;
        }
        return (V) view;
    }

    private class SecureBasicView implements BasicFileAttributeView {
        final Path path;
        final boolean follow;
        private final String kind;

        SecureBasicView(Path path, boolean follow, String kind) {
            this.path = path;
            this.follow = follow;
            this.kind = kind;
        }

        byte[] pathBytes() {
            return path == null ? null : UnixDirectoryStream.name(path);
        }

        @Override
        public String name() {
            return kind;
        }

        StatAttributes stat() throws IOException {
            checkOpen();
            long[] values = new long[NativeFiles.ATTR_SLOTS];
            int rc = NativeFiles.attributesAt(handle, pathBytes(), follow ? 1 : 0, values);
            if (rc < 0) {
                throw NativeFiles.nioException(-rc, path == null ? dir.toString() : path.toString(), null);
            }
            return new StatAttributes(values);
        }

        @Override
        public BasicFileAttributes readAttributes() throws IOException {
            return new StatAttributes.Basic(stat());
        }

        @Override
        public void setTimes(FileTime modified, FileTime accessed, FileTime created) throws IOException {
            checkOpen();
            SecureAttributeChanges.setTimes(handle, pathBytes(), follow, modified, accessed, path);
        }
    }

    private final class SecurePosixView extends SecureBasicView implements PosixFileAttributeView {
        SecurePosixView(Path path, boolean follow, String kind) {
            super(path, follow, kind);
        }

        @Override
        public PosixFileAttributes readAttributes() throws IOException {
            return stat();
        }

        @Override
        public UserPrincipal getOwner() throws IOException {
            return readAttributes().owner();
        }

        @Override
        public void setPermissions(Set<PosixFilePermission> permissions) throws IOException {
            checkOpen();
            int mode = StatAttributes.bits(permissions);

            // The set is the caller's, and iterating it can close this stream.
            checkOpen();

            // Here alone an empty path means the open folder itself, unless links are not followed.
            boolean self = follow && path != null && path.toString().isEmpty();
            SecureAttributeChanges.setPermissions(handle, self ? null : pathBytes(), follow, mode, path);
        }

        @Override
        public void setOwner(UserPrincipal owner) throws IOException {
            int user = SecureAttributeChanges.user(owner);
            checkOpen();
            SecureAttributeChanges.setOwnership(handle, pathBytes(), follow, user, -1, path);
        }

        @Override
        public void setGroup(GroupPrincipal group) throws IOException {
            int id = SecureAttributeChanges.group(group);
            checkOpen();
            SecureAttributeChanges.setOwnership(handle, pathBytes(), follow, -1, id, path);
        }
    }

    @Override
    public Iterator<Path> iterator() {
        if (closed) {
            throw new IllegalStateException("Directory stream is closed");
        }
        if (iterated) {
            throw new IllegalStateException("Iterator already obtained");
        }
        iterated = true;
        return new Iterator<>() {
            private Path pending;
            private boolean ended;

            @Override
            public boolean hasNext() {
                if (pending != null) {
                    return true;
                }
                if (closed || ended) {
                    return false;
                }
                while (true) {
                    if (closed) {
                        return false;
                    }
                    int[] errno = new int[1];
                    String name = NativeFiles.directoryName(handle, errno);
                    if (name == null) {
                        if (errno[0] != 0) {
                            IOException cause = errno[0] == NativeFiles.EILSEQ
                                    ? new IOException(dir + ": an entry name cannot be represented as a path in the "
                                            + "file system's charset")
                                    : NativeFiles.nioException(errno[0], dir.toString(), null);
                            throw new DirectoryIteratorException(cause);
                        }
                        ended = true;
                        return false;
                    }
                    Path path = dir.resolve(name);
                    try {
                        if (filter.accept(path)) {
                            pending = path;
                            return true;
                        }
                    } catch (IOException e) {
                        throw new DirectoryIteratorException(e);
                    }
                }
            }

            @Override
            public Path next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                Path path = pending;
                pending = null;
                return path;
            }

            @Override
            public void remove() {
                throw new UnsupportedOperationException();
            }
        };
    }

    @Override
    public void close() {
        if (!closed) {
            closed = true;
            NativeFiles.closeDirectory(handle);
        }
    }
}

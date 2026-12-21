package java.nio.file;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import brolga.internal.NativeFiles;

/**
 * The files under a starting path, depth first, each directory before its entries. A directory is
 * listed when the walk reaches it and no descriptor stays open between elements.
 */
final class FileTreeIterator implements Iterator<Path> {
    /** A directory being walked, and how far. */
    private static final class Level {
        final List<Path> entries;
        final long device;
        final long inode;
        int next;

        Level(List<Path> entries, long[] attributes) {
            this.entries = entries;
            this.device = attributes[NativeFiles.ATTR_DEVICE];
            this.inode = attributes[NativeFiles.ATTR_INODE];
        }
    }

    private final int maxDepth;
    private final boolean follow;
    private final ArrayList<Level> levels = new ArrayList<>();
    private Path pending;
    private StatAttributes pendingAttributes;
    private StatAttributes lastAttributes;
    private boolean closed;

    /** Reads the starting path now, so that a missing or unreadable one fails here. */
    FileTreeIterator(Path start, int maxDepth, boolean follow) throws IOException {
        this.maxDepth = maxDepth;
        this.follow = follow;
        this.pending = visit(start);
    }

    /**
     * Returns {@code path}, after listing it if it is a directory to go into, or null if it has
     * vanished since its directory was listed.
     */
    private Path visit(Path path) throws IOException {
        int depth = levels.size();
        byte[] name = UnixPath.of(path).systemPath();
        long[] attributes = new long[NativeFiles.ATTR_SLOTS];
        int rc = NativeFiles.status(name, follow, attributes);
        // A link whose target cannot be read is reported as the link.
        if (follow && rc < 0) {
            rc = NativeFiles.status(name, false, attributes);
        }
        if (rc == -NativeFiles.ENOENT && depth > 0) {
            return null;
        }
        if (rc < 0) {
            throw NativeFiles.nioException(-rc, path.toString(), null);
        }
        pendingAttributes = new StatAttributes(attributes);
        if (attributes[NativeFiles.ATTR_KIND] != NativeFiles.KIND_DIRECTORY || depth >= maxDepth) {
            return path;
        }
        if (follow) {
            for (Level level : levels) {
                if (level.device == attributes[NativeFiles.ATTR_DEVICE]
                        && level.inode == attributes[NativeFiles.ATTR_INODE]) {
                    throw new FileSystemLoopException(path.toString());
                }
            }
        }
        try {
            levels.add(new Level(Files.entries(path), attributes));
        } catch (NoSuchFileException e) {
            if (depth > 0) {
                return null;
            }
            throw e;
        }
        return path;
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException();
        }
    }

    @Override
    public boolean hasNext() {
        ensureOpen();
        while (pending == null && !levels.isEmpty()) {
            Level level = levels.get(levels.size() - 1);
            if (level.next == level.entries.size()) {
                levels.remove(levels.size() - 1);
                continue;
            }
            try {
                pending = visit(level.entries.get(level.next++));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return pending != null;
    }

    @Override
    public Path next() {
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        Path path = pending;
        lastAttributes = pendingAttributes;
        pending = null;
        return path;
    }

    /** The attributes read for the path {@link #next} returned last. */
    BasicFileAttributes attributes() {
        return new StatAttributes.Basic(lastAttributes);
    }

    void close() {
        closed = true;
        levels.clear();
    }
}

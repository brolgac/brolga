package java.nio.file;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;
import brolga.internal.NativeFiles;

/**
 * {@code Files.copy} and {@code Files.move}.
 *
 * <p>Success, and the exception each failure throws, are the JVM's. A failure differs in one way:
 * an existing target is never removed before its replacement is in place, so it survives. A new
 * file is built under a temporary name beside the target and renamed over it. Where a rename cannot
 * replace the target, the target is set aside under another temporary name until its replacement
 * is in place.
 *
 * <p>The signals that stop the program are held while a file is set aside, so the program cannot
 * end with the old target under a temporary name. A move to another file system removes the
 * source only if it is still the file that was copied.
 */
final class FileCopying {
    private FileCopying() {
    }

    /** What {@code stat} reports about one path. */
    private static final class Entry {
        private final long[] values;

        Entry(long[] values) {
            this.values = values;
        }

        boolean isDirectory() {
            return values[NativeFiles.ATTR_KIND] == NativeFiles.KIND_DIRECTORY;
        }

        boolean isLink() {
            return values[NativeFiles.ATTR_KIND] == NativeFiles.KIND_SYMLINK;
        }

        int mode() {
            return (int) values[NativeFiles.ATTR_MODE];
        }

        boolean isSameFile(Entry other) {
            return values[NativeFiles.ATTR_DEVICE] == other.values[NativeFiles.ATTR_DEVICE]
                    && values[NativeFiles.ATTR_INODE] == other.values[NativeFiles.ATTR_INODE];
        }

        /** The JVM fails to set a time before 1970 that has a fraction of a second. */
        boolean hasTimeTheJvmCannotSet() {
            return values[NativeFiles.ATTR_MODIFIED_SECONDS] < 0 && values[NativeFiles.ATTR_MODIFIED_NANOS] != 0
                    || values[NativeFiles.ATTR_ACCESSED_SECONDS] < 0 && values[NativeFiles.ATTR_ACCESSED_NANOS] != 0;
        }
    }

    private static byte[] bytes(Path path) {
        return UnixPath.of(path).systemPath();
    }

    /** The exception for a negated errno from a call on {@code file}, and {@code other} if any. */
    private static IOException failure(int rc, Path file, Path other) {
        return NativeFiles.nioException(-rc, file.toString(), other == null ? null : other.toString());
    }

    private static void check(int rc, Path path) throws IOException {
        if (rc < 0) {
            throw failure(rc, path, null);
        }
    }

    private static Entry entry(Path path, boolean follow) throws IOException {
        long[] values = new long[NativeFiles.ATTR_SLOTS];
        check(NativeFiles.status(bytes(path), follow, values), path);
        return new Entry(values);
    }

    /**
     * The entry at {@code path} itself, or null when nothing is there. When that cannot be told,
     * the failure names {@code file} and {@code other}.
     */
    private static Entry find(Path path, Path file, Path other) throws IOException {
        long[] values = new long[NativeFiles.ATTR_SLOTS];
        int rc = NativeFiles.attributes(bytes(path), 0, values);
        if (rc == -NativeFiles.ENOENT) {
            return null;
        }
        if (rc < 0) {
            throw failure(rc, file, other);
        }
        return new Entry(values);
    }

    private static int rename(Path from, Path to, boolean replace) {
        return NativeFiles.rename(bytes(from), bytes(to), replace ? 1 : 0);
    }

    private static int remove(Path path, boolean directory) {
        return NativeFiles.remove(bytes(path), directory ? 1 : 0);
    }

    /** A name beside {@code target} that nothing else uses. Every caller creates it exclusively. */
    private static Path temporaryBeside(Path target) {
        return target.resolveSibling(".brolga-tmp-" + Long.toUnsignedString(NativeFiles.randomLong()));
    }

    static Path copy(Path source, Path target, CopyOption[] options) throws IOException {
        UnixPath.of(source);
        UnixPath.of(target);
        boolean replace = false;
        boolean preserve = false;
        boolean follow = true;
        for (CopyOption option : options) {
            if (option == StandardCopyOption.REPLACE_EXISTING) {
                replace = true;
            } else if (option == StandardCopyOption.COPY_ATTRIBUTES) {
                preserve = true;
            } else if (option == LinkOption.NOFOLLOW_LINKS) {
                follow = false;
            } else {
                Objects.requireNonNull(option);
                throw new UnsupportedOperationException("Unsupported copy option: " + option);
            }
        }
        Entry from = entry(source, follow);
        // The JVM reports a source it cannot read before it looks at the target.
        if (!from.isLink()) {
            check(NativeFiles.access(bytes(source), NativeFiles.ACCESS_READ), source);
        }
        Entry to = find(target, target, null);
        if (to == null) {
            create(source, from, preserve, target, target, NOT_PINNED);
            return target;
        }
        if (to.isSameFile(from)) {
            return target;
        }
        if (!replace) {
            throw new FileAlreadyExistsException(target.toString());
        }
        checkReplaceable(target, to, source, follow);
        if (!isReachableWithout(target, to, source, follow)) {
            throw new NoSuchFileException(source.toString());
        }
        Path temporary = temporaryBeside(target);
        create(source, from, preserve, temporary, target, NOT_PINNED);
        boolean placed = false;
        try {
            replaceBeside(temporary, target, to);
            placed = true;
        } finally {
            if (!placed) {
                remove(temporary, from.isDirectory());
            }
        }
        return target;
    }

    static long copy(InputStream in, Path target, CopyOption[] options) throws IOException {
        Objects.requireNonNull(in);
        boolean replace = false;
        for (CopyOption option : options) {
            if (option != StandardCopyOption.REPLACE_EXISTING) {
                Objects.requireNonNull(option, "options contains 'null'");
                throw new UnsupportedOperationException(option + " not supported");
            }
            replace = true;
        }
        UnixPath.of(target);
        Entry to = replace ? find(target, target, null) : null;
        if (to == null) {
            // A new target keeps what arrived before a failure.
            return receive(in, target, target);
        }
        // The empty path names the current directory, which the JVM refuses to replace.
        if (target.toString().isEmpty()) {
            throw new FileSystemException("", null, "Invalid argument");
        }
        checkReplaceable(target, to, null, false);
        Path temporary = temporaryBeside(target);
        boolean placed = false;
        try {
            long count = receive(in, temporary, target);
            replaceBeside(temporary, target, to);
            placed = true;
            return count;
        } finally {
            if (!placed) {
                remove(temporary, false);
            }
        }
    }

    /**
     * Creates {@code file}, which must not exist, and fills it from {@code in}. A failure to create
     * it names {@code target}.
     */
    private static long receive(InputStream in, Path file, Path target) throws IOException {
        int fd = NativeFiles.create(bytes(file), 0666);
        check(fd, target);
        try (OutputStream out = new DescriptorStreams.Output(fd)) {
            return in.transferTo(out);
        }
    }

    static Path move(Path source, Path target, CopyOption[] options) throws IOException {
        UnixPath.of(source);
        UnixPath.of(target);
        boolean replace = false;
        boolean atomic = false;
        for (CopyOption option : options) {
            if (option == StandardCopyOption.REPLACE_EXISTING) {
                replace = true;
            } else if (option == StandardCopyOption.ATOMIC_MOVE) {
                atomic = true;
            } else if (option != LinkOption.NOFOLLOW_LINKS) {
                // A move never follows a link, so NOFOLLOW_LINKS asks for nothing.
                Objects.requireNonNull(option);
                throw new UnsupportedOperationException("Unsupported option: " + option);
            }
        }
        if (atomic) {
            int rc = rename(source, target, true);
            if (rc == -NativeFiles.EXDEV) {
                throw new AtomicMoveNotSupportedException(source.toString(), target.toString(),
                        NativeFiles.message(-rc));
            }
            if (rc < 0) {
                throw NativeFiles.nioException(-rc, source.toString(), target.toString());
            }
            return target;
        }
        Entry from = entry(source, false);
        Entry to = find(target, source, target);
        if (to == null) {
            int rc = rename(source, target, false);
            if (rc == -NativeFiles.EEXIST) {
                throw new FileAlreadyExistsException(target.toString());
            }
            if (rc == -NativeFiles.EXDEV) {
                moveAcross(source, target, null);
            } else if (rc < 0) {
                throw failure(rc, source, target);
            }
            return target;
        }
        if (to.isSameFile(from)) {
            return target;
        }
        if (!replace) {
            throw new FileAlreadyExistsException(target.toString());
        }
        checkReplaceable(target, to, source, false);
        if (!isReachableWithout(target, to, source, false)) {
            throw new NoSuchFileException(source.toString(), target.toString(), null);
        }
        if (!replace(source, target, to, source, target)) {
            moveAcross(source, target, to);
        }
        return target;
    }

    /** The source of a move was replaced before its contents or attributes were read. */
    private static final class SourceChanged extends IOException {
        private static final long serialVersionUID = 1L;
    }

    /**
     * Moves to another file system: copies with the attributes, puts the copy in place, then
     * removes the source. A failure leaves the source and the old target.
     *
     * <p>A source that another process replaces meanwhile is never removed. The move then fails
     * with the replacement at the source. A new target keeps the copy. An old target stays as it
     * was, and the copy waits beside it under a temporary name that the failure gives.
     *
     * <p>The source is opened once, without reading it, and that descriptor stays open to the end,
     * so no other file can be given its inode number. The attributes, the contents and the final
     * comparison all belong to that file.
     */
    private static void moveAcross(Path source, Path target, Entry to) throws IOException {
        int pin = NativeFiles.openPath(bytes(source));
        check(pin, source);
        try {
            long[] values = new long[NativeFiles.ATTR_SLOTS];
            check(NativeFiles.descriptorAttributes(pin, values), source);
            moveAcross(source, new Entry(values), pin, target, to);
        } finally {
            NativeFiles.close(pin);
        }
    }

    private static void moveAcross(Path source, Entry from, int pin, Path target, Entry to)
            throws IOException {
        // A new target is written in place.
        Path copy = to == null ? target : temporaryBeside(target);
        try {
            create(source, from, true, copy, target, pin);
        } catch (SourceChanged changed) {
            throw new FileSystemException(source.toString(), target.toString(), REPLACED);
        }
        boolean done = false;
        boolean kept = false;
        // Whether the copy has been renamed to the target and not renamed back.
        boolean[] atTarget = new boolean[1];
        FileSystemException replaced;
        try {
            if (from.isDirectory()) {
                requireEmpty(source, pin);
            }
            replaced = to == null
                    ? removeSource(source, from, target)
                    : swapIn(copy, source, from, target, to, atTarget);
            done = true;
        } catch (IOException failure) {
            // A source name that holds a file, the original or another, leaves nothing to lose.
            // An empty name or one that cannot be read may mean the copy is all that is left.
            if (!isOccupied(source)) {
                kept = true;
                throw keeping(failure, source, target, atTarget[0] ? target : copy);
            }
            throw failure;
        } finally {
            if (!done && !kept) {
                remove(copy, from.isDirectory());
            }
        }
        if (replaced != null) {
            throw replaced;
        }
    }

    /** Whether something, of any kind, has the name {@code path}. */
    private static boolean isOccupied(Path path) {
        return NativeFiles.attributes(bytes(path), 0, new long[NativeFiles.ATTR_SLOTS]) == 0;
    }

    /**
     * {@code failure}, with the report that the move left the source name empty or unreadable and
     * kept the complete copy at {@code where}.
     */
    private static FileSystemException keeping(IOException failure, Path source, Path target, Path where) {
        FileSystemException kept = new FileSystemException(source.toString(), target.toString(),
                reasonOf(failure) + "; nothing could be read at the source name, so the complete copy was kept at "
                        + where);
        kept.initCause(failure);
        for (Throwable suppressed : failure.getSuppressed()) {
            kept.addSuppressed(suppressed);
        }
        return kept;
    }

    /** What {@code failure} says went wrong, without its names. */
    private static String reasonOf(IOException failure) {
        String reason = failure instanceof FileSystemException
                ? ((FileSystemException) failure).getReason() : failure.getMessage();
        return reason == null ? failure.getClass().getSimpleName() : reason;
    }

    /** What a look at the source, once it was set aside, found. */
    private enum Look {
        /** It is the file that was copied. */
        SAME,
        /** It is another file. */
        OTHER,
        /** The name holds nothing. */
        MISSING,
        /** It could not be looked at. */
        UNKNOWN
    }

    /** The head of a failure that says what was found at the source. */
    private static String found(Look look, boolean sourceBack, IOException unknown) {
        if (look == Look.MISSING) {
            return "was removed during the move";
        }
        if (look == Look.OTHER) {
            return sourceBack ? REPLACED : "was replaced during the move";
        }
        return "could not be checked during the move (" + reasonOf(unknown) + ")";
    }

    private static final String REPLACED = "was replaced during the move, so it was left in place";

    /**
     * Removes the source of a move that has made its copy at {@code target}. Returns null once it
     * is removed, and the failure to throw when the source is no longer the file that {@code
     * from} describes, which is left where it is.
     *
     * <p>The source is renamed aside and looked at there, because a name can come to mean another
     * file between a look and a removal.
     */
    private static FileSystemException removeSource(Path source, Entry from, Path target)
            throws IOException {
        NativeFiles.holdSignals();
        try {
            SetAside original = SetAside.of(source, from);
            Look look;
            IOException unknown = null;
            try {
                look = original.isSameFile(from) ? Look.SAME : Look.OTHER;
            } catch (IOException failure) {
                look = Look.UNKNOWN;
                unknown = failure;
            }
            if (look != Look.SAME) {
                IOException trouble = new IOException();
                boolean sourceBack = original.restore(trouble);
                FileSystemException replaced =
                        new FileSystemException(source.toString(), target.toString(),
                                found(look, sourceBack, unknown) + "; the copy is at the target"
                                        + (sourceBack ? "" : ", and what was at the source is at "
                                                + original.aside));
                for (Throwable suppressed : trouble.getSuppressed()) {
                    replaced.addSuppressed(suppressed);
                }
                return replaced;
            }
            int rc = original.delete();
            if (rc < 0) {
                IOException failure = notDeleted(rc, source);
                original.restore(failure);
                throw failure;
            }
            return null;
        } finally {
            NativeFiles.releaseSignals();
        }
    }

    /**
     * Puts {@code copy} at the existing {@code target} and removes {@code source}. The old target
     * and the source are only renamed, which can be undone, until the old target is removed.
     * Returns null once both are done. When the source is no longer the file that {@code from}
     * describes, it puts everything back, which leaves the copy at its temporary name, and returns
     * the failure to throw.
     *
     * <p>Removing the old target is also the only way to learn that a directory which cannot be
     * listed is not empty.
     */
    private static FileSystemException swapIn(Path copy, Path source, Entry from, Path target, Entry to,
            boolean[] atTarget) throws IOException {
        NativeFiles.holdSignals();
        try {
            return swapInHeld(copy, source, from, target, to, atTarget);
        } finally {
            NativeFiles.releaseSignals();
        }
    }

    private static FileSystemException swapInHeld(Path copy, Path source, Entry from, Path target, Entry to,
            boolean[] atTarget) throws IOException {
        SetAside old = SetAside.of(target, to);
        int rc = rename(copy, target, false);
        if (rc < 0) {
            IOException failure = failure(rc, target, null);
            old.restore(failure);
            throw failure;
        }
        atTarget[0] = true;
        SetAside original = null;
        Look look;
        IOException unknown = null;
        try {
            // Renaming the source takes the permission that removing it takes.
            original = SetAside.of(source, from);
            look = original.isSameFile(from) ? Look.SAME : Look.OTHER;
        } catch (IOException failure) {
            if (original == null && isOccupied(source)) {
                // A file holds the source name and stays where it is, so the copy is not needed.
                atTarget[0] = !withdraw(copy, target, old, failure);
                throw failure;
            }
            look = original == null && failure instanceof NoSuchFileException
                    ? Look.MISSING : Look.UNKNOWN;
            unknown = failure;
        }
        if (look != Look.SAME) {
            // The old target stays, and the copy may be all that is left of the file. Each undo
            // is tried whatever the others did, and the failure says where each file ended up.
            IOException trouble = new IOException();
            if (unknown != null) {
                trouble.addSuppressed(unknown);
            }
            boolean sourceBack = original == null || original.restore(trouble);
            int moved = rename(target, copy, false);
            boolean copyBack = moved == 0;
            atTarget[0] = !copyBack;
            if (!copyBack) {
                trouble.addSuppressed(new FileSystemException(copy.toString(), target.toString(),
                        "could not be moved back (" + NativeFiles.message(-moved)
                                + "), so the copy is still at " + target));
            }
            // The old target's name is taken while the copy is there.
            boolean oldBack = copyBack && old.restore(trouble);
            String head = found(look, sourceBack, unknown);
            // A source that was never set aside has no location to give.
            String reason;
            if (sourceBack && copyBack && oldBack) {
                reason = head + "; the old target is back and a complete copy is at " + copy;
            } else {
                reason = head + "; "
                        + (original == null ? "" : "what was at the source is at "
                                + (sourceBack ? source : original.aside) + ", ")
                        + "the old target is at " + (oldBack ? target : old.aside)
                        + " and a complete copy is at " + (copyBack ? copy : target);
            }
            FileSystemException replaced = new FileSystemException(source.toString(), target.toString(), reason);
            for (Throwable suppressed : trouble.getSuppressed()) {
                replaced.addSuppressed(suppressed);
            }
            return replaced;
        }
        rc = old.delete();
        if (rc < 0) {
            IOException failure = notDeleted(rc, target);
            if (original.restore(failure)) {
                if (withdraw(copy, target, old, failure)) {
                    atTarget[0] = false;
                }
            } else {
                // The source has only a temporary name now, so the copy stays at the target.
                failure.addSuppressed(old.left());
            }
            throw failure;
        }
        rc = original.delete();
        if (rc < 0) {
            // The new target is complete and stays, and the source gets its name back.
            IOException failure = notDeleted(rc, source);
            original.restore(failure);
            throw failure;
        }
        return null;
    }

    /**
     * Renames what is at {@code target} back to {@code from}, and puts the old target back.
     * Returns whether the copy is back at {@code from}.
     */
    private static boolean withdraw(Path from, Path target, SetAside old, IOException failure) {
        int rc = rename(target, from, false);
        if (rc < 0) {
            failure.addSuppressed(old.stranded(rc));
            return false;
        }
        old.restore(failure);
        return true;
    }

    private static IOException notDeleted(int rc, Path path) {
        return rc == -NativeFiles.ENOTEMPTY || rc == -NativeFiles.EEXIST
                ? new DirectoryNotEmptyException(path.toString())
                : failure(rc, path, null);
    }

    /**
     * Throws unless the directory that {@code pin} holds open is empty. The listing reads that
     * directory, whatever the name {@code directory} means now.
     */
    private static void requireEmpty(Path directory, int pin) throws IOException {
        int[] errno = new int[1];
        String[] names = NativeFiles.list(NativeFiles.path("/proc/self/fd/" + pin), errno);
        if (names == null) {
            check(-errno[0], directory);
        }
        if (names.length > 0) {
            throw new DirectoryNotEmptyException(directory.toString());
        }
    }

    /** The {@code pin} of a copy, which holds no source open. */
    private static final int NOT_PINNED = -1;

    /**
     * Makes {@code destination}, which must not exist, a copy of {@code source}: a file with its
     * contents, an empty directory, or the same link. A failure leaves nothing there. Errors about
     * the destination name {@code target}.
     *
     * <p>A move passes {@code pin}, a descriptor that holds the source open, and {@code from} then
     * describes that file. The copy reads only that file, not a link or another file that has
     * taken the name, and throws {@link SourceChanged} before it writes anything else when the
     * name no longer means it.
     */
    private static void create(Path source, Entry from, boolean preserve, Path destination, Path target,
            int pin) throws IOException {
        Entry bound = pin == NOT_PINNED ? null : from;
        if (from.isLink()) {
            int[] errno = new int[1];
            byte[] linked = pin == NOT_PINNED
                    ? NativeFiles.linkTarget(bytes(source), errno)
                    : NativeFiles.descriptorLinkTarget(pin, errno);
            if (linked == null) {
                check(-errno[0], source);
            }
            check(NativeFiles.symlink(linked, bytes(destination)), target);
            if (preserve) {
                NativeFiles.copyLinkOwner(bytes(destination), from.values);
            }
        } else if (from.isDirectory()) {
            if (!preserve) {
                check(NativeFiles.mkdirWithMode(bytes(destination), from.mode() & 01777), target);
                return;
            }
            long[] granted = new long[1];
            check(NativeFiles.createPrivate(bytes(destination), from.mode() & 01777, 1, granted), target);
            boolean done = false;
            try {
                preserveDirectory(source, from, destination, (int) granted[0], target, bound);
                done = true;
            } finally {
                if (!done) {
                    remove(destination, true);
                }
            }
        } else {
            createFile(source, from, preserve, destination, target, bound);
        }
    }

    /** Opens {@code source} for reading, as the file {@code bound} describes when it is not null. */
    private static int openSource(Path source, Entry bound) throws IOException {
        int in = NativeFiles.open(bytes(source), bound == null ? NativeFiles.READ
                : NativeFiles.READ | NativeFiles.NOFOLLOW);
        if (bound != null && in == -NativeFiles.ELOOP) {
            throw new SourceChanged();
        }
        check(in, source);
        if (bound != null) {
            long[] values = new long[NativeFiles.ATTR_SLOTS];
            int rc = NativeFiles.descriptorAttributes(in, values);
            if (rc < 0 || !new Entry(values).isSameFile(bound)) {
                NativeFiles.close(in);
                check(rc, source);
                throw new SourceChanged();
            }
        }
        return in;
    }

    private static void preserveDirectory(Path source, Entry from, Path destination, int granted, Path target,
            Entry bound) throws IOException {
        int in = openSource(source, bound);
        try {
            int out = NativeFiles.open(bytes(destination), NativeFiles.READ | NativeFiles.NOFOLLOW);
            check(out, target);
            try {
                preserve(in, out, from, granted, target);
            } finally {
                NativeFiles.close(out);
            }
        } finally {
            NativeFiles.close(in);
        }
    }

    private static void createFile(Path source, Entry from, boolean preserve, Path destination, Path target,
            Entry bound) throws IOException {
        int in = openSource(source, bound);
        try {
            // The new file gets the permission and sticky bits, less the umask. With
            // COPY_ATTRIBUTES it is private until it has its owner.
            long[] granted = new long[1];
            int out = preserve
                    ? NativeFiles.createPrivate(bytes(destination), from.mode() & 01777, 0, granted)
                    : NativeFiles.create(bytes(destination), from.mode() & 01777);
            check(out, target);
            boolean done = false;
            boolean open = true;
            try {
                transfer(in, out, source, target);
                if (preserve) {
                    preserve(in, out, from, (int) granted[0], target);
                }
                open = false;
                check(NativeFiles.close(out), target);
                done = true;
            } finally {
                if (open) {
                    NativeFiles.close(out);
                }
                if (!done) {
                    remove(destination, false);
                }
            }
        } finally {
            NativeFiles.close(in);
        }
    }

    private static void transfer(int in, int out, Path source, Path target) throws IOException {
        byte[] buf = new byte[65536];
        while (true) {
            int n = NativeFiles.read(in, buf, 0, buf.length);
            if (n == 0) {
                return;
            }
            int rc = n < 0 ? n : NativeFiles.write(out, buf, 0, n);
            if (rc < 0) {
                throw new FileSystemException(source.toString(), target.toString(), NativeFiles.message(-rc));
            }
        }
    }

    private static void preserve(int in, int out, Entry from, int granted, Path target) throws IOException {
        if (from.hasTimeTheJvmCannotSet()) {
            check(-NativeFiles.EINVAL, target);
        }
        check(NativeFiles.copyMetadata(in, out, from.values, granted), target);
    }

    /**
     * Throws for a target directory that cannot be deleted because of what it is. {@code source}
     * is the file that would replace it, or null for a stream.
     */
    private static void checkReplaceable(Path target, Entry to, Path source, boolean follow)
            throws IOException {
        if (!to.isDirectory()) {
            return;
        }
        Path name = target.getFileName();
        if (name != null && (name.toString().equals(".") || name.toString().equals(".."))) {
            // rmdir refuses both names, so this removes nothing and only reports why.
            int rc = remove(target, true);
            if (rc == -NativeFiles.ENOTEMPTY || rc == -NativeFiles.EEXIST) {
                throw new DirectoryNotEmptyException(target.toString());
            }
            check(rc, target);
        }
        // A directory that cannot be listed is found out when it is removed, unless the source
        // is inside it.
        String[] names = NativeFiles.list(bytes(target), new int[1]);
        if (names != null ? names.length > 0 : source != null && isUnder(source, follow, to)) {
            throw new DirectoryNotEmptyException(target.toString());
        }
    }

    /** Whether the file that {@code source} names lies somewhere under {@code directory}. */
    private static boolean isUnder(Path source, boolean follow, Entry directory) {
        Path path = source;
        // Linux follows at most 40 links.
        for (int links = 0; follow && links < 40; links++) {
            String linked = NativeFiles.readlink(path.toString());
            if (linked == null) {
                break;
            }
            path = path.resolveSibling(linked);
        }
        String name = String.valueOf(path.getFileName());
        Path parent = name.equals(".") || name.equals("..") ? path.resolve("..") : path.getParent();
        Path above = parent == null ? Path.of(".") : parent;
        Entry below = null;
        while (true) {
            long[] values = new long[NativeFiles.ATTR_SLOTS];
            if (NativeFiles.attributes(bytes(above), 1, values) != 0) {
                return false;
            }
            Entry here = new Entry(values);
            if (here.isSameFile(directory)) {
                return true;
            }
            // The root is its own parent.
            if (below != null && here.isSameFile(below)) {
                return false;
            }
            below = here;
            above = above.resolve("..");
        }
    }

    /**
     * Whether {@code source} still names a file with {@code target} gone. A source reached through
     * a target that is a link or a directory does not, and the JVM, which deletes the target first,
     * fails for it.
     */
    private static boolean isReachableWithout(Path target, Entry to, Path source, boolean follow)
            throws IOException {
        if (!to.isLink() && !to.isDirectory()) {
            return true;
        }
        long[] values = new long[NativeFiles.ATTR_SLOTS];
        NativeFiles.holdSignals();
        try {
            SetAside old = SetAside.of(target, to);
            boolean reachable = NativeFiles.attributes(bytes(source), follow ? 1 : 0, values) == 0;
            old.restore();
            return reachable;
        } finally {
            NativeFiles.releaseSignals();
        }
    }

    /**
     * Renames {@code from} over the existing {@code target}. Returns false when the two are on
     * different file systems. Any other failure is thrown, naming {@code file} and {@code other},
     * with the target as it was.
     */
    private static boolean replace(Path from, Path target, Entry to, Path file, Path other)
            throws IOException {
        NativeFiles.holdSignals();
        try {
            return replaceHeld(from, target, to, file, other);
        } finally {
            NativeFiles.releaseSignals();
        }
    }

    private static boolean replaceHeld(Path from, Path target, Entry to, Path file, Path other)
            throws IOException {
        int rc = rename(from, target, true);
        if (rc == 0) {
            return true;
        }
        if (rc == -NativeFiles.EXDEV) {
            return false;
        }
        // rename(2) puts no directory over a file and no file over a directory. With the target
        // set aside it can, and any other failure happens again.
        SetAside old = SetAside.of(target, to);
        rc = rename(from, target, false);
        if (rc < 0) {
            IOException failure = failure(rc, file, other);
            old.restore(failure);
            throw failure;
        }
        rc = old.delete();
        if (rc < 0) {
            IOException failure = notDeleted(rc, target);
            withdraw(from, target, old, failure);
            throw failure;
        }
        return true;
    }

    /** {@link #replace} with a copy made beside the target, which is on its file system. */
    private static void replaceBeside(Path copy, Path target, Entry to) throws IOException {
        if (!replace(copy, target, to, target, null)) {
            throw failure(-NativeFiles.EXDEV, target, null);
        }
    }

    /** The bytes of one name, for a call that takes a folder and a name inside it. */
    private static byte[] nameBytes(Path name) {
        return NativeFiles.path(name.toString());
    }

    /** The folder that holds {@code path}, as bytes. */
    private static byte[] folderBytes(Path path) {
        Path parent = path.getParent();
        return bytes(parent == null ? Path.of("") : parent);
    }

    /**
     * A file or directory renamed to a temporary name beside its own, which can be undone. Every
     * call names the folder and then a name inside it, so none needs a path longer than the one
     * the file already has.
     */
    private static final class SetAside {
        private final Path path;
        private final Path aside;
        private final boolean directory;
        private final byte[] folder;
        private final byte[] pathName;
        private final byte[] asideName;

        private SetAside(Path path, Path aside, boolean directory) {
            this.path = path;
            this.aside = aside;
            this.directory = directory;
            this.folder = folderBytes(path);
            this.pathName = nameBytes(path.getFileName());
            this.asideName = nameBytes(aside.getFileName());
        }

        static SetAside of(Path path, Entry entry) throws IOException {
            SetAside set = new SetAside(path, temporaryBeside(path), entry.isDirectory());
            check(NativeFiles.renameIn(set.folder, set.pathName, set.asideName), path);
            return set;
        }

        /**
         * Whether it is the file {@code expected} describes. When that cannot be told, the failure
         * is thrown and it stays aside.
         */
        boolean isSameFile(Entry expected) throws IOException {
            long[] values = new long[NativeFiles.ATTR_SLOTS];
            int rc = NativeFiles.attributesIn(folder, asideName, values);
            if (rc < 0) {
                throw failure(rc, path, null);
            }
            return new Entry(values).isSameFile(expected);
        }

        /** Puts it back. */
        void restore() throws IOException {
            int rc = NativeFiles.renameIn(folder, asideName, pathName);
            if (rc < 0) {
                throw stranded(rc);
            }
        }

        /**
         * Puts it back after {@code failure}, which carries any second failure. Returns whether it
         * is back.
         */
        boolean restore(IOException failure) {
            int rc = NativeFiles.renameIn(folder, asideName, pathName);
            if (rc < 0) {
                failure.addSuppressed(stranded(rc));
            }
            return rc == 0;
        }

        /** The failure to put it back, which tells the user where it is. */
        FileSystemException stranded(int rc) {
            return new FileSystemException(aside.toString(), path.toString(),
                    "could not be moved back (" + NativeFiles.message(-rc) + "), so what was at "
                            + path + " is now at " + aside);
        }

        /** Tells the user where it is, when it stays aside. */
        FileSystemException left() {
            return new FileSystemException(aside.toString(), path.toString(),
                    "what was at " + path + " is now at " + aside);
        }

        /** Removes it. Returns 0 or a negated errno. */
        int delete() {
            return NativeFiles.removeIn(folder, asideName, directory ? 1 : 0);
        }
    }
}

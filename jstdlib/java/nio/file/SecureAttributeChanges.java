package java.nio.file;

import java.io.IOException;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import brolga.internal.NativeFiles;

/** Attribute changes through an open directory descriptor. */
final class SecureAttributeChanges {
    private SecureAttributeChanges() {
    }

    private static void failed(int rc, Path path) throws IOException {
        if (rc < 0) {
            throw NativeFiles.nioException(-rc, path == null ? null : path.toString(), null);
        }
    }

    /** A null time stays as it is. With both null the file is still opened, and a failure to open it throws. */
    static void setTimes(long handle, byte[] name, boolean follow, FileTime modified, FileTime accessed,
            Path path) throws IOException {
        long[] times = new long[4];
        int flags = follow ? 0 : NativeFiles.TIMES_NOFOLLOW;
        if (modified != null) {
            flags |= NativeFiles.TIMES_MODIFIED;
            AttributeViews.split(AttributeViews.nanoseconds(modified), times, 0);
        }
        if (accessed != null) {
            flags |= NativeFiles.TIMES_ACCESSED;
            AttributeViews.split(AttributeViews.nanoseconds(accessed), times, 2);
        }
        failed(NativeFiles.setTimesAt(handle, name, flags, times), path);
    }

    static void setPermissions(long handle, byte[] name, boolean follow, int mode,
            Path path) throws IOException {
        failed(NativeFiles.chmodAt(handle, name, mode, follow ? 1 : 0), path);
    }

    /** The id of {@code owner}, which must be a user of this file system. */
    static int user(UserPrincipal owner) throws IOException {
        if (!(owner instanceof UnixPrincipal principal)) {
            throw new ProviderMismatchException();
        }
        if (principal.isGroup()) {
            throw new IOException("'owner' parameter can't be a group");
        }
        return principal.id();
    }

    /** The id of {@code group}, which must be a group of this file system. */
    static int group(GroupPrincipal group) {
        if (!(group instanceof UnixPrincipal principal) || !principal.isGroup()) {
            throw new ProviderMismatchException();
        }
        return principal.id();
    }

    /** Changes the user and the group, where -1 keeps the one the entry has. */
    static void setOwnership(long handle, byte[] name, boolean follow, int user, int group, Path path)
            throws IOException {
        failed(NativeFiles.chownAt(handle, name, user, group, follow ? 1 : 0), path);
    }
}

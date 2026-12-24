package java.nio.file;

import java.io.IOException;
import brolga.internal.NativeFiles;

final class UnixFileStore extends FileStore {
    private final String mount;
    private final String name;
    private final String type;
    private final boolean readOnly;

    UnixFileStore(String mount, String name, String type, boolean readOnly) {
        this.mount = mount;
        this.name = name;
        this.type = type;
        this.readOnly = readOnly;
    }

    /** The mount point, then the device in brackets, as the JVM prints a store. */
    @Override
    public String toString() {
        return mount + " (" + name + ")";
    }

    /** Two stores are equal with one mount point and one device; a device can be mounted at two places. */
    @Override
    public boolean equals(Object other) {
        return other instanceof UnixFileStore store && mount.equals(store.mount) && name.equals(store.name);
    }

    @Override
    public int hashCode() {
        return 31 * mount.hashCode() + name.hashCode();
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String type() {
        return type;
    }

    @Override
    public boolean isReadOnly() {
        return readOnly;
    }

    @Override
    public long getUsableSpace() throws IOException {
        long bytes = NativeFiles.usableSpace(NativeFiles.path(mount));
        if (bytes < 0) {
            throw NativeFiles.nioException((int) -bytes, mount, null);
        }
        return bytes;
    }
}

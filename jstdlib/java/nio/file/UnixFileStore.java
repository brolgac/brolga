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

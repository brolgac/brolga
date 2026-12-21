package java.nio.file;

import java.nio.file.spi.FileSystemProvider;

final class UnixFileSystemProvider extends FileSystemProvider {
    static final UnixFileSystemProvider INSTANCE = new UnixFileSystemProvider();

    private UnixFileSystemProvider() {
    }

    @Override
    public String getScheme() {
        return "file";
    }
}

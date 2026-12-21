package java.nio.file;

import java.io.IOException;
import java.nio.file.spi.FileSystemProvider;
import java.util.List;
import java.util.Set;

final class UnixFileSystem extends FileSystem {
    static final UnixFileSystem INSTANCE = new UnixFileSystem();

    private UnixFileSystem() {
    }

    @Override
    public void close() throws IOException {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean isOpen() {
        return true;
    }

    @Override
    public boolean isReadOnly() {
        return false;
    }

    @Override
    public String getSeparator() {
        return "/";
    }

    @Override
    public Iterable<Path> getRootDirectories() {
        return List.of(Path.of("/"));
    }

    @Override
    public Set<String> supportedFileAttributeViews() {
        return Set.of("basic", "posix", "owner", "unix");
    }

    @Override
    public Path getPath(String first, String... more) {
        return Path.of(first, more);
    }

    @Override
    public PathMatcher getPathMatcher(String syntaxAndPattern) {
        return UnixPathMatcher.of(syntaxAndPattern);
    }

    @Override
    public FileSystemProvider provider() {
        return UnixFileSystemProvider.INSTANCE;
    }
}

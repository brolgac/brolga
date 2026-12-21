package java.nio.file.spi;

import java.io.IOException;
import java.nio.file.Path;

/** A program's own answer to {@link java.nio.file.Files#probeContentType}, listed as a service. */
public abstract class FileTypeDetector {
    protected FileTypeDetector() {
    }

    /** The media type of {@code path}, or null when this detector does not know it. */
    public abstract String probeContentType(Path path) throws IOException;
}

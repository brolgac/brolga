package java.nio.file;

/** Thrown when following symbolic links leads a walk back to a directory it is inside. */
public class FileSystemLoopException extends FileSystemException {
    public FileSystemLoopException(String file) {
        super(file);
    }
}

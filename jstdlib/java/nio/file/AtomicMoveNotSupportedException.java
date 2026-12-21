package java.nio.file;

/** Thrown when a file cannot be moved atomically, such as to another file system. */
public class AtomicMoveNotSupportedException extends FileSystemException {
    public AtomicMoveNotSupportedException(String source, String target, String reason) {
        super(source, target, reason);
    }
}

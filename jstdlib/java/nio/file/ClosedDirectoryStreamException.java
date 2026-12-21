package java.nio.file;

/** An operation was attempted on a closed secure directory stream. */
public class ClosedDirectoryStreamException extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    public ClosedDirectoryStreamException() {
    }
}

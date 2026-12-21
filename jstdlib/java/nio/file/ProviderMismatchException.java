package java.nio.file;

/** Thrown when an object made by another file system provider is passed to this one. */
public class ProviderMismatchException extends IllegalArgumentException {
    public ProviderMismatchException() {
    }

    public ProviderMismatchException(String msg) {
        super(msg);
    }
}

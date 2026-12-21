package java.lang;

/** Thrown when a class file has a major or minor version number outside the supported range. */
public class UnsupportedClassVersionError extends ClassFormatError {
    public UnsupportedClassVersionError() {
        super();
    }

    public UnsupportedClassVersionError(String s) {
        super(s);
    }
}

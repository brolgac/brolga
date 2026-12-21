package java.lang;

/** Thrown when a verifier detects an internal inconsistency or security problem in a class file. */
public class VerifyError extends LinkageError {
    public VerifyError() {
        super();
    }

    public VerifyError(String s) {
        super(s);
    }
}

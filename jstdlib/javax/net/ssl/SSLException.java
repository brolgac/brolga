package javax.net.ssl;

/** SSLException as specified by the Java 25 API. */
public class SSLException extends java.io.IOException {
    public SSLException(String reason) {
        super(reason);
    }

    public SSLException(String message, Throwable cause) {
        super(message, cause);
    }

    public SSLException(Throwable cause) {
        super(cause);
    }
}

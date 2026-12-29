package javax.net.ssl;

/** SSLKeyException as specified by the Java 25 API. */
public class SSLKeyException extends SSLException {
    public SSLKeyException(String reason) {
        super(reason);
    }

    public SSLKeyException(String message, Throwable cause) {
        super(message, cause);
    }
}

package javax.net.ssl;

/** SSLHandshakeException as specified by the Java 25 API. */
public class SSLHandshakeException extends SSLException {
    public SSLHandshakeException(String reason) {
        super(reason);
    }

    public SSLHandshakeException(String message, Throwable cause) {
        super(message, cause);
    }
}

package javax.net.ssl;

/** SSLProtocolException as specified by the Java 25 API. */
public class SSLProtocolException extends SSLException {
    public SSLProtocolException(String reason) {
        super(reason);
    }

    public SSLProtocolException(String message, Throwable cause) {
        super(message, cause);
    }
}

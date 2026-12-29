package javax.net.ssl;

/** SSLPeerUnverifiedException as specified by the Java 25 API. */
public class SSLPeerUnverifiedException extends SSLException {
    public SSLPeerUnverifiedException(String reason) {
        super(reason);
    }

    public SSLPeerUnverifiedException(String message, Throwable cause) {
        super(message, cause);
    }
}

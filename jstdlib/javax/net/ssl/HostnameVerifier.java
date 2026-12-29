package javax.net.ssl;

/** Asked about a server whose certificate does not name the host of the URL. */
public interface HostnameVerifier {
    boolean verify(String hostname, SSLSession session);
}

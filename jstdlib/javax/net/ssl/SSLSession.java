package javax.net.ssl;

/** The negotiated identity and protocol metadata of a TLS connection. */
public interface SSLSession {
    byte[] getId();
    long getCreationTime();
    long getLastAccessedTime();
    void invalidate();
    boolean isValid();
    String getCipherSuite();
    String getProtocol();
    String getPeerHost();
    int getPeerPort();
    int getPacketBufferSize();
    int getApplicationBufferSize();
}

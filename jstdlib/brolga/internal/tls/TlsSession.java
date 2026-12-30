package brolga.internal.tls;

import javax.net.ssl.SSLSession;

/** Copied metadata remains usable after native connection resources have been released. */
final class TlsSession implements SSLSession {
    private final byte[] id;
    private final long created;
    private final String cipher;
    private final String protocol;
    private final String host;
    private final int port;
    private volatile boolean valid;

    TlsSession(byte[] id, long created, String cipher, String protocol, String host, int port,
            boolean valid) {
        this.id = id;
        this.created = created;
        this.cipher = cipher;
        this.protocol = protocol;
        this.host = host;
        this.port = port;
        this.valid = valid;
    }

    static TlsSession invalid(String host, int port) {
        return new TlsSession(new byte[0], 0, "SSL_NULL_WITH_NULL_NULL", "NONE", host, port, false);
    }

    @Override public byte[] getId() { return id.clone(); }
    @Override public long getCreationTime() { return created; }
    @Override public long getLastAccessedTime() { return created; }
    // Without the session's monitor, which is the program's and is not waited for.
    @Override public void invalidate() { valid = false; }
    @Override public boolean isValid() { return valid; }
    @Override public String getCipherSuite() { return cipher; }
    @Override public String getProtocol() { return protocol; }
    @Override public String getPeerHost() { return host; }
    @Override public int getPeerPort() { return port; }
    @Override public int getPacketBufferSize() { return 18437; }
    @Override public int getApplicationBufferSize() { return TlsRecords.RECORD; }
}

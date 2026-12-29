package brolga.internal.tls;

import java.io.IOException;

/** What the library's HTTP clients ask of a TLS socket beyond {@code SSLSocket}. */
public interface TlsControl {
    /**
     * Before the handshake: the chain is checked but not the name, which the caller then asks
     * {@link #isFor} about before it sends anything.
     */
    void leaveNameUnchecked() throws IOException;

    boolean isHandshaken();

    /** Before the handshake: offers no version but these, of what the settings allow. */
    void offerVersions(boolean tls12, boolean tls13) throws IOException;

    /** After the handshake: whether the server's certificate names {@code host}. */
    boolean isFor(String host) throws IOException;

    /** Whether input has been received that the socket's stream has not given out. */
    boolean holdsInput() throws IOException;

    /** Whether the transport's stream has ended, which ends a connection without a TLS failure. */
    boolean streamEnded();
}

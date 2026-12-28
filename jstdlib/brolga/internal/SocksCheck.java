package brolga.internal;

/** Which sockets the default proxy selector does not concern. */
public final class SocksCheck {
    /** A socket that connects where its owner has chosen. */
    public interface Direct {}

    private SocksCheck() {}
}

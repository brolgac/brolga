package brolga.internal.tls;

/** Public OpenSSL constants checked equal in the 3.0.0 and 4.0.4 headers. */
final class TlsConstants {
    private TlsConstants() {}

    // ssl.h.in
    static final int SET_MODE = 33;
    static final long AUTO_RETRY = 0x4;
    static final int VERIFY_PEER = 0x01;
    static final int WANT_READ = 2;
    static final int WANT_WRITE = 3;
    static final int ZERO_RETURN = 6;
    static final int SET_MIN_VERSION = 123;
    static final int SET_MAX_VERSION = 124;
    static final int GET_MIN_VERSION = 130;
    static final int GET_MAX_VERSION = 131;
    static final int SET_SERVER_NAME = 55;
    static final long NO_RENEGOTIATION = 1L << 30;
    static final long NO_COMPRESSION = 1L << 17;
    static final long IGNORE_UNEXPECTED_EOF = 1L << 7;
    static final long LEGACY_SERVER_CONNECT = 1L << 2;
    static final long UNSAFE_RENEGOTIATION = 1L << 18;
    static final long ENABLE_KTLS = 1L << 3;

    // prov_ssl.h
    static final int TLS_1_2 = 0x0303;
    static final int TLS_1_3 = 0x0304;

    // tls1.h
    static final int DNS_SERVER_NAME = 0;

    // x509v3.h.in
    static final int NO_PARTIAL_WILDCARDS = 0x4;
    static final int NEVER_CHECK_SUBJECT = 0x20;
    /** A name is matched in the subject alternative names only (RFC 9525, section 2). */
    static final int HOST_FLAGS = NO_PARTIAL_WILDCARDS | NEVER_CHECK_SUBJECT;

    // x509_vfy.h.in
    static final long USE_CHECK_TIME = 0x2;
    static final long NO_CHECK_TIME = 0x200000;
    static final long VERIFIED = 0;
    static final long HOSTNAME_MISMATCH = 62;
    static final long IP_ADDRESS_MISMATCH = 64;

    // bio.h.in
    static final int SHUTDOWN_WRITE = 142;
    static final int WRITE_PENDING = 13;
}

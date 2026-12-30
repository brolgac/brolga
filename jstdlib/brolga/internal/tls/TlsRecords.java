package brolga.internal.tls;

import java.lang.foreign.Arena;
import java.lang.ref.Reference;
import java.lang.foreign.MemorySegment;
import java.net.InetAddress;
import java.util.Objects;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLProtocolException;

import static java.lang.foreign.ValueLayout.*;
import static brolga.internal.tls.TlsConstants.*;

/** A client record engine over caller-supplied ciphertext, with no transport or C callbacks. */
public final class TlsRecords implements AutoCloseable {
    public static final int INPUT = -2;
    public static final int OUTPUT = -3;
    public static final int END = -1;
    // ssl3.h, SSL3_RT_MAX_PLAIN_LENGTH: checked equal in OpenSSL 3.0.0 and 4.0.4.
    public static final int RECORD = 16384;
    // ssl3.h, SSL3_RT_MAX_TLS13_ENCRYPTED_OVERHEAD and SSL3_RT_HEADER_LENGTH, both versions.
    static final int OUTGOING_RECORD = RECORD + 256 + 5;

    private final OpenSsl api;
    private final TlsResources resources;
    private TlsReaper.Entry cleanup;
    private final Arena arena;
    private final MemorySegment scratch;
    private final MemorySegment writing;
    private final MemorySegment size;
    private final String expected;
    private final String asked;
    private final byte[] literal;
    private final boolean identified;
    private MemorySegment ssl = MemorySegment.NULL;
    private MemorySegment network = MemorySegment.NULL;
    private boolean authenticated;
    /** This side accepts the handshake, which it can't finish: it has no certificate. */
    private boolean server;
    /** A certificate arrived and was refused, so the server's extensions had been read. */
    private volatile boolean refusedCertificate;
    private boolean receivedClose;
    private boolean sentClose;
    /** SSL_shutdown has been called, whether or not it has finished: nothing more is written. */
    private boolean closingOutput;
    private boolean transportEnded;
    private boolean closed;
    private int pendingWrite;
    /** Set before any text of the failure is built, so that running out of memory leaves it set. */
    private boolean broken;
    /** OpenSSL itself ended the connection, so what it queued then is its alert for the peer. */
    private boolean alertDue;
    /** What was queued for the peer before the last call that may add an alert. */
    private long queued;
    /** The first failure, which each later one has as its cause. */
    private SSLException failure;
    private TlsSession session;
    private long handshakeTime;
    private boolean writeNeedsOutput;

    /** Null address selects DNS checking; otherwise check precisely the supplied 4/16 IP bytes. */
    public TlsRecords(String host, byte[] address) throws SSLException {
        this(host, address, true);
    }

    private TlsRecords(String host, byte[] address, boolean identified) throws SSLException {
        asked = host;
        literal = address;
        this.identified = identified;
        // Validation precedes library initialization and, critically, any transport output.
        expected = peer(host, address);
        api = OpenSsl.load();
        arena = Arena.ofShared();
        resources = new TlsResources(api, arena);
        boolean kept = false;
        try {
            scratch = arena.allocate(OUTGOING_RECORD, 8);
            writing = arena.allocate(RECORD, 8);
            size = arena.allocate(JAVA_LONG);
            setup(address);
            cleanup = TlsReaper.register(this, resources);
            kept = true;
        } finally {
            if (!kept) {
                release();
            }
        }
    }

    /** Validates the logical identity without doing name service or starting TLS. */
    public static String peer(String host, byte[] address) throws SSLHandshakeException {
        if (host != null) {
            for (int i = 0; i < host.length(); i++) {
                if (host.charAt(i) > 127) {
                    throw new SSLHandshakeException("TLS expected host " + host
                            + ": non-ASCII host names are not supported");
                }
            }
        }
        if (address != null) {
            if (address.length != 4 && address.length != 16) {
                throw new SSLHandshakeException("TLS expected a 4 or 16 byte peer address");
            }
            try {
                return InetAddress.getByAddress(address).getHostAddress();
            } catch (java.net.UnknownHostException impossible) {
                throw new AssertionError("a 4 or 16 byte address is valid", impossible);
            }
        }
        if (host == null || host.isEmpty()) {
            throw new SSLHandshakeException("TLS expected a nonempty host name");
        }
        String name = host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
        int label = 0;
        for (int i = 0; i <= name.length(); i++) {
            char c = i == name.length() ? '.' : name.charAt(i);
            if (c == '.') {
                if (label == 0 || label > 63 || name.charAt(i - 1) == '-') {
                    throw badName(host);
                }
                label = 0;
            } else {
                if (!(c >= 'a' && c <= 'z') && !(c >= 'A' && c <= 'Z')
                        && !(c >= '0' && c <= '9') && !(c == '-' && label != 0)) {
                    throw badName(host);
                }
                label++;
            }
        }
        if (name.length() > 253) {
            throw badName(host);
        }
        return name;
    }

    private static SSLHandshakeException badName(String host) {
        return new SSLHandshakeException("TLS expected host " + host + ": invalid DNS name");
    }

    private void setup(byte[] address) throws SSLException {
        connection(TlsContext.get(api));
        MemorySegment parameters = api.SSL_get0_param(ssl);
        require(api.X509_VERIFY_PARAM_clear_flags(parameters, NO_CHECK_TIME | USE_CHECK_TIME) == 1,
                "enabling current certificate validity checks");
        api.X509_VERIFY_PARAM_set_hostflags(parameters, HOST_FLAGS);
        try (Arena names = Arena.ofConfined()) {
            if (address == null) {
                MemorySegment name = names.allocateFrom(expected);
                if (identified) {
                    require(api.X509_VERIFY_PARAM_set1_host(parameters, name, expected.length()) == 1,
                            "configuring the expected host name");
                }
                require(api.SSL_ctrl(ssl, SET_SERVER_NAME, DNS_SERVER_NAME, name) == 1, "setting SNI");
            } else if (identified) {
                MemorySegment bytes = names.allocate(address.length);
                MemorySegment.copy(address, 0, bytes, JAVA_BYTE, 0, address.length);
                require(api.X509_VERIFY_PARAM_set1_ip(parameters, bytes, address.length) == 1,
                        "configuring the expected IP address");
            }
        }
        records();
    }

    private void connection(MemorySegment context) throws SSLException {
        api.ERR_clear_error();
        ssl = api.SSL_new(context);
        resources.ssl = ssl;
        require(ssl.address() != 0, "creating a connection");
    }

    private void records() throws SSLException {
        MemorySegment internalSlot = arena.allocate(ADDRESS);
        MemorySegment networkSlot = arena.allocate(ADDRESS);
        require(api.BIO_new_bio_pair(internalSlot, OUTGOING_RECORD, networkSlot, RECORD) == 1,
                "allocating record buffers");
        network = networkSlot.get(ADDRESS, 0);
        resources.network = network;
        // SSL_set_bio consumes one reference when both arguments are the same fresh BIO.
        MemorySegment internal = internalSlot.get(ADDRESS, 0);
        api.SSL_set_bio(ssl, internal, internal);
    }

    /** A new engine for the same peer that checks the chain and not the name; SNI is as here. */
    synchronized TlsRecords unidentified() throws SSLException {
        try {
            live();
            return new TlsRecords(asked, literal, false);
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /**
     * Before the handshake: takes the server's side, without a certificate. The certificates are
     * cleared for a library that takes one from the system's configuration.
     */
    synchronized void serve() throws SSLException {
        try {
            live();
            // First, so that no way of failing below leaves an engine that accepts a peer.
            server = true;
            MemorySegment context = TlsContext.serving(api);
            api.SSL_free(ssl);
            ssl = MemorySegment.NULL;
            resources.ssl = ssl;
            api.BIO_free(network);
            network = MemorySegment.NULL;
            resources.network = network;
            connection(context);
            api.SSL_certs_clear(ssl);
            records();
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Narrows the versions offered; what the context does not allow stays out. */
    synchronized void offer(boolean tls12, boolean tls13) throws SSLException {
        try {
            live();
            long min = api.SSL_ctrl(ssl, GET_MIN_VERSION, 0, MemorySegment.NULL);
            long max = api.SSL_ctrl(ssl, GET_MAX_VERSION, 0, MemorySegment.NULL);
            long low = Math.max(min, tls12 ? TLS_1_2 : TLS_1_3);
            // The context always has a maximum, and a list with neither version leaves none.
            long high = Math.min(max, tls13 ? TLS_1_3 : TLS_1_2);
            if (low > high) {
                throw new SSLHandshakeException(
                        "No appropriate protocol (protocol is disabled or cipher suites are inappropriate)");
            }
            require(api.SSL_ctrl(ssl, SET_MIN_VERSION, low, MemorySegment.NULL) == 1,
                    "setting the minimum protocol");
            require(api.SSL_ctrl(ssl, SET_MAX_VERSION, high, MemorySegment.NULL) == 1,
                    "setting the maximum protocol");
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Whether the certificate of an authenticated peer names {@code host}, by the same rules. */
    synchronized boolean isFor(String host) throws SSLException {
        try {
            live();
            if (!authenticated) {
                throw new IllegalStateException("a name is checked after the handshake");
            }
            byte[] address = null;
            try {
                address = InetAddress.ofLiteral(host).getAddress();
            } catch (IllegalArgumentException dns) {
                // A DNS name.
            }
            String name = null;
            if (address == null) {
                try {
                    name = peer(host, null);
                } catch (SSLHandshakeException unusable) {
                    return false;
                }
            }
            return certificateNames(api.SSL_get0_peer_certificate(ssl), name, address);
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Whether the certificate is for the address, or for the name where the address is null. */
    private boolean certificateNames(MemorySegment certificate, String name, byte[] address) {
        try (Arena temporary = Arena.ofConfined()) {
            if (address != null) {
                MemorySegment bytes = temporary.allocate(address.length);
                MemorySegment.copy(address, 0, bytes, JAVA_BYTE, 0, address.length);
                return api.X509_check_ip(certificate, bytes, address.length, HOST_FLAGS) == 1;
            }
            return api.X509_check_host(certificate, temporary.allocateFrom(name), name.length(),
                    HOST_FLAGS, MemorySegment.NULL) == 1;
        }
    }

    /** Whether there is plaintext to give, or ciphertext the library has not taken. */
    synchronized boolean holdsInput() throws SSLException {
        try {
            live();
            return api.SSL_pending(ssl) > 0
                    || api.BIO_ctrl(network, WRITE_PENDING, 0, MemorySegment.NULL) > 0;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    synchronized boolean transportEnded() {
        try {
            return transportEnded;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Returns 0 once authenticated, or INPUT/OUTPUT. Drain outgoing data before supplying input. */
    public synchronized int handshake() throws SSLException {
        try {
            live();
            if (authenticated) {
                return 0;
            }
            if (handshakeTime == 0) {
                handshakeTime = System.currentTimeMillis();
            }
            api.ERR_clear_error();
            int result = server ? api.SSL_accept(ssl) : api.SSL_connect(ssl);
            if (result != 1) {
                return outcome(result, true);
            }
            require(!server, "accepting a connection");
            MemorySegment certificate = api.SSL_get0_peer_certificate(ssl);
            require(certificate.address() != 0, "requiring a peer certificate");
            require(api.SSL_get_verify_result(ssl) == VERIFIED, "verifying the peer");
            // The library compares the name too. This comparison stands on its own.
            if (identified && !certificateNames(certificate, expected, literal)) {
                // What the check queued is no reason to report.
                api.ERR_clear_error();
                throw failed(true, "verifying the peer",
                        literal == null ? HOSTNAME_MISMATCH : IP_ADDRESS_MISMATCH);
            }
            authenticated = true;
            return 0;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Supplies ciphertext, returning the accepted count; a full BIO accepts zero. */
    public synchronized int incoming(byte[] bytes, int offset, int length) throws SSLException {
        try {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            live();
            if (transportEnded) {
                throw new IllegalStateException("the TLS transport has ended");
            }
            int count = Math.min(length, RECORD);
            if (count == 0) {
                return 0;
            }
            MemorySegment.copy(bytes, offset, scratch, JAVA_BYTE, 0, count);
            int result = api.BIO_write_ex(network, scratch, count, size);
            return result == 1 ? Math.toIntExact(size.get(JAVA_LONG, 0)) : 0;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Takes queued ciphertext; zero means that none is queued. Valid also after local shutdown. */
    public synchronized int outgoing(byte[] bytes, int offset, int length) throws SSLException {
        try {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            live();
            int count = (int) Math.min(Math.min(length, OUTGOING_RECORD), api.BIO_ctrl_pending(network));
            if (count == 0) {
                return 0;
            }
            require(api.BIO_read_ex(network, scratch, count, size) == 1, "taking outgoing records");
            int taken = Math.toIntExact(size.get(JAVA_LONG, 0));
            MemorySegment.copy(scratch, JAVA_BYTE, 0, bytes, offset, taken);
            return taken;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /**
     * Takes what is queued for the peer after OpenSSL ended the handshake, or wrote an alert to
     * end the connection; the alert is last. Zero in every other state: after a check of our own,
     * the queue holds the client's Finished.
     */
    synchronized int alert(byte[] bytes, int offset, int length) {
        try {
            if (!alertDue || closed) {
                return 0;
            }
            int count = (int) Math.min(length, api.BIO_ctrl_pending(network));
            if (count == 0) {
                return 0;
            }
            if (api.BIO_read_ex(network, scratch, count, size) != 1) {
                api.ERR_clear_error();
                return 0;
            }
            int taken = Math.toIntExact(size.get(JAVA_LONG, 0));
            MemorySegment.copy(scratch, JAVA_BYTE, 0, bytes, offset, taken);
            return taken;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Transport EOF is input to OpenSSL, never an assertion of an authenticated TLS end. */
    public synchronized void endOfInput() throws SSLException {
        try {
            live();
            if (!transportEnded) {
                require(api.BIO_ctrl(network, SHUTDOWN_WRITE, 0, MemorySegment.NULL) == 1,
                        "ending the transport input");
                transportEnded = true;
            }
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Returns plaintext count, INPUT/OUTPUT, or END only after authenticated close_notify. */
    public synchronized int read(byte[] bytes, int offset, int length) throws SSLException {
        try {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            live();
            if (length == 0) {
                return 0;
            }
            int initial = handshake();
            if (initial != 0) {
                return initial;
            }
            if (receivedClose) {
                return END;
            }
            if (pendingWrite != 0 && writeNeedsOutput) {
                return OUTPUT;
            }
            queued = api.BIO_ctrl_pending(network);
            api.ERR_clear_error();
            int result = api.SSL_read_ex(ssl, scratch, Math.min(length, RECORD), size);
            if (result != 1) {
                return outcome(result, false);
            }
            int taken = Math.toIntExact(size.get(JAVA_LONG, 0));
            MemorySegment.copy(scratch, JAVA_BYTE, 0, bytes, offset, taken);
            return taken;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Copies at most one record; after INPUT/OUTPUT, retry before submitting another write. */
    public synchronized int write(byte[] bytes, int offset, int length) throws SSLException {
        try {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            live();
            if (closingOutput) {
                throw new SSLException("TLS output is closed");
            }
            if (length == 0) {
                return 0;
            }
            int initial = handshake();
            if (initial != 0) {
                return initial;
            }
            if (pendingWrite == 0) {
                pendingWrite = Math.min(length, RECORD);
                MemorySegment.copy(bytes, offset, writing, JAVA_BYTE, 0, pendingWrite);
            }
            queued = api.BIO_ctrl_pending(network);
            api.ERR_clear_error();
            int result = api.SSL_write_ex(ssl, writing, pendingWrite, size);
            if (result != 1) {
                int action = outcome(result, false);
                writeNeedsOutput = action == OUTPUT;
                return action;
            }
            int written = Math.toIntExact(size.get(JAVA_LONG, 0));
            pendingWrite = 0;
            return written;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Sends close_notify; zero means it is queued. Does not wait for the peer's notification. */
    public synchronized int shutdown() throws SSLException {
        try {
            live();
            if (sentClose || !authenticated) {
                return 0;
            }
            if (pendingWrite != 0) {
                throw new IllegalStateException("complete the pending TLS write before shutdown");
            }
            queued = api.BIO_ctrl_pending(network);
            api.ERR_clear_error();
            closingOutput = true;
            int result = api.SSL_shutdown(ssl);
            if (result < 0) {
                return outcome(result, false);
            }
            sentClose = true;
            return 0;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    // SSL_get_error 3.0.0 requires no intervening OpenSSL call and the same OS thread.
    private int outcome(int result, boolean handshaking) throws SSLException {
        int error = api.SSL_get_error(ssl, result);
        if (error == WANT_READ) {
            return INPUT;
        }
        if (error == WANT_WRITE) {
            return OUTPUT;
        }
        if (error == ZERO_RETURN && authenticated) {
            receivedClose = true;
            return END;
        }
        // A peer that has ended its stream is told nothing more after the handshake.
        alertDue = handshaking || !transportEnded && api.BIO_ctrl_pending(network) > queued;
        throw failed(handshaking, "OpenSSL error " + error);
    }

    boolean refusedCertificate() {
        return refusedCertificate;
    }

    private void require(boolean satisfied, String operation) throws SSLException {
        if (!satisfied) {
            throw failed(!authenticated, operation);
        }
    }

    private SSLException failed(boolean handshaking, String operation) {
        return failed(handshaking, operation, VERIFIED);
    }

    /** {@code refusal} is what a check of ours found wrong with a certificate the library took. */
    private SSLException failed(boolean handshaking, String operation, long refusal) {
        broken = true;
        if (session != null) {
            session.invalidate();
        }
        // Only library reason strings enter the diagnostic; never received protocol bytes.
        long verification = ssl.address() != 0 ? api.SSL_get_verify_result(ssl) : VERIFIED;
        if (verification == VERIFIED) {
            verification = refusal;
        }
        // The earliest entry is the cause. A refused chain is the exception: looking for its
        // root can queue unrelated entries first, and the latest one is the refusal.
        long code = verification == VERIFIED ? api.ERR_peek_error() : api.ERR_peek_last_error();
        String reason = "";
        if (code != 0) {
            api.ERR_error_string_n(code, scratch, RECORD);
            reason = ": " + scratch.getString(0);
        }
        // No error of this connection stays for another one on the thread.
        api.ERR_clear_error();
        if (verification != VERIFIED) {
            refusedCertificate = true;
            reason += ": certificate: " + api.text(api.X509_verify_cert_error_string(verification));
        }
        String message = "TLS expected peer " + expected + ": " + operation + reason;
        failure = handshaking ? new SSLHandshakeException(message) : new SSLProtocolException(message);
        return failure;
    }

    private void live() throws SSLException {
        if (broken) {
            throw again();
        }
        if (closed) {
            throw new SSLException("TLS connection is closed");
        }
    }

    /** Throws what a failed or closed connection gives every operation. */
    synchronized void ensureUsable() throws SSLException {
        try {
            live();
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    // A new exception each time: one object thrown twice cannot suppress itself (fixture
    // `TlsSocketFailures`).
    private SSLException again() {
        if (failure == null) {
            return new SSLException("TLS connection failed");
        }
        String message = failure.getMessage();
        SSLException next = failure instanceof SSLHandshakeException ? new SSLHandshakeException(message)
                : failure instanceof SSLProtocolException ? new SSLProtocolException(message)
                : new SSLException(message);
        next.initCause(failure);
        return next;
    }

    synchronized TlsSession session(String host, int port) throws SSLException {
        try {
            if (session != null) {
                return session;
            }
            live();
            if (!authenticated) {
                throw new IllegalStateException("session metadata requires an authenticated handshake");
            }
            MemorySegment nativeSession = api.SSL_get_session(ssl);
            if (nativeSession.address() == 0) {
                throw new AssertionError("a successful handshake has a session");
            }
            MemorySegment identifier = api.SSL_SESSION_get_id(nativeSession, size);
            int length = size.get(JAVA_INT, 0);
            byte[] id = new byte[length];
            if (length != 0) {
                MemorySegment.copy(identifier.reinterpret(length), JAVA_BYTE, 0, id, 0, length);
            }
            session = new TlsSession(id, handshakeTime,
                    api.cipherName(api.SSL_get_current_cipher(ssl)),
                    api.text(api.SSL_get_version(ssl)), host, port, true);
            return session;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    synchronized int available() throws SSLException {
        try {
            live();
            return authenticated && !receivedClose ? api.SSL_pending(ssl) : 0;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    synchronized boolean hasReceivedClose() {
        try {
            return receivedClose;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    synchronized boolean isAuthenticated() {
        try {
            return authenticated;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    synchronized boolean isClosingOutput() {
        try {
            return closingOutput;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    synchronized boolean isClosed() {
        try {
            return closed;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    synchronized long outgoingPending() throws SSLException {
        try {
            live();
            return api.BIO_ctrl_pending(network);
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    synchronized void transportFailed(Throwable cause, boolean endsSession) {
        if (!broken) {
            broken = true;
            if (endsSession && session != null) {
                session.invalidate();
            }
            failure = cause instanceof SSLException tls ? tls : new SSLException("TLS transport failed", cause);
        }
    }

    public synchronized boolean isFailed() {
        try {
            return broken;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    @Override
    public synchronized void close() {
        try {
            // Releasing twice does nothing.
            closed = true;
            release();
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /** Records the handle cleanup without retaining the Java Socket or its subclass. */
    synchronized void transportCleanup(AutoCloseable socket) {
        try {
            resources.socket = socket;
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    private void release() {
        resources.release();
        if (cleanup != null) {
            TlsReaper.forget(cleanup);
        }
    }
}

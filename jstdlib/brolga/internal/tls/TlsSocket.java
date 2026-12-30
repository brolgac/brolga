package brolga.internal.tls;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.Reference;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketOption;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiFunction;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;

/** Socket transport and operation coordination; every OpenSSL step remains in TlsRecords. */
final class TlsSocket extends SSLSocket implements TlsControl {
    private final Socket transport;
    private final boolean autoClose;
    /** Whether this socket made the transport, and so closes it when it is dropped unclosed. */
    private final boolean owned;
    /** Guards {@link #closed} and {@link #notifying}. Not the socket, whose monitor is the program's. */
    private final Object ending = new Object();
    /** Under {@link #ending}: a close has not yet sent close_notify or given it up. */
    private boolean notifying;
    /** Under {@link #draining}: the transport's output is shut, so nothing more can follow. */
    private boolean transportOutputShut;
    /** The output was shut before the handshake was done: none is made, and nothing more is sent. */
    private volatile boolean abandoned;
    /** Under TLS 1.2 the peer's close_notify has ended this side's output too. */
    private volatile boolean peerEnded;
    private final ReentrantLock connecting = new ReentrantLock();
    private final ReentrantLock handshaking = new ReentrantLock();
    private final ReentrantLock reading = new ReentrantLock();
    /** Fair, so that shutdownOutput gets its turn beside a thread that never stops writing. */
    private final ReentrantLock writing = new ReentrantLock(true);
    private final ReentrantLock feeding = new ReentrantLock();
    private final ReentrantLock draining = new ReentrantLock();
    private final Input input = new Input();
    private final Output output = new Output();
    private TlsRecords records;
    private InputStream receiving;
    private OutputStream sending;
    private byte[] incoming;
    private byte[] outgoing;
    private String peerHost;
    private int peerPort = -1;
    private int start;
    private int end;
    /** Changed only under the record-engine monitor, after an SSL operation or an input feed. */
    private long revision;
    private volatile boolean closed;
    private volatile boolean inputShutdown;
    private volatile boolean outputShutdown;
    private volatile TlsSession session;
    private volatile BiFunction<SSLSocket, List<String>, String> selector;

    TlsSocket() {
        transport = new Socket();
        autoClose = true;
        owned = true;
    }

    TlsSocket(TlsRecords records, Socket transport, boolean autoClose, boolean owned, String host,
            int port) throws IOException {
        this.transport = transport;
        this.autoClose = autoClose;
        this.owned = owned;
        this.peerHost = host;
        this.peerPort = port;
        install(records);
    }

    private void install(TlsRecords engine) throws IOException {
        this.records = engine;
        receiving = transport.getInputStream();
        sending = transport.getOutputStream();
        incoming = new byte[TlsRecords.RECORD];
        outgoing = new byte[TlsRecords.OUTGOING_RECORD];
        // A caller's socket stays open when this one is dropped: only close() is documented to
        // close it (fixture `TlsSocketFailures`).
        if (owned) {
            records.transportCleanup(Socket.__jrtTlsCleanup(transport));
        }
    }

    @Override
    public void connect(SocketAddress endpoint) throws IOException {
        connect(endpoint, 0);
    }

    @Override
    public void connect(SocketAddress endpoint, int timeout) throws IOException {
        // A caller's socket is connected already, and is never asked to connect. Whatever the
        // argument, the answer is SocketException, as on a JVM (fixture `TlsFailures`).
        if (!owned) {
            ensureOpen();
            throw new SocketException("Socket is already connected");
        }
        if (timeout < 0 || !(endpoint instanceof InetSocketAddress)) {
            // Socket supplies the documented validation and exception type without TLS allocation.
            transport.connect(endpoint, timeout);
            throw new AssertionError("Socket rejects an invalid endpoint or timeout");
        }
        connecting.lock();
        try {
            ensureOpen();
            if (transport.isConnected()) {
                transport.connect(endpoint, timeout);
                throw new AssertionError("a connected socket cannot connect again");
            }
            InetSocketAddress address = (InetSocketAddress) endpoint;
            peerPort = address.getPort();
            InetAddress resolved = address.getAddress();
            // A name that a reverse lookup found is not the identity the program asked for.
            String named = resolved == null ? address.getHostString()
                    : InetAddress.__jrtCreationName(resolved);
            TlsRecords engine;
            if (named != null) {
                peerHost = named;
                engine = TlsSocketFactory.engine(named);
            } else {
                peerHost = resolved.getHostAddress();
                engine = new TlsRecords(null, resolved.getAddress());
            }
            try {
                transport.connect(endpoint, timeout);
                ensureOpen();
                install(engine);
                // A close() before the engine was there left it open. No turn passes to another
                // thread in between today; threads that run in parallel would.
                ensureOpen();
            } catch (Throwable failed) {
                engine.close();
                closed = true;
                try {
                    transport.close();
                } catch (Throwable also) {
                    if (also != failed) {
                        failed.addSuppressed(also);
                    }
                }
                throw failed;
            }
        } finally {
            connecting.unlock();
        }
    }

    @Override
    public void leaveNameUnchecked() throws IOException {
        connected();
        // Once a ClientHello may be on the wire, a new engine would send a second one and would
        // not have the settings. Who holds the lock is sending one.
        if (!handshaking.tryLock()) {
            throw tooLate();
        }
        try {
            synchronized (choosing) {
                if (began) {
                    throw tooLate();
                }
            }
            TlsRecords named = records;
            TlsRecords unnamed = named.unidentified();
            records = unnamed;
            if (owned) {
                unnamed.transportCleanup(Socket.__jrtTlsCleanup(transport));
            }
            named.close();
        } finally {
            handshaking.unlock();
        }
    }

    private static SSLException tooLate() {
        return new SSLException("A HostnameVerifier cannot be used with a socket that the factory"
                + " has already begun to shake hands on");
    }

    @Override
    public boolean isHandshaken() {
        return session != null;
    }

    @Override
    public void offerVersions(boolean tls12, boolean tls13) throws IOException {
        connected();
        // A handshake that has begun cannot be restricted any more; the caller looks at what was
        // negotiated. Nothing is waited for: its startHandshake returns with the one under way.
        synchronized (choosing) {
            if (!began) {
                records.offer(tls12, tls13);
            }
        }
    }

    @Override
    public boolean isFor(String host) throws IOException {
        connected();
        return records.isFor(host);
    }

    @Override
    public boolean holdsInput() throws IOException {
        connected();
        synchronized (records) {
            ensureOpen();
            return start < end || records.holdsInput();
        }
    }

    @Override
    public boolean streamEnded() {
        return records != null && records.transportEnded();
    }

    @Override
    public void startHandshake() throws IOException {
        handshake(true);
    }

    private void handshake(boolean explicit) throws IOException {
        // A startHandshake that overlaps the first handshake returns with it; a later one is a
        // second handshake.
        boolean again = explicit && session != null;
        handshaking.lock();
        try {
            connected();
            // Complete once its last output is sent, which is when the session is made.
            if (session != null) {
                if (again) {
                    throw new SSLException("This connection does not support another TLS handshake");
                }
                return;
            }
            if (abandoned) {
                throw new SocketException("Socket output is shutdown");
            }
            try {
                begin();
                int action;
                do {
                    long observed;
                    synchronized (records) {
                        ensureOpen();
                        ensureNotAbandoned();
                        action = records.handshake();
                        observed = ++revision;
                    }
                    move(action, observed);
                } while (action != 0);
                synchronized (records) {
                    ensureOpen();
                    ensureNotAbandoned();
                    session = records.session(peerHost, peerPort);
                }
            } catch (Throwable failed) {
                sendAlert();
                transportFailure(failed, false);
                // A failed handshake closes the socket. A read limit that ran out does not.
                if (failed instanceof SocketTimeoutException) {
                    throw failed;
                }
                try {
                    shut();
                } catch (Throwable also) {
                    // One object that the transport throws twice cannot suppress itself.
                    if (also != failed) {
                        failed.addSuppressed(also);
                    }
                }
                throw failed;
            }
        } finally {
            handshaking.unlock();
            Reference.reachabilityFence(records);
        }
    }

    /** Ends a handshake under way when another thread shuts the output. */
    private void ensureNotAbandoned() throws SSLHandshakeException {
        if (abandoned) {
            throw new SSLHandshakeException("Socket output was shutdown during the handshake");
        }
    }

    /**
     * Gives the peer the alert of a connection that OpenSSL ended, if one is due, and never changes
     * what the program is about to get. A plain socket is not waited for; another socket's own
     * stream may wait as long as it does for any record (fixture `TlsAlerts`).
     */
    private void sendAlert() {
        // A thread that is writing holds the array and the transport, and is not waited for.
        if (!draining.tryLock()) {
            return;
        }
        try {
            int count;
            synchronized (records) {
                count = records.alert(outgoing, 0, outgoing.length);
            }
            if (count > 0 && !transportOutputShut && !abandoned
                    && !transport.__jrtTlsSendNow(outgoing, count)) {
                sending.write(outgoing, 0, count);
                sending.flush();
            }
        } catch (Throwable unsent) {
            // The failure that ended the connection is the one to report.
        } finally {
            draining.unlock();
        }
    }

    /** Only a drainer touches the outgoing array, including while its socket write parks. */
    private void drain() throws IOException {
        synchronized (records) {
            ensureEngine();
            // What another thread has taken is not sent until that thread lets go.
            if (records.outgoingPending() == 0 && !draining.isLocked()) {
                return;
            }
        }
        draining.lock();
        try {
            while (true) {
                int count;
                synchronized (records) {
                    ensureEngine();
                    count = records.outgoing(outgoing, 0, outgoing.length);
                }
                if (count == 0) {
                    break;
                }
                // After a half close, what the library has to say is dropped and reading goes on.
                if (!transportOutputShut && !abandoned) {
                    sending.write(outgoing, 0, count);
                }
            }
            if (!transportOutputShut && !abandoned) {
                sending.flush();
            }
        } catch (Throwable failed) {
            // A reader that failed while this thread was sending leaves its alert to it.
            sendAlert();
            // Ciphertext taken from the engine is lost, whatever the failure, a timeout included.
            transportFailure(failed, true);
            throw failed;
        } finally {
            draining.unlock();
        }
    }

    private void move(int action, long observed) throws IOException {
        ensureOpen();
        // A writer may hold its lock while waiting for this thread's handshake.
        if (handshaking.isHeldByCurrentThread() || !writing.isLocked() || writing.isHeldByCurrentThread()) {
            drain();
        } else if (action == TlsRecords.OUTPUT) {
            // A writer owns the pending retry/output. Wait for its progress without spinning.
            writing.lock();
            letGo();
        }
        if (action != TlsRecords.INPUT) {
            return;
        }
        feeding.lock();
        try {
            ensureOpen();
            if (inputShutdown) {
                throw new SocketException("Socket input is shutdown");
            }
            synchronized (records) {
                if (revision != observed) {
                    return;
                }
            }
            if (start == end) {
                int count = receive();
                ensureOpen();
                if (inputShutdown) {
                    throw new SocketException("Socket input is shutdown");
                }
                if (count == -1) {
                    synchronized (records) {
                        ensureOpen();
                        records.endOfInput();
                        revision++;
                    }
                    return;
                }
                start = 0;
                end = count;
            }
            synchronized (records) {
                ensureOpen();
                start += records.incoming(incoming, start, end - start);
                revision++;
            }
        } finally {
            feeding.unlock();
        }
    }

    private int receive() throws IOException {
        try {
            int count = receiving.read(incoming);
            if (count == 0) {
                throw new IOException("The socket input stream made no progress");
            }
            return count;
        } catch (Throwable failed) {
            // Unless this socket shut the transport's input itself, which may end a waiting read.
            if (!(inputShutdown && autoClose)) {
                transportFailure(failed, false);
            }
            throw failed;
        }
    }

    private void ensureOpen() throws SocketException {
        if (closed) {
            throw new SocketException("Socket is closed");
        }
    }

    /**
     * Under the engine's monitor. A close may take the engine from another thread's operation,
     * which then ends as on any closed socket; the close itself still sends through it.
     */
    private void ensureEngine() throws SocketException {
        if (records.isClosed()) {
            throw new SocketException("Socket is closed");
        }
    }

    private void connected() throws IOException {
        ensureOpen();
        boolean up;
        try {
            up = transport.isConnected();
        } catch (Throwable failed) {
            transportFailure(failed, true);
            throw failed;
        }
        if (!up || records == null) {
            throw new SocketException("Socket is not connected");
        }
    }

    private void transportFailure(Throwable failure, boolean writingData) {
        // After a shutdownOutput before the handshake, a call that wants one is refused, which is
        // no failure of the connection.
        // Lost data counts also beside a close: a writer must not take its record for sent.
        if (records != null
                && (writingData || !closed && !abandoned && !(failure instanceof SocketTimeoutException))) {
            // A close_notify that could not be sent leaves the session as it was.
            records.transportFailed(failure, !closed);
        }
    }

    @Override
    public SSLSession getSession() {
        TlsSession current = session;
        if (current != null) {
            return current;
        }
        try {
            handshake(false);
            return session;
        } catch (SocketTimeoutException limit) {
            // Unlike the other ways into a handshake, this one cannot report the limit, and
            // closes.
            TlsSocket socket = this;
            try (socket) {
                throw limit;
            } catch (IOException | IllegalArgumentException reported) {
                // The socket is closed, and the invalid session is all this call can say.
            }
            return TlsSession.invalid(peerHost, peerPort);
        } catch (IOException | RuntimeException failed) {
            return TlsSession.invalid(peerHost, peerPort);
        }
    }

    /**
     * No protocol is offered, so the answer is empty once it is settled. The JVM settles it when it
     * reads the server's extensions, also in a handshake that then fails on the certificate
     * (fixture `TlsApplicationProtocol`).
     */
    @Override
    public String getApplicationProtocol() {
        return session != null || records != null && records.refusedCertificate() ? "" : null;
    }

    /** Null before and after a handshake, as on the JVM; also during one, where the JVM may not be. */
    @Override
    public String getHandshakeApplicationProtocol() {
        return null;
    }

    /** Kept and never called: only a server selects a protocol. */
    @Override
    public void setHandshakeApplicationProtocolSelector(
            BiFunction<SSLSocket, List<String>, String> selector) {
        this.selector = selector;
    }

    @Override
    public BiFunction<SSLSocket, List<String>, String> getHandshakeApplicationProtocolSelector() {
        return selector;
    }

    // The mode and the versions that a program sets, which take effect as the first handshake begins.

    private boolean clientMode = true;
    /** Null while the program has named none. */
    private volatile String[] enabled;
    private boolean began;
    /** Whether all that the program chose is in place. */
    private boolean settled;
    /** Guards the two above. Not the socket, whose monitor is the program's to hold. */
    private final Object choosing = new Object();

    private void begin() throws SSLException {
        boolean serve;
        synchronized (choosing) {
            if (began) {
                // An error may have ended the first attempt with nothing marked as failed.
                if (!settled) {
                    throw new SSLException("The settings of this connection were not applied");
                }
                return;
            }
            began = true;
            serve = !clientMode;
        }
        if (serve) {
            records.serve();
        }
        String[] listed = enabled;
        if (listed != null) {
            boolean tls12 = false;
            boolean tls13 = false;
            for (String name : listed) {
                tls12 |= name.equals("TLSv1.2");
                tls13 |= name.equals("TLSv1.3");
            }
            records.offer(tls12, tls13);
        }
        synchronized (choosing) {
            settled = true;
        }
    }

    /** A handshake that failed has not fixed the mode; one that is still waiting has. */
    @Override
    public void setUseClientMode(boolean mode) {
        synchronized (choosing) {
            if (session != null || began && !records.isFailed()) {
                throw new IllegalArgumentException(
                        "Cannot change mode after SSL traffic has started");
            }
            clientMode = mode;
        }
    }

    @Override
    public boolean getUseClientMode() {
        synchronized (choosing) {
            return clientMode;
        }
    }

    /** OpenJDK's list. Only TLSv1.2 and TLSv1.3 are ever offered. */
    @Override
    public String[] getSupportedProtocols() {
        return new String[] {"TLSv1.3", "TLSv1.2", "TLSv1.1", "TLSv1", "SSLv3", "SSLv2Hello"};
    }

    @Override
    public String[] getEnabledProtocols() {
        String[] listed = enabled;
        return listed == null ? TlsDefaults.protocols() : listed.clone();
    }

    @Override
    public void setEnabledProtocols(String[] protocols) {
        if (protocols == null) {
            throw new IllegalArgumentException("Protocols cannot be null");
        }
        String[] copy = protocols.clone();
        for (String name : copy) {
            // What OpenJDK takes in a list, more than it says it supports (fixture `TlsModes`).
            boolean known = "TLSv1.3".equals(name) || "TLSv1.2".equals(name)
                    || "TLSv1.1".equals(name) || "TLSv1".equals(name) || "SSLv3".equals(name)
                    || "SSLv2Hello".equals(name) || "DTLSv1.2".equals(name)
                    || "DTLSv1.0".equals(name) || "NONE".equals(name);
            if (!known) {
                throw new IllegalArgumentException("Unsupported protocol: " + name);
            }
        }
        enabled = copy;
    }

    @Override
    public InputStream getInputStream() throws IOException {
        connected();
        if (inputShutdown) {
            throw new SocketException("Socket input is shutdown");
        }
        return input;
    }

    @Override
    public OutputStream getOutputStream() throws IOException {
        connected();
        if (outputShutdown) {
            throw new SocketException("Socket output is shutdown");
        }
        return output;
    }

    @Override
    public void shutdownOutput() throws IOException {
        connected();
        if (abandonHandshake()) {
            return;
        }
        writing.lock();
        try {
            ensureOpen();
            if (!outputShutdown) {
                endOutput();
                outputShutdown = true;
            }
        } finally {
            letGo();
            Reference.reachabilityFence(records);
        }
    }

    /**
     * Before the handshake is done the output is shut without it, and nothing is sent over TLS.
     * This takes no lock that a handshake holds, so it does not wait for one under way.
     */
    private boolean abandonHandshake() throws IOException {
        synchronized (records) {
            if (session != null) {
                return false;
            }
            ensureEngine();
            // A half close of the transport that failed goes on refusing.
            records.ensureUsable();
            if (outputShutdown) {
                return true;
            }
            abandoned = true;
        }
        if (autoClose) {
            shutTransportOutput();
        }
        outputShutdown = true;
        return true;
    }

    /** Sends close_notify and half closes the transport; the caller holds {@link #writing}. */
    private void endOutput() throws IOException {
        try {
            int action;
            do {
                long observed;
                synchronized (records) {
                    ensureOpen();
                    action = records.shutdown();
                    observed = ++revision;
                }
                move(action, observed);
            } while (action != 0);
        } catch (Throwable failed) {
            sendAlert();
            transportFailure(failed, false);
            throw failed;
        }
        if (autoClose) {
            shutTransportOutput();
        }
    }

    private void shutTransportOutput() throws IOException {
        // A reader may be sending: it finishes first and sends nothing afterwards.
        draining.lock();
        try {
            // A close that came first, such as a failed handshake's, closes the transport.
            if (closed) {
                return;
            }
            // Two calls before the handshake can both come here. One that failed goes on refusing.
            if (transportOutputShut) {
                records.ensureUsable();
                return;
            }
            transportOutputShut = true;
            transport.shutdownOutput();
        } catch (Throwable failed) {
            // Marked failed, so that asking again throws.
            transportFailure(failed, true);
            throw failed;
        } finally {
            draining.unlock();
        }
    }

    /** Whoever lets go of {@link #writing} gives the answer that a reader could not. */
    private void letGo() {
        writing.unlock();
        answerClose();
    }

    /**
     * Answers a TLS 1.2 peer's close_notify, which ends both directions (RFC 5246, 7.2.1). A
     * thread that holds the write lock is not waited for: it answers when it lets go.
     */
    private void answerClose() {
        if (!peerEnded || !writing.tryLock()) {
            return;
        }
        try {
            if (!closed && !records.isFailed() && !records.isClosingOutput()) {
                endOutput();
            }
        } catch (IOException unanswered) {
            // The peer's end is what the program is told; the failed connection reports itself.
        } finally {
            writing.unlock();
            Reference.reachabilityFence(records);
        }
    }

    @Override
    public void shutdownInput() throws IOException {
        connected();
        // A failed connection refuses, also when asked again after the transport's half close failed.
        synchronized (records) {
            ensureEngine();
            records.ensureUsable();
        }
        if (inputShutdown) {
            return;
        }
        inputShutdown = true;
        if (autoClose) {
            try {
                transport.shutdownInput();
            } catch (Throwable failed) {
                transportFailure(failed, true);
                inputShutdown = false;
                throw failed;
            }
        }
        // Without a handshake there is no close_notify to wait for.
        if (!abandoned && !records.hasReceivedClose()) {
            throw new SSLException("Cannot shut down TLS input before receiving close_notify");
        }
    }

    @Override
    public void close() throws IOException {
        try {
            shut();
        } catch (IOException unreported) {
            // A JVM's close() reports none, of the notification or of the transport, and does not
            // ask the transport again (probe `CloseKinds`).
        }
    }

    /** {@link #close} with its IOException, which a failed handshake attaches to its own. */
    private void shut() throws IOException {
        boolean abort;
        TlsRecords engine;
        synchronized (ending) {
            // A close waiting to write its close_notify ends when the transport closes. A
            // caller's socket with autoClose false is not ours to close.
            abort = closed && notifying && autoClose;
            if (closed && !abort) {
                return;
            }
            closed = true;
            engine = records;
            // An unconnected socket has none to send.
            notifying = engine != null;
        }
        if (abort) {
            transport.close();
            return;
        }
        if (engine == null) {
            if (autoClose) {
                transport.close();
            }
            return;
        }
        boolean writeLock = writing.tryLock();
        boolean drainLock = false;
        boolean notified = false;
        try {
            if (engine.isAuthenticated() && !engine.isFailed() && !abandoned) {
                if (writeLock) {
                    drainLock = draining.tryLock();
                    if (drainLock) {
                        notifyPeer(engine);
                    }
                }
            }
            notified = true;
        } finally {
            synchronized (ending) {
                notifying = false;
            }
            try {
                if (autoClose) {
                    try {
                        transport.close();
                    } catch (IOException also) {
                        // Where the notification threw, that is what goes on.
                        if (notified) {
                            throw also;
                        }
                    }
                }
            } finally {
                try {
                    engine.close();
                } finally {
                    if (drainLock) {
                        draining.unlock();
                    }
                    if (writeLock) {
                        writing.unlock();
                    }
                    Reference.reachabilityFence(engine);
                }
            }
        }
    }

    private void notifyPeer(TlsRecords engine) throws IOException {
        int action;
        do {
            action = engine.shutdown();
            drain();
        } while (action == TlsRecords.OUTPUT);
    }

    @Override public void bind(SocketAddress address) throws IOException { ensureOpen(); transport.bind(address); }
    @Override public InetAddress getInetAddress() { return transport.getInetAddress(); }
    @Override public InetAddress getLocalAddress() { return transport.getLocalAddress(); }
    @Override public int getPort() { return transport.getPort(); }
    @Override public int getLocalPort() { return transport.getLocalPort(); }
    @Override public SocketAddress getRemoteSocketAddress() { return transport.getRemoteSocketAddress(); }
    @Override public SocketAddress getLocalSocketAddress() { return transport.getLocalSocketAddress(); }
    @Override public boolean isConnected() { return transport.isConnected(); }
    @Override public boolean isBound() { return transport.isBound(); }
    @Override public boolean isClosed() { return closed; }
    @Override public boolean isInputShutdown() { return inputShutdown; }
    @Override public boolean isOutputShutdown() { return outputShutdown; }
    @Override public void setSoTimeout(int value) throws SocketException { ensureOpen(); transport.setSoTimeout(value); }
    @Override public int getSoTimeout() throws SocketException { ensureOpen(); return transport.getSoTimeout(); }
    @Override public void setSoLinger(boolean on, int value) throws SocketException { ensureOpen(); transport.setSoLinger(on, value); }
    @Override public int getSoLinger() throws SocketException { ensureOpen(); return transport.getSoLinger(); }
    @Override public void setTcpNoDelay(boolean on) throws SocketException { ensureOpen(); transport.setTcpNoDelay(on); }
    @Override public boolean getTcpNoDelay() throws SocketException { ensureOpen(); return transport.getTcpNoDelay(); }
    @Override public void setKeepAlive(boolean on) throws SocketException { ensureOpen(); transport.setKeepAlive(on); }
    @Override public boolean getKeepAlive() throws SocketException { ensureOpen(); return transport.getKeepAlive(); }
    @Override public void setReuseAddress(boolean on) throws SocketException { ensureOpen(); transport.setReuseAddress(on); }
    @Override public boolean getReuseAddress() throws SocketException { ensureOpen(); return transport.getReuseAddress(); }
    @Override public void setSendBufferSize(int value) throws SocketException { ensureOpen(); transport.setSendBufferSize(value); }
    @Override public int getSendBufferSize() throws SocketException { ensureOpen(); return transport.getSendBufferSize(); }
    @Override public void setReceiveBufferSize(int value) throws SocketException { ensureOpen(); transport.setReceiveBufferSize(value); }
    @Override public int getReceiveBufferSize() throws SocketException { ensureOpen(); return transport.getReceiveBufferSize(); }
    @Override public void setTrafficClass(int value) throws SocketException { ensureOpen(); transport.setTrafficClass(value); }
    @Override public int getTrafficClass() throws SocketException { ensureOpen(); return transport.getTrafficClass(); }
    @Override public void setPerformancePreferences(int connection, int latency, int bandwidth) {
        transport.setPerformancePreferences(connection, latency, bandwidth);
    }
    @Override public <T> Socket setOption(SocketOption<T> name, T value) throws IOException {
        ensureOpen(); transport.setOption(name, value); return this;
    }
    @Override public <T> T getOption(SocketOption<T> name) throws IOException {
        ensureOpen(); return transport.getOption(name);
    }
    @Override public Set<SocketOption<?>> supportedOptions() { return transport.supportedOptions(); }
    @Override public void sendUrgentData(int data) throws IOException { throw new SocketException("Urgent data is not supported on TLS sockets"); }
    @Override public void setOOBInline(boolean on) throws SocketException { throw new SocketException("Urgent data is not supported on TLS sockets"); }
    @Override public boolean getOOBInline() throws SocketException { ensureOpen(); return false; }
    @Override public String toString() { return "SSLSocket[" + transport + "]"; }

    private final class Input extends InputStream {
        private final byte[] one = new byte[1];
        private boolean ended;

        @Override
        public int read() throws IOException {
            reading.lock();
            try {
                int count = read(one, 0, 1);
                return count < 0 ? -1 : one[0] & 255;
            } finally {
                reading.unlock();
            }
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            if (length == 0) {
                return 0;
            }
            reading.lock();
            try {
                ensureOpen();
                if (ended || inputShutdown) {
                    return -1;
                }
                connected();
                try {
                    handshake(false);
                    int action;
                    do {
                        long observed;
                        synchronized (records) {
                            ensureOpen();
                            action = records.read(bytes, offset, length);
                            observed = ++revision;
                        }
                        try {
                            move(action, observed);
                        } catch (IOException | RuntimeException failed) {
                            // Bytes already in the program's array are read. A failed send has
                            // marked the connection, so the next operation reports it.
                            if (action <= 0) {
                                throw failed;
                            }
                        }
                    } while (action == TlsRecords.INPUT || action == TlsRecords.OUTPUT);
                    ended = action == TlsRecords.END;
                    if (ended && !"TLSv1.3".equals(session.getProtocol())) {
                        peerEnded = true;
                        outputShutdown = true;
                        answerClose();
                    }
                    return action;
                } catch (Throwable failed) {
                    sendAlert();
                    if (failed instanceof IOException && inputShutdown && !closed) {
                        return -1;
                    }
                    transportFailure(failed, false);
                    throw failed;
                }
            } finally {
                reading.unlock();
                Reference.reachabilityFence(records);
            }
        }

        @Override public int available() throws IOException {
            connected();
            synchronized (records) {
                ensureOpen();
                return ended || inputShutdown ? 0 : records.available();
            }
        }
        @Override public void close() throws IOException { TlsSocket.this.close(); }
    }

    private final class Output extends OutputStream {
        private final byte[] one = new byte[1];

        @Override
        public void write(int value) throws IOException {
            writing.lock();
            try {
                one[0] = (byte) value;
                write(one, 0, 1);
            } finally {
                letGo();
            }
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            // As on a JVM's sockets, writing nothing succeeds in every state.
            if (length == 0) {
                return;
            }
            writing.lock();
            try {
                connected();
                // Also after a shutdownOutput that failed half way, which may be tried again.
                if (records.isClosingOutput() || abandoned || peerEnded) {
                    throw new SocketException("Socket output is shutdown");
                }
                boolean started = false;
                try {
                    handshake(false);
                    started = true;
                    // Once a TLS 1.2 peer has ended, what is left is discarded, but only between
                    // records: the library has to finish the one it has started.
                    boolean between = true;
                    while (length != 0 && !(between && peerEnded)) {
                        int count;
                        long observed;
                        synchronized (records) {
                            ensureOpen();
                            count = records.write(bytes, offset, length);
                            observed = ++revision;
                        }
                        move(count, observed);
                        between = count > 0;
                        if (count == TlsRecords.END) {
                            throw new SSLException("The TLS peer has closed the connection");
                        }
                        if (count > 0) {
                            offset += count;
                            length -= count;
                        }
                    }
                } catch (Throwable failed) {
                    sendAlert();
                    transportFailure(failed, started);
                    throw failed;
                }
                if (length != 0) {
                    throw new SocketException("Socket output is shutdown");
                }
            } finally {
                letGo();
                Reference.reachabilityFence(records);
            }
        }

        @Override public void flush() throws IOException {
            // As on a plain socket, so that closing a wrapper after the socket does not fail.
            if (closed) {
                return;
            }
            writing.lock();
            try {
                connected();
                drain();
            } finally {
                letGo();
                Reference.reachabilityFence(records);
            }
        }
        @Override public void close() throws IOException { TlsSocket.this.close(); }
    }
}

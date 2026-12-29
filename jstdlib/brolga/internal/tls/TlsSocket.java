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
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;

/** Socket transport and operation coordination; every OpenSSL step remains in TlsRecords. */
final class TlsSocket extends SSLSocket implements TlsControl {
    private final Socket transport;
    private final boolean autoClose;
    /** Whether this socket made the transport, and so closes it when it is dropped unclosed. */
    private final boolean owned;
    /** Under this monitor: a close is sending close_notify, and another close ended it. */
    private boolean notifying;
    private boolean notifyAborted;
    /** The transport's close threw, so another close asks it again. */
    private volatile boolean transportCloseFailed;
    /** Under {@link #draining}: the transport's output is shut, so nothing more can follow. */
    private boolean transportOutputShut;
    private final ReentrantLock connecting = new ReentrantLock();
    private final ReentrantLock handshaking = new ReentrantLock();
    private final ReentrantLock reading = new ReentrantLock();
    private final ReentrantLock writing = new ReentrantLock();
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
            } catch (Throwable failed) {
                engine.close();
                closed = true;
                try {
                    closeTransport();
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
        TlsRecords named = records;
        TlsRecords unnamed = named.unidentified();
        records = unnamed;
        if (owned) {
            unnamed.transportCleanup(Socket.__jrtTlsCleanup(transport));
        }
        named.close();
    }

    @Override
    public boolean isHandshaken() {
        return session != null;
    }

    @Override
    public void offerVersions(boolean tls12, boolean tls13) throws IOException {
        connected();
        records.offer(tls12, tls13);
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
        handshaking.lock();
        try {
            connected();
            // Complete once its last output is sent, which is when the session is made.
            if (session != null) {
                if (explicit) {
                    throw new SSLException("This connection does not support another TLS handshake");
                }
                return;
            }
            try {
                int action;
                do {
                    long observed;
                    synchronized (records) {
                        ensureOpen();
                        action = records.handshake();
                        observed = ++revision;
                    }
                    move(action, observed);
                } while (action != 0);
                synchronized (records) {
                    ensureOpen();
                    session = records.session(peerHost, peerPort);
                }
            } catch (Throwable failed) {
                sendAlert();
                transportFailure(failed, false);
                throw failed;
            }
        } finally {
            handshaking.unlock();
            Reference.reachabilityFence(records);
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
            if (count > 0 && !transportOutputShut && !transport.__jrtTlsSendNow(outgoing, count)) {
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
                if (!transportOutputShut) {
                    sending.write(outgoing, 0, count);
                }
            }
            if (!transportOutputShut) {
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
            writing.unlock();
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

    private void closeTransport() throws IOException {
        try {
            transport.close();
            transportCloseFailed = false;
        } catch (Throwable failed) {
            transportCloseFailed = true;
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
        if (records != null && !closed && (writingData || !(failure instanceof SocketTimeoutException))) {
            records.transportFailed(failure);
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
        } catch (IOException | RuntimeException failed) {
            return TlsSession.invalid(peerHost, peerPort);
        }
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
        writing.lock();
        try {
            ensureOpen();
            if (outputShutdown) {
                return;
            }
            handshake(false);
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
                // A reader may be sending: it finishes first and sends nothing afterwards.
                draining.lock();
                try {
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
            outputShutdown = true;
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
        if (!records.hasReceivedClose()) {
            throw new SSLException("Cannot shut down TLS input before receiving close_notify");
        }
    }

    @Override
    public void close() throws IOException {
        boolean again;
        synchronized (this) {
            // A close waiting to write its close_notify ends when the transport closes. A
            // caller's socket with autoClose false is not ours to close. A transport whose close
            // threw is asked again, so that no close succeeds only because one failed before it.
            boolean abort = closed && notifying && autoClose;
            again = abort || closed && transportCloseFailed;
            if (closed && !again) {
                return;
            }
            closed = true;
            notifyAborted |= abort;
        }
        if (again) {
            closeTransport();
            return;
        }
        TlsRecords engine = records;
        if (engine == null) {
            if (autoClose) {
                closeTransport();
            }
            return;
        }
        boolean writeLock = writing.tryLock();
        boolean drainLock = false;
        try {
            if (engine.isAuthenticated() && !engine.isFailed()) {
                if (writeLock) {
                    drainLock = draining.tryLock();
                    if (drainLock) {
                        notifyPeer(engine);
                    }
                }
            }
        } finally {
            try {
                if (autoClose) {
                    closeTransport();
                }
            } finally {
                engine.close();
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

    private void notifyPeer(TlsRecords engine) throws IOException {
        synchronized (this) {
            notifying = true;
        }
        try {
            int action;
            do {
                action = engine.shutdown();
                drain();
            } while (action == TlsRecords.OUTPUT);
        } catch (IOException failed) {
            synchronized (this) {
                if (!notifyAborted) {
                    throw failed;
                }
            }
        } finally {
            synchronized (this) {
                notifying = false;
            }
        }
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
                writing.unlock();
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
                if (records.isClosingOutput()) {
                    throw new SocketException("Socket output is shutdown");
                }
                boolean started = false;
                try {
                    handshake(false);
                    started = true;
                    while (length != 0) {
                        int count;
                        long observed;
                        synchronized (records) {
                            ensureOpen();
                            count = records.write(bytes, offset, length);
                            observed = ++revision;
                        }
                        move(count, observed);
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
            } finally {
                writing.unlock();
                Reference.reachabilityFence(records);
            }
        }

        @Override public void flush() throws IOException {
            writing.lock();
            try {
                connected();
                drain();
            } finally {
                writing.unlock();
                Reference.reachabilityFence(records);
            }
        }
        @Override public void close() throws IOException { TlsSocket.this.close(); }
    }
}

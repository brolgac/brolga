package brolga.internal.httpclient;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;

import brolga.internal.ReadWait;
import brolga.internal.SocksCheck;
import brolga.internal.http.ByteSource;
import brolga.internal.tls.TlsControl;

/**
 * One connection. It is owned by the pool or by one exchange, which alone writes to it. A virtual
 * thread of its own watches the socket while it is pooled and until the first byte of an answer,
 * and ends there; from then to {@link #release}, which starts the next, the exchange reads.
 *
 * <p>The invariant: while the connection is {@code PARKED}, a byte leaves the socket only under
 * {@code lock}, and whose it is, is decided in the same hold. So whoever holds the lock finds
 * every byte that has arrived either still in the socket or accounted for in {@code state}.
 *
 * <p>With TLS, {@code secured} is layered over the socket, which is still what is waited on, and
 * no request goes out until it has passed its checks. A socket of the program's own factory is
 * never pooled.
 */
final class Connection implements Runnable, ByteSource {
    /** The pool's: its thread reads, and what arrives for nobody ends the connection. */
    private static final int PARKED = 0;
    /** An answer has begun to arrive: the exchange reads. */
    private static final int ANSWERING = 1;
    /** The peer ended the stream or a read failed before an answer. */
    private static final int ENDED = 2;

    final Pool pool;
    final Object key;
    final String label;
    /** Whether it is meant for TLS, so that a request on the bare socket is a fault here. */
    private final boolean tlsOnly;
    /** Whether it takes one request and no more: the socket is of the program's own factory. */
    private boolean once;
    private final Channel socket;
    private InputStream input;
    private OutputStream output;
    /** The socket's own stream, which tells what has arrived. */
    private InputStream arriving;
    private SSLSocket secured;
    /** Whether {@code secured} has passed its checks and carries the requests. */
    private boolean established;
    private boolean watched = true;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();
    private final byte[] buffer = new byte[16384];
    private int from;
    private int to;
    private int state = PARKED;
    /** While a rest is read away: when it has to be done, and how many bytes it may still take. */
    private long deadline;
    private long allowed = -1;
    /** Whether an exchange has it. */
    private boolean taken = true;
    /** Whether that exchange's request is going out, before which nothing can answer it. */
    private boolean asked = true;
    private boolean closed;
    private IOException failure;
    /** How long it may stay idle in its pool; its owner may set another before release. */
    int idleMillis;
    /** The selector was asked for the request, and is not asked again for its socket. */
    private static final class Channel extends Socket implements SocksCheck.Direct {
        /** Set by close: what is written from here on, a goodbye, never waits for the peer. */
        volatile boolean leaving;

        Channel() {}

        Channel(Proxy socks) {
            super(socks);
        }

        @Override
        public OutputStream getOutputStream() throws IOException {
            OutputStream own = super.getOutputStream();
            return new OutputStream() {
                @Override
                public void write(int b) throws IOException {
                    write(new byte[] {(byte) b}, 0, 1);
                }

                @Override
                public void write(byte[] b, int off, int len) throws IOException {
                    if (!leaving) {
                        own.write(b, off, len);
                    } else {
                        // What does not fit at once is dropped with the connection.
                        __jrtTlsSendNow(off == 0 ? b : Arrays.copyOfRange(b, off, off + len), len);
                    }
                }
            };
        }
    }

    Connection(Pool pool, Object key, String label, boolean tlsOnly) {
        this(pool, key, label, tlsOnly, new Channel());
    }

    /** A connection that a SOCKS proxy relays. */
    Connection(Pool pool, Object key, String label, boolean tlsOnly, Proxy socks) {
        this(pool, key, label, tlsOnly, new Channel(socks));
    }

    private Connection(Pool pool, Object key, String label, boolean tlsOnly, Channel socket) {
        this.socket = socket;
        this.tlsOnly = tlsOnly;
        this.pool = pool;
        this.key = key;
        this.label = label;
        idleMillis = pool.idleMillis;
    }

    /** Makes the socket, which takes a file descriptor. It can fail where no connect has been tried. */
    void create() throws IOException {
        socket.setTcpNoDelay(true);
    }

    /**
     * Connects, after {@link #create}. {@code timeout} is in milliseconds, 0 for none.
     * {@link #start} follows, after a tunnel and TLS where the address asks for them.
     */
    void open(InetAddress address, int port, int timeout) throws IOException {
        open(new InetSocketAddress(address, port), timeout);
    }

    /** As above; only a connection with a SOCKS proxy takes an unresolved address. */
    void open(InetSocketAddress to, int timeout) throws IOException {
        socket.connect(to, timeout);
        input = arriving = socket.getInputStream();
        output = socket.getOutputStream();
    }

    /** Starts the reading thread of a watched connection; no request may have been written. */
    void start() {
        if (watched) {
            Thread.ofVirtual().start(this);
        }
    }

    /** Keeps {@link #release} from giving the connection to the pool. */
    void single() {
        once = true;
    }

    Socket socket() {
        return socket;
    }

    /** The time limit of each read while the connection is made, in milliseconds, 0 for none. */
    void handshakeLimit(int millis) throws IOException {
        socket.setSoTimeout(millis);
    }

    /**
     * Asks a proxy for a tunnel and returns its answer. After any but a 2xx answer the connection
     * is to be closed.
     */
    AnswerReader.Head tunnel(byte[] request) throws IOException {
        output.write(request);
        AnswerReader reader = new AnswerReader(this);
        AnswerReader.Head answer = reader.readHead();
        while (answer.status < 200) {
            answer = reader.readHead();
        }
        // What the proxy says of its own must not pass for the server's (RFC 9110, 9.3.6).
        if (answer.status < 300 && (from < to || input.available() > 0)) {
            throw new IOException("The proxy sent data before the TLS handshake");
        }
        from = to = 0;
        return answer;
    }

    /**
     * Takes the TLS socket before its handshake, so that {@link #close} ends it. One that is not
     * layered over this connection's socket is not watched.
     */
    void secure(SSLSocket tls, boolean layered) throws IOException {
        lock.lock();
        try {
            if (!closed) {
                secured = tls;
                watched = layered;
                return;
            }
        } finally {
            lock.unlock();
        }
        tls.close();
        throw new SocketException("Socket closed");
    }

    /** The handshake and its checks are done: requests and answers go through TLS. */
    void secured() throws IOException {
        input = secured.getInputStream();
        output = secured.getOutputStream();
        lock.lock();
        try {
            established = true;
        } finally {
            lock.unlock();
        }
    }

    /** The session of a connection with TLS, or null. */
    SSLSession session() {
        return established ? secured.getSession() : null;
    }

    /** Whether the stream under TLS has ended, so that a failure is not one of TLS. */
    boolean streamEnded() {
        return secured instanceof TlsControl tls && tls.streamEnded();
    }

    private Socket top() {
        return watched ? socket : secured;
    }

    private boolean holdsInput() throws IOException {
        return established && secured instanceof TlsControl tls && tls.holdsInput();
    }

    @Override
    public void run() {
        try {
            park();
        } catch (IOException failed) {
            lock.lock();
            try {
                state = ENDED;
                failure = failed;
                changed.signalAll();
            } finally {
                lock.unlock();
            }
            close();
        }
    }

    /** Watches until an answer begins or the connection is over. */
    private void park() throws IOException {
        boolean looked = false;
        while (true) {
            lock.lock();
            try {
                if (closed) {
                    return;
                }
                socket.setSoTimeout(taken ? 0 : idleMillis);
            } finally {
                lock.unlock();
            }
            boolean idle = false;
            // TLS may hold what the socket no longer has. It is looked at once, and then the
            // socket is waited for: a part of a record needs the rest.
            boolean look = !looked && holdsInput();
            if (!look) {
                try {
                    // Takes nothing, so it needs no lock.
                    ((ReadWait) arriving).awaitReadable();
                } catch (SocketTimeoutException expired) {
                    idle = true;
                }
            }
            lock.lock();
            try {
                if (closed) {
                    return;
                }
                if (idle) {
                    // Claimed while the time ran out: the next wait has no limit.
                    if (taken) {
                        continue;
                    }
                    state = ENDED;
                } else if (!decide()) {
                    looked = look;
                    continue;
                }
                changed.signalAll();
            } finally {
                lock.unlock();
            }
            if (state == ENDED) {
                close();
            }
            return;
        }
    }

    /**
     * Takes what has arrived and says whose it is. False when there was nothing after all.
     */
    private boolean decide() throws IOException {
        if (!lock.isHeldByCurrentThread() || state != PARKED) {
            throw new AssertionError("bytes leave a parked connection only under its lock");
        }
        // Readiness that proves empty must not hold the lock in a read.
        socket.setSoTimeout(1);
        int count;
        try {
            count = input.read(buffer, 0, buffer.length);
        } catch (SocketTimeoutException nothing) {
            return false;
        }
        if (!taken || !asked || count < 0) {
            state = ENDED;
        } else {
            from = 0;
            to = count;
            state = ANSWERING;
        }
        return true;
    }

    /** Takes a pooled connection; false if it has ended meanwhile. */
    boolean claim() {
        lock.lock();
        try {
            if (closed || state != PARKED) {
                return false;
            }
            taken = true;
            asked = false;
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Marks the request as about to go out. False, with the connection ended, if a connection from
     * the pool has had bytes or its end before that: they answer nothing (fixture
     * {@code HttpClientStray}).
     */
    boolean ask() {
        requireChecked();
        lock.lock();
        try {
            boolean early = false;
            if (!asked) {
                try {
                    // Under the lock, by the class's invariant.
                    early = established && input.available() > 0;
                    if (!early && (((ReadWait) arriving).readable() || holdsInput())) {
                        early = !established || !nothingBeneath();
                    }
                } catch (IOException failed) {
                    early = true;
                }
            }
            if (!early && !closed && state == PARKED) {
                asked = true;
                return true;
            }
        } finally {
            lock.unlock();
        }
        close();
        return false;
    }

    /** Whether what TLS has not given out is its own, as a session ticket is: no data, no end. */
    private boolean nothingBeneath() throws IOException {
        socket.setSoTimeout(1);
        try {
            input.read(buffer, 0, buffer.length);
            return false;
        } catch (SocketTimeoutException nothing) {
            return true;
        }
    }

    /** Waits for the first bytes of an answer; false if the stream ends instead. */
    boolean awaitAnswer() throws IOException {
        return awaitAnswer(0);
    }

    /** As above, waiting at most {@code millis} for the first byte and each read after it. */
    boolean awaitAnswer(int millis) throws IOException {
        if (!watched) {
            secured.setSoTimeout(millis);
            int count = input.read(buffer, 0, buffer.length);
            if (count < 0) {
                return false;
            }
            from = 0;
            to = count;
            state = ANSWERING;
            return true;
        }
        boolean interrupted = false;
        lock.lock();
        try {
            long left = millis * 1_000_000L;
            while (state == PARKED && !closed) {
                if (millis == 0) {
                    changed.awaitUninterruptibly();
                } else if (left <= 0) {
                    throw new SocketTimeoutException("Read timed out");
                } else {
                    long from = System.nanoTime();
                    try {
                        changed.awaitNanos(left);
                    } catch (InterruptedException kept) {
                        interrupted = true;
                    }
                    left -= System.nanoTime() - from;
                }
            }
            if (state == ANSWERING) {
                // The idle time limit is the pool's and not the answer's.
                socket.setSoTimeout(millis);
                return true;
            }
            if (failure != null) {
                throw failure;
            }
            return false;
        } finally {
            lock.unlock();
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** The time limit of each read of an answer that has begun, in milliseconds, 0 for none. */
    void readLimit(int millis) throws IOException {
        top().setSoTimeout(millis);
    }

    /** How many bytes of an answer that has begun can be read without waiting. */
    int available() throws IOException {
        return to - from + input.available();
    }

    /**
     * Gives the connection back, after a whole answer was read and a whole request written. Bytes
     * past the answer are never the next one's: they end the connection.
     */
    void release() {
        if (!watched || once) {
            close();
            return;
        }
        allowed = -1;
        boolean extra;
        try {
            extra = from < to || input.available() > 0;
        } catch (IOException failed) {
            extra = true;
        }
        Connection dropped = this;
        lock.lock();
        try {
            if (!extra && !closed) {
                from = to = 0;
                state = PARKED;
                taken = false;
                changed.signalAll();
                // Under this lock, so that its thread cannot end it before the pool has it.
                dropped = pool.put(this);
            }
        } finally {
            lock.unlock();
        }
        if (dropped != null) {
            dropped.close();
        }
        if (dropped != this) {
            Thread.ofVirtual().start(this);
        }
    }

    /**
     * Bounds all reading until {@link #release}: it has {@code millis} in total and at most
     * {@code bytes}, whatever they frame, and an {@code IOException} ends it.
     */
    void bound(int millis, long bytes) {
        deadline = System.nanoTime() + millis * 1_000_000L;
        allowed = bytes;
    }

    private boolean fill() throws IOException {
        if (allowed >= 0) {
            long left = (deadline - System.nanoTime()) / 1_000_000;
            if (left <= 0 || allowed == 0) {
                throw new IOException("The rest of the body is too long to read away");
            }
            top().setSoTimeout((int) left);
        }
        if (from < to) {
            return true;
        }
        int count = input.read(buffer, 0, buffer.length);
        if (count < 0) {
            return false;
        }
        from = 0;
        to = count;
        return true;
    }

    @Override
    public int read() throws IOException {
        if (!fill()) {
            return -1;
        }
        if (allowed > 0) {
            allowed--;
        }
        return buffer[from++] & 0xff;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (!fill()) {
            return -1;
        }
        int count = Math.min(len, to - from);
        if (allowed >= 0) {
            count = (int) Math.min(count, allowed);
            allowed -= count;
        }
        System.arraycopy(buffer, from, b, off, count);
        from += count;
        return count;
    }

    private void requireChecked() {
        if (tlsOnly && !established) {
            throw new IllegalStateException("a request on a connection that TLS has not checked");
        }
    }

    void write(byte[] b, int off, int len) throws IOException {
        requireChecked();
        output.write(b, off, len);
    }

    /** Ends every read and write that waits, from any thread. */
    void close() {
        SSLSocket tls;
        boolean done;
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            socket.leaving = true;
            tls = secured;
            done = established;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
        // A handshake under way ends with its transport; a finished one says goodbye first, where
        // that fits at once.
        if (!done) {
            shut(socket);
        }
        if (tls != null) {
            shut(tls);
        }
        shut(socket);
        pool.remove(this);
    }

    private static void shut(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // The connection is over either way.
        }
    }
}

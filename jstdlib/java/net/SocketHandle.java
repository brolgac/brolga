package java.net;

import java.io.IOException;
import java.util.Objects;
import java.util.Set;

import brolga.internal.NativeFiles;
import brolga.internal.NativeSockets;
import brolga.internal.Threads;

/**
 * What {@link Socket} and {@link ServerSocket} share: the runtime's handle of one system socket,
 * whether it was closed, and the exception each failed call stands for.
 */
final class SocketHandle {
    private static final long NONE = -1;

    private long handle = NONE;
    private boolean closed;
    private boolean optionsKnown;
    /** Whether a connect on the system's socket has failed. */
    private boolean spent;
    /** Whether a connect on it has succeeded, also where the exchange with a proxy then failed. */
    private boolean reached;
    /** What the program set and where it bound, for a socket that has to be replaced. */
    private int[] values;
    private int given;
    private InetSocketAddress bound;

    /** Takes over a handle that is already open. */
    void adopt(long handle) {
        this.handle = handle;
    }

    long channelToken() { return handle; }

    boolean isClosed() {
        return closed;
    }

    /** What a method of the socket throws once it is closed. */
    void ensureOpen() throws SocketException {
        if (closed) {
            throw new SocketException("Socket is closed");
        }
    }

    /** What a method of a socket's stream throws once it is closed. */
    void ensureReadable() throws SocketException {
        if (closed) {
            throw new SocketException("Socket closed");
        }
    }

    /** The handle, opening the system's socket the first time. */
    private long handle() throws SocketException {
        if (handle == NONE) {
            // Nothing would close a system socket that is opened after the close.
            ensureReadable();
            long opened = NativeSockets.open(InetAddress.IPV4_ONLY);
            if (opened < 0) {
                throw new SocketException(NativeFiles.message((int) -opened));
            }
            handle = opened;
        }
        return handle;
    }

    /** Opens now, with the program's cooperative socket paths installed. */
    void openChannel() throws SocketException {
        handle();
    }

    /** A channel returns at first progress. Wait for just one byte when the send queue is full. */
    int send(byte[] bytes, int offset, int length, boolean block) throws IOException {
        int n = block ? NativeSockets.send(handle(), bytes, offset, length, onVirtualThread())
                : NativeSockets.sendNow(handle(), bytes, offset, length, false);
        if (n < 0) throw failure(n, "Write timed out");
        return n;
    }

    private static boolean onVirtualThread() {
        return Threads.cooperative() && Thread.currentThread().isVirtual();
    }

    private static void check(int result) throws SocketException {
        if (result < 0) {
            throw new SocketException(NativeFiles.message(-result));
        }
    }

    /**
     * The exception for a failed call that may have waited: {@code code} is what the call
     * returned. An interrupt closes the socket.
     */
    IOException failure(int code, String timedOut) throws IOException {
        if (code == NativeSockets.CLOSED) {
            return new SocketException("Socket closed");
        }
        if (code == NativeSockets.TIMED_OUT) {
            return new SocketTimeoutException(timedOut);
        }
        if (code == NativeSockets.INTERRUPTED) {
            close();
            return new SocketException("Closed by interrupt");
        }
        return new SocketException(NativeFiles.message(-code));
    }

    static InetSocketAddress localEnd(SocketAddress bindpoint) throws SocketException {
        if (bindpoint == null) {
            return new InetSocketAddress(0);
        }
        if (!(bindpoint instanceof InetSocketAddress at)) {
            throw new IllegalArgumentException("Unsupported address type");
        }
        if (at.isUnresolved()) {
            throw new SocketException("Unresolved address");
        }
        return at;
    }

    private static int scope(InetAddress address) {
        return address instanceof Inet6Address six ? six.getScopeId() : 0;
    }

    /** The address a call stored into {@code bytes} and {@code out}. */
    static InetAddress address(byte[] bytes, int[] out) {
        byte[] used = new byte[out[0]];
        System.arraycopy(bytes, 0, used, 0, used.length);
        if (used.length == Inet4Address.BYTES) {
            return new Inet4Address(null, used);
        }
        return new Inet6Address(null, used, out[2], out[2] != 0);
    }

    /** An IPv4-only program has no IPv6 address to reach (probe `Corners`). */
    private static void checkFamily(InetAddress address) throws SocketException {
        if (InetAddress.IPV4_ONLY && address instanceof Inet6Address) {
            throw new SocketException("IPv6 protocol family unavailable");
        }
    }

    void bind(InetSocketAddress at) throws SocketException {
        InetAddress address = at.getAddress();
        checkFamily(address);
        int result = NativeSockets.bind(handle(), address.address, at.getPort(), scope(address));
        if (result == -NativeSockets.EINVAL) {
            // The socket has a local end already, as one that is connecting does.
            throw new SocketException(NativeFiles.message(-result));
        }
        if (result < 0) {
            throw new BindException(NativeFiles.message(-result));
        }
    }

    void listen(int backlog) throws SocketException {
        int result = NativeSockets.listen(handle(), backlog);
        if (result < 0) {
            throw new BindException(NativeFiles.message(-result));
        }
    }

    void localName(byte[] address, int[] out) throws SocketException {
        check(NativeSockets.name(handle(), false, address, out));
    }

    /**
     * Before a connect: a system socket that has a peer is not connected again. Linux can report
     * success for that while the socket keeps its first peer, which would then get what is meant
     * for the next.
     */
    void ensureUnconnected() throws SocketException {
        // A selector or a lookup may have run since the last look, and a close with it.
        ensureReadable();
        if (reached) {
            throw new SocketException("Already connected");
        }
    }

    void connect(InetAddress to, int port, int timeout) throws IOException {
        ensureUnconnected();
        checkFamily(to);
        int result = NativeSockets.connect(
                handle(), to.address, port, scope(to), timeout, onVirtualThread());
        spent = result < 0;
        reached = !spent;
        checkConnect(result, timeout > 0 || onVirtualThread());
    }

    boolean startConnect(InetSocketAddress to) throws IOException {
        InetAddress target = to.getAddress();
        checkFamily(target);
        return channelResult(NativeSockets.connectNow(handle(), target.address, to.getPort(), scope(target)));
    }

    boolean finishConnect() throws IOException {
        return channelResult(NativeSockets.finishConnect(handle()));
    }

    private boolean channelResult(int result) throws IOException {
        if (result == NativeSockets.WOULD_BLOCK) return false;
        checkConnect(result, false);
        return true;
    }

    private void checkConnect(int result, boolean waited) throws IOException {
        if (result == -NativeSockets.ECONNREFUSED && waited) {
            // The message says more with a time limit or on a virtual thread (probe `Refused`).
            throw new ConnectException(NativeFiles.message(-result) + " (connect failed)");
        }
        if (result == -NativeSockets.ECONNRESET && waited) {
            // macOS resets a connection that a full queue has no room for (`SocketLimitsProbe`).
            throw new SocketException(NativeFiles.message(-result) + " (connect failed)");
        }
        if (result == -NativeSockets.EADDRNOTAVAIL) {
            // No local port is free, or on macOS the port to connect to is 0 (`SocketLimitsProbe`).
            throw new BindException(NativeFiles.message(-result));
        }
        if (result == -NativeSockets.ECONNREFUSED || result == -NativeSockets.ETIMEDOUT) {
            throw new ConnectException(NativeFiles.message(-result));
        }
        if (result == -NativeSockets.EHOSTUNREACH) {
            throw new NoRouteToHostException(NativeFiles.message(-result));
        }
        if (result < 0) {
            throw failure(result, "Connect timed out");
        }
    }

    /** Keeps where the socket's owner bound it, the port being the one the system chose. */
    void boundAt(InetAddress address, int port) {
        bound = new InetSocketAddress(address, port);
    }

    /**
     * Before another connect: after one has failed, opens a new system socket with the old one's
     * options and local address, as POSIX leaves the state of the old one unspecified. Only a
     * route with a second way to the target asks, so a plain socket links none of this.
     */
    void renew() throws SocketException {
        ensureReadable();
        if (!spent) {
            return;
        }
        long old = handle;
        // A close from another thread meanwhile finds no handle, and is seen below.
        handle = NONE;
        check(NativeSockets.close(old));
        ensureReadable();
        spent = false;
        for (int option = 1; option <= NativeSockets.LAST_OPTION; option++) {
            if ((given & 1 << option) != 0) {
                check(NativeSockets.setOption(handle(), option, values[option]));
            }
        }
        if (bound != null) {
            bind(bound);
        }
    }

    /** The handle of the next connection, whose peer is stored into {@code address} and {@code out}. */
    long accept(int timeout, byte[] address, int[] out) throws IOException {
        long result = NativeSockets.accept(handle(), timeout, onVirtualThread(), address, out);
        if (result < 0) {
            throw failure((int) result, "Accept timed out");
        }
        return result;
    }

    long acceptNow(byte[] address, int[] out) throws IOException {
        long result = NativeSockets.acceptNow(handle(), address, out);
        if (result < 0 && result != NativeSockets.WOULD_BLOCK) {
            throw failure((int) result, "Accept timed out");
        }
        return result;
    }

    int readNow(byte[] buffer, int offset, int length) throws SocketException {
        return NativeSockets.readNow(handle(), buffer, offset, length);
    }

    int read(byte[] buffer, int offset, int length, int timeout) throws SocketException {
        return NativeSockets.read(handle(), buffer, offset, length, timeout, onVirtualThread());
    }

    /** Waits until a read would not; 0, or a failure as {@link #read} gives it. */
    int awaitReadable(int timeout) throws SocketException {
        return NativeSockets.read(handle(), new byte[0], 0, 0, timeout, onVirtualThread());
    }

    void write(byte[] buffer, int offset, int length) throws IOException {
        int result = NativeSockets.write(handle(), buffer, offset, length, onVirtualThread());
        if (result < 0) {
            throw failure(result, "Write timed out");
        }
    }

    /** Sends what the system takes at once, and drops the rest and any failure. */
    void writeNow(byte[] buffer, int length) {
        if (handle != NONE) {
            NativeSockets.writeNow(handle, buffer, 0, length);
        }
    }

    /** Tries one urgent byte without waiting for room in the send queue. */
    void urgentNow(byte data) throws IOException {
        int n = NativeSockets.sendNow(handle(), new byte[]{data}, 0, 1, true);
        // A full queue cannot defer the urgent byte (probe Urgent).
        if (n == 0) throw new IOException("Socket buffer full");
        if (n < 0) throw new IOException(NativeFiles.message(-n));
    }

    /** Sends one urgent byte. What the system says of a failure is a plain exception. */
    void urgent(byte data) throws IOException {
        int result = NativeSockets.urgent(handle(), new byte[] {data}, onVirtualThread());
        if (result == NativeSockets.CLOSED || result == NativeSockets.INTERRUPTED) {
            throw failure(result, "Write timed out");
        }
        if (result < 0) {
            throw new IOException(NativeFiles.message(-result));
        }
    }

    void channelShutdown(boolean output) throws SocketException {
        check(NativeSockets.channelShutdown(handle(), output));
    }

    void shutdown(boolean output) throws SocketException {
        check(NativeSockets.shutdown(handle(), output));
    }

    int available() throws SocketException {
        int result = NativeSockets.available(handle());
        check(result);
        return result;
    }

    /** Whether a read would not wait. */
    boolean readable() throws SocketException {
        int result = NativeSockets.readable(handle());
        check(result);
        return result != 0;
    }

    void setOption(int option, int value) throws SocketException {
        ensureOpen();
        check(NativeSockets.setOption(handle(), option, value));
        if (values == null) {
            values = new int[NativeSockets.LAST_OPTION + 1];
        }
        values[option] = value;
        given |= 1 << option;
    }

    int option(int option) throws SocketException {
        ensureOpen();
        long value = NativeSockets.getOption(handle(), option);
        if (value < NativeSockets.OPTION_FAILED / 2) {
            check((int) (value - NativeSockets.OPTION_FAILED));
        }
        return (int) value;
    }

    // Some operations consult the socket implementation without needing a descriptor here.
    void noteOptions() {
        optionsKnown = true;
    }

    Set<SocketOption<?>> supportedOptions(Set<SocketOption<?>> options) {
        if (closed && handle == NONE && !optionsKnown) return Set.of();
        noteOptions();
        return options;
    }

    /** The options a connection has, and those a listener has (probe `Options`). Each set is its own
     * class, so that a program that asks for no option by its {@link SocketOption} links none. */
    static final class ConnectionOptions {
        static final Set<SocketOption<?>> ALL = Set.of(
            StandardSocketOptions.SO_KEEPALIVE,
            StandardSocketOptions.SO_SNDBUF,
            StandardSocketOptions.SO_RCVBUF,
            StandardSocketOptions.SO_REUSEADDR,
            StandardSocketOptions.SO_REUSEPORT,
            StandardSocketOptions.SO_LINGER,
            StandardSocketOptions.IP_TOS,
            StandardSocketOptions.TCP_NODELAY);
    }

    static final class ListenerOptions {
        static final Set<SocketOption<?>> ALL = Set.of(
            StandardSocketOptions.SO_RCVBUF,
            StandardSocketOptions.SO_REUSEADDR,
            StandardSocketOptions.SO_REUSEPORT,
            StandardSocketOptions.IP_TOS);
    }

    private static final int ECHO_PORT = 7;

    /** The work of {@link InetAddress#isReachable}: one connect from {@code from}, if any. */
    static boolean reaches(InetAddress to, InetAddress from, int ttl, int timeout)
            throws IOException {
        if (InetAddress.IPV4_ONLY && to instanceof Inet6Address) {
            return false;
        }
        SocketHandle socket = new SocketHandle();
        try {
            if (ttl > 0) {
                socket.setOption(NativeSockets.HOPS, ttl);
            }
            if (from != null) {
                check(NativeSockets.bind(socket.handle(), from.address, 0, scope(from)));
            }
            // A connect takes 0 for no limit. With 1 it still looks once before it gives up.
            // An interrupt ends this on no thread, unlike a connect (fixture `InterfaceReachWaits`).
            int result = NativeSockets.connect(socket.handle(), to.address, ECHO_PORT, scope(to),
                    Math.max(timeout, 1), false);
            return result == 0 || result == -NativeSockets.ECONNREFUSED;
        } finally {
            socket.close();
        }
    }

    static final int LONGEST_LINGER = 65535;

    /** The runtime's number of an option a socket has. */
    private static int number(SocketOption<?> name) {
        if (name == StandardSocketOptions.SO_KEEPALIVE) {
            return NativeSockets.KEEP_ALIVE;
        }
        if (name == StandardSocketOptions.SO_SNDBUF) {
            return NativeSockets.SEND_BUFFER;
        }
        if (name == StandardSocketOptions.SO_RCVBUF) {
            return NativeSockets.RECEIVE_BUFFER;
        }
        if (name == StandardSocketOptions.SO_REUSEADDR) {
            return NativeSockets.REUSE_ADDRESS;
        }
        if (name == StandardSocketOptions.SO_REUSEPORT) {
            return NativeSockets.REUSE_PORT;
        }
        if (name == StandardSocketOptions.SO_LINGER) {
            return NativeSockets.LINGER;
        }
        if (name == StandardSocketOptions.IP_TOS) {
            return NativeSockets.TRAFFIC_CLASS;
        }
        return NativeSockets.NO_DELAY;
    }

    /** A null name, then a closed socket, then an option the socket lacks. */
    private void checkOption(Set<SocketOption<?>> supported, SocketOption<?> name)
            throws SocketException {
        Objects.requireNonNull(name);
        ensureOpen();
        noteOptions();
        if (!supported.contains(name)) {
            throw new UnsupportedOperationException("'" + name + "' not supported");
        }
    }

    void setOption(Set<SocketOption<?>> supported, SocketOption<?> name, Object value)
            throws SocketException {
        checkOption(supported, name);
        int number;
        if (name.type() == Boolean.class && value instanceof Boolean on) {
            number = on ? 1 : 0;
        } else if (name.type() == Integer.class && value instanceof Integer given) {
            number = given;
        } else {
            throw new IllegalArgumentException("Invalid value '" + value + "'");
        }
        if (name == StandardSocketOptions.SO_SNDBUF || name == StandardSocketOptions.SO_RCVBUF) {
            if (number < 0) {
                throw new IllegalArgumentException("Invalid send/receive buffer size");
            }
        } else if (name == StandardSocketOptions.IP_TOS) {
            if (number < 0 || number > 255) {
                throw new IllegalArgumentException("Invalid IP_TOS value");
            }
        } else if (name == StandardSocketOptions.SO_LINGER) {
            number = number < 0 ? -1 : Math.min(number, LONGEST_LINGER);
        }
        setOption(number(name), number);
    }

    @SuppressWarnings("unchecked")
    <T> T option(Set<SocketOption<?>> supported, SocketOption<T> name) throws SocketException {
        checkOption(supported, name);
        int value = option(number(name));
        return (T) (name.type() == Boolean.class ? (Object) (value != 0) : (Object) value);
    }

    /** Keeps the operation's exception when closing its handle also fails. */
    void closeAfterFailure(Throwable failed) {
        try {
            close();
        } catch (Throwable closing) {
            failed.addSuppressed(closing);
        }
    }

    /** Ends every call that waits on the socket and closes it. A second close does nothing. */
    void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        if (handle != NONE) {
            int result = NativeSockets.close(handle);
            if (result < 0) {
                throw new SocketException(NativeFiles.message(-result));
            }
        }
    }
}

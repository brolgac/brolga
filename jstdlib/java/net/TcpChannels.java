package java.net;

import brolga.internal.NativeSockets;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.Cleaner;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.channels.spi.SelectorProvider;
import java.util.Objects;
import java.util.Set;

/** The built-in provider's TCP endpoints. Each adaptor borrows its channel's handle. */
final class TcpChannels {
    private TcpChannels() {}

    static SocketChannel connecting(SelectorProvider provider) throws IOException {
        return new Connection(provider, Endpoint.open(), null);
    }

    static ServerSocketChannel listening(SelectorProvider provider) throws IOException {
        return new Listener(provider);
    }

    private static InetSocketAddress internet(SocketAddress address) {
        if (!(address instanceof InetSocketAddress at)) throw new UnsupportedAddressTypeException();
        if (at.isUnresolved()) throw new UnresolvedAddressException();
        return at;
    }

    private static void checkOpen(Channel channel) throws ClosedChannelException {
        if (!channel.isOpen()) throw new ClosedChannelException();
    }

    private static void checkOption(NetworkChannel channel, SocketOption<?> option) {
        if (!channel.supportedOptions().contains(Objects.requireNonNull(option))) {
            throw new UnsupportedOperationException("'" + option + "' not supported");
        }
    }

    private static void checkSetting(NetworkChannel channel, SocketOption<?> option, Object value)
            throws ClosedChannelException {
        checkOption(channel, option);
        if (!option.type().isInstance(value)) {
            throw new IllegalArgumentException("Invalid value '" + value + "'");
        }
        checkOpen(channel);
    }

    private static final class Endpoint {
        static final Cleaner CLEANER = Cleaner.create();
        final SocketHandle handle;
        final Cleaner.Cleanable cleanup;
        InetSocketAddress local;

        Endpoint(SocketHandle handle) {
            this.handle = handle;
            cleanup = CLEANER.register(this, release(handle));
        }

        static Endpoint open() throws IOException {
            SocketHandle handle = new SocketHandle();
            try {
                handle.openChannel();
                return new Endpoint(handle);
            } catch (Throwable failed) {
                handle.closeAfterFailure(failed);
                throw failed;
            }
        }

        private static Runnable release(SocketHandle resource) {
            return () -> {
                try {
                    resource.close();
                } catch (IOException ignored) {
                    // An abandoned endpoint has no caller to receive the error.
                }
            };
        }

        void close() throws IOException {
            try {
                handle.close();
            } finally {
                cleanup.clean();
            }
        }

        void readLocal() throws SocketException {
            byte[] bytes = new byte[Inet6Address.BYTES];
            int[] info = new int[3];
            handle.localName(bytes, info);
            local = new InetSocketAddress(SocketHandle.address(bytes, info), info[1]);
        }

        void bind(SocketAddress address) throws IOException {
            if (local != null) throw new AlreadyBoundException();
            handle.bind(address == null ? new InetSocketAddress(0) : internet(address));
            readLocal();
        }
    }

    private static final class Listener extends ServerSocketChannel {
        private final Endpoint endpoint;
        private final Object accepting = new Object();
        private ServerSocket view;

        Listener(SelectorProvider provider) throws IOException {
            super(provider);
            endpoint = Endpoint.open();
            try {
                endpoint.handle.setOption(NativeSockets.REUSE_ADDRESS, 1);
            } catch (Throwable failed) {
                endpoint.handle.closeAfterFailure(failed);
                throw failed;
            }
        }

        public ServerSocket socket() {
            if (view == null) view = new ServerView(this);
            return view;
        }

        protected void implCloseSelectableChannel() throws IOException {
            endpoint.close();
        }

        public SocketAddress getLocalAddress() throws IOException {
            checkOpen(this);
            return endpoint.local;
        }

        public ServerSocketChannel bind(SocketAddress address, int backlog) throws IOException {
            synchronized (accepting) {
                checkOpen(this);
                endpoint.bind(address);
                endpoint.handle.listen(backlog > 0 ? backlog : ServerSocket.BACKLOG);
                return this;
            }
        }

        public Set<SocketOption<?>> supportedOptions() {
            return ListenOptions.ALL;
        }

        public <T> T getOption(SocketOption<T> option) throws IOException {
            checkOption(this, option);
            checkOpen(this);
            return endpoint.handle.option(supportedOptions(), option);
        }

        public <T> ServerSocketChannel setOption(SocketOption<T> option, T value) throws IOException {
            checkSetting(this, option, value);
            endpoint.handle.setOption(supportedOptions(), option, value);
            return this;
        }

        public SocketChannel accept() throws IOException {
            return accept(0);
        }

        SocketChannel accept(int timeout) throws IOException {
            synchronized (accepting) {
                checkOpen(this);
                if (endpoint.local == null) throw new NotYetBoundException();
                byte[] bytes = new byte[Inet6Address.BYTES];
                int[] info = new int[3];
                SocketHandle accepted = new SocketHandle();
                try {
                    boolean done = false;
                    begin();
                    try {
                        checkOpen(this);
                        accepted.adopt(endpoint.handle.accept(timeout, bytes, info));
                        done = true;
                    } finally {
                        end(done);
                    }
                    Endpoint child = new Endpoint(accepted);
                    child.readLocal();
                    InetSocketAddress peer = new InetSocketAddress(SocketHandle.address(bytes, info), info[1]);
                    return new Connection(provider(), child, peer);
                } catch (Throwable failed) {
                    accepted.closeAfterFailure(failed);
                    throw failed;
                }
            }
        }
    }

    private static final class ListenOptions {
        static final Set<SocketOption<?>> ALL = Set.of(StandardSocketOptions.SO_RCVBUF,
                StandardSocketOptions.SO_REUSEADDR, StandardSocketOptions.SO_REUSEPORT);
    }

    private static final class ServerView extends ServerSocket {
        private final Listener listener;

        ServerView(Listener listener) {
            super(listener.endpoint.handle);
            this.listener = listener;
        }

        public ServerSocketChannel getChannel() { return listener; }
        public boolean isBound() { return listener.endpoint.local != null; }
        public SocketAddress getLocalSocketAddress() { return listener.endpoint.local; }
        public InetAddress getInetAddress() {
            return isBound() ? listener.endpoint.local.getAddress() : null;
        }

        public int getLocalPort() { return isBound() ? listener.endpoint.local.getPort() : -1; }

        public void close() throws IOException { listener.close(); }

        public void bind(SocketAddress at, int backlog) throws IOException {
            checkOpen(listener);
            if (isBound()) throw new SocketException("Already bound");
            listener.bind(SocketHandle.localEnd(at), backlog);
        }

        public Socket accept() throws IOException {
            checkOpen(listener);
            if (!isBound()) throw new SocketException("Socket is not bound yet");
            return listener.accept(getSoTimeout()).socket();
        }

        public Set<SocketOption<?>> supportedOptions() { return listener.supportedOptions(); }
        public <T> ServerSocket setOption(SocketOption<T> option, T value) throws IOException {
            listener.setOption(option, value);
            return this;
        }

        public <T> T getOption(SocketOption<T> option) throws IOException {
            return listener.getOption(option);
        }

        public String toString() {
            return isBound() ? "ServerSocket[addr=" + getInetAddress() + ",localport="
                    + getLocalPort() + "]" : "ServerSocket[unbound]";
        }
    }

    private static final class Connection extends SocketChannel {
        private final Endpoint endpoint;
        private final Object reading = new Object();
        private final Object writing = new Object();
        private InetSocketAddress peer;
        private boolean inputEnded;
        private boolean outputEnded;
        private boolean reset;
        private Socket view;

        Connection(SelectorProvider provider, Endpoint endpoint, InetSocketAddress peer) {
            super(provider);
            this.endpoint = endpoint;
            this.peer = peer;
        }

        public Socket socket() {
            if (view == null) view = new ClientView(this);
            return view;
        }

        protected void implCloseSelectableChannel() throws IOException {
            endpoint.close();
        }

        public SocketAddress getLocalAddress() throws IOException {
            checkOpen(this);
            return endpoint.local;
        }

        public SocketAddress getRemoteAddress() throws IOException {
            checkOpen(this);
            return peer;
        }

        public Set<SocketOption<?>> supportedOptions() {
            return SocketHandle.ConnectionOptions.ALL;
        }

        public <T> T getOption(SocketOption<T> option) throws IOException {
            checkOption(this, option);
            checkOpen(this);
            return endpoint.handle.option(supportedOptions(), option);
        }

        public <T> SocketChannel setOption(SocketOption<T> option, T value) throws IOException {
            checkSetting(this, option, value);
            endpoint.handle.setOption(supportedOptions(), option, value);
            return this;
        }

        public SocketChannel bind(SocketAddress at) throws IOException {
            synchronized (reading) {
                synchronized (writing) {
                    checkOpen(this);
                    endpoint.bind(at);
                    return this;
                }
            }
        }

        public boolean isConnected() { return isOpen() && peer != null; }
        public boolean isConnectionPending() { return false; }

        public boolean finishConnect() throws IOException {
            synchronized (reading) {
                synchronized (writing) {
                    checkOpen(this);
                    if (peer == null) throw new NoConnectionPendingException();
                    return true;
                }
            }
        }

        public boolean connect(SocketAddress remote) throws IOException {
            connect(internet(Objects.requireNonNull(remote)), 0);
            return true;
        }

        void connect(InetSocketAddress to, int timeout) throws IOException {
            synchronized (reading) {
                synchronized (writing) {
                    checkOpen(this);
                    if (peer != null) throw new AlreadyConnectedException();
                    InetAddress target = to.getAddress();
                    if (target.isAnyLocalAddress()) {
                        target = InetAddress.ofLiteral(target instanceof Inet6Address ? "::1" : "127.0.0.1");
                    }
                    try {
                        begin();
                        try {
                            checkOpen(this);
                            endpoint.handle.connect(target, to.getPort(), timeout);
                            endpoint.readLocal();
                            peer = new InetSocketAddress(target, to.getPort());
                        } finally {
                            end(peer != null);
                        }
                    } catch (IOException failed) {
                        try {
                            close();
                        } catch (IOException closing) {
                            failed.addSuppressed(closing);
                        }
                        throw failed;
                    }
                }
            }
        }

        private void connected() throws ClosedChannelException {
            checkOpen(this);
            if (peer == null) throw new NotYetConnectedException();
        }

        public SocketChannel shutdownInput() throws IOException {
            connected();
            if (!inputEnded) {
                endpoint.handle.channelShutdown(false);
                inputEnded = true;
            }
            return this;
        }

        public SocketChannel shutdownOutput() throws IOException {
            connected();
            if (!outputEnded) {
                endpoint.handle.channelShutdown(true);
                outputEnded = true;
            }
            return this;
        }

        public int read(ByteBuffer dst) throws IOException {
            Objects.requireNonNull(dst);
            synchronized (reading) {
                connected();
                if (dst.isReadOnly()) throw new IllegalArgumentException("Read-only buffer");
                int count = receive(dst.array(), dst.arrayOffset() + dst.position(), dst.remaining(), 0);
                if (count > 0) dst.position(dst.position() + count);
                return count;
            }
        }

        public int write(ByteBuffer src) throws IOException {
            Objects.requireNonNull(src);
            synchronized (writing) {
                return (int) send(new Spans(new ByteBuffer[]{src}, 0, 1, true));
            }
        }

        public long read(ByteBuffer[] buffers, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, buffers.length);
            synchronized (reading) {
                connected();
                Spans spans = new Spans(buffers, offset, length, false);
                byte[] bytes = spans.scratch();
                int count = receive(bytes, 0, bytes.length, 0);
                if (count > 0) spans.advance(count, bytes);
                return count;
            }
        }

        public long write(ByteBuffer[] buffers, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, buffers.length);
            synchronized (writing) {
                connected();
                return send(new Spans(buffers, offset, length, true));
            }
        }

        private int receive(byte[] bytes, int offset, int length, int timeout) throws IOException {
            connected();
            int count = 0;
            begin();
            try {
                checkOpen(this);
                if (inputEnded) return -1;
                if (length == 0) return 0;
                if (reset) throw new SocketException("Connection reset");
                count = endpoint.handle.read(bytes, offset, length, timeout);
                if (count == -NativeSockets.ECONNRESET) {
                    reset = true;
                    throw new SocketException("Connection reset");
                }
                if (count < 0) throw endpoint.handle.failure(count, "Read timed out");
                return count == 0 ? -1 : count;
            } finally {
                end(count > 0);
            }
        }

        private long send(Spans spans) throws IOException {
            connected();
            begin();
            try {
                checkOpen(this);
                if (outputEnded) throw new AsynchronousCloseException();
                boolean oneAttempt = Thread.currentThread().isVirtual();
                while (spans.sent < spans.total) {
                    int count;
                    try {
                        count = spans.send(endpoint.handle);
                    } catch (SocketException failed) {
                        if (spans.sent != 0) break;
                        if (outputEnded) throw new AsynchronousCloseException();
                        throw new IOException(failed.getMessage());
                    }
                    spans.advance(count, null);
                    if (oneAttempt || !isOpen() || outputEnded) break;
                }
                return spans.sent;
            } finally {
                end(spans.sent > 0);
            }
        }

        void urgent(byte data) throws IOException {
            synchronized (writing) {
                connected();
                boolean done = false;
                begin();
                try {
                    checkOpen(this);
                    if (outputEnded) throw new AsynchronousCloseException();
                    endpoint.handle.urgent(data);
                    done = true;
                } finally {
                    end(done);
                }
            }
        }

        void writeFully(byte[] bytes, int offset, int length) throws IOException {
            synchronized (writing) {
                connected();
                boolean done = false;
                begin();
                try {
                    checkOpen(this);
                    if (outputEnded) throw new ClosedChannelException();
                    endpoint.handle.write(bytes, offset, length);
                    done = true;
                } catch (SocketException failed) {
                    throw new IOException(failed.getMessage());
                } finally {
                    end(done);
                }
            }
        }
    }

    /** Snapshots nonempty ranges up to the host vector limit, including repeated buffers. */
    private static final class Spans {
        private static final int LIMIT = NativeSockets.vectorLimit();
        private final ByteBuffer[] buffers;
        private final int[] starts;
        private final int[] sizes;
        private int used;
        private int first;
        private byte[] staging;
        long total;
        long sent;

        Spans(ByteBuffer[] group, int offset, int length, boolean source) {
            int max = Math.min(length, LIMIT);
            buffers = new ByteBuffer[max];
            starts = new int[max];
            sizes = new int[max];
            for (int i = offset; i < offset + length && used < max; i++) {
                ByteBuffer buffer = group[i];
                if (!source && buffer.isReadOnly()) throw new IllegalArgumentException("Read-only buffer");
                if (!buffer.hasRemaining()) continue;
                buffers[used] = buffer;
                starts[used] = buffer.position();
                sizes[used] = buffer.remaining();
                total += sizes[used++];
            }
        }

        // One rooted array per poller call bounds temporary storage even for a large vector.
        byte[] scratch() {
            return new byte[(int) Math.min(total, 65536)];
        }

        int send(SocketHandle handle) throws IOException {
            ByteBuffer head = buffers[first];
            if (first + 1 == used && head.hasArray()) {
                return handle.send(head.array(), head.arrayOffset() + starts[first], sizes[first]);
            }
            if (staging == null) staging = scratch();
            int at = 0;
            for (int i = first; i < used && at < staging.length; i++) {
                int n = Math.min(sizes[i], staging.length - at);
                buffers[i].get(starts[i], staging, at, n);
                at += n;
            }
            return handle.send(staging, 0, at);
        }

        void advance(int count, byte[] received) {
            int at = 0;
            while (at < count) {
                int n = Math.min(sizes[first], count - at);
                starts[first] += n;
                sizes[first] -= n;
                if (received == null) {
                    buffers[first].position(starts[first]);
                    sent += n;
                } else {
                    buffers[first].put(received, at, n);
                }
                if (sizes[first] == 0) first++;
                at += n;
            }
        }
    }

    private static final class ClientView extends Socket {
        private final Connection connection;

        ClientView(Connection connection) {
            super(connection.endpoint.handle);
            this.connection = connection;
        }

        public SocketChannel getChannel() { return connection; }
        public void close() throws IOException { connection.close(); }
        public Set<SocketOption<?>> supportedOptions() { return connection.supportedOptions(); }
        public <T> Socket setOption(SocketOption<T> name, T value) throws IOException {
            connection.setOption(name, value);
            return this;
        }
        public <T> T getOption(SocketOption<T> name) throws IOException {
            return connection.getOption(name);
        }
        public boolean isBound() { return connection.endpoint.local != null; }
        public boolean isConnected() { return connection.isConnected(); }
        public boolean isInputShutdown() { return connection.inputEnded; }
        public boolean isOutputShutdown() { return connection.outputEnded; }
        public SocketAddress getRemoteSocketAddress() { return connection.peer; }

        public InetAddress getInetAddress() {
            return connection.peer == null ? null : connection.peer.getAddress();
        }

        public int getPort() { return connection.peer == null ? 0 : connection.peer.getPort(); }

        public InetAddress getLocalAddress() {
            return isBound() && !isClosed() ? connection.endpoint.local.getAddress() : InetAddress.anyLocal();
        }

        public int getLocalPort() { return isBound() ? connection.endpoint.local.getPort() : -1; }

        public SocketAddress getLocalSocketAddress() {
            return connection.endpoint.local;
        }

        public void bind(SocketAddress at) throws IOException {
            checkOpen(connection);
            if (isBound()) throw new SocketException("Already bound");
            connection.bind(SocketHandle.localEnd(at));
        }

        public void connect(SocketAddress address, int timeout) throws IOException {
            // An unresolved destination checks the socket even before the timeout.
            if (address instanceof InetSocketAddress unresolved && unresolved.isUnresolved()) {
                connection.endpoint.handle.ensureOpen();
            }
            if (address == null || timeout < 0) throw new IllegalArgumentException();
            if (!(address instanceof InetSocketAddress to)) {
                throw new SocketException("Unsupported address type");
            }
            if (!connection.isOpen()) throw new AsynchronousCloseException();
            if (isConnected()) throw new SocketException("Already connected");
            if (to.isUnresolved()) {
                close();
                throw new UnknownHostException(to.toString());
            }
            connection.connect(to, timeout);
        }

        private void checkConnection() throws SocketException {
            if (!isConnected()) throw new SocketException("Socket is not connected");
        }

        public void setTrafficClass(int tc) throws SocketException {
            connection.endpoint.handle.ensureOpen();
            super.setTrafficClass(tc);
        }

        public void shutdownInput() throws IOException {
            checkOpen(connection);
            checkConnection();
            connection.shutdownInput();
        }

        public void shutdownOutput() throws IOException {
            checkOpen(connection);
            checkConnection();
            connection.shutdownOutput();
        }

        public void sendUrgentData(int data) throws IOException {
            checkOpen(connection);
            checkConnection();
            connection.urgent((byte) data);
        }

        public InputStream getInputStream() throws IOException {
            connection.endpoint.handle.ensureOpen();
            checkConnection();
            if (isInputShutdown()) throw new SocketException("Socket input is shutdown");
            return new InputStream() {
                public int read() throws IOException {
                    byte[] one = new byte[1];
                    return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
                }

                public int read(byte[] bytes, int offset, int length) throws IOException {
                    Objects.checkFromIndexSize(offset, length, bytes.length);
                    if (length == 0) return 0;
                    synchronized (connection.reading) {
                        checkOpen(connection);
                        return connection.receive(bytes, offset, length, getSoTimeout());
                    }
                }

                public int available() throws IOException {
                    checkOpen(connection);
                    return isInputShutdown() ? 0 : connection.endpoint.handle.available();
                }

                public void close() throws IOException { connection.close(); }
            };
        }

        public OutputStream getOutputStream() throws IOException {
            connection.endpoint.handle.ensureOpen();
            checkConnection();
            if (isOutputShutdown()) throw new SocketException("Socket output is shutdown");
            return new OutputStream() {
                public void write(int value) throws IOException {
                    write(new byte[]{(byte) value}, 0, 1);
                }

                public void write(byte[] bytes, int offset, int length) throws IOException {
                    Objects.checkFromIndexSize(offset, length, bytes.length);
                    if (length != 0) connection.writeFully(bytes, offset, length);
                }

                public void close() throws IOException { connection.close(); }
            };
        }

        public String toString() {
            return !isConnected() ? "Socket[unconnected]" : "Socket[addr=" + getInetAddress()
                    + ",port=" + getPort() + ",localport=" + getLocalPort() + "]";
        }
    }
}

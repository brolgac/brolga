package java.net;

import java.io.IOException;
import java.io.InterruptedIOException;

import brolga.internal.NativeSockets;

/**
 * What passes between a socket and its proxy before the connection is the program's. One time limit
 * covers it all, and nothing is read past what is asked for, so that bytes behind the proxy's answer
 * stay in the socket.
 */
final class ProxyExchange {
    private final SocketHandle socket;
    /** {@code System.nanoTime} at the start, and the limit from there on, 0 for none. */
    private final long start = System.nanoTime();
    private final long limit;

    /** A connect with the limit {@code timeout} in milliseconds, 0 for none, begins now. */
    ProxyExchange(SocketHandle socket, int timeout) {
        this.socket = socket;
        limit = timeout * 1_000_000L;
    }

    /** What the next blocking call gets as its own limit in milliseconds, 0 for none. */
    int left() throws SocketTimeoutException {
        if (limit == 0) {
            return 0;
        }
        long nanos = limit - (System.nanoTime() - start);
        if (nanos <= 0) {
            throw new SocketTimeoutException("Connect timed out");
        }
        // Rounded up: part of a millisecond must not become 0, which means no limit.
        return (int) Math.ceilDiv(nanos, 1_000_000L);
    }

    /** Connects to the proxy, looking its name up if need be. */
    InetSocketAddress reach(InetSocketAddress proxy) throws IOException {
        InetAddress address = proxy.getAddress();
        if (proxy.isUnresolved()) {
            try {
                address = InetAddress.getByName(proxy.getHostString());
            } catch (UnknownHostException unknown) {
                // Named alone, without the resolver's reason.
                throw new UnknownHostException(proxy.getHostString());
            }
        }
        // A close during the lookup must not be followed by a new system socket.
        socket.ensureOpen();
        socket.connect(address, proxy.getPort(), left());
        return new InetSocketAddress(address, proxy.getPort());
    }

    void send(byte[] bytes) throws IOException {
        socket.write(bytes, 0, bytes.length);
    }

    /** At least one byte and at most {@code length}; -1 at the end of the stream. */
    private int receive(byte[] into, int offset, int length) throws IOException {
        int count = socket.read(into, offset, length, left());
        if (count == NativeSockets.INTERRUPTED) {
            socket.close();
            throw new InterruptedIOException();
        }
        if (count < 0) {
            throw socket.failure(count, "Connect timed out");
        }
        return count == 0 ? -1 : count;
    }

    /** The next byte, or -1 at the end of the stream. */
    int next() throws IOException {
        byte[] one = new byte[1];
        return receive(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
    }

    /** Exactly {@code length} bytes; a stream that ends first is a {@code SocketException}. */
    byte[] take(int length, String ended) throws IOException {
        byte[] bytes = new byte[length];
        for (int have = 0; have < length;) {
            int count = receive(bytes, have, length - have);
            if (count < 0) {
                throw new SocketException(ended);
            }
            have += count;
        }
        return bytes;
    }
}

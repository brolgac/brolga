package brolga.internal;

/**
 * Socket calls for {@code java.net}. A socket is named by a handle, which goes stale at its
 * {@link #close}. A failed call returns a negated Linux {@code errno}, or one of {@link #CLOSED},
 * {@link #TIMED_OUT} and {@link #INTERRUPTED}.
 *
 * <p>An address is the 4 or 16 bytes of the array; {@code out} receives how many of the 16 are
 * used, the port and the scope id. A call that can wait takes its time limit in milliseconds, 0
 * for none, and whether a virtual thread makes it, which alone an interrupt ends.
 */
public final class NativeSockets {
    public static final int CLOSED = -10001;
    public static final int TIMED_OUT = -10002;
    public static final int INTERRUPTED = -10003;

    /** The {@code errno} values the library tells apart. */
    public static final int EINVAL = 22;
    public static final int EADDRNOTAVAIL = 99;
    public static final int ECONNRESET = 104;
    public static final int ETIMEDOUT = 110;
    public static final int ECONNREFUSED = 111;
    public static final int EHOSTUNREACH = 113;

    public static final int REUSE_ADDRESS = 1;
    public static final int NO_DELAY = 2;
    public static final int KEEP_ALIVE = 3;
    /** Seconds, or -1 for a close that does not wait. */
    public static final int LINGER = 4;
    public static final int REUSE_PORT = 5;
    public static final int OOB_INLINE = 6;
    public static final int SEND_BUFFER = 7;
    public static final int RECEIVE_BUFFER = 8;
    public static final int TRAFFIC_CLASS = 9;
    /** How many hops a packet may take, which can only be set. */
    public static final int HOPS = 10;
    public static final int LAST_OPTION = HOPS;
    /** {@link #getOption} gives a failure's code added to this. */
    public static final long OPTION_FAILED = -1_000_000L;

    public static native long selector();
    public static native void releaseSelector(long token);
    /** A negative mask denotes a pending connection. Zero disarms the watch. */
    public static native int interest(long token, long socket, int mask);
    public static native void wakeup(long token);
    public static native int query(long token, long[] results, long millis);

    public static native long open(boolean ipv4Only);

    public static native int bind(long socket, byte[] address, int port, int scope);

    public static native int listen(long socket, int backlog);

    public static native long accept(
            long socket, int timeout, boolean virtual, byte[] address, int[] out);

    public static native int connect(
            long socket, byte[] address, int port, int scope, int timeout, boolean virtual);

    /**
     * How many bytes were read, 0 at the end of the stream. With {@code length} 0 it waits until
     * a read would not, takes nothing and returns 0.
     */
    public static native int read(
            long socket, byte[] buffer, int offset, int length, int timeout, boolean virtual);

    /** Writes every byte and returns 0. */
    public static native int write(
            long socket, byte[] buffer, int offset, int length, boolean virtual);

    /** Writes what the system takes without waiting, and returns how many bytes that was. */
    public static native int writeNow(long socket, byte[] buffer, int offset, int length);

    /** Sends the one byte of {@code data} as TCP urgent data and returns 0. */
    public static native int urgent(long socket, byte[] data, boolean virtual);

    /** Ends the receiving side of the connection, or with {@code output} the sending side. */
    public static native int shutdown(long socket, boolean output);

    public static native int available(long socket);

    /** 1 if a read would not wait, also at the end of the stream and after an error, else 0. */
    public static native int readable(long socket);

    /** Returns -ENOMEM when no thread could be had for a close that lingers. */
    public static native int close(long socket);

    /** The address of this end, or with {@code peer} of the other. */
    public static native int name(long socket, boolean peer, byte[] address, int[] out);

    public static native int setOption(long socket, int option, int value);

    public static native long getOption(long socket, int option);

    public static native int channelShutdown(long socket, boolean output);

    /** A channel attempt needs another try. A send returns zero for a full queue. */
    public static final int WOULD_BLOCK = -10004;

    public static native int connectNow(long socket, byte[] address, int port, int scope);
    public static native int finishConnect(long socket);
    public static native long acceptNow(long socket, byte[] address, int[] out);
    public static native int readNow(long socket, byte[] buffer, int offset, int length);
    public static native int sendNow(long socket, byte[] buffer, int offset, int length, boolean urgent);

    public static native int vectorLimit();

    /** Waits for space if needed and sends a nonempty prefix. */
    public static native int send(long socket, byte[] buffer, int offset, int length, boolean virtual);

    private NativeSockets() {}
}

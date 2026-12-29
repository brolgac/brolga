import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/**
 * Drives the TLS client against the stand-in of standin.c and judges each outcome by the rules of
 * README.md. Compiled by brolgac only: the subject is its own socket classes.
 */
public class TlsStandIn {
    static final SymbolLookup SIM = SymbolLookup.libraryLookup("libssl.so.4", Arena.global());
    static final MethodHandle BEGIN = of("tls_sim_begin", FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT));
    static final MethodHandle MUTE = of("tls_sim_mute", FunctionDescriptor.ofVoid(JAVA_LONG));
    static final MethodHandle PLAN = of("tls_sim_plan", FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG, JAVA_INT));
    static final MethodHandle VALUE = of("tls_sim_value", FunctionDescriptor.of(JAVA_LONG, JAVA_INT));
    static final MethodHandle DEPTH = of("tls_sim_depth", FunctionDescriptor.ofVoid(JAVA_INT));
    static final MethodHandle COUNT = of("tls_sim_count", FunctionDescriptor.of(JAVA_LONG, JAVA_INT));

    static MethodHandle of(String name, FunctionDescriptor descriptor) {
        return Linker.nativeLinker().downcallHandle(SIM.find(name).orElseThrow(), descriptor);
    }

    static final int LIVE = 0, FATAL = 1, ZERO = 2, DECISIONS = 3, PLAN_HIT = 4, CALLS = 5, FAILED = 6,
            UNSENT = 7, IO_CALLS = 8, HANDSHAKES = 9,
            SHUTDOWN_WANTS_INPUT = 10, SEND_FAILURES = 11, DATA_AT_HAND = 12, WRITE_CAN_GO_ON = 13,
            QUEUED = 14;

    static long value(int which) {
        try {
            return (long) VALUE.invokeExact(which);
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    static long count(int fn) {
        try {
            return (long) COUNT.invokeExact(fn);
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    static void begin(long seed, int permille) {
        try {
            BEGIN.invokeExact(seed, permille);
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    static void mute(long index) {
        try {
            MUTE.invokeExact(index);
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    static void depth(int entries) {
        try {
            DEPTH.invokeExact(entries);
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    static void plan(int fn, long ordinal, int way) {
        try {
            PLAN.invokeExact(fn, ordinal, way);
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    static final class Random {
        private long state;

        Random(long seed) {
            state = seed;
        }

        long next() {
            long z = (state += 0x9e3779b97f4a7c15L);
            z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
            z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
            return z ^ (z >>> 31);
        }

        int below(int bound) {
            return (int) ((next() >>> 1) % bound);
        }

        boolean chance(int percent) {
            return below(100) < percent;
        }
    }

    // ---- one sequence's verdict ----

    static String violation;
    static boolean trace;
    static Set<Long> muteTransport = new TreeSet<>();
    static long transportDecisions;

    static void broken(String what) {
        if (violation == null) {
            violation = what;
        }
    }

    static void note(String what) {
        if (trace) {
            System.err.println("  " + what);
        }
    }

    static byte peerByte(long i) {
        return (byte) (i * 13 + 101);
    }

    static byte ourByte(long i) {
        return (byte) (i * 31 + 7);
    }

    // ---- the transport: a socket in memory with a peer that speaks the stand-in's records ----

    /** The calls the client makes on a transport; the last four declare no IOException. */
    static final String[] CALLS_ON_TRANSPORT = {"read", "write", "flush", "shutdownInput",
        "shutdownOutput", "close", "getInputStream", "getOutputStream", "isConnected", "isClosed",
        "getPort", "getInetAddress"};
    static final int T_READ = 0, T_WRITE = 1, T_FLUSH = 2, T_SHUT_IN = 3, T_SHUT_OUT = 4, T_CLOSE = 5,
            T_INPUT = 6, T_OUTPUT = 7, T_IS_CONNECTED = 8, T_IS_CLOSED = 9, T_PORT = 10, T_ADDRESS = 11;
    static final String[] KINDS = {"IOException", "SocketTimeoutException", "IllegalStateException"};

    static final class Wire extends Socket {
        final Random random;
        /** Reads wait for the peer; used when more than one thread runs. */
        final boolean blocking;
        final boolean faults;
        private byte[] in = new byte[256];
        private int head, tail;
        long peerData;
        int flightsOwed, records;
        /** A server has no data to send before it has sent its part of the handshake. */
        boolean answered;
        boolean peerClosed, eof, closed, outShut, inShut, gateShut;
        int readFault;
        /** The thread waiting in a read for the peer, if one is. */
        Thread waiter;
        boolean writeFault;
        /** For the cases of `found`: the next read times out, and writes until one fails. */
        boolean timeoutNext;
        int writesLeft;
        long timeouts, hardFaults;
        /** The planned failure of one transport call, and how often each call was made. */
        int planned = -1, plannedKind;
        long plannedOrdinal;
        final long[] asked = new long[CALLS_ON_TRANSPORT.length];
        /** The unchecked exceptions this transport has thrown, which may reach the program. */
        final List<Throwable> scripted = new ArrayList<>();
        /** What we were given: parsed records. */
        private final byte[] header = new byte[3];
        private int headerSize, payload;
        long ourData;
        boolean ourClose;
        int alerts;

        Wire(Random random, boolean blocking, boolean faults) {
            this.random = random;
            this.blocking = blocking;
            this.faults = faults;
        }

        /** A fault or an odd choice of the environment, which shrinking can turn off. */
        boolean odd(int percent) {
            if (!faults) {
                return false;
            }
            long index = transportDecisions++;
            boolean chosen = random.chance(percent);
            return chosen && !muteTransport.contains(index);
        }

        int available() {
            return tail - head;
        }

        /** Counts a call of the transport and, where it is the planned one, fails it. */
        void reach(int call) throws IOException {
            if (++asked[call] != plannedOrdinal || call != planned) {
                return;
            }
            note("transport: " + CALLS_ON_TRANSPORT[call] + " throws " + KINDS[plannedKind]);
            if (call == T_READ && plannedKind == 1) {
                timeouts++;
                throw new SocketTimeoutException("scripted");
            }
            hardFaults++;
            if (plannedKind == 0) {
                throw new IOException("scripted");
            }
            if (plannedKind == 1) {
                throw new SocketTimeoutException("scripted");
            }
            throw unchecked();
        }

        private IllegalStateException unchecked() {
            IllegalStateException thrown = new IllegalStateException("scripted");
            scripted.add(thrown);
            return thrown;
        }

        /** As `reach`, for a call that declares no IOException, and at random. */
        void query(int call) {
            try {
                reach(call);
            } catch (IOException impossible) {
                throw new AssertionError("a query has only unchecked failures", impossible);
            }
            if (!blocking && odd(1) && odd(20)) {
                hardFaults++;
                throw unchecked();
            }
        }

        /** As `reach`, for a call that may fail, and at random. */
        private void mayFail(int call) throws IOException {
            reach(call);
            if (odd(4)) {
                hardFaults++;
                note("transport: " + CALLS_ON_TRANSPORT[call] + " fails");
                if (odd(30)) {
                    throw new SocketTimeoutException("scripted");
                }
                throw new IOException("scripted");
            }
        }

        void queue(char type, int length) {
            // Nothing follows the end of a stream.
            if (eof) {
                return;
            }
            int need = length + 3;
            if (tail + need > in.length) {
                byte[] next = new byte[Math.max(in.length, (tail - head + need) * 2)];
                System.arraycopy(in, head, next, 0, tail - head);
                tail -= head;
                head = 0;
                in = next;
            }
            in[tail++] = (byte) type;
            in[tail++] = (byte) (length >>> 8);
            in[tail++] = (byte) length;
            for (int i = 0; i < length; i++) {
                in[tail++] = type == 'D' ? peerByte(peerData++) : (byte) 'x';
            }
        }

        /** The peer's next record, when nothing is on the way. */
        void refill() {
            if (flightsOwed > 0) {
                flightsOwed--;
                answered = true;
                queue('H', 4);
            } else if (peerClosed) {
                eof = true;
            } else if (!answered) {
                queue('N', 4);
            } else if (!faults) {
                if (records++ < 3) {
                    queue('D', 100);
                } else {
                    queue('C', 0);
                    peerClosed = true;
                }
            } else if (odd(12)) {
                queue('N', 1 + random.below(8));
            } else if (odd(6)) {
                queue('C', 0);
                peerClosed = true;
            } else {
                int size = random.chance(85) ? 1 + random.below(40)
                        : random.chance(80) ? 1 + random.below(3000) : 16384;
                queue('D', size);
            }
        }

        synchronized int take(byte[] bytes, int offset, int length) throws IOException {
            if (blocking) {
                while (available() == 0 && !eof && !closed && !inShut && readFault == 0) {
                    note("transport: thread " + Thread.currentThread().threadId() + " waits to read");
                    waiter = Thread.currentThread();
                    pause(this);
                }
                waiter = null;
            }
            reach(T_READ);
            if (closed) {
                throw new SocketException("Socket closed");
            }
            if (timeoutNext) {
                timeoutNext = false;
                fail(true);
            }
            if (inShut) {
                return -1;
            }
            if (blocking) {
                if (readFault != 0) {
                    int fault = readFault;
                    readFault = 0;
                    fail(fault == 1);
                }
                if (available() == 0) {
                    return -1;
                }
            } else {
                if (value(UNSENT) != 0) {
                    broken("waited for input while output of the library was not sent");
                }
                if (odd(4)) {
                    fail(odd(70));
                }
                if (available() == 0 && !eof && odd(3)) {
                    eof = true;
                }
                if (available() == 0 && !eof) {
                    refill();
                }
                if (available() == 0) {
                    return -1;
                }
            }
            int count = Math.min(length, available());
            if (count > 1 && odd(25)) {
                count = 1 + random.below(odd(50) ? Math.min(count, 4) : count);
            }
            note("transport: gives " + count);
            System.arraycopy(in, head, bytes, offset, count);
            head += count;
            if (head == tail) {
                head = tail = 0;
            }
            return count;
        }

        private void fail(boolean timeout) throws IOException {
            if (timeout) {
                timeouts++;
                note("transport: read times out");
                throw new SocketTimeoutException("Read timed out");
            }
            hardFaults++;
            note("transport: read fails");
            throw new IOException("scripted read failure");
        }

        synchronized void give(byte[] bytes, int offset, int length) throws IOException {
            while (gateShut && !closed) {
                pause(this);
            }
            reach(T_WRITE);
            if (closed) {
                throw new SocketException("Socket closed");
            }
            if (outShut) {
                broken("wrote to the transport after its output was shut");
                throw new SocketException("Socket output is shutdown");
            }
            if (writesLeft > 0 && --writesLeft == 0) {
                hardFaults++;
                throw new IOException("scripted write failure");
            }
            int accepted = length;
            boolean fails = writeFault || (!blocking && odd(2));
            if (fails) {
                writeFault = false;
                accepted = random.below(length);
            }
            for (int i = 0; i < accepted; i++) {
                parse(bytes[offset + i]);
            }
            if (fails) {
                hardFaults++;
                note("transport: write fails");
                if (odd(40)) {
                    throw new SocketTimeoutException("Write timed out");
                }
                throw new IOException("scripted write failure");
            }
        }

        private void parse(byte b) {
            if (headerSize < 3) {
                header[headerSize++] = b;
                if (headerSize == 3) {
                    payload = (header[1] & 255) << 8 | header[2] & 255;
                    if (payload == 0) {
                        record();
                    }
                }
                return;
            }
            if (header[0] == 'D') {
                if (ourClose) {
                    broken("data after close_notify");
                }
                if (b != ourByte(ourData)) {
                    broken("byte " + ourData + " sent to the peer is not what the program wrote");
                }
                ourData++;
            }
            if (--payload == 0) {
                record();
            }
        }

        private void record() {
            if (header[0] == 'C') {
                if (ourClose) {
                    broken("close_notify twice");
                }
                ourClose = true;
            } else if (header[0] == 'A') {
                alerts++;
            } else if (header[0] == 'H') {
                flightsOwed++;
            } else if (header[0] != 'D' && header[0] != 'U' && header[0] != 'N') {
                broken("the peer received bytes that are no record");
            }
            headerSize = 0;
        }

        private final InputStream input = new InputStream() {
            @Override
            public int read() throws IOException {
                byte[] one = new byte[1];
                return take(one, 0, 1) < 0 ? -1 : one[0] & 255;
            }

            @Override
            public int read(byte[] bytes, int offset, int length) throws IOException {
                if (blocking && random.chance(20)) {
                    Thread.yield();
                }
                return take(bytes, offset, length);
            }
        };

        private final OutputStream output = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                give(new byte[] {(byte) b}, 0, 1);
            }

            @Override
            public void write(byte[] bytes, int offset, int length) throws IOException {
                if (blocking && random.chance(20)) {
                    Thread.yield();
                }
                give(bytes, offset, length);
            }

            @Override
            public void flush() throws IOException {
                synchronized (Wire.this) {
                    mayFail(T_FLUSH);
                }
            }
        };

        @Override public InputStream getInputStream() throws IOException { reach(T_INPUT); return input; }
        @Override public OutputStream getOutputStream() throws IOException { reach(T_OUTPUT); return output; }
        @Override public boolean isConnected() { query(T_IS_CONNECTED); return true; }
        @Override public boolean isBound() { return true; }
        @Override public synchronized boolean isClosed() { query(T_IS_CLOSED); return closed; }
        @Override public int getPort() { query(T_PORT); return 443; }
        @Override public InetAddress getInetAddress() { query(T_ADDRESS); return InetAddress.getLoopbackAddress(); }
        @Override public synchronized void shutdownInput() throws IOException {
            mayFail(T_SHUT_IN);
            inShut = true;
            notifyAll();
        }
        @Override public synchronized void shutdownOutput() throws IOException {
            mayFail(T_SHUT_OUT);
            outShut = true;
            notifyAll();
        }
        @Override public synchronized void close() throws IOException {
            mayFail(T_CLOSE);
            closed = true;
            notifyAll();
        }
    }

    static void pause(Object monitor) throws IOException {
        try {
            monitor.wait();
        } catch (InterruptedException impossible) {
            throw new IOException(impossible);
        }
    }

    // ---- program actions ----

    static final int HANDSHAKE = 0, WRITE = 1, WRITE_ONE = 2, FLUSH = 3, READ = 4, READ_ONE = 5,
            AVAILABLE = 6, SESSION = 7, SHUT_OUT = 8, SHUT_IN = 9, CLOSE = 10, DRAIN = 11;
    static final String[] NAMES = {"startHandshake", "write", "write(int)", "flush", "read", "read()",
        "available", "getSession", "shutdownOutput", "shutdownInput", "close", "drain"};
    static final int[] WEIGHTS = {8, 22, 6, 4, 22, 8, 4, 5, 5, 3, 6, 4};

    record Action(int kind, int size) {
        @Override
        public String toString() {
            return NAMES[kind] + (kind == WRITE || kind == READ ? " " + size : "");
        }
    }

    static List<Action> actions(Random random) {
        int count = 1 + random.below(14);
        List<Action> list = new ArrayList<>();
        int total = 0;
        for (int w : WEIGHTS) {
            total += w;
        }
        for (int i = 0; i < count; i++) {
            int pick = random.below(total);
            int kind = 0;
            while (pick >= WEIGHTS[kind]) {
                pick -= WEIGHTS[kind++];
            }
            int size = random.chance(70) ? 1 + random.below(64)
                    : random.chance(85) ? 1 + random.below(4000) : 1 + random.below(40000);
            list.add(new Action(kind, size));
        }
        return list;
    }

    // ---- the model for one thread ----

    static final class Model {
        final SSLSocket socket;
        final Wire wire;
        final boolean autoClose;
        final InputStream in;
        final OutputStream out;
        /** A failure ended the connection; `unsure` where either is right. */
        boolean dead, deadByClose, unsure, closed, outShut, inShut, ended;
        long got, written;
        byte[] buffer = new byte[64];
        final StringBuilder outcome = new StringBuilder();

        Model(SSLSocket socket, Wire wire, boolean autoClose) throws IOException {
            this.socket = socket;
            this.wire = wire;
            this.autoClose = autoClose;
            in = socket.getInputStream();
            out = socket.getOutputStream();
        }

        void run(Action action) {
            long fatal = value(FATAL), failed = value(FAILED), io = value(IO_CALLS);
            long hard = wire.hardFaults, soft = wire.timeouts, handshakes = value(HANDSHAKES);
            long sent = wire.ourData, read = got, sendFailures = value(SEND_FAILURES);
            boolean wasDead = dead, wasClosed = closed, wasOutShut = outShut, wasInShut = inShut;
            boolean wasUnsure = unsure, hadEnded = ended, hadClose = wire.ourClose;
            note("program: " + action);
            Throwable thrown = null;
            int result = 0;
            SSLSession session = null;
            try {
                switch (action.kind()) {
                    case HANDSHAKE -> socket.startHandshake();
                    case WRITE, WRITE_ONE -> write(action);
                    case FLUSH -> out.flush();
                    case READ -> result = read(action.size());
                    case READ_ONE -> result = readOne();
                    case AVAILABLE -> result = in.available();
                    case SESSION -> {
                        session = socket.getSession();
                        if (session == null) {
                            broken("getSession returned null");
                        }
                    }
                    case SHUT_OUT -> {
                        socket.shutdownOutput();
                        outShut = true;
                    }
                    case SHUT_IN -> socket.shutdownInput();
                    case CLOSE -> {
                        closed = true;
                        socket.close();
                    }
                    case DRAIN -> {
                        for (int i = 0; i < 2000 && (result = read(4096)) >= 0; i++) {
                        }
                    }
                    default -> throw new AssertionError();
                }
            } catch (Throwable t) {
                thrown = t;
            }
            boolean fatalNow = value(FATAL) > fatal || wire.hardFaults > hard;
            boolean softNow = wire.timeouts > soft;
            boolean failedNow = value(FAILED) > failed;
            String what = action + (thrown == null ? "" : " threw " + thrown.getClass().getSimpleName()
                    + ": " + thrown.getMessage());
            note(what + " result " + result);
            if (thrown != null) {
                outcome.append(NAMES[action.kind()]).append(':').append(thrown.getClass().getSimpleName()).append(' ');
                if (!(thrown instanceof IOException) && !wire.scripted.contains(thrown)) {
                    broken("not an exception of the documented kind: " + what + " " + thrown);
                }
            }
            if (wasDead && !wasClosed) {
                if (value(IO_CALLS) != io) {
                    broken("used the connection after it had failed: " + what);
                }
                boolean mayPass = switch (action.kind()) {
                    case SESSION, AVAILABLE, CLOSE -> true;
                    case SHUT_OUT -> wasOutShut;
                    case READ, READ_ONE, DRAIN -> hadEnded || wasInShut;
                    default -> false;
                };
                if (thrown == null && !mayPass) {
                    broken("succeeded on a connection that had failed: " + what);
                }
            }
            // A closed socket and its streams refuse all but getSession and close.
            if (wasClosed && thrown == null && action.kind() != SESSION && action.kind() != CLOSE) {
                broken("succeeded after close: " + what);
            }
            // A half close that the transport refused did not happen; any other on a connection that
            // could be used shuts the input, also where it throws for want of close_notify.
            if (action.kind() == SHUT_IN && !wasClosed && !wasDead) {
                inShut = wasInShut || !fatalNow;
                if (!wasUnsure && socket.isInputShutdown() != inShut) {
                    broken("isInputShutdown after " + what);
                }
            }
            if (action.kind() == SHUT_OUT && fatalNow && !wasOutShut && socket.isOutputShutdown()) {
                broken("output shut by a call that failed: " + what);
            }
            // The library's errors are taken by the failure that found them.
            if (value(FATAL) > fatal && value(QUEUED) != 0) {
                broken("errors left in the queue: " + what);
            }
            // A read that has bytes returns them; the failure to send is the next operation's.
            boolean deferred = (action.kind() == DRAIN || action.kind() == READ || action.kind() == READ_ONE)
                    && got > read && value(FATAL) - fatal == value(SEND_FAILURES) - sendFailures;
            if (thrown == null && fatalNow && !deferred && action.kind() != SESSION && action.kind() != AVAILABLE) {
                broken("a failure was not reported: " + what);
            }
            if (thrown != null && !fatalNow && !softNow && !failedNow && !wasClosed && !wasDead && !wasUnsure) {
                boolean expected = switch (action.kind()) {
                    case WRITE, WRITE_ONE, SHUT_OUT -> wasOutShut || wasInShut;
                    case HANDSHAKE -> handshakes > 0 || wasInShut;
                    case READ, READ_ONE, DRAIN -> wasInShut;
                    case SHUT_IN -> value(ZERO) == 0;
                    default -> false;
                };
                if (!expected) {
                    broken("failed without a cause: " + what);
                }
            }
            if (action.kind() == WRITE || action.kind() == WRITE_ONE) {
                int size = action.kind() == WRITE ? action.size() : 1;
                if (thrown == null && wire.ourData != sent + size) {
                    broken("write returned with " + (wire.ourData - sent) + " of " + size + " bytes sent");
                }
                if (thrown != null && !fatalNow && !softNow && !failedNow && !wasInShut && wire.ourData != sent) {
                    broken("a refused write sent data: " + what);
                }
                written = wire.ourData;
            } else if (wire.ourData != sent) {
                broken("data sent by something other than a write: " + what);
            }
            if (action.kind() == SESSION && session != null) {
                // A close_notify that could not be sent leaves an established session as it was.
                if ((dead && !deadByClose || fatalNow) && session.isValid()) {
                    broken("a valid session on a failed connection");
                }
                if (!dead && !fatalNow && !softNow && !failedNow && !wasUnsure && !wasClosed && !wasInShut
                        && !session.isValid()) {
                    broken("no valid session on a healthy connection");
                }
                if (session.isValid()) {
                    String protocol = session.getProtocol();
                    if (!protocol.equals("TLSv1.3") && !protocol.equals("TLSv1.2") && !protocol.equals("unknown")) {
                        broken("protocol " + protocol);
                    }
                    if (session.getId().length > 32 || session.getPeerPort() != 443) {
                        broken("session of another connection");
                    }
                }
            }
            if (action.kind() == SHUT_OUT && thrown == null && !wasOutShut) {
                if (!wire.ourClose) {
                    broken("shutdownOutput returned without sending close_notify");
                }
                if (wire.outShut != autoClose) {
                    broken("shutdownOutput and the transport's output");
                }
            }
            if (action.kind() == CLOSE) {
                // No close succeeds with our transport still open.
                if (thrown == null && autoClose && !wire.closed) {
                    broken("close returned with the transport open");
                }
                if (!wasClosed) {
                    if (wire.closed != autoClose && !fatalNow) {
                        broken("close and the transport: closed " + wire.closed + ", autoClose " + autoClose);
                    }
                    if (value(LIVE) != 0) {
                        broken("close kept the library's handles");
                    }
                    if (handshakes > 0 && !wasDead && !wasUnsure && !fatalNow && !softNow && !failedNow
                            && !hadClose && !wire.ourClose
                            // README.md: close() does not read, so this answer ends without it.
                            && value(SHUTDOWN_WANTS_INPUT) == 0) {
                        broken("a healthy connection closed without close_notify");
                    }
                } else if (thrown != null && !fatalNow) {
                    broken("a second close threw: " + what);
                }
            }
            if (fatalNow) {
                deadByClose |= !dead && action.kind() == CLOSE;
                dead = true;
            }
            // A write that stops half way cannot be taken up again, so either end is right.
            if (softNow && thrown != null && (action.kind() == WRITE || action.kind() == WRITE_ONE
                    || action.kind() == SHUT_OUT)) {
                unsure = true;
            }
            if (wasInShut && (thrown != null || session != null && !session.isValid())) {
                unsure = true;
            }
            // getSession answers a failed handshake with an invalid session and no exception.
            if (failedNow && (thrown != null || session != null && !session.isValid())) {
                dead = true;
            }
        }

        private void write(Action action) throws IOException {
            if (action.kind() == WRITE_ONE) {
                out.write(ourByte(written));
                return;
            }
            // The program's array is its own again when write returns, so one is reused.
            if (buffer.length < action.size()) {
                buffer = new byte[action.size()];
            }
            int offset = action.size() < buffer.length ? 1 : 0;
            for (int i = 0; i < action.size(); i++) {
                buffer[offset + i] = ourByte(written + i);
            }
            out.write(buffer, offset, action.size());
        }

        private int read(int size) throws IOException {
            byte[] bytes = new byte[size + 2];
            int count;
            try {
                count = in.read(bytes, 1, size);
            } catch (Throwable failed) {
                for (byte b : bytes) {
                    if (b != 0) {
                        broken("a failed read changed the program's array");
                        break;
                    }
                }
                throw failed;
            }
            received(bytes, 1, count, size);
            if (bytes[0] != 0 || bytes[size + 1] != 0) {
                broken("read wrote outside its range");
            }
            return count;
        }

        private int readOne() throws IOException {
            int b = in.read();
            if (b >= 0) {
                received(new byte[] {(byte) b}, 0, 1, 1);
            } else {
                received(new byte[0], 0, -1, 1);
            }
            return b;
        }

        private void received(byte[] bytes, int offset, int count, int size) {
            if (count < 0) {
                if (!inShut && !ended && value(ZERO) == 0) {
                    broken("end of input although the peer did not say so");
                }
                ended = true;
                return;
            }
            if (count == 0 || count > size) {
                broken("read returned " + count + " of " + size);
                return;
            }
            if (ended) {
                broken("data after the end of input");
            }
            for (int i = 0; i < count; i++) {
                if (bytes[offset + i] != peerByte(got + i)) {
                    broken("byte " + (got + i) + " read is not what the peer sent");
                    break;
                }
            }
            got += count;
        }
    }

    static final SSLSocketFactory FACTORY = (SSLSocketFactory) SSLSocketFactory.getDefault();

    static SSLSocket layered(Wire wire, String host, boolean autoClose) throws IOException {
        return (SSLSocket) FACTORY.createSocket(wire, host, 443, autoClose);
    }

    static Set<Integer> dropActions = new TreeSet<>();
    static int libraryPermille = 100;

    /** One thread, random actions, a random transport and random library answers. */
    static void single(long seed) {
        Random random = new Random(seed);
        List<Action> list = actions(random);
        Wire wire = new Wire(new Random(seed * 3 + 1), false, true);
        boolean autoClose = random.chance(70);
        String host = random.chance(75) ? "host.example" : "192.0.2.3";
        SSLSocket socket;
        try {
            socket = layered(wire, host, autoClose);
        } catch (IOException refused) {
            if (value(FATAL) == 0 && wire.hardFaults == 0) {
                broken("a socket was refused without a cause: " + refused);
            }
            if (value(LIVE) != 0 || wire.closed) {
                broken("a refused socket kept handles or closed the caller's transport");
            }
            return;
        } catch (Throwable other) {
            if (!wire.scripted.contains(other)) {
                broken("not an exception of the documented kind: " + other);
            }
            if (value(LIVE) != 0 || wire.closed) {
                broken("a refused socket kept handles or closed the caller's transport");
            }
            return;
        }
        if (value(FATAL) != 0) {
            broken("a failure to set up a connection was not reported");
        }
        try {
            Model model = new Model(socket, wire, autoClose);
            for (int i = 0; i < list.size() && violation == null; i++) {
                if (!dropActions.contains(i)) {
                    model.run(list.get(i));
                }
            }
            if (violation == null && !model.closed) {
                model.run(new Action(CLOSE, 0));
            }
        } catch (IOException failed) {
            if (wire.hardFaults == 0) {
                broken("streams of a new socket: " + failed);
            }
        } catch (IllegalStateException failed) {
            if (!wire.scripted.contains(failed)) {
                broken("escaped: " + failed);
            }
        }
        release(socket);
        if (violation == null && value(LIVE) != 0) {
            broken("handles left after close");
        }
    }

    // ---- several threads ----

    static final class Shared {
        final SSLSocket socket;
        final Wire wire;
        volatile boolean closing, shutting;

        Shared(SSLSocket socket, Wire wire) {
            this.socket = socket;
            this.wire = wire;
        }

        /** What every operation of every thread may do. */
        void attempt(String name, Step step) {
            boolean closedBefore = closing;
            long fatal = value(FATAL) + wire.hardFaults + wire.timeouts + value(FAILED);
            try {
                note("thread " + Thread.currentThread().threadId() + ": " + name);
                step.run();
                note("thread " + Thread.currentThread().threadId() + ": " + name + " returned");
                if (closedBefore && (name.equals("write") || name.equals("startHandshake"))) {
                    broken(name + " succeeded after close");
                }
            } catch (IOException expected) {
                note(name + " threw " + expected.getClass().getSimpleName() + ": " + expected.getMessage());
                boolean caused = closing || shutting || value(FATAL) + wire.hardFaults + wire.timeouts + value(FAILED) > 0
                        || name.equals("startHandshake") && value(HANDSHAKES) > 0;
                if (!caused) {
                    broken(name + " failed without a cause: " + expected);
                }
                boolean othersCause = value(FATAL) + wire.hardFaults + wire.timeouts + value(FAILED) != 0;
                if (closing && !othersCause && !shutting && !(expected instanceof SocketException)
                        && !name.equals("startHandshake")) {
                    broken(name + " met a close and threw " + expected.getClass().getSimpleName() + ": "
                            + expected.getMessage());
                }
            } catch (Throwable other) {
                broken("not an exception of the documented kind from " + name + ": " + other);
            }
        }
    }

    interface Step {
        void run() throws IOException;
    }

    static void threads(long seed, boolean virtual) {
        Random random = new Random(seed);
        Wire wire = new Wire(new Random(seed * 3 + 1), true, true);
        boolean autoClose = random.chance(70);
        SSLSocket socket;
        InputStream in;
        OutputStream out;
        try {
            socket = layered(wire, "host.example", autoClose);
            in = socket.getInputStream();
            out = socket.getOutputStream();
        } catch (IOException refused) {
            if (value(FATAL) + wire.hardFaults == 0) {
                broken("a socket was refused without a cause: " + refused);
            }
            return;
        }
        Shared shared = new Shared(socket, wire);
        int reads = 1 + random.below(6), writes = 1 + random.below(5), others = random.below(4);
        long[] got = new long[1];
        long[] sent = new long[1];
        Runnable reader = () -> {
            byte[] bytes = new byte[random.chance(50) ? 7 : 20000];
            for (int i = 0; i < reads; i++) {
                shared.attempt("read", () -> {
                    int n = in.read(bytes);
                    for (int k = 0; k < n; k++) {
                        if (bytes[k] != peerByte(got[0]++)) {
                            broken("byte " + (got[0] - 1) + " read is not what the peer sent");
                            break;
                        }
                    }
                    if (n < 0 && value(ZERO) == 0 && !shared.shutting) {
                        broken("end of input although the peer did not say so");
                    }
                });
            }
        };
        Runnable writer = () -> {
            for (int i = 0; i < writes; i++) {
                int size = random.chance(80) ? 1 + random.below(100) : 1 + random.below(40000);
                byte[] bytes = new byte[size];
                // Only this thread writes, so what it wrote so far is where the next bytes start.
                for (int k = 0; k < size; k++) {
                    bytes[k] = ourByte(sent[0] + k);
                }
                long before = sent[0];
                boolean[] wrote = new boolean[1];
                shared.attempt("write", () -> {
                    out.write(bytes);
                    wrote[0] = true;
                });
                if (!wrote[0]) {
                    break;
                }
                sent[0] = before + size;
                if (wire.ourData < sent[0]) {
                    broken("write returned with bytes not sent");
                }
            }
        };
        Runnable other = () -> {
            for (int i = 0; i < others; i++) {
                switch (random.below(5)) {
                    case 0 -> shared.attempt("flush", out::flush);
                    case 1 -> shared.attempt("available", () -> in.available());
                    case 2 -> {
                        if (socket.getSession() == null) {
                            broken("getSession returned null");
                        }
                    }
                    case 3 -> shared.attempt("startHandshake", socket::startHandshake);
                    default -> Thread.yield();
                }
                Thread.yield();
            }
        };
        boolean[] closes = {random.chance(50), random.chance(10)};
        boolean shutOut = random.chance(20);
        Runnable closer = () -> {
            for (int i = random.below(12); i > 0; i--) {
                Thread.yield();
            }
            if (shutOut) {
                shared.shutting = true;
                shared.attempt("shutdownOutput", socket::shutdownOutput);
            }
            if (closes[0]) {
                shared.closing = true;
                shared.attempt("close", socket::close);
            }
        };
        Runnable second = () -> {
            for (int i = random.below(12); i > 0; i--) {
                Thread.yield();
            }
            if (closes[1]) {
                shared.closing = true;
                shared.attempt("close", socket::close);
            }
        };
        Thread.Builder builder = virtual ? Thread.ofVirtual() : Thread.ofPlatform();
        Runnable[] bodies = {reader, writer, other, closer, second};
        Thread[] running = new Thread[bodies.length];
        for (int i = 0; i < bodies.length; i++) {
            Runnable body = bodies[i];
            running[i] = builder.unstarted(() -> {
                try {
                    body.run();
                } catch (Throwable escaped) {
                    broken("a thread ended with " + escaped);
                }
            });
            running[i].start();
        }
        // The peer: it feeds, stalls writes and breaks things while the others run.
        Random peer = new Random(seed * 5 + 2);
        for (int step = 0; step < 40 && alive(running); step++) {
            synchronized (wire) {
                switch (peer.below(10)) {
                    case 0, 1, 2 -> {
                        if (wire.available() < 40000 && !wire.eof && !wire.peerClosed) {
                            wire.refill();
                        } else if (wire.flightsOwed > 0) {
                            wire.refill();
                        }
                    }
                    case 3 -> wire.gateShut = wire.odd(50);
                    case 4 -> {
                        if (wire.odd(15)) {
                            wire.readFault = 1 + peer.below(2);
                        }
                    }
                    case 5 -> wire.writeFault |= wire.odd(10);
                    case 6 -> wire.eof |= wire.odd(10);
                    default -> {
                    }
                }
                wire.notifyAll();
            }
            Thread.yield();
        }
        // The peer says nothing for a while: no thread may go on waiting for what has arrived.
        for (int step = 0; step < 60 && alive(running); step++) {
            synchronized (wire) {
                wire.gateShut = false;
                if (step < 8 && wire.flightsOwed > 0) {
                    wire.refill();
                }
                wire.notifyAll();
            }
            Thread.yield();
        }
        synchronized (wire) {
            if (wire.available() == 0 && !wire.eof && !wire.closed && wire.readFault == 0) {
                if (wire.waiter == running[0] && value(DATA_AT_HAND) != 0) {
                    broken("a read waits for the peer although the library holds data for it");
                }
                if (wire.waiter == running[1] && value(WRITE_CAN_GO_ON) != 0) {
                    broken("a write waits for the peer although what it needed has arrived");
                }
            }
        }
        // Everything ends: what waits gets its answer, then the peer's end of the stream.
        for (int step = 0; step < 20000 && alive(running); step++) {
            synchronized (wire) {
                wire.gateShut = false;
                if (wire.flightsOwed > 0 && !wire.eof) {
                    wire.refill();
                } else if (step > 50) {
                    wire.eof = true;
                }
                wire.notifyAll();
            }
            Thread.yield();
        }
        if (alive(running)) {
            StringBuilder stuck = new StringBuilder("threads never end:");
            for (int i = 0; i < running.length; i++) {
                stuck.append(' ').append(i).append('=').append(running[i].getState());
            }
            broken(stuck.toString());
            return;
        }
        synchronized (wire) {
            wire.gateShut = false;
        }
        shared.closing = true;
        shared.attempt("close", socket::close);
        if (value(LIVE) != 0) {
            broken("handles left after close");
        }
    }

    static boolean alive(Thread[] threads) {
        for (Thread thread : threads) {
            if (thread.isAlive()) {
                return true;
            }
        }
        return false;
    }

    // ---- sockets dropped without a close ----

    static void use(Wire wire, long seed) throws IOException {
        SSLSocket socket = layered(wire, "host.example", new Random(seed).chance(50));
        socket.getOutputStream().write(ourByte(0));
        if (value(LIVE) != 3) {
            broken("an open connection holds " + value(LIVE) + " handles");
        }
    }

    static void abandoned(long seed) {
        Wire wire = new Wire(new Random(seed), false, false);
        try {
            use(wire, seed);
        } catch (IOException refused) {
            broken("a clean connection failed: " + refused);
            return;
        }
        collect("a dropped layered socket keeps its handles");
        if (wire.closed) {
            broken("dropping the socket closed the caller's transport");
        }
    }

    static void owned(ServerSocket server) throws IOException {
        SSLSocket socket = (SSLSocket) FACTORY.createSocket("127.0.0.1", server.getLocalPort());
        Socket accepted = server.accept();
        try {
            accepted.getOutputStream().write(new byte[] {'H', 0, 4, 'x', 'x', 'x', 'x'});
            socket.getOutputStream().write(ourByte(0));
            accepted.setSoTimeout(60_000);
            droppedPeer = accepted;
        } catch (IOException failed) {
            accepted.close();
            throw failed;
        }
    }

    static Socket droppedPeer;

    static void ownedAbandoned(ServerSocket server) {
        try {
            owned(server);
            collect("a dropped socket of this library keeps its handles");
            try (Socket peer = droppedPeer) {
                InputStream in = peer.getInputStream();
                byte[] bytes = new byte[64];
                while (in.read(bytes) >= 0) {
                }
            }
        } catch (SocketTimeoutException open) {
            broken("a dropped socket of this library was not closed");
        } catch (IOException failed) {
            broken("a dropped socket: " + failed);
        }
    }

    static void collect(String complaint) {
        for (int i = 0; i < 200 && value(LIVE) != 0; i++) {
            System.gc();
            try {
                Thread.sleep(1);
            } catch (InterruptedException impossible) {
                throw new AssertionError(impossible);
            }
        }
        if (value(LIVE) != 0) {
            broken(complaint);
        }
    }

    static String kind(long seed) {
        int pick = new Random(seed ^ 0x5eed).below(1000);
        if (seed % 4096 == 4095) {
            return "owned";
        }
        return pick < 880 ? "single" : pick < 935 ? "virtual" : pick < 998 ? "platform" : "abandoned";
    }

    static ServerSocket server;

    static String sequence(long seed, List<Long> muted) throws IOException {
        violation = null;
        transportDecisions = 0;
        String kind = kind(seed);
        begin(seed, kind.equals("abandoned") || kind.equals("owned") ? 0 : libraryPermille);
        for (long index : muted) {
            mute(index);
        }
        note("seed " + seed + " " + kind);
        try {
            switch (kind) {
                case "single" -> single(seed);
                case "virtual" -> threads(seed, true);
                case "platform" -> threads(seed, false);
                case "abandoned" -> abandoned(seed);
                default -> {
                    if (server == null) {
                        server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
                    }
                    ownedAbandoned(server);
                }
            }
        } catch (Throwable escaped) {
            broken("escaped: " + escaped);
        }
        return violation;
    }

    // ---- each library call fails once ----

    static final String[] FUNCTIONS = {"SSL_CTX_new", "set_default_verify_paths", "set_min_version",
        "set_max_version", "SSL_new", "clear_flags", "set1_host", "set1_ip", "SNI", "BIO_new_bio_pair",
        "BIO_write_ex", "BIO_read_ex", "BIO_shutdown_wr", "SSL_connect", "SSL_read_ex", "SSL_write_ex",
        "SSL_shutdown", "get0_peer_certificate", "get_verify_result", "CIPHER_standard_name",
        "get_version", "SESSION_get_id", "SSL_pending"};
    static final int FIRST_CONNECTION_FUNCTION = 4, CONNECT = 13, READ_EX = 14, WRITE_EX = 15, SHUTDOWN_EX = 16;
    static final String[] WAYS = {"", "SSL", "SYSCALL", "ZERO_RETURN", "WANT_READ", "WANT_WRITE",
        "SSL returning 0", "SYSCALL returning 0"};

    static int[] ways(int fn) {
        return switch (fn) {
            case CONNECT -> new int[] {1, 2, 3, 4, 5, 6, 7};
            case READ_EX, WRITE_EX -> new int[] {1, 2, 3, 4, 5};
            case SHUTDOWN_EX -> new int[] {1, 2, 4, 5};
            default -> new int[] {1};
        };
    }

    static List<Action> script(String... steps) {
        List<Action> list = new ArrayList<>();
        for (String step : steps) {
            String[] parts = step.split(" ");
            int kind = 0;
            while (!NAMES[kind].equals(parts[0])) {
                kind++;
            }
            list.add(new Action(kind, parts.length > 1 ? Integer.parseInt(parts[1]) : 0));
        }
        return list;
    }

    static final List<List<Action>> SCRIPTS = List.of(
            script("startHandshake", "write 100", "read 50", "available", "getSession", "read 4000",
                    "shutdownOutput", "drain", "close"),
            script("write 40000", "flush", "read 64", "close"),
            script("read 16", "write(int)", "read()", "shutdownOutput", "close"),
            script("getSession", "write 10", "drain", "shutdownInput", "close"),
            script("write 5", "drain", "write 5", "close"),
            script("shutdownInput", "getSession", "read 8", "write 3", "close", "read 8", "available", "flush"),
            script("startHandshake", "shutdownOutput", "shutdownInput", "close", "getSession"));

    static List<Action> scripted(int i) {
        return SCRIPTS.get(i);
    }

    /** One planned fault: a library function or a call on the transport, one of the two. */
    record Fault(int fn, long ordinal, int way, int depth, int call, int kind) {
        static final Fault NONE = new Fault(-1, 0, 0, -1, -1, 0);

        String name() {
            if (call >= 0) {
                return CALLS_ON_TRANSPORT[call] + " #" + ordinal + " " + KINDS[kind];
            }
            return FUNCTIONS[fn] + " #" + ordinal + (ways(fn).length > 1 ? " " + WAYS[way] : "")
                    + (depth < 0 ? "" : " with " + depth + " errors");
        }
    }

    /** The calls made in the last run of `once`. */
    static long[] transportCalls;

    /** Runs one script with at most one fault, retrying what threw; returns how it ended. */
    static String once(int number, Fault fault, boolean autoClose, String host) {
        violation = null;
        transportDecisions = 0;
        // A clean run draws nothing at random: a permille of 0.
        begin(number, 0);
        plan(fault.fn(), fault.call() < 0 ? fault.ordinal() : 0, fault.way());
        depth(fault.depth());
        Wire wire = new Wire(new Random(number), false, false);
        wire.planned = fault.call();
        wire.plannedKind = fault.kind();
        wire.plannedOrdinal = fault.ordinal();
        transportCalls = wire.asked;
        String ended;
        SSLSocket socket = null;
        try {
            socket = layered(wire, host, autoClose);
            if (value(FATAL) != 0) {
                broken("a failure to set up a connection was not reported");
            }
            Model model = new Model(socket, wire, autoClose);
            for (Action action : scripted(number)) {
                int before = model.outcome.length();
                model.run(action);
                if (model.outcome.length() != before) {
                    model.run(action);
                }
            }
            ended = model.outcome.length() == 0 ? "complete, " + model.got + " bytes read, "
                    + model.written + " written" : model.outcome.toString().trim();
        } catch (IOException refused) {
            ended = "createSocket:" + refused.getClass().getSimpleName();
            if (value(FATAL) + wire.hardFaults == 0) {
                broken("a socket was refused without a cause: " + refused);
            }
        } catch (Throwable other) {
            ended = "createSocket:" + other.getClass().getSimpleName();
            if (!wire.scripted.contains(other)) {
                broken("not an exception of the documented kind: " + other);
            }
        }
        // A script that did not get to its own close.
        release(socket);
        if (value(LIVE) != 0) {
            broken("handles left");
        }
        return ended;
    }

    static void release(SSLSocket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (Throwable ignored) {
                // Its failure was judged where it happened.
            }
        }
    }

    static int each(boolean print) {
        int cases = 0, violations = 0;
        for (int number = 0; number < SCRIPTS.size(); number++) {
            for (boolean autoClose : new boolean[] {true, false}) {
                for (String host : new String[] {"host.example", "192.0.2.3"}) {
                    String clean = once(number, Fault.NONE, autoClose, host);
                    if (violation != null) {
                        System.out.println("violation in the clean run of script " + number + ": " + violation);
                        return 1;
                    }
                    List<Fault> faults = new ArrayList<>();
                    for (int fn = FIRST_CONNECTION_FUNCTION; fn < FUNCTIONS.length; fn++) {
                        for (long ordinal = 1; ordinal <= count(fn); ordinal++) {
                            for (int way : ways(fn)) {
                                // Where the failure is one that leaves errors behind, each number of them.
                                boolean errors = fn == FIRST_CONNECTION_FUNCTION || FUNCTIONS[fn].equals("BIO_new_bio_pair")
                                        || fn >= CONNECT && fn <= SHUTDOWN_EX && way != 4 && way != 5;
                                for (int depth : errors ? new int[] {0, 1, 2, 3, 12} : new int[] {-1}) {
                                    faults.add(new Fault(fn, ordinal, way, depth, -1, 0));
                                }
                            }
                        }
                    }
                    for (int call = 0; call < CALLS_ON_TRANSPORT.length; call++) {
                        for (long ordinal = 1; ordinal <= transportCalls[call]; ordinal++) {
                            for (int kind = call >= T_IS_CONNECTED ? 2 : 0; kind < KINDS.length; kind++) {
                                faults.add(new Fault(-1, ordinal, 0, -1, call, kind));
                            }
                        }
                    }
                    if (print) {
                        System.out.println("script " + number + " " + autoClose + " " + host + ": " + clean);
                    }
                    for (Fault fault : faults) {
                        String ended = once(number, fault, autoClose, host);
                        cases++;
                        boolean happened = fault.call() < 0 ? value(PLAN_HIT) != 0
                                : transportCalls[fault.call()] >= fault.ordinal();
                        if (!happened) {
                            broken("the planned call did not happen");
                        }
                        if (violation != null) {
                            violations++;
                            System.out.println("violation: script " + number + " autoClose " + autoClose
                                    + " " + host + ", " + fault.name() + ": " + violation);
                        } else if (print) {
                            System.out.println("  " + fault.name() + " -> " + ended);
                        }
                    }
                }
            }
        }
        System.out.println("each call failing once: " + cases + " cases, " + violations + " violations");
        return violations == 0 ? 0 : 1;
    }

    // ---- the smallest sequence of each fault the battery has found ----

    static final int WANT_WRITE = 5, WANT_READ = 4, ALERT = 8;

    interface Case {
        void run(SSLSocket socket, Wire wire) throws Exception;
    }

    static int found(String name, boolean autoClose, Case body) {
        violation = null;
        begin(0, 0);
        Wire wire = new Wire(new Random(0), false, false);
        try {
            SSLSocket socket = layered(wire, "host.example", autoClose);
            socket.startHandshake();
            body.run(socket, wire);
            wire.gateShut = false;
            socket.close();
        } catch (Throwable unexpected) {
            broken("unexpected " + unexpected);
        }
        if (value(LIVE) != 0) {
            broken("handles left");
        }
        System.gc();
        System.out.println(name + ": " + (violation == null ? "ok" : violation));
        return violation == null ? 0 : 1;
    }

    static void expect(boolean holds, String what) {
        if (!holds) {
            broken(what);
        }
    }

    static void expectData(SSLSocket socket) throws IOException {
        expect(socket.getInputStream().read(new byte[10]) == 10, "no data");
    }

    static int found() {
        int failures = found("output of the library after shutdownOutput", true, (socket, wire) -> {
            socket.shutdownOutput();
            plan(READ_EX, 1, WANT_WRITE);
            expectData(socket);
            expectData(socket);
        });
        failures += found("a send that fails after data was read", true, (socket, wire) -> {
            // The rest of this record stays with the library, so the next read needs no input.
            expectData(socket);
            // Two calls so far: the one that asked for input and the one that got the record.
            plan(READ_EX, 3, WANT_WRITE);
            // The first send is part of what the library wants to say; the second follows the data.
            wire.writesLeft = 2;
            expectData(socket);
            try {
                socket.getInputStream().read(new byte[10]);
                broken("the failed send was never reported");
            } catch (IOException expected) {
            }
        });
        failures += found("a write after a shutdownOutput that timed out", true, (socket, wire) -> {
            plan(SHUTDOWN_EX, 1, WANT_READ);
            wire.timeoutNext = true;
            try {
                socket.shutdownOutput();
                broken("no timeout");
            } catch (SocketTimeoutException expected) {
            }
            try {
                socket.getOutputStream().write(1);
                broken("wrote after SSL_shutdown");
            } catch (SocketException expected) {
            }
            expectData(socket);
            socket.shutdownOutput();
            expect(wire.ourClose, "no close_notify");
        });
        failures += found("a close by another thread during a write", false, (socket, wire) -> {
            wire.gateShut = true;
            Throwable[] ended = new Throwable[1];
            Thread writer = new Thread(() -> {
                try {
                    socket.getOutputStream().write(ourByte(0));
                } catch (Throwable thrown) {
                    ended[0] = thrown;
                }
            });
            writer.start();
            while (writer.getState() != Thread.State.WAITING) {
                Thread.yield();
            }
            socket.close();
            synchronized (wire) {
                wire.gateShut = false;
                wire.notifyAll();
            }
            writer.join();
            expect(ended[0] instanceof SocketException, "the write ended with " + ended[0]);
        });
        failures += unsent("the last send of a handshake fails", T_WRITE, 2);
        failures += unsent("the last flush of a handshake fails", T_FLUSH, 2);
        failures += found("a transport whose half close fails", true, (socket, wire) -> {
            SSLSession session = socket.getSession();
            wire.planned = T_SHUT_OUT;
            wire.plannedOrdinal = 1;
            try {
                socket.shutdownOutput();
                broken("no failure");
            } catch (IOException expected) {
            }
            expect(!session.isValid(), "a valid session");
            try {
                socket.shutdownOutput();
                broken("asked again, it succeeded");
            } catch (IOException expected) {
            }
            try {
                socket.getInputStream().read();
                broken("read on");
            } catch (IOException expected) {
            }
        });
        failures += found("a kept stream read after the end and close", true, (socket, wire) -> {
            InputStream in = socket.getInputStream();
            socket.shutdownOutput();
            while (in.read() >= 0) {
            }
            socket.close();
            try {
                in.read();
                broken("a closed stream answered");
            } catch (IOException expected) {
            }
        });
        failures += alerted("the alert of a failed read", READ_EX,
                socket -> socket.getInputStream().read(new byte[10]));
        failures += alerted("the alert of a failed write", WRITE_EX,
                socket -> socket.getOutputStream().write(1));
        failures += alerted("the alert of a failed shutdownOutput", SHUTDOWN_EX,
                SSLSocket::shutdownOutput);
        return failures;
    }

    interface Operation {
        void on(SSLSocket socket) throws IOException;
    }

    /** The library's fatal error reaches the program, and its alert the peer, once. */
    static int alerted(String name, int function, Operation operation) {
        return found(name, true, (socket, wire) -> {
            plan(function, 1, ALERT);
            try {
                operation.on(socket);
                broken("no failure");
            } catch (SSLException expected) {
            }
            expect(wire.alerts == 1, wire.alerts + " alerts reached the peer");
        });
    }

    /** The handshake's `ordinal`th call of the transport fails, after the library has finished. */
    static int unsent(String name, int call, long ordinal) {
        violation = null;
        begin(0, 0);
        Wire wire = new Wire(new Random(0), false, false);
        wire.planned = call;
        wire.plannedOrdinal = ordinal;
        try (SSLSocket socket = layered(wire, "host.example", true)) {
            try {
                socket.startHandshake();
                broken("no failure");
            } catch (IOException expected) {
            }
            SSLSession session = socket.getSession();
            expect(session != null && !session.isValid(), "getSession gave " + session);
        } catch (Throwable unexpected) {
            broken("unexpected " + unexpected);
        }
        System.out.println(name + ": " + (violation == null ? "ok" : violation));
        return violation == null ? 0 : 1;
    }

    static List<Long> longs(String text) {
        List<Long> list = new ArrayList<>();
        for (String part : text.split(",")) {
            if (!part.isEmpty()) {
                // A number, or a range written first-last.
                int dash = part.indexOf('-');
                long first = Long.parseLong(dash < 0 ? part : part.substring(0, dash));
                long last = dash < 0 ? first : Long.parseLong(part.substring(dash + 1));
                for (long n = first; n <= last; n++) {
                    list.add(n);
                }
            }
        }
        return list;
    }

    public static void main(String[] args) throws IOException {
        String mode = args.length == 0 ? "fixed" : args[0];
        long seed = 1, sequences = 0, seconds = 0, step = 1;
        List<Long> muted = new ArrayList<>();
        boolean verbose = false;
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--seed" -> seed = Long.parseLong(args[++i]);
                case "--step" -> step = Long.parseLong(args[++i]);
                case "--count" -> sequences = Long.parseLong(args[++i]);
                case "--seconds" -> seconds = Long.parseLong(args[++i]);
                case "--drop" -> longs(args[++i]).forEach(n -> dropActions.add((int) (long) n));
                case "--mute" -> muted.addAll(longs(args[++i]));
                case "--mute-transport" -> muteTransport.addAll(longs(args[++i]));
                case "--trace" -> trace = true;
                case "--print" -> verbose = true;
                default -> throw new IllegalArgumentException(args[i]);
            }
        }
        switch (mode) {
            case "each" -> System.exit(each(verbose));
            case "replay" -> {
                String kind = kind(seed);
                String found = sequence(seed, muted);
                System.out.println("seed " + seed + " " + kind + ": " + (found == null ? "no violation" : found));
                System.out.println("actions " + actions(new Random(seed)).size() + " decisions " + value(DECISIONS)
                        + " transport " + transportDecisions);
                System.exit(found == null ? 0 : 1);
            }
            case "random", "fixed" -> {
                if (mode.equals("fixed")) {
                    if (found() + each(false) != 0) {
                        System.exit(1);
                    }
                    // Far enough to reach a dropped socket of the library's own, seed 4095.
                    sequences = sequences == 0 ? 5000 : sequences;
                }
                run(seed, step, sequences, seconds);
            }
            default -> throw new IllegalArgumentException(mode);
        }
    }

    static void run(long first, long step, long sequences, long seconds) throws IOException {
        long start = System.nanoTime();
        long done = 0, calls = value(CALLS);
        for (long seed = first; sequences == 0 || done < sequences; seed += step, done++) {
            if (seconds != 0 && (done & 255) == 0 && System.nanoTime() - start > seconds * 1_000_000_000L) {
                break;
            }
            String found = sequence(seed, List.of());
            if (found != null) {
                System.out.println("violation: seed " + seed + " " + kind(seed) + ": " + found);
                System.exit(1);
            }
        }
        System.out.println("random: " + done + " sequences, no violation");
        System.err.println("library calls " + (value(CALLS) - calls) + ", milliseconds "
                + (System.nanoTime() - start) / 1_000_000);
    }
}

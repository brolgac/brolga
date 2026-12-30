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
import javax.net.ssl.SSLHandshakeException;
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
            QUEUED = 14, CONTEXTS = 15;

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
        int halfCloses;
        /** For the cases of `found`: reads wait while set, and the write that shuts the gate. */
        boolean holdInput, holdShut, holdClose;
        int gateAfter;
        /** The bytes the transport has accepted. */
        long carried;
        /** Thrown by every write and by the next close. */
        IOException repeated;
        /** Thrown by every close, which closes all the same. */
        IOException refusesClose;
        /** Run once, at the next question whether the transport is connected. */
        Runnable onConnected;
        long timeouts, hardFaults;
        /** The transport's last close threw. */
        boolean closeFailed;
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
            while (holdInput && !closed) {
                pause(this);
            }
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
            if (gateAfter > 0 && --gateAfter == 0) {
                gateShut = true;
            }
            while (gateShut && !closed) {
                pause(this);
            }
            if (repeated != null) {
                hardFaults++;
                throw repeated;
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
            carried += accepted;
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
        @Override public boolean isConnected() {
            query(T_IS_CONNECTED);
            Runnable once = onConnected;
            if (once != null) {
                onConnected = null;
                once.run();
            }
            return true;
        }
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
            while (holdShut && !closed) {
                pause(this);
            }
            mayFail(T_SHUT_OUT);
            if (closed) {
                throw new SocketException("Socket is closed");
            }
            if (outShut) {
                throw new SocketException("Socket output is already shutdown");
            }
            halfCloses++;
            outShut = true;
            notifyAll();
        }
        @Override public synchronized void close() throws IOException {
            closeFailed = true;
            if (repeated != null) {
                IOException thrown = repeated;
                repeated = null;
                hardFaults++;
                throw thrown;
            }
            mayFail(T_CLOSE);
            closeFailed = false;
            closed = true;
            notifyAll();
            while (holdClose) {
                pause(this);
            }
            if (refusesClose != null) {
                throw refusesClose;
            }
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
            int unchecked = wire.scripted.size();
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
            // A closed socket and its streams refuse all but getSession, close and flush.
            if (wasClosed && thrown == null && action.kind() != SESSION && action.kind() != CLOSE
                    && action.kind() != FLUSH) {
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
            // Nor does a read that reaches the end report a failure to answer it.
            deferred |= (action.kind() == DRAIN || action.kind() == READ || action.kind() == READ_ONE)
                    && ended && !hadEnded;
            if (thrown == null && fatalNow && !deferred && action.kind() != SESSION && action.kind() != AVAILABLE
                    && action.kind() != CLOSE) {
                broken("a failure was not reported: " + what);
            }
            if (thrown != null && !fatalNow && !softNow && !failedNow && !wasClosed && !wasDead && !wasUnsure) {
                // Output shut before a handshake leaves none to be made.
                boolean refused = wasOutShut && handshakes == 0;
                boolean expected = switch (action.kind()) {
                    case WRITE, WRITE_ONE -> wasOutShut || wasInShut || hadEnded;
                    case SHUT_OUT -> wasOutShut || wasInShut;
                    case HANDSHAKE -> handshakes > 0 || wasInShut || refused;
                    case READ, READ_ONE, DRAIN -> wasInShut || refused;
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
                        && !(wasOutShut && handshakes == 0) && !session.isValid()) {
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
                if (handshakes == 0) {
                    // Before a handshake nothing is said over TLS, and none is made.
                    if (wire.ourClose || value(HANDSHAKES) != 0 || value(IO_CALLS) != io) {
                        broken("shutdownOutput before a handshake used the library");
                    }
                } else if (!wire.ourClose) {
                    broken("shutdownOutput returned without sending close_notify");
                }
                if (wire.outShut != autoClose) {
                    broken("shutdownOutput and the transport's output");
                }
            }
            if (action.kind() == CLOSE) {
                // As on a JVM, close() reports what is unchecked and no IOException.
                if (thrown instanceof IOException) {
                    broken("close reported an IOException: " + what);
                }
                if (thrown == null && wire.scripted.size() > unchecked) {
                    broken("close kept an unchecked failure to itself: " + what);
                }
                // No close succeeds without having asked for our transport to be closed.
                if (thrown == null && autoClose && !wire.closed && !wire.closeFailed) {
                    broken("close returned with the transport open");
                }
                if (!wasClosed) {
                    if (wire.closed != autoClose && !fatalNow && !wire.closeFailed) {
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
            // The peer's close_notify ends the output too, except under TLS 1.3.
            if (ended && !hadEnded && socket.isOutputShutdown()) {
                outShut = true;
            }
            // A failed handshake closes the socket, and nothing else does that unasked.
            if (!closed && socket.isClosed()) {
                if (thrown == null && (session == null || session.isValid())) {
                    broken("closed itself where nothing failed: " + what);
                }
                if (autoClose && !wire.closed && !wire.closeFailed) {
                    broken("closed itself with the transport open: " + what);
                }
                if (value(LIVE) != 0) {
                    broken("closed itself and kept the library's handles: " + what);
                }
                closed = true;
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
        "SSL_shutdown", "get0_peer_certificate", "get_verify_result", "check_name", "CIPHER_standard_name",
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
        failures += olderEnd("the end of an older protocol's peer ends our output", false);
        failures += olderEnd("the same end met while a write waits", true);
        failures += endWhileFlushing();
        failures += endWhileShuttingDown();
        failures += shutTwiceEarly();
        failures += shutTwiceWhileHalfClosing(false);
        failures += shutTwiceWhileHalfClosing(true);
        failures += shutAgainAfterFailure();
        failures += writeLostBesideClose();
        failures += failsBesideAHeldSession();
        failures += alertOfAFailureBesideAFlush();
        failures += pairs();
        failures += closeReportsNoIOException();
        failures += closeThrowsUnchecked();
        failures += closeEndsAWaitingClose();
        failures += shutEarly();
        failures += abandonedAtLastSend();
        failures += abandonedWhileWaiting();
        failures += noAlertAfterHalfClose();
        failures += shutBesideFirstWrite();
        failures += shutWhereConnectedCloses();
        failures += shutAcrossClose();
        failures += endBeforeFirstRecord();
        failures += endInsideRecord();
        failures += closeFailsAfterHandshake();
        failures += closeThrowsTheSame();
        failures += sessionCloseThrowsTheLimit();
        failures += sessionCloseThrowsUnchecked();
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

    /**
     * Under a protocol that is not TLS 1.3, the peer's close_notify ends both directions: it is
     * answered, by the writer where one is busy, and nothing further is written.
     */
    static int olderEnd(String name, boolean writing) {
        violation = null;
        begin(0, 0);
        // F_VERSION: the session reports a protocol other than TLSv1.3.
        plan(21, 1, 1);
        Wire wire = new Wire(new Random(0), false, false);
        try (SSLSocket socket = layered(wire, "host.example", true)) {
            socket.startHandshake();
            byte[] data = new byte[40_000];
            for (int i = 0; i < data.length; i++) {
                data[i] = ourByte(i);
            }
            Throwable[] ended = new Throwable[1];
            // Taken before the end: afterwards the socket hands out no output stream.
            OutputStream out = socket.getOutputStream();
            Thread writer = new Thread(() -> {
                try {
                    out.write(data);
                } catch (Throwable thrown) {
                    ended[0] = thrown;
                }
            });
            if (writing) {
                wire.gateShut = true;
                writer.start();
                while (writer.getState() != Thread.State.WAITING) {
                    Thread.yield();
                }
            }
            plan(READ_EX, 1, /* W_ZERO */ 3);
            expect(socket.getInputStream().read() == -1, "no end");
            expect(socket.isOutputShutdown(), "the output is not shut");
            if (writing) {
                synchronized (wire) {
                    wire.gateShut = false;
                    wire.notifyAll();
                }
            } else {
                expect(wire.ourClose && wire.outShut, "the end was not answered");
                writer.start();
            }
            writer.join(10_000);
            expect(!writer.isAlive(), "the write never ended");
            expect(ended[0] instanceof SocketException, "the write ended with " + ended[0]);
            expect(wire.ourClose && wire.outShut, "the end was not answered");
            expect(writing ? wire.ourData > 0 && wire.ourData < data.length : wire.ourData == 0,
                    wire.ourData + " bytes sent");
        } catch (Throwable unexpected) {
            broken("unexpected " + unexpected);
        }
        System.out.println(name + ": " + (violation == null ? "ok" : violation));
        return violation == null ? 0 : 1;
    }

    /**
     * A reader meets an older protocol's end while a flush holds the write lock, waiting for the
     * reader's own send to finish: the flush answers when it lets go.
     */
    static int endWhileFlushing() {
        return directed("the peer's end met while a flush holds the write lock", true, true, (socket, wire) -> {
            socket.startHandshake();
            var in = socket.getInputStream();
            var out = socket.getOutputStream();
            wire.answered = true;
            wire.queue('D', 10);
            wire.queue('C', 0);
            wire.peerClosed = true;
            // The third step of the library's reading has something to send, part of the way
            // through the data.
            plan(READ_EX, 3, WANT_WRITE);
            wire.gateShut = true;
            Task reader = new Task(() -> {
                byte[] some = new byte[4];
                int total = 0;
                for (int n = in.read(some); n >= 0; n = in.read(some)) {
                    total += n;
                }
                return total;
            }).blocked();
            Task flush = new Task(() -> {
                out.flush();
                return 0;
            }).blocked();
            expect(flush.thread.isAlive(), "the flush did not wait");
            release(wire);
            expect(reader.ended() && flush.ended(), "a call never ended");
            expect(reader.result == 10 && flush.thrown == null,
                    reader.result + " bytes read, flush threw " + flush.thrown);
            expect(wire.ourClose && wire.outShut, "the end was not answered");
        });
    }

    /** The end is met while a writer holds the lock and shutdownOutput waits for it. */
    static int endWhileShuttingDown() {
        return directed("the peer's end met while shutdownOutput waits for a writer", true, true, (socket, wire) -> {
            socket.startHandshake();
            var out = socket.getOutputStream();
            wire.gateShut = true;
            Task writer = new Task(() -> {
                out.write(ourByte(0));
                return 0;
            }).blocked();
            Task shut = call(SSLSocket::shutdownOutput, socket).blocked();
            expect(shut.thread.isAlive(), "shutdownOutput did not wait");
            plan(READ_EX, 1, /* W_ZERO */ 3);
            expect(socket.getInputStream().read() == -1, "no end");
            release(wire);
            expect(writer.ended() && shut.ended(), "a call never ended");
            expect(shut.thrown == null, "shutdownOutput threw " + shut.thrown);
            expect(wire.ourClose && wire.outShut, "the end was not answered");
        });
    }

    /** Both calls come before the handshake, and the first of them waits for its send. */
    static int shutTwiceEarly() {
        return directed("shutdownOutput twice beside a handshake that is sending", true, (socket, wire) -> {
            wire.gateShut = true;
            Task handshake = call(SSLSocket::startHandshake, socket).blocked();
            Task first = call(SSLSocket::shutdownOutput, socket).blocked();
            Task second = call(SSLSocket::shutdownOutput, socket).blocked();
            expect(first.thread.isAlive() && second.thread.isAlive(), "a call did not wait");
            release(wire);
            expect(handshake.ended() && first.ended() && second.ended(), "a call never ended");
            expect(first.thrown == null && second.thrown == null,
                    "shutdownOutput threw " + first.thrown + " and " + second.thrown);
            // The failed handshake closes the transport first, which leaves nothing to half close.
            expect(wire.closed && wire.halfCloses == 0, wire.halfCloses + " half closes");
            expect(handshake.thrown instanceof SSLHandshakeException, "the handshake: " + handshake.thrown);
        });
    }

    /**
     * A writer's record is sent by a reader that holds the send lock, and the transport closes under
     * it before the engine is closed: the write has lost bytes and says so.
     */
    static int writeLostBesideClose() {
        return directed("a writer's record lost by a reader's send during a close", true, (socket, wire) -> {
            socket.startHandshake();
            var in = socket.getInputStream();
            var out = socket.getOutputStream();
            wire.answered = true;
            wire.queue('D', 10);
            // As in `endWhileFlushing`: the third step of the reading has something to send.
            plan(READ_EX, 3, WANT_WRITE);
            wire.gateShut = true;
            Task reader = new Task(() -> {
                byte[] some = new byte[4];
                while (in.read(some) >= 0) {
                }
                return 0;
            }).blocked();
            Task writer = new Task(() -> {
                out.write(ourByte(0));
                return 0;
            }).blocked();
            expect(reader.thread.isAlive() && writer.thread.isAlive(), "a call did not wait");
            // Let the reader's send finish and hold its next one, which is of the writer's record.
            synchronized (wire) {
                wire.gateAfter = 1;
                wire.gateShut = false;
                wire.notifyAll();
            }
            while (!wire.gateShut) {
                Thread.yield();
            }
            wire.holdClose = true;
            Task close = call(SSLSocket::close, socket).blocked();
            expect(writer.ended() && reader.ended(), "a call never ended");
            expect(writer.thrown instanceof IOException, "the write ended with " + writer.thrown);
            release(wire);
            expect(close.ended() && close.thrown == null, "close: " + close.thrown);
        });
    }

    /** A read fails while a flush is sending: the flush, which has no other way to, sends the alert. */
    static int alertOfAFailureBesideAFlush() {
        return directed("the alert of a read that fails while a flush is sending", true, (socket, wire) -> {
            socket.startHandshake();
            var in = socket.getInputStream();
            var out = socket.getOutputStream();
            wire.answered = true;
            wire.queue('D', 10);
            // The rest of the record stays with the library, so that no later read needs input.
            expect(in.read(new byte[2]) == 2, "no data");
            // A step leaves part of its output with the library, which the next, having read, does
            // not send, as the write lock is held.
            plan(READ_EX, count(READ_EX) + 1, WANT_WRITE);
            wire.gateShut = true;
            Task reader = new Task(() -> in.read(new byte[4])).blocked();
            Task flush = new Task(() -> {
                out.flush();
                return 0;
            }).blocked();
            expect(reader.thread.isAlive() && flush.thread.isAlive(), "a call did not wait");
            synchronized (wire) {
                wire.gateAfter = 1;
                wire.gateShut = false;
                wire.notifyAll();
            }
            expect(reader.ended() && reader.thrown == null, "the read: " + reader.thrown);
            flush.blocked();
            expect(flush.thread.isAlive(), "the flush had nothing to send");
            plan(READ_EX, count(READ_EX) + 1, ALERT);
            Task failing = new Task(() -> in.read(new byte[4]));
            expect(failing.ended() && failing.thrown instanceof IOException, "the read: " + failing.thrown);
            expect(wire.alerts == 0, "sent while the flush holds the lock");
            release(wire);
            expect(flush.ended() && flush.thrown instanceof IOException, "the flush: " + flush.thrown);
            expect(wire.alerts == 1, wire.alerts + " alerts reached the peer");
        });
    }

    /** The session's monitor is the program's too: a failing connection does not wait for it. */
    static int failsBesideAHeldSession() {
        return directed("a failure while the program holds the session's monitor", true, (socket, wire) -> {
            SSLSession session = socket.getSession();
            var done = new java.util.concurrent.CountDownLatch(1);
            Task holder = new Task(() -> {
                synchronized (session) {
                    done.await();
                }
                return 0;
            }).blocked();
            plan(READ_EX, 1, /* W_SSL */ 1);
            Task reader = new Task(() -> socket.getInputStream().read());
            expect(reader.ended() && reader.thrown instanceof IOException, "the read: " + reader.thrown);
            Task asks = new Task(() -> session.isValid() ? 1 : 0);
            expect(asks.ended() && asks.result == 0, "isValid waited, or held");
            done.countDown();
            expect(holder.ended(), "the holder never ended");
        });
    }

    /** Both calls come while the transport's half close waits, which then fails or does not. */
    static int shutTwiceWhileHalfClosing(boolean fails) {
        String name = "shutdownOutput twice beside a half close that " + (fails ? "fails" : "waits");
        return directed(name, true, (socket, wire) -> {
            wire.holdShut = true;
            Task first = call(SSLSocket::shutdownOutput, socket).blocked();
            Task second = call(SSLSocket::shutdownOutput, socket).blocked();
            expect(first.thread.isAlive() && second.thread.isAlive(), "a call did not wait");
            if (fails) {
                wire.planned = T_SHUT_OUT;
                wire.plannedOrdinal = 1;
            }
            release(wire);
            expect(first.ended() && second.ended(), "a call never ended");
            expect((first.thrown instanceof IOException) == fails
                    && (second.thrown instanceof IOException) == fails,
                    "shutdownOutput threw " + first.thrown + " and " + second.thrown);
            expect(wire.asked[T_SHUT_OUT] == 1, wire.asked[T_SHUT_OUT] + " half closes asked for");
        });
    }

    /** An output that is shut stays shut: asking again says so on a connection that failed since. */
    static int shutAgainAfterFailure() {
        return directed("shutdownOutput again on a connection that failed", true, (socket, wire) -> {
            socket.startHandshake();
            socket.shutdownOutput();
            plan(READ_EX, 1, /* W_SSL */ 1);
            try {
                socket.getInputStream().read();
                broken("no failure");
            } catch (IOException expected) {
            }
            socket.shutdownOutput();
        });
    }

    /** As a JVM's sockets, probe `CloseKinds`: the transport is asked once. */
    static int closeReportsNoIOException() {
        return directed("a close whose notification and transport throw IOException", true, (socket, wire) -> {
            socket.startHandshake();
            wire.planned = T_WRITE;
            wire.plannedOrdinal = wire.asked[T_WRITE] + 1;
            wire.refusesClose = new IOException("scripted close");
            socket.close();
            socket.close();
            expect(wire.asked[T_CLOSE] == 1, wire.asked[T_CLOSE] + " closes of the transport");
            expect(socket.isClosed() && value(LIVE) == 0, "not closed");
        });
    }

    /** An unchecked failure of the notification is not lost behind the transport's IOException. */
    static int closeThrowsUnchecked() {
        return directed("a close whose notification throws unchecked and whose transport throws", true,
                (socket, wire) -> {
            socket.startHandshake();
            wire.planned = T_WRITE;
            wire.plannedKind = 2;
            wire.plannedOrdinal = wire.asked[T_WRITE] + 1;
            wire.refusesClose = new IOException("scripted close");
            try {
                socket.close();
                broken("nothing thrown");
            } catch (IllegalStateException expected) {
                expect(wire.scripted.contains(expected), "another failure: " + expected);
            }
            expect(wire.closed && value(LIVE) == 0, "not closed");
        });
    }

    static int closeEndsAWaitingClose() {
        return directed("a second close that ends one waiting to send", true, (socket, wire) -> {
            socket.startHandshake();
            wire.gateShut = true;
            Task first = call(SSLSocket::close, socket).blocked();
            expect(first.thread.isAlive(), "the first close did not wait");
            Task second = call(SSLSocket::close, socket);
            expect(second.ended() && first.ended(), "a close never ended");
            expect(first.thrown == null && second.thrown == null,
                    "close threw " + first.thrown + " and " + second.thrown);
            expect(wire.closed && value(LIVE) == 0, "not closed");
        });
    }

    /** Before a handshake shutdownOutput half closes the transport once and says nothing. */
    static int shutEarly() {
        return directed("shutdownOutput before a handshake, twice", true, (socket, wire) -> {
            socket.shutdownOutput();
            socket.shutdownOutput();
            expect(socket.isOutputShutdown() && wire.outShut, "the output is not shut");
            expect(wire.halfCloses == 1, wire.halfCloses + " half closes");
            expect(!wire.ourClose && value(HANDSHAKES) == 0, "the library was used");
        });
    }

    enum Method { READ, WRITE, FLUSH, SHUT_OUTPUT, SHUT_INPUT, CLOSE, HANDSHAKE, SESSION }

    /** Who holds the socket's own monitor, which belongs to the program. */
    enum Holder { NOBODY, FIRST, SECOND, ANOTHER }

    /**
     * Every method beside every one that can wait in the transport, before and after the handshake,
     * under TLS 1.3 and under an older protocol, with the socket's monitor free or held. flush and shutdownInput come second only: by
     * itself neither waits here (a flush that does is in `endWhileFlushing`).
     */
    static int pairs() {
        int count = 0, failures = 0;
        for (boolean older : new boolean[] {false, true}) {
            for (boolean shaken : new boolean[] {false, true}) {
                for (boolean input : new boolean[] {false, true}) {
                    Method[] firsts = !shaken
                            ? new Method[] {Method.READ, Method.WRITE, Method.HANDSHAKE, Method.SESSION}
                            : input ? new Method[] {Method.READ}
                            : new Method[] {Method.WRITE, Method.SHUT_OUTPUT, Method.CLOSE};
                    for (Method first : firsts) {
                        for (Method second : Method.values()) {
                            for (Holder holder : Holder.values()) {
                                String failed = judged(true, older, (socket, wire) ->
                                        pair(socket, wire, shaken, input, first, second, holder));
                                count++;
                                if (failed != null) {
                                    failures++;
                                    System.out.println((older ? "older, " : "") + (shaken ? "shaken, " : "")
                                            + (input ? "input" : "output") + " held, " + first + " and "
                                            + second + ", monitor " + holder + ": " + failed);
                                    // A hung thread keeps its locks and its gate.
                                    if (failures == 8) {
                                        System.out.println("pairs of calls: stopped");
                                        return failures;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        System.out.println("pairs of calls, " + count + ": " + (failures == 0 ? "ok" : failures + " failed"));
        return failures;
    }

    static void pair(SSLSocket socket, Wire wire, boolean shaken, boolean input, Method first,
            Method second, Holder holder) throws Exception {
        if (shaken) {
            socket.startHandshake();
        }
        var in = socket.getInputStream();
        var out = socket.getOutputStream();
        if (input) {
            wire.holdInput = true;
        } else {
            wire.gateShut = true;
        }
        var done = new java.util.concurrent.CountDownLatch(1);
        Task another = null;
        if (holder == Holder.ANOTHER) {
            another = new Task(() -> {
                synchronized (socket) {
                    done.await();
                }
                return 0;
            }).blocked();
        }
        Task one = new Task(() -> holding(holder == Holder.FIRST, socket,
                () -> perform(first, socket, in, out, 0))).blocked();
        expect(one.thread.isAlive(), "the first call did not wait");
        int at = first == Method.WRITE ? 1 : 0;
        Task two = new Task(() -> holding(holder == Holder.SECOND, socket,
                () -> perform(second, socket, in, out, at))).blocked();
        // close() ends what waits, without the transport being let go.
        boolean ended = second != Method.CLOSE || one.ended() && two.ended();
        release(wire);
        ended &= one.ended() && two.ended();
        done.countDown();
        if (!ended || another != null && !another.ended()) {
            broken("a call never ended");
            return;
        }
        // Only a call that ends a direction or the socket gives another a reason to fail.
        boolean ends = ending(first) || ending(second);
        for (Task task : new Task[] {one, two}) {
            // A second handshake is refused (README.md).
            boolean again = shaken && task == two && second == Method.HANDSHAKE
                    && task.thrown instanceof SSLException;
            if (task.thrown != null && !again && !(task.thrown instanceof IOException && ends)) {
                broken("threw " + task.thrown);
            }
        }
        if (first == Method.CLOSE || second == Method.CLOSE) {
            Task close = first == Method.CLOSE ? one : two;
            expect(close.thrown == null && wire.closed, "close: " + close.thrown);
        }
        if (first == Method.SHUT_OUTPUT && second == Method.SHUT_OUTPUT) {
            expect(one.thrown == null && two.thrown == null && wire.halfCloses == 1,
                    "shutdownOutput twice: " + one.thrown + ", " + two.thrown);
        }
    }

    static int holding(boolean monitor, SSLSocket socket, Call call) throws Exception {
        if (!monitor) {
            return call.run();
        }
        synchronized (socket) {
            return call.run();
        }
    }

    static boolean ending(Method method) {
        return method == Method.SHUT_OUTPUT || method == Method.SHUT_INPUT || method == Method.CLOSE;
    }

    static int perform(Method method, SSLSocket socket, InputStream in, OutputStream out, int at)
            throws IOException {
        switch (method) {
            case READ -> {
                return in.read();
            }
            case WRITE -> out.write(ourByte(at));
            case FLUSH -> out.flush();
            case SHUT_OUTPUT -> socket.shutdownOutput();
            case SHUT_INPUT -> socket.shutdownInput();
            case CLOSE -> socket.close();
            case HANDSHAKE -> socket.startHandshake();
            case SESSION -> {
                if (socket.getSession() == null) {
                    broken("getSession returned null");
                }
            }
        }
        return 0;
    }

    /** How long a thread of a directed case has to block or to end. */
    static final long LIMIT_MILLIS = 10_000;

    /** A call on a thread of its own, so that one that never returns cannot hold the case. */
    static final class Task {
        final Thread thread;
        Throwable thrown;
        int result;

        Task(Call call) {
            thread = new Thread(() -> {
                try {
                    result = call.run();
                } catch (Throwable t) {
                    thrown = t;
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        /** Returns when the call blocks, or has ended. */
        Task blocked() {
            long until = System.nanoTime() + LIMIT_MILLIS * 1_000_000;
            while (thread.isAlive() && thread.getState() != Thread.State.WAITING
                    && thread.getState() != Thread.State.BLOCKED) {
                if (System.nanoTime() > until) {
                    broken("a call neither blocked nor ended");
                    break;
                }
                Thread.yield();
            }
            return this;
        }

        boolean ended() throws InterruptedException {
            thread.join(LIMIT_MILLIS);
            return !thread.isAlive();
        }
    }

    interface Call {
        int run() throws Exception;
    }

    static Task call(Operation operation, SSLSocket socket) {
        return new Task(() -> {
            operation.on(socket);
            return 0;
        });
    }

    static void release(Wire wire) {
        synchronized (wire) {
            wire.gateShut = false;
            wire.holdInput = false;
            wire.holdShut = false;
            wire.holdClose = false;
            wire.gateAfter = 0;
            wire.notifyAll();
        }
    }

    /** A case on a socket with no handshake yet; `older` has it report a protocol before TLS 1.3. */
    static int directed(String name, boolean autoClose, Case body) {
        return directed(name, autoClose, false, body);
    }

    static int directed(String name, boolean autoClose, boolean older, Case body) {
        String failed = judged(autoClose, older, body);
        System.out.println(name + ": " + (failed == null ? "ok" : failed));
        return failed == null ? 0 : 1;
    }

    /** As `directed`, and returns what was violated, or null. */
    static String judged(boolean autoClose, boolean older, Case body) {
        violation = null;
        begin(0, 0);
        if (older) {
            // F_VERSION
            plan(21, 1, 1);
        }
        Wire wire = new Wire(new Random(0), false, false);
        try {
            SSLSocket socket = layered(wire, "host.example", autoClose);
            try {
                body.run(socket, wire);
            } finally {
                release(wire);
                wire.repeated = null;
                socket.close();
            }
        } catch (Throwable unexpected) {
            broken("unexpected " + unexpected);
        }
        if (value(LIVE) != 0) {
            broken("handles left");
        }
        return violation;
    }

    /**
     * The library has finished and the handshake's last output is under way when another thread
     * shuts the output of a socket whose transport stays open.
     */
    static int abandonedAtLastSend() {
        return directed("a handshake abandoned at its last send", false, (socket, wire) -> {
            wire.gateAfter = 2;
            Task handshake = call(SSLSocket::startHandshake, socket).blocked();
            expect(value(HANDSHAKES) == 1 && handshake.thread.isAlive(), "not at the last send");
            // SSL_shutdown would fail, were it called.
            plan(SHUTDOWN_EX, 1, /* W_SSL */ 1);
            Task shut = call(SSLSocket::shutdownOutput, socket);
            expect(shut.ended() && shut.thrown == null, "shutdownOutput waited or threw " + shut.thrown);
            long flushes = wire.asked[T_FLUSH];
            release(wire);
            expect(handshake.ended(), "the handshake never ended");
            expect(handshake.thrown instanceof SSLHandshakeException, "the handshake: " + handshake.thrown);
            expect(handshake.thrown == null || handshake.thrown.getSuppressed().length == 0,
                    "the close of the failed handshake failed");
            // The write that was under way, after the ClientHello, is the last there is.
            expect(wire.asked[T_WRITE] == 2 && wire.asked[T_FLUSH] == flushes,
                    wire.asked[T_WRITE] + " writes, " + (wire.asked[T_FLUSH] - flushes) + " flushes after");
            expect(!wire.ourClose && wire.alerts == 0 && wire.ourData == 0, "something was said over TLS");
            expect(socket.isClosed() && !socket.getSession().isValid(), "the socket is open");
            expect(!wire.closed && !wire.outShut && wire.halfCloses == 0, "the transport was touched");
        });
    }

    /** Abandoned while it waits for the peer, the handshake takes no further step of the library's. */
    static int abandonedWhileWaiting() {
        return directed("a handshake abandoned while it waits for the peer", false, (socket, wire) -> {
            wire.holdInput = true;
            Task handshake = call(SSLSocket::startHandshake, socket).blocked();
            Task shut = call(SSLSocket::shutdownOutput, socket);
            expect(shut.ended() && shut.thrown == null, "shutdownOutput waited or threw " + shut.thrown);
            long steps = value(IO_CALLS), carried = wire.carried;
            release(wire);
            expect(handshake.ended(), "the handshake never ended");
            expect(handshake.thrown instanceof SSLHandshakeException, "the handshake: " + handshake.thrown);
            expect(value(IO_CALLS) == steps, "the library was asked to go on");
            expect(wire.carried == carried && wire.alerts == 0 && !wire.ourClose, "bytes after abandoning");
            expect(socket.isClosed() && !wire.closed && !wire.outShut, "socket and transport");
        });
    }

    static int noAlertAfterHalfClose() {
        return directed("a failure after a half close sends no alert", true, (socket, wire) -> {
            socket.startHandshake();
            socket.shutdownOutput();
            long carried = wire.carried;
            plan(READ_EX, 1, ALERT);
            try {
                socket.getInputStream().read();
                broken("no failure");
            } catch (SSLException expected) {
            }
            expect(wire.alerts == 0 && wire.carried == carried, "bytes after the half close");
        });
    }

    /** A writer in its implicit first handshake holds the write lock until the peer answers. */
    static int shutBesideFirstWrite() {
        return directed("shutdownOutput beside a write that is making the handshake", true, (socket, wire) -> {
            var out = socket.getOutputStream();
            wire.holdInput = true;
            Task writer = new Task(() -> {
                out.write(ourByte(0));
                return 0;
            }).blocked();
            Task first = call(SSLSocket::shutdownOutput, socket);
            expect(first.ended() && first.thrown == null, "shutdownOutput waited or threw " + first.thrown);
            Task second = call(SSLSocket::shutdownOutput, socket);
            expect(second.ended() && second.thrown == null, "asked again, it waited or threw " + second.thrown);
            expect(writer.thread.isAlive(), "the writer did not wait for the peer");
            expect(wire.halfCloses == 1, wire.halfCloses + " half closes");
            release(wire);
            expect(writer.ended(), "the write never ended");
            expect(writer.thrown instanceof SSLHandshakeException, "the write: " + writer.thrown);
            expect(wire.ourData == 0 && !wire.ourClose && socket.isClosed(), "after the abandoned write");
        });
    }

    static int shutWhereConnectedCloses() {
        return directed("shutdownOutput whose transport closes the socket when asked", true, (socket, wire) -> {
            wire.onConnected = () -> {
                try {
                    socket.close();
                } catch (IOException failed) {
                    broken("close: " + failed);
                }
            };
            try {
                socket.shutdownOutput();
                broken("no failure");
            } catch (SocketException expected) {
            }
        });
    }

    /** Under a protocol before TLS 1.3 the output can be shut while a writer still holds its lock. */
    static int shutAcrossClose() {
        return directed("shutdownOutput that waits for a writer across a close", true, true, (socket, wire) -> {
            socket.startHandshake();
            var out = socket.getOutputStream();
            wire.gateShut = true;
            Task writer = new Task(() -> {
                out.write(ourByte(0));
                return 0;
            }).blocked();
            plan(READ_EX, 1, /* W_ZERO */ 3);
            expect(socket.getInputStream().read() == -1, "no end");
            Task shut = call(SSLSocket::shutdownOutput, socket).blocked();
            expect(shut.thread.isAlive(), "it did not wait for the writer");
            socket.close();
            release(wire);
            expect(writer.ended() && shut.ended(), "a call never ended");
            expect(shut.thrown instanceof SocketException, "shutdownOutput: " + shut.thrown);
        });
    }

    /** The end is there when a writer that waited for the handshake comes to its first record. */
    static int endBeforeFirstRecord() {
        return directed("the peer's end before a waiting writer's first record", true, true, (socket, wire) -> {
            var in = socket.getInputStream();
            var out = socket.getOutputStream();
            wire.holdInput = true;
            Task reader = new Task(in::read).blocked();
            Task writer = new Task(() -> {
                out.write(new byte[] {ourByte(0)});
                return 0;
            }).blocked();
            // The close_notify arrives with the peer's flight. A planned answer of the library's
            // cannot give it here: there is one plan, and the version's is still to be used.
            synchronized (wire) {
                wire.flightsOwed--;
                wire.answered = true;
                wire.queue('H', 4);
                wire.queue('C', 0);
                wire.peerClosed = true;
            }
            release(wire);
            expect(reader.ended() && writer.ended(), "a call never ended");
            expect(reader.result == -1, "the read gave " + reader.result + " " + reader.thrown);
            expect(writer.thrown instanceof SocketException, "the write: " + writer.thrown);
            expect(wire.ourData == 0, wire.ourData + " bytes sent after the end");
            expect(wire.ourClose && wire.outShut, "the end was not answered");
        });
    }

    /** A write waits for input inside a record, and the end is met there: the record is finished. */
    static int endInsideRecord() {
        return directed("the peer's end while a write waits for input", true, true, (socket, wire) -> {
            socket.startHandshake();
            var out = socket.getOutputStream();
            byte[] data = new byte[40_000];
            for (int i = 0; i < data.length; i++) {
                data[i] = ourByte(i);
            }
            wire.holdInput = true;
            plan(WRITE_EX, 1, WANT_READ);
            Task writer = new Task(() -> {
                out.write(data);
                return 0;
            }).blocked();
            plan(READ_EX, 1, /* W_ZERO */ 3);
            Task reader = new Task(socket.getInputStream()::read);
            expect(reader.ended() && reader.result == -1, "the read: " + reader.result + " " + reader.thrown);
            expect(writer.thread.isAlive() && wire.ourData == 0, "the write did not wait");
            release(wire);
            expect(writer.ended(), "the write never ended");
            expect(writer.thrown instanceof SocketException, "the write: " + writer.thrown);
            // One whole record, the one that had been started.
            expect(wire.ourData == 16384, wire.ourData + " bytes sent");
            expect(wire.ourClose && wire.outShut, "the end was not answered");
        });
    }

    /** The failure of the close that follows a failed handshake travels with the first. */
    static int closeFailsAfterHandshake() {
        return directed("a transport whose close fails after a failed handshake", true, (socket, wire) -> {
            plan(CONNECT, 1, /* W_SSL */ 1);
            wire.planned = T_CLOSE;
            wire.plannedOrdinal = 1;
            try {
                socket.startHandshake();
                broken("no failure");
            } catch (SSLHandshakeException expected) {
                Throwable[] also = expected.getSuppressed();
                expect(also.length == 1 && also[0] instanceof IOException, also.length + " suppressed");
            }
            socket.close();
            expect(wire.asked[T_CLOSE] == 1 && !wire.closed, "the next close asked the transport again");
        });
    }

    static int closeThrowsTheSame() {
        return directed("a transport that throws one exception twice", true, (socket, wire) -> {
            IOException same = new IOException("scripted");
            wire.repeated = same;
            try {
                socket.startHandshake();
                broken("no failure");
            } catch (IOException thrown) {
                expect(thrown == same, "threw " + thrown);
            }
            expect(wire.repeated == null, "the transport was not closed");
        });
    }

    /** getSession closes after a read limit and reports nothing, whatever that close throws. */
    static int sessionCloseThrowsTheLimit() {
        return directed("getSession over a transport that throws its limit twice", true, (socket, wire) -> {
            wire.repeated = new SocketTimeoutException("scripted");
            SSLSession session = socket.getSession();
            expect(session != null && !session.isValid(), "getSession gave " + session);
            expect(wire.repeated == null, "the transport was not closed");
        });
    }

    static int sessionCloseThrowsUnchecked() {
        return directed("getSession over a transport whose close throws unchecked", true, (socket, wire) -> {
            wire.timeoutNext = true;
            wire.planned = T_CLOSE;
            wire.plannedKind = 2;
            wire.plannedOrdinal = 1;
            SSLSession session = socket.getSession();
            expect(session != null && !session.isValid(), "getSession gave " + session);
            expect(wire.timeouts == 1 && wire.asked[T_CLOSE] == 1, "no read limit, or no close");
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
                // A failed connection is sent no close_notify, so the close adds no failure.
                expect(expected.getSuppressed().length == 0,
                        "suppressed " + java.util.Arrays.toString(expected.getSuppressed()));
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

    // ---- a socket in server mode ----

    static boolean refuses(Case step, SSLSocket socket, Wire wire) {
        try {
            step.run(socket, wire);
            return false;
        } catch (IOException expected) {
            return true;
        } catch (Exception other) {
            throw new AssertionError(other);
        }
    }

    /**
     * A socket in server mode, over a library that says it accepted, or that cannot make what the
     * server's side needs. It gets a process of its own: a context is made once.
     */
    static int serving(String failing) throws IOException {
        violation = null;
        begin(0, 0);
        // The second call of each kind is the server's: the socket made a client's engine first.
        int fails = switch (failing) {
            case "SSL_CTX_new" -> 0;
            case "SSL_new" -> 4;
            case "BIO_new_bio_pair" -> 9;
            case "SSL_accept" -> -1;
            default -> throw new IllegalArgumentException(failing);
        };
        if (fails >= 0) {
            plan(fails, 2, 1);
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            Wire wire = new Wire(new Random(0), false, false);
            SSLSocket socket = layered(wire, "host.example", true);
            socket.setUseClientMode(false);
            expect(refuses((s, w) -> s.startHandshake(), socket, wire), "a peer was accepted");
            expect(refuses((s, w) -> s.getOutputStream().write(1), socket, wire), "a write went on");
            expect(refuses((s, w) -> s.getInputStream().read(), socket, wire), "a read went on");
            expect(socket.getSession().getCipherSuite().equals("SSL_NULL_WITH_NULL_NULL"),
                    "a session");
            expect(wire.carried == 0, wire.carried + " bytes were sent");
            socket.close();
            expect(value(LIVE) == 0, value(LIVE) + " handles left");
        }
        expect(fails < 0 || value(PLAN_HIT) != 0, "the planned failure did not happen");
        // A context that could not be made is not asked for again.
        expect(fails != 0 || count(0) == 2, count(0) + " contexts asked for");
        expect(value(CONTEXTS) == (fails == 0 ? 1 : 2), value(CONTEXTS) + " contexts");
        Wire wire = new Wire(new Random(0), false, false);
        try (SSLSocket client = layered(wire, "host.example", true)) {
            client.startHandshake();
            client.getOutputStream().write(ourByte(0));
        } catch (IOException broke) {
            broken("a client's socket afterwards: " + broke);
        }
        expect(value(LIVE) == 0, "handles left by the client");
        System.out.println("serving with " + failing + ": " + (violation == null ? "ok" : violation));
        return violation == null ? 0 : 1;
    }

    public static void main(String[] args) throws IOException {
        String mode = args.length == 0 ? "fixed" : args[0];
        if (mode.equals("serving")) {
            System.exit(serving(args[1]));
        }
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

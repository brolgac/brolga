import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;
import javax.net.ssl.*;

/**
 * Seeded plans over one TLS socket. The client tells the peer each of its steps over a plain
 * control connection, so the order of the two sides is the plan's. Standard output has one line a
 * seed, which both runtimes must print alike. In a survey, "observe" lines on standard error say
 * which of the allowed results a run got.
 */
public class TlsSequences {
    static final String[] FAMILIES = {
        "ordered", "mid-data-limit", "close-readers", "close-handshake", "close-writers",
        "peer-ends-first", "read-beside-write", "two-readers", "two-writers", "two-closes",
        "shutout-beside-write", "shutout-beside-close", "shutin-beside-read", "shutin-beside-close",
        "two-handshakes", "peer-drops", "handshake-fails", "after-close", "connect-limit",
        "available",
    };
    static final int[] SIZES = {0, 1, 2, 16383, 16384, 16385, 65537};
    static final int CHUNK = 16384;
    static final int CHUNKS = 128;
    /** Chunks of a writer that shutdownOutput has to interrupt: 64 MiB, which the peer keeps. */
    static final int LASTING = 4096;
    /**
     * A time limit that only a hang reaches, also under GC stress and ASan with six jobs.
     * {@code TLS_PATIENCE} shortens it for a run that expects hangs.
     */
    static final int PATIENCE = Integer.parseInt(Objects.requireNonNullElse(System.getenv("TLS_PATIENCE"), "60000"));
    static final int PAUSE = 20;
    /**
     * The size asked of the buffers that a writer is to fill. Loopback's segments are near 64 KiB,
     * and a buffer not much larger than one makes TCP wait out its timers.
     */
    static final int BUFFER = 262144;
    static final boolean SURVEY = System.getenv("TLS_SURVEY") != null;

    /** Set for the JVM's run alone, which is allowed one result that ours is not: see atClose. */
    static final boolean ORACLE = Boolean.getBoolean("tls.oracle");

    static void check(boolean yes, String why) {
        if (!yes) throw new AssertionError(why);
    }

    static String kind(Throwable e) {
        if (e instanceof SocketTimeoutException) return "timeout";
        if (e instanceof SocketException) return "SocketException";
        if (e instanceof SSLException) return "SSLException";
        if (e instanceof IOException) return "IOException";
        return e.toString();
    }

    interface Op {
        String run() throws Exception;
    }

    static String attempt(Op op) {
        try {
            return op.run();
        } catch (Throwable e) {
            if (System.getenv("TLS_TRACE") != null) System.err.println("trace " + e);
            return kind(e);
        }
    }

    static final class Call {
        volatile boolean begun;
        volatile String result;
        Thread thread;
    }

    /** How often a call that a plan wanted to find under way had begun, by kind of call. */
    static final Map<String, int[]> TALLY = new TreeMap<>();

    static final class Plan implements Closeable {
        final long seed;
        final Random random;
        final String family;
        final String protocol;
        int size;
        final int turns;
        final int threads;
        final int drop;
        final Socket control;
        final InputStream ci;
        final OutputStream co;
        final StringBuilder line = new StringBuilder();
        final List<Thread> workers = Collections.synchronizedList(new ArrayList<>());
        volatile SSLSocket socket;
        Socket raw;
        int port;
        boolean autoClose = true;
        int sent;

        Plan(long seed, int drop, int size, int turns, int threads) throws IOException {
            this.seed = seed;
            this.drop = drop;
            random = new Random(seed * 0x9e3779b97f4a7c15L);
            family = FAMILIES[Math.floorMod(seed, FAMILIES.length)];
            protocol = random.nextBoolean() ? "TLSv1.3" : "TLSv1.2";
            int chosenSize = SIZES[random.nextInt(SIZES.length)];
            int chosenTurns = 1 + random.nextInt(4);
            int chosenThreads = 1 + random.nextInt(4);
            this.size = size < 0 ? chosenSize : size;
            this.turns = turns < 0 ? chosenTurns : turns;
            this.threads = threads < 0 ? chosenThreads : threads;
            control = new Socket("127.0.0.1", Integer.parseInt(System.getenv("TLS_CONTROL_PORT")));
            control.setSoTimeout(PATIENCE);
            control.setTcpNoDelay(true);
            ci = control.getInputStream();
            co = control.getOutputStream();
            if (System.getenv("TLS_TRACE") != null)
                System.err.println("plan " + seed + " " + family + " " + protocol + " size " + this.size
                        + " turns " + this.turns + " threads " + this.threads + " dropped-mask " + drop);
        }

        // ---- the peer

        void tell(String command) throws IOException {
            co.write((command + "\n").getBytes(StandardCharsets.US_ASCII));
            co.flush();
        }

        String reply() throws IOException {
            var text = new StringBuilder();
            for (int b; (b = ci.read()) != '\n';) {
                if (b < 0) throw new EOFException("control ended: " + text);
                text.append((char) b);
            }
            var reply = text.toString();
            check(!reply.startsWith("broken") && !reply.startsWith("peer-error"), "peer: " + reply);
            return reply;
        }

        String[] reply(String word) throws IOException {
            var fields = reply().split(" ");
            check(fields[0].equals(word), "peer said " + String.join(" ", fields) + ", not " + word);
            return fields;
        }

        String[] ask(String command, String word) throws IOException {
            tell(command);
            return reply(word);
        }

        /** The peer reads to the end of the client's stream: its count and how it ended. */
        String[] drain() throws IOException {
            return ask("drain", "end");
        }

        /**
         * Closes an idle socket after the peer has sent its close_notify, for which a JVM's close
         * can wait up to the read's time limit. Returns what the peer read to its end.
         */
        String[] finish(SSLSocket s) throws IOException {
            ask("bye", "notified");
            s.close();
            return reply("end");
        }

        /** Listens; {@code buffer} of 0 leaves the peer's receive buffer alone. */
        void listen(int buffer) throws IOException {
            port = Integer.parseInt(ask("listen " + protocol + " " + buffer, "port")[1]);
        }

        // ---- the socket

        SSLSocket open(boolean mayKeepTransport) throws IOException {
            var factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            autoClose = !mayKeepTransport || random.nextBoolean();
            var address = InetAddress.getByName("127.0.0.1");
            SSLSocket s;
            switch (random.nextInt(5)) {
                case 0 -> s = (SSLSocket) factory.createSocket("127.0.0.1", port);
                case 1 -> s = (SSLSocket) factory.createSocket(address, port);
                case 2 -> {
                    raw = new Socket("127.0.0.1", port);
                    s = (SSLSocket) factory.createSocket(raw, "127.0.0.1", port, autoClose);
                }
                default -> {
                    s = (SSLSocket) factory.createSocket();
                    if (random.nextBoolean()) s.connect(new InetSocketAddress("127.0.0.1", port), PATIENCE);
                    else s.connect(new InetSocketAddress("127.0.0.1", port));
                }
            }
            if (raw == null) autoClose = true;
            socket = s;
            s.setTcpNoDelay(true);
            s.setSoTimeout(PATIENCE);
            return s;
        }

        /** An open socket whose handshake is done on both sides. */
        SSLSocket shaken(boolean mayKeepTransport) throws IOException {
            var s = open(mayKeepTransport);
            tell("shake");
            if (random.nextBoolean()) s.startHandshake();
            else check(s.getSession().isValid(), "implicit handshake");
            check(s.getSession().getProtocol().equals(protocol), "protocol");
            reply("shaken");
            return s;
        }

        SSLSocket ready(int buffer, boolean mayKeepTransport) throws IOException {
            listen(buffer);
            return shaken(mayKeepTransport);
        }

        // ---- threads

        Call start(String name, Op op) {
            var call = new Call();
            call.thread = Thread.ofVirtual().name(name + "-" + seed).unstarted(() -> {
                call.begun = true;
                call.result = attempt(op);
            });
            workers.add(call.thread);
            call.thread.start();
            return call;
        }

        String join(Call call) throws InterruptedException {
            call.thread.join();
            check(call.result != null, call.thread.getName() + " ended without a result");
            return call.result;
        }

        /**
         * A pause in which calls get under way, then a wait until each has ended or its thread is
         * waiting, and the count of those that had begun and not ended. A JVM's read that starts
         * after a close returns -1, so a pause alone would let a loaded machine choose the result.
         */
        void underWay(String what, Call... calls) throws InterruptedException {
            Thread.sleep(PAUSE);
            for (var call : calls) {
                long until = System.nanoTime() + PATIENCE * 1_000_000L;
                while (call.thread.isAlive() && !(call.begun && waiting(call.thread))) {
                    check(System.nanoTime() < until, call.thread.getName() + " never waited");
                    Thread.sleep(1);
                }
            }
            var count = TALLY.computeIfAbsent(what, key -> new int[2]);
            for (var call : calls) {
                count[0]++;
                if (call.begun && call.thread.isAlive()) count[1]++;
            }
        }

        static boolean waiting(Thread thread) {
            var state = thread.getState();
            return state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING;
        }

        /**
         * Waits until the writes of {@code done} have stood still: the peer is not reading, so the
         * buffers are full. A pause on a loaded machine can end early, so no result rests on it.
         */
        void full(AtomicInteger done, Call... writers) throws InterruptedException {
            int last = -1;
            for (int still = 0; still < 3;) {
                Thread.sleep(PAUSE);
                int now = done.get();
                still = now == last && now > 0 ? still + 1 : 0;
                last = now;
                boolean running = false;
                for (var writer : writers) running |= writer.thread.isAlive();
                if (!running) break;
            }
            underWay("write", writers);
        }

        /** Writes chunks of zeros, counting each that returned. */
        Call writer(OutputStream out, AtomicInteger done, int chunks) {
            return start("writer", () -> {
                var bytes = new byte[CHUNK + 6];
                for (int i = 0; i < chunks; i++) {
                    out.write(bytes, i % 7, CHUNK);
                    done.incrementAndGet();
                }
                return "all";
            });
        }

        // ---- results

        void say(Object... words) {
            for (var word : words) line.append(' ').append(word);
        }

        /** A result that the schedule may choose: it has to be one the JVM was seen to give. */
        void allow(String what, String got, String... allowed) {
            if (SURVEY) System.err.println("observe " + family + " " + what + " " + got);
            check(SURVEY || Arrays.asList(allowed).contains(got), family + ": " + what + " gave " + got);
        }

        /**
         * A read's result at a local close. A loaded machine's JVM has returned -1 here, also from
         * a thread that was waiting; this library never has, and is not allowed to.
         */
        void atClose(String got) {
            if (ORACLE) allow("read", got, "SocketException", "SSLException", "returned -1");
            else allow("read", got, "SocketException", "SSLException");
        }

        @Override
        public void close() throws IOException {
            try {
                var s = socket;
                if (s != null) {
                    // Wakes every worker; a blocked writer is not waited for.
                    if (!s.isClosed()) {
                        attempt(() -> {
                            s.setSoLinger(true, 0);
                            return "";
                        });
                    }
                    attempt(() -> {
                        s.close();
                        return "";
                    });
                }
                if (raw != null) raw.close();
            } finally {
                try {
                    for (var worker : List.copyOf(workers)) worker.join();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                } finally {
                    control.close();
                }
            }
        }
    }

    // ---- bytes

    static byte payload(int i) {
        return (byte) (i * 17 + 11 + (i >>> 8) * 31 + (i >>> 14) * 7);
    }

    static byte[] payload(int from, int count) {
        var bytes = new byte[count];
        for (int i = 0; i < count; i++) bytes[i] = payload(from + i);
        return bytes;
    }

    static long crc(byte[] bytes, int offset, int count) {
        var crc = new CRC32();
        crc.update(bytes, offset, count);
        return crc.getValue();
    }

    /** Fills {@code into[offset..offset+count]}, mixing the three forms of read. */
    static void readFully(Plan p, InputStream in, byte[] into, int offset, int count) throws IOException {
        for (int got = 0; got < count;) {
            int n;
            switch (p.random.nextInt(8)) {
                case 0 -> {
                    int b = in.read();
                    check(b >= 0, "early single-byte eof");
                    into[offset + got] = (byte) b;
                    n = 1;
                }
                default -> n = in.read(into, offset + got,
                        1 + p.random.nextInt(Math.min(count - got, CHUNK + 1)));
            }
            check(n > 0, "early eof");
            got += n;
        }
    }

    /** Asks the peer for {@code count} more bytes of its stream, reads them and checks them. */
    static void receive(Plan p, InputStream in, int count) throws IOException {
        p.ask("send " + count, "sent");
        expect(p, in, count);
    }

    static void expect(Plan p, InputStream in, int count) throws IOException {
        int pad = p.random.nextInt(9);
        var into = new byte[pad + count + 3];
        readFully(p, in, into, pad, count);
        for (int i = 0; i < pad; i++) check(into[i] == 0, "bytes before the offset changed");
        for (int i = 0; i < 3; i++) check(into[pad + count + i] == 0, "bytes after the length changed");
        check(Arrays.equals(Arrays.copyOfRange(into, pad, pad + count), payload(p.sent, count)),
                "bytes read at " + p.sent);
        p.sent += count;
    }

    /** What a write sends: the bytes at an offset of a larger array. */
    static void send(Plan p, OutputStream out, ByteArrayOutputStream record, byte[] bytes) throws IOException {
        int pad = p.random.nextInt(9);
        var from = new byte[pad + bytes.length + 2];
        Arrays.fill(from, (byte) 0x5a);
        System.arraycopy(bytes, 0, from, pad, bytes.length);
        out.write(from, pad, bytes.length);
        record.write(bytes, 0, bytes.length);
    }

    /** The peer got exactly {@code record} from the client so far. */
    static void received(String[] reply, ByteArrayOutputStream record) {
        var bytes = record.toByteArray();
        check(Integer.parseInt(reply[1]) == bytes.length && Long.parseLong(reply[2]) == crc(bytes, 0, bytes.length),
                "peer got " + reply[1] + " bytes, not the " + bytes.length + " written");
    }

    static String state(SSLSocket s) {
        return s.isClosed() + "/" + s.isInputShutdown() + "/" + s.isOutputShutdown();
    }

    // ---- families

    static void ordered(Plan p) throws Exception {
        p.listen(0);
        var s = p.open(true);
        var record = new ByteArrayOutputStream();
        int starter = p.random.nextInt(5);
        if (starter == 4) {
            shutBeforeHandshake(p, s);
            return;
        }
        p.tell("shake");
        switch (starter) {
            case 0 -> s.startHandshake();
            case 1 -> check(s.getSession().isValid(), "implicit handshake");
            case 2 -> {
                p.tell("send 1");
                expect(p, s.getInputStream(), 1);
            }
            default -> send(p, s.getOutputStream(), record, payload(0, 1 + p.random.nextInt(9)));
        }
        p.reply("shaken");
        if (starter == 2) p.reply("sent");
        check(s.getSession().getProtocol().equals(p.protocol), "protocol");
        var in = s.getInputStream();
        var out = s.getOutputStream();
        check(state(s).equals("false/false/false"), "state after handshake " + state(s));
        check(in.read(new byte[1], 1, 0) == 0, "zero read");
        for (int turn = 0; turn < p.turns; turn++) {
            receive(p, in, p.size);
            if ((p.drop & (1 << turn)) == 0) {
                var bytes = payload(turn * 7, p.size);
                p.tell("recv " + (record.size() + bytes.length));
                out.write(bytes, 0, 0);
                send(p, out, record, bytes);
                out.flush();
                received(p.reply("got"), record);
            }
        }
        // 0: output first; 1: the peer ends first; 2: input is shut before the peer's end.
        int order = p.random.nextInt(3);
        // Under TLS 1.2 the peer's close_notify ends the output too.
        boolean outputOpen = order != 1 || p.protocol.equals("TLSv1.3");
        if (order == 1) {
            p.ask("notify", "notified");
            check(in.read() == -1 && in.available() == 0, "peer end");
            s.shutdownInput();
            check(s.isInputShutdown() && !s.isClosed(), "input state " + state(s));
            check(in.read() == -1 && in.available() == 0, "read after shutdownInput");
        } else if (order == 2) {
            // The rest of this record stays in the client, decrypted and unread.
            p.ask("send " + (2 + p.random.nextInt(1000)), "sent");
            check(in.read() == (payload(p.sent) & 255), "first byte of a record");
            p.sent++;
            var refused = attempt(() -> {
                s.shutdownInput();
                return "returned";
            });
            p.say("early", refused);
            check(in.read() == -1 && in.available() == 0, "read after shutdownInput");
        }
        if (outputOpen && order != 0) {
            var last = payload(3, 1 + p.random.nextInt(2000));
            p.tell("recv " + (record.size() + last.length));
            send(p, out, record, last);
            out.flush();
            received(p.reply("got"), record);
        }
        p.say("state", state(s));
        s.shutdownOutput();
        check(s.isOutputShutdown() && !s.isClosed(), "output state " + state(s));
        p.say("write-after", attempt(() -> {
            out.write(1);
            return "returned";
        }));
        var end = p.drain();
        received(new String[] {end[0], end[1], end[2]}, record);
        p.say("peer", end[3]);
        if (order == 0) {
            if (p.random.nextBoolean()) receive(p, in, p.size);
            p.ask("notify", "notified");
            check(in.read() == -1, "peer end");
            s.shutdownInput();
            check(s.isInputShutdown() && in.available() == 0 && in.read() == -1, "input state");
        }
        p.say("state", state(s));
        s.close();
        check(s.isClosed(), "closed");
        if (p.raw != null) check(p.raw.isClosed() == p.autoClose, "layered transport ownership");
        s.close();
        p.say(starter, order, "sent", p.sent, "received", record.size());
    }

    /** The output is shut before there is a handshake: none is made, and nothing is sent. */
    static void shutBeforeHandshake(Plan p, SSLSocket s) throws Exception {
        var in = s.getInputStream();
        var out = s.getOutputStream();
        s.shutdownOutput();
        p.say("early", state(s));
        if (p.raw != null) p.say("transport", p.raw.isOutputShutdown());
        String[] names = {"shutdownOutput", "write-none", "flush", "available", "getSession", "startHandshake",
            "read", "write", "getOutputStream", "getInputStream", "shutdownInput"};
        Op[] calls = {
            () -> { s.shutdownOutput(); return "returned"; },
            () -> { out.write(new byte[1], 1, 0); return "returned"; },
            () -> { out.flush(); return "returned"; },
            () -> "" + in.available(),
            () -> s.getSession().isValid() ? "valid" : "invalid",
            () -> { s.startHandshake(); return "returned"; },
            () -> "" + in.read(),
            () -> { out.write(1); return "returned"; },
            () -> { s.getOutputStream(); return "returned"; },
            () -> { s.getInputStream(); return "returned"; },
            () -> { s.shutdownInput(); return "returned"; },
        };
        for (int i = 0; i < calls.length; i++) p.say(names[i] + "=" + attempt(calls[i]));
        p.say("state", state(s));
        // With autoClose the peer sees the end of the stream before close().
        if (!p.autoClose) {
            s.close();
            // A layered socket with autoClose false leaves its transport open.
            p.raw.close();
        }
        var end = p.ask("raw-end", "ended");
        check(end[1].equals("0"), "sent without a handshake: " + end[1]);
        s.close();
    }

    /** A read's time limit runs out with a part of a record, or some records, there. */
    static void midDataLimit(Plan p) throws Exception {
        var s = p.ready(0, true);
        var in = s.getInputStream();
        int first = p.random.nextBoolean() ? p.size : 0;
        if (first > 0) receive(p, in, first);
        int rest = 2 + p.random.nextInt(30000);
        p.ask("cut " + rest, "cut");
        s.setSoTimeout(5 + p.random.nextInt(30));
        var partial = new byte[1];
        String limited = attempt(() -> "read " + in.read(partial));
        check(limited.equals("timeout"), "mid-record: " + limited);
        p.say("available", in.available() == 0 ? "none" : "some", limited);
        s.setSoTimeout(PATIENCE);
        check(s.getSoTimeout() == PATIENCE, "time limit reset");
        p.ask("rest", "sent");
        expect(p, in, rest);
        s.setSoTimeout(0);
        check(s.getSoTimeout() == 0, "no time limit");
        receive(p, in, 1 + p.random.nextInt(100));
        p.finish(s);
        p.say("sent", p.sent);
    }

    static void closeReaders(Plan p) throws Exception {
        var s = p.ready(0, false);
        var in = s.getInputStream();
        var readers = new Call[p.threads];
        for (int i = 0; i < p.threads; i++) {
            int form = p.random.nextInt(3);
            readers[i] = p.start("reader", () -> {
                var bytes = new byte[100];
                return "returned " + switch (form) {
                    case 0 -> in.read();
                    case 1 -> in.read(bytes);
                    default -> in.read(bytes, 7, 50);
                };
            });
        }
        p.underWay("read", readers);
        s.close();
        for (var reader : readers) p.atClose(p.join(reader));
        check(s.isClosed(), "closed");
        var end = p.drain();
        check(end[1].equals("0"), "a reader sent data: " + end[1]);
        p.say("closed", p.threads);
    }

    static void closeHandshake(Plan p) throws Exception {
        p.listen(0);
        var s = p.open(false);
        p.tell("hello");
        int starter = p.random.nextInt(4);
        String[] names = {"startHandshake", "getSession", "read", "write"};
        var call = p.start("handshake", () -> switch (starter) {
            case 0 -> {
                s.startHandshake();
                yield "returned";
            }
            case 1 -> s.getSession().isValid() ? "valid" : "invalid";
            case 2 -> "returned " + s.getInputStream().read();
            default -> {
                s.getOutputStream().write(1);
                yield "returned";
            }
        });
        p.reply("hello");
        p.underWay("handshake", call);
        s.close();
        var got = p.join(call);
        switch (starter) {
            case 1 -> p.allow(names[starter], got, "invalid");
            default -> p.allow(names[starter], got, "SocketException", "SSLException");
        }
        check(s.isClosed(), "closed");
        p.ask("raw-end", "ended");
        p.say(names[starter]);
    }

    static void closeWriters(Plan p) throws Exception {
        var s = p.ready(BUFFER, false);
        s.setSendBufferSize(BUFFER);
        s.setSoLinger(true, 0);
        var out = s.getOutputStream();
        var done = new AtomicInteger();
        var writers = new Call[p.threads];
        for (int i = 0; i < p.threads; i++) writers[i] = p.writer(out, done, CHUNKS);
        p.full(done, writers);
        s.close();
        for (var writer : writers) p.allow("write", p.join(writer), "SocketException", "SSLException");
        check(s.isClosed(), "closed");
        var end = p.drain();
        check(Long.parseLong(end[1]) <= (long) p.threads * CHUNKS * CHUNK, "too much data " + end[1]);
        check(Long.parseLong(end[2]) == zeros(Integer.parseInt(end[1])), "data changed on the way");
        p.say("closed", p.threads);
    }

    static long zeros(int count) {
        return crc(new byte[count], 0, count);
    }

    /** The peer's close_notify comes first. */
    static void peerEndsFirst(Plan p) throws Exception {
        var s = p.ready(0, true);
        var in = s.getInputStream();
        var out = s.getOutputStream();
        var record = new ByteArrayOutputStream();
        if (p.random.nextBoolean()) {
            var bytes = payload(1, p.size);
            p.tell("recv " + bytes.length);
            send(p, out, record, bytes);
            received(p.reply("got"), record);
        }
        p.ask("send " + p.size, "sent");
        p.ask("notify", "notified");
        expect(p, in, p.size);
        check(in.read() == -1 && in.available() == 0 && in.read(new byte[3], 1, 2) == -1, "peer end");
        // Not the input's flag: a JVM does not report it the same way every time.
        p.say("closed", s.isClosed(), "output-shut", s.isOutputShutdown());
        if (p.protocol.equals("TLSv1.3")) {
            for (int turn = 0; turn < p.turns; turn++) {
                var bytes = payload(turn, 1 + p.random.nextInt(20000));
                p.tell("recv " + (record.size() + bytes.length));
                send(p, out, record, bytes);
                out.flush();
                received(p.reply("got"), record);
            }
        } else {
            p.say("write=" + attempt(() -> { out.write(1); return "returned"; }),
                    "write-none=" + attempt(() -> { out.write(new byte[1], 0, 0); return "returned"; }),
                    "flush=" + attempt(() -> { out.flush(); return "returned"; }),
                    "getOutputStream=" + attempt(() -> { s.getOutputStream(); return "returned"; }));
        }
        check(in.read() == -1, "peer end, after writes");
        s.shutdownOutput();
        var end = p.drain();
        received(new String[] {end[0], end[1], end[2]}, record);
        s.close();
        p.say("received", record.size(), end[3]);
    }

    static void readBesideWrite(Plan p) throws Exception {
        boolean writerBlocked = p.random.nextBoolean();
        var s = p.ready(writerBlocked ? BUFFER : 0, true);
        var in = s.getInputStream();
        var out = s.getOutputStream();
        int count = 1 + p.random.nextInt(60000);
        var into = new byte[count];
        if (writerBlocked) {
            s.setSendBufferSize(BUFFER);
            var done = new AtomicInteger();
            var writer = p.writer(out, done, CHUNKS);
            p.full(done, writer);
            var reader = p.start("reader", () -> {
                readFully(p, in, into, 0, count);
                return "read";
            });
            p.ask("send " + count, "sent");
            var read = p.join(reader);
            check(read.equals("read"), "reader beside a blocked writer: " + read);
            var got = p.ask("recv " + CHUNKS * CHUNK, "got");
            var wrote = p.join(writer);
            check(wrote.equals("all"), "writer beside a reader: " + wrote);
            check(Long.parseLong(got[2]) == zeros(CHUNKS * CHUNK), "data changed on the way");
        } else {
            var bytes = payload(5, 1 + p.random.nextInt(60000));
            p.tell("recv " + bytes.length);
            var reader = p.start("reader", () -> {
                readFully(p, in, into, 0, count);
                return "read";
            });
            p.underWay("read", reader);
            var writer = p.start("writer", () -> {
                out.write(bytes);
                out.flush();
                return "all";
            });
            var got = p.reply("got");
            var wrote = p.join(writer);
            check(wrote.equals("all"), "writer beside a blocked reader: " + wrote);
            check(Long.parseLong(got[2]) == crc(bytes, 0, bytes.length), "data changed on the way");
            p.ask("send " + count, "sent");
            var read = p.join(reader);
            check(read.equals("read"), "reader beside a writer: " + read);
        }
        check(Arrays.equals(into, payload(0, count)), "bytes read");
        p.finish(s);
        p.say(writerBlocked, count);
    }

    /** Whether {@code all} is an interleaving of the two readers' reads, in their order. */
    static boolean merges(byte[] all, List<byte[]> a, List<byte[]> b) {
        // possible[i]: i reads of the first reader and step - i of the second can be in place.
        // Allocates nothing per step, which under GC stress would take minutes.
        var endA = ends(a);
        var endB = ends(b);
        var possible = new boolean[a.size() + 1];
        possible[0] = true;
        for (int step = 0; step < a.size() + b.size(); step++) {
            for (int i = Math.min(step + 1, a.size()); i >= 0; i--) {
                int j = step - i;
                // Reached by one more read of the second reader, or one more of the first.
                boolean second = j >= 0 && j < b.size() && possible[i] && fits(all, endA[i] + endB[j], b.get(j));
                boolean first = i > 0 && j + 1 >= 0 && j + 1 <= b.size() && possible[i - 1]
                        && fits(all, endA[i - 1] + endB[j + 1], a.get(i - 1));
                possible[i] = first || second;
            }
        }
        return possible[a.size()] && endA[a.size()] + endB[b.size()] == all.length;
    }

    /** ends[n]: the bytes of the first n parts. */
    static int[] ends(List<byte[]> parts) {
        var ends = new int[parts.size() + 1];
        for (int i = 0; i < parts.size(); i++) ends[i + 1] = ends[i] + parts.get(i).length;
        return ends;
    }

    static boolean fits(byte[] all, int at, byte[] part) {
        return at + part.length <= all.length
                && Arrays.equals(all, at, at + part.length, part, 0, part.length);
    }

    static void twoReaders(Plan p) throws Exception {
        var s = p.ready(0, true);
        var in = s.getInputStream();
        var reads = List.of(new ArrayList<byte[]>(), new ArrayList<byte[]>());
        var readers = new Call[2];
        for (int i = 0; i < 2; i++) {
            var mine = reads.get(i);
            int width = 64 + p.random.nextInt(p.random.nextBoolean() ? 100 : 20000);
            readers[i] = p.start("reader", () -> {
                var buffer = new byte[width + 4];
                for (int n; (n = in.read(buffer, 3, width)) >= 0;) {
                    check(n > 0, "empty read");
                    mine.add(Arrays.copyOfRange(buffer, 3, 3 + n));
                }
                return "ended";
            });
        }
        p.underWay("read", readers);
        int total = 0;
        for (int turn = 0; turn < p.turns + 1; turn++) {
            int count = 1 + p.random.nextInt(turn == 0 ? 100 : 30000);
            p.ask("send " + count, "sent");
            total += count;
            if (p.random.nextBoolean()) Thread.sleep(1);
        }
        p.ask("notify", "notified");
        // Once one reader has seen the peer's end, a JVM may refuse the other.
        for (var reader : readers) p.allow("end", p.join(reader), "ended", "SocketException");
        int read = 0;
        for (var list : reads) for (var part : list) read += part.length;
        check(read == total, "two readers got " + read + " of " + total);
        check(merges(payload(0, total), reads.get(0), reads.get(1)), "two readers lost the stream's order");
        s.close();
        p.drain();
        p.say(total);
    }

    static byte[] block(int writer, int index, int length) {
        var bytes = new byte[length];
        for (int i = 0; i < length; i++)
            bytes[i] = (byte) (writer << 7 | (index * 37 + i + (i >>> 7) * 5 + writer * 3) & 127);
        return bytes;
    }

    static void twoWriters(Plan p) throws Exception {
        var s = p.ready(BUFFER, true);
        s.setSendBufferSize(BUFFER);
        var out = s.getOutputStream();
        var blocks = new byte[2][3 + p.turns][];
        int total = 0;
        for (int w = 0; w < 2; w++)
            for (int k = 0; k < blocks[w].length; k++) {
                // Together more than the buffers hold, so that writes wait for the peer.
                blocks[w][k] = block(w, k, (k == 0 ? 200_000 : 1 + p.random.nextInt(40000)));
                total += blocks[w][k].length;
            }
        var writers = new Call[2];
        for (int w = 0; w < 2; w++) {
            var mine = blocks[w];
            writers[w] = p.start("writer", () -> {
                for (var block : mine) out.write(block);
                return "all";
            });
        }
        p.underWay("write", writers);
        p.ask("recv " + total, "got");
        for (var writer : writers) {
            var got = p.join(writer);
            check(got.equals("all"), "one of two writers: " + got);
        }
        int length = Integer.parseInt(p.ask("data", "data")[1]);
        var all = p.ci.readNBytes(length);
        check(length == total && all.length == total, "two writers sent " + total + ", the peer got " + length);
        var next = new int[2];
        boolean whole = true;
        for (int at = 0; whole && at < total;) {
            whole = false;
            for (int w = 0; w < 2 && !whole; w++)
                if (next[w] < blocks[w].length && fits(all, at, blocks[w][next[w]])) {
                    at += blocks[w][next[w]++].length;
                    whole = true;
                }
        }
        p.allow("each-write", whole ? "whole" : "split", "whole");
        for (int w = 0; w < 2; w++) {
            var mine = new ByteArrayOutputStream();
            for (var b : all) if ((b >>> 7 & 1) == w) mine.write(b);
            var expected = new ByteArrayOutputStream();
            for (var block : blocks[w]) expected.write(block, 0, block.length);
            check(Arrays.equals(mine.toByteArray(), expected.toByteArray()), "writer " + w + "'s bytes changed");
        }
        s.shutdownOutput();
        p.ask("bye", "notified");
        var end = p.reply("end");
        check(end[1].equals(Integer.toString(total)), "bytes after the writes");
        s.close();
        p.say("received", total, end[3]);
    }

    static void twoCloses(Plan p) throws Exception {
        int beside = p.random.nextInt(3);
        var s = p.ready(beside == 2 ? BUFFER : 0, false);
        var calls = new ArrayList<Call>();
        if (beside == 1) {
            var in = s.getInputStream();
            var reader = p.start("reader", () -> "returned " + in.read());
            p.underWay("read", reader);
            calls.add(reader);
        } else if (beside == 2) {
            s.setSendBufferSize(BUFFER);
            s.setSoLinger(true, 0);
            var done = new AtomicInteger();
            var writer = p.writer(s.getOutputStream(), done, CHUNKS);
            p.full(done, writer);
            calls.add(writer);
        }
        Op close = () -> {
            s.close();
            return "returned";
        };
        var first = p.start("close", close);
        var second = p.start("close", close);
        for (var call : List.of(first, second)) {
            var got = p.join(call);
            check(got.equals("returned"), "one of two closes: " + got);
        }
        for (var call : calls) {
            if (beside == 1) p.atClose(p.join(call));
            else p.allow("write", p.join(call), "SocketException", "SSLException");
        }
        s.close();
        check(s.isClosed(), "closed");
        p.drain();
        p.say(beside);
    }

    static void shutoutBesideWrite(Plan p) throws Exception {
        var s = p.ready(BUFFER, true);
        s.setSendBufferSize(BUFFER);
        var out = s.getOutputStream();
        // One large write, or small ones that go on long after shutdownOutput has begun.
        boolean one = p.random.nextBoolean();
        var done = new AtomicInteger();
        Call writer;
        if (one) {
            writer = p.start("writer", () -> {
                out.write(new byte[CHUNKS * CHUNK]);
                done.addAndGet(CHUNKS);
                return "all";
            });
            p.underWay("write", writer);
        } else {
            writer = p.writer(out, done, LASTING);
            p.full(done, writer);
        }
        var shut = p.start("shutdownOutput", () -> {
            s.shutdownOutput();
            return "returned";
        });
        p.underWay("shutdownOutput", shut);
        var end = p.drain();
        var wrote = p.join(writer);
        var shutting = p.join(shut);
        p.allow("shutdownOutput", shutting, "returned");
        if (one) p.allow("one-write", wrote, "all");
        // A JVM does not promise that shutdownOutput gets a turn before the writer is done.
        else if (ORACLE) p.allow("writes", wrote, "SocketException", "all");
        else p.allow("writes", wrote, "SocketException");
        int count = Integer.parseInt(end[1]);
        check(Long.parseLong(end[2]) == zeros(count), "data changed on the way");
        if (wrote.equals("all")) check(count == (one ? CHUNKS : LASTING) * CHUNK, "a write returned, the peer got " + count);
        else check(count >= done.get() * CHUNK, "the peer got " + count);
        p.allow("peer", end[3], "notify");
        check(s.isOutputShutdown() && !s.isClosed(), "state " + state(s));
        p.ask("notify", "notified");
        s.close();
        p.say("shut", one);
    }

    static void shutoutBesideClose(Plan p) throws Exception {
        boolean blocked = p.random.nextBoolean();
        var s = p.ready(blocked ? BUFFER : 0, false);
        Call writer = null;
        if (blocked) {
            s.setSendBufferSize(BUFFER);
            s.setSoLinger(true, 0);
            var done = new AtomicInteger();
            writer = p.writer(s.getOutputStream(), done, CHUNKS);
            p.full(done, writer);
        }
        Op shutting = () -> {
            s.shutdownOutput();
            return "returned";
        };
        Op closing = () -> {
            s.close();
            return "returned";
        };
        boolean shutFirst = blocked || p.random.nextBoolean();
        var first = p.start("first", shutFirst ? shutting : closing);
        if (blocked) p.underWay("shutdownOutput", first);
        var second = p.start("second", shutFirst ? closing : shutting);
        var shut = p.join(shutFirst ? first : second);
        var close = p.join(shutFirst ? second : first);
        check(close.equals("returned"), "close beside shutdownOutput: " + close);
        if (blocked) p.allow("blocked-shutdownOutput", shut, "returned", "SocketException");
        else p.allow("idle-shutdownOutput", shut, "returned", "SocketException");
        if (writer != null) p.allow("write", p.join(writer), "SocketException", "SSLException");
        check(s.isClosed(), "closed");
        p.drain();
        p.say(blocked);
    }

    static void shutinBesideRead(Plan p) throws Exception {
        var s = p.ready(0, true);
        var in = s.getInputStream();
        var reader = p.start("reader", () -> "returned " + in.read());
        p.underWay("read", reader);
        var shut = p.start("shutdownInput", () -> {
            s.shutdownInput();
            return "returned";
        });
        p.allow("shutdownInput", p.join(shut), "SSLException");
        // A read that the half close did not end gets this byte.
        p.tell("try-send 1");
        p.allow("read", p.join(reader), "returned -1");
        p.reply("sent");
        p.say("after", attempt(() -> "read " + in.read()), attempt(() -> "available " + in.available()));
        check(s.isInputShutdown() && !s.isClosed() && !s.isOutputShutdown(), "state " + state(s));
        s.close();
        p.drain();
    }

    static void shutinBesideClose(Plan p) throws Exception {
        var s = p.ready(0, false);
        var in = s.getInputStream();
        Call reader = null;
        if (p.random.nextBoolean()) {
            reader = p.start("reader", () -> "returned " + in.read());
            p.underWay("read", reader);
        }
        Op shutting = () -> {
            s.shutdownInput();
            return "returned";
        };
        Op closing = () -> {
            s.close();
            return "returned";
        };
        boolean shutFirst = p.random.nextBoolean();
        var first = p.start("first", shutFirst ? shutting : closing);
        var second = p.start("second", shutFirst ? closing : shutting);
        var shut = p.join(shutFirst ? first : second);
        var close = p.join(shutFirst ? second : first);
        check(close.equals("returned"), "close beside shutdownInput: " + close);
        p.allow("shutdownInput", shut, "SocketException", "SSLException", "returned");
        if (reader != null) p.allow("read", p.join(reader), "returned -1", "SocketException");
        check(s.isClosed(), "closed");
        p.drain();
        p.say(reader != null);
    }

    /** Two calls that start the handshake, or one and a shutdownOutput beside it. */
    static void twoHandshakes(Plan p) throws Exception {
        int then = p.random.nextInt(4);
        p.listen(0);
        var s = p.open(then != 3);
        p.tell("hello");
        var starters = new int[] {p.random.nextInt(3), p.random.nextInt(3)};
        // Under TLS 1.2 a JVM can take a startHandshake that comes second for a renegotiation,
        // which the peer refuses. It stays where the handshake never finishes.
        if (then < 2 && starters[1] == 0 && p.protocol.equals("TLSv1.2")) starters[1] = 1 + p.random.nextInt(2);
        String[] names = {"startHandshake", "getSession", "write"};
        var calls = new Call[then == 3 ? 1 : 2];
        var record = new ByteArrayOutputStream();
        for (int i = 0; i < calls.length; i++) {
            int starter = starters[i];
            calls[i] = p.start("handshake", () -> switch (starter) {
                case 0 -> {
                    s.startHandshake();
                    yield "returned";
                }
                case 1 -> s.getSession().isValid() ? "valid" : "invalid";
                default -> {
                    s.getOutputStream().write(7);
                    yield "returned";
                }
            });
            if (i == 0) p.reply("hello");
            // Both are inside the handshake before it goes on, so that neither is a
            // renegotiation.
            p.underWay("handshake", calls[i]);
        }
        if (then == 3) {
            s.shutdownOutput();
            p.say("shut", state(s));
            p.ask("shake-refused", "refused");
        } else if (then == 2) {
            // The handshake that both wait for fails.
            p.ask("fail " + new String[] {"drop", "reset", "alert"}[p.random.nextInt(3)], "failed");
        } else {
            p.tell("shake");
        }
        for (int i = 0; i < calls.length; i++) {
            var got = p.join(calls[i]);
            p.say(names[starters[i]], got);
            if (then < 2 && starters[i] == 2) record.write(7);
        }
        if (then < 2) {
            p.reply("shaken");
            received(p.ask("recv " + record.size(), "got"), record);
            check(s.getSession().isValid() && !s.isClosed(), "session after two handshakes");
            receive(p, s.getInputStream(), 1 + p.random.nextInt(100));
            // A JVM can take the second call for a second handshake, and then its close waits
            // for the peer's close_notify.
            p.finish(s);
        } else {
            p.say("closed", s.isClosed());
            s.close();
        }
    }

    /** The peer ends the connection without a close_notify. */
    static void peerDrops(Plan p) throws Exception {
        var s = p.ready(0, true);
        var in = s.getInputStream();
        var out = s.getOutputStream();
        boolean reset = p.random.nextBoolean();
        boolean writes = p.random.nextBoolean();
        int count = p.size;
        if (count > 0) receive(p, in, count);
        // With nothing unread on the peer's side, its plain close sends no reset.
        if (writes) {
            p.ask(reset ? "reset" : "drop", "dropped");
            var wrote = attempt(() -> {
                var bytes = new byte[CHUNK];
                for (int i = 0; i < CHUNKS * 4; i++) out.write(bytes);
                return "all";
            });
            p.allow("write", wrote, "SocketException");
        } else {
            // The end may come within a record.
            boolean within = p.random.nextBoolean();
            if (within) p.ask("cut " + (2 + p.random.nextInt(1000)), "cut");
            var reader = p.start("reader", () -> "returned " + in.read());
            p.underWay("read", reader);
            p.ask(reset ? "reset" : "drop", "dropped");
            if (reset) p.allow("reset-read", p.join(reader), "SocketException");
            else p.allow(within ? "cut-read" : "drop-read", p.join(reader), "returned -1", "SSLException");
        }
        s.close();
        check(s.isClosed(), "closed");
        p.say(reset, writes, count);
    }

    /** A handshake that fails: the peer is silent past a read limit, or ends it. */
    static void handshakeFails(Plan p) throws Exception {
        p.listen(0);
        var s = p.open(true);
        p.tell("hello");
        var out = s.getOutputStream();
        String[] ends = {"limit", "drop", "reset", "alert"};
        var end = ends[p.random.nextInt(ends.length)];
        s.setSoTimeout(end.equals("limit") ? 5 + p.random.nextInt(30) : PATIENCE);
        int starter = p.random.nextInt(4);
        String[] names = {"startHandshake", "getSession", "read", "write"};
        var call = p.start("handshake", () -> switch (starter) {
            case 0 -> {
                s.startHandshake();
                yield "returned";
            }
            case 1 -> s.getSession().isValid() ? "valid" : "invalid";
            case 2 -> "returned " + s.getInputStream().read();
            default -> {
                out.write(1);
                yield "returned";
            }
        });
        p.reply("hello");
        if (!end.equals("limit")) p.ask("fail " + end, "failed");
        var got = p.join(call);
        check(!got.startsWith("returned") && !got.equals("valid"), "a handshake that cannot succeed");
        p.say(end, names[starter], got, "closed", s.isClosed());
        if (p.raw != null) p.say("transport-closed", p.raw.isClosed(), p.autoClose);
        if (s.isClosed()) {
            p.say("flush=" + attempt(() -> { out.flush(); return "returned"; }),
                    "write=" + attempt(() -> { out.write(1); return "returned"; }),
                    "startHandshake=" + attempt(() -> { s.startHandshake(); return "returned"; }),
                    "getSession=" + attempt(() -> s.getSession().isValid() ? "valid" : "invalid"));
        }
        s.close();
        // A layered socket with autoClose false leaves its transport open.
        if (p.raw != null) p.raw.close();
        if (end.equals("limit")) p.ask("raw-end", "ended");
    }

    static void afterClose(Plan p) throws Exception {
        boolean shake = p.random.nextBoolean();
        p.listen(0);
        var s = p.open(false);
        if (shake) {
            p.tell("shake");
            s.startHandshake();
            p.reply("shaken");
        }
        var in = s.getInputStream();
        var out = s.getOutputStream();
        if (p.random.nextBoolean()) s.close();
        else if (p.random.nextBoolean()) in.close();
        else out.close();
        check(s.isClosed(), "closed");
        String[] names = {"read", "read-array", "read-none", "available", "write", "write-array",
            "write-none", "flush", "in-close", "out-close", "getInputStream", "getOutputStream",
            "shutdownInput", "shutdownOutput", "startHandshake", "getSession", "close"};
        Op[] calls = {
            () -> "" + in.read(),
            () -> "" + in.read(new byte[4], 1, 2),
            () -> "" + in.read(new byte[4], 1, 0),
            () -> "" + in.available(),
            () -> { out.write(1); return "returned"; },
            () -> { out.write(new byte[4], 1, 2); return "returned"; },
            () -> { out.write(new byte[4], 1, 0); return "returned"; },
            () -> { out.flush(); return "returned"; },
            () -> { in.close(); return "returned"; },
            () -> { out.close(); return "returned"; },
            () -> { s.getInputStream(); return "returned"; },
            () -> { s.getOutputStream(); return "returned"; },
            () -> { s.shutdownInput(); return "returned"; },
            () -> { s.shutdownOutput(); return "returned"; },
            () -> { s.startHandshake(); return "returned"; },
            () -> s.getSession().isValid() ? "valid" : "invalid",
            () -> { s.close(); return "returned"; },
        };
        p.say(shake);
        // A documented difference: what these give on a closed socket. A JVM's read returns -1.
        var differs = Set.of("read", "read-array", "available", "shutdownInput", "shutdownOutput");
        for (int i = 0; i < calls.length; i++) {
            var got = attempt(calls[i]);
            if (!differs.contains(names[i])) p.say(names[i] + "=" + got);
            else p.allow(names[i], got, "SocketException",
                    names[i].startsWith("read") ? "-1" : names[i].equals("available") ? "0" : "returned");
        }
        // The close of a wrapper, whose flush finds nothing to write.
        p.say("wrapper=" + attempt(() -> {
            new BufferedOutputStream(out).close();
            return "returned";
        }));
        if (shake) p.drain();
        else p.ask("raw-end", "ended");
    }

    static void connectLimit(Plan p) throws Exception {
        int port = Integer.parseInt(p.ask("full", "port")[1]);
        var factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        var s = (SSLSocket) factory.createSocket();
        p.socket = s;
        var got = attempt(() -> {
            s.connect(new InetSocketAddress("127.0.0.1", port), 20 + p.random.nextInt(40));
            return "connected";
        });
        p.say(got, "closed", s.isClosed(), "connected", s.isConnected());
    }

    static void available(Plan p) throws Exception {
        var s = p.ready(0, true);
        var in = s.getInputStream();
        int count = 2 + p.random.nextInt(CHUNK - 1);
        p.ask("send " + count, "sent");
        check(in.read() == (payload(0) & 255), "first byte");
        int held = in.available();
        check(held >= 0 && held < count, "available " + held + " of " + (count - 1));
        p.say(count, "available", held > 0 ? "some" : "none");
        p.sent = 1;
        expect(p, in, count - 1);
        p.say("then", in.available() == 0 ? "none" : "some");
        p.finish(s);
    }

    static void execute(Plan p) throws Exception {
        switch (p.family) {
            case "ordered" -> ordered(p);
            case "mid-data-limit" -> midDataLimit(p);
            case "close-readers" -> closeReaders(p);
            case "close-handshake" -> closeHandshake(p);
            case "close-writers" -> closeWriters(p);
            case "peer-ends-first" -> peerEndsFirst(p);
            case "read-beside-write" -> readBesideWrite(p);
            case "two-readers" -> twoReaders(p);
            case "two-writers" -> twoWriters(p);
            case "two-closes" -> twoCloses(p);
            case "shutout-beside-write" -> shutoutBesideWrite(p);
            case "shutout-beside-close" -> shutoutBesideClose(p);
            case "shutin-beside-read" -> shutinBesideRead(p);
            case "shutin-beside-close" -> shutinBesideClose(p);
            case "two-handshakes" -> twoHandshakes(p);
            case "peer-drops" -> peerDrops(p);
            case "handshake-fails" -> handshakeFails(p);
            case "after-close" -> afterClose(p);
            case "connect-limit" -> connectLimit(p);
            case "available" -> available(p);
            default -> throw new AssertionError(p.family);
        }
    }

    static void plan(long seed, int drop, int size, int turns, int threads) throws Exception {
        try (var p = new Plan(seed, drop, size, turns, threads)) {
            var caller = Thread.currentThread();
            var watchdog = Thread.ofVirtual().name("deadline-" + seed).start(() -> {
                try {
                    Thread.sleep(2 * PATIENCE);
                } catch (InterruptedException done) {
                    return;
                }
                var socket = p.socket;
                System.err.println("deadline seed " + seed + " " + p.family + " state "
                        + (socket == null ? "connecting" : state(socket)) + " caller " + caller.getState());
                for (var worker : List.copyOf(p.workers))
                    System.err.println(worker.getName() + ": " + worker.getState());
                System.exit(124);
            });
            long began = System.nanoTime();
            try {
                execute(p);
                if (System.getenv("TLS_TRACE") != null)
                    System.err.println("took " + seed + " " + p.family + " " + (System.nanoTime() - began) / 1_000_000);
                System.out.println(seed + " " + p.family + " " + p.protocol + p.line);
            } finally {
                p.close();
                watchdog.interrupt();
                watchdog.join();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        long first = Long.parseLong(args[0]);
        int count = Integer.parseInt(args[1]);
        int drop = args.length > 2 ? Integer.parseInt(args[2]) : 0;
        int size = args.length > 3 ? Integer.parseInt(args[3]) : -1;
        int turns = args.length > 4 ? Integer.parseInt(args[4]) : -1;
        int threads = args.length > 5 ? Integer.parseInt(args[5]) : -1;
        for (int i = 0; i < count; i++) {
            long seed = first + i;
            if (args.length > 6 && args[6].equals(FAMILIES[Math.floorMod(seed, FAMILIES.length)])) continue;
            try {
                plan(seed, drop, size, turns, threads);
            } catch (Throwable e) {
                System.err.println("seed " + seed);
                throw e;
            }
        }
        for (var entry : TALLY.entrySet()) {
            var tally = entry.getValue();
            if (SURVEY) System.err.println("observe begun " + entry.getKey() + " " + tally[1] + "/" + tally[0]);
            check(tally[0] < 20 || tally[1] > 0, "no " + entry.getKey() + " of " + tally[0] + " had begun");
        }
    }
}

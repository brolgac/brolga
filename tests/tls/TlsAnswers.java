package brolga.internal.tls;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLProtocolException;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/** Executes our actual socket-free engine with scripted, documented library answers. */
@SuppressWarnings("restricted")
public class TlsAnswers {
    static void check(boolean condition) {
        if (!condition) throw new AssertionError("unexpected record-engine answer");
    }
    /** Loaded for the whole run, so that the double keeps what a test set in it. */
    static final SymbolLookup DOUBLE = SymbolLookup.libraryLookup("libssl.so.4", Arena.global());

    static MethodHandle of(String name, FunctionDescriptor descriptor) {
        return Linker.nativeLinker().downcallHandle(DOUBLE.find(name).orElseThrow(), descriptor);
    }

    static int alive() throws Throwable {
        MethodHandle count = of("tls_test_alive", FunctionDescriptor.of(JAVA_INT));
        return (int) count.invokeExact();
    }
    static final int CALLS = 0;
    static final int READS = 1;
    static final int WRITES = 2;
    static final int SHUTDOWNS = 3;
    static final int QUEUED = 4;
    static final int CONTEXTS = 5;
    static final int VERSIONS = 6;

    static int count(int which) throws Throwable {
        MethodHandle count = of("tls_test_count", FunctionDescriptor.of(JAVA_INT, JAVA_INT));
        return (int) count.invokeExact(which);
    }

    static void fail(String call) throws Throwable {
        MethodHandle set = of("tls_test_fail", FunctionDescriptor.ofVoid(ADDRESS));
        try (Arena temporary = Arena.ofConfined()) {
            MemorySegment text = temporary.allocateFrom(call);
            set.invokeExact(text);
        }
    }

    /**
     * A failure empties the queue, however many entries its call left. It says the earliest,
     * and for a refused chain the latest.
     */
    static void errorQueues() throws Throwable {
        MethodHandle depth = of("tls_test_depth", FunctionDescriptor.ofVoid(JAVA_INT));
        for (int entries : new int[] {0, 1, 2, 3, 12}) {
            depth.invokeExact(entries);
            for (boolean reading : new boolean[] {false, true}) {
                // The scripted entries count up by a thousand.
                String reason = entries == 0 ? "OpenSSL error 1"
                        : "scripted reason " + (reading ? 99 : 73 + 1000 * (entries - 1)) + (reading ? "" : ":");
                try (TlsRecords records = new TlsRecords(reading ? "read-fatal" : "fail-chain", null)) {
                    if (reading) records.handshake();
                    SSLException failed = refused(() -> {
                        if (reading) records.read(new byte[1], 0, 1);
                        else records.handshake();
                    }, reason);
                    // A failed handshake and a broken connection are told apart.
                    check(failed.getClass() == (reading ? SSLProtocolException.class
                            : SSLHandshakeException.class));
                    check(entries != 0 || !failed.getMessage().contains("scripted reason"));
                    check(count(QUEUED) == 0);
                }
            }
        }
        depth.invokeExact(2);
    }

    interface Step {
        void run() throws Exception;
    }

    static SSLException refused(Step step, String reason) throws Exception {
        try {
            step.run();
        } catch (SSLException expected) {
            if (!expected.getMessage().contains(reason)) throw new AssertionError(reason, expected);
            return expected;
        }
        throw new AssertionError("not refused: " + reason);
    }

    /** The default context cannot be made: the same answer each time, from a new exception. */
    static void brokenContext(String step) throws Throwable {
        SSLException first = refused(() -> new TlsRecords("good", null), step);
        check(count(QUEUED) == 0);
        SSLException second = refused(() -> new TlsRecords("good", null), step);
        SSLException third = refused(() -> new TlsRecords("good", null), step);
        check(second != first && third != second);
        check(second.getCause() == first && third.getCause() == first);
        second.addSuppressed(third);
        check(alive() == 0 && count(CONTEXTS) == 0);
        if (!step.startsWith("Unsupported")) {
            // The first of the entries the call left, where it left any.
            String reason = System.getenv("TLS_FAKE_QUIET") != null ? "" : ": scripted reason 41";
            check(first.getMessage().equals("OpenSSL: " + step + reason));
        }
    }

    /**
     * Two first uses while reading a setting blocks, as it can in a program's own system
     * properties: the second user waits, and one context is made.
     */
    static void firstUse() throws Throwable {
        OpenSsl.load();
        var initial = System.getProperties();
        System.setProperties(new Properties(initial) {
            @Override
            public String getProperty(String name) {
                if (name.startsWith("jdk.tls.")) {
                    try {
                        Thread.sleep(5);
                    } catch (InterruptedException unexpected) {
                        throw new AssertionError(unexpected);
                    }
                }
                return super.getProperty(name);
            }
        });
        var made = new CountDownLatch(2);
        Runnable use = () -> {
            try (var records = new TlsRecords("good", null)) {
                made.countDown();
            } catch (SSLException unexpected) {
                throw new AssertionError(unexpected);
            }
        };
        var users = new Thread[] {new Thread(use), new Thread(use)};
        for (var user : users) user.start();
        for (var user : users) user.join();
        System.setProperties(initial);
        check(made.getCount() == 0 && count(CONTEXTS) == 1);
    }

    static void brokenCalls() throws Throwable {
        byte[] four = {127, 0, 0, 1};
        String[][] setups = {
            {"SSL_new", "creating a connection"},
            {"clear_flags", "enabling current certificate validity checks"},
            {"set1_host", "configuring the expected host name"},
            {"sni", "setting SNI"},
            {"set1_ip", "configuring the expected IP address"},
            {"bio_pair", "allocating record buffers"},
        };
        for (String[] setup : setups) {
            fail(setup[0]);
            byte[] address = setup[0].equals("set1_ip") ? four : null;
            refused(() -> new TlsRecords(address == null ? "good" : null, address), setup[1]);
            check(count(QUEUED) == 0);
            fail("");
            check(alive() == 0);
        }
        // The library took the certificate, and the second look at its name says no.
        for (boolean literal : new boolean[] {false, true}) {
            try (TlsRecords records =
                    new TlsRecords(literal ? null : "good", literal ? four : null)) {
                fail(literal ? "check_ip" : "check_host");
                SSLException said = refused(records::handshake, "verifying the peer");
                check(said instanceof SSLHandshakeException && said.getMessage().equals(
                        "TLS expected peer " + (literal ? "127.0.0.1" : "good")
                        + ": verifying the peer: certificate: scripted "
                        + (literal ? "address" : "name") + " mismatch"));
                check(records.isFailed() && records.refusedCertificate() && count(QUEUED) == 0);
                fail("");
            }
        }
        try (TlsRecords records = new TlsRecords("connect-write", null)) {
            check(records.handshake() == TlsRecords.OUTPUT);
            fail("bio_read");
            refused(() -> records.outgoing(new byte[16], 0, 16), "taking outgoing records");
            fail("");
            check(records.isFailed());
        }
        try (TlsRecords records = new TlsRecords("good", null)) {
            records.handshake();
            fail("bio_ctrl");
            refused(records::endOfInput, "ending the transport input");
            fail("");
            check(records.isFailed());
        }
    }

    /** Neither a write nor a read reaches the library before the handshake is accepted. */
    static void implicit() throws Throwable {
        for (String name : new String[] {"fail-chain", "verify-bad", "no-certificate"}) {
            int reads = count(READS);
            int writes = count(WRITES);
            try (TlsRecords records = new TlsRecords(name, null)) {
                refused(() -> records.write(new byte[1], 0, 1), name);
            }
            try (TlsRecords records = new TlsRecords(name, null)) {
                refused(() -> records.read(new byte[1], 0, 1), name);
            }
            check(count(READS) == reads && count(WRITES) == writes);
        }
    }

    /** After a failure nothing calls the library, and each refusal is an exception of its own. */
    static void afterFailure() throws Throwable {
        try (TlsRecords records = new TlsRecords("read-fatal", null)) {
            records.handshake();
            var session = records.session("read-fatal", 443);
            byte[] bytes = new byte[1];
            SSLException first = refused(() -> records.read(bytes, 0, 1), "scripted reason 99");
            check(count(QUEUED) == 0);
            check(!session.isValid());
            int calls = count(CALLS);
            Step[] steps = {
                records::handshake, () -> records.read(bytes, 0, 1), () -> records.write(bytes, 0, 1),
                records::shutdown, records::endOfInput, () -> records.incoming(bytes, 0, 1),
                () -> records.outgoing(bytes, 0, 1),
            };
            SSLException last = first;
            for (Step step : steps) {
                SSLException next = refused(step, "scripted reason 99");
                check(next != first && next != last && next.getCause() == first);
                check(next.getClass() == first.getClass());
                next.addSuppressed(last);
                last = next;
            }
            check(count(CALLS) == calls);
        }
        try (TlsRecords records = new TlsRecords("good", null)) {
            records.handshake();
            records.transportFailed(new AssertionError("scripted"), true);
            int calls = count(CALLS);
            refused(records::handshake, "TLS transport failed");
            check(refused(records::shutdown, "TLS transport failed").getClass() == SSLException.class);
            check(count(CALLS) == calls);
        }
    }

    static void names() throws Exception {
        String label = "a".repeat(63);
        String longest = label + "." + label + "." + label + "." + "b".repeat(61);
        check(longest.length() == 253);
        String[] usable = {
            "z", "Z", "0", "9", "a", "A", "localhost", "localhost.", "a-b.example", "A.B", "1.2.3.4.", "127.1", label, label + ".x",
            longest, longest + ".",
        };
        for (String name : usable) {
            String expected = name.endsWith(".") ? name.substring(0, name.length() - 1) : name;
            check(TlsRecords.peer(name, null).equals(expected));
        }
        String[] unusable = {
            null, "", ".", "..", "a..b", ".a", "a..", "-a", "a-", "a.-b", "a-.b", "a b", " a", "a_b",
            "a\0b", "a\0", "[::1]", "::1", "a%1", "a*", "*.example", label + "a", longest + "b",
            "b\u00fccher.example", "a{", "a:", "a/", "a@", "a[", "a`",
        };
        for (String name : unusable) {
            try {
                TlsRecords.peer(name, null);
                throw new AssertionError("usable: " + name);
            } catch (SSLException expected) {
            }
        }
        refused(() -> TlsRecords.peer("b\u00fccher", new byte[4]), "non-ASCII");
        refused(() -> TlsRecords.peer("a\u007f", null), "invalid DNS name");
        refused(() -> TlsRecords.peer("", null), "nonempty");
        refused(() -> TlsRecords.peer(null, new byte[5]), "4 or 16");
    }

    static void failing(String name, String reason) throws Exception {
        try (TlsRecords records = new TlsRecords(name, null)) {
            try { records.handshake(); throw new AssertionError("handshake must fail"); }
            catch (SSLException expected) {
                check(expected.getMessage().contains(name));
                check(expected.getMessage().contains(reason));
                check(records.isFailed());
            }
        }
    }
    static void failingRead() throws Exception {
        try (TlsRecords records = new TlsRecords("read-fatal", null)) {
            records.handshake();
            try { records.read(new byte[1],0,1); throw new AssertionError(); }
            catch (SSLException expected) { check(expected.getMessage().contains("scripted reason 99")); }
        }
    }
    static void operate(TlsRecords records, int op) throws Exception {
        byte[] b = {42};
        switch (op) {
            case 0 -> records.handshake();
            case 1 -> records.read(b, 0, 1);
            case 2 -> records.write(b, 0, 1);
            case 3 -> records.shutdown();
            case 4 -> records.close();
            default -> throw new AssertionError();
        }
    }
    static void race(int a, int b) throws Exception {
        try (TlsRecords records = new TlsRecords("good", null)) {
            records.handshake();
            CountDownLatch go = new CountDownLatch(1);
            Throwable[] errors = new Throwable[2];
            Thread one = new Thread(() -> {
                try { go.await(); operate(records, a); }
                catch (Throwable e) { errors[0] = e; }
            });
            Thread two = new Thread(() -> {
                try { go.await(); operate(records, b); }
                catch (Throwable e) { errors[1] = e; }
            });
            one.start(); two.start(); go.countDown(); one.join(); two.join();
            for (Throwable e : errors) {
                if (e != null && !(e instanceof SSLException)) throw new AssertionError(e);
                if (e != null && a != 4 && b != 4 && a != 3 && b != 3) throw new AssertionError(e);
            }
        }
    }
    static void abandon() throws Exception {
        for (int i = 0; i < 40; i++) new TlsRecords("good", null).handshake();
    }
    /** The handshake's time is that of its first step, and the one session keeps it. */
    static void sessionTime() throws Exception {
        try (TlsRecords records = new TlsRecords("connect-read", null)) {
            long before = System.currentTimeMillis();
            check(records.handshake() == TlsRecords.INPUT);
            long after = System.currentTimeMillis();
            Thread.sleep(30);
            check(records.handshake() == 0);
            long created = records.session("connect-read", 443).getCreationTime();
            check(created >= before && created <= after);
        }
    }

    /** Nothing to write is nothing to do, and needs no handshake. */
    static void emptyWrite() throws Throwable {
        try (TlsRecords records = new TlsRecords("good", null)) {
            int calls = count(CALLS);
            check(records.write(new byte[1], 0, 0) == 0);
            check(records.read(new byte[1], 0, 0) == 0);
            check(count(CALLS) == calls);
        }
    }

    static void outside(Step step) throws Exception {
        try {
            step.run();
        } catch (IndexOutOfBoundsException expected) {
            return;
        }
        throw new AssertionError("a range outside the array was taken");
    }

    static void illegal(Step step) throws Exception {
        try {
            step.run();
        } catch (IllegalStateException expected) {
            return;
        }
        throw new AssertionError("taken out of order");
    }

    /** A range outside the array is refused first, also where less of it would be used. */
    static void ranges() throws Exception {
        byte[] four = new byte[4];
        byte[] whole = new byte[TlsRecords.RECORD];
        TlsRecords closed = new TlsRecords("good", null);
        closed.close();
        try (TlsRecords open = new TlsRecords("good", null)) {
            open.handshake();
            for (TlsRecords records : new TlsRecords[] {open, closed}) {
                for (byte[] bytes : new byte[][] {four, whole}) {
                    int over = bytes.length == 4 ? 3 : 20000;
                    outside(() -> records.incoming(bytes, 2, over));
                    outside(() -> records.outgoing(bytes, 2, over));
                    outside(() -> records.read(bytes, 2, over));
                    outside(() -> records.write(bytes, 2, over));
                }
            }
        }
    }

    /** No more than a record, or than the caller has room for, moves at a time. */
    static void sizes() throws Throwable {
        byte[] large = new byte[20000];
        try (TlsRecords records = new TlsRecords("good", null)) {
            int calls = count(CALLS);
            check(records.incoming(large, 0, 0) == 0);
            check(count(CALLS) == calls);
            check(records.incoming(large, 0, large.length) == TlsRecords.RECORD);
        }
        try (TlsRecords records = new TlsRecords("big-output", null)) {
            check(records.handshake() == 0);
            check(records.outgoing(large, 0, 10) == 10);
            check(records.outgoing(large, 0, large.length) == 16645);
            check(records.outgoing(large, 0, large.length) == 17000 - 10 - 16645);
            check(records.outgoing(large, 0, large.length) == 0);
        }
    }

    /** What a closed engine, or one that is not yet authenticated, does with each operation. */
    static void outOfOrder() throws Throwable {
        byte[] b = new byte[1];
        TlsRecords closed = new TlsRecords("good", null);
        closed.close();
        closed.close();
        int calls = count(CALLS);
        Step[] steps = {
            closed::handshake, closed::shutdown, closed::available, closed::endOfInput,
            () -> closed.read(b, 0, 0), () -> closed.write(b, 0, 0), () -> closed.read(b, 0, 1),
            () -> closed.write(b, 0, 1), () -> closed.incoming(b, 0, 1),
            () -> closed.outgoing(b, 0, 1), () -> closed.session("good", 443),
        };
        for (Step step : steps) {
            refused(step, "TLS connection is closed");
        }
        check(count(CALLS) == calls);
        try (TlsRecords records = new TlsRecords("connect-read", null)) {
            int reads = count(READS);
            check(records.read(b, 0, 1) == TlsRecords.INPUT);
            check(count(READS) == reads);
        }
        try (TlsRecords records = new TlsRecords("connect-read", null)) {
            int writes = count(WRITES);
            check(records.write(b, 0, 1) == TlsRecords.INPUT);
            check(count(WRITES) == writes);
        }
        try (TlsRecords records = new TlsRecords("pending", null)) {
            int shutdowns = count(SHUTDOWNS);
            check(records.shutdown() == 0 && count(SHUTDOWNS) == shutdowns);
            check(!records.isAuthenticated() && records.available() == 0);
            illegal(() -> records.session("pending", 443));
            records.handshake();
            check(records.isAuthenticated() && records.available() == 7);
            check(records.incoming(new byte[] {'e'}, 0, 1) == 1);
            check(records.read(b, 0, 1) == TlsRecords.END);
            check(records.available() == 0);
            records.endOfInput();
            calls = count(CALLS);
            records.endOfInput();
            check(count(CALLS) == calls);
            illegal(() -> records.incoming(b, 0, 1));
        }
    }

    /** A write that the library has not finished holds back a shutdown, and a read only for output. */
    static void unfinished() throws Exception {
        byte[] b = {42};
        for (String name : new String[] {"write-input", "write-output"}) {
            int wanted = name.endsWith("input") ? TlsRecords.INPUT : TlsRecords.OUTPUT;
            try (TlsRecords records = new TlsRecords(name, null)) {
                records.handshake();
                check(records.write(b, 0, 1) == wanted);
                check(records.read(b, 0, 1) == wanted);
                illegal(records::shutdown);
                check(records.write(b, 0, 1) == 1);
                check(records.read(b, 0, 1) == TlsRecords.INPUT);
                check(records.shutdown() == 0);
                refused(() -> records.write(b, 0, 1), "TLS output is closed");
            }
        }
        for (String name : new String[] {"write-fatal", "shutdown-fatal"}) {
            try (TlsRecords records = new TlsRecords(name, null)) {
                records.handshake();
                SSLException failed = refused(() -> {
                    if (name.startsWith("write")) records.write(b, 0, 1);
                    else records.shutdown();
                }, "scripted reason");
                check(failed.getClass() == SSLProtocolException.class);
            }
        }
    }

    /** Answers the library's documentation rules out stop the program's operation, by name. */
    static void impossible() throws Exception {
        try (TlsRecords records = new TlsRecords("no-reason", null)) {
            try {
                records.handshake();
                throw new IllegalStateException("accepted");
            } catch (AssertionError expected) {
                check(expected.getMessage().startsWith("OpenSSL returns a string"));
            }
            // The failure was never built, and the connection stays failed.
            SSLException after = refused(records::handshake, "TLS connection failed");
            check(after.getClass() == SSLException.class && after.getCause() == null);
        }
        try (TlsRecords records = new TlsRecords("no-session", null)) {
            records.handshake();
            try {
                records.session("no-session", 443);
                throw new IllegalStateException("accepted");
            } catch (AssertionError expected) {
                check(expected.getMessage().equals("a successful handshake has a session"));
            }
        }
    }

    static void sessionValues() throws Exception {
        try (TlsRecords records = new TlsRecords("good", null)) {
            records.handshake();
            TlsSession session = records.session("good", 443);
            check(records.session("good", 443) == session);
            check(new String(session.getId()).equals("id!"));
            check(session.getLastAccessedTime() == session.getCreationTime());
            check(session.getPacketBufferSize() == 18437);
            check(session.getApplicationBufferSize() == TlsRecords.RECORD);
        }
    }

    /** A connection that is not made gives back its engine at once, not at a collection. */
    static void releasedAtOnce() throws Throwable {
        int closedPort;
        try (ServerSocket server = new ServerSocket(0)) {
            closedPort = server.getLocalPort();
        }
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        InetAddress loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        Step[] steps = {
            () -> factory.createSocket("host.invalid", closedPort),
            () -> factory.createSocket(loopback, closedPort),
            () -> factory.createSocket().connect(new InetSocketAddress(loopback, closedPort)),
        };
        for (Step step : steps) {
            try {
                step.run();
                throw new AssertionError("connected");
            } catch (ConnectException | UnknownHostException expected) {
                check(alive() == 0);
            }
        }
        try (ServerSocket server = new ServerSocket(0, 5, loopback);
                Socket raw = new Socket(loopback, server.getLocalPort())) {
            raw.shutdownOutput();
            try {
                factory.createSocket(raw, "good", 443, true);
                throw new AssertionError("layered");
            } catch (SocketException expected) {
                check(alive() == 0);
            }
        }
    }

    /** A writer that waits for input tries again once a reader has fed what arrived. */
    static void writerBehindReader() throws Throwable {
        InetAddress loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        try (ServerSocket server = new ServerSocket(0, 5, loopback);
                Socket raw = new Socket(loopback, server.getLocalPort());
                Socket peer = server.accept();
                SSLSocket socket = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(raw, "write-input", 443, true)) {
            socket.startHandshake();
            int[] got = {0};
            Throwable[] failed = new Throwable[2];
            Thread reader = new Thread(() -> {
                try { got[0] = socket.getInputStream().read(); }
                catch (Throwable e) { failed[0] = e; }
            });
            Thread writer = new Thread(() -> {
                try { socket.getOutputStream().write(1); }
                catch (Throwable e) { failed[1] = e; }
            });
            reader.setDaemon(true);
            writer.setDaemon(true);
            reader.start();
            Thread.sleep(100);
            writer.start();
            Thread.sleep(100);
            peer.getOutputStream().write('x');
            reader.join(60_000);
            writer.join(60_000);
            check(!reader.isAlive() && !writer.isAlive());
            check(got[0] == 'x' && failed[0] == null && failed[1] == null);
        }
    }

    static int reapers() {
        int found = 0;
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().equals("TLS resource cleanup")) found++;
        }
        return found;
    }

    static long resident() throws Exception {
        for (String line : Files.readAllLines(Path.of("/proc/self/status"))) {
            if (line.startsWith("VmRSS:")) {
                return Long.parseLong(line.replaceAll("[^0-9]", "")) / 1024;
            }
        }
        throw new AssertionError("no VmRSS");
    }

    static long used() {
        System.gc();
        return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
    }

    static void engines(int number, boolean close) throws Exception {
        for (int i = 0; i < number; i++) {
            TlsRecords records = new TlsRecords("good", null);
            if (close) records.close();
            else if (i % 100 == 99) {
                System.gc();
                Thread.sleep(1);
            }
        }
    }

    /** Neither a closed connection nor a dropped one leaves memory behind. */
    static void memory() throws Exception {
        // A JVM sizes its own heap as it likes, so only the compiled program's pages are bounded.
        boolean compiled = SSLSocketFactory.getDefault().getClass().getName().startsWith("brolga.");
        for (boolean close : new boolean[] {true, false}) {
            engines(2000, close);
            Thread.sleep(50);
            long heap = used();
            long pages = resident();
            engines(20000, close);
            for (int i = 0; i < 100 && used() - heap > 1_000_000; i++) Thread.sleep(20);
            long grown = used() - heap;
            long mapped = resident() - pages;
            if (grown > 1_000_000 || compiled && mapped > 100) {
                throw new AssertionError((close ? "closed" : "dropped") + " connections keep "
                        + grown + " heap bytes, " + mapped + " MiB resident");
            }
        }
    }

    public static void main(String[] args) throws Throwable {
        if (args.length != 0 && args[0].equals("first use")) {
            firstUse();
            System.out.println("one context for two first users");
            return;
        }
        if (args.length != 0) {
            brokenContext(args[0]);
            System.out.println("a context that cannot be made: " + args[0]);
            return;
        }
        names();
        brokenCalls();
        implicit();
        afterFailure();
        errorQueues();
        sessionTime();
        emptyWrite();
        ranges();
        sizes();
        outOfOrder();
        unfinished();
        impossible();
        sessionValues();
        // These two test our socket class, which the JVM's run of this program does not have.
        if (SSLSocketFactory.getDefault().getClass().getName().startsWith("brolga.")) {
            releasedAtOnce();
            writerBehindReader();
        }
        check(reapers() == 1);
        try (TlsRecords records = new TlsRecords(null, new byte[] {127, 0, 0, 1})) {
            check(records.handshake() == 0);
            // The library's double takes these with the flags of the handshake only.
            check(records.isFor("good") && records.isFor("127.0.0.1") && records.isFor("::1"));
        }
        try (TlsRecords records = new TlsRecords("fail-chain", null)) {
            refused(records::handshake, "reason 1073");
        }
        check(count(QUEUED) == 0);
        byte[] buffer = new byte[16384];
        for (String name : new String[] {"connect-read", "connect-write"}) {
            try (TlsRecords records = new TlsRecords(name, null)) {
                int first = records.handshake();
                check(first == (name.endsWith("read") ? TlsRecords.INPUT : TlsRecords.OUTPUT));
                if (first == TlsRecords.OUTPUT) check(records.outgoing(buffer, 0, buffer.length) == 1);
                check(records.handshake() == 0);
            }
        }
        try (TlsRecords records = new TlsRecords("custom-cipher", null)) {
            records.handshake();
            check(records.session("custom-cipher",443).getCipherSuite().equals("TLS_FAKE_CUSTOM"));
        }
        failing("fail-chain", "certificate: scripted issuer answer");
        failing("fail-weak-signature", "CA signature digest algorithm too weak");
        failing("no-certificate", "requiring a peer certificate");
        for (String name : new String[] {"write-input", "write-output"}) {
            try (TlsRecords records = new TlsRecords(name, null)) {
                buffer[0] = 42;
                check(records.write(buffer, 0, 1) == (name.endsWith("input") ? TlsRecords.INPUT : TlsRecords.OUTPUT));
                // The original native write must remain frozen even if the caller's array changes.
                buffer[0] = 99;
                check(records.write(buffer, 0, 1) == 1);
                check(records.shutdown() == 0);
                check(records.outgoing(buffer, 0, buffer.length) == 1);
            }
        }
        try (TlsRecords records = new TlsRecords("read-output", null)) {
            check(records.read(buffer, 0, 1) == TlsRecords.OUTPUT);
            check(records.outgoing(buffer, 0, buffer.length) == 1);
            check(records.read(buffer, 0, 1) == TlsRecords.INPUT);
            for (int i=0;i<256;i++) {
                check(records.incoming(new byte[] {'n'},0,1)==1);
                check(records.read(buffer,0,1)==TlsRecords.INPUT);
            }
            byte[] input = {'n', 'x', 'e'};
            check(records.incoming(input, 0, 3) == 3);
            check(records.read(buffer, 0, 1) == TlsRecords.INPUT);
            check(records.read(buffer, 0, 1) == 1 && buffer[0] == 'x');
            check(records.read(buffer, 0, 1) == TlsRecords.END);
            check(records.read(buffer, 0, 1) == TlsRecords.END);
        }
        for (boolean failureFirst : new boolean[] {false, true}) {
            try (TlsRecords reading = new TlsRecords("good", null)) {
                reading.handshake();
                if (failureFirst) { failing("fail-other", "scripted reason 1073"); failingRead(); }
                check(reading.read(buffer, 0, 1) == TlsRecords.INPUT);
                if (!failureFirst) { failing("fail-other", "scripted reason 1073"); failingRead(); }
                check(reading.read(buffer, 0, 1) == TlsRecords.INPUT);
                reading.endOfInput();
                try { reading.read(buffer, 0, 1); throw new AssertionError("truncation accepted"); }
                catch (SSLException expected) { check(expected.getMessage().contains("scripted reason 88")); }
            }
        }
        for (int a = 0; a < 5; a++) for (int b = a; b < 5; b++) race(a,b);
        check(alive() == 0);
        // The library was asked for its version once, however many connections there were.
        check(count(VERSIONS) == 1);
        abandon();
        for (int i = 0; i < 100 && alive() != 0; i++) {
            System.gc(); Thread.sleep(20);
        }
        check(alive() == 0);
        check(reapers() == 1);
        memory();
        System.out.println("record answers, settings, error order, 15 operation pairs, and phantom cleanup checked");
    }
}

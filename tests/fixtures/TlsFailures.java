import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.concurrent.CountDownLatch;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * What a TLS socket does after each kind of failure. TlsFailuresRules has how far a failure reaches.
 */
public class TlsFailures {
    static boolean quiet;

    static void say(String line) {
        if (!quiet) {
            System.out.println(line);
        }
    }

    static final boolean COMPILED = System.getProperty("java.vm.name").equals("brolgac");

    /** A caller's socket whose streams count, and fail or wait on demand. */
    static final class Faulty extends Socket {
        final Socket raw;
        volatile Throwable write;
        volatile Throwable read;
        volatile boolean block;
        final CountDownLatch blocked = new CountDownLatch(1);
        final CountDownLatch released = new CountDownLatch(1);
        volatile int written;
        /** Run once: at the first flush after a read, and at the next question whether connected. */
        Action flushing;
        Action asking;
        private boolean heard;

        Faulty(int port) throws IOException {
            raw = new Socket(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), port);
        }

        @Override public boolean isConnected() {
            Action once = asking;
            asking = null;
            elsewhere(once);
            return raw.isConnected();
        }
        @Override public boolean isClosed() { return raw.isClosed(); }
        @Override public InetAddress getInetAddress() { return raw.getInetAddress(); }
        @Override public int getPort() { return raw.getPort(); }
        @Override public int getSoTimeout() throws SocketException { return raw.getSoTimeout(); }
        @Override public void setSoTimeout(int value) throws SocketException { raw.setSoTimeout(value); }
        @Override public void shutdownOutput() throws IOException { raw.shutdownOutput(); }
        @Override public boolean isOutputShutdown() { return raw.isOutputShutdown(); }

        @Override public void close() throws IOException {
            released.countDown();
            raw.close();
        }

        @Override public InputStream getInputStream() throws IOException {
            InputStream input = raw.getInputStream();
            return new InputStream() {
                @Override public int read() throws IOException { return input.read(); }
                @Override public int read(byte[] b, int offset, int length) throws IOException {
                    raise(read);
                    heard = true;
                    return input.read(b, offset, length);
                }
            };
        }

        @Override public OutputStream getOutputStream() throws IOException {
            OutputStream output = raw.getOutputStream();
            return new OutputStream() {
                @Override public void write(int value) throws IOException { output.write(value); }
                @Override public void write(byte[] b, int offset, int length) throws IOException {
                    if (block) {
                        blocked.countDown();
                        try {
                            released.await();
                        } catch (InterruptedException interrupted) {
                            throw new AssertionError(interrupted);
                        }
                        throw new SocketException("Socket closed");
                    }
                    raise(write);
                    written += length;
                    output.write(b, offset, length);
                }
                @Override public void flush() throws IOException {
                    output.flush();
                    if (heard) {
                        Action once = flushing;
                        flushing = null;
                        elsewhere(once);
                    }
                }
            };
        }

        /** Runs the action on another thread, to its end. */
        static void elsewhere(Action action) {
            if (action == null) {
                return;
            }
            Thread other = new Thread(() -> thrown(action));
            other.start();
            try {
                other.join();
            } catch (InterruptedException interrupted) {
                throw new AssertionError(interrupted);
            }
        }

        static void raise(Throwable fault) throws IOException {
            if (fault instanceof IOException io) throw io;
            if (fault instanceof RuntimeException runtime) throw runtime;
            if (fault instanceof Error error) throw error;
        }
    }

    /**
     * A caller's socket on which any one call of the transport can be made to fail, from its
     * `skip`-th call on. A call that declares no IOException throws only what is unchecked.
     */
    static final class Failing extends Socket {
        final Socket raw;
        String call = "";
        Throwable fault;
        int skip;
        /** How often the failing call was made. */
        int asked;

        Failing(int port) throws IOException {
            raw = new Socket(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), port);
        }

        void arm(String name, Throwable thrown, int after) {
            call = name;
            fault = thrown;
            skip = after;
            asked = 0;
        }

        void disarm() {
            call = "";
        }

        void unchecked(String name) {
            if (call.equals(name) && skip-- <= 0) {
                asked++;
                if (fault instanceof RuntimeException runtime) throw runtime;
                throw (Error) fault;
            }
        }

        void reach(String name) throws IOException {
            if (call.equals(name) && skip-- <= 0) {
                asked++;
                Faulty.raise(fault);
            }
        }

        void option(String name) throws SocketException {
            try {
                reach(name);
            } catch (SocketException thrown) {
                throw thrown;
            } catch (IOException other) {
                throw new AssertionError("an option throws SocketException", other);
            }
        }

        @Override public boolean isConnected() { unchecked("isConnected"); return raw.isConnected(); }
        @Override public boolean isClosed() { unchecked("isClosed"); return raw.isClosed(); }
        @Override public InetAddress getInetAddress() { unchecked("getInetAddress"); return raw.getInetAddress(); }
        @Override public int getPort() { unchecked("getPort"); return raw.getPort(); }
        @Override public void shutdownInput() throws IOException { reach("shutdownInput"); raw.shutdownInput(); }
        @Override public void shutdownOutput() throws IOException { reach("shutdownOutput"); raw.shutdownOutput(); }
        @Override public void close() throws IOException { reach("close"); raw.close(); }
        @Override public int getSoTimeout() throws SocketException { option("getSoTimeout"); return raw.getSoTimeout(); }
        @Override public void setSoTimeout(int value) throws SocketException { option("setSoTimeout"); raw.setSoTimeout(value); }
        @Override public void setTcpNoDelay(boolean on) throws SocketException { option("setTcpNoDelay"); raw.setTcpNoDelay(on); }
        @Override public boolean getTcpNoDelay() throws SocketException { option("getTcpNoDelay"); return raw.getTcpNoDelay(); }
        @Override public void setKeepAlive(boolean on) throws SocketException { option("setKeepAlive"); raw.setKeepAlive(on); }
        @Override public void setSoLinger(boolean on, int value) throws SocketException { option("setSoLinger"); raw.setSoLinger(on, value); }

        @Override public InputStream getInputStream() throws IOException {
            reach("getInputStream");
            InputStream input = raw.getInputStream();
            return new InputStream() {
                @Override public int read() throws IOException { return input.read(); }
                @Override public int read(byte[] b, int offset, int length) throws IOException {
                    reach("read");
                    return input.read(b, offset, length);
                }
            };
        }

        @Override public OutputStream getOutputStream() throws IOException {
            reach("getOutputStream");
            OutputStream output = raw.getOutputStream();
            return new OutputStream() {
                @Override public void write(int value) throws IOException { output.write(value); }
                @Override public void write(byte[] b, int offset, int length) throws IOException {
                    reach("write");
                    output.write(b, offset, length);
                }
                @Override public void flush() throws IOException { reach("flush"); output.flush(); }
            };
        }
    }

    static SSLSocket over(Failing transport, String host, boolean autoClose) throws IOException {
        SSLSocket socket = (SSLSocket) factory().createSocket(transport, host, 443, autoClose);
        socket.setSoTimeout(60_000);
        return socket;
    }

    static Throwable[] faults() {
        return new Throwable[] {new IOException("call"), new SocketTimeoutException("call"),
            new IllegalStateException("call"), new AssertionError("call")};
    }

    static Throwable[] unchecked() {
        return new Throwable[] {new IllegalStateException("call"), new AssertionError("call")};
    }

    /** A call the socket only passes on: its failure is the caller's, and the connection stays. */
    static void passedOn() throws Exception {
        Failing transport = new Failing(port("ECHO"));
        try (SSLSocket socket = over(transport, "localhost", true)) {
            socket.startHandshake();
            String[] calls = {"setSoTimeout", "getSoTimeout", "setTcpNoDelay", "getTcpNoDelay",
                "setKeepAlive", "setSoLinger"};
            Action[] actions = {() -> socket.setSoTimeout(60_000), () -> socket.getSoTimeout(),
                () -> socket.setTcpNoDelay(true), () -> socket.getTcpNoDelay(),
                () -> socket.setKeepAlive(true), () -> socket.setSoLinger(false, 0)};
            for (int i = 0; i < calls.length; i++) {
                Throwable fault = new SocketException("call");
                transport.arm(calls[i], fault, 0);
                Throwable failed = thrown(actions[i]);
                transport.disarm();
                check(failed == fault || !COMPILED, calls[i] + ": " + failed);
                check(exchange(socket, "mn").equals("mn") && socket.getSession().isValid(), calls[i]);
            }
            // A layered socket is connected, and never asks the caller's to connect.
            refused(() -> socket.connect(new InetSocketAddress("localhost", 1)), "connect");
            check(thrown(() -> socket.connect(null)) instanceof SocketException, "connect(null)");
            check(exchange(socket, "op").equals("op"), "after connect");
        }
        SSLSocket socket = (SSLSocket) factory().createSocket();
        refused(() -> socket.connect(new InetSocketAddress("127.0.0.1", 1)), "connect");
        check(socket.isClosed() && !socket.getSession().isValid(), "after a failed connect");
        refused(() -> socket.connect(new InetSocketAddress("127.0.0.1", port("ECHO"))), "connect again");
        System.out.println("calls passed on, and connect, checked");
    }

    interface Action {
        void run() throws Exception;
    }

    static int port(String name) {
        return Integer.parseInt(System.getenv("TLS_" + name + "_PORT"));
    }

    static SSLSocketFactory factory() {
        return (SSLSocketFactory) SSLSocketFactory.getDefault();
    }

    static SSLSocket layered(Faulty faulty, boolean autoClose) throws IOException {
        SSLSocket socket = (SSLSocket) factory().createSocket(faulty, "localhost", 443, autoClose);
        socket.setSoTimeout(60_000);
        return socket;
    }

    static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }

    /** What the action throws, with no plaintext anywhere in its messages. */
    static Throwable thrown(Action action) {
        try {
            action.run();
            return null;
        } catch (Throwable failed) {
            for (Throwable t = failed; t != null; t = t.getCause()) {
                check(!String.valueOf(t.getMessage()).contains("SECRET"), "plaintext in " + t);
            }
            return failed;
        }
    }

    static void refused(Action action, String what) {
        Throwable failed = thrown(action);
        check(failed instanceof IOException, what + ": " + failed);
    }

    static byte[] ascii(String text) {
        return text.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }

    static String exchange(SSLSocket socket, String text) throws IOException {
        socket.getOutputStream().write(ascii(text));
        byte[] back = new byte[text.length()];
        int got = socket.getInputStream().readNBytes(back, 0, back.length);
        return new String(back, 0, got, java.nio.charset.StandardCharsets.US_ASCII);
    }

    /** No data goes to a peer that failed the handshake the write or the read ran by itself. */
    static void implicit() throws IOException {
        for (boolean writing : new boolean[] {true, false}) {
            try (SSLSocket socket = (SSLSocket) factory().createSocket("localhost", port("DISTRUSTED"))) {
                refused(() -> {
                    if (writing) socket.getOutputStream().write(ascii("SECRETWRITE"));
                    else socket.getInputStream().read();
                }, "implicit handshake");
                SSLSession session = socket.getSession();
                check(!session.isValid(), "session of a failed handshake");
                say("implicit " + (writing ? "write" : "read") + ": refused, "
                        + session.getCipherSuite());
            }
        }
    }

    /** A second flush of the same bytes, as a generated close does, must still be an IOException. */
    static void repeated() throws IOException {
        Throwable failed = thrown(() -> {
            try (SSLSocket socket = (SSLSocket) factory().createSocket("localhost", port("DISTRUSTED"));
                    BufferedOutputStream out = new BufferedOutputStream(socket.getOutputStream())) {
                out.write(1);
                out.flush();
            }
        });
        check(failed instanceof SSLException, "buffered close: " + failed);
        try (SSLSocket socket = (SSLSocket) factory().createSocket("localhost", port("DISTRUSTED"))) {
            Throwable first = thrown(socket::startHandshake);
            Throwable second = thrown(() -> socket.getOutputStream().write(1));
            Throwable third = thrown(() -> socket.getOutputStream().write(1));
            // The failed handshake closed the socket.
            check(first instanceof SSLException && second instanceof SocketException, "refusals");
            check(socket.isClosed() && third != second, "a new exception each time");
        }
        // A JVM does not end a connection for this.
        if (COMPILED) {
            Faulty faulty = new Faulty(port("ECHO"));
            try (SSLSocket socket = layered(faulty, true)) {
                socket.startHandshake();
                faulty.write = new SSLException("scripted");
                Throwable first = thrown(() -> socket.getOutputStream().write(1));
                faulty.write = null;
                Throwable second = thrown(() -> socket.getOutputStream().write(1));
                Throwable third = thrown(() -> socket.getOutputStream().write(1));
                check(second != first && third != second, "a new exception each time");
                check(second.getCause() == first && third.getCause() == first, "the first is the cause");
                check(second.getClass() == first.getClass(), "the same class");
                second.addSuppressed(third);
            }
        }
        System.out.println("repeated failures are exceptions of their own");
    }

    /** A read that times out changes nothing. */
    static void timeouts() throws Exception {
        try (SSLSocket socket = layered(new Faulty(port("ECHO")), true)) {
            socket.startHandshake();
            socket.setSoTimeout(100);
            check(thrown(() -> socket.getInputStream().read()) instanceof SocketTimeoutException,
                    "read timeout");
            socket.setSoTimeout(60_000);
            check(exchange(socket, "cd").equals("cd"), "after a read timeout");
        }
        Faulty waiting = new Faulty(port("ECHO"));
        try (SSLSocket socket = layered(waiting, true)) {
            waiting.read = new SocketTimeoutException("scripted");
            check(thrown(socket::startHandshake) instanceof SocketTimeoutException, "read timeout");
            waiting.read = null;
            if (COMPILED) check(exchange(socket, "ef").equals("ef"), "retried handshake");
        }
        System.out.println("timeouts checked");
    }

    /** A write refused because of the socket's own state leaves the connection to be read. */
    static void afterShutdown() throws Exception {
        try (SSLSocket socket = layered(new Faulty(port("ECHO")), false)) {
            socket.startHandshake();
            OutputStream out = socket.getOutputStream();
            out.write(ascii("gh"));
            InputStream in = socket.getInputStream();
            check(in.read() == 'g', "first");
            socket.shutdownOutput();
            refused(() -> out.write(1), "write after shutdownOutput");
            refused(socket::getOutputStream, "stream after shutdownOutput");
            check(in.read() == 'h', "read after a refused write");
            check(socket.getSession().isValid(), "session after a refused write");
        }
        say("a refused write leaves reading");
    }

    static WeakReference<SSLSocket> dropped(Socket raw) throws IOException {
        SSLSocket socket = (SSLSocket) factory().createSocket(raw, "localhost", 443, true);
        socket.startHandshake();
        return new WeakReference<>(socket);
    }

    /** Dropping a layered socket is not closing it, so the caller's socket stays open. */
    static void abandoned() throws Exception {
        try (Socket raw = new Socket("localhost", port("ECHO"))) {
            WeakReference<SSLSocket> socket = dropped(raw);
            for (int i = 0; i < 50; i++) {
                System.gc();
                Thread.sleep(10);
            }
            check(socket.get() == null, "the dropped socket is still reachable");
            check(!raw.isClosed(), "the caller's socket was closed");
            raw.getOutputStream().write(0);
        }
        say("a dropped layered socket leaves the caller's open");
    }

    /**
     * A read that times out inside a handshake costs nothing where the call reports it.
     * getSession cannot, and closes the socket; shutdownOutput makes no handshake.
     */
    static void timeoutsByEntry() throws Exception {
        String[] entries = {"startHandshake", "read", "write", "getSession"};
        for (String entry : entries) {
            Faulty faulty = new Faulty(port("ECHO"));
            try (SSLSocket socket = layered(faulty, false)) {
                Action action = switch (entry) {
                    case "startHandshake" -> socket::startHandshake;
                    case "read" -> () -> socket.getInputStream().read();
                    case "write" -> () -> socket.getOutputStream().write(1);
                    default -> () -> socket.getSession();
                };
                faulty.read = new SocketTimeoutException("scripted");
                Throwable failed = thrown(action);
                faulty.read = null;
                check(failed instanceof SocketTimeoutException || entry.equals("getSession")
                        || !COMPILED, entry + ": " + failed);
                if (entry.equals("getSession")) check(socket.isClosed(), "open after " + entry);
                else if (COMPILED) check(exchange(socket, "ij").equals("ij"), "after " + entry);
            }
        }
        Faulty untouched = new Faulty(port("ECHO"));
        try (SSLSocket socket = layered(untouched, false)) {
            untouched.read = new SocketTimeoutException("scripted");
            socket.shutdownOutput();
            untouched.read = null;
            check(socket.isOutputShutdown() && !socket.isClosed(), "shutdownOutput before a handshake");
        }
        System.out.println("a timeout in each handshake checked");
    }

    static void connectAfterClose() throws Exception {
        Faulty faulty = new Faulty(port("ECHO"));
        SSLSocket socket = layered(faulty, false);
        socket.close();
        Throwable refused = thrown(() -> socket.connect(new InetSocketAddress("localhost", 1)));
        check(refused instanceof SocketException, "connect after close: " + refused);
        if (COMPILED) check(refused.getMessage().contains("closed"), refused.getMessage());
        faulty.close();
        System.out.println("connect after close checked");
    }

    static void named(SSLSocket socket, String host, int port) throws IOException {
        try (socket) {
            SSLSession session = socket.getSession();
            check(session.isValid(), "a session");
            if (COMPILED) {
                check(host.equals(session.getPeerHost()), host + ": " + session.getPeerHost());
                check(session.getPeerPort() == port, "port " + session.getPeerPort());
            }
        }
    }

    /** The peer a session names, for each way of making a socket. */
    static void peerNames() throws Exception {
        int port = port("ECHO");
        InetAddress loop = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        SSLSocketFactory factory = factory();
        named((SSLSocket) factory.createSocket("localhost", port), "localhost", port);
        named((SSLSocket) factory.createSocket("localhost", port, loop, 0), "localhost", port);
        named((SSLSocket) factory.createSocket("127.0.0.1", port), "127.0.0.1", port);
        named((SSLSocket) factory.createSocket(loop, port), "127.0.0.1", port);
        named((SSLSocket) factory.createSocket(loop, port, loop, 0), "127.0.0.1", port);
        named((SSLSocket) factory.createSocket(new Socket(loop, port), "localhost", port, true),
                "localhost", port);
        named((SSLSocket) factory.createSocket(new Socket(loop, port), null, port, true),
                "127.0.0.1", port);
        for (InetSocketAddress address : new InetSocketAddress[] {
                new InetSocketAddress("localhost", port), new InetSocketAddress(loop, port)}) {
            SSLSocket socket = (SSLSocket) factory.createSocket();
            socket.connect(address);
            named(socket, address.getHostString().equals("localhost") ? "localhost" : "127.0.0.1",
                    port);
        }
        try (SSLSocket socket = (SSLSocket) factory.createSocket("localhost", port("DISTRUSTED"))) {
            SSLSession session = socket.getSession();
            check(!session.isValid(), "refused");
            if (COMPILED) {
                check("localhost".equals(session.getPeerHost()), "host " + session.getPeerHost());
                check(session.getPeerPort() == port("DISTRUSTED"), "port");
            }
        }
        System.out.println("the peer each session names checked");
    }

    /**
     * close() reports no IOException, of close_notify or of the transport, and what is unchecked as it
     * is. It asks the transport once, and a later close asks for nothing.
     */
    static void duringClose() throws Exception {
        for (String call : new String[] {"close", "write"}) {
            for (boolean shaken : new boolean[] {true, false}) {
                for (Throwable fault : faults()) {
                    // Without a handshake there is no close_notify to write.
                    if (call.equals("write") && !shaken) continue;
                    Failing transport = new Failing(port("ECHO"));
                    SSLSocket socket = over(transport, "localhost", true);
                    if (shaken) socket.startHandshake();
                    SSLSession session = shaken ? socket.getSession() : null;
                    transport.arm(call, fault, 0);
                    Throwable failed = thrown(socket::close);
                    String what = call + " in close, " + shaken + ", " + fault;
                    check(failed == (fault instanceof IOException ? null : fault), what + ": " + failed);
                    check(socket.isClosed(), what + ": not closed");
                    // A close_notify that could not be sent leaves the session as it was.
                    check(session == null || session.isValid(), what + ": the session");
                    check(call.equals("close") ? transport.asked == 1 : transport.raw.isClosed(),
                            what + ": the transport");
                    int asked = transport.asked;
                    socket.close();
                    check(transport.asked == asked, what + ": the second close asked again");
                    transport.disarm();
                    transport.raw.close();
                }
            }
        }
        System.out.println("failures during close checked");
    }

    public static void main(String[] args) throws Exception {
        timeoutsByEntry();
        connectAfterClose();
        peerNames();
        implicit();
        repeated();
        timeouts();
        afterShutdown();
        abandoned();
        passedOn();
        duringClose();
    }
}

/** This library's own rules; nothing is compared. */
class TlsFailuresRules extends TlsFailures {
    /** What createSocket asks: a failure makes no socket, and the caller's stays open. */
    static void atCreation() throws Exception {
        for (String call : new String[] {"getInputStream", "getOutputStream", "isConnected", "isClosed",
                "getInetAddress", "getPort"}) {
            boolean stream = call.endsWith("Stream");
            for (Throwable fault : stream ? faults() : unchecked()) {
                Failing transport = new Failing(port("ECHO"));
                transport.arm(call, fault, 0);
                // A null host, so that the address is asked too.
                Throwable failed = thrown(() -> factory().createSocket(transport, null, 443, true));
                check(failed == fault, call + " at creation: " + failed);
                check(!transport.raw.isClosed(), call + " closed the caller's socket");
                transport.disarm();
                try (SSLSocket socket = over(transport, "localhost", true)) {
                    check(exchange(socket, "ij").equals("ij"), "a socket after " + call);
                }
                transport.raw.close();
            }
        }
    }

    /** Every operation of a connection that a failed transport ended refuses. */
    static void over(SSLSocket socket, SSLSession session, String what) throws IOException {
        refused(() -> socket.getOutputStream().write(1), what + ": write");
        refused(() -> socket.getOutputStream().flush(), what + ": flush");
        refused(() -> socket.getInputStream().read(), what + ": read");
        refused(socket::startHandshake, what + ": startHandshake");
        refused(socket::shutdownInput, what + ": shutdownInput");
        refused(socket::shutdownOutput, what + ": shutdownOutput");
        refused(socket::shutdownInput, what + ": shutdownInput again");
        check(!socket.isInputShutdown() && !socket.isOutputShutdown(), what + ": shut flags");
        SSLSession now = socket.getSession();
        check(now != null && !now.isValid(), what + ": getSession");
        check(session == null || !session.isValid(), what + ": the session held");
        socket.close();
    }

    /** What an operation asks of an established connection's transport. */
    static void duringOperations() throws Exception {
        String[][] calls = {
            {"write", "write"}, {"flush", "write"}, {"read", "read"}, {"shutdownOutput", "shutdownOutput"},
            {"shutdownInput", "shutdownInput"}, {"isConnected", "write"}, {"isConnected", "read"},
            {"isConnected", "flush"}, {"isConnected", "shutdownInput"},
        };
        for (String[] call : calls) {
            for (Throwable fault : call[0].equals("isConnected") ? unchecked() : faults()) {
                // A read that timed out ends nothing: timeouts() has it.
                if (call[0].equals("read") && fault instanceof SocketTimeoutException) continue;
                Failing transport = new Failing(port("ECHO"));
                SSLSocket socket = over(transport, "localhost", true);
                socket.startHandshake();
                SSLSession session = socket.getSession();
                check(exchange(socket, "kl").equals("kl"), "echo");
                Action action = switch (call[1]) {
                    case "write" -> () -> socket.getOutputStream().write(1);
                    case "flush" -> () -> socket.getOutputStream().flush();
                    case "read" -> () -> socket.getInputStream().read();
                    case "shutdownOutput" -> socket::shutdownOutput;
                    default -> socket::shutdownInput;
                };
                transport.arm(call[0], fault, 0);
                Throwable failed = thrown(action);
                transport.disarm();
                String what = call[0] + " in " + call[1] + " " + fault;
                check(failed == fault, what + ": " + failed);
                refused(action, what + ": retry");
                over(socket, session, what);
                socket.close();
            }
        }
    }

    /**
     * A handshake is over when its output is sent. The second write and flush here are the
     * client's last, after the library has finished.
     */
    static void duringHandshake() throws Exception {
        for (String call : new String[] {"write", "flush", "read"}) {
            for (int after = 0; after < (call.equals("read") ? 1 : 2); after++) {
                for (Throwable fault : faults()) {
                    if (call.equals("read") && fault instanceof SocketTimeoutException) continue;
                    for (boolean bySession : new boolean[] {false, true}) {
                        Failing transport = new Failing(port("ECHO"));
                        SSLSocket socket = over(transport, "localhost", true);
                        transport.arm(call, fault, after);
                        SSLSession[] got = new SSLSession[1];
                        Throwable failed = thrown(bySession ? () -> got[0] = socket.getSession()
                                : socket::startHandshake);
                        check(transport.asked == 1, call + " " + after + " was not asked");
                        transport.disarm();
                        String what = call + " " + after + " in the handshake " + fault;
                        // getSession throws only an Error, the first time.
                        if (bySession && !(fault instanceof Error)) {
                            check(failed == null && !got[0].isValid()
                                    && got[0].getCipherSuite().equals("SSL_NULL_WITH_NULL_NULL"),
                                    what + ": " + failed);
                        } else {
                            check(failed == fault, what + ": " + failed);
                        }
                        over(socket, null, what);
                        check(socket.getSession() != null, what + ": null session");
                        socket.close();
                    }
                }
            }
        }
    }

    /** The flush after close_notify fails as the write does. */
    static void flushDuringClose() throws Exception {
        for (Throwable fault : faults()) {
            Failing transport = new Failing(port("ECHO"));
            SSLSocket socket = over(transport, "localhost", true);
            socket.startHandshake();
            transport.arm("flush", fault, 0);
            Throwable failed = thrown(socket::close);
            check(failed == (fault instanceof IOException ? null : fault), "flush in close: " + failed);
            check(transport.raw.isClosed() && socket.isClosed(), "not closed");
            socket.close();
        }
    }

    /** Any failure of the transport ends the connection: nothing later is written or returned. */
    static void transportFailures() throws Exception {
        Throwable[] faults = {
            new RuntimeException("stream"), new AssertionError("stream"), new IOException("stream")
        };
        for (Throwable fault : faults) {
            for (boolean inWrite : new boolean[] {true, false}) {
                Faulty faulty = new Faulty(port("ECHO"));
                SSLSocket socket = layered(faulty, true);
                socket.startHandshake();
                SSLSession session = socket.getSession();
                check(exchange(socket, "ab").equals("ab"), "echo");
                if (inWrite) {
                    faulty.write = fault;
                    Throwable lost = thrown(() -> socket.getOutputStream().write(ascii("AAAA")));
                    check(lost == fault, "write");
                    faulty.write = null;
                } else {
                    faulty.read = fault;
                    Throwable lost = thrown(() -> socket.getInputStream().read());
                    check(lost == fault, "read");
                    faulty.read = null;
                }
                int before = faulty.written;
                refused(() -> socket.getOutputStream().write(ascii("BB")), "write after");
                refused(() -> socket.getInputStream().read(), "read after");
                refused(socket::startHandshake, "handshake after");
                refused(() -> socket.getOutputStream().flush(), "flush after");
                refused(socket::shutdownOutput, "shutdown after");
                check(!session.isValid(), "session after");
                socket.close();
                check(faulty.written == before, "bytes written after the failure");
            }
            Faulty faulty = new Faulty(port("ECHO"));
            try (SSLSocket socket = layered(faulty, true)) {
                faulty.read = fault;
                check(thrown(socket::startHandshake) == fault, "handshake");
                faulty.read = null;
                refused(socket::startHandshake, "handshake again");
            }
        }
    }

    /** A write that times out loses records, so the handshake that sent it is over. */
    static void lostRecord() throws Exception {
        Faulty sending = new Faulty(port("ECHO"));
        try (SSLSocket socket = layered(sending, true)) {
            sending.write = new SocketTimeoutException("scripted");
            check(thrown(socket::startHandshake) instanceof SocketTimeoutException, "write timeout");
            sending.write = null;
            Throwable again = thrown(socket::startHandshake);
            check(again instanceof SSLException, "handshake after a lost record: " + again);
        }
    }

    /** A notification that could not be sent stays unsent however often it is asked for. */
    static void lostNotification() throws Exception {
        Faulty faulty = new Faulty(port("ECHO"));
        try (SSLSocket socket = layered(faulty, false)) {
            socket.startHandshake();
            faulty.write = new IOException("scripted");
            Throwable lost = thrown(socket::shutdownOutput);
            check(lost instanceof IOException, "shutdownOutput: " + lost);
            faulty.write = null;
            refused(socket::shutdownOutput, "shutdownOutput again");
            check(!socket.isOutputShutdown(), "output is not shut down");
            refused(() -> socket.getOutputStream().flush(), "flush");
        }
        faulty.close();
    }

    /** A second close ends a first one that waits to write its close_notify. */
    static void secondClose() throws Exception {
        Faulty faulty = new Faulty(port("ECHO"));
        SSLSocket socket = layered(faulty, true);
        socket.startHandshake();
        faulty.block = true;
        Throwable[] first = new Throwable[1];
        Thread closing = new Thread(() -> first[0] = thrown(socket::close));
        closing.setDaemon(true);
        closing.start();
        faulty.blocked.await();
        socket.close();
        closing.join(60_000);
        check(!closing.isAlive(), "the first close still waits");
        check(first[0] == null, "the first close threw " + first[0]);
    }

    static void ends() throws Exception {
        try (SSLSocket socket = (SSLSocket) factory().createSocket("localhost", port("CLOSING"))) {
            socket.setSoTimeout(60_000);
            check(thrown(socket::startHandshake) instanceof SSLException, "end in the handshake");
            check(!socket.getSession().isValid(), "session");
        }
        try (SSLSocket socket = (SSLSocket) factory().createSocket("localhost", port("TRUNCATE"))) {
            socket.setSoTimeout(60_000);
            socket.startHandshake();
            socket.getOutputStream().write(ascii("SECRETOFOURS"));
            // Nothing between this read and the failing one, so the peer's bytes are at hand.
            check(socket.getInputStream().readNBytes(14).length == 14, "data");
            Throwable end = thrown(() -> socket.getInputStream().read());
            check(end instanceof SSLException, "truncation: " + end);
            thrown(() -> socket.getOutputStream().write(ascii("SECRETOFOURS")));
        }
    }

    /** Once the peer's end is read, it stays read, though the connection fails afterwards. */
    static void afterTheEnd() throws Exception {
        Faulty faulty = new Faulty(port("ENDED"));
        try (SSLSocket socket = layered(faulty, true)) {
            InputStream in = socket.getInputStream();
            check(in.readNBytes(6).length == 6 && in.read() == -1, "the end");
            faulty.write = new IOException("scripted");
            thrown(() -> socket.getOutputStream().write(1));
            faulty.write = null;
            check(in.read() == -1, "the end after a failure");
            check(in.available() == 0, "nothing left after a failure");
        }
    }

    /** A close by another thread, at each point an operation can meet one, ends it as closed. */
    static void closedMeanwhile() throws Exception {
        for (String when : new String[] {"last flight", "flush", "available"}) {
            Faulty faulty = new Faulty(port("ECHO"));
            SSLSocket socket = layered(faulty, true);
            Throwable failed;
            if (when.equals("last flight")) {
                faulty.flushing = socket::close;
                failed = thrown(socket::startHandshake);
            } else {
                socket.startHandshake();
                InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream();
                faulty.asking = socket::close;
                failed = thrown(when.equals("flush") ? out::flush : () -> in.available());
            }
            check(socket.isClosed(), when + ": not closed");
            check(failed instanceof SocketException, when + ": " + failed);
            socket.close();
        }
    }

    public static void main(String[] args) throws Exception {
        if (!COMPILED) {
            return;
        }
        quiet = true;
        implicit();
        afterShutdown();
        abandoned();
        afterTheEnd();
        closedMeanwhile();
        transportFailures();
        lostRecord();
        lostNotification();
        secondClose();
        ends();
        atCreation();
        duringOperations();
        duringHandshake();
        flushDuringClose();
    }
}

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Each way a handshake ends by this side's doing, against the peers of tests/tls/alerts.py. A line
 * holds the case, what the program got and what the peer saw.
 */
public class TlsAlerts {
    /** A socket of the program's own, whose output goes through its own stream. */
    static final class Own extends Socket {
        /** Whether each write after the first throws. */
        private final boolean failing;

        Own(int port, boolean failing) throws IOException {
            super("127.0.0.1", port);
            this.failing = failing;
        }

        OutputStream raw() throws IOException {
            return super.getOutputStream();
        }

        @Override
        public OutputStream getOutputStream() throws IOException {
            // Buffered: what is written reaches the socket only when flushed.
            return new BufferedOutputStream(super.getOutputStream()) {
                private int writes;

                @Override
                public void write(byte[] bytes, int offset, int length) throws IOException {
                    if (failing && ++writes > 1) {
                        throw new IllegalStateException("the program's stream refuses");
                    }
                    super.write(bytes, offset, length);
                }
            };
        }
    }

    public static void main(String[] args) throws Exception {
        var factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        int port = Integer.parseInt(System.getenv("TLS_PORT"));
        for (var name : System.getenv("TLS_CASES").split(",")) {
            var plain = switch (name.substring(0, name.indexOf('/'))) {
                case "own-socket" -> new Own(port, false);
                case "own-socket-fails" -> new Own(port, true);
                default -> new Socket("127.0.0.1", port);
            };
            String got;
            try (plain) {
                send(plain, name);
                plain.setSoTimeout(name.startsWith("time-limit/") ? 300 : 60_000);
                got = handshake(factory, plain, name, port);
            }
            System.out.println(name + "\t" + got + "\t" + seen(port, name));
            System.out.flush();
        }
    }

    private static String handshake(SSLSocketFactory factory, Socket plain, String name, int port) {
        var peer = name.startsWith("name-before-output/") ? "not_a_host" : "localhost";
        try (var socket = (SSLSocket) factory.createSocket(plain, peer, port, true)) {
            if (name.startsWith("after-")) {
                return afterHandshake(socket, plain, port, name);
            }
            if (name.startsWith("close-during/")) {
                return closeDuring(socket, port, name);
            }
            try {
                socket.startHandshake();
                return "accepted";
            } catch (IOException first) {
                if (name.startsWith("time-limit/")) {
                    // The connection goes on: the same limit ends the next try.
                    try {
                        socket.startHandshake();
                    } catch (IOException second) {
                        return describe(first) + " then " + describe(second);
                    }
                }
                return describe(first);
            }
        } catch (Exception failed) {
            return describe(failed);
        }
    }

    /** The peer breaks the connection once the handshake is done; a read, then a write. */
    private static String afterHandshake(SSLSocket socket, Socket plain, int port, String name)
            throws Exception {
        socket.startHandshake();
        var output = socket.getOutputStream();
        var writer = new Thread(() -> {
            try {
                var block = new byte[16384];
                for (int i = 0; i < 1024; i++) {
                    output.write(block);
                }
            } catch (IOException ended) {
                // Which of the writer's calls finds the failure depends on the buffers.
            }
        });
        if (name.startsWith("after-while-writing/")) {
            plain.setSendBufferSize(4096);
            writer.start();
            // The peer reads nothing yet, so the writer is soon waiting.
            Thread.sleep(500);
        }
        ask(port, "go " + name);
        var read = "read " + outcome(() -> socket.getInputStream().read());
        if (writer.getState() != Thread.State.NEW) {
            writer.join();
            return read;
        }
        // One case only reads, so its alert is the failed read's to send.
        if (name.startsWith("after-record-too-long/")) {
            return read;
        }
        return read + " then write " + outcome(() -> output.write(1));
    }

    interface Call {
        void run() throws IOException;
    }

    private static String outcome(Call call) {
        try {
            call.run();
            return "returned";
        } catch (IOException failed) {
            return describe(failed);
        }
    }

    private static String closeDuring(SSLSocket socket, int port, String name) throws Exception {
        var outcome = new AtomicReference<String>("accepted");
        var other = new Thread(() -> {
            try {
                socket.startHandshake();
            } catch (IOException failed) {
                outcome.set(failed.getClass().getName());
            }
        });
        other.start();
        ask(port, "hello " + name);
        socket.close();
        other.join();
        return outcome.get();
    }

    private static String describe(Exception failed) {
        return failed.getClass().getName() + ": " + String.valueOf(failed.getMessage()).replace('\n', ' ');
    }

    private static void send(Socket socket, String line) throws IOException {
        // Not through a subclass's stream, which counts the client's writes.
        OutputStream out = socket instanceof Own own ? own.raw() : socket.getOutputStream();
        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
    }

    private static String seen(int port, String name) throws IOException {
        return ask(port, "seen " + name);
    }

    private static String ask(int port, String question) throws IOException {
        try (var control = new Socket("127.0.0.1", port)) {
            control.getOutputStream().write((question + "\n").getBytes(StandardCharsets.UTF_8));
            InputStream in = control.getInputStream();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

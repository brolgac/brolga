import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * One client's messages and their echoes, over a plain {@code Socket} or a blocking
 * {@code SocketChannel}.
 *
 * <p>{@code serve PORTFILE} is the echo: a connection says how long its messages are, and gets each
 * one back once it has it whole. {@code socket|channel PORT SIZE SKIP SECONDS} is the client, which
 * checks every echo and reports the ones of the measured seconds.
 */
public final class ChannelExchange {
    private final byte[] message;
    private final byte[] echo;
    private long[] took = new long[1 << 12];
    private int count;
    private long sent;

    private ChannelExchange(int size) {
        message = new byte[size];
        echo = new byte[size];
        for (int i = 0; i < size; i++) {
            message[i] = (byte) (i * 31);
        }
    }

    public static void main(String[] args) throws IOException {
        if (args[0].equals("serve")) {
            serve(Path.of(args[1]));
            return;
        }
        InetSocketAddress server = new InetSocketAddress(
                InetAddress.getLoopbackAddress(), Integer.parseInt(args[1]));
        int size = Integer.parseInt(args[2]);
        long skip = Long.parseLong(args[3]) * 1_000_000_000L;
        long measure = Long.parseLong(args[4]) * 1_000_000_000L;
        ChannelExchange exchange = new ChannelExchange(size);
        switch (args[0]) {
            case "socket" -> exchange.overSocket(server, skip, measure);
            case "channel" -> exchange.overChannel(server, skip, measure);
            default -> throw new IllegalArgumentException(args[0]);
        }
        exchange.report(args[0], measure);
    }

    private static void serve(Path portFile) throws IOException {
        try (ServerSocket server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress())) {
            Files.writeString(portFile, server.getLocalPort() + "\n");
            while (true) {
                try (Socket socket = server.accept()) {
                    socket.setTcpNoDelay(true);
                    DataInputStream in = new DataInputStream(socket.getInputStream());
                    byte[] bytes = new byte[in.readInt()];
                    while (in.readNBytes(bytes, 0, bytes.length) == bytes.length) {
                        socket.getOutputStream().write(bytes);
                    }
                }
            }
        }
    }

    /** Numbers the next message, so that an old echo cannot pass for its own. */
    private void number() {
        sent++;
        for (int i = 0; i < 8 && i < message.length; i++) {
            message[i] = (byte) (sent >>> 8 * i);
        }
    }

    private void record(long start, long skip, long from) throws IOException {
        long now = System.nanoTime();
        if (!Arrays.equals(message, echo)) {
            throw new IOException("a wrong echo of message " + sent);
        }
        if (from - start >= skip) {
            if (count == took.length) {
                took = Arrays.copyOf(took, count * 2);
            }
            took[count++] = now - from;
        }
    }

    private void overSocket(InetSocketAddress server, long skip, long measure) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(server);
            socket.setTcpNoDelay(true);
            new DataOutputStream(socket.getOutputStream()).writeInt(message.length);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            long start = System.nanoTime();
            for (long from = start; from - start < skip + measure; from = System.nanoTime()) {
                number();
                out.write(message);
                if (in.readNBytes(echo, 0, echo.length) != echo.length) {
                    throw new IOException("closed in an echo");
                }
                record(start, skip, from);
            }
        }
    }

    private void overChannel(InetSocketAddress server, long skip, long measure)
            throws IOException {
        try (SocketChannel channel = SocketChannel.open()) {
            channel.connect(server);
            channel.setOption(StandardSocketOptions.TCP_NODELAY, true);
            ByteBuffer size = ByteBuffer.allocate(4).putInt(0, message.length);
            while (size.hasRemaining()) {
                channel.write(size);
            }
            ByteBuffer out = ByteBuffer.wrap(message);
            ByteBuffer in = ByteBuffer.wrap(echo);
            long start = System.nanoTime();
            for (long from = start; from - start < skip + measure; from = System.nanoTime()) {
                number();
                out.clear();
                while (out.hasRemaining()) {
                    channel.write(out);
                }
                in.clear();
                while (in.hasRemaining()) {
                    if (channel.read(in) < 0) {
                        throw new IOException("closed in an echo");
                    }
                }
                record(start, skip, from);
            }
        }
    }

    private void report(String api, long measure) throws IOException {
        if (count == 0) {
            throw new IOException("no echo in the window");
        }
        Arrays.sort(took, 0, count);
        double rate = count * 1e9 / measure;
        System.out.printf(
                "%s %d bytes: %.0f round trips/s, %.1f MB/s each way, p50 %.4f ms, p90 %.4f ms, "
                        + "p99.9 %.4f ms, max %.3f ms%n",
                api, message.length, rate, rate * message.length / 1e6, at(0.5), at(0.9),
                at(0.999), at(1));
    }

    private double at(double part) {
        return took[Math.min(count - 1, (int) (count * part))] / 1e6;
    }
}

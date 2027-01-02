import java.io.File;
import java.io.IOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.channels.spi.SelectorProvider;

// SocketChannel.open(SocketAddress): what it returns, what it throws, and that a channel it does
// not return is closed. With the argument "failing", run under failing_sockets.c.
public class ChannelOpen {
    static class Other extends SocketAddress {}

    static class Sub extends InetSocketAddress {
        Sub(InetAddress address, int port) { super(address, port); }
    }

    record Case(String name, SocketAddress to) {}

    static int files() {
        // Linux and macOS each list a process's descriptors in one of these.
        String[] linux = new File("/proc/self/fd").list();
        return (linux != null ? linux : new File("/dev/fd").list()).length;
    }

    static String attempt(SocketAddress to, boolean interrupt) {
        if (interrupt) Thread.currentThread().interrupt();
        String outcome;
        try (var channel = SocketChannel.open(to)) {
            outcome = "open " + channel.isOpen() + " " + channel.isConnected() + " "
                    + channel.isConnectionPending() + " " + channel.isBlocking();
        } catch (Exception e) {
            outcome = e.getClass().getName() + ": " + e.getMessage();
        }
        return outcome + " interrupted " + Thread.interrupted();
    }

    /** One line for the outcome, and one for the descriptors that 20 more attempts keep. */
    static void show(Case c, boolean interrupt) {
        String name = (interrupt ? "interrupted " : "") + c.name();
        System.out.println(name + " -> " + attempt(c.to(), interrupt));
        int before = files();
        for (int i = 0; i < 20; i++) attempt(c.to(), interrupt);
        int kept = files() - before;
        System.out.println(name + " kept " + (kept < 20 ? "none" : kept));
    }

    static ServerSocketChannel listen(InetAddress at, int backlog) throws IOException {
        return ServerSocketChannel.open().bind(new InetSocketAddress(at, 0), backlog);
    }

    static void drain(ServerSocketChannel server) throws IOException {
        server.configureBlocking(false);
        for (var peer = server.accept(); peer != null; peer = server.accept()) peer.close();
        server.configureBlocking(true);
    }

    static void carries(SocketAddress to, ServerSocketChannel server) throws IOException {
        try (var channel = SocketChannel.open(to); var peer = server.accept()) {
            var bytes = ByteBuffer.allocate(1);
            channel.write(ByteBuffer.wrap(new byte[] {7}));
            peer.read(bytes);
            System.out.println("sent " + bytes.get(0));
            peer.write(ByteBuffer.wrap(new byte[] {8}));
            channel.read(bytes.clear());
            System.out.println("received " + bytes.get(0));
            System.out.println("remote " + channel.getRemoteAddress().equals(server.getLocalAddress())
                    + " local " + channel.getLocalAddress().equals(peer.getRemoteAddress())
                    + " provider " + (channel.provider() == SelectorProvider.provider())
                    + " socket " + channel.socket().isConnected() + " " + (channel.socket().getChannel() == channel));
        }
    }

    /** A listener whose queue is full answers no further connect, so the next one waits. */
    static void interruptedWhileWaiting(boolean virtual) throws Exception {
        try (var full = listen(InetAddress.getLoopbackAddress(), 1);
                var first = SocketChannel.open(full.getLocalAddress());
                var second = SocketChannel.open(full.getLocalAddress())) {
            var to = full.getLocalAddress();
            // The first wait of a virtual thread can open descriptors that stay.
            waitAndInterrupt(to, virtual);
            int before = files();
            for (int i = 0; i < 5; i++) waitAndInterrupt(to, virtual);
            int kept = files() - before;
            System.out.println((virtual ? "virtual" : "platform") + " waiting kept " + (kept < 5 ? "none" : kept));
            System.out.println((virtual ? "virtual" : "platform") + " waiting -> " + waitAndInterrupt(to, virtual));
        }
    }

    static String waitAndInterrupt(SocketAddress to, boolean virtual) throws InterruptedException {
        var out = new String[1];
        Runnable action = () -> {
            try (var channel = SocketChannel.open(to)) {
                out[0] = "open";
            } catch (Exception e) {
                out[0] = e.getClass().getName() + ": " + e.getMessage();
            }
            out[0] += " interrupted " + Thread.currentThread().isInterrupted();
        };
        var worker = virtual ? Thread.ofVirtual().start(action) : Thread.ofPlatform().start(action);
        Thread.sleep(100);
        boolean waiting = worker.isAlive();
        worker.interrupt();
        worker.join();
        return "waited " + waiting + " " + out[0];
    }

    public static void main(String[] args) throws Exception {
        var loopback = InetAddress.getLoopbackAddress();
        var server = listen(loopback, 100);
        var at = (InetSocketAddress) server.getLocalAddress();
        var closed = listen(loopback, 1);
        var refused = closed.getLocalAddress();
        closed.close();
        var unresolved = new Case("unresolved", InetSocketAddress.createUnresolved("unknown", 7));
        var other = new Case("other type", new Other());
        var none = new Case("null", null);

        if (args.length > 0) {
            attempt(at, false);
            var connects = new Case("loopback", at);
            // A failed close of a socket is not reported here, as it is on a JVM. So suppressed
            // exceptions are not printed, and a refused connect is left out where close fails.
            for (String failure : new String[] {"fail_close", "fail_socket"}) {
                var marker = new File(failure);
                marker.createNewFile();
                System.out.println(failure);
                if (failure.equals("fail_socket")) {
                    show(connects, false);
                    show(new Case("refused", refused), false);
                }
                show(unresolved, false);
                show(other, false);
                show(none, false);
                // Interrupted, as a JVM reports the failed close of a channel it returns.
                show(connects, true);
                marker.delete();
                drain(server);
            }
            server.close();
            return;
        }

        var cases = new Case[] {
            new Case("loopback", at),
            new Case("wildcard", new InetSocketAddress(InetAddress.ofLiteral("0.0.0.0"), at.getPort())),
            new Case("name", new InetSocketAddress("localhost", at.getPort())),
            new Case("subclass", new Sub(at.getAddress(), at.getPort())),
            new Case("refused", refused),
            new Case("port 0", new InetSocketAddress(loopback, 0)),
            unresolved,
            other,
            none,
        };
        attempt(at, false);
        attempt(refused, false);
        drain(server);
        for (boolean interrupt : new boolean[] {false, true}) {
            for (var c : cases) {
                show(c, interrupt);
                drain(server);
            }
        }
        carries(at, server);
        try (var six = listen(InetAddress.ofLiteral("::1"), 10)) {
            carries(six.getLocalAddress(), six);
        } catch (IOException e) {
            System.out.println("no IPv6 " + e.getClass().getName());
        }
        server.close();
        interruptedWhileWaiting(false);
        interruptedWhileWaiting(true);
    }
}

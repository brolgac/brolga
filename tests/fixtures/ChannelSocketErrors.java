import java.io.*;
import java.net.*;
import java.nio.channels.*;

/** Errors of a server socket, and of the socket and streams that a channel hands out. */
public class ChannelSocketErrors {
    interface Step { Object run() throws Exception; }

    static void show(String what, Step step) {
        try {
            System.out.println(what + ": " + step.run());
        } catch (Exception e) {
            System.out.println(what + ": " + e);
        }
    }

    public static void main(String[] args) throws Exception {
        for (int port : new int[] {-1, 65536}) show("port " + port, () -> new ServerSocket(port, 1, null));
        InetAddress local = InetAddress.getLoopbackAddress();
        try (ServerSocketChannel listener = ServerSocketChannel.open().bind(new InetSocketAddress(local, 0))) {
            show("port in use", () -> new ServerSocket(listener.socket().getLocalPort(), 1, local));
            SocketChannel fresh = SocketChannel.open();
            show("in, unconnected", () -> fresh.socket().getInputStream());
            show("out, unconnected", () -> fresh.socket().getOutputStream());
            fresh.close();
            show("in, closed unconnected", () -> fresh.socket().getInputStream());
            show("out, closed unconnected", () -> fresh.socket().getOutputStream());
            SocketChannel one = SocketChannel.open();
            one.connect(new InetSocketAddress(local, listener.socket().getLocalPort()));
            SocketChannel other = listener.accept();
            other.write(java.nio.ByteBuffer.wrap(new byte[5]));
            InputStream in = one.socket().getInputStream();
            OutputStream out = one.socket().getOutputStream();
            in.read();
            show("available", in::available);
            show("read nothing", () -> in.read(new byte[0]));
            show("read, bad range", () -> in.read(new byte[2], 1, 2));
            show("write, bad range", () -> { out.write(new byte[2], 1, 2); return "written"; });
            one.shutdownInput();
            show("available, input shut", in::available);
            show("in, input shut", () -> one.socket().getInputStream());
            one.shutdownOutput();
            show("out, output shut", () -> one.socket().getOutputStream());
            show("write, output shut", () -> { out.write(1); return "written"; });
            one.close();
            show("available, closed", in::available);
            show("in, closed", () -> one.socket().getInputStream());
            show("out, closed", () -> one.socket().getOutputStream());
            other.close();
        }
    }
}

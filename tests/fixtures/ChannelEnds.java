import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;

public class ChannelEnds {
    static void run(boolean reset, boolean send) throws Exception {
        try (var s = ServerSocketChannel.open(); var c = SocketChannel.open()) {
            s.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            c.connect(s.getLocalAddress());
            var p = s.accept();
            var b = ByteBuffer.allocate(5);
            if (send) {
                p.write(ByteBuffer.wrap(new byte[]{3}));
                System.out.println(c.read(b) + " " + b.get(0));
            }
            if (reset) {
                p.setOption(StandardSocketOptions.SO_LINGER, 0);
                p.close();
            } else {
                p.shutdownOutput().shutdownOutput();
            }
            System.out.println(c.read(ByteBuffer.allocate(0)));
            for (int i = 0; i < 2; i++) {
                try { System.out.println(c.read(b)); }
                catch (SocketException failure) { System.out.println(failure.getClass().getName()); }
            }
            System.out.println(c.isOpen() + " " + b.position());
            if (!reset) {
                c.write(ByteBuffer.wrap(new byte[]{4}));
                System.out.println(p.read(b.clear()) + " " + b.get(0));
                c.shutdownInput().shutdownInput();
                System.out.println(c.read(b) + " " + c.read(ByteBuffer.allocate(0)));
                var stream = c.socket().getOutputStream();
                c.socket().shutdownOutput();
                c.shutdownOutput();
                for (int n = 0; n < 2; n++) {
                    try { c.write(ByteBuffer.allocate(n)); }
                    catch (ClosedChannelException ex) { System.out.println(ex.getClass().getName()); }
                }
                System.out.println(c.socket().isInputShutdown() + " " + c.socket().isOutputShutdown());
                stream.close();
                System.out.println(c.isOpen());
                p.close();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        for (boolean send : new boolean[]{true, false}) {
            run(false, send);
            run(true, send);
        }
    }
}

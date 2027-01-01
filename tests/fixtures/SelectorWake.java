import java.net.*;
import java.nio.channels.*;
import java.util.concurrent.CountDownLatch;
import static java.nio.channels.SelectionKey.*;

public class SelectorWake {

    static void waitWith(String mode, boolean virtual) throws Exception {
        try (var s = Selector.open(); var l = ServerSocketChannel.open(); var added = SocketChannel.open()) {
            l.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            l.configureBlocking(false);
            added.configureBlocking(false);
            var k = l.register(s, OP_ACCEPT);
            s.wakeup().wakeup();
            if (virtual) s.selectNow(x -> {});
            else s.selectNow();
            CountDownLatch start = new CountDownLatch(1);
            Runnable run = () -> {
                try {
                    synchronized (s) {
                        start.countDown();
                        int n = virtual ? s.select(x -> {}, 0) : s.select();
                        System.out.println(mode + " " + n + " " + Thread.currentThread().isInterrupted());
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            };
            Thread t = virtual ? Thread.startVirtualThread(run) : Thread.ofPlatform().start(run);
            start.await();
            var selected = s.selectedKeys();
            Thread witness = new Thread(() -> { synchronized (selected) {} });
            // An early witness can finish before selection takes its second monitor.
            while (true) {
                witness.start();
                while (witness.getState() == Thread.State.RUNNABLE) Thread.yield();
                if (witness.getState() == Thread.State.BLOCKED) break;
                if (!t.isAlive()) throw new AssertionError();
                witness = new Thread(() -> { synchronized (selected) {} });
            }
            switch (mode) {
                case "interrupt" -> t.interrupt();
                case "close" -> s.close();
                default -> {
                    var it = s.keys().iterator();
                    // Keep registration concurrent without introducing a second ready source.
                    added.register(s, 0);
                    if (!it.hasNext()) throw new AssertionError();
                    it.next();
                    if (mode.equals("cancel")) k.cancel();
                    if (mode.equals("channel")) l.close();
                    if (mode.equals("interest")) {
                        k.interestOps(0);
                        try (var peer = SocketChannel.open()) {
                            peer.connect(l.getLocalAddress());
                            s.wakeup();
                        }
                    } else s.wakeup();
                }
            }
            t.join();
            witness.join();
            if (mode.equals("interest")) {
                System.out.println((virtual ? "action " : "set ") + k.readyOps() + " " + selected.size());
                selected.clear();
                added.close();
                System.out.println("next " + s.selectNow());
            }
            System.out.println(k.isValid() + " " + s.isOpen() + " " + selected.size());
        }
    }

    public static void main(String[] args) throws Exception {
        for (String mode : new String[]{"cancel", "channel", "interest", "interrupt", "close"}) {
            waitWith(mode, false);
            waitWith(mode, true);
        }
    }
}

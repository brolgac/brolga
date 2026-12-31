import java.net.*;
import java.nio.channels.*;
import static java.net.StandardSocketOptions.*;

public class ClosedSockets {
    interface Call { void run() throws Exception; }

    static void show(String what, Call call) {
        try {
            call.run();
            System.out.println(what + " ok");
        } catch (Exception ex) {
            System.out.println(what + " " + ex.getClass().getSimpleName());
        }
    }

    static final InetAddress LOOP = InetAddress.ofLiteral("127.0.0.1");
    static final SocketAddress LOCAL = new InetSocketAddress(LOOP, 0);
    static final SocketAddress[] ADDRESSES = {
        new InetSocketAddress(LOOP, 1), null, InetSocketAddress.createUnresolved("test", 1),
        new SocketAddress() {}
    };

    @SuppressWarnings("unchecked")
    static SocketOption<Object> untyped(SocketOption<?> option) {
        return (SocketOption<Object>) option;
    }

    static void client(Socket s) throws Exception {
        var channel = s.getChannel();
        int local = s.getLocalPort();
        int remote = s.getPort();
        var peer = s.getRemoteSocketAddress();
        var bound = s.getLocalSocketAddress();
        String description = s.toString();
        if (channel == null) s.close();
        else channel.close();
        System.out.println("client " + s.isBound() + " " + s.isConnected() + " " + s.isClosed()
                + " " + s.isInputShutdown() + " " + s.isOutputShutdown());
        System.out.println("names " + LOOP.equals(s.getInetAddress()) + " " + s.getLocalAddress().isAnyLocalAddress()
                + " " + (local == s.getLocalPort()) + " " + (remote == s.getPort())
                + " " + java.util.Objects.equals(peer, s.getRemoteSocketAddress())
                + " " + java.util.Objects.equals(local < 0 ? null : new InetSocketAddress(s.getLocalAddress(), local),
                        s.getLocalSocketAddress()));
        System.out.println("bound address retained " + java.util.Objects.equals(bound, s.getLocalSocketAddress()));
        System.out.println("view " + (s.getChannel() == channel) + " " + description.equals(s.toString())
                + " " + s.supportedOptions().contains(SO_RCVBUF));
        for (SocketAddress at : ADDRESSES) {
            show("bind", () -> s.bind(at));
            show("connect", () -> s.connect(at));
            show("timed", () -> s.connect(at, 1));
            show("negative", () -> s.connect(at, -1));
        }
        show("input", s::getInputStream);
        show("output", s::getOutputStream);
        show("shutdownInput", s::shutdownInput);
        show("shutdownOutput", s::shutdownOutput);
        show("delay", s::getTcpNoDelay);
        show("inline", s::getOOBInline);
        show("keepalive", s::getKeepAlive);
        show("reuse", s::getReuseAddress);
        show("linger", s::getSoLinger);
        show("timeout", s::getSoTimeout);
        show("send", s::getSendBufferSize);
        show("receive", s::getReceiveBufferSize);
        show("traffic", s::getTrafficClass);
        for (boolean on : new boolean[]{false, true}) {
            show("set delay", () -> s.setTcpNoDelay(on));
            show("set inline", () -> s.setOOBInline(on));
            show("set keepalive", () -> s.setKeepAlive(on));
            show("set reuse", () -> s.setReuseAddress(on));
            show("set linger", () -> s.setSoLinger(on, 1));
            show("negative linger", () -> s.setSoLinger(on, -1));
        }
        for (int n : new int[]{1, 0, -1, 255, 256}) {
            show("set timeout", () -> s.setSoTimeout(n));
            show("set send", () -> s.setSendBufferSize(n));
            show("set receive", () -> s.setReceiveBufferSize(n));
            show("set traffic", () -> s.setTrafficClass(n));
            show("urgent", () -> s.sendUrgentData(n));
            show("preferences", () -> s.setPerformancePreferences(n, 1, 2));
        }
        show("get", () -> s.getOption(SO_RCVBUF));
        show("get null", () -> s.getOption(null));
        show("get unsupported", () -> s.getOption(IP_MULTICAST_TTL));
        show("set", () -> s.setOption(SO_RCVBUF, 1024));
        show("set negative", () -> s.setOption(SO_RCVBUF, -1));
        show("set wrong type", () -> s.setOption(untyped(SO_RCVBUF), true));
        show("set null value", () -> s.setOption(SO_RCVBUF, null));
        show("set null", () -> s.setOption(null, 1));
        show("set unsupported", () -> s.setOption(IP_MULTICAST_TTL, 1));
        show("close", s::close);
    }

    static void server(ServerSocket s) throws Exception {
        var channel = s.getChannel();
        var local = s.getLocalSocketAddress();
        int port = s.getLocalPort();
        String description = s.toString();
        if (channel == null) s.close();
        else channel.close();
        System.out.println("server " + s.isBound() + " " + s.isClosed() + " " + (channel == s.getChannel())
                + " " + (port == s.getLocalPort()) + " " + LOOP.equals(s.getInetAddress())
                + " " + java.util.Objects.equals(local, s.getLocalSocketAddress())
                + " " + description.equals(s.toString()) + " " + s.supportedOptions().contains(SO_RCVBUF));
        for (SocketAddress at : ADDRESSES) {
            show("bind", () -> s.bind(at));
            show("backlog", () -> s.bind(at, 1));
            show("default backlog", () -> s.bind(at, -1));
        }
        show("accept", s::accept);
        show("timeout", s::getSoTimeout);
        show("reuse", s::getReuseAddress);
        show("receive", s::getReceiveBufferSize);
        show("reuse on", () -> s.setReuseAddress(true));
        show("reuse off", () -> s.setReuseAddress(false));
        for (int n : new int[]{1, 0, -1}) {
            show("set timeout", () -> s.setSoTimeout(n));
            show("set receive", () -> s.setReceiveBufferSize(n));
            show("preferences", () -> s.setPerformancePreferences(n, 1, 2));
        }
        show("get", () -> s.getOption(SO_RCVBUF));
        show("get null", () -> s.getOption(null));
        show("get unsupported", () -> s.getOption(TCP_NODELAY));
        show("set", () -> s.setOption(SO_RCVBUF, 1024));
        show("set negative", () -> s.setOption(SO_RCVBUF, -1));
        show("set wrong type", () -> s.setOption(untyped(SO_RCVBUF), true));
        show("set null value", () -> s.setOption(SO_RCVBUF, null));
        show("set null", () -> s.setOption(null, 1));
        show("set unsupported", () -> s.setOption(TCP_NODELAY, true));
        show("close", s::close);
    }

    // Compare the first option query after close with a query after prior use.
    static void optionsAfterUse() throws Exception {
        for (String use : new String[]{"options", "timeout", "get timeout", "bad option",
                "preferences", "urgent", "unresolved"}) {
            Socket s = new Socket();
            ServerSocket l = new ServerSocket();
            show(use, () -> {
                switch (use) {
                    case "options" -> { s.supportedOptions(); l.supportedOptions(); }
                    case "timeout" -> { s.setSoTimeout(1); l.setSoTimeout(1); }
                    case "get timeout" -> { s.getSoTimeout(); l.getSoTimeout(); }
                    case "bad option" -> {
                        show("listener option", () -> l.getOption(TCP_NODELAY));
                        s.setOption(SO_RCVBUF, null);
                    }
                    case "preferences" -> {
                        s.setPerformancePreferences(0, 0, 0);
                        l.setPerformancePreferences(0, 0, 0);
                    }
                    case "urgent" -> s.sendUrgentData(1);
                    case "unresolved" -> s.connect(InetSocketAddress.createUnresolved("test", 1));
                }
            });
            s.close();
            l.close();
            System.out.println(s.supportedOptions().isEmpty() + " " + l.supportedOptions().isEmpty());
        }
    }

    public static void main(String[] args) throws Exception {
        for (boolean view : new boolean[]{true, false}) {
            for (boolean connect : new boolean[]{false, true}) {
                System.out.println("view=" + view + " connect=" + connect);
                ServerSocket listener = view ? ServerSocketChannel.open().socket() : new ServerSocket();
                Socket socket = view ? SocketChannel.open().socket() : new Socket();
                if (connect) {
                    listener.bind(LOCAL);
                    socket.connect(listener.getLocalSocketAddress());
                    listener.accept().close();
                }
                client(socket);
                server(listener);
            }
        }
        optionsAfterUse();
    }
}

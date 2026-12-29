import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.concurrent.CountDownLatch;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** JVM parity for the socket facade; no protocol implementation belongs in this fixture. */
public class TlsSockets {
    static final StringBuilder observed = new StringBuilder();
    static final class ForeignSocket extends Socket {
        private final Socket delegate;
        ForeignSocket(Socket delegate) { this.delegate=delegate; }
        @Override public boolean isConnected() { return delegate.isConnected(); }
        @Override public boolean isClosed() { return delegate.isClosed(); }
        @Override public java.net.InetAddress getInetAddress() { return delegate.getInetAddress(); }
        @Override public int getPort() { return delegate.getPort(); }
        @Override public int getSoTimeout() throws SocketException { return delegate.getSoTimeout(); }
        @Override public void setSoTimeout(int timeout) throws SocketException { delegate.setSoTimeout(timeout); }
        @Override public java.io.OutputStream getOutputStream() throws IOException { return delegate.getOutputStream(); }
        @Override public java.io.InputStream getInputStream() throws IOException {
            var input=delegate.getInputStream();
            return new java.io.InputStream() {
                @Override public int read() throws IOException { return input.read(); }
                @Override public int read(byte[] b,int o,int n) throws IOException { return input.read(b,o,Math.min(n,7)); }
            };
        }
        @Override public void shutdownOutput() throws IOException { delegate.shutdownOutput(); }
        @Override public void shutdownInput() throws IOException { delegate.shutdownInput(); }
        @Override public boolean isOutputShutdown() { return delegate.isOutputShutdown(); }
        @Override public boolean isInputShutdown() { return delegate.isInputShutdown(); }
        @Override public void close() throws IOException { delegate.close(); }
    }
    static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    static SSLSocketFactory factory() { return (SSLSocketFactory) SSLSocketFactory.getDefault(); }
    static SSLSocket socket(int port) throws IOException {
        SSLSocket s = (SSLSocket) factory().createSocket("localhost", port);
        s.setSoTimeout(60_000);
        return s;
    }
    static void operation(SSLSocket socket, int op, boolean mayEnd) throws Exception {
        switch (op) {
            case 0 -> socket.startHandshake();
            case 1 -> { int n=socket.getInputStream().read(); check(n>=0 || (n==-1 && (mayEnd || socket.isInputShutdown()))); }
            case 2 -> socket.getOutputStream().write(42);
            case 3 -> socket.shutdownOutput();
            case 4 -> socket.close();
            case 5 -> socket.shutdownInput();
            default -> throw new AssertionError();
        }
    }
    static void pair(int port, int a, int b) throws Exception {
        try (SSLSocket socket = socket(port)) {
            CountDownLatch go = new CountDownLatch(1);
            Throwable[] errors = new Throwable[2];
            Thread one = new Thread(() -> {
                try { go.await(); operation(socket, a, b>=3); } catch (Throwable e) { errors[0] = e; }
            });
            Thread two = new Thread(() -> {
                try { go.await(); operation(socket, b, a>=3); } catch (Throwable e) { errors[1] = e; }
            });
            one.start(); two.start(); go.countDown(); one.join(); two.join();
            observed.append(a).append('/').append(b).append(": ")
                    .append(errors[0]==null ? "ok" : errors[0].getClass().getSimpleName()).append(", ")
                    .append(errors[1]==null ? "ok" : errors[1].getClass().getSimpleName()).append('\n');
            for (Throwable error : errors) {
                if (error != null && !(error instanceof IOException)) throw new AssertionError("pair "+a+"/"+b,error);
                if (error != null && a != 0 && b != 0 && a != 3 && b != 3 && a != 4 && b != 4 && a != 5 && b != 5)
                    throw new AssertionError("pair "+a+"/"+b,error);
                if (error instanceof SocketTimeoutException) throw new AssertionError("race parked forever", error);
            }
        }
    }
    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv("TLS_NORMAL_PORT"));
        int silent = Integer.parseInt(System.getenv("TLS_SILENT_PORT"));
        try (SSLSocket socket = (SSLSocket) factory().createSocket()) {
            check(!socket.isConnected() && !socket.isClosed());
            socket.setSoTimeout(60_000);
            socket.setTcpNoDelay(true);
            socket.connect(new InetSocketAddress("localhost", port));
            check(socket.isConnected() && socket.getTcpNoDelay() && socket.getSoTimeout() == 60_000);
            socket.startHandshake();
            SSLSession session = socket.getSession();
            check(session.isValid() && session.getProtocol().startsWith("TLS"));
            check(session.getCipherSuite().startsWith("TLS_"));
            byte[] original = session.getId();
            byte[] changed = session.getId();
            if (changed.length != 0) changed[0] ^= 1;
            check(java.util.Arrays.equals(original, session.getId()));
            try { socket.startHandshake(); }
            catch (SSLException declined) {
                if (!System.getProperty("java.vm.name").equals("brolgac")) throw declined;
            }
            check(session.isValid());
            session.invalidate(); check(!session.isValid());
            check(socket.getInputStream().read() == 'a');
            check(socket.getInputStream().read() == 'b');
            socket.shutdownOutput(); socket.shutdownOutput();
            check(socket.isOutputShutdown());
            check(socket.getInputStream().read() == -1);
            socket.shutdownInput(); socket.shutdownInput();
            check(socket.isInputShutdown());
        }
        for (boolean autoClose : new boolean[] {true, false}) {
            try (Socket raw = new Socket("localhost", port)) {
                SSLSocket socket = (SSLSocket) factory().createSocket(raw, "localhost", 443, autoClose);
                socket.startHandshake();
                check(socket.getPort() == port && socket.getSession().getPeerPort() == port);
                try { socket.shutdownInput(); throw new AssertionError(); }
                catch (SSLException expected) { check(socket.isInputShutdown()); }
                socket.close(); socket.close();
                check(raw.isClosed() == autoClose);
            }
        }
        for (boolean autoClose : new boolean[] {true,false}) {
            try (Socket raw = new Socket("localhost",port)) {
                Socket foreign = new ForeignSocket(raw);
                try (SSLSocket socket = (SSLSocket)factory().createSocket(foreign,"localhost",port,autoClose)) {
                    socket.setSoTimeout(60_000);
                    socket.startHandshake();
                    check(socket.getInputStream().read()=='a' && socket.getInputStream().read()=='b');
                    socket.getOutputStream().write(42);
                    socket.shutdownOutput();
                    check(raw.isOutputShutdown()==autoClose);
                    check(socket.getInputStream().read()==-1);
                }
                check(raw.isClosed()==autoClose);
            }
        }
        try (SSLSocket socket = socket(silent)) {
            socket.setSoTimeout(100);
            try { socket.startHandshake(); throw new AssertionError(); }
            catch (SocketTimeoutException expected) { check(!socket.isClosed()); }
        }
        try (SSLSocket socket = socket(silent)) {
            socket.setSoTimeout(0);
            CountDownLatch started = new CountDownLatch(1);
            Throwable[] result = new Throwable[1];
            Thread waiting = new Thread(() -> {
                started.countDown();
                try { socket.startHandshake(); result[0] = new AssertionError(); }
                catch (IOException expected) { }
            });
            waiting.start(); started.await(); Thread.sleep(30);
            socket.close(); waiting.join(); check(result[0] == null);
        }
        try (SSLSocket socket = socket(Integer.parseInt(System.getenv("TLS_DUPLEX_PORT")))) {
            socket.setSoTimeout(60_000);
            Throwable[] failure = new Throwable[1];
            Thread sender = new Thread(() -> {
                try {
                    byte[] chunk = new byte[16384]; java.util.Arrays.fill(chunk,(byte)42);
                    int remaining = 4_000_000;
                    while (remaining != 0) { int n=Math.min(remaining,chunk.length); socket.getOutputStream().write(chunk,0,n); remaining-=n; }
                } catch (Throwable e) { failure[0]=e; }
            });
            sender.start();
            byte[] chunk = new byte[16384]; int remaining = 4_000_000;
            while (remaining != 0) {
                int n=socket.getInputStream().read(chunk,0,Math.min(remaining,chunk.length)); check(n>0);
                for (int i=0;i<n;i++) check(chunk[i]==42);
                remaining-=n;
            }
            sender.join(); if(failure[0]!=null) throw new AssertionError(failure[0]);
            check(socket.getInputStream().read()==-1);
        }
        observed.append("TLS1.3 pairs\n");
        for (int a=0; a<6; a++) for (int b=a; b<6; b++) pair(port,a,b);
        observed.append("TLS1.2 pairs\n");
        int tls12=Integer.parseInt(System.getenv("TLS_12_PORT"));
        for (int a=0; a<6; a++) for (int b=a; b<6; b++) pair(tls12,a,b);
        String observations=System.getenv("TLS_SOCKET_OBSERVATIONS");
        if(observations!=null) java.nio.file.Files.writeString(java.nio.file.Path.of(observations),
                System.getProperty("java.vm.name")+"\n"+observed,
                java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
        System.out.println("unconnected, layered ownership, sessions, half close, timeout, cancellation, 21 operation pairs in each protocol checked");
    }
}

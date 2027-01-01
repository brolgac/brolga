import com.sun.net.httpserver.Filter;
import com.sun.net.httpserver.HttpContext;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import com.sun.net.httpserver.spi.HttpServerProvider;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.HexFormat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

/**
 * An HTTPS server's making, its settings and its states, what configure sees and where it runs,
 * and what becomes of a connection when configure or the executor fails.
 */
public class HttpsServerApi {
    interface Action {
        Object run() throws Exception;
    }

    static void show(String what, Action action) {
        try {
            System.out.println(what + " = " + action.run());
        } catch (Exception e) {
            System.out.println(what + " ! " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static InetSocketAddress anyPort() {
        return new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
    }

    /** A hello of TLS 1.2, which every server here refuses. */
    static byte[] hello() {
        return HexFormat.of().parseHex("16030100" + "2f" + "0100002b0303" + "00".repeat(32)
                + "00" + "0002c02b" + "0100" + "0000");
    }

    static String talk(HttpsServer server, byte[] send) throws IOException {
        try (Socket client = new Socket(InetAddress.getLoopbackAddress(),
                server.getAddress().getPort())) {
            client.setSoTimeout(1500);
            client.getOutputStream().write(send);
            StringBuilder got = new StringBuilder();
            InputStream in = client.getInputStream();
            try {
                for (int b; (b = in.read()) >= 0; ) {
                    got.append(HexFormat.of().toHexDigits((byte) b));
                }
                got.append(" closed");
            } catch (SocketTimeoutException e) {
                got.append(" silent");
            } catch (SocketException e) {
                got.append(" reset");
            }
            return got.toString();
        }
    }

    static HttpsConfigurator plain() throws Exception {
        return new HttpsConfigurator(SSLContext.getDefault());
    }

    static HttpHandler handler() {
        return exchange -> {
            System.out.println("A HANDLER RAN");
            exchange.close();
        };
    }

    public static void main(String[] args) throws Exception {
        making();
        settings();
        looking();
        executors();
        stopping();
    }

    static void making() throws Exception {
        HttpsServer unbound = HttpsServer.create();
        System.out.println(unbound.getAddress() + " " + unbound.getExecutor() + " "
                + unbound.getHttpsConfigurator());
        System.out.println((unbound instanceof HttpServer) + " " + (unbound instanceof HttpsServer));
        show("start unbound", () -> {
            unbound.start();
            return "started";
        });
        show("bind null", () -> {
            unbound.bind(null, 0);
            return "bound";
        });
        unbound.bind(anyPort(), -3);
        System.out.println("bound " + (unbound.getAddress().getPort() > 0));
        show("bind twice", () -> {
            unbound.bind(anyPort(), 0);
            return "bound";
        });
        unbound.stop(0);

        HttpsServer late = HttpsServer.create(null, 5);
        System.out.println("null address " + late.getAddress());
        HttpsServer two = HttpsServer.create(anyPort(), 0);
        System.out.println("two " + (two.getAddress().getPort() > 0));
        two.stop(0);
        HttpsServer provided = HttpServerProvider.provider().createHttpsServer(anyPort(), 0);
        System.out.println("provider " + (provided.getAddress().getPort() > 0));
        provided.stop(0);
        HttpsServer providedUnbound = HttpServerProvider.provider().createHttpsServer(null, 0);
        System.out.println("provider unbound " + providedUnbound.getAddress());
        show("taken port", () -> {
            HttpsServer first = HttpsServer.create(anyPort(), 0);
            try {
                return HttpsServer.create(first.getAddress(), 0);
            } finally {
                first.stop(0);
            }
        });

        Filter filter = Filter.beforeHandler("one", exchange -> {});
        Filter other = Filter.afterHandler("two", exchange -> {});
        HttpsServer five = HttpsServer.create(anyPort(), 0, "/a", handler(), filter, other);
        HttpContext context = five.createContext("/b");
        System.out.println((context.getServer() == five) + " " + context.getPath() + " "
                + context.getHandler());
        show("filters of /a", () -> {
            HttpsServer made = HttpsServer.create(null, 0, "/a", handler());
            return made.createContext("/c").getFilters().size();
        });
        show("same path", () -> five.createContext("/a", handler()));
        show("remove by path", () -> {
            five.removeContext("/a");
            return "removed";
        });
        show("remove again", () -> {
            five.removeContext("/a");
            return "removed";
        });
        show("remove context", () -> {
            five.removeContext(context);
            return "removed";
        });
        show("remove context again", () -> {
            five.removeContext(context);
            return "removed";
        });
        show("bad path", () -> five.createContext("x", handler()));
        show("null path", () -> five.createContext(null, handler()));
        show("null handler", () -> five.createContext("/n", null));
        show("create null path", () -> HttpsServer.create(anyPort(), 0, null, handler()));
        show("create null handler", () -> HttpsServer.create(anyPort(), 0, "/", null));
        show("create null filters",
                () -> HttpsServer.create(anyPort(), 0, "/", handler(), (Filter[]) null));
        show("create null filter",
                () -> HttpsServer.create(anyPort(), 0, "/", handler(), (Filter) null));
        show("create null address", () -> HttpsServer.create(null, 0, "/", handler()).getAddress());
        five.stop(0);
    }

    static void settings() throws Exception {
        HttpsServer server = HttpsServer.create(anyPort(), 0);
        show("set null", () -> {
            server.setHttpsConfigurator(null);
            return "set";
        });
        HttpsConfigurator configurator = plain();
        server.setHttpsConfigurator(configurator);
        System.out.println(server.getHttpsConfigurator() == configurator);
        server.setHttpsConfigurator(plain());
        System.out.println(server.getHttpsConfigurator() == configurator);
        Runnable nothing = () -> {};
        server.setExecutor(nothing::equals);
        System.out.println(server.getExecutor() != null);
        server.setExecutor(null);
        System.out.println(server.getExecutor());
        server.start();
        show("start twice", () -> {
            server.start();
            return "started";
        });
        show("configurator when started", () -> {
            server.setHttpsConfigurator(configurator);
            return "set";
        });
        show("null configurator when started", () -> {
            server.setHttpsConfigurator(null);
            return "set";
        });
        show("executor when started", () -> {
            server.setExecutor(Runnable::run);
            return "set";
        });
        show("negative delay", () -> {
            server.stop(-1);
            return "stopped";
        });
        server.stop(0);
        server.stop(0);
        show("configurator when stopped", () -> {
            server.setHttpsConfigurator(configurator);
            return "set";
        });
        show("start when stopped", () -> {
            server.start();
            return "started";
        });

        // The context is asked for when the configurator is set; none is as no configurator.
        HttpsServer without = HttpsServer.create(anyPort(), 0);
        without.setHttpsConfigurator(new HttpsConfigurator(SSLContext.getDefault()) {
            @Override public SSLContext getSSLContext() {
                System.out.println("asked for the context");
                return null;
            }
            @Override public void configure(HttpsParameters params) {
                System.out.println("NOT ASKED");
            }
        });
        System.out.println("set");
        without.start();
        // A JVM warns on standard error, with the time, that there is no context. brolga does not.
        PrintStream errors = System.err;
        System.setErr(new PrintStream(OutputStream.nullOutputStream()));
        System.out.println("no context: " + talk(without, hello()));
        System.setErr(errors);
        without.stop(0);
    }

    @SuppressWarnings("deprecation")
    static void looking() throws Exception {
        HttpsServer server = HttpsServer.create(anyPort(), 0, "/", handler());
        Semaphore asked = new Semaphore(0);
        server.setHttpsConfigurator(new HttpsConfigurator(SSLContext.getDefault()) {
            @Override public void configure(HttpsParameters params) {
                System.out.println("configure on " + Thread.currentThread().getName() + " "
                        + Thread.currentThread().isVirtual());
                System.out.println(params.getHttpsConfigurator() == this);
                System.out.println(params.getClientAddress().getAddress().isLoopbackAddress() + " "
                        + (params.getClientAddress().getPort() > 0));
                System.out.println(params.getCipherSuites() + " " + params.getProtocols() + " "
                        + params.getWantClientAuth() + " " + params.getNeedClientAuth());
                params.setNeedClientAuth(true);
                params.setWantClientAuth(true);
                System.out.println(params.getWantClientAuth() + " " + params.getNeedClientAuth());
                String[] names = {"TLSv1.2"};
                params.setProtocols(names);
                names[0] = "changed";
                System.out.println(params.getProtocols()[0]);
                params.setCipherSuites(new String[] {"TLS_AES_128_GCM_SHA256"});
                System.out.println(params.getCipherSuites()[0]);
                SSLParameters chosen = getSSLContext().getDefaultSSLParameters();
                params.setSSLParameters(chosen);
                System.out.println("set");
                asked.release();
            }
        });
        server.start();
        System.out.println(talk(server, hello()));
        System.out.println(asked.tryAcquire(10, TimeUnit.SECONDS));
        try (Socket silent = new Socket(InetAddress.getLoopbackAddress(),
                server.getAddress().getPort())) {
            silent.setSoTimeout(1500);
            try {
                System.out.println("nothing sent, and read " + silent.getInputStream().read());
            } catch (SocketTimeoutException e) {
                System.out.println("nothing sent: silent");
            }
        }
        // The client's close has the server ask once more.
        System.out.println(asked.tryAcquire(10, TimeUnit.SECONDS));
        server.stop(0);
    }

    static void executors() throws Exception {
        // Two threads: a JVM reads a hello on the executor, where a slow client holds one.
        ExecutorService pool = Executors.newFixedThreadPool(2, run -> new Thread(run, "mine"));
        int[] tasks = {0};
        HttpsServer server = HttpsServer.create(anyPort(), 0);
        Semaphore asked = new Semaphore(0);
        server.setHttpsConfigurator(new HttpsConfigurator(SSLContext.getDefault()) {
            @Override public void configure(HttpsParameters params) {
                System.out.println("configure on " + Thread.currentThread().getName());
                asked.release();
            }
        });
        server.setExecutor(task -> {
            tasks[0]++;
            pool.execute(task);
        });
        server.start();
        try (Socket slow = new Socket(InetAddress.getLoopbackAddress(),
                server.getAddress().getPort())) {
            slow.getOutputStream().write(hello(), 0, 20);
            System.out.println(asked.tryAcquire(10, TimeUnit.SECONDS));
            System.out.println("beside a slow client: " + talk(server, hello()));
        }
        Thread.sleep(200);
        System.out.println("tasks " + tasks[0]);
        server.stop(0);
        pool.shutdown();

        failing("rejecting", task -> {
            throw new RejectedExecutionException("no");
        }, null);
        failing("throwing", null, new IllegalStateException("configure"));
        failing("asserting", null, new AssertionError("configure"));
        failing("inline", Runnable::run, null);
    }

    static void failing(String what, java.util.concurrent.Executor executor, Throwable thrown)
            throws Exception {
        HttpsServer server = HttpsServer.create(anyPort(), 0, "/", handler());
        server.setHttpsConfigurator(new HttpsConfigurator(SSLContext.getDefault()) {
            @Override public void configure(HttpsParameters params) {
                if (thrown instanceof RuntimeException unchecked) {
                    throw unchecked;
                }
                if (thrown instanceof Error error) {
                    throw error;
                }
                super.configure(params);
            }
        });
        server.setExecutor(executor);
        server.start();
        System.out.println(what + ": " + talk(server, hello()));
        System.out.println(what + " again: " + talk(server, hello()));
        server.stop(0);
    }

    static void stopping() throws Exception {
        HttpsServer server = HttpsServer.create(anyPort(), 0);
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        server.setHttpsConfigurator(new HttpsConfigurator(SSLContext.getDefault()) {
            @Override public void configure(HttpsParameters params) {
                inside.countDown();
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    System.out.println("interrupted");
                }
                System.out.println("configure done");
                done.countDown();
            }
        });
        server.start();
        try (Socket client = new Socket(InetAddress.getLoopbackAddress(),
                server.getAddress().getPort())) {
            client.getOutputStream().write(hello());
            System.out.println(inside.await(5, TimeUnit.SECONDS));
            server.stop(5);
            System.out.println(done.await(10, TimeUnit.SECONDS));
            System.out.println("stopped");
        }
    }
}

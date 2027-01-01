import com.sun.net.httpserver.Authenticator;
import com.sun.net.httpserver.Filter;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;

/** What leaves each callback, as seen by the client, the executor and the worker's thread. */
public class HttpServerFailures {
    enum Site { HANDLER, BEFORE, AFTER, AUTHENTICATE, CONFIGURE }
    enum Stage { UNANSWERED, PARTIAL, COMPLETE }
    enum Mode { DEFAULT, INLINE, FIXED, VIRTUAL, LATER }

    final Site site;
    final Stage stage;
    final Throwable failure;
    final CountDownLatch called = new CountDownLatch(1);
    final CountDownLatch ran = new CountDownLatch(1);
    Thread worker;
    Throwable escaped;
    volatile Throwable uncaught;

    HttpServerFailures(Site site, Stage stage, Throwable failure) {
        this.site = site;
        this.stage = stage;
        this.failure = failure;
    }

    @SuppressWarnings("unchecked")
    static <T extends Throwable> void raise(Throwable failure) throws T {
        throw (T) failure;
    }

    void fail() {
        called.countDown();
        raise(failure);
    }

    void respond(HttpExchange exchange) {
        if (stage == Stage.UNANSWERED) {
            return;
        }
        try {
            exchange.sendResponseHeaders(200, 2);
            var body = exchange.getResponseBody();
            body.write('a');
            body.flush();
            if (stage == Stage.COMPLETE) {
                body.write('b');
                body.close();
            }
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    HttpServer server() throws Exception {
        var address = new InetSocketAddress("127.0.0.1", 0);
        if (site == Site.CONFIGURE) {
            var server = HttpsServer.create(address, 0);
            server.setHttpsConfigurator(new HttpsConfigurator(SSLContext.getDefault()) {
                @Override public void configure(HttpsParameters parameters) {
                    fail();
                }
            });
            return server;
        }
        var server = HttpServer.create(address, 0);
        var context = server.createContext("/", exchange -> {
            respond(exchange);
            if (site == Site.HANDLER) {
                fail();
            }
        });
        if (site == Site.AUTHENTICATE) {
            context.setAuthenticator(new Authenticator() {
                @Override public Result authenticate(HttpExchange exchange) {
                    respond(exchange);
                    fail();
                    throw new AssertionError();
                }
            });
        }
        if (site == Site.BEFORE || site == Site.AFTER) {
            context.getFilters().add(new Filter() {
                @Override public String description() {
                    return site.name();
                }

                @Override public void doFilter(HttpExchange exchange, Chain chain) throws IOException {
                    if (site == Site.AFTER) {
                        chain.doFilter(exchange);
                    } else {
                        respond(exchange);
                    }
                    fail();
                }
            });
        }
        return server;
    }

    void observe(Runnable task) {
        worker = Thread.currentThread();
        try {
            task.run();
        } catch (Throwable t) {
            escaped = t;
            throw t;
        } finally {
            ran.countDown();
        }
    }

    String received(Throwable t) {
        return t == null ? "none" : t == failure ? "same" : t.getClass().getName();
    }

    String response(Socket client, boolean stopped) throws IOException {
        try {
            String text = new String(client.getInputStream().readAllBytes(),
                    StandardCharsets.ISO_8859_1);
            return text.isEmpty() ? "empty" : text.substring(9, 12) + " "
                    + text.substring(text.indexOf("\r\n\r\n") + 4);
        } catch (SocketException reset) {
            // A forced stop can close before the failed configuration resets the socket.
            return stopped && site == Site.CONFIGURE ? "empty" : "reset";
        }
    }

    void run(Mode mode) throws Exception {
        var server = server();
        var queue = new LinkedBlockingQueue<Runnable>();
        Thread.setDefaultUncaughtExceptionHandler((thread, t) -> uncaught = t);
        try (ExecutorService pool = switch (mode) {
            case FIXED -> Executors.newFixedThreadPool(1);
            case VIRTUAL -> Executors.newVirtualThreadPerTaskExecutor();
            default -> null;
        }) {
            Executor executor = switch (mode) {
                case INLINE -> Runnable::run;
                case LATER -> queue::add;
                default -> pool;
            };
            if (executor != null) {
                server.setExecutor(task -> executor.execute(() -> observe(task)));
            }
            server.start();
            try (var client = new Socket("127.0.0.1", server.getAddress().getPort())) {
                client.setSoTimeout(60_000);
                client.getOutputStream().write(("GET / HTTP/1.1\r\nHost: x\r\n"
                        + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                if (mode == Mode.LATER) {
                    Runnable task = queue.poll(60, TimeUnit.SECONDS);
                    if (task == null) {
                        throw new AssertionError("no task submitted");
                    }
                    new Thread(task).start();
                }
                if (!called.await(60, TimeUnit.SECONDS)
                        || executor != null && !ran.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("missing callback or task");
                }
                String reuse = "";
                if (mode == Mode.FIXED) {
                    reuse = " reused " + pool.submit(() -> Thread.currentThread() == worker).get();
                }
                // A pool can replace its worker before the old one reports an uncaught error.
                if (mode == Mode.VIRTUAL || mode == Mode.LATER
                        || mode == Mode.FIXED && escaped != null) {
                    worker.join();
                }
                // OpenJDK may leave the client waiting after an Error on another thread.
                boolean stop = escaped != null && mode != Mode.INLINE;
                if (stop) {
                    server.stop(0);
                }
                System.out.println(site + " " + stage + " " + mode + " " + failure.getClass().getName()
                        + " client " + response(client, stop) + " executor " + received(escaped)
                        + " uncaught " + received(uncaught) + reuse);
            }
        } finally {
            server.stop(0);
            Thread.setDefaultUncaughtExceptionHandler(null);
        }
    }

    /** A second request may already be queued when the handler throws after its response. */
    static void pipeline(Mode mode, Throwable failure) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try (var pool = Executors.newFixedThreadPool(1)) {
            if (mode == Mode.FIXED) {
                server.setExecutor(task -> pool.submit(task));
            } else if (mode == Mode.INLINE) {
                server.setExecutor(Runnable::run);
            }
            server.createContext("/", exchange -> {
                exchange.sendResponseHeaders(204, -1);
                if (exchange.getRequestURI().getPath().equals("/first")) {
                    raise(failure);
                }
            });
            server.start();
            try (var client = new Socket("127.0.0.1", server.getAddress().getPort())) {
                client.setSoTimeout(60_000);
                String requests = "GET /first HTTP/1.1\r\nHost: x\r\n\r\n"
                        + "GET /next HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n";
                client.getOutputStream().write(requests.getBytes(StandardCharsets.US_ASCII));
                String text = new String(client.getInputStream().readAllBytes(),
                        StandardCharsets.ISO_8859_1);
                System.out.println(mode + " after " + failure.getClass().getName()
                        + " replies " + (text.split("HTTP/1.1 204").length - 1));
            }
        } finally {
            server.stop(0);
        }
    }

    public static void main(String[] args) throws Exception {
        for (Mode mode : new Mode[] {Mode.DEFAULT, Mode.INLINE, Mode.FIXED}) {
            pipeline(mode, new IllegalStateException());
            pipeline(mode, new Error());
        }
        for (Site site : Site.values()) {
            for (Stage stage : Stage.values()) {
                if (site == Site.CONFIGURE && stage != Stage.UNANSWERED) {
                    continue;
                }
                for (Mode mode : Mode.values()) {
                    for (Throwable failure : new Throwable[] {new RuntimeException(),
                            new IllegalStateException(), new IOException(), new Exception(),
                            new Error(), new StackOverflowError(), new Throwable()}) {
                        new HttpServerFailures(site, stage, failure).run(mode);
                    }
                }
            }
        }
    }
}

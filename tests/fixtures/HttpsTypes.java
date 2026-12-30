import com.sun.net.httpserver.*;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;

/** Every member of the HTTPS types of the HTTP server. */
@SuppressWarnings("deprecation")
public class HttpsTypes {
    interface Action {
        Object run() throws Exception;
    }

    static void print(String name, Action action) {
        String said;
        try {
            Object value = action.run();
            said = value instanceof String[] array ? Arrays.toString(array) : String.valueOf(value);
        } catch (Exception failed) {
            said = failed.getClass().getName();
        }
        System.out.println(name + ": " + said);
    }

    static class Parameters extends HttpsParameters {
        SSLParameters set;
        int sets;

        @Override public HttpsConfigurator getHttpsConfigurator() { return null; }
        @Override public InetSocketAddress getClientAddress() { return null; }
        @Override public void setSSLParameters(SSLParameters parameters) {
            set = parameters;
            sets++;
        }
    }

    static void configurator() throws Exception {
        print("no context", () -> new HttpsConfigurator(null));
        try {
            new HttpsConfigurator(null);
        } catch (NullPointerException refused) {
            System.out.println(refused.getMessage());
        }
        SSLContext context = SSLContext.getDefault();
        var configurator = new HttpsConfigurator(context);
        System.out.println(configurator.getSSLContext() == context);
        var parameters = new Parameters();
        configurator.configure(parameters);
        SSLParameters first = parameters.set;
        System.out.println(parameters.sets + " " + Arrays.toString(first.getProtocols()));
        configurator.configure(parameters);
        System.out.println(parameters.sets + " fresh " + (first != parameters.set));
        print("no parameters", () -> {
            configurator.configure(null);
            return "done";
        });
        var counted = new HttpsConfigurator(context) {
            @Override public SSLContext getSSLContext() {
                System.out.println("asked for the context");
                return super.getSSLContext();
            }
        };
        System.out.println("made");
        counted.configure(new Parameters());
        print("no parameters, counted", () -> {
            counted.configure(null);
            return "done";
        });
        var without = new HttpsConfigurator(context) {
            @Override public SSLContext getSSLContext() { return null; }
        };
        var untouched = new Parameters();
        print("no context at configure", () -> {
            without.configure(untouched);
            return "done";
        });
        System.out.println(untouched.sets);
    }

    static void arrays(Parameters p) {
        print("suites", p::getCipherSuites);
        print("protocols", p::getProtocols);
        for (String[] given : new String[][] {{"a", null}, {}, null}) {
            String[] suites = given == null ? null : given.clone();
            String[] protocols = given == null ? null : given.clone();
            p.setCipherSuites(suites);
            p.setProtocols(protocols);
            if (given != null && given.length > 0) {
                suites[0] = "changed";
                protocols[0] = "changed";
                String[] read = p.getCipherSuites();
                System.out.println(read != p.getCipherSuites());
                read[0] = "mutated";
                read = p.getProtocols();
                System.out.println(read != p.getProtocols());
                read[0] = "mutated";
            }
            print("suites", p::getCipherSuites);
            print("protocols", p::getProtocols);
        }
    }

    static void flags() {
        for (int calls = 0; calls < 16; calls++) {
            var p = new Parameters();
            if ((calls & 1) == 0) {
                p.setWantClientAuth((calls & 2) != 0);
            } else {
                p.setNeedClientAuth((calls & 2) != 0);
            }
            if ((calls & 4) == 0) {
                p.setWantClientAuth((calls & 8) != 0);
            } else {
                p.setNeedClientAuth((calls & 8) != 0);
            }
            System.out.println(calls + " " + p.getWantClientAuth() + " " + p.getNeedClientAuth());
        }
        var fresh = new Parameters();
        System.out.println(fresh.getWantClientAuth() + " " + fresh.getNeedClientAuth());
    }

    static class Server extends HttpsServer {
        private HttpsConfigurator configurator;

        @Override public void setHttpsConfigurator(HttpsConfigurator given) { configurator = given; }
        @Override public HttpsConfigurator getHttpsConfigurator() { return configurator; }
        @Override public void bind(InetSocketAddress at, int backlog) { System.out.println("bind " + backlog); }
        @Override public void start() { System.out.println("start"); }
        @Override public void setExecutor(java.util.concurrent.Executor executor) {}
        @Override public java.util.concurrent.Executor getExecutor() { return null; }
        @Override public void stop(int delay) { System.out.println("stop " + delay); }
        @Override public HttpContext createContext(String path, HttpHandler handler) { return null; }
        @Override public HttpContext createContext(String path) { return null; }
        @Override public void removeContext(String path) {}
        @Override public void removeContext(HttpContext context) {}
        @Override public InetSocketAddress getAddress() { return null; }
    }

    static class Exchange extends HttpsExchange {
        @Override public SSLSession getSSLSession() { return null; }
        @Override public Headers getRequestHeaders() { return new Headers(); }
        @Override public Headers getResponseHeaders() { return new Headers(); }
        @Override public URI getRequestURI() { return URI.create("/secure"); }
        @Override public String getRequestMethod() { return "GET"; }
        @Override public HttpContext getHttpContext() { return null; }
        @Override public void close() { System.out.println("closed"); }
        @Override public InputStream getRequestBody() { return null; }
        @Override public OutputStream getResponseBody() { return null; }
        @Override public void sendResponseHeaders(int code, long length) {}
        @Override public InetSocketAddress getRemoteAddress() { return null; }
        @Override public int getResponseCode() { return -1; }
        @Override public InetSocketAddress getLocalAddress() { return null; }
        @Override public String getProtocol() { return "HTTP/1.1"; }
        @Override public Object getAttribute(String name) { return name; }
        @Override public void setAttribute(String name, Object value) {}
        @Override public void setStreams(InputStream in, OutputStream out) {}
        @Override public HttpPrincipal getPrincipal() { return null; }
    }

    static void serverAndExchange() throws Exception {
        HttpsServer server = new Server();
        System.out.println(server.getHttpsConfigurator());
        var configurator = new HttpsConfigurator(SSLContext.getDefault());
        server.setHttpsConfigurator(configurator);
        System.out.println(server.getHttpsConfigurator() == configurator);
        server.setHttpsConfigurator(null);
        System.out.println(server.getHttpsConfigurator());
        HttpServer plain = server;
        plain.bind(null, 3);
        plain.start();
        plain.stop(0);

        try (HttpsExchange exchange = new Exchange()) {
            HttpExchange base = exchange;
            Request request = exchange;
            System.out.println(exchange.getSSLSession() + " " + base.getRequestURI() + " "
                    + request.getRequestMethod() + " " + (base instanceof HttpsExchange));
            Filter.adaptRequest("same", r -> r).doFilter(exchange, new Filter.Chain(List.of(),
                    adapted -> System.out.println("adapted " + (adapted instanceof HttpsExchange)
                            + " " + (adapted == exchange) + " " + adapted.getRequestURI())));
        }
    }

    public static void main(String[] args) throws Exception {
        configurator();
        arrays(new Parameters());
        flags();
        serverAndExchange();
    }
}

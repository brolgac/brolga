import com.sun.net.httpserver.*;
import com.sun.net.httpserver.spi.HttpServerProvider;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;

/**
 * A server library with code for HTTPS that a plain program reaches and never runs: its provider,
 * its exchange and parameters for HTTPS, and a configurator that stays null.
 */
public class HttpsShapedServer {
    static HttpsConfigurator configurator;

    static class Secure extends HttpsExchange {
        private final HttpExchange plain;

        Secure(HttpExchange plain) { this.plain = plain; }

        @Override public SSLSession getSSLSession() { return null; }
        @Override public Headers getRequestHeaders() { return plain.getRequestHeaders(); }
        @Override public Headers getResponseHeaders() { return plain.getResponseHeaders(); }
        @Override public URI getRequestURI() { return plain.getRequestURI(); }
        @Override public String getRequestMethod() { return plain.getRequestMethod(); }
        @Override public HttpContext getHttpContext() { return plain.getHttpContext(); }
        @Override public void close() { plain.close(); }
        @Override public InputStream getRequestBody() { return plain.getRequestBody(); }
        @Override public OutputStream getResponseBody() { return plain.getResponseBody(); }
        @Override public void sendResponseHeaders(int code, long length) throws IOException {
            plain.sendResponseHeaders(code, length);
        }
        @Override public InetSocketAddress getRemoteAddress() { return plain.getRemoteAddress(); }
        @Override public int getResponseCode() { return plain.getResponseCode(); }
        @Override public InetSocketAddress getLocalAddress() { return plain.getLocalAddress(); }
        @Override public String getProtocol() { return plain.getProtocol(); }
        @Override public Object getAttribute(String name) { return plain.getAttribute(name); }
        @Override public void setAttribute(String name, Object value) { plain.setAttribute(name, value); }
        @Override public void setStreams(InputStream in, OutputStream out) { plain.setStreams(in, out); }
        @Override public HttpPrincipal getPrincipal() { return plain.getPrincipal(); }
    }

    static class Parameters extends HttpsParameters {
        private final InetSocketAddress client;
        SSLParameters chosen;

        Parameters(InetSocketAddress client) { this.client = client; }

        @Override public HttpsConfigurator getHttpsConfigurator() { return configurator; }
        @Override public InetSocketAddress getClientAddress() { return client; }
        @Override public void setSSLParameters(SSLParameters parameters) { chosen = parameters; }
    }

    static class Provider extends HttpServerProvider {
        @Override public HttpServer createHttpServer(InetSocketAddress at, int backlog) throws IOException {
            return HttpServer.create(at, backlog);
        }

        @Override public HttpsServer createHttpsServer(InetSocketAddress at, int backlog) {
            return null;
        }
    }

    /** The server's side of an accepted connection, set up as the configurator says. */
    static Socket secure(Socket accepted) throws IOException {
        if (configurator == null) {
            return accepted;
        }
        var parameters = new Parameters((InetSocketAddress) accepted.getRemoteSocketAddress());
        configurator.configure(parameters);
        var socket = (SSLSocket) configurator.getSSLContext().getSocketFactory()
                .createSocket(accepted, null, accepted.getPort(), true);
        socket.setSSLParameters(parameters.chosen);
        socket.setUseClientMode(false);
        return socket;
    }

    static HttpExchange wrap(HttpExchange exchange) {
        if (configurator == null) {
            return exchange;
        }
        configurator.configure(new Parameters(exchange.getRemoteAddress()));
        return new Secure(exchange);
    }

    public static void main(String[] args) throws Exception {
        var loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        HttpServer server = new Provider().createHttpServer(new InetSocketAddress(loopback, 0), 0);
        server.createContext("/", received -> {
            HttpExchange exchange = wrap(received);
            byte[] body = (exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + (exchange instanceof HttpsExchange secure ? secure.getSSLSession() : "plain"))
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try (var listening = new ServerSocket(0, 1, loopback);
                var caller = new Socket(loopback, listening.getLocalPort());
                var accepted = listening.accept()) {
            System.out.println("plain " + (secure(accepted) == accepted));
        }
        try (var socket = new Socket(loopback, server.getAddress().getPort())) {
            socket.getOutputStream().write("GET /a?b=c HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII)
                    .lines().filter(line -> !line.startsWith("Date:")).forEach(System.out::println);
        }
        server.stop(0);
    }
}

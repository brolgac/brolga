package brolga.internal.httpserver;

import java.io.IOException;
import java.net.InetSocketAddress;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsServer;
import com.sun.net.httpserver.spi.HttpServerProvider;

/** The servers behind {@link HttpServer#create} and {@link HttpsServer#create} by default. */
public final class Provider extends HttpServerProvider {
    @Override
    public HttpServer createHttpServer(InetSocketAddress addr, int backlog) throws IOException {
        Server server = new Server();
        if (addr != null) {
            server.bind(addr, backlog);
        }
        return server;
    }

    @Override
    public HttpsServer createHttpsServer(InetSocketAddress addr, int backlog) throws IOException {
        SecureServer server = new SecureServer();
        if (addr != null) {
            server.bind(addr, backlog);
        }
        return server;
    }
}

package com.sun.net.httpserver;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Objects;

import com.sun.net.httpserver.spi.HttpServerProvider;

/**
 * A server over TLS. The library's own has no certificate, as no program can give it one, so it
 * refuses every client.
 */
public abstract class HttpsServer extends HttpServer {
    protected HttpsServer() {}

    public static HttpsServer create() throws IOException {
        return create(null, 0);
    }

    public static HttpsServer create(InetSocketAddress addr, int backlog) throws IOException {
        return HttpServerProvider.provider().createHttpsServer(addr, backlog);
    }

    public static HttpsServer create(InetSocketAddress addr, int backlog, String path,
            HttpHandler handler, Filter... filters) throws IOException {
        Objects.requireNonNull(path);
        Objects.requireNonNull(handler);
        for (Filter filter : filters) {
            Objects.requireNonNull(filter);
        }
        HttpsServer server = create(addr, backlog);
        HttpContext context = server.createContext(path, handler);
        for (Filter filter : filters) {
            context.getFilters().add(filter);
        }
        return server;
    }

    public abstract void setHttpsConfigurator(HttpsConfigurator config);

    public abstract HttpsConfigurator getHttpsConfigurator();
}

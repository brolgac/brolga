package com.sun.net.httpserver;

/** A server over TLS. The library has none, so no {@code create}. */
public abstract class HttpsServer extends HttpServer {
    protected HttpsServer() {}

    public abstract void setHttpsConfigurator(HttpsConfigurator config);

    public abstract HttpsConfigurator getHttpsConfigurator();
}

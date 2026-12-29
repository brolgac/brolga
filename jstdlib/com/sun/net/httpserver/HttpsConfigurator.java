package com.sun.net.httpserver;

import java.util.Objects;

import javax.net.ssl.SSLContext;

/**
 * Chooses the TLS parameters of each connection of an {@link HttpsServer}. The library has no such
 * server, so only a program's own code calls {@link #configure}.
 */
public class HttpsConfigurator {
    private final SSLContext context;

    public HttpsConfigurator(SSLContext context) {
        this.context = Objects.requireNonNull(context, "null SSLContext");
    }

    public SSLContext getSSLContext() {
        return context;
    }

    public void configure(HttpsParameters params) {
        params.setSSLParameters(getSSLContext().getDefaultSSLParameters());
    }
}

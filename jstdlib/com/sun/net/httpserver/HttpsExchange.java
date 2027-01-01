package com.sun.net.httpserver;

import javax.net.ssl.SSLSession;

/**
 * An exchange over TLS. The library's server refuses every client and makes none, so only a
 * program's own classes are one.
 */
public abstract class HttpsExchange extends HttpExchange {
    protected HttpsExchange() {}

    public abstract SSLSession getSSLSession();
}

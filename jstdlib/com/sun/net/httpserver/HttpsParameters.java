package com.sun.net.httpserver;

import java.net.InetSocketAddress;

import javax.net.ssl.SSLParameters;

/** The TLS parameters of one connection, as an {@link HttpsConfigurator} sets them. */
public abstract class HttpsParameters {
    private String[] cipherSuites;
    private String[] protocols;
    private boolean wantClientAuth;
    private boolean needClientAuth;

    protected HttpsParameters() {}

    public abstract HttpsConfigurator getHttpsConfigurator();

    public abstract InetSocketAddress getClientAddress();

    public abstract void setSSLParameters(SSLParameters params);

    @Deprecated(since = "23")
    public String[] getCipherSuites() {
        return cipherSuites == null ? null : cipherSuites.clone();
    }

    @Deprecated(since = "23")
    public void setCipherSuites(String[] cipherSuites) {
        this.cipherSuites = cipherSuites == null ? null : cipherSuites.clone();
    }

    @Deprecated(since = "23")
    public String[] getProtocols() {
        return protocols == null ? null : protocols.clone();
    }

    @Deprecated(since = "23")
    public void setProtocols(String[] protocols) {
        this.protocols = protocols == null ? null : protocols.clone();
    }

    @Deprecated(since = "23")
    public boolean getWantClientAuth() {
        return wantClientAuth;
    }

    @Deprecated(since = "23")
    public void setWantClientAuth(boolean wantClientAuth) {
        this.wantClientAuth = wantClientAuth;
        needClientAuth = false;
    }

    @Deprecated(since = "23")
    public boolean getNeedClientAuth() {
        return needClientAuth;
    }

    @Deprecated(since = "23")
    public void setNeedClientAuth(boolean needClientAuth) {
        this.needClientAuth = needClientAuth;
        wantClientAuth = false;
    }
}

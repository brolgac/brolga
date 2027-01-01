package brolga.internal.httpserver;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.Executor;

import com.sun.net.httpserver.HttpContext;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

/**
 * The HTTPS server. It is {@link Server} in all but what it says on a connection: no program can
 * give it a certificate, so it refuses every client and no handler runs.
 */
final class SecureServer extends HttpsServer {
    private final SecureCore core;
    private volatile HttpsConfigurator configurator;
    /** Whether the configurator had a context when it was set, which is when a probe saw it asked. */
    private volatile boolean hasContext;

    SecureServer() throws IOException {
        core = new SecureCore(this);
    }

    /**
     * A JVM's default context takes a key from these properties and then answers clients, which
     * this server can't, so a program that sets one is told and not left to refuse everybody.
     */
    private static void refuseKey() {
        refuse("javax.net.ssl.keyStore");
        refuse("javax.net.ssl.keyStoreType");
        refuse("javax.net.ssl.keyStoreProvider");
    }

    private static void refuse(String property) {
        if (System.getProperty(property) != null) {
            throw new UnsupportedOperationException("TLS setting not followed: " + property
                    + " (an HTTPS server with a key is not supported)");
        }
    }

    @Override
    public void setHttpsConfigurator(HttpsConfigurator config) {
        // A probe on the JVM: a null is refused first, and then a server that has been started.
        if (config == null) {
            throw new NullPointerException("null HttpsConfigurator");
        }
        if (core.isStarted()) {
            throw new IllegalStateException("server already started");
        }
        refuseKey();
        hasContext = config.getSSLContext() != null;
        configurator = config;
    }

    @Override
    public HttpsConfigurator getHttpsConfigurator() {
        return configurator;
    }

    /** The configurator to ask about a connection, or null when there is no context to use. */
    HttpsConfigurator usable() {
        return hasContext ? configurator : null;
    }

    @Override
    public void start() {
        // The property may have been set since the configurator was.
        if (configurator != null) {
            refuseKey();
        }
        core.start();
    }

    @Override
    public void bind(InetSocketAddress addr, int backlog) throws IOException {
        core.bind(addr, backlog);
    }

    @Override
    public InetSocketAddress getAddress() {
        return core.getAddress();
    }

    @Override
    public void setExecutor(Executor executor) {
        core.setExecutor(executor);
    }

    @Override
    public Executor getExecutor() {
        return core.getExecutor();
    }

    @Override
    public void stop(int delay) {
        core.stop(delay);
    }

    @Override
    public HttpContext createContext(String path, HttpHandler handler) {
        return core.createContext(path, handler);
    }

    @Override
    public HttpContext createContext(String path) {
        return core.createContext(path);
    }

    @Override
    public void removeContext(String path) {
        core.removeContext(path);
    }

    @Override
    public void removeContext(HttpContext context) {
        core.removeContext(context);
    }
}

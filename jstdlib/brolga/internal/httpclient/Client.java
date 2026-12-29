package brolga.internal.httpclient;

import java.io.IOException;
import java.net.Authenticator;
import java.net.ConnectException;
import java.net.CookieHandler;
import java.net.InetSocketAddress;
import java.net.ProtocolException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;

/** A client: its settings, its pool and the exchanges under way. */
final class Client extends HttpClient {
    private final Duration connectTimeout;
    /** The builder's, or null. */
    private final SSLParameters parameters;
    private final Executor executor;
    private final HttpClient.Version version;
    private final HttpClient.Redirect redirect;
    /** Null when no redirect is followed. */
    final Redirects redirects;
    /** Null without a cookie handler. */
    final Cookies cookies;
    /** Null without an authenticator. */
    final Authentication authentication;
    /** Read once, as the first client is built. */
    static final boolean NO_BASIC_TO_PROXY = Settings.noBasicToProxy();

    /** The builder's selector, or null. */
    private final ProxySelector named;
    /** The one that is asked: the default is taken as the client is built (probe `HcProxy`). */
    private final ProxySelector selector;
    final Pool pool = new Pool();
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();
    private final LinkedHashSet<Exchange<?>> running = new LinkedHashSet<>();
    private boolean shutdown;
    private long connections;

    Client(Duration connectTimeout, Executor executor, HttpClient.Version version,
            HttpClient.Redirect redirect, Redirects redirects, ProxySelector named,
            Cookies cookies, Authentication authentication, SSLParameters parameters) {
        this.parameters = parameters;
        this.authentication = authentication;
        this.cookies = cookies;
        this.named = named;
        this.selector = named != null ? named : ProxySelector.getDefault();
        this.redirect = redirect;
        this.redirects = redirects;
        this.connectTimeout = connectTimeout;
        this.executor = executor;
        this.version = version;
    }

    /** The default context is the only one there is. */
    @Override
    public SSLContext sslContext() {
        return ordinaryContext();
    }

    @Override
    public SSLParameters sslParameters() {
        if (parameters == null) {
            return ordinaryContext().getDefaultSSLParameters();
        }
        SSLParameters copy = new SSLParameters();
        copy.setProtocols(parameters.getProtocols());
        return copy;
    }

    private static SSLContext ordinaryContext() {
        try {
            return SSLContext.getDefault();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError("the default context is always there", impossible);
        }
    }

    String[] protocols() {
        return parameters == null ? null : parameters.getProtocols();
    }

    @Override
    public Optional<Duration> connectTimeout() {
        return Optional.ofNullable(connectTimeout);
    }

    @Override
    public HttpClient.Version version() {
        return version;
    }

    @Override
    public Optional<Executor> executor() {
        return Optional.ofNullable(executor);
    }

    @Override
    public HttpClient.Redirect followRedirects() {
        return redirect;
    }

    @Override
    public Optional<CookieHandler> cookieHandler() {
        return cookies == null ? Optional.empty() : Optional.of(cookies.handler);
    }

    @Override
    public Optional<Authenticator> authenticator() {
        return authentication == null
                ? Optional.empty() : Optional.of(authentication.authenticator);
    }

    @Override
    public Optional<ProxySelector> proxy() {
        return Optional.ofNullable(named);
    }

    /**
     * The proxy for a request to {@code uri}, or null to go directly. The selector is asked once
     * for a request and the answer holds for its redirects; the first entry decides, and only an
     * HTTP proxy is one (probes `HcProxy` and `HcProxy2`).
     */
    InetSocketAddress route(URI uri) {
        lock.lock();
        try {
            // A closed client asks nothing.
            if (shutdown) {
                return null;
            }
        } finally {
            lock.unlock();
        }
        if (selector == null) {
            return null;
        }
        List<Proxy> proxies = selector.select(uri);
        if (proxies.isEmpty()) {
            return null;
        }
        Proxy first = proxies.get(0);
        return first.type() == Proxy.Type.HTTP ? (InetSocketAddress) first.address() : null;
    }

    String nextLabel() {
        lock.lock();
        try {
            return Long.toString(++connections);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler)
            throws IOException, InterruptedException {
        Objects.requireNonNull(request);
        Objects.requireNonNull(handler);
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        Exchange<T> exchange = new Exchange<>(this, request, handler);
        if (!admit(exchange)) {
            throw new IOException("closed", new IOException("closed"));
        }
        exchange.askCookies();
        exchange.start();
        try {
            return exchange.response.get();
        } catch (InterruptedException interrupted) {
            exchange.fail(interrupted);
            throw new InterruptedException();
        } catch (ExecutionException failed) {
            throw thrown(failed.getCause());
        } catch (CancellationException cancelled) {
            // The body failed with one: {@code get} throws another, which has it as its cause.
            throw thrown(cancelled.getCause());
        }
    }

    /** Counts an exchange as under way, unless the client has shut down. */
    private boolean admit(Exchange<?> exchange) {
        lock.lock();
        try {
            if (shutdown) {
                return false;
            }
            running.add(exchange);
            return true;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request,
            HttpResponse.BodyHandler<T> handler) {
        return sendAsync(request, handler, null);
    }

    /** No push promise arrives over HTTP/1.1, so the handler of them is never called. */
    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request,
            HttpResponse.BodyHandler<T> handler, HttpResponse.PushPromiseHandler<T> pushes) {
        Objects.requireNonNull(request);
        Objects.requireNonNull(handler);
        Exchange<T> exchange = new Exchange<>(this, request, handler);
        exchange.cancellable();
        if (admit(exchange)) {
            exchange.start();
        } else {
            exchange.response.completeExceptionally(new IOException("closed"));
        }
        return exchange.response;
    }

    /**
     * What {@code send} throws for a failure, which happened on another thread: an exception made
     * here, of the nearest kind that is kept, with the failure's message and, but for a
     * {@code HttpTimeoutException}, the failure as its cause (fixture
     * {@code HttpClientSendKinds}).
     */
    private static IOException thrown(Throwable failure) {
        String text = failure.getMessage();
        IOException made = switch (failure) {
            case IllegalArgumentException argument ->
                    throw new IllegalArgumentException(text, argument);
            case SecurityException refused -> throw new SecurityException(text, refused);
            case HttpConnectTimeoutException late -> new HttpConnectTimeoutException(text);
            case HttpTimeoutException late -> new HttpTimeoutException(text);
            case ConnectException unreached -> new ConnectException(text);
            case ProtocolException protocol -> new ProtocolException(text);
            case SSLHandshakeException handshake -> new SSLHandshakeException(text);
            case SSLException tls -> new SSLException(text);
            default -> new IOException(text);
        };
        if (made.getClass() != HttpTimeoutException.class) {
            made.initCause(failure);
        }
        return made;
    }

    /** An exchange is over: it failed, or it has its response and reads no more. */
    void over(Exchange<?> exchange) {
        lock.lock();
        try {
            if (running.remove(exchange)) {
                changed.signalAll();
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void shutdown() {
        lock.lock();
        try {
            shutdown = true;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
        pool.close();
    }

    @Override
    public void shutdownNow() {
        shutdown();
        List<Exchange<?>> all;
        lock.lock();
        try {
            all = new ArrayList<>(running);
        } finally {
            lock.unlock();
        }
        for (Exchange<?> exchange : all) {
            exchange.fail(new IOException("shutdownNow"));
        }
    }

    @Override
    public boolean awaitTermination(Duration duration) throws InterruptedException {
        long nanos = Exchange.nanos(Objects.requireNonNull(duration));
        lock.lock();
        try {
            while (!shutdown || !running.isEmpty()) {
                if (nanos <= 0) {
                    return false;
                }
                nanos = changed.awaitNanos(nanos);
            }
            return true;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean isTerminated() {
        lock.lock();
        try {
            return shutdown && running.isEmpty();
        } finally {
            lock.unlock();
        }
    }
}

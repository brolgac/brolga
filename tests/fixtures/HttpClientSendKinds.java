import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow.Subscription;
import java.nio.ByteBuffer;
import javax.net.ssl.*;

// What HttpClient.send throws when an answer's body fails with each kind of exception, and what
// join and get throw for the futures of sendAsync.
public class HttpClientSendKinds {
    static class OwnIo extends IOException {
        OwnIo(String message) { super(message); }
    }
    static class OwnHandshake extends SSLHandshakeException {
        OwnHandshake(String message) { super(message); }
    }
    static class OwnConnect extends ConnectException {
        OwnConnect(String message) { super(message); }
    }
    static class OwnArgument extends IllegalArgumentException {
        OwnArgument(String message) { super(message); }
    }

    static class OwnSecurity extends SecurityException {
        OwnSecurity(String message) { super(message); }
    }
    static class OwnProtocol extends ProtocolException {
        OwnProtocol(String message) { super(message); }
    }
    static class OwnTimeout extends HttpTimeoutException {
        OwnTimeout(String message) { super(message); }
    }
    static class OwnConnectTimeout extends HttpConnectTimeoutException {
        OwnConnectTimeout(String message) { super(message); }
    }

    // A program's own code that throws while the answer is on its way.
    enum Place {
        HANDLER, SUBSCRIBED, NEXT, NEXT_UNHEARD, COMPLETE, GET_BODY, MAPPING, CONSUMED, CONSUMED_END,
        LINE_SUBSCRIBED, LINE, LINE_COMPLETE, LINE_FINISHER,
        FLOW_SUBSCRIBED, FLOW_NEXT, FLOW_FINISHER;

        HttpResponse.BodyHandler<String> with(RuntimeException kind) {
            return switch (this) {
                case HANDLER -> info -> { throw kind; };
                case MAPPING -> info -> HttpResponse.BodySubscribers.mapping(
                        HttpResponse.BodySubscribers.discarding(), nothing -> { throw kind; });
                case CONSUMED, CONSUMED_END -> info -> HttpResponse.BodySubscribers.mapping(
                        HttpResponse.BodySubscribers.ofByteArrayConsumer(piece -> {
                            if (piece.isPresent() == (this == CONSUMED)) { throw kind; }
                        }), nothing -> "consumed");
                case LINE_SUBSCRIBED, LINE, LINE_COMPLETE, LINE_FINISHER -> info ->
                        HttpResponse.BodySubscribers.fromLineSubscriber(new Lines(this, kind), lines -> {
                            if (this == LINE_FINISHER) { throw kind; }
                            return "lines";
                        }, java.nio.charset.StandardCharsets.UTF_8, null);
                case FLOW_SUBSCRIBED, FLOW_NEXT, FLOW_FINISHER -> info ->
                        HttpResponse.BodySubscribers.fromSubscriber(new Pieces(this, kind), pieces -> {
                            if (this == FLOW_FINISHER) { throw kind; }
                            return "pieces";
                        });
                default -> info -> new Throwing(this, kind, HttpResponse.BodySubscribers.ofString(
                        java.nio.charset.StandardCharsets.UTF_8));
            };
        }
    }

    record Throwing(Place place, RuntimeException kind, HttpResponse.BodySubscriber<String> to)
            implements HttpResponse.BodySubscriber<String> {
        void at(Place here) {
            if (here == place || here == Place.NEXT && place == Place.NEXT_UNHEARD) { throw kind; }
        }
        public CompletionStage<String> getBody() { at(Place.GET_BODY); return to.getBody(); }
        public void onSubscribe(Subscription s) { at(Place.SUBSCRIBED); to.onSubscribe(s); }
        public void onNext(List<ByteBuffer> item) { at(Place.NEXT); to.onNext(item); }
        public void onError(Throwable failure) {
            told.add(chain(failure, kind));
            if (place != Place.NEXT_UNHEARD) { to.onError(failure); }
        }
        public void onComplete() { at(Place.COMPLETE); to.onComplete(); }
    }

    record Lines(Place place, RuntimeException kind) implements java.util.concurrent.Flow.Subscriber<String> {
        void at(Place here) { if (here == place) { throw kind; } }
        public void onSubscribe(Subscription s) { at(Place.LINE_SUBSCRIBED); s.request(Long.MAX_VALUE); }
        public void onNext(String line) { at(Place.LINE); }
        public void onError(Throwable failure) { told.add(chain(failure, kind)); }
        public void onComplete() { at(Place.LINE_COMPLETE); }
    }

    record Pieces(Place place, RuntimeException kind)
            implements java.util.concurrent.Flow.Subscriber<List<ByteBuffer>> {
        void at(Place here) { if (here == place) { throw kind; } }
        public void onSubscribe(Subscription s) { at(Place.FLOW_SUBSCRIBED); s.request(Long.MAX_VALUE); }
        public void onNext(List<ByteBuffer> item) { at(Place.FLOW_NEXT); }
        public void onError(Throwable failure) { told.add(chain(failure, kind)); }
        // Not one that throws: there a success may overtake the failure, on a JVM too.
        public void onComplete() { }
    }

    // What onError was given. Its call may come after the response has failed.
    static final BlockingQueue<String> told = new LinkedBlockingQueue<>();

    static String chain(Throwable thrown, Throwable kind) {
        var got = new StringJoiner(" <- ");
        for (var t = thrown; t != null; t = t.getCause()) {
            got.add((t == kind ? "ITSELF " : "") + t.getClass().getName() + "(" + t.getMessage() + ")");
        }
        return got.toString();
    }

    record Failing(Throwable with) implements HttpResponse.BodySubscriber<String> {
        public CompletionStage<String> getBody() { return CompletableFuture.failedFuture(with); }
        public void onSubscribe(Subscription s) { s.request(Long.MAX_VALUE); }
        public void onNext(List<ByteBuffer> item) { }
        public void onError(Throwable failure) { }
        public void onComplete() { }
    }

    static void report(String how, Throwable kind, Callable<HttpResponse<String>> call) {
        String got;
        try {
            got = "returned " + call.call().body();
        } catch (Throwable thrown) {
            got = chain(thrown, kind);
        }
        System.out.println(how + " " + kind.getClass().getSimpleName() + ": " + got);
    }

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, 2);
            try (var out = exchange.getResponseBody()) { out.write(new byte[] {'o', 'k'}); }
        });
        server.start();
        var cause = new RuntimeException("cause");
        var withCause = new SSLHandshakeException("m");
        withCause.initCause(cause);
        List<Throwable> kinds = List.of(new IOException("m"), new IOException("m", cause), new IOException((String) null),
                new OwnIo("m"), new FileNotFoundException("m"), new EOFException("m"), new UncheckedIOException("m", new IOException("i")),
                new HttpTimeoutException("m"), new HttpConnectTimeoutException("m"), new SocketTimeoutException("m"),
                new ConnectException("m"), new OwnConnect("m"), new NoRouteToHostException("m"), new BindException("m"),
                new SocketException("m"), new UnknownHostException("m"), new ProtocolException("m"), new MalformedURLException("m"), new HttpRetryException("m", 1),
                new SSLException("m"), new SSLHandshakeException("m"), withCause, new OwnHandshake("m"), new SSLPeerUnverifiedException("m"),
                new SSLProtocolException("m"), new SSLKeyException("m"), new ClosedChannelException(), new NoSuchFileException("m"),
                new AccessDeniedException("m"), new InterruptedIOException("m"), new IllegalArgumentException("m"), new OwnArgument("m"), new NumberFormatException("m"),
                new IllegalStateException("m"), new SecurityException("m"), new NullPointerException("m"), new UnsupportedOperationException("m"),
                new RuntimeException("m"), new RuntimeException((String) null), new CancellationException("m"), new CompletionException("m", cause), new CompletionException("m", new ConnectException("i")),
                new ExecutionException("m", cause), new InterruptedException("m"), new Exception("m"), new Throwable("m"),
                new Error("m"), new AssertionError("m"), new OutOfMemoryError("m"), new StackOverflowError("m"),
                new OwnSecurity("m"), new OwnProtocol("m"), new OwnTimeout("m"), new OwnConnectTimeout("m"));
        try (HttpClient client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + server.getAddress().getPort() + "/")).build();
            if (args.length > 0) {
                // The lines a JVM does not repeat, see below.
                for (var place : List.of(Place.NEXT, Place.CONSUMED)) {
                    var kind = new CompletionException("m", new ConnectException("i"));
                    report(place + " join", kind, () -> client.sendAsync(request, place.with(kind)).join());
                }
                kinds = List.of();
            }
            for (Throwable kind : kinds) {
                report("send", kind, () -> client.send(request, info -> new Failing(kind)));
                report("join", kind,
                        () -> client.sendAsync(request, info -> new Failing(kind)).join());
                report("get", kind,
                        () -> client.sendAsync(request, info -> new Failing(kind)).get());
            }
            for (var place : args.length > 0 ? new Place[0] : Place.values()) {
                for (var kind : List.of(new IllegalArgumentException("m"), new SecurityException("m"), new RuntimeException("m"),
                        new UncheckedIOException("m", new IOException("i")), new CompletionException("m", new ConnectException("i")),
                        new CancellationException("m"))) {
                    report(place + " send", kind, () -> client.send(request, place.with(kind)));
                    // Where onError fails the body after a wrapper from onNext, it races the
                    // exchange for what join throws: a JVM mostly gives a new wrapper, and at
                    // times the program's own.
                    boolean raced = kind instanceof CompletionException
                            && (place == Place.NEXT || place == Place.CONSUMED);
                    if (!raced) {
                        report(place + " join", kind, () -> client.sendAsync(request, place.with(kind)).join());
                    }
                    report(place + " get", kind, () -> client.sendAsync(request, place.with(kind)).get());
                    // Every one of the three calls ends in onError where the wrapper has a cause.
                    if (kind instanceof CompletionException && (place == Place.SUBSCRIBED || place == Place.NEXT
                            || place == Place.NEXT_UNHEARD || place == Place.COMPLETE
                            || place == Place.FLOW_SUBSCRIBED || place == Place.FLOW_NEXT)) {
                        for (int call = 0; call < (raced ? 2 : 3); call++) {
                            System.out.println(place + " onError: " + told.poll(10, TimeUnit.SECONDS));
                        }
                    }
                    told.clear();
                }
            }
        }
        server.stop(0);
    }
}

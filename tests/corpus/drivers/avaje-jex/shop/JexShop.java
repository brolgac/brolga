package shop;

import io.avaje.jex.Jex;
import io.avaje.jex.http.HttpStatus;
import io.avaje.jsonb.Json;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;

/**
 * A small web service with path and query parameters, JSON in both directions, a filter, error
 * handlers, a route group and compressed answers. It asks itself over a socket and prints the
 * answers.
 */
public class JexShop {
    @Json
    public record Product(long id, String name, double price, List<String> tags) {
    }

    @Json
    public record Problem(String message) {
    }

    static class NoSuchProduct extends RuntimeException {
        NoSuchProduct(long id) {
            super("no product " + id);
        }
    }

    static final Map<Long, Product> PRODUCTS = new ConcurrentSkipListMap<>();
    static final AtomicLong NEXT = new AtomicLong(3);

    static Product find(String id) {
        long number = Long.parseLong(id);
        Product product = PRODUCTS.get(number);
        if (product == null) {
            throw new NoSuchProduct(number);
        }
        return product;
    }

    static Jex.Server serve() {
        PRODUCTS.put(1L, new Product(1, "rope", 2.5, List.of("outdoor", "blue")));
        PRODUCTS.put(2L, new Product(2, "caf\u00e9 \"cup\"", 12, List.of()));
        return Jex.create()
                .filter((ctx, chain) -> {
                    ctx.header("X-Shop", "open");
                    if ("closed".equals(ctx.header("X-Ask"))) {
                        ctx.status(HttpStatus.SERVICE_UNAVAILABLE_503).text("closed");
                        return;
                    }
                    chain.proceed();
                })
                .get("/", ctx -> ctx.text("hello"))
                .get("/hello/{name}", ctx -> ctx.text("hello " + ctx.pathParam("name") + " "
                        + ctx.queryParam("greeting", "none") + " " + ctx.queryParams("x")))
                .get("/long", ctx -> {
                    ctx.contentType("text/plain");
                    try (OutputStream out = ctx.outputStream()) {
                        out.write("all work and no play ".repeat(500).getBytes(StandardCharsets.UTF_8));
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                })
                .get("/broken", ctx -> {
                    throw new IllegalStateException("broken");
                })
                .error(NoSuchProduct.class, (ctx, missing) ->
                        ctx.status(HttpStatus.NOT_FOUND_404).json(new Problem(missing.getMessage())))
                .error(NumberFormatException.class, (ctx, wrong) ->
                        ctx.status(HttpStatus.BAD_REQUEST_400).json(new Problem(wrong.getMessage())))
                .group("/products", group -> {
                    group.get("/", ctx -> ctx.json(List.copyOf(PRODUCTS.values())));
                    group.get("/stream", ctx -> ctx.jsonStream(PRODUCTS.values().stream()));
                    group.get("/{id}", ctx -> ctx.json(find(ctx.pathParam("id"))));
                    group.post("/", ctx -> {
                        Product sent = ctx.bodyAsClass(Product.class);
                        Product kept = new Product(NEXT.getAndIncrement(), sent.name(), sent.price(), sent.tags());
                        PRODUCTS.put(kept.id(), kept);
                        ctx.status(HttpStatus.CREATED_201).json(kept);
                    });
                    group.delete("/{id}", ctx -> {
                        PRODUCTS.remove(find(ctx.pathParam("id")).id());
                        ctx.status(HttpStatus.NO_CONTENT_204);
                    });
                })
                .port(0)
                .start();
    }

    static HttpClient client;
    static String base;

    static void ask(String method, String path, String body, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path)).method(method,
                body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            request.headers(headers);
        }
        HttpResponse<byte[]> answer = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        Map<String, List<String>> shown = new TreeMap<>(answer.headers().map());
        shown.remove("date");
        byte[] bytes = answer.body();
        if (answer.headers().firstValue("content-encoding").orElse("").equals("gzip")) {
            shown.remove("content-length");
            bytes = new GZIPInputStream(new ByteArrayInputStream(bytes)).readAllBytes();
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        System.out.println(method + " " + path + " " + answer.statusCode() + " " + shown);
        System.out.println("  " + (text.length() > 200 ? text.length() + " characters, hash " + text.hashCode() : text));
    }

    public static void main(String[] args) throws Exception {
        Jex.Server server = serve();
        client = HttpClient.newHttpClient();
        base = "http://localhost:" + server.port();
        ask("GET", "/", null);
        ask("HEAD", "/", null);
        ask("GET", "/hello/Zo%C3%AB?greeting=good%20day&x=1&x=2", null);
        ask("GET", "/hello/a%2Fb", null);
        ask("GET", "/products", null);
        ask("GET", "/products/stream", null);
        ask("GET", "/products/2", null);
        ask("POST", "/products", "{\"name\":\"lamp\",\"price\":7.25,\"tags\":[\"new\"],\"extra\":{\"a\":[1]}}",
                "Content-Type", "application/json");
        ask("GET", "/products/3", null);
        ask("DELETE", "/products/1", null);
        ask("GET", "/products/1", null);
        ask("GET", "/products/x", null);
        ask("GET", "/long", null);
        ask("GET", "/long", null, "Accept-Encoding", "gzip");
        ask("GET", "/", null, "X-Ask", "closed");
        ask("GET", "/nothing", null);
        ask("PUT", "/products/2", "{}");
        ask("GET", "/broken", null);
        ask("POST", "/products", "{\"name\":", "Content-Type", "application/json");
        server.shutdown();
        System.out.println("done");
    }
}

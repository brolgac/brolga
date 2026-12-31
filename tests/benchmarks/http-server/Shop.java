import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/** A small shop: GET /orders/N looks 60 products up, filters and sorts them, and answers with JSON. */
public final class Shop {
    record Product(int id, String name, String shelf, int cents, int stock) {}

    record Line(Product product, int count, long total) {}

    /**
     * The items of one order, which a real shop would read from its database. They are computed from
     * the order's number, so that the shops in Java, Go and Rust answer alike without a database.
     *
     * <p>The numbers come from a linear congruential generator with Knuth's constants for MMIX.
     * {@link java.util.Random} would need a copy of its algorithm in the other two languages.
     */
    private static final class Items {
        private long state;

        Items(int order) {
            state = order;
        }

        void next() {
            state = state * 6364136223846793005L + 1442695040888963407L;
        }

        int product() {
            return (int) (state >>> 33) % PRODUCTS;
        }

        /** From 1 to 16. */
        int count() {
            return (int) (state >>> 60) + 1;
        }
    }

    private static final int PRODUCTS = 20_000;
    private static final Map<Integer, Product> CATALOGUE = new HashMap<>();

    public static void main(String[] args) throws IOException {
        for (int id = 0; id < PRODUCTS; id++) {
            CATALOGUE.put(id, new Product(id, "Product \"" + id + "\"", "shelf-" + id % 97,
                    100 + id * 7919 % 9_900, id * 31 % 11));
        }
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", Integer.parseInt(args[0])), 1024);
        server.createContext("/orders/", Shop::order);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        System.out.println("ready");
        System.out.flush();
    }

    private static void order(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            int number = Integer.parseInt(path.substring("/orders/".length()));
            byte[] body = json(number, lines(number)).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private static List<Line> lines(int number) {
        List<Line> found = new ArrayList<>();
        Items items = new Items(number);
        for (int i = 0; i < 60; i++) {
            items.next();
            Product product = CATALOGUE.get(items.product());
            int count = items.count();
            found.add(new Line(product, count, (long) count * product.cents()));
        }
        return found.stream()
                .filter(line -> line.product().stock() > 0)
                .sorted(Comparator.comparingLong(Line::total).reversed().thenComparingInt(line -> line.product().id()))
                .limit(20)
                .toList();
    }

    private static String json(int number, List<Line> lines) {
        StringBuilder out = new StringBuilder();
        out.append("{\"order\":").append(number).append(",\"lines\":[");
        long sum = 0;
        for (Line line : lines) {
            if (sum > 0) {
                out.append(',');
            }
            sum += line.total();
            out.append("{\"id\":").append(line.product().id()).append(",\"name\":");
            quoted(out, line.product().name());
            out.append(",\"shelf\":");
            quoted(out, line.product().shelf());
            out.append(",\"count\":").append(line.count()).append(",\"cents\":").append(line.total()).append('}');
        }
        return out.append("],\"cents\":").append(sum).append('}').toString();
    }

    private static void quoted(StringBuilder out, String text) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') {
                out.append('\\');
            }
            out.append(c);
        }
        out.append('"');
    }
}

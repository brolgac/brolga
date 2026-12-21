import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Collections and streams over a small stock list. */
public class Inventory {
    record Item(String name, String category, int quantity, double price) {
        double value() {
            return quantity * price;
        }
    }

    public static void main(String[] args) {
        List<Item> stock = List.of(
                new Item("bolt", "hardware", 400, 0.08),
                new Item("nut", "hardware", 550, 0.05),
                new Item("saw", "tools", 12, 18.50),
                new Item("hammer", "tools", 20, 11.25),
                new Item("glue", "supplies", 60, 3.40),
                new Item("tape", "supplies", 0, 1.10));

        Map<String, List<Item>> byCategory = stock.stream()
                .collect(Collectors.groupingBy(Item::category, TreeMap::new, Collectors.toList()));
        byCategory.forEach((category, items) ->
                System.out.println(category + ": " + items.stream().map(Item::name).toList()));

        Map<String, Double> value = stock.stream()
                .collect(Collectors.toMap(Item::category, Item::value, Double::sum, TreeMap::new));
        value.forEach((category, total) -> System.out.printf("%-10s %8.2f%n", category, total));

        Optional<Item> best = stock.stream().max(Comparator.comparingDouble(Item::value));
        System.out.println("most valuable: " + best.map(Item::name).orElse("none"));

        String empty = stock.stream()
                .filter(i -> i.quantity() == 0)
                .map(Item::name)
                .collect(Collectors.joining(", "));
        System.out.println("out of stock: " + empty);

        var cheapestFirst = new PriorityQueue<>(Comparator.comparingDouble(Item::price));
        cheapestFirst.addAll(stock);
        var order = new ArrayDeque<String>();
        while (!cheapestFirst.isEmpty()) {
            order.push(cheapestFirst.poll().name());
        }
        System.out.println("dearest first: " + order);

        var stats = IntStream.range(1, 1000).filter(n -> n % 7 == 3).summaryStatistics();
        System.out.println(stats.getCount() + " numbers, sum " + stats.getSum() + ", max " + stats.getMax());
    }
}

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

public class CollectionsAndOptional {
    record Key(String group, int id) {}

    public static void main(String[] args) {
        // Boxing and Integer cache identity
        Integer a = 42;
        Integer b = 42;
        Integer c = 500;
        Integer d = 500;
        System.out.println(a == b);
        System.out.println(c.equals(d));
        System.out.println(Long.valueOf(123456789012L).longValue());
        System.out.println(Boolean.valueOf(true).equals(Boolean.TRUE));
        System.out.println(Double.valueOf(3.5).hashCode());
        System.out.println(Float.valueOf(1.25f).hashCode());
        System.out.println(Objects.equals(null, null));
        System.out.println(Objects.equals(null, "x"));

        // Optional combinators and exceptions
        Optional<String> present = Optional.of("hello");
        Optional<String> empty = Optional.empty();
        Optional<String> fromNull = Optional.ofNullable(null);
        System.out.println(present);
        System.out.println(empty);
        System.out.println(present.isPresent());
        System.out.println(fromNull.isEmpty());
        System.out.println(present.map(String::length).filter(n -> n > 3).orElse(-1));
        System.out.println(present.map(String::length).filter(n -> n > 10).orElse(-1));
        System.out.println(empty.orElseGet(() -> "computed"));
        System.out.println(present.flatMap(s -> Optional.of(s + "!")).get());
        present.ifPresent(s -> System.out.println("seen:" + s));
        empty.ifPresent(s -> System.out.println("unreachable"));

        try {
            empty.get();
            System.out.println("fail-get");
        } catch (NoSuchElementException ex) {
            System.out.println("caught-nsee");
        }
        try {
            Optional.of(null);
            System.out.println("fail-of-null");
        } catch (NullPointerException ex) {
            System.out.println("caught-npe");
        }

        // ArrayList growth, iteration, removal, equality
        List<String> list = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            list.add("v" + i);
        }
        System.out.println(list.size());
        System.out.println(list.get(0) + "," + list.get(11));
        System.out.println(list.set(2, "TWO"));
        System.out.println(list.remove(1));
        System.out.println(list.contains("TWO"));
        System.out.println(list.indexOf("v11"));
        System.out.println(list);

        int totalLen = 0;
        for (String item : list) {
            totalLen += item.length();
        }
        System.out.println(totalLen);

        try {
            list.get(99);
            System.out.println("fail-oob");
        } catch (IndexOutOfBoundsException ex) {
            System.out.println("caught-oob");
        }

        // HashMap with resizing, overwrites, removals, null key, and record keys
        Map<Key, Integer> map = new HashMap<>();
        for (int i = 0; i < 30; i++) {
            map.put(new Key("g" + (i % 5), i), i * 10);
        }
        System.out.println(map.size());
        System.out.println(map.get(new Key("g2", 17)));
        System.out.println(map.put(new Key("g2", 17), 999));
        System.out.println(map.get(new Key("g2", 17)));
        System.out.println(map.containsKey(new Key("g0", 25)));
        System.out.println(map.remove(new Key("g0", 25)));
        System.out.println(map.containsKey(new Key("g0", 25)));
        System.out.println(map.getOrDefault(new Key("g0", 25), -1));
        map.put(null, 777);
        System.out.println(map.get(null));
        System.out.println(map.size());
        map.clear();
        System.out.println(map.isEmpty());
    }
}

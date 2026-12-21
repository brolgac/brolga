import java.util.*;
import java.util.function.Supplier;

/**
 * A thread calls a method of a Collections.synchronized* wrapper whose callback yields, or walks
 * the wrapper while holding its lock as the API documentation requires, while another thread
 * changes the same wrapper or one of its views. Every access through the wrapper is one step, so
 * the other thread waits.
 */
public class SynchronizedWrappersYield {
    static volatile boolean inside;

    static void pause(Object target) {
        inside = true;
        for (int k = 0; k < 100; k++) {
            Thread.yield();
        }
        System.out.println("  callback holds the wrapper: " + Thread.holdsLock(target));
    }

    static void race(String name, Runnable write, Runnable other, Supplier<Object> state)
            throws InterruptedException {
        System.out.println(name);
        inside = false;
        Thread writer = Thread.ofVirtual().start(() -> {
            try {
                write.run();
            } catch (RuntimeException e) {
                System.out.println("  writer threw " + e.getClass().getSimpleName());
            }
        });
        while (!inside) {
            Thread.yield();
        }
        Thread second = Thread.ofVirtual().start(() -> {
            try {
                other.run();
                System.out.println("  other done");
            } catch (RuntimeException e) {
                System.out.println("  other threw " + e.getClass().getSimpleName());
            }
        });
        writer.join();
        second.join();
        System.out.println("  final " + state.get());
    }

    static void all() throws InterruptedException {
        Map<String, String> m1 = Collections.synchronizedMap(new HashMap<>());
        race("synchronizedMap.computeIfAbsent",
                () -> m1.computeIfAbsent("k", k -> {
                    pause(m1);
                    return "computed";
                }),
                () -> m1.put("k", "other"), () -> m1);

        Map<String, String> m2 = Collections.synchronizedMap(new HashMap<>(Map.of("a", "1", "b", "2")));
        race("synchronizedMap.values().removeIf",
                () -> m2.values().removeIf(v -> {
                    if (v.equals("1")) {
                        pause(m2);
                    }
                    return v.equals("1");
                }),
                () -> m2.put("c", "3"), () -> new TreeMap<>(m2));

        List<String> l1 = Collections.synchronizedList(new ArrayList<>(List.of("a", "b")));
        race("synchronizedList walked under its lock",
                () -> {
                    synchronized (l1) {
                        for (String s : l1) {
                            if (s.equals("a")) {
                                pause(l1);
                            }
                        }
                    }
                },
                () -> l1.add("o"), () -> l1);

        List<String> l2 = Collections.synchronizedList(new ArrayList<>(List.of("a", "b", "c")));
        race("synchronizedList.subList(0, 2).replaceAll",
                () -> l2.subList(0, 2).replaceAll(s -> {
                    if (s.equals("a")) {
                        pause(l2);
                    }
                    return s.toUpperCase();
                }),
                () -> l2.add("o"), () -> l2);

        Set<String> s1 = Collections.synchronizedSet(new LinkedHashSet<>(List.of("a", "b")));
        race("synchronizedSet.forEach",
                () -> s1.forEach(s -> {
                    if (s.equals("a")) {
                        pause(s1);
                    }
                }),
                () -> s1.add("c"), () -> s1);

        SortedSet<String> s2 = Collections.synchronizedSortedSet(new TreeSet<>(List.of("a", "b", "c")));
        race("synchronizedSortedSet.headSet(\"c\").removeIf",
                () -> s2.headSet("c").removeIf(s -> {
                    if (s.equals("a")) {
                        pause(s2);
                    }
                    return s.equals("b");
                }),
                () -> s2.add("a2"), () -> s2);

        NavigableSet<String> s3 = Collections.synchronizedNavigableSet(new TreeSet<>(List.of("a", "c")));
        race("synchronizedNavigableSet.descendingSet().removeIf",
                () -> s3.descendingSet().removeIf(s -> {
                    if (s.equals("c")) {
                        pause(s3);
                    }
                    return false;
                }),
                () -> s3.add("b"), () -> s3);

        SortedMap<String, String> m3 = Collections.synchronizedSortedMap(new TreeMap<>(Map.of("a", "1")));
        race("synchronizedSortedMap.merge",
                () -> m3.merge("a", "2", (p, q) -> {
                    pause(m3);
                    return p + q;
                }),
                () -> m3.put("a", "9"), () -> m3);

        NavigableMap<String, String> m4 =
                Collections.synchronizedNavigableMap(new TreeMap<>(Map.of("a", "1", "c", "3")));
        race("synchronizedNavigableMap.headMap(\"z\", true).compute",
                () -> m4.headMap("z", true).compute("c", (k, v) -> {
                    pause(m4);
                    return v + "!";
                }),
                () -> m4.put("c", "other"), () -> m4);

        NavigableMap<String, String> m5 =
                Collections.synchronizedNavigableMap(new TreeMap<>(Map.of("a", "1", "c", "3")));
        race("synchronizedNavigableMap.navigableKeySet().removeIf",
                () -> m5.navigableKeySet().removeIf(k -> {
                    if (k.equals("a")) {
                        pause(m5);
                    }
                    return k.equals("a");
                }),
                () -> m5.put("b", "2"), () -> m5);
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                all();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}

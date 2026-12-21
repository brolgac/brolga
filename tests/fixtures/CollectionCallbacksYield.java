import java.util.*;
import java.util.function.Supplier;

/**
 * A thread calls a method of Vector, Hashtable or Properties whose callback yields, while another
 * thread changes the same collection. Where the JVM holds the monitor across the callback, the
 * other thread waits and the call is one step; where it does not, the other thread runs inside
 * the pause. The output depends only on that wait.
 */
public class CollectionCallbacksYield {
    static volatile boolean inside;

    static void pause(Object target) {
        inside = true;
        for (int k = 0; k < 100; k++) {
            Thread.yield();
        }
        System.out.println("  callback holds the monitor: " + Thread.holdsLock(target));
    }

    /** A collection whose toArray yields, for Vector.addAll. */
    static final class SlowCollection extends AbstractCollection<String> {
        final Object target;

        SlowCollection(Object target) {
            this.target = target;
        }

        @Override
        public Object[] toArray() {
            pause(target);
            return new Object[] {"x"};
        }

        @Override
        public Iterator<String> iterator() {
            return List.of("x").iterator();
        }

        @Override
        public int size() {
            return 1;
        }
    }

    /** A key whose equals yields once, after {@link #armed} is set. */
    static final class SlowKey {
        static volatile Object armed;
        final String name;

        SlowKey(String name) {
            this.name = name;
        }

        @Override
        public boolean equals(Object o) {
            if (armed != null) {
                Object target = armed;
                armed = null;
                pause(target);
            }
            return o instanceof SlowKey k && k.name.equals(name);
        }

        @Override
        public int hashCode() {
            return 7;
        }
    }

    static void race(String name, Runnable write, Runnable other, Supplier<Object> state) throws InterruptedException {
        System.out.println(name);
        inside = false;
        Thread writer = Thread.ofVirtual().start(write);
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

    static Runnable guarded(Runnable body) {
        return () -> {
            try {
                body.run();
            } catch (RuntimeException e) {
                System.out.println("  writer threw " + e.getClass().getSimpleName());
            }
        };
    }

    static void all() throws InterruptedException {
        Vector<String> v1 = new Vector<>(List.of("a"));
        race("Vector.addAll(Collection)",
                guarded(() -> v1.addAll(new SlowCollection(v1))),
                () -> v1.add("o"), () -> v1);

        Vector<String> v2 = new Vector<>(List.of("a", "b"));
        race("Vector.iterator().forEachRemaining",
                guarded(() -> v2.iterator().forEachRemaining(s -> {
                    if (s.equals("a")) {
                        pause(v2);
                    }
                })),
                () -> v2.add("o"), () -> v2);

        Vector<String> v3 = new Vector<>(List.of("a", "b", "c"));
        race("Vector.subList(0, 2).replaceAll",
                guarded(() -> v3.subList(0, 2).replaceAll(s -> {
                    if (s.equals("a")) {
                        pause(v3);
                    }
                    return s.toUpperCase();
                })),
                () -> v3.add("o"), () -> v3);

        Hashtable<String, String> h1 = new Hashtable<>();
        race("Hashtable.computeIfAbsent",
                guarded(() -> h1.computeIfAbsent("k", k -> {
                    pause(h1);
                    return "computed";
                })),
                () -> h1.put("k", "other"), () -> h1);

        Hashtable<String, String> h2 = new Hashtable<>(Map.of("a", "1"));
        race("Hashtable.merge",
                guarded(() -> h2.merge("a", "2", (p, q) -> {
                    pause(h2);
                    return p + q;
                })),
                () -> h2.put("a", "9"), () -> h2);

        Hashtable<String, String> h3 = new Hashtable<>(Map.of("a", "1"));
        race("Hashtable.forEach",
                guarded(() -> h3.forEach((k, val) -> pause(h3))),
                () -> h3.put("b", "2"), () -> h3);

        Hashtable<String, String> h4 = new Hashtable<>(Map.of("a", "1", "b", "2"));
        race("Hashtable.keySet().removeIf",
                guarded(() -> h4.keySet().removeIf(k -> {
                    if (k.equals("a")) {
                        pause(h4);
                    }
                    return k.equals("a");
                })),
                () -> h4.put("c", "3"), () -> new TreeMap<>(h4));

        Properties p1 = new Properties();
        p1.put(new SlowKey("k"), "v");
        race("Properties.get while another thread fills the table",
                guarded(() -> {
                    SlowKey.armed = p1;
                    System.out.println("  get returned " + p1.get(new SlowKey("k")));
                }),
                () -> {
                    for (int i = 0; i < 50; i++) {
                        p1.put("key" + i, "value");
                    }
                }, () -> p1.size());

        Properties p2 = new Properties();
        p2.setProperty("a", "1");
        race("Properties.computeIfAbsent",
                guarded(() -> p2.computeIfAbsent("b", k -> {
                    pause(p2);
                    return "computed";
                })),
                () -> p2.setProperty("b", "other"), () -> new TreeMap<>(p2));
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

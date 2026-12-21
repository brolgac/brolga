import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Threads use one ConcurrentHashMap while a compute function, or a key's or value's equals,
 * yields. A compute is atomic, so another thread's write of the same key comes after it; a get
 * reflects the last completed update; a second computeIfAbsent of the key waits for the first; a
 * put whose key's equals yields leaves one entry; computations of different keys by different threads do not
 * see each other as recursive, and may end in any order; a conditional remove is atomic; and a
 * lookup finds its key while another thread grows the table. Each step waits for the state it
 * needs, so the output depends only on what the API documentation specifies.
 */
public class ConcurrentMapYields {
    static volatile boolean inside;

    static void pause(int yields) {
        inside = true;
        for (int i = 0; i < yields; i++) {
            Thread.yield();
        }
    }

    static void untilInside() {
        while (!inside) {
            Thread.yield();
        }
        inside = false;
    }

    /** A key or value whose equals yields once when armed. */
    static final class Slow {
        static volatile boolean armed;
        final String name;

        Slow(String name) {
            this.name = name;
        }

        @Override
        public boolean equals(Object o) {
            if (armed) {
                armed = false;
                pause(100);
            }
            return o instanceof Slow s && s.name.equals(name);
        }

        @Override
        public int hashCode() {
            return 7;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static void sameKeyWaits() throws InterruptedException {
        System.out.println("a write of the key being computed comes after the computation");
        ConcurrentHashMap<String, String> map = new ConcurrentHashMap<>();
        Thread a = Thread.ofVirtual().start(() -> {
            String v = map.computeIfAbsent("k", k -> {
                pause(100);
                return "computed";
            });
            System.out.println("  a computed " + v);
        });
        untilInside();
        System.out.println("  get while computing: " + map.get("k"));
        Thread b = Thread.ofVirtual().start(() -> System.out.println("  b put replaced " + map.put("k", "b")));
        a.join();
        b.join();
        System.out.println("  final " + map);
    }

    static void secondComputeWaits() throws InterruptedException {
        System.out.println("a second computeIfAbsent of the key waits and takes the first result");
        ConcurrentHashMap<String, String> map = new ConcurrentHashMap<>();
        Thread a = Thread.ofVirtual().start(() -> map.computeIfAbsent("j", k -> {
            pause(100);
            return "first";
        }));
        untilInside();
        boolean[] ran = new boolean[1];
        Thread c = Thread.ofVirtual().start(() -> {
            String v = map.computeIfAbsent("j", k -> {
                ran[0] = true;
                return "second";
            });
            System.out.println("  c got " + v + ", its function ran " + ran[0]);
        });
        a.join();
        c.join();
    }

    static void keyEqualsYields() throws InterruptedException {
        System.out.println("a put whose key's equals yields while another thread puts the same key");
        ConcurrentHashMap<Slow, String> map = new ConcurrentHashMap<>();
        map.put(new Slow("other"), "o");
        Slow.armed = true;
        Thread a = Thread.ofVirtual().start(() -> map.put(new Slow("k"), "a"));
        untilInside();
        Thread b = Thread.ofVirtual().start(() -> map.put(new Slow("k"), "b"));
        a.join();
        b.join();
        String v = map.get(new Slow("k"));
        System.out.println("  size " + map.size() + ", value is a or b " + (v.equals("a") || v.equals("b")));
    }

    static void differentKeys() throws InterruptedException {
        System.out.println("computations of different keys end in either order");
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();
        Thread a = Thread.ofVirtual().start(() -> {
            try {
                map.compute("long", (k, v) -> {
                    pause(200);
                    return 1;
                });
            } catch (IllegalStateException e) {
                System.out.println("  a threw " + e.getMessage());
            }
        });
        untilInside();
        Thread b = Thread.ofVirtual().start(() -> {
            try {
                map.merge("short", 2, Integer::sum);
                map.computeIfPresent("short", (k, v) -> {
                    pause(5);
                    return v + 1;
                });
            } catch (IllegalStateException e) {
                System.out.println("  b threw " + e.getMessage());
            }
        });
        a.join();
        b.join();
        System.out.println("  final " + new TreeMap<>(map));
    }

    static void conditionalRemove() throws InterruptedException {
        System.out.println("a conditional remove is atomic while the value's equals yields");
        ConcurrentHashMap<String, Slow> map = new ConcurrentHashMap<>();
        map.put("k", new Slow("v"));
        Slow.armed = true;
        Thread a = Thread.ofVirtual().start(() -> System.out.println("  a removed " + map.remove("k", new Slow("v"))));
        untilInside();
        Thread b = Thread.ofVirtual().start(() -> System.out.println("  b replace found " + map.replace("k", new Slow("w"))));
        a.join();
        b.join();
        System.out.println("  final " + map);
    }

    static void lookupDuringGrowth() throws InterruptedException {
        System.out.println("a lookup finds its key while another thread grows the table");
        ConcurrentHashMap<Object, String> map = new ConcurrentHashMap<>();
        map.put(new Slow("k"), "v");
        Slow.armed = true;
        Thread a = Thread.ofVirtual().start(() -> System.out.println("  a got " + map.get(new Slow("k"))));
        untilInside();
        Thread b = Thread.ofVirtual().start(() -> {
            for (int i = 0; i < 200; i++) {
                map.put("key" + i, "x");
            }
        });
        a.join();
        b.join();
        System.out.println("  size " + map.size());
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                sameKeyWaits();
                secondComputeWaits();
                keyEqualsYields();
                differentKeys();
                conditionalRemove();
                lookupDuringGrowth();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}

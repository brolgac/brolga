import java.util.concurrent.ConcurrentHashMap;

// A lookup whose equals waits for another thread to change the map, a thousand times at most.
public class ChmLookupRestarts {
    static volatile boolean done;
    static volatile int changes;
    static int calls;

    static final class Key {
        @Override
        public int hashCode() {
            return 1;
        }

        @Override
        public boolean equals(Object other) {
            if (++calls <= 1000) {
                int before = changes;
                while (changes == before) {
                    Thread.yield();
                }
            }
            return other instanceof Key;
        }
    }

    public static void main(String[] args) throws Exception {
        ConcurrentHashMap<Object, String> map = new ConcurrentHashMap<>();
        map.put(new Key(), "one");
        Thread writer = new Thread(() -> {
            while (!done) {
                map.put("other", "x");
                map.remove("other");
                changes++;
                Thread.yield();
            }
        });
        writer.start();
        String found = map.get(new Key());
        done = true;
        writer.join();
        System.out.println(found + ", equals calls: " + calls);
    }
}

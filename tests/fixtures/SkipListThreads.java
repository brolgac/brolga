import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

/**
 * ConcurrentSkipListMap and ConcurrentSkipListSet between threads. One thread is in the middle
 * of an iteration, or inside the code a search, a compute or a bulk call runs, when another
 * thread puts and removes; two threads work on one map in step, each inside its callback while
 * the other moves on; and a producer, a consumer and an iterating observer share one. Every line
 * is the same in any order the threads may run, and an iteration prints only what it must show
 * whatever it saw of the changes made beside it.
 */
public class SkipListThreads {
    /** More steps than any walk in a case takes; one that goes past it has not ended. */
    static final int LIMIT = 5000;
    static int steps;

    static void step() {
        if (++steps > LIMIT) {
            throw new AssertionError("a walk took more than " + LIMIT + " steps");
        }
    }

    /** What the next comparison does, once. */
    static Runnable during;

    record K(int id) implements Comparable<K> {
        @Override
        public int compareTo(K other) {
            step();
            Runnable once = during;
            during = null;
            if (once != null) {
                once.run();
            }
            return Integer.compare(id, other.id);
        }

        @Override
        public String toString() {
            return "K" + id;
        }
    }

    static K k(int id) {
        return new K(id);
    }

    static ConcurrentSkipListMap<K, String> m;

    static void fill(int count) {
        during = null;
        m = new ConcurrentSkipListMap<>();
        for (int i = 1; i <= count; i++) {
            m.put(k(i * 10), "v" + i * 10);
        }
    }

    static void join(Thread thread) {
        try {
            thread.join();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** Runs the change on another thread while this one waits where it is. */
    static void elsewhere(Runnable change) {
        Thread other = new Thread(change);
        other.start();
        join(other);
    }

    static Runnable onAnotherThread(Runnable change) {
        return () -> elsewhere(change);
    }

    static void drop(int... ids) {
        for (int id : ids) {
            m.remove(k(id));
        }
    }

    static void give(int... ids) {
        for (int id : ids) {
            m.put(k(id), "n" + id);
        }
    }

    static void show(String label, Supplier<Object> call) {
        String outcome;
        steps = 0;
        try {
            outcome = String.valueOf(call.get());
        } catch (RuntimeException e) {
            outcome = e.getClass().getName();
        }
        during = null;
        steps = 0;
        int counted = 0;
        K before = null;
        boolean whole = true;
        for (K key : m.keySet()) {
            step();
            whole &= before == null || before.id() < key.id();
            whole &= m.containsKey(key);
            before = key;
            counted++;
        }
        steps = 0;
        System.out.println("  " + label + ": " + outcome + " " + m + " " + m.size()
                + (whole && counted == m.size() ? "" : " NOT WHOLE"));
    }

    /** The ids among the given ones, in the order the list has them. */
    static List<Integer> among(List<K> seen, Integer... ids) {
        List<Integer> found = new ArrayList<>();
        for (K key : seen) {
            found.add(key.id());
        }
        found.retainAll(List.of(ids));
        return found;
    }

    /** One thread is where the label says while another changes the map. */
    static void whileAnotherThreadChanges() {
        System.out.println("another thread changes the map");
        fill(6);
        show("an iteration, keys removed and added", () -> {
            List<K> seen = new ArrayList<>();
            Iterator<K> it = m.keySet().iterator();
            seen.add(it.next());
            elsewhere(() -> {
                drop(10, 30);
                give(5, 35, 70);
            });
            seen.add(it.next());
            elsewhere(() -> {
                drop(20, 50);
                give(25, 80);
            });
            while (it.hasNext()) {
                step();
                seen.add(it.next());
            }
            return "kept ones once each " + among(seen, 40, 60);
        });
        fill(6);
        show("a descending iteration, keys removed and added", () -> {
            List<K> seen = new ArrayList<>();
            Iterator<K> it = m.descendingKeySet().iterator();
            seen.add(it.next());
            elsewhere(() -> {
                drop(60, 40);
                give(65, 45, 5);
            });
            seen.add(it.next());
            elsewhere(() -> drop(50, 20));
            while (it.hasNext()) {
                step();
                seen.add(it.next());
            }
            return "kept ones once each " + among(seen, 30, 10);
        });
        fill(6);
        show("an iteration, everything removed", () -> {
            Iterator<Map.Entry<K, String>> it = m.entrySet().iterator();
            it.next();
            boolean promised = it.hasNext();
            elsewhere(m::clear);
            Map.Entry<K, String> given = it.next();
            elsewhere(() -> give(90));
            int more = 0;
            while (it.hasNext()) {
                step();
                more += it.next().getKey().id() == 90 ? 0 : 1;
            }
            return promised + " " + given + " " + more;
        });
        fill(6);
        show("an iteration that removes, its key removed and mapped again", () -> {
            Iterator<K> it = m.keySet().iterator();
            it.next();
            it.next();
            elsewhere(() -> drop(20));
            it.remove();
            elsewhere(() -> give(20));
            it.next();
            it.remove();
            return "removed";
        });
        fill(6);
        show("a range's iteration, keys removed at both ends", () -> {
            List<K> seen = new ArrayList<>();
            ConcurrentNavigableMap<K, String> range = m.subMap(k(20), true, k(50), true);
            Iterator<K> it = range.keySet().iterator();
            seen.add(it.next());
            elsewhere(() -> {
                drop(20, 30, 50, 60);
                give(15, 45, 55);
            });
            while (it.hasNext()) {
                step();
                seen.add(it.next());
            }
            return "kept ones once each " + among(seen, 20, 40) + " " + range.size();
        });

        fill(6);
        during = onAnotherThread(() -> {
            drop(10, 20);
            give(25, 70);
        });
        show("get, other keys removed and added", () -> m.get(k(50)));
        fill(6);
        during = onAnotherThread(m::clear);
        show("get of an absent key, everything removed", () -> m.get(k(55)));
        fill(6);
        during = onAnotherThread(() -> drop(30, 40));
        show("put, its neighbours removed", () -> m.put(k(35), "new"));
        fill(6);
        during = onAnotherThread(() -> give(31, 32, 33, 34, 36, 37, 38, 39));
        show("put, neighbours added", () -> m.put(k(35), "new"));
        fill(6);
        during = onAnotherThread(() -> drop(20, 40));
        show("remove, its neighbours removed", () -> m.remove(k(30)));
        fill(6);
        during = onAnotherThread(() -> drop(40, 50));
        show("higherKey, the next two removed", () -> m.higherKey(k(30)));
        fill(6);
        during = onAnotherThread(() -> drop(10, 60));
        show("a range's ends, the ends of the map removed", () -> {
            ConcurrentNavigableMap<K, String> range = m.subMap(k(20), true, k(50), true);
            return range.firstKey() + " " + range.lastKey() + " " + range.size();
        });
        fill(6);
        show("compute, the key mapped to another value meanwhile", () -> {
            int[] applied = {0};
            return m.compute(k(30), (key, old) -> {
                step();
                if (applied[0]++ == 0) {
                    elsewhere(() -> m.put(key, "theirs"));
                }
                return old + "!";
            }) + " after " + applied[0];
        });
        fill(6);
        show("compute, the key removed meanwhile", () -> {
            int[] applied = {0};
            return m.compute(k(30), (key, old) -> {
                step();
                if (applied[0]++ == 0) {
                    elsewhere(() -> m.remove(key));
                }
                return old + "!";
            }) + " after " + applied[0];
        });
        fill(6);
        show("computeIfAbsent, the key mapped meanwhile", () -> m.computeIfAbsent(k(35), key -> {
            step();
            elsewhere(() -> m.put(key, "theirs"));
            return "mine";
        }));
        fill(6);
        show("merge, the key mapped to another value meanwhile", () -> {
            int[] applied = {0};
            return m.merge(k(30), "+", (old, given) -> {
                step();
                if (applied[0]++ == 0) {
                    elsewhere(() -> m.put(k(30), "theirs"));
                }
                return old + given;
            }) + " after " + applied[0];
        });
        fill(6);
        show("forEach, others removed", () -> {
            List<K> seen = new ArrayList<>();
            m.forEach((key, value) -> {
                step();
                if (key.id() == 20) {
                    elsewhere(() -> drop(10, 20, 30));
                }
                seen.add(key);
            });
            return "kept ones once each " + among(seen, 40, 50, 60);
        });
        fill(6);
        show("replaceAll, others removed and one replaced", () -> {
            m.replaceAll((key, value) -> {
                step();
                if (key.id() == 20) {
                    elsewhere(() -> {
                        drop(10, 30);
                        m.put(k(60), "theirs");
                    });
                }
                return value + "'";
            });
            return "returned";
        });
        fill(6);
        show("removeIf, others removed and added", () -> {
            Runnable[] once = {onAnotherThread(() -> {
                drop(10, 40);
                give(5);
            })};
            return m.keySet().removeIf(key -> {
                step();
                Runnable change = once[0];
                once[0] = null;
                if (change != null) {
                    change.run();
                }
                return key.id() == 20 || key.id() == 50;
            });
        });
        fill(0);
        show("remove(key, value) and replace, the value replaced meanwhile", () -> {
            ConcurrentSkipListMap<Integer, Tested> tested = new ConcurrentSkipListMap<>();
            tested.put(1, new Tested("a"));
            tested.put(2, new Tested("b"));
            tested.put(3, new Tested("c"));
            Tested.during = onAnotherThread(() -> tested.put(1, new Tested("a")));
            boolean removed = tested.remove(1, new Tested("a"));
            Tested.during = onAnotherThread(() -> tested.put(2, new Tested("other")));
            boolean replaced = tested.replace(2, new Tested("b"), new Tested("new"));
            Tested.during = onAnotherThread(() -> tested.remove(3));
            boolean gone = tested.remove(3, new Tested("c"));
            return removed + " " + replaced + " " + gone + " " + tested;
        });
    }

    /** A value whose equality test runs a change, once. */
    static final class Tested {
        static Runnable during;
        final String name;

        Tested(String name) {
            this.name = name;
        }

        @Override
        public boolean equals(Object o) {
            step();
            Runnable once = during;
            during = null;
            if (once != null) {
                once.run();
            }
            return o instanceof Tested t && t.name.equals(name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** One of two threads that run in turns. */
    static final class Turn {
        static final int FOR_GOOD = 1 << 20;
        final Semaphore mine;
        final Semaphore theirs;

        Turn(Semaphore mine, Semaphore theirs) {
            this.mine = mine;
            this.theirs = theirs;
        }

        /** Lets the other thread run until it passes the turn back. */
        void pass() {
            theirs.release();
            mine.acquireUninterruptibly();
        }

        /** Lets the other thread run on by itself. */
        void leave() {
            theirs.release(FOR_GOOD);
        }
    }

    /**
     * Runs both calls, each on its own thread, with the turn changing each time either reaches
     * its callback, so each is inside its callback while the other moves on. A call that throws
     * still lets the other one run on, so neither waits for good.
     */
    static void inTurns(Runnable[] passes, Runnable first, Runnable second) {
        Semaphore a = new Semaphore(0);
        Semaphore b = new Semaphore(0);
        Turn one = new Turn(a, b);
        Turn two = new Turn(b, a);
        Thread other = new Thread(() -> {
            passes[1] = two::pass;
            two.mine.acquireUninterruptibly();
            try {
                second.run();
            } finally {
                two.leave();
            }
        });
        passes[0] = one::pass;
        other.start();
        try {
            first.run();
        } finally {
            one.leave();
            join(other);
        }
    }

    static void inStep() {
        System.out.println("two threads in step");
        fill(12);
        show("two removeIf calls", () -> {
            Runnable[] passes = new Runnable[2];
            boolean[] changed = new boolean[2];
            inTurns(passes, () -> changed[0] = m.keySet().removeIf(key -> {
                step();
                passes[0].run();
                return key.id() % 20 == 0;
            }), () -> changed[1] = m.keySet().removeIf(key -> {
                step();
                passes[1].run();
                return key.id() % 30 == 0;
            }));
            return changed[0] + " " + changed[1];
        });

        fill(8);
        show("forEach beside removeIf", () -> {
            Runnable[] passes = new Runnable[2];
            List<K> seen = new ArrayList<>();
            inTurns(passes, () -> m.forEach((key, value) -> {
                step();
                passes[0].run();
                seen.add(key);
            }), () -> m.values().removeIf(value -> {
                step();
                passes[1].run();
                return value.endsWith("20") || value.endsWith("40") || value.endsWith("60") || value.endsWith("80");
            }));
            return "kept ones once each " + among(seen, 10, 30, 50, 70);
        });

        fill(8);
        show("an iteration beside polls from the front", () -> {
            Runnable[] passes = new Runnable[2];
            List<K> seen = new ArrayList<>();
            inTurns(passes, () -> {
                for (K key : m.keySet()) {
                    step();
                    passes[0].run();
                    seen.add(key);
                }
            }, () -> {
                for (int i = 0; i < 6; i++) {
                    m.pollFirstEntry();
                    passes[1].run();
                }
            });
            return "kept ones once each " + among(seen, 70, 80);
        });

        ConcurrentSkipListMap<String, Integer> counts = new ConcurrentSkipListMap<>();
        fill(0);
        show("two threads count in compute, each inside its function as the other writes", () -> {
            Runnable[] passes = new Runnable[2];
            int[] applied = new int[2];
            Runnable[] count = new Runnable[2];
            for (int who = 0; who < 2; who++) {
                int me = who;
                count[who] = () -> {
                    for (int i = 0; i < 10; i++) {
                        counts.compute("n", (key, old) -> {
                            step();
                            applied[me]++;
                            passes[me].run();
                            return old == null ? 1 : old + 1;
                        });
                    }
                };
            }
            inTurns(passes, count[0], count[1]);
            return counts + " " + (applied[0] + applied[1] >= 20);
        });
        counts.clear();
        show("two threads count in merge and in computeIfAbsent", () -> {
            Runnable[] passes = new Runnable[2];
            Runnable[] count = new Runnable[2];
            for (int who = 0; who < 2; who++) {
                int me = who;
                count[who] = () -> {
                    for (int i = 0; i < 10; i++) {
                        counts.merge("n", 1, (old, one) -> {
                            step();
                            passes[me].run();
                            return old + one;
                        });
                        counts.computeIfAbsent("first", key -> {
                            step();
                            passes[me].run();
                            return me;
                        });
                        counts.computeIfPresent("n", (key, old) -> {
                            step();
                            passes[me].run();
                            return old + 100;
                        });
                    }
                };
            }
            inTurns(passes, count[0], count[1]);
            return counts.get("n") + " " + counts.containsKey("first") + " " + counts.size();
        });

        show("two threads put and remove in a set, each inside a comparison as the other writes", () -> {
            Runnable[] passes = new Runnable[2];
            Runnable[] pass = new Runnable[1];
            int[] turns = {0};
            ConcurrentSkipListSet<Integer> set = new ConcurrentSkipListSet<>((a, b) -> {
                step();
                Runnable once = pass[0];
                pass[0] = null;
                if (once != null && turns[0]++ < 200) {
                    once.run();
                }
                return Integer.compare(a, b);
            });
            for (int i = 0; i < 40; i += 2) {
                set.add(i);
            }
            int[] added = new int[2];
            int[] removed = new int[2];
            Runnable[] work = new Runnable[2];
            for (int who = 0; who < 2; who++) {
                int me = who;
                work[who] = () -> {
                    for (int i = 0; i < 40; i++) {
                        pass[0] = passes[me];
                        if ((i + me) % 2 == 0 && set.add(i)) {
                            added[me]++;
                        }
                        pass[0] = passes[me];
                        if (set.remove(39 - i)) {
                            removed[me]++;
                        }
                    }
                };
            }
            inTurns(passes, work[0], work[1]);
            pass[0] = null;
            int size = 0;
            Integer before = null;
            boolean ordered = true;
            for (Integer e : set) {
                step();
                ordered &= before == null || before < e;
                before = e;
                size++;
            }
            return "in order " + ordered + ", size as counted " + (size == set.size()) + ", adds and removes add up "
                    + (20 + added[0] + added[1] - removed[0] - removed[1] == size);
        });
    }

    static volatile boolean produced;
    static volatile boolean finished;

    /**
     * A producer maps numbers in rising order, a consumer polls them all from the low end, and an
     * observer iterates meanwhile. Each thread gives way often, so their calls interleave. No
     * thread waits on what another may fail to do: the consumer stops when the producer has
     * ended and nothing is left, the observer stops when the consumer has, and one iteration
     * gives no more keys than were ever mapped.
     */
    static void shared(String name, boolean descending) {
        final int count = 2000;
        ConcurrentSkipListMap<Integer, Integer> map = new ConcurrentSkipListMap<>();
        ConcurrentNavigableMap<Integer, Integer> view = descending ? map.descendingMap() : map;
        produced = false;
        finished = false;
        boolean[] inOrder = {true, true};
        boolean[] all = {true, true};
        long[] sum = {0};
        Thread producer = new Thread(() -> {
            try {
                for (int i = 0; i < count; i++) {
                    view.put(descending ? -i : i, i);
                    if (i % 3 == 0) {
                        Thread.yield();
                    }
                }
            } finally {
                produced = true;
            }
        });
        Thread consumer = new Thread(() -> {
            try {
                int expected = 0;
                while (expected < count) {
                    boolean noMoreComes = produced;
                    Map.Entry<Integer, Integer> taken = view.pollFirstEntry();
                    if (taken == null) {
                        if (noMoreComes) {
                            all[0] = false;
                            return;
                        }
                        Thread.yield();
                        continue;
                    }
                    inOrder[0] &= taken.getValue() == expected;
                    sum[0] += taken.getValue();
                    expected++;
                    if (expected % 5 == 0) {
                        Thread.yield();
                    }
                }
            } finally {
                finished = true;
            }
        });
        Thread observer = new Thread(() -> {
            while (!finished) {
                int before = -1;
                int given = 0;
                Iterator<Integer> it = view.values().iterator();
                while (it.hasNext()) {
                    if (++given > count) {
                        all[1] = false;
                        return;
                    }
                    int seen = it.next();
                    inOrder[1] &= seen > before;
                    before = seen;
                    Thread.yield();
                }
                Thread.yield();
            }
        });
        observer.start();
        consumer.start();
        producer.start();
        join(producer);
        join(consumer);
        join(observer);
        System.out.println(name + " shared: taken in order " + inOrder[0] + ", all taken " + all[0] + ", sum "
                + sum[0] + ", observed in order " + inOrder[1] + ", iterations ended " + all[1] + ", left " + map
                + " " + map.size());
    }

    public static void main(String[] args) {
        whileAnotherThreadChanges();
        inStep();
        shared("a map", false);
        shared("a descending map", true);
    }
}

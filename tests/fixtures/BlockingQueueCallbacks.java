import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Supplier;

/**
 * The blocking queues when code they call changes them or throws: an element's equals or
 * toString, a predicate, a consumer, and a collection given as an argument. Each case prints the
 * call's outcome and the queue, and checks that the queue's views of itself agree. Every callback
 * counts its calls and throws past a limit, so a walk that does not end fails. These are the
 * cases where OpenJDK does the same; BlockingQueueDifferences has the others.
 */
public class BlockingQueueCallbacks {
    static final int CAPACITY = 8;
    static final int LIMIT = 200;

    /** What an element's equals or toString does to the queue, and how many calls are left. */
    static Runnable hook;
    static int steps;

    static void step() {
        if (++steps > LIMIT) {
            throw new IllegalStateException("too many steps");
        }
        Runnable h = hook;
        if (h != null) {
            h.run();
        }
    }

    static final class K {
        final int id;
        final boolean loud;

        K(int id) {
            this(id, false);
        }

        K(int id, boolean loud) {
            this.id = id;
            this.loud = loud;
        }

        @Override
        public boolean equals(Object o) {
            step();
            return o instanceof K k && k.id == id;
        }

        @Override
        public int hashCode() {
            return id;
        }

        @Override
        public String toString() {
            if (loud) {
                step();
            }
            return "K" + id;
        }
    }

    interface Body {
        Object run() throws Exception;
    }

    static BlockingQueue<K> q;

    static void t(String name, Body body) {
        steps = 0;
        String result;
        try {
            result = String.valueOf(body.run());
        } catch (Throwable e) {
            result = e.getClass().getName() + (e instanceof IllegalStateException ? " " + e.getMessage() : "");
        } finally {
            hook = null;
        }
        String after;
        try {
            after = q + whole();
        } catch (Throwable e) {
            after = "(broken: " + e.getClass().getName() + ")";
        }
        System.out.println("  " + name + ": " + result + " " + after);
    }

    /** Empty when the queue's views of itself agree. */
    static String whole() {
        int n = 0;
        for (Iterator<K> it = q.iterator(); it.hasNext(); it.next()) {
            if (++n > LIMIT) {
                return " (the iterator does not end)";
            }
        }
        Object[] a = q.toArray();
        if (n != q.size() || a.length != n || q.remainingCapacity() != CAPACITY - n
                || (n > 0 && a[0] != q.peek()) || (n == 0) != q.isEmpty()) {
            return " (not whole: " + n + " " + q.size() + " " + a.length + " " + q.remainingCapacity() + ")";
        }
        return "";
    }

    static Supplier<BlockingQueue<K>> maker;

    static void fill(int n) {
        hook = null;
        q = maker.get();
        for (int i = 0; i < n; i++) {
            q.add(new K(i));
        }
    }

    /** A drainTo into a collection that throws at the first element. */
    static String refusedDrain() {
        List<K> to = new ArrayList<>() {
            @Override
            public boolean add(K k) {
                step();
                throw new IllegalStateException("refused");
            }
        };
        try {
            return String.valueOf(q.drainTo(to));
        } catch (IllegalStateException e) {
            return e.getMessage();
        }
    }

    static void run(String kind, Supplier<BlockingQueue<K>> make) {
        System.out.println(kind);
        maker = make;
        fill(4);
        t("contains while equals adds", () -> {
            hook = () -> q.offer(new K(100 + steps));
            return q.contains(new K(50)) + " " + (steps <= CAPACITY);
        });
        fill(4);
        t("contains while equals throws", () -> {
            hook = () -> {
                if (steps == 2) {
                    throw new IllegalStateException("thrown");
                }
            };
            return q.contains(new K(3));
        });
        fill(4);
        t("remove while equals adds", () -> {
            hook = () -> q.offer(new K(100 + steps));
            return q.remove(new K(2));
        });
        fill(4);
        t("remove while equals throws", () -> {
            hook = () -> {
                if (steps == 2) {
                    throw new IllegalStateException("thrown");
                }
            };
            return q.remove(new K(3));
        });
        fill(4);
        t("remove absent while equals adds", () -> {
            hook = () -> q.offer(new K(100 + steps));
            return q.remove(new K(50)) + " " + (steps <= CAPACITY);
        });
        fill(4);
        t("removeIf while the predicate throws", () -> q.removeIf(k -> {
            step();
            if (k.id == 2) {
                throw new IllegalStateException("thrown");
            }
            return true;
        }));
        fill(4);
        t("retainAll while contains throws", () -> q.retainAll(new AbstractList<K>() {
            @Override
            public boolean contains(Object o) {
                step();
                throw new IllegalStateException("thrown");
            }

            @Override
            public K get(int i) {
                throw new IndexOutOfBoundsException();
            }

            @Override
            public int size() {
                return 0;
            }
        }));
        fill(4);
        t("forEach while the action adds", () -> {
            List<K> seen = new ArrayList<>();
            q.forEach(k -> {
                step();
                seen.add(k);
                q.offer(new K(k.id + 10));
            });
            return seen.size() <= CAPACITY;
        });
        fill(4);
        t("forEach while the action takes the first", () -> {
            List<K> seen = new ArrayList<>();
            q.forEach(k -> {
                step();
                seen.add(k);
                q.poll();
            });
            return seen;
        });
        fill(4);
        t("forEach while the action throws", () -> {
            q.forEach(k -> {
                step();
                if (k.id == 1) {
                    throw new IllegalStateException("thrown");
                }
            });
            return "ran";
        });
        fill(4);
        t("drainTo while add offers it back", () -> {
            List<K> to = new ArrayList<>() {
                @Override
                public boolean add(K k) {
                    step();
                    q.offer(new K(k.id + 10));
                    return super.add(k);
                }
            };
            return q.drainTo(to) + " " + to;
        });
        fill(4);
        t("drainTo some while add throws at the first", () -> {
            List<K> to = new ArrayList<>() {
                @Override
                public boolean add(K k) {
                    step();
                    throw new IllegalStateException("thrown");
                }
            };
            return q.drainTo(to, 2);
        });
        fill(2);
        t("addAll while the iterator takes", () -> q.addAll(new AbstractList<K>() {
            @Override
            public K get(int i) {
                step();
                q.poll();
                return new K(20 + i);
            }

            @Override
            public int size() {
                return 3;
            }
        }));
        fill(2);
        t("addAll while the iterator adds", () -> q.addAll(new AbstractList<K>() {
            @Override
            public K get(int i) {
                step();
                q.offer(new K(30 + i));
                return new K(20 + i);
            }

            @Override
            public int size() {
                return 3;
            }
        }));
        fill(2);
        t("addAll while the iterator throws", () -> q.addAll(new AbstractList<K>() {
            @Override
            public K get(int i) {
                step();
                if (i == 1) {
                    throw new IllegalStateException("thrown");
                }
                return new K(20 + i);
            }

            @Override
            public int size() {
                return 3;
            }
        }));
        fill(0);
        q.add(new K(1, true));
        q.add(new K(2, true));
        q.add(new K(3, true));
        t("toString while an element's toString takes the first", () -> {
            hook = () -> q.poll();
            String text = q.toString();
            hook = null;
            return text;
        });
        fill(0);
        q.add(new K(1, true));
        q.add(new K(2, true));
        t("toString while an element's toString adds", () -> {
            hook = () -> q.offer(new K(100 + steps));
            String text = q.toString();
            hook = null;
            return text.length() < 200;
        });
        fill(4);
        t("iterator while the queue changes", () -> {
            List<K> seen = new ArrayList<>();
            Iterator<K> it = q.iterator();
            seen.add(it.next());
            q.remove(new K(1));
            q.add(new K(4));
            seen.add(it.next());
            q.poll();
            while (it.hasNext()) {
                step();
                seen.add(it.next());
            }
            return seen;
        });
        fill(4);
        t("iterator remove after the queue changed", () -> {
            Iterator<K> it = q.iterator();
            it.next();
            it.next();
            q.poll();
            q.add(new K(4));
            it.remove();
            return it.next();
        });
        fill(4);
        t("drainTo while add reads the queue", () -> {
            List<String> read = new ArrayList<>();
            List<K> to = new ArrayList<>() {
                @Override
                public boolean add(K k) {
                    step();
                    read.add(String.valueOf(q.remainingCapacity() == CAPACITY - q.size()));
                    return super.add(k);
                }
            };
            return q.drainTo(to) + " " + read;
        });
        fill(4);
        t("drainTo while add offers and then throws", () -> {
            List<K> to = new ArrayList<>() {
                @Override
                public boolean add(K k) {
                    step();
                    if (k.id == 2) {
                        throw new IllegalStateException("thrown");
                    }
                    q.offer(new K(k.id + 10));
                    return super.add(k);
                }
            };
            try {
                return q.drainTo(to);
            } catch (IllegalStateException e) {
                return e.getMessage() + " after " + to;
            }
        });
        fill(2);
        t("iterator across a drainTo whose collection throws", () -> {
            Iterator<K> it = q.iterator();
            String drained = refusedDrain();
            List<K> seen = new ArrayList<>();
            while (it.hasNext()) {
                step();
                seen.add(it.next());
            }
            return drained + " " + seen;
        });
        fill(2);
        t("iterator remove after a drainTo whose collection throws", () -> {
            Iterator<K> it = q.iterator();
            K given = it.next();
            String drained = refusedDrain();
            it.remove();
            return drained + " " + given + " " + it.next();
        });
        if (!(make.get() instanceof BlockingDeque)) {
            return;
        }
        fill(2);
        t("descendingIterator across a drainTo whose collection throws", () -> {
            Iterator<K> it = ((BlockingDeque<K>) q).descendingIterator();
            String drained = refusedDrain();
            List<K> seen = new ArrayList<>();
            while (it.hasNext()) {
                step();
                seen.add(it.next());
            }
            return drained + " " + seen;
        });
        fill(2);
        t("descendingIterator remove after a drainTo whose collection throws", () -> {
            Iterator<K> it = ((BlockingDeque<K>) q).descendingIterator();
            K given = it.next();
            String drained = refusedDrain();
            it.remove();
            return drained + " " + given + " " + it.next();
        });
        fill(4);
        t("removeLastOccurrence while equals adds in front", () -> {
            BlockingDeque<K> d = (BlockingDeque<K>) q;
            hook = () -> d.offerFirst(new K(100 + steps));
            return d.removeLastOccurrence(new K(1));
        });
        fill(4);
        t("removeFirstOccurrence while equals adds in front", () -> {
            BlockingDeque<K> d = (BlockingDeque<K>) q;
            hook = () -> d.offerFirst(new K(1));
            return d.removeFirstOccurrence(new K(2));
        });
        fill(4);
        t("descendingIterator while the deque changes", () -> {
            BlockingDeque<K> d = (BlockingDeque<K>) q;
            List<K> seen = new ArrayList<>();
            Iterator<K> it = d.descendingIterator();
            seen.add(it.next());
            d.addLast(new K(9));
            d.addFirst(new K(8));
            d.remove(new K(1));
            while (it.hasNext()) {
                step();
                seen.add(it.next());
            }
            return seen;
        });
    }

    public static void main(String[] args) {
        run("array queue", () -> new ArrayBlockingQueue<>(CAPACITY));
        run("linked queue", () -> new LinkedBlockingQueue<>(CAPACITY));
        run("linked deque", () -> new LinkedBlockingDeque<>(CAPACITY));
    }
}

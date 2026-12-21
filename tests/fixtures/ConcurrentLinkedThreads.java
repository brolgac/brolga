import java.util.AbstractCollection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

/**
 * ConcurrentLinkedQueue and ConcurrentLinkedDeque between threads. One thread is in the middle
 * of an iteration, or inside the code a search or a bulk call runs, when another thread adds
 * and removes; two threads walk one collection in step; and a producer, a consumer and an
 * iterating observer share one. Every line is the same in any order the threads may run, and an
 * iteration prints only what it must show whatever it saw of the changes made beside it.
 */
public class ConcurrentLinkedThreads {
    static Collection<Object> now;
    /** More steps than any walk in a case takes; one that goes past it has not ended. */
    static final int LIMIT = 1000;
    static int steps;

    static void step() {
        if (++steps > LIMIT) {
            throw new AssertionError("a walk took more than " + LIMIT + " steps");
        }
    }

    record Key(int id) {
        static Runnable during;

        @Override
        public boolean equals(Object o) {
            step();
            Runnable once = during;
            during = null;
            if (once != null) {
                once.run();
            }
            return o instanceof Key k && k.id == id;
        }

        @Override
        public String toString() {
            step();
            Runnable once = during;
            during = null;
            if (once != null) {
                once.run();
            }
            return "K" + id;
        }
    }

    static Key key(int id) {
        return new Key(id);
    }

    static void fill(int count) {
        now.clear();
        for (int i = 0; i < count; i++) {
            now.add(key(i));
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

    static void show(String label, Supplier<Object> step) {
        String outcome;
        steps = 0;
        try {
            outcome = String.valueOf(step.get());
        } catch (RuntimeException e) {
            outcome = e.getClass().getName();
        }
        Key.during = null;
        steps = 0;
        System.out.println("  " + label + ": " + outcome + " " + now + " " + now.size());
    }

    /** The ids of the keys in the list that are among the given ones, in the list's order. */
    static List<Integer> among(List<Object> seen, Integer... ids) {
        List<Integer> found = new ArrayList<>();
        for (Object e : seen) {
            found.add(((Key) e).id());
        }
        found.retainAll(List.of(ids));
        return found;
    }

    /** One thread is where the label says while another changes the collection. */
    static void whileAnotherThreadChanges(String name, Collection<Object> c) {
        System.out.println(name);
        now = c;

        fill(6);
        show("an iteration, elements removed and added", () -> {
            List<Object> seen = new ArrayList<>();
            Iterator<Object> it = c.iterator();
            seen.add(it.next());
            elsewhere(() -> {
                c.remove(key(0));
                c.remove(key(2));
                c.add(key(6));
            });
            seen.add(it.next());
            elsewhere(() -> {
                c.remove(key(1));
                c.remove(key(4));
                c.add(key(7));
            });
            while (it.hasNext()) {
                step();
                seen.add(it.next());
            }
            return "kept ones once each " + among(seen, 3, 5);
        });
        fill(6);
        show("an iteration, everything removed", () -> {
            Iterator<Object> it = c.iterator();
            it.next();
            boolean promised = it.hasNext();
            elsewhere(c::clear);
            Object given = it.next();
            elsewhere(() -> c.add(key(9)));
            int more = 0;
            while (it.hasNext()) {
                step();
                more += ((Key) it.next()).id() == 9 ? 0 : 1;
            }
            return promised + " " + given + " " + more;
        });
        fill(6);
        show("an iteration that removes, its element removed and put back", () -> {
            Iterator<Object> it = c.iterator();
            it.next();
            it.next();
            elsewhere(() -> c.remove(key(0)));
            it.remove();
            elsewhere(() -> c.add(key(0)));
            it.next();
            it.remove();
            return "removed";
        });

        fill(5);
        Key.during = onAnotherThread(() -> {
            c.remove(key(0));
            c.remove(key(1));
            c.add(key(8));
        });
        show("contains, elements removed and added", () -> c.contains(key(4)));
        fill(5);
        Key.during = onAnotherThread(c::clear);
        show("contains, everything removed", () -> c.contains(key(9)));
        fill(5);
        Key.during = onAnotherThread(() -> {
            c.remove(key(1));
            c.remove(key(2));
        });
        show("remove, the next two removed", () -> c.remove(key(3)));
        fill(5);
        Key.during = onAnotherThread(() -> c.remove(key(0)));
        show("remove, the element that matches removed", () -> c.remove(key(0)));
        fill(5);
        show("removeIf, others removed and added", () -> {
            Runnable[] once = {onAnotherThread(() -> {
                c.remove(key(0));
                c.remove(key(3));
                c.add(key(50));
            })};
            return c.removeIf(e -> {
                step();
                Runnable change = once[0];
                once[0] = null;
                if (change != null) {
                    change.run();
                }
                return ((Key) e).id() == 1 || ((Key) e).id() == 4;
            });
        });
        fill(5);
        show("forEach, others removed", () -> {
            List<Object> seen = new ArrayList<>();
            c.forEach(e -> {
                step();
                if (((Key) e).id() == 1) {
                    elsewhere(() -> {
                        c.remove(key(0));
                        c.remove(key(1));
                        c.remove(key(2));
                    });
                }
                seen.add(e);
            });
            return "kept ones once each " + among(seen, 3, 4);
        });
        fill(3);
        show("addAll, an element added meanwhile", () -> c.addAll(new AbstractCollection<Object>() {
            @Override
            public Iterator<Object> iterator() {
                elsewhere(() -> c.add(key(7)));
                return List.<Object>of(key(4), key(5)).iterator();
            }

            @Override
            public int size() {
                return 2;
            }
        }));
        fill(4);
        Key.during = onAnotherThread(() -> {
            c.remove(key(1));
            c.remove(key(2));
        });
        show("toString, elements removed", () -> c.toString().endsWith("K3]"));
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

    static void inStep(String name, Collection<Object> c) {
        System.out.println(name + " in step");
        now = c;

        fill(12);
        show("two removeIf calls", () -> {
            Runnable[] passes = new Runnable[2];
            boolean[] changed = new boolean[2];
            inTurns(passes, () -> changed[0] = c.removeIf(e -> {
                step();
                passes[0].run();
                return ((Key) e).id() % 2 == 0;
            }), () -> changed[1] = c.removeIf(e -> {
                step();
                passes[1].run();
                return ((Key) e).id() % 3 == 0;
            }));
            return changed[0] + " " + changed[1];
        });

        fill(8);
        show("forEach beside removeIf", () -> {
            Runnable[] passes = new Runnable[2];
            List<Object> seen = new ArrayList<>();
            inTurns(passes, () -> c.forEach(e -> {
                step();
                passes[0].run();
                seen.add(e);
            }), () -> c.removeIf(e -> {
                step();
                passes[1].run();
                return ((Key) e).id() % 2 == 0;
            }));
            return "kept ones once each " + among(seen, 1, 3, 5, 7);
        });

        fill(8);
        show("an iteration beside removals from the front", () -> {
            Runnable[] passes = new Runnable[2];
            List<Object> seen = new ArrayList<>();
            inTurns(passes, () -> {
                for (Object e : c) {
                    step();
                    passes[0].run();
                    seen.add(e);
                }
            }, () -> {
                for (int i = 0; i < 6; i++) {
                    Iterator<Object> it = c.iterator();
                    it.next();
                    it.remove();
                    step();
                    passes[1].run();
                }
            });
            return "kept ones once each " + among(seen, 6, 7);
        });
    }

    static volatile boolean produced;
    static volatile boolean finished;

    /**
     * A producer adds numbers in order, a consumer takes them all, and an observer iterates
     * meanwhile. Each thread gives way often, so their calls interleave. No thread waits on what
     * another may fail to do: the consumer stops when the producer has ended and nothing is
     * left, the observer stops when the consumer has, and one iteration gives no more elements
     * than were ever added.
     */
    static void shared(String name, Supplier<Queue<Integer>> make, boolean descending) {
        final int count = 2000;
        Queue<Integer> q = make.get();
        produced = false;
        finished = false;
        boolean[] inOrder = {true, true};
        boolean[] all = {true, true};
        long[] sum = {0};
        Thread producer = new Thread(() -> {
            try {
                for (int i = 0; i < count; i++) {
                    if (descending) {
                        ((Deque<Integer>) q).addFirst(i);
                    } else {
                        q.add(i);
                    }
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
                    Integer taken = descending ? ((Deque<Integer>) q).pollLast() : q.poll();
                    if (taken == null) {
                        if (noMoreComes) {
                            all[0] = false;
                            return;
                        }
                        Thread.yield();
                        continue;
                    }
                    inOrder[0] &= taken == expected;
                    sum[0] += taken;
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
                Iterator<Integer> it = descending ? ((Deque<Integer>) q).descendingIterator() : q.iterator();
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
                + sum[0] + ", observed in order " + inOrder[1] + ", iterations ended " + all[1] + ", left " + q
                + " " + q.size());
    }

    /** A queue whose poll and peek first let another thread empty it. */
    static final class Emptied extends ConcurrentLinkedQueue<Object> {
        private static final long serialVersionUID = 1;

        void emptyElsewhere() {
            elsewhere(() -> {
                Iterator<Object> it = iterator();
                while (it.hasNext()) {
                    step();
                    it.next();
                    it.remove();
                }
            });
        }

        @Override
        public Object poll() {
            emptyElsewhere();
            return super.poll();
        }

        @Override
        public Object peek() {
            emptyElsewhere();
            return super.peek();
        }
    }

    /**
     * remove and element are AbstractQueue's: they give what poll and peek return, or throw
     * when that is nothing, also when the queue had elements as the call began.
     */
    static void emptiedMeanwhile() {
        System.out.println("ConcurrentLinkedQueue emptied inside poll and peek");
        Emptied q = new Emptied();
        now = q;
        q.add("a");
        show("remove", q::remove);
        q.add("b");
        show("element", q::element);
        q.add("c");
        show("poll", q::poll);
        q.add("d");
        show("peek", q::peek);
    }

    public static void main(String[] args) {
        whileAnotherThreadChanges("ConcurrentLinkedQueue", new ConcurrentLinkedQueue<>());
        whileAnotherThreadChanges("ConcurrentLinkedDeque", new ConcurrentLinkedDeque<>());
        inStep("ConcurrentLinkedQueue", new ConcurrentLinkedQueue<>());
        inStep("ConcurrentLinkedDeque", new ConcurrentLinkedDeque<>());
        emptiedMeanwhile();
        shared("ConcurrentLinkedQueue", ConcurrentLinkedQueue::new, false);
        shared("ConcurrentLinkedDeque", ConcurrentLinkedDeque::new, false);
        shared("ConcurrentLinkedDeque from the front", ConcurrentLinkedDeque::new, true);
    }
}

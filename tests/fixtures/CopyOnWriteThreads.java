import java.util.AbstractCollection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * CopyOnWriteArrayList and CopyOnWriteArraySet between threads. While one thread is inside the
 * code a bulk change calls, a second thread asks for a change of its own: the bulk change stays
 * whole and the second one is not lost. Searches that then write (addIfAbsent, remove, a set's
 * add) give one outcome between two threads. Every line is the same in any order the threads run.
 */
public class CopyOnWriteThreads {
    static CopyOnWriteArrayList<Object> list;

    record Key(int id) {
        static Runnable during;

        @Override
        public boolean equals(Object o) {
            Runnable now = during;
            during = null;
            if (now != null) {
                now.run();
            }
            return o instanceof Key k && k.id == id;
        }

        @Override
        public String toString() {
            return "K" + id;
        }
    }

    static void fresh(int count) {
        list = new CopyOnWriteArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new Key(i));
        }
    }

    /**
     * Starts the other thread and lets it run until it is about to make its change, and then
     * some: a thread that has to wait for this one is waiting by then, and one that need not
     * wait has run. Nothing printed depends on which.
     */
    static Runnable pause(Thread other, CountDownLatch asked) {
        boolean[] done = {false};
        return () -> {
            if (!done[0]) {
                done[0] = true;
                other.start();
                try {
                    asked.await();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                for (int i = 0; i < 50; i++) {
                    Thread.yield();
                }
            }
        };
    }

    static void join(Thread thread) {
        try {
            thread.join();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** A bulk change of this thread, with another thread's change asked for inside its callback. */
    static void bulk(String label, Runnable change, Consumer<Runnable> call) {
        fresh(4);
        System.out.println(label + ": " + both(change, call) + " " + list);
    }

    /** Runs the call with the other thread's change asked for inside it, and waits for both. */
    static String both(Runnable change, Consumer<Runnable> call) {
        CountDownLatch asked = new CountDownLatch(1);
        Thread other = new Thread(() -> {
            asked.countDown();
            change.run();
        });
        String outcome = "returned";
        try {
            call.accept(pause(other, asked));
        } catch (RuntimeException e) {
            outcome = e.getClass().getName();
        }
        join(other);
        return outcome;
    }

    /** A collection that runs the callback when it is asked whether it holds an element. */
    static Collection<Object> asking(Runnable callback, int... ids) {
        List<Object> keys = new ArrayList<>();
        for (int id : ids) {
            keys.add(new Key(id));
        }
        return new AbstractCollection<Object>() {
            @Override
            public Iterator<Object> iterator() {
                return keys.iterator();
            }

            @Override
            public int size() {
                return keys.size();
            }

            @Override
            public boolean contains(Object o) {
                callback.run();
                return keys.contains(o);
            }
        };
    }

    public static void main(String[] args) {
        Runnable add = () -> list.add("other");
        bulk("removeIf, add", add, pause -> list.removeIf(e -> { pause.run(); return ((Key) e).id() == 1; }));
        bulk("removeIf of none, add", add, pause -> list.removeIf(e -> { pause.run(); return false; }));
        bulk("removeAll, add", add, pause -> list.removeAll(asking(pause, 1, 2)));
        bulk("retainAll, add", add, pause -> list.retainAll(asking(pause, 1, 2)));
        bulk("replaceAll, add", add, pause -> list.replaceAll(e -> { pause.run(); return new Key(((Key) e).id() + 10); }));
        bulk("sort, add", add, pause -> list.sort((a, b) -> { pause.run(); return ((Key) b).id() - ((Key) a).id(); }));
        bulk("addAllAbsent, add", add, pause -> { Key.during = pause; list.addAllAbsent(List.of(new Key(1), new Key(7))); });
        bulk("removeIf, clear", () -> list.clear(), pause -> list.removeIf(e -> { pause.run(); return ((Key) e).id() == 1; }));
        bulk("replaceAll, addFirst", () -> list.addFirst("other"),
                pause -> list.replaceAll(e -> { pause.run(); return new Key(((Key) e).id() + 10); }));
        bulk("sort, removeLast", () -> list.removeLast(),
                pause -> list.sort((a, b) -> { pause.run(); return ((Key) b).id() - ((Key) a).id(); }));
        bulk("removeIf, replaceAll", () -> list.replaceAll(e -> new Key(((Key) e).id() + 10)),
                pause -> list.removeIf(e -> { pause.run(); return ((Key) e).id() == 1; }));
        bulk("replaceAll, removeIf", () -> list.removeIf(e -> ((Key) e).id() > 10),
                pause -> list.replaceAll(e -> { pause.run(); return new Key(((Key) e).id() + 10); }));
        bulk("removeIf that throws, add", add, pause -> list.removeIf(e -> { pause.run(); throw new IllegalStateException(); }));
        bulk("replaceAll that throws, add", add, pause -> list.replaceAll(e -> { pause.run(); throw new IllegalStateException(); }));
        bulk("sublist removeIf, add", add, pause -> list.subList(1, 3).removeIf(e -> { pause.run(); return ((Key) e).id() == 1; }));
        bulk("sublist sort, add", add,
                pause -> list.subList(1, 3).sort((a, b) -> { pause.run(); return ((Key) b).id() - ((Key) a).id(); }));
        bulk("reversed replaceAll, add", add,
                pause -> list.reversed().replaceAll(e -> { pause.run(); return new Key(((Key) e).id() + 10); }));
        bulk("removeIf that adds, add", add, pause -> list.removeIf(e -> { pause.run(); return list.size() == 4 && list.add("mine"); }));
        bulk("replaceAll that adds, add", add, pause -> list.replaceAll(e -> { pause.run(); list.add("mine"); return e; }));

        searches();
        sets();
        iterators();
    }

    /**
     * Two threads each search and then write; the second is asked for inside the first one's
     * equals. The order of what they add is theirs to settle, so only what holds in both is printed.
     */
    static void searches() {
        boolean[] mine = {false};
        boolean[] theirs = {false};
        fresh(4);
        both(() -> theirs[0] = list.addIfAbsent(new Key(7)), pause -> {
            Key.during = pause;
            mine[0] = list.addIfAbsent(new Key(7));
        });
        System.out.println("addIfAbsent twice: one of the two added it " + (mine[0] != theirs[0]) + ", and it is there once "
                + (list.indexOf(new Key(7)) == list.lastIndexOf(new Key(7))) + " " + list);
        fresh(4);
        both(() -> list.add("other"), pause -> {
            Key.during = pause;
            mine[0] = list.addIfAbsent(new Key(7));
        });
        System.out.println("addIfAbsent, add: added " + mine[0] + ", and both are there " + list.contains(new Key(7)) + " "
                + list.contains("other") + " " + list.size());
        fresh(4);
        both(() -> theirs[0] = list.remove(new Key(2)), pause -> {
            Key.during = pause;
            mine[0] = list.remove(new Key(2));
        });
        System.out.println("remove twice: one of the two removed it " + (mine[0] != theirs[0]) + " " + list);
        fresh(4);
        both(() -> list.addFirst("other"), pause -> {
            Key.during = pause;
            mine[0] = list.remove(new Key(2));
        });
        System.out.println("remove, addFirst: removed " + mine[0] + " " + list);
        fresh(4);
        both(() -> list.clear(), pause -> {
            Key.during = pause;
            list.remove(new Key(2));
        });
        System.out.println("remove, clear: " + list);
    }

    static void sets() {
        CopyOnWriteArraySet<Object> set = new CopyOnWriteArraySet<>(List.of(new Key(0), new Key(1), new Key(2)));
        boolean[] mine = {false};
        boolean[] theirs = {false};
        both(() -> theirs[0] = set.add(new Key(7)), pause -> {
            Key.during = pause;
            mine[0] = set.add(new Key(7));
        });
        System.out.println("set add twice: one of the two added it " + (mine[0] != theirs[0]) + " " + set);
        both(() -> set.add("other"), pause -> set.removeIf(e -> { pause.run(); return e.equals(new Key(1)); }));
        System.out.println("set removeIf, add: " + set);
        both(() -> set.add(new Key(8)), pause -> {
            Key.during = pause;
            set.addAll(List.of(new Key(8), new Key(9)));
        });
        System.out.println("set addAll, add one of them: each is there once " + set.size() + " " + set.contains(new Key(8)) + " "
                + set.contains(new Key(9)));
        both(() -> theirs[0] = set.remove(new Key(0)), pause -> {
            Key.during = pause;
            mine[0] = set.remove(new Key(0));
        });
        System.out.println("set remove twice: one of the two removed it " + (mine[0] != theirs[0]) + " " + set.size());
    }

    /** An iterator made on one thread and read on another after the list changed. */
    static void iterators() {
        fresh(3);
        Iterator<Object> made = list.iterator();
        List<Object> sub = list.subList(0, 2);
        Thread changer = new Thread(() -> {
            list.add("other");
            list.remove(0);
        });
        changer.start();
        join(changer);
        Thread reader = new Thread(() -> {
            StringBuilder seen = new StringBuilder();
            made.forEachRemaining(seen::append);
            System.out.println("the iterator gave " + seen);
            try {
                System.out.println("the sublist gave " + sub.size());
            } catch (RuntimeException e) {
                System.out.println("the sublist threw " + e.getClass().getName());
            }
        });
        reader.start();
        join(reader);
        System.out.println(list);
    }
}

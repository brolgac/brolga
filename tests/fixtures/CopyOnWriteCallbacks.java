import java.util.AbstractCollection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * CopyOnWriteArrayList when the code it calls changes the list or throws: an element's equals,
 * hashCode and toString, a comparator, the functions given to removeIf, replaceAll and forEach,
 * and the collection given to a bulk method. Each case prints what the call returned or threw
 * and the list afterwards, which is whole in every one.
 */
public class CopyOnWriteCallbacks {
    static CopyOnWriteArrayList<Object> list;
    /** What the next callback does, once. */
    static Runnable during;

    /** What every equals does, each time it is called. */
    static Runnable always;
    static int made;

    static void now() {
        Runnable now = during;
        during = null;
        if (now != null) {
            now.run();
        }
    }

    static final class Key implements Comparable<Key> {
        final int id;

        Key(int id) {
            this.id = id;
        }

        @Override
        public boolean equals(Object o) {
            now();
            if (always != null) {
                always.run();
            }
            return o instanceof Key k && k.id == id;
        }

        @Override
        public int hashCode() {
            now();
            return id;
        }

        @Override
        public String toString() {
            now();
            return "K" + id;
        }

        @Override
        public int compareTo(Key other) {
            now();
            return Integer.compare(id, other.id);
        }
    }

    /** A collection that runs the callback in each of the methods a bulk call may use. */
    static Collection<Object> acting(int... ids) {
        List<Object> keys = keys(ids);
        return new AbstractCollection<Object>() {
            @Override
            public Iterator<Object> iterator() {
                now();
                return keys.iterator();
            }

            @Override
            public int size() {
                return keys.size();
            }

            @Override
            public boolean contains(Object o) {
                now();
                return keys.contains(o);
            }

            @Override
            public Object[] toArray() {
                now();
                return keys.toArray();
            }
        };
    }

    static List<Object> keys(int... ids) {
        List<Object> keys = new ArrayList<>();
        for (int id : ids) {
            keys.add(new Key(id));
        }
        return keys;
    }

    static void fresh(int count) {
        list = new CopyOnWriteArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new Key(i));
        }
        during = null;
    }

    /** Runs one case on a fresh list of four, with the callback armed. */
    static void show(String label, Runnable callback, Supplier<Object> step) {
        fresh(4);
        run(label, callback, step);
    }

    static void run(String label, Runnable callback, Supplier<Object> step) {
        during = callback;
        String outcome;
        try {
            outcome = String.valueOf(step.get());
        } catch (RuntimeException e) {
            outcome = e.getClass().getName();
        }
        during = null;
        always = null;
        System.out.println(label + ": " + outcome + " " + list);
    }

    /** Runs one case on a fresh list of four, with every equals running the callback. */
    static void each(String label, Runnable callback, Supplier<Object> step) {
        fresh(4);
        made = 0;
        always = callback;
        run(label, null, step);
    }

    static final Runnable THROW = () -> { throw new IllegalStateException(); };

    public static void main(String[] args) {
        searches();
        absent();
        removals();
        everyComparison();
        functions();
        collections();
        views();
        throwing();
    }

    static void searches() {
        System.out.println("== searches");
        show("contains while equals adds it", () -> list.add(new Key(9)), () -> list.contains(new Key(9)));
        show("contains while equals removes it", () -> list.remove(3), () -> list.contains(new Key(3)));
        show("indexOf while equals adds it", () -> list.add(new Key(9)), () -> list.indexOf(new Key(9)));
        show("indexOf while equals removes it", () -> list.remove(3), () -> list.indexOf(new Key(3)));
        show("indexOf from 1 while equals clears", () -> list.clear(), () -> list.indexOf(new Key(3), 1));
        show("lastIndexOf while equals adds it", () -> list.add(new Key(9)), () -> list.lastIndexOf(new Key(9)));
        show("lastIndexOf from 2 while equals clears", () -> list.clear(), () -> list.lastIndexOf(new Key(0), 2));
        show("containsAll while equals adds one", () -> list.add(new Key(9)), () -> list.containsAll(keys(0, 9)));
        show("equals while equals adds", () -> list.add(new Key(9)), () -> list.equals(keys(0, 1, 2, 3)));
        show("equals a longer list while equals adds", () -> list.add(new Key(9)), () -> list.equals(keys(0, 1, 2, 3, 9)));
        show("equals a shorter list while equals removes", () -> list.remove(3), () -> list.equals(keys(0, 1, 2)));
        show("hashCode while hashCode clears", () -> list.clear(), () -> list.hashCode() == keys(0, 1, 2, 3).hashCode());
        show("toString while toString adds", () -> list.add(new Key(9)), () -> list.toString());
        show("forEach while the action adds", null, () -> {
            StringBuilder seen = new StringBuilder();
            list.forEach(e -> { list.add(new Key(7)); seen.append(((Key) e).id); });
            return seen;
        });
        show("iteration while the body removes", null, () -> {
            StringBuilder seen = new StringBuilder();
            for (Object e : list) {
                list.remove(e);
                seen.append(((Key) e).id);
            }
            return seen;
        });
    }

    static void absent() {
        System.out.println("== absent");
        show("addIfAbsent while equals adds another", () -> list.add(new Key(9)), () -> list.addIfAbsent(new Key(5)));
        show("addIfAbsent while equals adds the same", () -> list.add(new Key(5)), () -> list.addIfAbsent(new Key(5)));
        show("addIfAbsent while equals adds the same in front", () -> list.add(0, new Key(5)), () -> list.addIfAbsent(new Key(5)));
        show("addIfAbsent while equals sets the same", () -> list.set(3, new Key(5)), () -> list.addIfAbsent(new Key(5)));
        show("addIfAbsent while equals clears", () -> list.clear(), () -> list.addIfAbsent(new Key(5)));
        show("addIfAbsent of one that equals removes", () -> list.remove(2), () -> list.addIfAbsent(new Key(2)));
        show("addIfAbsent of one that equals clears away", () -> list.clear(), () -> list.addIfAbsent(new Key(2)));
        show("addAllAbsent while equals adds another", () -> list.add(new Key(9)), () -> list.addAllAbsent(keys(1, 5, 6, 5)));
        show("addAllAbsent while equals adds one of them", () -> list.add(new Key(6)), () -> list.addAllAbsent(keys(1, 5, 6, 5)));
        show("addAllAbsent while equals clears", () -> list.clear(), () -> list.addAllAbsent(keys(1, 5, 6, 5)));
        show("addAllAbsent of none new while equals adds", () -> list.add(new Key(9)), () -> list.addAllAbsent(keys(1, 2)));
        show("addAllAbsent while toArray adds", () -> list.add(new Key(9)), () -> list.addAllAbsent(acting(1, 5)));
    }

    static void removals() {
        System.out.println("== removals");
        show("remove while equals adds in front", () -> list.add(0, new Key(9)), () -> list.remove(new Key(2)));
        show("remove while equals removes it", () -> list.remove(2), () -> list.remove(new Key(2)));
        show("remove while equals clears", () -> list.clear(), () -> list.remove(new Key(2)));
        show("remove while equals adds another of it", () -> list.add(new Key(2)), () -> list.remove(new Key(2)));
        show("remove of none while equals adds it", () -> list.add(new Key(7)), () -> list.remove(new Key(7)));
        show("removeAll while equals adds", () -> list.add(new Key(9)), () -> list.removeAll(keys(1, 2)));
        show("removeAll of none while equals adds", () -> list.add(new Key(9)), () -> list.removeAll(keys(7)));
        show("removeAll while contains adds", () -> list.add(new Key(9)), () -> list.removeAll(acting(1)));
        show("retainAll while equals adds", () -> list.add(new Key(9)), () -> list.retainAll(keys(1, 2)));
        show("retainAll of all while equals removes", () -> list.remove(0), () -> list.retainAll(keys(0, 1, 2, 3)));
        show("retainAll while contains clears", () -> list.clear(), () -> list.retainAll(acting(1)));
    }

    /**
     * An equals that changes the list every time it is called. One that puts the same elements
     * back leaves the search standing. One that leaves other elements gets one more search, whose
     * own changes are written over, so each call ends.
     */
    static void everyComparison() {
        System.out.println("== every comparison");
        Runnable back = () -> { list.add("passing"); list.removeLast(); };
        Runnable grow = () -> list.add("x" + made++);
        Runnable growInFront = () -> list.add(0, "x" + made++);
        Runnable shrink = () -> { if (list.size() > 1) { list.removeLast(); } };
        each("addIfAbsent while each equals adds and removes", back, () -> list.addIfAbsent(new Key(9)));
        each("remove while each equals adds and removes", back, () -> list.remove(new Key(2)));
        each("reversed remove while each equals adds and removes", back, () -> list.reversed().remove(new Key(2)));
        each("removeFirst occurrence twice while each equals adds and removes", back,
                () -> list.remove(new Key(1)) + " " + list.remove(new Key(1)));
        each("addIfAbsent while each equals adds", grow, () -> list.addIfAbsent(new Key(9)));
        each("addIfAbsent while each equals adds in front", growInFront, () -> list.addIfAbsent(new Key(9)));
        each("remove while each equals adds", grow, () -> list.remove(new Key(2)));
        each("remove while each equals adds in front", growInFront, () -> list.remove(new Key(2)));
        each("remove while each equals removes", shrink, () -> list.remove(new Key(1)));
        each("sublist remove while each equals adds to the sublist and removes", null, () -> {
            List<Object> sub = list.subList(1, 3);
            always = () -> { sub.add("passing"); sub.removeLast(); };
            return sub.remove(new Key(2)) + " " + sub;
        });
    }

    static void functions() {
        System.out.println("== functions");
        show("removeIf while the test adds", null, () -> list.removeIf(e -> list.size() == 4 && list.add(new Key(9))));
        show("removeIf of none while the test adds", null, () -> list.removeIf(e -> list.size() == 4 && !list.add(new Key(9))));
        show("removeIf while the test removes", null, () -> list.removeIf(e -> list.size() == 4 && list.remove(3) != null));
        show("removeIf while the test clears", null, () -> list.removeIf(e -> { list.clear(); return true; }));
        show("removeIf while the test sets an element to itself", null, () -> list.removeIf(e -> list.set(0, list.get(0)) == e));
        show("removeIf while the test sorts", null, () -> list.removeIf(e -> { list.sort(null); return false; }));
        show("replaceAll while the function adds", null, () -> {
            list.replaceAll(e -> { list.add(new Key(9)); return new Key(((Key) e).id + 10); });
            return "returned";
        });
        show("replaceAll while the function clears", null, () -> {
            list.replaceAll(e -> { list.clear(); return new Key(((Key) e).id + 10); });
            return "returned";
        });
        show("replaceAll while the function replaces all", null, () -> {
            list.replaceAll(e -> {
                if (((Key) e).id == 0) {
                    list.replaceAll(inner -> new Key(((Key) inner).id + 20));
                }
                return new Key(((Key) e).id + 10);
            });
            return "returned";
        });
        show("sort while the comparator adds", null, () -> {
            list.sort((a, b) -> { list.add(new Key(9)); return ((Key) b).id - ((Key) a).id; });
            return "returned";
        });
        show("sort while compareTo clears", () -> list.clear(), () -> { list.sort(null); return "returned"; });
        show("sort while the comparator sorts", null, () -> {
            boolean[] inside = {false};
            list.sort((a, b) -> {
                if (!inside[0]) {
                    inside[0] = true;
                    list.sort((c, d) -> 0);
                    list.removeFirst();
                }
                return ((Key) b).id - ((Key) a).id;
            });
            return "returned";
        });
    }

    static void collections() {
        System.out.println("== collections");
        show("addAll while toArray adds", () -> list.add(new Key(9)), () -> list.addAll(acting(7)));
        show("addAll at 1 while toArray adds in front", () -> list.add(0, new Key(9)), () -> list.addAll(1, acting(7)));
        show("addAll at 1 while toArray clears", () -> list.clear(), () -> list.addAll(1, acting(7)));
        show("addAll at 0 while toArray clears", () -> list.clear(), () -> list.addAll(0, acting(7, 8)));
        show("containsAll while the iterator adds one", () -> list.add(new Key(7)), () -> list.containsAll(acting(7)));
        show("a new list while toArray adds to this one", () -> list.add(new Key(9)), () -> new CopyOnWriteArrayList<>(acting(7)));
        show("a collection whose array it keeps", null, () -> {
            Object[] kept = {new Key(7), new Key(8)};
            Collection<Object> keeping = new AbstractCollection<Object>() {
                @Override
                public Iterator<Object> iterator() {
                    return List.of(kept).iterator();
                }

                @Override
                public int size() {
                    return kept.length;
                }

                @Override
                public Object[] toArray() {
                    return kept;
                }
            };
            CopyOnWriteArrayList<Object> made = new CopyOnWriteArrayList<>(keeping);
            list.addAll(keeping);
            list.addAll(0, keeping);
            kept[0] = "changed";
            return made;
        });
    }

    static void views() {
        System.out.println("== views");
        fresh(6);
        List<Object> sub = list.subList(1, 4);
        run("sublist indexOf while equals adds to the list", () -> list.add(new Key(9)), () -> sub.indexOf(new Key(3)));
        run("that sublist afterwards", null, sub::size);
        fresh(6);
        List<Object> sub2 = list.subList(1, 4);
        run("sublist remove while equals adds to the list", () -> list.add(new Key(9)), () -> sub2.remove(new Key(2)));
        fresh(6);
        List<Object> sub3 = list.subList(1, 4);
        run("sublist removeIf while the test adds to the list", null, () -> sub3.removeIf(e -> list.size() == 6 && list.add(new Key(9))));
        fresh(6);
        List<Object> sub4 = list.subList(1, 4);
        run("sublist removeIf while the test adds to the sublist", null, () -> sub4.removeIf(e -> sub4.size() == 3 && sub4.add(new Key(9))));
        run("that sublist afterwards", null, () -> sub4);
        fresh(6);
        List<Object> sub5 = list.subList(1, 4);
        run("sublist replaceAll while the function adds to the list", null, () -> {
            sub5.replaceAll(e -> { list.add(new Key(9)); return new Key(((Key) e).id + 10); });
            return sub5;
        });
        fresh(6);
        List<Object> sub6 = list.subList(1, 4);
        run("sublist sort while the comparator adds to the list", null, () -> {
            sub6.sort((a, b) -> { list.add(new Key(9)); return ((Key) b).id - ((Key) a).id; });
            return sub6;
        });
        fresh(6);
        List<Object> sub8 = list.subList(1, 4);
        run("sublist equals while equals adds to the list", () -> list.add(new Key(9)), () -> sub8.equals(keys(1, 2, 3)));
        fresh(6);
        List<Object> reversed = list.reversed();
        run("reversed indexOf while equals adds it", () -> list.add(new Key(9)), () -> reversed.indexOf(new Key(9)));
        run("reversed removeIf while the test adds", null, () -> reversed.removeIf(e -> list.size() == 7 && list.add(new Key(8))));
        run("reversed replaceAll while the function adds", null, () -> {
            reversed.replaceAll(e -> { list.add(new Key(9)); return new Key(((Key) e).id + 10); });
            return reversed;
        });
        run("reversed sort while the comparator clears", null, () -> {
            reversed.sort((a, b) -> { list.clear(); return ((Key) a).id - ((Key) b).id; });
            return reversed;
        });
        run("reversed remove while equals adds at the end", () -> list.add(new Key(5)), () -> reversed.remove(new Key(11)));
        run("reversed addAll while toArray clears", () -> list.clear(), () -> reversed.addAll(acting(1, 2)));
    }

    static void throwing() {
        System.out.println("== throwing");
        show("contains while equals throws", THROW, () -> list.contains(new Key(1)));
        show("equals while equals throws", THROW, () -> list.equals(keys(0)));
        show("hashCode while hashCode throws", THROW, () -> list.hashCode());
        show("toString while toString throws", THROW, () -> list.toString());
        show("addIfAbsent while equals throws", THROW, () -> list.addIfAbsent(new Key(5)));
        show("addAllAbsent while equals throws", THROW, () -> list.addAllAbsent(keys(5, 6)));
        show("addAllAbsent while toArray throws", THROW, () -> list.addAllAbsent(acting(5)));
        show("remove while equals throws", THROW, () -> list.remove(new Key(1)));
        show("removeAll while equals throws", THROW, () -> list.removeAll(keys(1)));
        show("removeAll while contains throws", THROW, () -> list.removeAll(acting(1)));
        show("retainAll while equals throws", THROW, () -> list.retainAll(keys(1)));
        show("addAll while toArray throws", THROW, () -> list.addAll(acting(1)));
        show("addAll at 2 while toArray throws", THROW, () -> list.addAll(2, acting(1)));
        show("containsAll while the iterator throws", THROW, () -> list.containsAll(acting(1)));
        show("removeIf while the test throws at the third", null, () -> list.removeIf(e -> {
            if (((Key) e).id == 2) {
                throw new IllegalStateException();
            }
            return true;
        }));
        show("replaceAll while the function throws at the third", null, () -> {
            list.replaceAll(e -> {
                if (((Key) e).id == 2) {
                    throw new IllegalStateException();
                }
                return new Key(((Key) e).id + 10);
            });
            return "returned";
        });
        show("sort while the comparator throws", null, () -> {
            list.sort((a, b) -> { throw new IllegalStateException(); });
            return "returned";
        });
        show("sort while compareTo throws", THROW, () -> { list.sort(null); return "returned"; });
        show("forEach while the action throws", null, () -> { list.forEach(e -> { throw new IllegalStateException(); }); return "returned"; });
        fresh(6);
        List<Object> sub = list.subList(1, 4);
        run("sublist removeIf while the test throws", null, () -> sub.removeIf(e -> { throw new IllegalStateException(); }));
        run("sublist replaceAll while the function throws", null, () -> { sub.replaceAll(e -> { throw new IllegalStateException(); }); return "returned"; });
        run("sublist sort while the comparator throws", null, () -> { sub.sort((a, b) -> { throw new IllegalStateException(); }); return "returned"; });
        run("sublist remove while equals throws", THROW, () -> sub.remove(new Key(2)));
        run("sublist addAll while toArray throws", THROW, () -> sub.addAll(acting(1)));
        run("that sublist still works", null, () -> sub.remove(new Key(2)) + " " + sub.removeIf(e -> ((Key) e).id == 3) + " " + sub);
        List<Object> reversed = list.reversed();
        run("reversed sort while the comparator throws", null, () -> { reversed.sort((a, b) -> { throw new IllegalStateException(); }); return "returned"; });
        run("reversed remove while equals throws", THROW, () -> reversed.remove(new Key(0)));
        run("the list still works", null, () -> list.addIfAbsent(new Key(7)) + " " + list.remove(new Key(0)) + " " + list.removeIf(e -> ((Key) e).id == 1) + " " + reversed);
    }
}

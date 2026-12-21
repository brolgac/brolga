import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.Spliterator;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * ConcurrentLinkedQueue and ConcurrentLinkedDeque on one thread: every public method, the
 * documented exceptions, the refusal of null at every entry, iterators and spliterators that
 * follow the collection without ConcurrentModificationException, and the deque's reversed views.
 * An exception prints as its class. Where an iterator may or may not show a change made after
 * it was created, a line prints only what holds either way.
 */
public class ConcurrentLinkedMethods {
    static Collection<Object> now;
    /** More steps than any walk in a case takes; one that goes past it has not ended. */
    static final int LIMIT = 1000;
    static int steps;

    static void step() {
        if (++steps > LIMIT) {
            throw new AssertionError("a walk took more than " + LIMIT + " steps");
        }
    }

    /** A list that counts a step for each element added to it. */
    static final class Seen extends ArrayList<Object> {
        private static final long serialVersionUID = 1;

        @Override
        public boolean add(Object e) {
            step();
            return super.add(e);
        }
    }

    /** Equal to another tag with the same letter, whatever its number. */
    record Tag(String letter, int number) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Tag t && t.letter.equals(letter);
        }

        @Override
        public int hashCode() {
            return letter.hashCode();
        }

        @Override
        public String toString() {
            return letter + number;
        }
    }

    static void show(String label, Supplier<Object> step) {
        String outcome;
        steps = 0;
        try {
            Object result = step.get();
            outcome = result instanceof Object[] array ? Arrays.toString(array) : String.valueOf(result);
        } catch (RuntimeException e) {
            outcome = e.getClass().getName();
        }
        System.out.println("  " + label + ": " + outcome + " " + now + " " + now.size());
    }

    static void act(String label, Runnable step) {
        show(label, () -> {
            step.run();
            return "done";
        });
    }

    static List<Object> list(Object... items) {
        return new ArrayList<>(Arrays.asList(items));
    }

    static List<Object> drain(Iterator<Object> it) {
        List<Object> seen = new Seen();
        while (it.hasNext()) {
            seen.add(it.next());
        }
        return seen;
    }

    /**
     * Splits a spliterator over the numbers below size until it gives no more, after the first
     * ones were taken one at a time: every split comes before what is left, none is empty, and
     * a spliterator that is done does not split. How many elements a split holds is not printed.
     */
    static String splits(Function<Collection<Object>, Queue<Object>> make, int size, int first) {
        List<Object> numbers = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            numbers.add(i);
        }
        Spliterator<Object> rest = make.apply(numbers).spliterator();
        List<Object> seen = new ArrayList<>();
        for (int i = 0; i < first; i++) {
            rest.tryAdvance(seen::add);
        }
        boolean nonEmpty = true;
        for (int round = 0; round <= size; round++) {
            Spliterator<Object> prefix = rest.trySplit();
            if (prefix == null) {
                break;
            }
            int before = seen.size();
            prefix.forEachRemaining(seen::add);
            nonEmpty &= seen.size() > before;
            rest.tryAdvance(seen::add);
        }
        rest.forEachRemaining(seen::add);
        return "in order " + seen.equals(numbers) + ", no empty split " + nonEmpty + ", split when done "
                + (rest.trySplit() != null);
    }

    /** What both classes do as a Queue. */
    static void queue(String name, Function<Collection<Object>, Queue<Object>> make) {
        System.out.println(name);
        Queue<Object> q = make.apply(List.of());
        now = q;
        show("empty poll", q::poll);
        show("empty peek", q::peek);
        show("empty remove", q::remove);
        show("empty element", q::element);
        show("empty isEmpty", q::isEmpty);
        show("empty toArray", q::toArray);
        show("empty iterator hasNext", () -> q.iterator().hasNext());
        show("empty iterator next", () -> q.iterator().next());
        show("empty contains", () -> q.contains("a"));
        show("empty remove object", () -> q.remove("a"));
        show("empty removeAll null", () -> q.removeAll(null));
        show("empty retainAll null", () -> q.retainAll(null));
        show("empty removeIf null", () -> q.removeIf(null));
        act("empty forEach null", () -> q.forEach(null));
        show("empty addAll empty", () -> q.addAll(List.of()));
        act("empty clear", q::clear);

        show("add", () -> q.add("a"));
        show("offer", () -> q.offer("b"));
        show("addAll", () -> q.addAll(List.of("c", "d", "e")));
        show("add null", () -> q.add(null));
        show("offer null", () -> q.offer(null));
        show("addAll null", () -> q.addAll(null));
        show("addAll with a null element", () -> q.addAll(list("x", null, "y")));
        show("addAll itself", () -> q.addAll(q));
        show("contains null", () -> q.contains(null));
        show("remove null", () -> q.remove(null));
        show("toArray null", () -> q.toArray((Object[]) null));
        show("removeAll null", () -> q.removeAll(null));
        show("retainAll null", () -> q.retainAll(null));
        show("removeIf null", () -> q.removeIf(null));
        act("forEach null", () -> q.forEach(null));
        show("made from null", () -> make.apply(null));
        show("made with a null element", () -> make.apply(list("x", null)));
        show("made from a list", () -> make.apply(list("x", "y", "z")));
        show("made from itself", () -> make.apply(q));

        show("peek", q::peek);
        show("element", q::element);
        show("poll", q::poll);
        show("remove", q::remove);
        show("isEmpty", q::isEmpty);
        show("contains present", () -> q.contains("d"));
        show("contains absent", () -> q.contains("a"));
        show("containsAll", () -> q.containsAll(List.of("e", "c")));
        show("containsAll with one absent", () -> q.containsAll(List.of("e", "a")));
        show("remove object", () -> q.remove("d"));
        show("remove absent object", () -> q.remove("d"));
        show("equals itself", () -> q.equals(q));
        show("equals a copy", () -> q.equals(make.apply(q)));

        act("clear", q::clear);
        Tag a1 = new Tag("a", 1);
        Tag a2 = new Tag("a", 2);
        Tag a3 = new Tag("a", 3);
        q.addAll(List.of(a1, new Tag("b", 1), a2, new Tag("c", 1), a3));
        show("contains an equal element", () -> q.contains(new Tag("c", 9)));
        show("remove takes the first equal element", () -> q.remove(new Tag("a", 9)));
        show("and then the next", () -> q.remove(new Tag("a", 9)));
        show("removeIf", () -> q.removeIf(e -> ((Tag) e).letter().equals("b")));
        show("removeIf of none", () -> q.removeIf(e -> false));
        q.addAll(List.of("p", "q", "r", "s"));
        show("removeAll", () -> q.removeAll(List.of("q", "s", "zz")));
        show("removeAll of none", () -> q.removeAll(List.of("zz")));
        show("retainAll", () -> q.retainAll(list(new Tag("a", 0), "r")));
        show("retainAll of all", () -> q.retainAll(list(new Tag("a", 0), "r")));
        show("retainAll of none", () -> q.retainAll(List.of()));

        q.addAll(List.of("a", "b", "c"));
        show("toArray", q::toArray);
        show("toArray of strings", () -> q.toArray(new String[0]));
        show("toArray into a longer array", () -> q.toArray(new Object[] {1, 2, 3, 4, 5}));
        show("toArray into its own length", () -> {
            Object[] given = new String[3];
            return q.toArray(given) == given;
        });
        show("toArray keeps the type", () -> q.toArray(new CharSequence[1]).getClass().getSimpleName());
        show("toArray of the wrong type", () -> q.toArray(new Integer[0]));
        show("toArray by a function", () -> q.toArray(String[]::new));
        List<Object> each = new Seen();
        act("forEach", () -> q.forEach(each::add));
        System.out.println("  forEach saw " + each);

        show("iterator", () -> drain(q.iterator()));
        show("iterator remove before next", () -> {
            q.iterator().remove();
            return "removed";
        });
        show("iterator removes", () -> {
            Iterator<Object> it = q.iterator();
            it.next();
            it.next();
            it.remove();
            return it.next();
        });
        show("iterator remove twice", () -> {
            Iterator<Object> it = q.iterator();
            it.next();
            it.remove();
            it.remove();
            return "removed";
        });
        show("iterator next past the end", () -> {
            Iterator<Object> it = q.iterator();
            it.next();
            return it.next();
        });
        q.clear();
        q.addAll(List.of("a", "b", "c", "d", "e", "f"));
        show("iterator keeps the element hasNext promised", () -> {
            Iterator<Object> it = q.iterator();
            boolean promised = it.hasNext();
            q.clear();
            return promised + " " + it.next();
        });
        q.addAll(List.of("a", "b", "c", "d", "e", "f"));
        show("iterator while others are removed and added", () -> {
            Iterator<Object> it = q.iterator();
            List<Object> seen = new Seen();
            seen.add(it.next());
            q.remove("c");
            q.poll();
            q.add("g");
            q.remove("e");
            seen.addAll(drain(it));
            seen.retainAll(List.of("b", "d", "f"));
            return "kept ones once each " + seen;
        });
        show("iterator remove of an element already removed", () -> {
            Iterator<Object> it = q.iterator();
            Object first = it.next();
            q.poll();
            it.remove();
            return first;
        });
        show("iterator through removal of everything ahead", () -> {
            Iterator<Object> it = q.iterator();
            it.next();
            it.next();
            q.clear();
            q.add("late");
            List<Object> rest = drain(it);
            rest.remove("late");
            return "at most the promised one " + (rest.size() <= 1);
        });
        q.clear();
        q.addAll(List.of("a", "b", "c", "d", "e"));

        Spliterator<Object> s = q.spliterator();
        show("spliterator ordered", () -> s.hasCharacteristics(Spliterator.ORDERED));
        show("spliterator nonnull", () -> s.hasCharacteristics(Spliterator.NONNULL));
        show("spliterator concurrent", () -> s.hasCharacteristics(Spliterator.CONCURRENT));
        show("spliterator sized", () -> s.hasCharacteristics(Spliterator.SIZED));
        show("spliterator characteristics", s::characteristics);
        show("spliterator comparator", s::getComparator);
        show("spliterator tryAdvance null", () -> s.tryAdvance(null));
        act("spliterator forEachRemaining null", () -> s.forEachRemaining(null));
        show("spliterator binds late and follows", () -> {
            Spliterator<Object> late = q.spliterator();
            q.poll();
            List<Object> seen = new Seen();
            late.tryAdvance(seen::add);
            q.remove("d");
            late.forEachRemaining(seen::add);
            seen.add(late.tryAdvance(seen::add));
            return seen;
        });
        show("spliterator split and rest", () -> {
            Spliterator<Object> rest = q.spliterator();
            Spliterator<Object> head = rest.trySplit();
            List<Object> seen = new Seen();
            if (head != null) {
                head.forEachRemaining(seen::add);
            }
            rest.forEachRemaining(seen::add);
            return seen;
        });
        for (int size : new int[] {0, 1, 2, 3, 7, 3000}) {
            for (int first : new TreeSet<>(List.of(0, Math.min(1, size), Math.max(0, size - 1), size))) {
                System.out.println("  splits of " + size + " after " + first + ": " + splits(make, size, first));
            }
        }
        show("stream", () -> q.stream().map(e -> {
            step();
            return e + "!";
        }).toList());
        show("stream count", () -> q.stream().filter(e -> {
            step();
            return !e.equals("c");
        }).count());
        show("parallel stream", () -> q.parallelStream().map(e -> {
            step();
            return e + "?";
        }).toList());
        show("for each loop that removes", () -> {
            int n = 0;
            for (Object e : q) {
                step();
                q.remove(e);
                n++;
            }
            return n;
        });
    }

    static void deque(Deque<Object> d, String name) {
        System.out.println(name);
        now = d;
        show("empty getFirst", d::getFirst);
        show("empty getLast", d::getLast);
        show("empty removeFirst", d::removeFirst);
        show("empty removeLast", d::removeLast);
        show("empty pop", d::pop);
        show("empty peekFirst", d::peekFirst);
        show("empty peekLast", d::peekLast);
        show("empty pollFirst", d::pollFirst);
        show("empty pollLast", d::pollLast);
        show("empty descendingIterator next", () -> d.descendingIterator().next());
        show("empty removeFirstOccurrence", () -> d.removeFirstOccurrence("a"));
        show("empty removeLastOccurrence", () -> d.removeLastOccurrence("a"));

        act("addFirst", () -> d.addFirst("b"));
        act("addLast", () -> d.addLast("c"));
        show("offerFirst", () -> d.offerFirst("a"));
        show("offerLast", () -> d.offerLast("d"));
        act("push", () -> d.push("z"));
        act("addFirst null", () -> d.addFirst(null));
        act("addLast null", () -> d.addLast(null));
        show("offerFirst null", () -> d.offerFirst(null));
        show("offerLast null", () -> d.offerLast(null));
        act("push null", () -> d.push(null));
        show("removeFirstOccurrence null", () -> d.removeFirstOccurrence(null));
        show("removeLastOccurrence null", () -> d.removeLastOccurrence(null));

        show("getFirst", d::getFirst);
        show("getLast", d::getLast);
        show("peekFirst", d::peekFirst);
        show("peekLast", d::peekLast);
        show("pop", d::pop);
        show("removeFirst", d::removeFirst);
        show("removeLast", d::removeLast);
        show("pollFirst", d::pollFirst);
        show("pollLast", d::pollLast);
        show("pollLast again", d::pollLast);

        Tag a1 = new Tag("a", 1);
        d.addAll(List.of(a1, new Tag("b", 1), new Tag("a", 2), new Tag("c", 1), new Tag("a", 3)));
        show("removeLastOccurrence", () -> d.removeLastOccurrence(new Tag("a", 9)));
        show("removeFirstOccurrence", () -> d.removeFirstOccurrence(new Tag("a", 9)));
        show("removeLastOccurrence of the only one", () -> d.removeLastOccurrence(new Tag("a", 9)));
        show("removeLastOccurrence of none", () -> d.removeLastOccurrence(new Tag("a", 9)));
        show("removeFirstOccurrence of none", () -> d.removeFirstOccurrence(new Tag("a", 9)));
        d.clear();
        d.addAll(List.of("a", "b", "c", "d", "e"));
        show("descendingIterator", () -> drain(d.descendingIterator()));
        show("descendingIterator removes", () -> {
            Iterator<Object> it = d.descendingIterator();
            it.next();
            it.next();
            it.remove();
            return it.next();
        });
        show("descendingIterator remove twice", () -> {
            Iterator<Object> it = d.descendingIterator();
            it.next();
            it.remove();
            it.remove();
            return "removed";
        });
        show("descendingIterator remove before next", () -> {
            d.descendingIterator().remove();
            return "removed";
        });
        d.clear();
        d.addAll(List.of("a", "b", "c", "d", "e", "f"));
        show("descendingIterator while others are removed and added", () -> {
            Iterator<Object> it = d.descendingIterator();
            List<Object> seen = new Seen();
            seen.add(it.next());
            d.remove("d");
            d.pollLast();
            d.addFirst("g");
            d.addLast("h");
            d.remove("b");
            seen.addAll(drain(it));
            seen.retainAll(List.of("a", "c", "e"));
            return "kept ones once each " + seen;
        });
        show("iterator while both ends change", () -> {
            Iterator<Object> it = d.iterator();
            List<Object> seen = new Seen();
            seen.add(it.next());
            seen.add(it.next());
            d.pollFirst();
            d.pollFirst();
            d.pollLast();
            d.addFirst("i");
            seen.addAll(drain(it));
            seen.retainAll(List.of("c", "e"));
            return "kept ones once each " + seen;
        });
    }

    /** A reversed view writes through to its deque, and reversing it gives the deque back. */
    static void reversed() {
        System.out.println("reversed views");
        ConcurrentLinkedDeque<Object> d = new ConcurrentLinkedDeque<>(List.of("a", "b", "c", "d"));
        now = d;
        Deque<Object> r = d.reversed();
        show("reversed", () -> r);
        show("reversed twice is the deque", () -> r.reversed() == d);
        show("reversed three times", () -> r.reversed().reversed());
        show("reversed four times is the deque", () -> r.reversed().reversed().reversed() == d);
        act("reversed addFirst", () -> r.addFirst("e"));
        act("reversed addLast", () -> r.addLast("z"));
        show("reversed add", () -> r.add("y"));
        show("reversed offer", () -> r.offer("x"));
        act("reversed push", () -> r.push("f"));
        act("reversed addFirst null", () -> r.addFirst(null));
        act("reversed addLast null", () -> r.addLast(null));
        show("reversed getFirst", r::getFirst);
        show("reversed getLast", r::getLast);
        show("reversed peek", r::peek);
        show("reversed element", r::element);
        show("reversed pollFirst", r::pollFirst);
        show("reversed pollLast", r::pollLast);
        show("reversed pop", r::pop);
        show("reversed remove", r::remove);
        show("reversed removeLast", r::removeLast);
        show("reversed size", r::size);
        show("reversed contains", () -> r.contains("c"));
        show("reversed toArray", r::toArray);
        show("reversed toArray of strings", () -> r.toArray(new String[0]));
        show("reversed iterator", () -> drain(r.iterator()));
        show("reversed descendingIterator", () -> drain(r.descendingIterator()));
        show("reversed stream", () -> r.stream().toList());
        show("reversed iterator removes", () -> {
            Iterator<Object> it = r.iterator();
            it.next();
            it.remove();
            return it.next();
        });
        show("the deque's change shows in the view", () -> {
            d.addFirst("first");
            d.addLast("last");
            return r;
        });
        d.clear();
        d.addAll(List.of(new Tag("a", 1), new Tag("b", 1), new Tag("a", 2), new Tag("a", 3)));
        show("reversed removeFirstOccurrence", () -> r.removeFirstOccurrence(new Tag("a", 9)));
        show("reversed removeLastOccurrence", () -> r.removeLastOccurrence(new Tag("a", 9)));
        show("reversed remove object", () -> r.remove(new Tag("a", 9)));
        show("reversed removeIf", () -> r.removeIf(e -> true));
        show("reversed addAll", () -> r.addAll(List.of("a", "b", "c")));
        show("reversed addAll of the deque", () -> r.addAll(d));
        show("addAll of the reversed view", () -> d.addAll(r));
        show("reversed removeAll", () -> r.removeAll(List.of("a")));
        show("reversed retainAll", () -> r.retainAll(List.of("b")));
        Deque<Object> inner = r.reversed().reversed();
        act("a view of a view writes through", () -> inner.addFirst("end"));
        show("and reads through", inner::peekLast);
        act("reversed clear", r::clear);
        show("reversed empty getFirst", r::getFirst);
        show("reversed empty pollFirst", r::pollFirst);
    }

    /** Counts the calls the methods inherited from AbstractQueue and AbstractCollection document. */
    static final class Counting extends ConcurrentLinkedQueue<Object> {
        private static final long serialVersionUID = 1;
        int polls;
        int peeks;
        int contains;

        @Override
        public Object poll() {
            polls++;
            return super.poll();
        }

        @Override
        public Object peek() {
            peeks++;
            return super.peek();
        }

        @Override
        public boolean contains(Object o) {
            contains++;
            return super.contains(o);
        }
    }

    /** A deque that grows by two whenever it is asked its size or its descending iterator. */
    static final class Growing extends ConcurrentLinkedDeque<Object> {
        private static final long serialVersionUID = 1;
        int grown;

        @Override
        public int size() {
            int size = super.size();
            addLast("late" + grown++);
            addLast("late" + grown++);
            return size;
        }

        @Override
        public Iterator<Object> descendingIterator() {
            addLast("late" + grown++);
            addLast("late" + grown++);
            return super.descendingIterator();
        }
    }

    /** A reversed view's array holds the first elements last, however the deque grew meanwhile. */
    static void growing() {
        Growing g = new Growing();
        g.addFirst("b");
        g.addFirst("a");
        String outcome;
        try {
            Object[] all = g.reversed().toArray();
            Object[] strings = g.reversed().toArray(new String[0]);
            Object[] roomy = g.reversed().toArray(new Object[] {1, 2});
            outcome = all[all.length - 1] + " " + all[all.length - 2] + " " + strings[strings.length - 1] + " "
                    + strings[strings.length - 2] + " " + roomy[roomy.length - 1] + " "
                    + (strings instanceof String[]);
        } catch (RuntimeException e) {
            outcome = e.getClass().getName();
        }
        System.out.println("  reversed toArray of a deque that grows: " + outcome);
    }

    static void inherited() {
        System.out.println("inherited methods");
        Counting c = new Counting();
        now = c;
        c.addAll(List.of("a", "b", "c"));
        show("remove asks poll", () -> c.remove() + " " + c.polls);
        show("element asks peek", () -> c.element() + " " + c.peeks);
        show("containsAll asks contains", () -> c.containsAll(List.of("b", "c")) + " " + c.contains);
        growing();
    }

    /** An iterator with what it was made over and what it has given. */
    static final class Open {
        final Iterator<Integer> it;
        final int low;
        final int high;
        final List<Integer> given = new ArrayList<>();

        Open(ConcurrentLinkedDeque<Integer> d, boolean descending, int low, int high) {
            this.it = descending ? d.descendingIterator() : d.iterator();
            this.low = low;
            this.high = high;
        }

        /** No element twice, and every element that was there from its making to its end. */
        boolean sound(ArrayDeque<Integer> model) {
            if (new HashSet<>(given).size() != given.size()) {
                return false;
            }
            for (int e : model) {
                if (e >= low && e <= high && !given.contains(e)) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Many changes in an order drawn from a fixed seed, each made to a deque and to an ArrayDeque,
     * with four iterators open across them. Every number added is new, falling at the front and
     * rising at the end, so an element in the range an iterator was made over that is still
     * there when the iterator ends was there throughout, and the iterator must have given it.
     */
    static void churn() {
        ConcurrentLinkedDeque<Integer> d = new ConcurrentLinkedDeque<>();
        ArrayDeque<Integer> model = new ArrayDeque<>();
        int low = 0;
        int high = -1;
        long seed = 320;
        boolean agree = true;
        boolean sound = true;
        Open[] open = new Open[4];
        for (int step = 0; step < 20000; step++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            int draw = (int) (seed >>> 33);
            int pick = draw % 16;
            int value = model.isEmpty() ? 0 : low + (draw >>> 4) % (high - low + 1);
            switch (pick) {
                case 0, 1 -> {
                    d.addFirst(--low);
                    model.addFirst(low);
                }
                case 2, 3, 4 -> {
                    d.addLast(++high);
                    model.addLast(high);
                }
                case 5 -> agree &= Objects.equals(d.pollFirst(), model.pollFirst());
                case 6 -> agree &= Objects.equals(d.pollLast(), model.pollLast());
                case 7 -> agree &= d.remove(value) == model.remove(value);
                case 8 -> agree &= d.removeLastOccurrence(value) == model.removeLastOccurrence(value);
                case 9 -> {
                    int rest = draw >>> 8 & 7;
                    agree &= d.removeIf(e -> (e & 7) == rest) == model.removeIf(e -> (e & 7) == rest);
                }
                default -> {
                    int which = pick & 3;
                    Open o = open[which];
                    if (o == null) {
                        open[which] = new Open(d, which >= 2, low, high);
                    } else if (!o.it.hasNext()) {
                        sound &= o.sound(model);
                        open[which] = null;
                    } else {
                        int e = o.it.next();
                        o.given.add(e);
                        if ((draw >>> 12 & 3) == 0) {
                            o.it.remove();
                            model.remove(e);
                        }
                    }
                }
            }
            agree &= d.size() == model.size() && d.isEmpty() == model.isEmpty()
                    && Objects.equals(d.peekFirst(), model.peekFirst())
                    && Objects.equals(d.peekLast(), model.peekLast());
            if (step % 64 == 0) {
                agree &= Arrays.equals(d.toArray(), model.toArray())
                        && d.reversed().stream().toList().equals(model.reversed().stream().toList());
            }
        }
        System.out.println("many changes: agrees with ArrayDeque " + agree + ", iterators sound " + sound);
    }

    public static void main(String[] args) {
        queue("ConcurrentLinkedQueue", c -> new ConcurrentLinkedQueue<>(c));
        queue("ConcurrentLinkedDeque as a queue", c -> new ConcurrentLinkedDeque<>(c));
        deque(new ConcurrentLinkedDeque<>(), "ConcurrentLinkedDeque");
        reversed();
        inherited();
        churn();
    }
}

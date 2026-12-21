import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Spliterator;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Every public method of ArrayBlockingQueue, LinkedBlockingQueue, LinkedBlockingDeque and
 * SynchronousQueue on one thread: adding and taking up to the capacity, the timed forms whose
 * time runs out, an interrupt that is already set, the documented exceptions by class, drainTo,
 * the bulk methods, arrays, iterators, spliterators, the deque's two ends and its reversed view,
 * and a long random run against a list that checks the order after every step. The program
 * starts no thread, so no wait here can be ended by another thread.
 */
public class BlockingQueueMethods {
    interface Body {
        Object run() throws Exception;
    }

    static void t(String name, Body body) {
        String result;
        try {
            result = String.valueOf(body.run());
        } catch (Exception e) {
            result = e.getClass().getName();
        }
        System.out.println("  " + name + ": " + result + (Thread.interrupted() ? " (interrupt left set)" : ""));
    }

    static <T> List<T> list(Iterator<T> it) {
        List<T> out = new ArrayList<>();
        while (it.hasNext()) {
            out.add(it.next());
            if (out.size() > 1000) {
                throw new IllegalStateException("the iterator does not end");
            }
        }
        return out;
    }

    static void queue(String kind, Supplier<BlockingQueue<Integer>> make) throws Exception {
        System.out.println(kind);
        BlockingQueue<Integer> q = make.get();
        t("new", () -> q + " " + q.size() + " " + q.isEmpty() + " " + q.remainingCapacity() + " " + q.peek());
        t("add offer put", () -> {
            boolean added = q.add(1);
            boolean offered = q.offer(2);
            q.put(3);
            return added + " " + offered + " " + q + " " + q.size() + " " + q.remainingCapacity();
        });
        t("add when full", () -> q.add(4));
        t("offer when full", () -> q.offer(4));
        t("timed offer when full", () -> q.offer(4, 1, TimeUnit.MILLISECONDS));
        t("timed offer when full, no time", () -> q.offer(4, 0, TimeUnit.DAYS));
        t("timed offer when full, time below zero", () -> q.offer(4, -1, TimeUnit.DAYS));
        t("peek element", () -> q.peek() + " " + q.element() + " " + q);
        t("poll take remove", () -> q.poll() + " " + q.take() + " " + q.remove() + " " + q);
        t("poll when empty", () -> q.poll());
        t("remove when empty", () -> q.remove());
        t("element when empty", () -> q.element());
        t("timed poll when empty", () -> q.poll(1, TimeUnit.MILLISECONDS));
        t("timed poll when empty, no time", () -> q.poll(0, TimeUnit.DAYS));
        t("timed poll when empty, time below zero", () -> q.poll(-1, TimeUnit.DAYS));
        t("timed offer and poll with room", () -> q.offer(7, 1, TimeUnit.DAYS) + " " + q.poll(1, TimeUnit.DAYS));

        t("add null", () -> q.add(null));
        t("offer null", () -> q.offer(null));
        t("put null", () -> {
            q.put(null);
            return "added";
        });
        t("timed offer null", () -> q.offer(null, 1, TimeUnit.DAYS));
        t("timed offer null unit", () -> q.offer(1, 1, null));
        t("timed poll null unit", () -> q.poll(1, null));
        t("contains null, remove null", () -> q.contains(null) + " " + q.remove(null));
        t("forEach null", () -> {
            q.forEach(null);
            return "ran";
        });
        t("removeIf null", () -> q.removeIf(null));
        t("removeAll null", () -> q.removeAll(null));
        t("retainAll null", () -> q.retainAll(null));
        t("containsAll null", () -> q.containsAll(null));
        t("addAll null", () -> q.addAll(null));
        t("toArray null", () -> q.toArray((Object[]) null));
        t("drainTo null", () -> q.drainTo(null));
        t("drainTo null, none", () -> q.drainTo(null, 0));
        t("still empty", () -> q + " " + q.size());

        q.add(5);
        t("interrupted put with room", () -> {
            Thread.currentThread().interrupt();
            q.put(6);
            return "added " + q;
        });
        t("interrupted take with an element", () -> {
            Thread.currentThread().interrupt();
            return q.take() + " " + q;
        });
        t("interrupted timed offer", () -> {
            Thread.currentThread().interrupt();
            return q.offer(8, 1, TimeUnit.DAYS);
        });
        t("interrupted timed offer, no time", () -> {
            Thread.currentThread().interrupt();
            return q.offer(8, 0, TimeUnit.DAYS);
        });
        t("interrupted timed poll", () -> {
            Thread.currentThread().interrupt();
            return q.poll(1, TimeUnit.DAYS);
        });
        t("interrupted timed poll, no time", () -> {
            Thread.currentThread().interrupt();
            return q.poll(0, TimeUnit.DAYS);
        });
        t("interrupted timed offer of null", () -> {
            Thread.currentThread().interrupt();
            return q.offer(null, 1, TimeUnit.DAYS);
        });
        t("interrupted timed offer, null unit", () -> {
            Thread.currentThread().interrupt();
            return q.offer(8, 1, null);
        });
        t("interrupted timed poll, null unit", () -> {
            Thread.currentThread().interrupt();
            return q.poll(1, null);
        });
        t("interrupted offer and poll", () -> {
            Thread.currentThread().interrupt();
            return q.offer(9) + " " + q.poll() + " " + q.peek();
        });
        q.clear();
        q.addAll(List.of(1, 2, 3));
        t("interrupted put when full", () -> {
            Thread.currentThread().interrupt();
            q.put(4);
            return "added";
        });
        q.clear();
        t("interrupted take when empty", () -> {
            Thread.currentThread().interrupt();
            return q.take();
        });

        q.addAll(List.of(1, 2, 3));
        t("drainTo this", () -> q.drainTo(q));
        t("drainTo this, none", () -> q.drainTo(q, 0));
        t("drainTo none", () -> q.drainTo(new ArrayList<>(), 0) + " " + q);
        t("drainTo below zero", () -> q.drainTo(new ArrayList<>(), -3) + " " + q);
        t("drainTo two", () -> {
            List<Integer> to = new ArrayList<>();
            return q.drainTo(to, 2) + " " + to + " " + q + " " + q.remainingCapacity();
        });
        t("drainTo the rest", () -> {
            List<Object> to = new ArrayList<>(List.of("x"));
            return q.drainTo(to) + " " + to + " " + q + " " + q.drainTo(to);
        });
        q.addAll(List.of(1, 2, 3));
        List<Integer> refusing = new ArrayList<>() {
            @Override
            public boolean add(Integer i) {
                if (i == 2) {
                    throw new IllegalStateException("refused");
                }
                return super.add(i);
            }
        };
        t("drainTo a collection that throws", () -> q.drainTo(refusing));
        t("after the throw", () -> q + " " + refusing + " " + q.size() + " " + q.remainingCapacity());
        q.clear();

        t("addAll this", () -> q.addAll(q));
        t("addAll nothing", () -> q.addAll(List.of()) + " " + q);
        t("addAll two", () -> q.addAll(List.of(1, 2)) + " " + q);
        t("addAll past the capacity", () -> q.addAll(List.of(3, 4, 5)));
        t("after the throw", () -> q);
        q.clear();
        t("clear", () -> q + " " + q.size() + " " + q.remainingCapacity() + " " + q.poll());

        q.addAll(List.of(1, 2, 3));
        t("contains", () -> q.contains(2) + " " + q.contains(4) + " " + q.contains("2"));
        t("containsAll", () -> q.containsAll(List.of(3, 1)) + " " + q.containsAll(List.of(1, 4)) + " "
                + q.containsAll(List.of()));
        t("remove object", () -> q.remove((Object) 2) + " " + q.remove((Object) 2) + " " + q);
        q.add(1);
        t("remove the first of two equal", () -> q.remove((Object) 1) + " " + q);
        q.clear();
        q.addAll(List.of(1, 2, 3));
        t("removeIf", () -> q.removeIf(i -> i != 2) + " " + q + " " + q.removeIf(i -> i > 5) + " " + q);
        q.clear();
        q.addAll(List.of(1, 2, 3));
        t("removeAll", () -> q.removeAll(List.of(3, 1, 7)) + " " + q + " " + q.removeAll(List.of()) + " " + q);
        q.clear();
        q.addAll(List.of(1, 2, 3));
        t("retainAll", () -> q.retainAll(List.of(3, 1, 7)) + " " + q + " " + q.retainAll(List.of(1, 3)) + " "
                + q.retainAll(List.of()) + " " + q);
        q.addAll(List.of(1, 2, 3));
        t("forEach", () -> {
            List<Integer> seen = new ArrayList<>();
            q.forEach(seen::add);
            return seen;
        });
        t("toArray", () -> Arrays.toString(q.toArray()) + " " + q.toArray().getClass().getSimpleName());
        t("toArray into a short array", () -> {
            Integer[] a = new Integer[1];
            Integer[] r = q.toArray(a);
            return (r != a) + " " + Arrays.toString(r) + " " + r.getClass().getSimpleName();
        });
        t("toArray into a long array", () -> {
            Number[] a = {9, 9, 9, 9, 9};
            Number[] r = q.toArray(a);
            return (r == a) + " " + Arrays.toString(r);
        });
        t("toArray into an exact array", () -> {
            Integer[] a = new Integer[3];
            return (q.toArray(a) == a) + " " + Arrays.toString(a);
        });
        t("toArray of the wrong type", () -> q.toArray(new String[0]));
        t("toArray of the wrong type, long", () -> q.toArray(new String[5]));
        t("toArray with a function", () -> Arrays.toString(q.toArray(Integer[]::new)));
        t("stream", () -> q.stream().map(i -> i * 10).toList() + " " + q.stream().count());

        t("iterator", () -> list(q.iterator()));
        t("iterator remove the middle", () -> {
            Iterator<Integer> it = q.iterator();
            it.next();
            it.next();
            it.remove();
            return q + " " + it.next() + " " + it.hasNext();
        });
        t("iterator remove twice", () -> {
            Iterator<Integer> it = q.iterator();
            it.next();
            it.remove();
            try {
                it.remove();
                return "removed";
            } finally {
                System.out.println("  left " + q);
            }
        });
        t("iterator remove before next", () -> {
            q.iterator().remove();
            return "removed";
        });
        q.add(4);
        t("iterator keeps its next element", () -> {
            Iterator<Integer> it = q.iterator();
            q.clear();
            return it.hasNext() + " " + it.next() + " " + it.hasNext() + " " + q;
        });
        t("iterator next at the end", () -> q.iterator().next());
        q.addAll(List.of(1, 2));
        t("iterator remove of an element already taken", () -> {
            Iterator<Integer> it = q.iterator();
            it.next();
            q.poll();
            it.remove();
            return q;
        });
        t("iterator forEachRemaining", () -> {
            List<Integer> seen = new ArrayList<>();
            Iterator<Integer> it = q.iterator();
            it.forEachRemaining(seen::add);
            return seen + " " + it.hasNext() + " " + q;
        });
        t("iterator forEachRemaining null", () -> {
            q.iterator().forEachRemaining(null);
            return "ran";
        });

        q.clear();
        q.addAll(List.of(1, 2, 3));
        t("spliterator", () -> {
            Spliterator<Integer> s = q.spliterator();
            List<Integer> seen = new ArrayList<>();
            boolean first = s.tryAdvance(seen::add);
            s.forEachRemaining(seen::add);
            return Integer.toHexString(s.characteristics()) + " " + first + " " + seen + " "
                    + s.tryAdvance(seen::add);
        });
        t("spliterator split", () -> {
            Spliterator<Integer> rest = q.spliterator();
            Spliterator<Integer> prefix = rest.trySplit();
            List<Integer> seen = new ArrayList<>();
            if (prefix != null) {
                prefix.forEachRemaining(seen::add);
            }
            rest.forEachRemaining(seen::add);
            return seen;
        });
        t("spliterator null", () -> q.spliterator().tryAdvance(null));
        q.clear();

        BlockingQueue<Object> any = raw(make.get());
        any.add(any);
        any.add("x");
        t("toString with itself", () -> any.toString());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static BlockingQueue<Object> raw(BlockingQueue q) {
        return q;
    }

    static void deque() throws Exception {
        System.out.println("deque ends");
        BlockingDeque<Integer> d = new LinkedBlockingDeque<>(4);
        t("add at both ends", () -> {
            d.addFirst(2);
            d.addLast(3);
            boolean first = d.offerFirst(1);
            boolean last = d.offerLast(4);
            return first + " " + last + " " + d;
        });
        t("addFirst when full", () -> {
            d.addFirst(0);
            return "added";
        });
        t("addLast when full", () -> {
            d.addLast(0);
            return "added";
        });
        t("push when full", () -> {
            d.push(0);
            return "added";
        });
        t("offers when full", () -> d.offerFirst(0) + " " + d.offerLast(0) + " "
                + d.offerFirst(0, 1, TimeUnit.MILLISECONDS) + " " + d.offerLast(0, 1, TimeUnit.MILLISECONDS));
        t("look at both ends", () -> d.getFirst() + " " + d.getLast() + " " + d.peekFirst() + " " + d.peekLast());
        t("take at both ends", () -> d.takeFirst() + " " + d.takeLast() + " " + d);
        t("put at both ends", () -> {
            d.putFirst(5);
            d.putLast(6);
            return d;
        });
        t("poll at both ends", () -> d.pollFirst() + " " + d.pollLast() + " " + d.pollFirst(1, TimeUnit.DAYS) + " "
                + d.pollLast(1, TimeUnit.DAYS) + " " + d);
        t("timed offers with room", () -> d.offerFirst(2, 1, TimeUnit.DAYS) + " " + d.offerLast(3, 1, TimeUnit.DAYS)
                + " " + d);
        t("remove at both ends", () -> d.removeFirst() + " " + d.removeLast() + " " + d);
        t("removeFirst when empty", () -> d.removeFirst());
        t("removeLast when empty", () -> d.removeLast());
        t("getFirst when empty", () -> d.getFirst());
        t("getLast when empty", () -> d.getLast());
        t("pop when empty", () -> d.pop());
        t("polls and peeks when empty", () -> d.pollFirst() + " " + d.pollLast() + " " + d.peekFirst() + " "
                + d.peekLast() + " " + d.pollFirst(1, TimeUnit.MILLISECONDS) + " "
                + d.pollLast(1, TimeUnit.MILLISECONDS));
        t("nulls", () -> {
            List<String> thrown = new ArrayList<>();
            List<Body> calls = List.of(() -> {
                d.addFirst(null);
                return 0;
            }, () -> {
                d.addLast(null);
                return 0;
            }, () -> d.offerFirst(null), () -> d.offerLast(null), () -> {
                d.putFirst(null);
                return 0;
            }, () -> {
                d.putLast(null);
                return 0;
            }, () -> d.offerFirst(null, 1, TimeUnit.DAYS), () -> d.offerLast(null, 1, TimeUnit.DAYS), () -> {
                d.push(null);
                return 0;
            }, () -> d.offerFirst(1, 1, null), () -> d.pollLast(1, null));
            for (Body call : calls) {
                try {
                    call.run();
                    thrown.add("none");
                } catch (Exception e) {
                    thrown.add(e.getClass().getSimpleName());
                }
            }
            return thrown + " " + d;
        });
        t("push and pop", () -> {
            d.push(1);
            d.push(2);
            return d + " " + d.pop() + " " + d.pop();
        });
        d.addAll(List.of(1, 2, 1, 2));
        t("removeFirstOccurrence", () -> d.removeFirstOccurrence(2) + " " + d + " " + d.removeFirstOccurrence(7) + " "
                + d.removeFirstOccurrence(null));
        t("removeLastOccurrence", () -> d.removeLastOccurrence(1) + " " + d + " " + d.removeLastOccurrence(7) + " "
                + d.removeLastOccurrence(null));
        d.clear();
        d.addAll(List.of(1, 2, 3, 4));
        t("descendingIterator", () -> list(d.descendingIterator()));
        t("descendingIterator remove", () -> {
            Iterator<Integer> it = d.descendingIterator();
            it.next();
            it.next();
            it.remove();
            return d + " " + it.next() + " " + it.next() + " " + it.hasNext();
        });
        t("descendingIterator keeps its next element", () -> {
            Iterator<Integer> it = d.descendingIterator();
            d.pollLast();
            d.addFirst(0);
            return it.next() + " " + list(it) + " " + d;
        });
        t("interrupted putFirst and takeLast with room", () -> {
            Thread.currentThread().interrupt();
            d.putFirst(9);
            return d.takeLast() + " " + d + " " + Thread.currentThread().isInterrupted();
        });
        t("interrupted timed offerFirst", () -> {
            Thread.currentThread().interrupt();
            return d.offerFirst(9, 1, TimeUnit.DAYS);
        });
        t("interrupted timed pollLast", () -> {
            Thread.currentThread().interrupt();
            return d.pollLast(1, TimeUnit.DAYS);
        });
        d.clear();
        t("addAll with a null adds nothing", () -> d.addAll(Arrays.asList(1, null, 3)));
        t("after the throw", () -> d);
        t("addAll past the capacity", () -> d.addAll(List.of(1, 2, 3, 4, 5)));
        t("after the throw", () -> d);
        Deque<Integer> reversed = d.reversed();
        t("reversed", () -> {
            reversed.addFirst(0);
            return reversed + " " + d + " " + reversed.pollFirst() + " " + reversed.peekLast() + " "
                    + list(reversed.iterator()) + " " + (reversed.reversed() == d);
        });
        t("reversed add when full", () -> reversed.offerLast(8) + " " + reversed.add(9));
        t("reversed remove", () -> reversed.remove((Object) 3) + " " + reversed.removeLast() + " " + d + " "
                + Arrays.toString(reversed.toArray()));
        d.clear();
        t("a deque is a queue at its first end", () -> {
            d.add(1);
            d.offer(2);
            d.put(3);
            d.offer(4, 1, TimeUnit.DAYS);
            return d + " " + d.peek() + " " + d.element() + " " + d.poll() + " " + d.remove() + " " + d.take() + " "
                    + d.poll(1, TimeUnit.DAYS) + " " + d;
        });
    }

    static void constructors() {
        System.out.println("constructors");
        t("array, no capacity", () -> new ArrayBlockingQueue<>(0));
        t("array, capacity below zero", () -> new ArrayBlockingQueue<>(-1, true));
        t("array, null collection", () -> new ArrayBlockingQueue<>(2, false, null));
        t("array, no capacity and null collection", () -> new ArrayBlockingQueue<>(0, false, null));
        t("array, collection too large", () -> new ArrayBlockingQueue<>(1, true, List.of(1, 2)));
        t("array, collection with a null", () -> new ArrayBlockingQueue<>(3, true, Arrays.asList(1, null)));
        t("array, collection", () -> {
            ArrayBlockingQueue<Integer> q = new ArrayBlockingQueue<>(3, true, List.of(1, 2));
            return q + " " + q.remainingCapacity();
        });
        t("array, full collection", () -> {
            ArrayBlockingQueue<Integer> q = new ArrayBlockingQueue<>(2, false, List.of(1, 2));
            return q + " " + q.remainingCapacity() + " " + q.offer(3);
        });
        t("linked queue, no capacity", () -> new LinkedBlockingQueue<>(0));
        t("linked queue, capacity below zero", () -> new LinkedBlockingQueue<>(-1));
        t("linked queue, null collection", () -> new LinkedBlockingQueue<>((Collection<Integer>) null));
        t("linked queue, collection with a null", () -> new LinkedBlockingQueue<>(Arrays.asList(1, null)));
        t("linked queue, collection", () -> {
            LinkedBlockingQueue<Integer> q = new LinkedBlockingQueue<>(List.of(1, 2));
            return q + " " + q.remainingCapacity();
        });
        t("linked queue, no bound", () -> new LinkedBlockingQueue<>().remainingCapacity());
        t("linked deque, no capacity", () -> new LinkedBlockingDeque<>(0));
        t("linked deque, capacity below zero", () -> new LinkedBlockingDeque<>(-1));
        t("linked deque, null collection", () -> new LinkedBlockingDeque<>((Collection<Integer>) null));
        t("linked deque, collection with a null", () -> new LinkedBlockingDeque<>(Arrays.asList(1, null)));
        t("linked deque, collection", () -> {
            LinkedBlockingDeque<Integer> q = new LinkedBlockingDeque<>(List.of(1, 2));
            return q + " " + q.remainingCapacity();
        });
        t("linked deque, no bound", () -> new LinkedBlockingDeque<>().remainingCapacity());
    }

    static void synchronous(String kind, SynchronousQueue<Integer> s) {
        System.out.println(kind);
        t("offer add", () -> s.offer(1) + " " + s.add(1));
        t("poll peek", () -> s.poll() + " " + s.peek());
        t("remove", () -> s.remove());
        t("element", () -> s.element());
        t("timed offer and poll", () -> s.offer(1, 1, TimeUnit.MILLISECONDS) + " " + s.poll(1, TimeUnit.MILLISECONDS)
                + " " + s.offer(1, 0, TimeUnit.DAYS) + " " + s.poll(-1, TimeUnit.DAYS));
        t("sizes", () -> s.size() + " " + s.isEmpty() + " " + s.remainingCapacity());
        t("contains remove", () -> s.contains(1) + " " + s.contains(null) + " " + s.remove(1) + " " + s.remove(null));
        t("containsAll", () -> s.containsAll(List.of()) + " " + s.containsAll(List.of(1)));
        t("containsAll null", () -> s.containsAll(null));
        t("removeAll retainAll", () -> s.removeAll(List.of(1)) + " " + s.retainAll(List.of()) + " " + s.removeAll(null)
                + " " + s.retainAll(null));
        t("removeIf", () -> s.removeIf(i -> true));
        t("removeIf null", () -> s.removeIf(null));
        t("forEach null", () -> {
            s.forEach(null);
            return "ran";
        });
        t("iterator", () -> s.iterator().hasNext());
        t("iterator next", () -> s.iterator().next());
        t("iterator remove", () -> {
            s.iterator().remove();
            return "removed";
        });
        t("spliterator", () -> s.spliterator().tryAdvance(i -> { }) + " " + s.spliterator().estimateSize() + " "
                + (s.spliterator().trySplit() == null) + " " + s.stream().count());
        t("toArray", () -> s.toArray().length + " " + s.toArray().getClass().getSimpleName());
        t("toArray into an array", () -> {
            Integer[] a = {9, 9};
            return (s.toArray(a) == a) + " " + Arrays.toString(a);
        });
        t("toArray into an empty array", () -> {
            Integer[] a = {};
            return s.toArray(a) == a;
        });
        t("toArray null", () -> s.toArray((Object[]) null));
        t("toString", () -> s.toString());
        t("clear", () -> {
            s.clear();
            return s.size();
        });
        t("drainTo", () -> s.drainTo(new ArrayList<>()) + " " + s.drainTo(new ArrayList<>(), 5));
        t("drainTo null", () -> s.drainTo(null));
        t("drainTo null, none", () -> s.drainTo(null, 0));
        t("drainTo this", () -> s.drainTo(s));
        t("drainTo this, none", () -> s.drainTo(s, 0));
        t("offer null", () -> s.offer(null));
        t("add null", () -> s.add(null));
        t("put null", () -> {
            s.put(null);
            return "added";
        });
        t("timed offer null", () -> s.offer(null, 1, TimeUnit.DAYS));
        t("timed offer null unit", () -> s.offer(1, 1, null));
        t("timed poll null unit", () -> s.poll(1, null));
        t("addAll this", () -> s.addAll(s));
        t("addAll null", () -> s.addAll(null));
        t("addAll nothing", () -> s.addAll(List.of()));
        t("addAll one", () -> s.addAll(List.of(1)));
        t("interrupted put", () -> {
            Thread.currentThread().interrupt();
            s.put(1);
            return "added";
        });
        t("interrupted take", () -> {
            Thread.currentThread().interrupt();
            return s.take();
        });
        t("interrupted timed offer, no time", () -> {
            Thread.currentThread().interrupt();
            return s.offer(1, 0, TimeUnit.DAYS);
        });
        t("interrupted timed poll, no time", () -> {
            Thread.currentThread().interrupt();
            return s.poll(0, TimeUnit.DAYS);
        });
        t("interrupted offer and poll", () -> {
            Thread.currentThread().interrupt();
            return s.offer(1) + " " + s.poll();
        });
    }

    static final List<String> calls = new ArrayList<>();

    static String called() {
        String all = calls.toString();
        calls.clear();
        return all;
    }

    /**
     * The methods AbstractQueue and AbstractCollection document as calling another method of the
     * queue use a subclass's override of it.
     */
    static void overrides() {
        System.out.println("overrides");
        ArrayBlockingQueue<Integer> array = new ArrayBlockingQueue<>(2) {
            @Override
            public boolean offer(Integer e) {
                calls.add("offer");
                return super.offer(e);
            }

            @Override
            public Integer poll() {
                calls.add("poll");
                return super.poll();
            }

            @Override
            public Integer peek() {
                calls.add("peek");
                return super.peek();
            }

            @Override
            public boolean add(Integer e) {
                calls.add("add");
                return super.add(e);
            }

            @Override
            public int size() {
                calls.add("size");
                return super.size();
            }

            @Override
            public boolean contains(Object o) {
                calls.add("contains");
                return super.contains(o);
            }
        };
        LinkedBlockingQueue<Integer> linked = new LinkedBlockingQueue<>(2) {
            @Override
            public boolean offer(Integer e) {
                calls.add("offer");
                return super.offer(e);
            }

            @Override
            public Integer poll() {
                calls.add("poll");
                return super.poll();
            }

            @Override
            public Integer peek() {
                calls.add("peek");
                return super.peek();
            }

            @Override
            public boolean add(Integer e) {
                calls.add("add");
                return super.add(e);
            }

            @Override
            public int size() {
                calls.add("size");
                return super.size();
            }

            @Override
            public boolean contains(Object o) {
                calls.add("contains");
                return super.contains(o);
            }
        };
        for (BlockingQueue<Integer> q : List.<BlockingQueue<Integer>>of(array, linked)) {
            t("add", () -> q.add(1) + " " + called());
            t("addAll", () -> q.addAll(List.of(2)) + " " + called());
            t("add when full", () -> {
                try {
                    return q.add(3);
                } finally {
                    System.out.println("  called " + called());
                }
            });
            t("element", () -> q.element() + " " + called());
            t("containsAll", () -> q.containsAll(List.of(2, 1)) + " " + called());
            t("isEmpty", () -> q.isEmpty() + " " + called());
            t("remove", () -> q.remove() + " " + q.remove() + " " + called());
            t("remove when empty", () -> {
                try {
                    return q.remove();
                } finally {
                    System.out.println("  called " + called());
                }
            });
        }
        LinkedBlockingDeque<Integer> deque = new LinkedBlockingDeque<>(List.of(1, 2)) {
            @Override
            public int size() {
                calls.add("size");
                return super.size();
            }

            @Override
            public boolean contains(Object o) {
                calls.add("contains");
                return super.contains(o);
            }
        };
        t("deque containsAll", () -> deque.containsAll(List.of(2, 1)) + " " + called());
        t("deque isEmpty", () -> deque.isEmpty() + " " + called());
        SynchronousQueue<Integer> synchronous = new SynchronousQueue<>() {
            @Override
            public boolean offer(Integer e) {
                calls.add("offer");
                return super.offer(e);
            }

            @Override
            public Integer poll() {
                calls.add("poll");
                return super.poll();
            }

            @Override
            public Integer peek() {
                calls.add("peek");
                return super.peek();
            }

            @Override
            public boolean add(Integer e) {
                calls.add("add");
                return super.add(e);
            }
        };
        for (Body call : List.<Body>of(() -> synchronous.add(1), () -> synchronous.addAll(List.of(1)),
                synchronous::remove, synchronous::element)) {
            t("synchronous", () -> {
                try {
                    return call.run();
                } finally {
                    System.out.println("  called " + called());
                }
            });
        }
    }

    /** One step of a random run on a queue and on the list that says what it should hold. */
    static void step(int op, int value, BlockingQueue<Integer> q, List<Integer> model, int capacity)
            throws Exception {
        BlockingDeque<Integer> d = q instanceof BlockingDeque<Integer> deque ? deque : null;
        switch (op) {
            case 0, 1, 2 -> {
                if (q.offer(value) != model.size() < capacity) {
                    throw new IllegalStateException("offer");
                }
                if (model.size() < capacity) {
                    model.add(value);
                }
            }
            case 3, 4 -> {
                Integer taken = q.poll();
                Integer expected = model.isEmpty() ? null : model.remove(0);
                if (taken != expected) {
                    throw new IllegalStateException("poll");
                }
            }
            case 5 -> {
                if (q.remove((Object) value) != model.remove((Object) value)) {
                    throw new IllegalStateException("remove");
                }
            }
            case 6 -> {
                Iterator<Integer> it = q.iterator();
                while (it.hasNext()) {
                    if (it.next() % 5 == value % 5) {
                        it.remove();
                    }
                }
                model.removeIf(i -> i % 5 == value % 5);
            }
            case 7 -> {
                if (q.removeIf(i -> i % 7 == value % 7) != model.removeIf(i -> i % 7 == value % 7)) {
                    throw new IllegalStateException("removeIf");
                }
            }
            case 8 -> {
                if (d == null) {
                    if (!model.isEmpty()) {
                        q.put(q.take());
                        model.add(model.remove(0));
                    }
                } else {
                    if (d.offerFirst(value) != model.size() < capacity) {
                        throw new IllegalStateException("offerFirst");
                    }
                    if (model.size() < capacity) {
                        model.add(0, value);
                    }
                }
            }
            case 9 -> {
                if (d == null) {
                    List<Integer> drained = new ArrayList<>();
                    int n = q.drainTo(drained, value % 4);
                    for (int i = 0; i < n; i++) {
                        if (drained.get(i) != model.remove(0)) {
                            throw new IllegalStateException("drainTo");
                        }
                    }
                } else {
                    Integer taken = d.pollLast();
                    Integer expected = model.isEmpty() ? null : model.remove(model.size() - 1);
                    if (taken != expected) {
                        throw new IllegalStateException("pollLast");
                    }
                }
            }
            default -> {
                if (d == null) {
                    q.retainAll(List.of(value % 50, (value + 1) % 50, (value + 2) % 50, (value + 3) % 50));
                    model.retainAll(List.of(value % 50, (value + 1) % 50, (value + 2) % 50, (value + 3) % 50));
                } else {
                    if (d.removeLastOccurrence(value) != (model.lastIndexOf(value) >= 0)) {
                        throw new IllegalStateException("removeLastOccurrence");
                    }
                    int at = model.lastIndexOf(value);
                    if (at >= 0) {
                        model.remove(at);
                    }
                }
            }
        }
    }

    static void randomRun(String kind, BlockingQueue<Integer> q, int capacity) {
        List<Integer> model = new ArrayList<>();
        long seed = 42;
        long digest = 0;
        try {
            for (int i = 0; i < 8000; i++) {
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                int op = (int) ((seed >>> 33) % 22);
                int value = (int) ((seed >>> 40) % 50);
                step(op < 11 ? op : op % 5, value, q, model, capacity);
                if (q.size() != model.size() || q.remainingCapacity() != capacity - model.size()) {
                    throw new IllegalStateException("size after step " + i);
                }
                if (i % 16 == 0 && !Arrays.equals(q.toArray(), model.toArray())) {
                    throw new IllegalStateException("elements after step " + i);
                }
                digest = digest * 31 + q.size() + (q.peek() == null ? 0 : q.peek());
            }
            System.out.println("  " + kind + ": " + q + " " + digest);
        } catch (Exception e) {
            System.out.println("  " + kind + ": " + e);
        }
    }

    public static void main(String[] args) throws Exception {
        queue("array queue", () -> new ArrayBlockingQueue<>(3));
        queue("fair array queue", () -> new ArrayBlockingQueue<>(3, true));
        queue("linked queue", () -> new LinkedBlockingQueue<>(3));
        queue("linked deque", () -> new LinkedBlockingDeque<>(3));
        deque();
        constructors();
        synchronous("synchronous queue", new SynchronousQueue<>());
        synchronous("fair synchronous queue", new SynchronousQueue<>(true));

        overrides();

        System.out.println("random runs");
        randomRun("array queue", new ArrayBlockingQueue<>(40), 40);
        randomRun("linked queue", new LinkedBlockingQueue<>(40), 40);
        randomRun("linked deque", new LinkedBlockingDeque<>(40), 40);
        randomRun("small array queue", new ArrayBlockingQueue<>(3), 3);
        randomRun("small linked deque", new LinkedBlockingDeque<>(5), 5);

        System.out.println("growth");
        LinkedBlockingQueue<Integer> unbounded = new LinkedBlockingQueue<>();
        long sum = 0;
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 5000; i++) {
                unbounded.put(i);
            }
            for (int i = 0; i < 4000; i++) {
                sum += unbounded.take();
            }
        }
        System.out.println("  " + unbounded.size() + " " + sum + " " + unbounded.peek() + " "
                + unbounded.remainingCapacity());
        List<Spliterator<Integer>> parts = new ArrayList<>(List.of(unbounded.spliterator()));
        List<Integer> split = new ArrayList<>();
        while (!parts.isEmpty()) {
            Spliterator<Integer> rest = parts.remove(parts.size() - 1);
            Spliterator<Integer> prefix = rest.trySplit();
            if (prefix == null) {
                rest.forEachRemaining(split::add);
            } else {
                parts.add(rest);
                parts.add(prefix);
            }
            if (parts.size() > 1000) {
                throw new IllegalStateException("the splits do not end");
            }
        }
        System.out.println("  split: " + split.size() + " " + split.equals(new ArrayList<>(unbounded)));
    }
}

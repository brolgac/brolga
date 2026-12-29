import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Spliterator;
import java.util.TreeSet;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.DelayQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * {@code PriorityBlockingQueue}, {@code DelayQueue} and {@code LinkedTransferQueue} on one thread:
 * every public method, the documented exceptions, an interrupt that is already set, timed waits
 * that run out, and a random run beside {@code PriorityQueue}.
 */
public class UnboundedQueueMethods {
    interface Body {
        Object run() throws Throwable;
    }

    static void show(String name, Body body) {
        String result;
        try {
            result = String.valueOf(body.run());
        } catch (IllegalStateException | IllegalArgumentException e) {
            result = e.toString();
        } catch (Throwable e) {
            result = e.getClass().getName();
        }
        System.out.println(name + ": " + result + (Thread.interrupted() ? ", interrupted" : ""));
    }

    /** Ordered by its due time; with a time of the past or the far future its delay is settled. */
    record Due(String name, long at) implements Delayed {
        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(at - System.nanoTime(), TimeUnit.NANOSECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            return Long.compare(at - ((Due) other).at, 0);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static final long START = System.nanoTime();

    static Due past(int i) {
        return new Due("p" + i, START - 1_000_000 + i);
    }

    static Due far(int i) {
        return new Due("f" + i, START + 3_600_000_000_000L + i);
    }

    static final String[] KINDS = {"priority", "delay", "transfer"};

    @SuppressWarnings({"unchecked", "rawtypes"})
    static BlockingQueue<Object> make(int kind, Object... elements) {
        BlockingQueue queue = switch (kind) {
            case 0 -> new PriorityBlockingQueue<>();
            case 1 -> new DelayQueue<>();
            default -> new LinkedTransferQueue<>();
        };
        queue.addAll(Arrays.asList(elements));
        return queue;
    }

    static Object element(int kind, int i) {
        return kind == 1 ? past(i) : (Object) i;
    }

    static BlockingQueue<Object> filled(int kind, int n) {
        BlockingQueue<Object> queue = make(kind);
        for (int i = n; i > 0; i--) {
            queue.add(element(kind, i));
        }
        return queue;
    }

    static List<Object> left(Spliterator<Object> spliterator) {
        List<Object> list = new ArrayList<>();
        spliterator.forEachRemaining(list::add);
        return list;
    }

    static void methods(int kind) {
        System.out.println("== " + KINDS[kind]);
        BlockingQueue<Object> q = filled(kind, 7);
        show("text", () -> q + " " + q.size() + " " + q.isEmpty() + " " + q.remainingCapacity());
        show("peek, element", () -> q.peek() + " " + q.element());
        show("poll, remove, take", () -> q.poll() + " " + q.remove() + " " + q.take());
        show("timed poll", () -> q.poll(1, TimeUnit.HOURS));
        show("put, offer", () -> {
            q.put(element(kind, 9));
            return q.offer(element(kind, 8), 1, null) + " " + q.offer(element(kind, 0)) + " " + q;
        });
        show("contains", () -> q.contains(element(kind, 9)) + " " + q.contains(element(kind, 99)) + " "
                + q.contains(null) + " " + q.containsAll(q) + " " + q.containsAll(List.of("x")));
        show("remove an element", () -> q.remove(element(kind, 9)) + " " + q.remove(element(kind, 9)) + " "
                + q.remove((Object) null) + " " + q);
        show("toArray", () -> Arrays.toString(q.toArray()) + Arrays.toString(q.toArray(new Object[0])));
        show("toArray with room", () -> {
            Object[] room = new Object[q.size() + 2];
            Arrays.fill(room, "-");
            return (q.toArray(room) == room) + " " + Arrays.toString(room);
        });
        show("toArray of another type", () -> q.toArray(new Thread[0]));
        show("toArray null", () -> q.toArray((Object[]) null));

        show("removeIf", () -> q.removeIf(e -> e.equals(element(kind, 0))) + " " + q.removeIf(e -> false) + " " + q);
        BlockingQueue<Object> r = filled(kind, 9);
        show("removeAll", () -> r.removeAll(List.of(element(kind, 1), element(kind, 4))) + " " + r);
        show("retainAll", () -> r.retainAll(List.of(element(kind, 2), element(kind, 7), element(kind, 9))) + " " + r);
        show("retainAll again", () -> r.retainAll(r) + " " + r);
        show("removeIf that throws", () -> r.removeIf(e -> {
            if (e.equals(element(kind, 9))) {
                throw new IllegalStateException("no");
            }
            return true;
        }));
        show("after it", () -> r);
        show("forEach", () -> {
            StringBuilder all = new StringBuilder();
            r.forEach(all::append);
            return all;
        });

        show("clear", () -> {
            r.clear();
            return r + " " + r.size() + " " + r.isEmpty() + " " + r.peek() + " " + r.poll();
        });
        show("remove() of nothing", r::remove);
        show("element() of nothing", r::element);
        show("poll that runs out", () -> r.poll(1, TimeUnit.MILLISECONDS));
        show("poll with no time", () -> r.poll(0, TimeUnit.MILLISECONDS) + " " + r.poll(-5, TimeUnit.DAYS));

        BlockingQueue<Object> d = filled(kind, 6);
        List<Object> into = new ArrayList<>();
        show("drainTo two", () -> d.drainTo(into, 2) + " " + into + " " + d);
        show("drainTo none", () -> d.drainTo(into, 0) + " " + d.drainTo(into, -1));
        show("drainTo", () -> d.drainTo(into) + " " + into + " " + d);
        show("drainTo itself", () -> d.drainTo(d));
        show("drainTo itself, none", () -> d.drainTo(d, 0));
        show("drainTo null", () -> d.drainTo(null));
        show("drainTo null, none", () -> d.drainTo(null, 0));
        d.add(element(kind, 1));

        show("add null", () -> d.add(null));
        show("offer null", () -> d.offer(null));
        show("timed offer of null", () -> d.offer(null, 1, TimeUnit.SECONDS));
        show("put null", () -> {
            d.put(null);
            return "";
        });
        show("addAll null", () -> d.addAll(null));
        show("addAll itself", () -> d.addAll(d));
        show("addAll with a null", () -> d.addAll(Arrays.asList(element(kind, 5), null)));
        show("after it", () -> d);
        show("poll without a unit", () -> d.poll(1, null));
        show("removeIf null", () -> d.removeIf(null));
        show("removeAll null", () -> d.removeAll(null));
        show("retainAll null", () -> make(kind).retainAll(null));
        show("forEach null", () -> {
            d.forEach(null);
            return "";
        });

        show("take, interrupted", () -> {
            Thread.currentThread().interrupt();
            return d.take();
        });
        show("timed poll, interrupted", () -> {
            Thread.currentThread().interrupt();
            return d.poll(1, TimeUnit.SECONDS);
        });
        show("poll of nothing with no time, interrupted", () -> {
            Thread.currentThread().interrupt();
            return make(kind).poll(0, TimeUnit.SECONDS);
        });
        show("poll, interrupted", () -> {
            Thread.currentThread().interrupt();
            return filled(kind, 1).poll();
        });
        walks(kind);
    }

    static void walks(int kind) {
        BlockingQueue<Object> q = filled(kind, 3);
        Iterator<Object> it = q.iterator();
        show("iterator", () -> it.next() + " " + it.next() + " " + it.hasNext());
        show("iterator remove", () -> {
            it.remove();
            return q;
        });
        show("iterator remove twice", () -> {
            it.remove();
            return "";
        });
        show("iterator end", () -> it.next() + " " + it.hasNext());
        show("iterator past the end", it::next);
        Iterator<Object> gone = q.iterator();
        Object first = gone.next();
        q.remove(first);
        show("iterator remove of what has gone", () -> {
            gone.remove();
            return q;
        });
        Iterator<Object> all = filled(kind, 20).iterator();
        show("iterator that removes all", () -> {
            int n = 0;
            while (all.hasNext()) {
                all.next();
                all.remove();
                n++;
            }
            return n;
        });
        Spliterator<Object> bits = q.spliterator();
        show("spliterator", () -> bits.hasCharacteristics(Spliterator.ORDERED) + " "
                + bits.hasCharacteristics(Spliterator.NONNULL) + " " + bits.hasCharacteristics(Spliterator.SORTED));
        Spliterator<Object> late = q.spliterator();
        q.add(element(kind, 8));
        show("spliterator made before an add", () -> left(late));
        show("spliterator null", () -> q.spliterator().tryAdvance(null));
        show("stream", () -> filled(kind, 9).stream().map(String::valueOf).sorted().toList());
        show("parallel stream", () -> filled(kind, 40).parallelStream().distinct().count());
    }

    static void priority() {
        System.out.println("== order");
        PriorityBlockingQueue<Object> q = new PriorityBlockingQueue<>();
        show("add without an order", () -> q.add(new Object()));
        show("then", () -> q + " " + q.comparator());
        q.add(1);
        show("add of another type", () -> q.add("s"));
        show("then", () -> q);
        show("capacity 0", () -> new PriorityBlockingQueue<Object>(0));
        show("capacity 0 with an order", () -> new PriorityBlockingQueue<Integer>(0, Comparator.reverseOrder()));
        show("null collection", () -> new PriorityBlockingQueue<Object>((Collection<Object>) null));
        show("collection with a null", () -> new PriorityBlockingQueue<>(Arrays.asList(1, null, 2)));
        show("collection of two types", () -> new PriorityBlockingQueue<Object>(List.of(1, "s")));
        show("one without an order", () -> new PriorityBlockingQueue<>(List.of(new Object())).size());
        Comparator<Integer> down = Comparator.reverseOrder();
        PriorityBlockingQueue<Integer> falling = new PriorityBlockingQueue<>(1, down);
        falling.addAll(List.of(3, 1, 4, 1, 5, 9, 2, 6));
        show("falling", () -> falling + " " + (falling.comparator() == down));
        show("copy", () -> new PriorityBlockingQueue<>(falling) + " "
                + (new PriorityBlockingQueue<>(falling).comparator() == down));
        TreeSet<Integer> set = new TreeSet<>(down);
        set.addAll(falling);
        show("from a sorted set", () -> new PriorityBlockingQueue<>(set) + " "
                + (new PriorityBlockingQueue<>(set).comparator() == down));
        show("from a PriorityQueue", () -> new PriorityBlockingQueue<>(new PriorityQueue<>(falling)) + " "
                + new PriorityBlockingQueue<>(new PriorityQueue<>(down)).comparator());
        show("drained", () -> {
            List<Integer> all = new ArrayList<>();
            falling.drainTo(all);
            return all;
        });
        Spliterator<Integer> sized = new PriorityBlockingQueue<>(List.of(3, 1, 2, 5)).spliterator();
        show("sized", () -> sized.hasCharacteristics(Spliterator.SIZED | Spliterator.SUBSIZED) + " "
                + sized.trySplit().getExactSizeIfKnown() + " " + sized.getExactSizeIfKnown());
    }

    /** The same operations on both classes give the same elements in the same places. */
    static void beside() {
        Random random = new Random(351);
        int same = 0;
        for (int round = 0; round < 300; round++) {
            PriorityQueue<Integer> a = new PriorityQueue<>();
            PriorityBlockingQueue<Integer> b = new PriorityBlockingQueue<>();
            for (int step = 0; step < 60; step++) {
                int n = random.nextInt(20);
                switch (random.nextInt(9)) {
                    case 0 -> check(a.poll(), b.poll());
                    case 1 -> check(a.remove((Object) n), b.remove((Object) n));
                    case 2 -> check(a.removeIf(e -> e % 7 == n % 7), b.removeIf(e -> e % 7 == n % 7));
                    case 3 -> {
                        a = new PriorityQueue<>(new ArrayList<>(a));
                        b = new PriorityBlockingQueue<>(new ArrayList<>(b));
                    }
                    default -> check(a.add(n), b.add(n));
                }
                check(a.toString(), b.toString());
                check(a.peek(), b.peek());
                same++;
            }
        }
        System.out.println("steps beside PriorityQueue: " + same);
    }

    static void check(Object a, Object b) {
        if (!String.valueOf(a).equals(String.valueOf(b))) {
            throw new AssertionError(a + " and " + b);
        }
    }

    static void delay() {
        System.out.println("== delays");
        DelayQueue<Due> q = new DelayQueue<>(List.of(far(2), past(2), far(1), past(1)));
        show("peek", () -> q.peek() + " " + q.size());
        show("poll", () -> q.poll() + " " + q.poll() + " " + q.poll() + " " + q.size());
        show("peek", q::peek);
        show("remove", q::remove);
        show("element", q::element);
        show("timed poll", () -> q.poll(1, TimeUnit.MILLISECONDS));
        show("drainTo", () -> q.drainTo(new ArrayList<>()));
        q.add(past(3));
        show("drainTo with one that is due", () -> {
            List<Object> into = new ArrayList<>();
            return q.drainTo(into) + " " + into + " " + q;
        });
        show("remove one that is not due", () -> q.remove(far(1)) + " " + q);
        show("null collection", () -> new DelayQueue<Due>(null));
        show("collection with a null", () -> new DelayQueue<>(Arrays.asList(far(1), null)));
        long now = System.nanoTime();
        q.add(new Due("later", now + 6_000_000));
        q.add(new Due("sooner", now + 3_000_000));
        show("take waits", () -> q.take() + " " + q.poll(1, TimeUnit.HOURS) + " " + (System.nanoTime() - now >= 6_000_000)
                + " " + q);
        q.clear();
        show("clear", () -> q);
    }

    /** A delay that runs an action the first time it is asked for. */
    static final class Acting implements Delayed {
        static Runnable action;
        private final int place;

        Acting(int place) {
            this.place = place;
        }

        @Override
        public long getDelay(TimeUnit unit) {
            Runnable now = action;
            action = null;
            if (now != null) {
                now.run();
            }
            return 0;
        }

        @Override
        public int compareTo(Delayed other) {
            return Integer.compare(place, ((Acting) other).place);
        }

        @Override
        public String toString() {
            return "" + place;
        }
    }

    static final class Full extends ArrayList<Object> {
        private final int room;

        Full(int room) {
            this.room = room;
        }

        @Override
        public boolean add(Object e) {
            if (size() == room) {
                fail();
            }
            return super.add(e);
        }
    }

    static void fail() {
        throw new IllegalStateException("fails");
    }

    /** What is left in a queue, in the order it gives it out. */
    static List<Object> rest(BlockingQueue<?> q) {
        List<Object> rest = new ArrayList<>();
        q.drainTo(rest);
        return rest;
    }

    /** Code of the program that throws, or changes the queue that called it. */
    static void callbacks() {
        System.out.println("== callbacks");
        for (int room = 0; room < 4; room++) {
            Full into = new Full(room);
            PriorityBlockingQueue<Integer> q = new PriorityBlockingQueue<>(List.of(5, 3, 8, 1, 9));
            show("priority drainTo a full collection", () -> q.drainTo(into));
            System.out.println(into + " " + rest(q));
            Full due = new Full(room);
            DelayQueue<Due> d = new DelayQueue<>(List.of(past(4), past(2), past(3), past(1)));
            show("delay drainTo a full collection", () -> d.drainTo(due));
            System.out.println(due + " " + rest(d));
        }
        int[] left = {0};
        PriorityBlockingQueue<Integer> q = new PriorityBlockingQueue<>(11, (a, b) -> {
            if (left[0] > 0 && --left[0] == 0) {
                fail();
            }
            return a.compareTo(b);
        });
        q.addAll(List.of(5, 3, 8, 1, 9));
        for (int at = 1; at < 3; at++) {
            left[0] = at;
            show("add while a comparison throws", () -> q.add(0));
            System.out.println(q);
        }

        DelayQueue<Acting> d = new DelayQueue<>(List.of(new Acting(5), new Acting(7), new Acting(9)));
        Acting.action = UnboundedQueueMethods::fail;
        show("poll while getDelay throws", d::poll);
        Acting.action = UnboundedQueueMethods::fail;
        show("take while getDelay throws", d::take);
        Acting.action = UnboundedQueueMethods::fail;
        show("drainTo while getDelay throws", () -> d.drainTo(new ArrayList<>()));
        Acting.action = () -> d.add(new Acting(1));
        show("poll while getDelay adds", () -> d.poll() + " " + d.size());
        Acting.action = d::poll;
        show("poll while getDelay polls", () -> d.poll() + " " + d.size());
        Acting.action = d::clear;
        show("poll while getDelay clears", () -> d.poll() + " " + d.size());
    }

    static void transfer() {
        System.out.println("== transfers");
        LinkedTransferQueue<Object> q = new LinkedTransferQueue<>(List.of(1, 2));
        show("no taker", () -> q.tryTransfer(3) + " " + q.hasWaitingConsumer() + " " + q.getWaitingConsumerCount());
        show("no taker in time", () -> q.tryTransfer(3, 1, TimeUnit.MILLISECONDS) + " " + q);
        show("no time", () -> q.tryTransfer(3, 0, TimeUnit.MILLISECONDS) + " " + q);
        show("null", () -> q.tryTransfer(null));
        show("null in time", () -> q.tryTransfer(null, 1, TimeUnit.MILLISECONDS));
        show("no unit", () -> q.tryTransfer(1, 1, null));
        show("transfer null", () -> {
            q.transfer(null);
            return "";
        });
        for (int time = 0; time < 2; time++) {
            long nanos = time;
            show("in time, interrupted", () -> {
                Thread.currentThread().interrupt();
                return q.tryTransfer(3, nanos, TimeUnit.HOURS);
            });
        }
        show("transfer, interrupted", () -> {
            Thread.currentThread().interrupt();
            q.transfer(3);
            return "";
        });
        show("then", () -> q);
        show("null collection", () -> new LinkedTransferQueue<Object>(null));
        show("collection with a null", () -> new LinkedTransferQueue<>(Arrays.asList(1, null)));
    }

    public static void main(String[] args) {
        for (int kind = 0; kind < 3; kind++) {
            methods(kind);
        }
        priority();
        beside();
        delay();
        callbacks();
        transfer();
    }
}

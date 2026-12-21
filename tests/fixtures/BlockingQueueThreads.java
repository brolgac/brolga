import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Threads that wait on the blocking queues: several takers and several adders all served, the
 * timed forms served and timed out, interrupts before and during a wait, a waiter that leaves
 * with another behind it, room made by every method that removes, drainTo beside waiting
 * threads, hand-overs through a SynchronousQueue, both ends of the deque, callbacks that let
 * other threads run, and a producer and a consumer that exchange elements in order.
 *
 * <p>Only a fair queue promises which of several waiters is served first. Where several wait on
 * another queue, the line gives what they got as a set, or one waits at a time.
 *
 * <p>Each step waits for the state it needs. A wait that is to time out is never looked for
 * while it is pending, and nothing can serve it before it has timed out, so the output does not
 * depend on how long anything takes. A thread prints nothing itself: its result is printed after
 * it has ended. Every loop that waits for another thread gives up after a number of turns, and a
 * join gives up after a minute, which no step here comes near.
 */
public class BlockingQueueThreads {
    static final long TURNS = 200_000_000L;
    static final long JOIN_MILLIS = 60_000;

    interface Body {
        Object run() throws Exception;
    }

    static final class Task {
        Thread thread;
        volatile String result;
    }

    static Task go(String name, Body body) {
        Task task = new Task();
        task.thread = Thread.ofVirtual().name(name).start(() -> {
            try {
                task.result = String.valueOf(body.run());
            } catch (InterruptedException e) {
                task.result = "InterruptedException, interrupt " + Thread.currentThread().isInterrupted();
            } catch (Exception e) {
                task.result = e.getClass().getName();
            }
        });
        return task;
    }

    /** Lets the other threads run until the task waits. Only for a wait with no time limit that matters. */
    static Task waiting(Task task) {
        for (long turn = 0;; turn++) {
            Thread.State state = task.thread.getState();
            if (state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING) {
                return task;
            }
            if (state == Thread.State.TERMINATED || turn > TURNS) {
                throw new IllegalStateException(task.thread.getName() + " does not wait: " + task.result);
            }
            Thread.yield();
        }
    }

    /** Waits for each task to end, and throws if one has not after a long time. */
    static String join(Task... tasks) throws InterruptedException {
        StringBuilder sb = new StringBuilder();
        for (Task task : tasks) {
            task.thread.join(JOIN_MILLIS);
            if (task.thread.isAlive()) {
                throw new IllegalStateException(task.thread.getName() + " does not end");
            }
            sb.append(sb.length() == 0 ? "" : ", ").append(task.thread.getName()).append(' ').append(task.result);
        }
        return sb.toString();
    }

    static void show(String name, Object result) {
        System.out.println("  " + name + ": " + result);
    }

    /**
     * What the tasks ended with. A fair queue serves waiters in the order they came, so each
     * task is named with its result; any other queue may serve them in any order, so only the
     * results are given, sorted.
     */
    static String served(boolean fair, Task... tasks) throws InterruptedException {
        String named = join(tasks);
        if (fair) {
            return named;
        }
        List<String> results = new ArrayList<>();
        for (Task task : tasks) {
            results.add(task.result);
        }
        Collections.sort(results);
        return tasks.length + " waiters " + results;
    }

    /** The elements from {@code from} on, sorted unless the queue is fair. */
    static List<String> inAnyOrder(boolean fair, List<String> elements, int from) {
        List<String> all = new ArrayList<>(elements);
        if (!fair) {
            Collections.sort(all.subList(from, all.size()));
        }
        return all;
    }

    static Task adder(BlockingQueue<String> q, String name, String element) {
        return waiting(go(name, () -> {
            q.put(element);
            return "added";
        }));
    }

    static void queue(String kind, Supplier<BlockingQueue<String>> make, boolean fair) throws Exception {
        System.out.println(kind);
        BlockingQueue<String> q = make.get();

        Task t0 = waiting(go("t0", q::take));
        Task t1 = waiting(go("t1", () -> q.poll(1, TimeUnit.DAYS)));
        Task t2 = waiting(go("t2", q::take));
        q.put("A");
        boolean offered = q.offer("B");
        boolean timed = q.offer("C", 1, TimeUnit.DAYS);
        show("three takers, three elements", offered + " " + timed + " " + served(fair, t0, t1, t2) + " " + q);

        q.addAll(List.of("X", "Y"));
        Task p0 = adder(q, "p0", "A");
        Task p1 = waiting(go("p1", () -> q.offer("B", 1, TimeUnit.DAYS)));
        Task p2 = adder(q, "p2", "C");
        show("a full queue refuses while adders wait", q.offer("Z") + " " + q.remainingCapacity() + " " + q);
        List<String> taken = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            taken.add(q.take());
        }
        show("three adders, five taken", inAnyOrder(fair, taken, 2) + " " + join(p0, p1, p2) + " " + q);

        Task none = go("none", () -> q.poll(2, TimeUnit.MILLISECONDS));
        Task behind = go("behind", q::take);
        String timedOut = join(none);
        waiting(behind);
        q.put("A");
        show("a taker whose time runs out, and one behind it", timedOut + ", " + join(behind) + " " + q);

        q.addAll(List.of("X", "Y"));
        none = go("none", () -> q.offer("A", 2, TimeUnit.MILLISECONDS));
        behind = go("behind", () -> {
            q.put("B");
            return "added";
        });
        timedOut = join(none);
        waiting(behind);
        String first = q.take();
        show("an adder whose time runs out, and one behind it", timedOut + ", " + first + ", " + join(behind) + " "
                + q);
        q.clear();

        t0 = waiting(go("t0", q::take));
        t1 = waiting(go("t1", q::take));
        t2 = waiting(go("t2", () -> q.poll(1, TimeUnit.DAYS)));
        Task t3 = waiting(go("t3", q::take));
        t0.thread.interrupt();
        t2.thread.interrupt();
        String interrupted = join(t0, t2);
        q.put("A");
        q.put("B");
        show("interrupted takers, and those behind them", interrupted + ", " + served(fair, t1, t3) + " " + q);

        q.addAll(List.of("X", "Y"));
        p0 = adder(q, "p0", "A");
        p1 = adder(q, "p1", "B");
        p2 = waiting(go("p2", () -> q.offer("C", 1, TimeUnit.DAYS)));
        Task p3 = adder(q, "p3", "D");
        p0.thread.interrupt();
        p2.thread.interrupt();
        interrupted = join(p0, p2);
        show("interrupted adders leave nothing", q + " " + q.remainingCapacity());
        taken.clear();
        taken.add(q.take());
        taken.add(q.take());
        String behindThem = join(p1, p3);
        show("interrupted adders, and those behind them", interrupted + ", " + taken + ", " + behindThem + " "
                + inAnyOrder(fair, new ArrayList<>(q), 0));
        q.clear();

        Task self = go("self", () -> {
            Thread.currentThread().interrupt();
            return q.take();
        });
        show("an interrupt set before a take that would wait", join(self));
        q.addAll(List.of("X", "Y"));
        self = go("self", () -> {
            Thread.currentThread().interrupt();
            q.put("A");
            return "added";
        });
        show("an interrupt set before a put that would wait", join(self) + " " + q);

        // One adder waits at a time from here on, so which adder gets the room is not in question.
        p0 = adder(q, "p0", "A");
        List<String> drained = new ArrayList<>();
        int n = q.drainTo(drained);
        show("drainTo makes room", n + " " + drained + " " + join(p0) + " " + q);
        q.add("Z");
        p0 = adder(q, "p0", "B");
        boolean removed = q.remove("A");
        show("remove makes room", removed + " " + join(p0) + " " + q);
        p0 = adder(q, "p0", "D");
        Iterator<String> it = q.iterator();
        it.next();
        it.remove();
        show("an iterator's remove makes room", join(p0) + " " + q);
        p0 = adder(q, "p0", "G");
        q.clear();
        show("clear makes room", join(p0) + " " + q);
        q.add("Z");
        p0 = adder(q, "p0", "I");
        String polled = q.poll(1, TimeUnit.DAYS);
        show("a timed poll makes room", polled + " " + join(p0) + " " + q);
        p0 = adder(q, "p0", "J");
        drained.clear();
        n = q.drainTo(drained, 1);
        show("drainTo of one makes room for one", n + " " + drained + " " + join(p0) + " " + q);
        q.clear();
        if (!(q instanceof ArrayBlockingQueue)) {
            bulkRemovals(q);
        }
        if (fair) {
            fairOrder(q);
        }
    }

    /**
     * Room made by removeIf, retainAll and removeAll. OpenJDK 25's ArrayBlockingQueue leaves the
     * adders waiting after these three, so the array queue's case is in BlockingQueueDifferences.
     */
    static void bulkRemovals(BlockingQueue<String> q) throws Exception {
        q.addAll(List.of("X", "Y"));
        Task p0 = adder(q, "p0", "A");
        boolean removed = q.removeIf(s -> s.equals("X"));
        show("removeIf makes room", removed + " " + join(p0) + " " + q);
        p0 = adder(q, "p0", "B");
        removed = q.retainAll(List.of("A"));
        show("retainAll makes room", removed + " " + join(p0) + " " + q);
        p0 = adder(q, "p0", "C");
        removed = q.removeAll(List.of("A"));
        show("removeAll makes room", removed + " " + join(p0) + " " + q);
        q.clear();
    }

    /** Several adders at once on a fair queue: room goes to them in the order they came. */
    static void fairOrder(BlockingQueue<String> q) throws Exception {
        q.addAll(List.of("X", "Y"));
        Task p0 = adder(q, "p0", "A");
        Task p1 = adder(q, "p1", "B");
        Task p2 = adder(q, "p2", "C");
        List<String> drained = new ArrayList<>();
        int n = q.drainTo(drained);
        show("drainTo with three adders waiting", n + " " + drained + " " + join(p0, p1) + " " + q);
        boolean removed = q.remove("A");
        show("remove with one adder waiting", removed + " " + join(p2) + " " + q);
        q.clear();
    }

    /**
     * A drainTo of a full queue of one, with an adder waiting, into a collection that looks at the
     * queue, offers to it, and lets a thread that takes come along. The JVM holds that thread and
     * the adder off until the drain is over and here they run during it, so the line prints what
     * holds either way: the queue's remaining capacity is its capacity less its size, the offer
     * finds no room ahead of the adder, and afterwards the two elements are with the taker and in
     * the queue, whether the collection added the drained one or refused it.
     */
    static void drainWithWaiters(Supplier<BlockingQueue<String>> make, boolean refuse) throws Exception {
        BlockingQueue<String> q = make.get();
        q.put("A");
        Task adder = adder(q, "adder", "B");
        Task[] taker = new Task[1];
        List<String> seen = new ArrayList<>();
        List<String> to = new ArrayList<>() {
            @Override
            public boolean add(String s) {
                seen.add("capacity less size " + (q.remainingCapacity() == 1 - q.size()));
                seen.add("offer " + q.offer("C"));
                taker[0] = go("taker", q::take);
                turns();
                if (refuse) {
                    throw new IllegalStateException("refused");
                }
                return super.add(s);
            }
        };
        String drained;
        try {
            drained = String.valueOf(q.drainTo(to));
        } catch (IllegalStateException e) {
            drained = e.getMessage();
        }
        join(taker[0], adder);
        List<String> held = new ArrayList<>(to);
        held.add(taker[0].result);
        held.addAll(q);
        Collections.sort(held);
        show(q.getClass().getSimpleName() + (refuse ? ", the collection refuses" : ", the collection adds"),
                drained + " " + seen + ", adder " + adder.result + ", all elements " + held);
    }

    /** A turn for every other thread, from inside a callback. */
    static void turns() {
        for (int i = 0; i < 3; i++) {
            Thread.yield();
        }
    }

    static String once(List<String> all, List<String> expected) {
        List<String> sorted = new ArrayList<>(all);
        Collections.sort(sorted);
        return String.valueOf(sorted.equals(expected));
    }

    /**
     * Callbacks that let other threads run while a bulk method is in the middle. Where the JVM
     * holds the others off with a lock, they run here, so each line prints only what holds either
     * way: every element ends in exactly one place.
     */
    static void yieldingCallbacks(Supplier<BlockingQueue<String>> make) throws Exception {
        List<String> letters = List.of("A", "B", "C", "D", "E", "F", "G", "H");
        BlockingQueue<String> big = make.get();
        big.addAll(letters);
        List<String> drained = new ArrayList<>() {
            @Override
            public boolean add(String s) {
                turns();
                return super.add(s);
            }
        };
        Task drainer = go("drainer", () -> big.drainTo(drained));
        Task poller = go("poller", () -> {
            List<String> polled = new ArrayList<>();
            for (long turn = 0; drainer.thread.isAlive(); turn++) {
                String s = big.poll();
                if (s != null) {
                    polled.add(s);
                }
                if (turn > TURNS) {
                    throw new IllegalStateException("the drain does not end");
                }
                Thread.yield();
            }
            return String.join("", polled);
        });
        join(drainer, poller);
        List<String> all = new ArrayList<>(drained);
        all.addAll(Arrays.asList(poller.result.split("")));
        all.removeIf(String::isEmpty);
        all.addAll(big);
        show("drainTo while another thread polls, each element once", once(all, letters) + " "
                + (Integer.parseInt(drainer.result) == drained.size()));
        big.clear();

        big.addAll(letters.subList(0, 4));
        Task remover = go("remover", () -> big.removeIf(s -> {
            turns();
            return s.compareTo("C") < 0;
        }));
        Task adder = go("adder", () -> {
            for (String s : letters.subList(4, 8)) {
                big.put(s);
                Thread.yield();
            }
            return "added";
        });
        join(remover, adder);
        show("removeIf while another thread adds", remover.result + " " + once(new ArrayList<>(big), letters.subList(2, 8)));
        big.clear();

        big.addAll(letters);
        Object probe = new Object() {
            @Override
            public boolean equals(Object o) {
                turns();
                return "H".equals(o);
            }

            @Override
            public int hashCode() {
                return 0;
            }
        };
        Task finder = go("finder", () -> big.contains(probe));
        Task taker = go("taker", () -> {
            List<String> polled = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                polled.add(big.take());
                Thread.yield();
            }
            return String.join("", polled);
        });
        join(finder, taker);
        show("contains while another thread takes from the front", finder.result + " " + taker.result + " " + big);
        big.clear();
    }

    static void deque(String kind, Supplier<BlockingDeque<String>> make) throws Exception {
        System.out.println(kind);
        BlockingDeque<String> d = make.get();
        // One thread waits at a time, so which waiter is served is not in question.
        Task t0 = waiting(go("t0", d::takeLast));
        d.putFirst("A");
        String served = join(t0);
        t0 = waiting(go("t1", d::takeFirst));
        d.putLast("B");
        served += ", " + join(t0);
        t0 = waiting(go("t2", () -> d.pollLast(1, TimeUnit.DAYS)));
        boolean first = d.offerFirst("C");
        served += ", " + join(t0);
        t0 = waiting(go("t3", () -> d.pollFirst(1, TimeUnit.DAYS)));
        boolean last = d.offerLast("D", 1, TimeUnit.DAYS);
        served += ", " + join(t0);
        show("a taker at either end takes what is added at either end", first + " " + last + " " + served + " " + d);

        d.addAll(List.of("X", "Y"));
        Task p0 = waiting(go("p0", () -> {
            d.putFirst("A");
            return "added";
        }));
        String taken = d.takeFirst();
        String joined = join(p0);
        show("room for an adder at the first end", taken + " " + joined + " " + d);
        Task p1 = waiting(go("p1", () -> {
            d.putLast("B");
            return "added";
        }));
        taken = d.takeLast();
        joined = join(p1);
        show("room for an adder at the last end", taken + " " + joined + " " + d);

        p0 = waiting(go("p0", () -> {
            d.putFirst("C");
            return "added";
        }));
        List<String> drained = new ArrayList<>();
        int n = d.drainTo(drained);
        show("drainTo takes what was there, then lets in an adder at the first end", n + " " + drained + " "
                + join(p0) + " " + d);
        d.clear();
        d.addAll(List.of("A", "B"));

        p0 = waiting(go("p0", () -> d.offerFirst("C", 1, TimeUnit.DAYS)));
        p1 = waiting(go("p1", () -> d.offerLast("D", 1, TimeUnit.DAYS)));
        p0.thread.interrupt();
        joined = join(p0);
        boolean removed = d.removeLastOccurrence("B");
        show("removeLastOccurrence makes room", joined + ", " + removed + " " + join(p1) + " " + d);
        p0 = go("p0", () -> {
            d.push("E");
            return "pushed";
        });
        show("push does not wait", join(p0) + " " + d);
        p0 = waiting(go("p0", () -> {
            d.putFirst("E");
            return "added";
        }));
        Iterator<String> it = d.descendingIterator();
        it.next();
        it.remove();
        show("a descending iterator's remove makes room", join(p0) + " " + d);
        p0 = waiting(go("p0", () -> {
            d.putLast("F");
            return "added";
        }));
        taken = d.pop();
        show("pop makes room", taken + " " + join(p0) + " " + d);
        d.clear();

        Task self = go("self", () -> {
            Thread.currentThread().interrupt();
            d.putLast("A");
            return d.takeFirst() + " taken, interrupt " + Thread.interrupted();
        });
        show("an interrupt set before a put and a take that need not wait", join(self));
        self = go("self", () -> {
            Thread.currentThread().interrupt();
            return d.takeLast();
        });
        show("an interrupt set before a take that would wait", join(self));
    }

    static void synchronous(String kind, SynchronousQueue<String> s, boolean ordered) throws Exception {
        System.out.println(kind);
        Task t0 = waiting(go("t0", s::take));
        show("a waiting taker leaves the queue empty", s.size() + " " + s.isEmpty() + " " + s.peek() + " "
                + s.remainingCapacity());
        s.put("A");
        show("put to a waiting taker", join(t0));
        t0 = waiting(go("t0", () -> s.poll(1, TimeUnit.DAYS)));
        boolean offered = s.offer("B");
        show("offer to a waiting taker", offered + " " + join(t0) + " " + s.offer("C"));
        t0 = waiting(go("t0", s::take));
        offered = s.offer("C", 1, TimeUnit.DAYS);
        show("timed offer to a waiting taker", offered + " " + join(t0));
        t0 = waiting(go("t0", s::take));
        s.add("D");
        show("add to a waiting taker", join(t0));

        Task p0 = waiting(go("p0", () -> {
            s.put("E");
            return "added";
        }));
        show("a waiting adder leaves the queue empty", s.size() + " " + s.isEmpty() + " " + s.peek() + " " + s.contains("E")
                + " " + s.iterator().hasNext() + " " + s + " " + s.toArray().length);
        show("take from a waiting adder", s.take() + " " + join(p0));
        p0 = waiting(go("p0", () -> s.offer("F", 1, TimeUnit.DAYS)));
        show("poll from a waiting adder", s.poll() + " " + join(p0) + " " + s.poll());
        p0 = waiting(go("p0", () -> {
            s.put("G");
            return "added";
        }));
        show("timed poll from a waiting adder", s.poll(1, TimeUnit.DAYS) + " " + join(p0));
        p0 = waiting(go("p0", () -> {
            s.put("H");
            return "added";
        }));
        show("remove from a waiting adder", s.remove() + " " + join(p0));
        p0 = waiting(go("p0", () -> {
            s.put("I");
            return "added";
        }));
        s.clear();
        show("clear leaves a waiting adder", s.poll() + " " + join(p0));

        Task none = go("none", () -> s.poll(2, TimeUnit.MILLISECONDS));
        show("a taker whose time runs out", join(none) + " " + s.offer("J"));
        none = go("none", () -> s.offer("J", 2, TimeUnit.MILLISECONDS));
        show("an adder whose time runs out", join(none) + " " + s.poll());

        t0 = waiting(go("t0", s::take));
        Task t1 = waiting(go("t1", s::take));
        t0.thread.interrupt();
        String interrupted = join(t0);
        s.put("K");
        show("an interrupted taker, and one behind it", interrupted + ", " + join(t1) + " " + s.offer("L"));
        p0 = waiting(go("p0", () -> {
            s.put("M");
            return "added";
        }));
        Task p1 = waiting(go("p1", () -> {
            s.put("N");
            return "added";
        }));
        p0.thread.interrupt();
        interrupted = join(p0);
        show("an interrupted adder, and one behind it", interrupted + ", " + s.take() + " " + join(p1) + " " + s.poll());
        Task self = go("self", () -> {
            Thread.currentThread().interrupt();
            return s.take();
        });
        show("an interrupt set before a take", join(self));
        self = go("self", () -> {
            Thread.currentThread().interrupt();
            s.put("O");
            return "added";
        });
        show("an interrupt set before a put", join(self));

        t0 = waiting(go("t0", s::take));
        t1 = waiting(go("t1", s::take));
        Task t2 = waiting(go("t2", s::take));
        s.put("P");
        s.put("Q");
        s.put("R");
        join(t0, t1, t2);
        List<String> got = new ArrayList<>(List.of(t0.result, t1.result, t2.result));
        if (!ordered) {
            Collections.sort(got);
        }
        show("three takers", got);
        p0 = waiting(go("p0", () -> {
            s.put("S");
            return "added";
        }));
        p1 = waiting(go("p1", () -> {
            s.put("T");
            return "added";
        }));
        Task p2 = waiting(go("p2", () -> {
            s.put("U");
            return "added";
        }));
        got = new ArrayList<>(List.of(s.take()));
        List<String> drained = new ArrayList<>();
        int n = s.drainTo(drained, 1);
        int rest = s.drainTo(drained);
        got.addAll(drained);
        if (!ordered) {
            Collections.sort(got);
        }
        show("three adders, one taken and the others drained", got + " " + n + " " + rest + " " + join(p0, p1, p2) + " "
                + s.drainTo(drained));
    }

    /**
     * A producer and a consumer pass {@code count} elements through the queue; the consumer checks
     * that each arrives in its turn. Elements repeat every 128, which is more than any of these
     * queues holds, so an element out of turn cannot pass for the right one.
     */
    static String exchange(BlockingQueue<Integer> q, int count) throws InterruptedException {
        Task producer = go("producer", () -> {
            for (int i = 0; i < count; i++) {
                q.put(i & 127);
            }
            return "put " + count;
        });
        Task consumer = go("consumer", () -> {
            long sum = 0;
            for (int i = 0; i < count; i++) {
                int e = q.take();
                if (e != (i & 127)) {
                    return "element " + i + " is " + e;
                }
                sum += e;
            }
            return "took " + count + " in order, sum " + sum;
        });
        return join(producer, consumer) + ", left " + q.size();
    }

    public static void main(String[] args) throws Exception {
        queue("array queue", () -> new ArrayBlockingQueue<>(2), false);
        queue("fair array queue", () -> new ArrayBlockingQueue<>(2, true), true);
        queue("linked queue", () -> new LinkedBlockingQueue<>(2), false);
        queue("linked deque", () -> new LinkedBlockingDeque<>(2), false);
        System.out.println("callbacks that let other threads run");
        yieldingCallbacks(() -> new ArrayBlockingQueue<>(8));
        yieldingCallbacks(() -> new LinkedBlockingQueue<>(8));
        yieldingCallbacks(() -> new LinkedBlockingDeque<>(8));
        System.out.println("drainTo beside an adder and a taker");
        for (boolean refuse : new boolean[] {false, true}) {
            drainWithWaiters(() -> new ArrayBlockingQueue<>(1), refuse);
            drainWithWaiters(() -> new ArrayBlockingQueue<>(1, true), refuse);
            drainWithWaiters(() -> new LinkedBlockingQueue<>(1), refuse);
            drainWithWaiters(() -> new LinkedBlockingDeque<>(1), refuse);
        }
        deque("deque ends", () -> new LinkedBlockingDeque<>(2));
        synchronous("fair synchronous queue", new SynchronousQueue<>(true), true);
        synchronous("synchronous queue", new SynchronousQueue<>(), false);

        System.out.println("exchange");
        show("array queue", exchange(new ArrayBlockingQueue<>(1), 20000));
        show("fair array queue", exchange(new ArrayBlockingQueue<>(7, true), 20000));
        show("linked queue", exchange(new LinkedBlockingQueue<>(64), 20000));
        show("linked deque", exchange(new LinkedBlockingDeque<>(3), 20000));
        show("synchronous queue", exchange(new SynchronousQueue<>(), 20000));
        show("fair synchronous queue", exchange(new SynchronousQueue<>(true), 20000));
    }
}

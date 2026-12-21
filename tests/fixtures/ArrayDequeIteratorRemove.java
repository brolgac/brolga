import java.util.*;
import java.util.function.Supplier;

/**
 * ArrayDeque iterator removal: forward and descending, at every position, on deques filled from
 * the tail, from the head, from both ends and by copying. Each walk continues after the removal
 * and prints every element it yields, then the deque.
 */
public class ArrayDequeIteratorRemove {
    static final int N = 7;

    static ArrayDeque<Integer> tailOnly() {
        ArrayDeque<Integer> d = new ArrayDeque<>();
        for (int i = 1; i <= N; i++) {
            d.addLast(i);
        }
        return d;
    }

    static ArrayDeque<Integer> headOnly() {
        ArrayDeque<Integer> d = new ArrayDeque<>();
        for (int i = N; i >= 1; i--) {
            d.addFirst(i);
        }
        return d;
    }

    /** Four elements added at the tail, then three at the head. */
    static ArrayDeque<Integer> bothEnds() {
        ArrayDeque<Integer> d = new ArrayDeque<>();
        for (int i = 4; i <= N; i++) {
            d.addLast(i);
        }
        for (int i = 3; i >= 1; i--) {
            d.addFirst(i);
        }
        return d;
    }

    static ArrayDeque<Integer> copied() {
        return new ArrayDeque<>(List.of(1, 2, 3, 4, 5, 6, 7));
    }

    static final String[] NAMES = {"tailOnly", "headOnly", "bothEnds", "copied"};

    static ArrayDeque<Integer> make(int layout) {
        switch (layout) {
            case 0: return tailOnly();
            case 1: return headOnly();
            case 2: return bothEnds();
            default: return copied();
        }
    }

    static Iterator<Integer> iter(ArrayDeque<Integer> d, boolean descending) {
        return descending ? d.descendingIterator() : d.iterator();
    }

    static String dir(boolean descending) {
        return descending ? "desc" : "asc";
    }

    /** Walks `d`, removing each element whose position is in `at`, and prints what it saw. */
    static void walk(String label, ArrayDeque<Integer> d, boolean descending, Set<Integer> at) {
        StringBuilder sb = new StringBuilder(label).append(':');
        Iterator<Integer> it = iter(d, descending);
        int i = 0;
        while (it.hasNext()) {
            Integer x = it.next();
            sb.append(' ').append(x);
            if (at.contains(i)) {
                it.remove();
                sb.append('x');
            }
            i++;
        }
        sb.append(" -> ").append(d).append(" size ").append(d.size());
        sb.append(" first ").append(d.peekFirst()).append(" last ").append(d.peekLast());
        System.out.println(sb);
    }

    static void each(String what, Supplier<String> body) {
        try {
            System.out.println(what + ": " + body.get());
        } catch (RuntimeException e) {
            System.out.println(what + ": " + e.getClass().getSimpleName());
        }
    }

    public static void main(String[] args) {
        for (int layout = 0; layout < NAMES.length; layout++) {
            for (boolean descending : new boolean[] {false, true}) {
                String base = NAMES[layout] + " " + dir(descending);
                for (int at = 0; at < N; at++) {
                    walk(base + " remove " + at, make(layout), descending, Set.of(at));
                }
                walk(base + " remove 1,4,5", make(layout), descending, Set.of(1, 4, 5));
                walk(base + " remove even", make(layout), descending, Set.of(0, 2, 4, 6));
                walk(base + " remove all", make(layout), descending, Set.of(0, 1, 2, 3, 4, 5, 6));

                ArrayDeque<Integer> d = make(layout);
                walk(base + " remove 5 then walk", d, descending, Set.of(5));
                d.addFirst(10);
                d.addLast(20);
                walk(base + " after adding at both ends", d, descending, Set.of());
            }
        }

        for (int layout = 0; layout < NAMES.length; layout++) {
            String name = NAMES[layout];
            final int l = layout;
            each(name + " removeIf odd", () -> {
                ArrayDeque<Integer> d = make(l);
                List<Integer> seen = new ArrayList<>();
                boolean changed = d.removeIf(x -> {
                    seen.add(x);
                    return x % 2 == 1;
                });
                return changed + " seen " + seen + " -> " + d;
            });
            each(name + " removeIf 5,6,7", () -> {
                ArrayDeque<Integer> d = make(l);
                List<Integer> seen = new ArrayList<>();
                boolean changed = d.removeIf(x -> {
                    seen.add(x);
                    return x >= 5;
                });
                return changed + " seen " + seen + " -> " + d;
            });
            each(name + " removeAll 2,5,6", () -> {
                ArrayDeque<Integer> d = make(l);
                return d.removeAll(List.of(2, 5, 6)) + " -> " + d;
            });
            each(name + " retainAll 1,3,7", () -> {
                ArrayDeque<Integer> d = make(l);
                return d.retainAll(List.of(1, 3, 7)) + " -> " + d;
            });
            each(name + " remove(Object) 6", () -> {
                ArrayDeque<Integer> d = make(l);
                return d.remove((Object) 6) + " -> " + d;
            });
            each(name + " removeFirstOccurrence 5", () -> {
                ArrayDeque<Integer> d = make(l);
                return d.removeFirstOccurrence(5) + " -> " + d;
            });
            each(name + " removeLastOccurrence 2", () -> {
                ArrayDeque<Integer> d = make(l);
                return d.removeLastOccurrence(2) + " -> " + d;
            });
        }

        each("remove twice", () -> {
            ArrayDeque<Integer> d = tailOnly();
            Iterator<Integer> it = d.iterator();
            it.next();
            it.remove();
            it.remove();
            return "no exception";
        });
        each("remove before next", () -> {
            Iterator<Integer> it = tailOnly().descendingIterator();
            it.remove();
            return "no exception";
        });
    }
}

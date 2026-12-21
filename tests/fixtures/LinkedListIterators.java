import java.util.*;

/** LinkedList's iterators detect modification on remove, and clone keeps the receiver's class. */
public class LinkedListIterators {
    static final class Named<E> extends LinkedList<E> {
        String name = "first";
    }

    static void run(String label, Runnable r) {
        try {
            r.run();
            System.out.println(label + ": ok");
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e.getClass().getSimpleName());
        }
    }

    static LinkedList<Integer> list() {
        return new LinkedList<>(List.of(1, 2, 3, 4));
    }

    public static void main(String[] args) {
        run("remove after list add", () -> {
            LinkedList<Integer> l = list();
            Iterator<Integer> it = l.iterator();
            it.next();
            l.add(5);
            it.remove();
        });
        run("remove after another iterator removed", () -> {
            LinkedList<Integer> l = list();
            Iterator<Integer> a = l.iterator();
            Iterator<Integer> b = l.iterator();
            a.next();
            b.next();
            a.remove();
            b.remove();
        });
        run("listIterator remove after previous and list removeLast", () -> {
            LinkedList<Integer> l = list();
            ListIterator<Integer> it = l.listIterator(2);
            it.previous();
            l.removeLast();
            it.remove();
        });
        run("listIterator set after list add", () -> {
            LinkedList<Integer> l = list();
            ListIterator<Integer> it = l.listIterator();
            it.next();
            l.addFirst(0);
            it.set(9);
        });
        run("listIterator add after list clear", () -> {
            LinkedList<Integer> l = list();
            ListIterator<Integer> it = l.listIterator();
            l.clear();
            it.add(9);
        });
        run("descending remove after list add", () -> {
            LinkedList<Integer> l = list();
            Iterator<Integer> it = l.descendingIterator();
            it.next();
            l.add(5);
            it.remove();
        });
        run("descending remove before next", () -> list().descendingIterator().remove());
        run("descending remove twice", () -> {
            Iterator<Integer> it = list().descendingIterator();
            it.next();
            it.remove();
            it.remove();
        });
        run("remove before next", () -> list().iterator().remove());
        run("remove after add", () -> {
            ListIterator<Integer> it = list().listIterator();
            it.next();
            it.add(7);
            it.remove();
        });
        run("own removes keep working", () -> {
            LinkedList<Integer> l = list();
            ListIterator<Integer> it = l.listIterator();
            while (it.hasNext()) {
                if (it.next() % 2 == 0) {
                    it.remove();
                }
            }
            it.add(9);
            while (it.hasPrevious()) {
                if (it.previous() == 3) {
                    it.remove();
                }
            }
            Iterator<Integer> d = l.descendingIterator();
            d.next();
            d.remove();
            System.out.print(l + " ");
        });
        run("removeIf inside forEach", () -> {
            LinkedList<Integer> l = list();
            l.forEach(x -> l.remove(x));
        });

        Named<String> n = new Named<>();
        n.add("a");
        n.add("b");
        n.name = "second";
        Object c = n.clone();
        System.out.println("subclass clone: " + c.getClass().getSimpleName() + " " + c + " " + ((Named<?>) c).name);
        n.add("c");
        ((Named<String>) c).add("z");
        System.out.println("independent: " + n + " " + c + " sizes " + n.size() + " " + ((Named<?>) c).size());
        LinkedList<Integer> plain = list();
        @SuppressWarnings("unchecked")
        LinkedList<Integer> copy = (LinkedList<Integer>) plain.clone();
        plain.removeFirst();
        copy.addFirst(0);
        System.out.println("plain clone: " + copy.getClass().getSimpleName() + " " + plain + " " + copy + " " + copy.getLast() + " " + copy.descendingIterator().next());
        System.out.println("empty clone: " + new LinkedList<String>().clone());

        LinkedList<String> abc = new LinkedList<>(List.of("a", "b", "c", "b"));
        System.out.println("reversed indexOf: " + abc.reversed().indexOf("b") + " " + abc.reversed().lastIndexOf("b")
                + " " + abc.reversed().indexOf("z") + " " + abc.reversed().lastIndexOf("z")
                + " " + abc.reversed().indexOf(null) + " " + new LinkedList<>().reversed().indexOf("z"));
        ListIterator<String> adding = new LinkedList<String>().listIterator();
        adding.add("x");
        System.out.println("index after add: " + adding.nextIndex() + " " + adding.previousIndex() + " " + adding.previous()
                + " " + adding.previousIndex());
        run("remove after set", () -> {
            ListIterator<Integer> it = list().listIterator();
            it.next();
            it.set(9);
            it.remove();
        });
        run("set twice", () -> {
            ListIterator<Integer> it = list().listIterator();
            it.next();
            it.set(9);
            it.set(8);
        });

        walks("LinkedList", () -> new LinkedList<>(List.of(1, 2, 3)));
        walks("ArrayList", () -> new ArrayList<>(List.of(1, 2, 3)));
        walks("Vector", () -> new Vector<>(List.of(1, 2, 3)));
        walks("subList", () -> new ArrayList<>(List.of(0, 1, 2, 3, 4)).subList(1, 4));
        walks("LinkedList subList", () -> new LinkedList<>(List.of(0, 1, 2, 3, 4)).subList(1, 4));
        walks("reversed LinkedList", () -> new LinkedList<>(List.of(3, 2, 1)).reversed());
        walks("reversed ArrayList", () -> new ArrayList<>(List.of(3, 2, 1)).reversed());
        walks("checkedList", () -> Collections.checkedList(new ArrayList<>(List.of(1, 2, 3)), Integer.class));

        reversedDeque("LinkedList", () -> new LinkedList<>(List.of(1, 2, 3, 2)));
        reversedDeque("ArrayDeque", () -> new ArrayDeque<>(List.of(1, 2, 3, 2)));
        reversedList("LinkedList", () -> new LinkedList<>(List.of(1, 2, 3, 2)));
        reversedList("ArrayList", () -> new ArrayList<>(List.of(1, 2, 3, 2)));
        reversedList("empty LinkedList", LinkedList::new);
        reversedList("empty ArrayList", ArrayList::new);
    }

    /** Applies one operation to a reversed view of a fresh collection and prints the result, view and base. */
    static <C> void apply(String label, C base, Object view, java.util.function.Supplier<Object> op) {
        String result;
        try {
            result = String.valueOf(op.get());
        } catch (RuntimeException e) {
            result = e.getClass().getSimpleName();
        }
        System.out.println(label + ": " + result + " view " + view + " base " + base);
    }

    static <C extends Deque<Integer>> void reversedDeque(String name, java.util.function.Supplier<C> make) {
        List<java.util.function.Function<Deque<Integer>, Object>> ops = List.of(
                v -> v.add(9), v -> v.offer(9), v -> v.offerFirst(9), v -> v.offerLast(9),
                v -> { v.addFirst(9); return ""; }, v -> { v.addLast(9); return ""; }, v -> { v.push(9); return ""; },
                v -> v.remove(), v -> v.poll(), v -> v.pop(), v -> v.element(), v -> v.peek(),
                v -> v.pollFirst(), v -> v.pollLast(), v -> v.peekFirst(), v -> v.peekLast(),
                v -> v.removeFirst(), v -> v.removeLast(), v -> v.getFirst(), v -> v.getLast(),
                v -> v.remove((Object) 2), v -> v.removeFirstOccurrence(2), v -> v.removeLastOccurrence(2),
                v -> v.contains(3), v -> v.containsAll(List.of(1, 3)), v -> v.addAll(List.of(7, 8)), v -> {
                    StringBuilder s = new StringBuilder();
                    v.descendingIterator().forEachRemaining(s::append);
                    return s;
                });
        for (int i = 0; i < ops.size(); i++) {
            C base = make.get();
            @SuppressWarnings("unchecked")
            Deque<Integer> view = (Deque<Integer>) base.reversed();
            var op = ops.get(i);
            apply("reversed deque " + name + " " + i, base, view, () -> op.apply(view));
        }
    }

    static void reversedList(String name, java.util.function.Supplier<List<Integer>> make) {
        List<java.util.function.Function<List<Integer>, Object>> ops = List.of(
                v -> v.add(9), v -> { v.add(1, 9); return ""; }, v -> v.addAll(List.of(7, 8)),
                v -> v.addAll(1, List.of(7, 8)), v -> v.indexOf(2), v -> v.lastIndexOf(2), v -> v.indexOf(5),
                v -> v.lastIndexOf(5), v -> v.get(0), v -> v.set(0, 9), v -> v.remove(0), v -> v.remove((Object) 2),
                v -> v.getFirst(), v -> v.getLast(), v -> v.removeFirst(), v -> v.removeLast(),
                v -> { v.addFirst(9); return ""; }, v -> { v.addLast(9); return ""; },
                v -> {
                    StringBuilder s = new StringBuilder();
                    v.removeIf(x -> {
                        s.append(x);
                        return x == 3;
                    });
                    return s;
                },
                v -> {
                    StringBuilder s = new StringBuilder();
                    v.replaceAll(x -> {
                        s.append(x);
                        return x * 10;
                    });
                    return s;
                },
                v -> {
                    StringBuilder s = new StringBuilder();
                    v.forEach(s::append);
                    return s.append(' ').append(v.stream().map(String::valueOf).reduce("", String::concat))
                            .append(' ').append(Arrays.toString(v.toArray())).append(v.hashCode());
                },
                v -> { v.sort(null); return ""; }, v -> v.subList(0, v.size() / 2), v -> v.reversed(),
                v -> v.removeAll(List.of(2)), v -> v.retainAll(List.of(2)), v -> { v.clear(); return ""; },
                v -> {
                    if (!(v instanceof LinkedList<Integer> l)) {
                        return "no clone";
                    }
                    @SuppressWarnings("unchecked")
                    LinkedList<Integer> copy = (LinkedList<Integer>) l.clone();
                    copy.add(5);
                    copy.addFirst(6);
                    return copy;
                });
        for (int i = 0; i < ops.size(); i++) {
            List<Integer> base = make.get();
            List<Integer> view = base.reversed();
            var op = ops.get(i);
            apply("reversed list " + name + " " + i, base, view, () -> op.apply(view));
        }
    }

    /** Seeded walks of one list iterator, with every result and exception folded into one line. */
    static void walks(String label, java.util.function.Supplier<List<Integer>> make) {
        Random r = new Random(11);
        long hash = 0;
        String first = "";
        for (int round = 0; round < 60; round++) {
            List<Integer> l = make.get();
            ListIterator<Integer> it = l.listIterator(r.nextInt(l.size() + 1));
            StringBuilder trace = new StringBuilder();
            for (int step = 0; step < 14; step++) {
                int op = r.nextInt(8);
                try {
                    Object got = switch (op) {
                        case 0 -> it.next();
                        case 1 -> it.previous();
                        case 2 -> {
                            it.remove();
                            yield "r";
                        }
                        case 3 -> {
                            it.set(step);
                            yield "s";
                        }
                        case 4 -> {
                            it.add(step + 100);
                            yield "a";
                        }
                        case 5 -> it.hasNext();
                        case 6 -> it.hasPrevious();
                        default -> it.nextIndex() + "/" + it.previousIndex();
                    };
                    trace.append(got);
                } catch (RuntimeException e) {
                    trace.append(e.getClass().getSimpleName().charAt(0));
                }
                trace.append(':').append(it.nextIndex()).append(' ');
            }
            trace.append(l);
            hash = hash * 31 + trace.toString().hashCode();
            if (round == 0) {
                first = trace.toString();
            }
        }
        System.out.println("walk " + label + " " + hash + " | " + first);
    }
}

import java.util.*;
import java.util.function.*;

/** Collections' synchronized wrappers and its reversed orderings. */
public class CollectionWrappers {
    static void show(String label, Supplier<Object> call) {
        try {
            System.out.println(label + ": " + call.get());
        } catch (NullPointerException e) {
            System.out.println(label + ": NPE");
        } catch (UnsupportedOperationException e) {
            System.out.println(label + ": UOE");
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e.getClass().getSimpleName());
        }
    }

    static List<Integer> numbers() {
        return new ArrayList<>(List.of(3, 1, 2));
    }

    static void synchronizedWrappers() {
        List<Integer> backing = numbers();
        Collection<Integer> c = Collections.synchronizedCollection(backing);
        show("collection identity", () -> (Object) c != backing);
        show("collection equals", () -> c.equals(backing) + " " + c.equals(numbers()) + " " + c.equals(c)
                + " " + (c.hashCode() == backing.hashCode()));
        show("collection reads through", () -> {
            backing.add(4);
            return c + " " + c.size() + " " + c.contains(4) + " " + c.containsAll(List.of(1, 4)) + " " + c.isEmpty();
        });
        show("collection writes through", () -> {
            c.add(5);
            c.remove(3);
            c.addAll(List.of(6, 7));
            c.removeAll(List.of(7));
            c.retainAll(List.of(1, 2, 4, 5, 6));
            c.removeIf(x -> x == 6);
            StringBuilder s = new StringBuilder();
            c.forEach(s::append);
            for (Iterator<Integer> it = c.iterator(); it.hasNext(); ) {
                if (it.next() == 5) {
                    it.remove();
                }
            }
            return s + " " + backing + " " + c.stream().mapToInt(x -> x).sum() + " " + c.toArray().length
                    + " " + c.toArray(new Integer[0])[0];
        });

        List<Integer> under = numbers();
        List<Integer> l = Collections.synchronizedList(under);
        show("list equals", () -> l.equals(under) + " " + l.equals(numbers()) + " " + (l.hashCode() == under.hashCode()));
        show("list operations", () -> {
            l.add(0, 9);
            l.addAll(1, List.of(8, 7));
            l.set(2, 6);
            l.remove(0);
            l.replaceAll(x -> x * 10);
            l.sort(null);
            ListIterator<Integer> it = l.listIterator(1);
            it.next();
            it.set(0);
            return under + " " + l.get(0) + " " + l.indexOf(30) + " " + l.lastIndexOf(0) + " " + l.subList(1, 3) + " " + l;
        });
        show("list sublist writes through", () -> {
            l.subList(0, 2).clear();
            return under;
        });

        Set<Integer> hs = new LinkedHashSet<>(numbers());
        Set<Integer> s = Collections.synchronizedSet(hs);
        show("set equals", () -> s.equals(hs) + " " + s.equals(Set.of(1, 2, 3)) + " " + (s.hashCode() == hs.hashCode())
                + " " + s.add(1) + " " + s.add(4) + " " + s + " " + (s instanceof Set));

        Map<String, Integer> lm = new LinkedHashMap<>();
        Map<String, Integer> m = Collections.synchronizedMap(lm);
        show("map operations", () -> {
            m.put("a", 1);
            m.putAll(Map.of("b", 2));
            m.putIfAbsent("c", 3);
            m.computeIfAbsent("d", k -> 4);
            m.computeIfPresent("a", (k, v) -> v + 10);
            m.compute("b", (k, v) -> v + 10);
            m.merge("c", 5, Integer::sum);
            m.replace("d", 40);
            m.replace("d", 40, 41);
            m.remove("nothing");
            m.remove("a", 0);
            StringBuilder seen = new StringBuilder();
            m.forEach((k, v) -> seen.append(k).append(v));
            return seen + " " + lm + " " + m.get("a") + " " + m.getOrDefault("z", 26) + " " + m.size() + " "
                    + m.containsKey("a") + " " + m.containsValue(41);
        });
        show("map views write through", () -> {
            m.keySet().remove("a");
            m.values().remove(12);
            for (Map.Entry<String, Integer> e : m.entrySet()) {
                e.setValue(e.getValue() + 1);
            }
            m.replaceAll((k, v) -> v * 2);
            return lm + " " + m.keySet() + " " + m.values() + " " + m.entrySet();
        });
        show("map equals", () -> m.equals(lm) + " " + m.equals(new HashMap<>(lm)) + " " + (m.hashCode() == lm.hashCode())
                + " " + (m == lm));
        show("null list", () -> Collections.synchronizedList(null));
        show("null set", () -> Collections.synchronizedSet(null));
        show("null map", () -> Collections.synchronizedMap(null));
        show("null collection", () -> Collections.synchronizedCollection(null));
    }

    static void unmodifiable() {
        List<Integer> backing = numbers();
        List<Integer> l = Collections.unmodifiableList(backing);
        show("unmodifiable list add", () -> l.add(1));
        show("unmodifiable list set", () -> l.set(0, 1));
        show("unmodifiable list remove(int)", () -> l.remove(0));
        show("unmodifiable list remove absent", () -> l.remove(Integer.valueOf(99)));
        show("unmodifiable list removeAll none", () -> l.removeAll(List.of(99)));
        show("unmodifiable list retainAll all", () -> l.retainAll(numbers()));
        show("unmodifiable list addAll nothing", () -> l.addAll(List.of()));
        show("unmodifiable list iterator remove", () -> {
            Iterator<Integer> it = l.iterator();
            it.next();
            it.remove();
            return "removed";
        });
        show("unmodifiable list subList set", () -> l.subList(0, 2).set(0, 1));
        show("unmodifiable list equals", () -> l.equals(backing) + " " + (l.hashCode() == backing.hashCode()) + " " + l);
        List<Integer> none = Collections.unmodifiableList(new ArrayList<>());
        show("empty unmodifiable clear", () -> {
            none.clear();
            return "cleared";
        });
        show("empty unmodifiable removeIf", () -> none.removeIf(x -> true));
        show("empty unmodifiable removeAll", () -> none.removeAll(List.of()));
        show("empty unmodifiable retainAll", () -> none.retainAll(List.of()));
        show("empty unmodifiable addAll at", () -> none.addAll(0, List.of()));
        show("empty unmodifiable removeFirst", () -> none.removeFirst());
        show("empty unmodifiable removeLast", () -> none.removeLast());
        show("empty unmodifiable reversed removeFirst", () -> none.reversed().removeFirst());
        show("empty unmodifiable subList removeAll", () -> none.subList(0, 0).removeAll(List.of()));
        show("unmodifiable subList", () -> l.subList(1, 3) + " " + (l.subList(1, 3) instanceof RandomAccess));
        show("unmodifiable linked subList", () -> Collections.unmodifiableList(new LinkedList<>(numbers())).subList(1, 3)
                instanceof RandomAccess);
        show("unmodifiable reversed", () -> l.reversed() + " " + (l.reversed() instanceof RandomAccess));
        show("unmodifiable null", () -> Collections.unmodifiableList(null));
    }

    static String outcome(Supplier<Object> call) {
        try {
            return String.valueOf(call.get());
        } catch (NullPointerException e) {
            return "NPE";
        } catch (UnsupportedOperationException e) {
            return "UOE";
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    static Object done(Runnable r) {
        r.run();
        return "ok";
    }

    /** Calls that would change nothing: some immutable classes accept them and others refuse. */
    static void idle(String label, Collection<Integer> c) {
        System.out.println("idle " + label
                + " remove " + outcome(() -> c.remove(99))
                + " removeAll " + outcome(() -> c.removeAll(List.of(99)))
                + " retainAll " + outcome(() -> c.retainAll(c.isEmpty() ? List.of() : List.of(1, 2)))
                + " removeIf " + outcome(() -> c.removeIf(x -> false))
                + " removeIf(null) " + outcome(() -> c.removeIf(null))
                + " addAll " + outcome(() -> c.addAll(List.of()))
                + " clear " + outcome(() -> done(c::clear)));
        if (c instanceof List<Integer> l) {
            System.out.println("idle " + label
                    + " sort " + outcome(() -> done(() -> l.sort(null)))
                    + " replaceAll " + outcome(() -> done(() -> l.replaceAll(x -> x)))
                    + " replaceAll(null) " + outcome(() -> done(() -> l.replaceAll(null)))
                    + " addAll(0) " + outcome(() -> l.addAll(0, List.of()))
                    + " removeFirst " + outcome(l::removeFirst));
        }
    }

    static void idle(String label, Map<Integer, Integer> m) {
        System.out.println("idle " + label
                + " remove " + outcome(() -> m.remove(99))
                + " remove(k,v) " + outcome(() -> m.remove(99, 1))
                + " putIfAbsent " + outcome(() -> m.putIfAbsent(1, 5))
                + " putAll " + outcome(() -> done(() -> m.putAll(Map.of())))
                + " replace " + outcome(() -> m.replace(99, 1))
                + " replace(3) " + outcome(() -> m.replace(99, 1, 2))
                + " replaceAll " + outcome(() -> done(() -> m.replaceAll((k, v) -> v)))
                + " computeIfAbsent " + outcome(() -> m.computeIfAbsent(1, k -> 5))
                + " computeIfPresent " + outcome(() -> m.computeIfPresent(99, (k, v) -> v))
                + " compute " + outcome(() -> m.compute(99, (k, v) -> null))
                + " clear " + outcome(() -> done(m::clear)));
        System.out.println("idle " + label
                + " keys remove " + outcome(() -> m.keySet().remove(99))
                + " values remove " + outcome(() -> m.values().remove(99))
                + " entries removeIf " + outcome(() -> m.entrySet().removeIf(e -> false))
                + " get(null) " + outcome(() -> m.get(null))
                + " containsValue(null) " + outcome(() -> m.containsValue(null))
                + " keys contains(null) " + outcome(() -> m.keySet().contains(null)));
    }

    static void immutables() {
        idle("emptyList", Collections.emptyList());
        idle("emptySet", Collections.emptySet());
        idle("singletonList", Collections.singletonList(1));
        idle("singleton", Collections.singleton(1));
        idle("List.of()", List.of());
        idle("List.of(1)", List.of(1));
        idle("Set.of()", Set.of());
        idle("Set.of(1)", Set.of(1));
        idle("Set.of(1, 2)", Set.of(1, 2));
        idle("emptyMap", Collections.emptyMap());
        idle("singletonMap", Collections.singletonMap(1, 1));
        idle("Map.of()", Map.of());
        idle("Map.of(1, 1)", Map.of(1, 1));
    }

    static void orderings() {
        Comparator<Integer> extreme = (a, b) -> a < b ? Integer.MIN_VALUE : a > b ? 1 : 0;
        Comparator<Integer> r = Collections.reverseOrder(extreme);
        show("reverseOrder extreme", () -> Integer.signum(r.compare(1, 2)) + " " + Integer.signum(r.compare(2, 1)) + " " + r.compare(3, 3));
        show("reverseOrder extreme sort", () -> {
            List<Integer> l = numbers();
            l.sort(r);
            return l;
        });
        show("reversed extreme", () -> Integer.signum(extreme.reversed().compare(1, 2)));
        show("reverseOrder of reverseOrder", () -> Collections.reverseOrder(r).compare(1, 2) < 0);
        show("reverseOrder null", () -> Collections.reverseOrder((Comparator<Integer>) null).compare(1, 2));
    }

    public static void main(String[] args) {
        synchronizedWrappers();
        unmodifiable();
        immutables();
        orderings();
    }
}

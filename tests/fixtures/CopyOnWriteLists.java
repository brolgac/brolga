import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.RandomAccess;
import java.util.Spliterator;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * CopyOnWriteArrayList on one thread: every public method of the list, of its sublists and of its
 * reversed views, the documented exceptions, iterators and spliterators that keep the elements
 * they were made with, and a sublist's ConcurrentModificationException once the list changed
 * behind it. An exception prints as its class.
 */
public class CopyOnWriteLists {
    static CopyOnWriteArrayList<Object> list;

    static void show(String label, Supplier<Object> step) {
        String outcome;
        try {
            Object result = step.get();
            outcome = result instanceof Object[] array ? Arrays.toString(array) : String.valueOf(result);
        } catch (RuntimeException e) {
            outcome = e.getClass().getName();
        }
        System.out.println(label + ": " + outcome + " " + list);
    }

    static void fresh(int count) {
        list = new CopyOnWriteArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add("e" + i);
        }
    }

    static final String[] CALLS = {
        "size", "isEmpty", "get", "iterator", "listIterator", "listIterator(1)", "toArray", "toArray(T[])",
        "toArray(IntFunction)", "contains", "indexOf", "lastIndexOf", "containsAll", "equals", "hashCode",
        "toString", "forEach", "spliterator", "stream", "parallelStream", "subList", "reversed", "add",
        "add(0)", "addAll", "addAll(1)", "set", "remove(0)", "remove(Object)", "removeAll", "retainAll",
        "removeIf", "replaceAll", "sort", "clear", "getFirst", "getLast", "addFirst", "addLast", "removeFirst",
        "removeLast", "removeAll(none)", "removeIf(none)",
    };

    static Object call(String name, List<Object> v) {
        switch (name) {
            case "size": return v.size();
            case "isEmpty": return v.isEmpty();
            case "get": return v.get(0);
            case "iterator": return v.iterator().next();
            case "listIterator": return v.listIterator().next();
            case "listIterator(1)": return v.listIterator(1).next();
            case "toArray": return v.toArray();
            case "toArray(T[])": return v.toArray(new Object[0]);
            case "toArray(IntFunction)": return v.toArray(Object[]::new);
            case "contains": return v.contains("e2");
            case "indexOf": return v.indexOf("e2");
            case "lastIndexOf": return v.lastIndexOf("e2");
            case "containsAll": return v.containsAll(List.of("e2"));
            case "equals": return v.equals(List.of("e1", "e2", "e3")) + " " + v.equals(List.of("e3", "e2", "e1"));
            case "hashCode": return v.hashCode() == new ArrayList<>(v).hashCode();
            case "toString": return v.toString();
            case "forEach": {
                StringBuilder seen = new StringBuilder();
                v.forEach(seen::append);
                return seen;
            }
            case "spliterator": {
                StringBuilder seen = new StringBuilder();
                Spliterator<Object> s = v.spliterator();
                seen.append(s.characteristics()).append(' ').append(s.estimateSize()).append(' ');
                s.forEachRemaining(seen::append);
                return seen;
            }
            case "stream": return v.stream().toList();
            case "parallelStream": return v.parallelStream().toList();
            case "subList": return v.subList(1, 2);
            case "reversed": return v.reversed();
            case "add": return v.add("x") + " " + v;
            case "add(0)": v.add(0, "x"); return v;
            case "addAll": return v.addAll(List.of("x", "y")) + " " + v;
            case "addAll(1)": return v.addAll(1, List.of("x", "y")) + " " + v;
            case "set": return v.set(0, "x") + " " + v;
            case "remove(0)": return v.remove(0) + " " + v;
            case "remove(Object)": return v.remove("e2") + " " + v.remove("none") + " " + v;
            case "removeAll": return v.removeAll(List.of("e2", "none")) + " " + v;
            case "retainAll": return v.retainAll(List.of("e2", "e4")) + " " + v;
            case "removeIf": return v.removeIf(e -> e.equals("e2")) + " " + v;
            case "replaceAll": v.replaceAll(e -> e + "!"); return v;
            case "sort": v.sort((a, b) -> b.toString().compareTo(a.toString())); return v;
            case "clear": v.clear(); return v + " " + v.size();
            case "getFirst": return v.getFirst();
            case "getLast": return v.getLast();
            case "addFirst": v.addFirst("x"); return v;
            case "addLast": v.addLast("x"); return v;
            case "removeFirst": return v.removeFirst() + " " + v;
            case "removeLast": return v.removeLast() + " " + v;
            case "removeAll(none)": return v.removeAll(List.of());
            case "removeIf(none)": return v.removeIf(e -> false);
            default: throw new AssertionError(name);
        }
    }

    /** Every call on a view of a fresh list of six, after the change if there is one. */
    static void views(String label, Supplier<List<Object>> view, Consumer<List<Object>> change) {
        System.out.println("== " + label);
        for (String name : CALLS) {
            fresh(6);
            List<Object> v = view.get();
            if (change != null) {
                change.accept(v);
            }
            show(name, () -> call(name, v));
        }
    }

    public static void main(String[] args) {
        views("list", () -> list, null);
        views("sublist", () -> list.subList(1, 4), null);
        views("reversed", () -> list.reversed(), null);
        views("reversed sublist", () -> list.subList(1, 4).reversed(), null);
        views("sublist of reversed", () -> list.reversed().subList(1, 4), null);
        views("sublist of sublist", () -> list.subList(1, 5).subList(1, 3), null);
        views("reversed twice", () -> list.reversed().reversed(), null);
        views("sublist reversed twice", () -> list.subList(1, 4).reversed().reversed(), null);
        views("sublist after the list grew", () -> list.subList(1, 4), v -> list.add("z"));
        views("sublist after another sublist changed", () -> list.subList(1, 4), v -> list.subList(0, 2).add("z"));
        views("sublist after its own sublist changed", () -> list.subList(1, 5), v -> v.subList(1, 2).add("z"));
        views("sublist after the list was sorted", () -> list.subList(1, 4), v -> list.sort(null));
        views("sublist after changes that change nothing", () -> list.subList(1, 4), v -> {
            list.set(0, list.get(0));
            list.removeIf(e -> false);
            list.removeAll(List.of("none"));
            list.retainAll(list);
            list.addAll(List.of());
            list.addAllAbsent(List.of("e0"));
            list.addIfAbsent("e1");
            list.remove("none");
        });
        views("reversed after the list grew", () -> list.reversed(), v -> list.add("z"));
        views("reversed sublist after the list grew", () -> list.subList(1, 4).reversed(), v -> list.add("z"));
        views("sublist of reversed after the list grew", () -> list.reversed().subList(1, 4), v -> list.add("z"));
        nesting();
        bounds();
        ends();
        iterators();
        spliterators();
        construction();
        arrays();
        searches();
        equality();
        absent();
    }

    static void nesting() {
        System.out.println("== nesting");
        fresh(6);
        List<Object> outer = list.subList(1, 5);
        List<Object> inner = outer.subList(1, 3);
        inner.add("q");
        show("inner after its own add", () -> inner + " " + inner.size());
        show("outer after the inner add", outer::size);
        fresh(6);
        List<Object> outer2 = list.subList(1, 5);
        List<Object> inner2 = outer2.subList(1, 3);
        outer2.add("q");
        show("outer after its own add", () -> outer2 + " " + outer2.size());
        show("inner after the outer add", inner2::size);
        fresh(6);
        List<Object> reversed = list.reversed();
        show("reversed twice is the list", () -> reversed.reversed() == list);
        show("views are random access", () -> (list.subList(0, 1) instanceof RandomAccess) + " "
                + (reversed instanceof RandomAccess) + " " + (reversed.subList(0, 1) instanceof RandomAccess));
        twoDirections("sublist", list.subList(0, 3));
        twoDirections("sublist of sublist", list.subList(0, 5).subList(1, 4));
        twoDirections("sublist of reversed", list.reversed().subList(1, 4));
        twoDirections("sublist of reversed sublist", list.subList(1, 5).reversed().subList(0, 3));
        fresh(6);
        List<Object> sub = list.subList(0, 3);
        List<Object> subReversed = sub.reversed();
        show("reversing a sublist twice gives it back", () -> (subReversed.reversed() == sub) + " "
                + (sub.subList(0, 2).reversed().reversed().reversed().reversed().size()));
        List<Object> inside = subReversed.subList(0, 2);
        List<Object> insideReversed = inside.reversed();
        insideReversed.add("x");
        show("a sublist of a reversed sublist in both directions", () -> inside + " " + insideReversed);
        fresh(6);
        List<Object> reversedAgain = list.reversed();
        List<Object> through = reversedAgain.subList(1, 4).reversed();
        through.add("x");
        through.removeFirst();
        show("a view of a view of a view writes through", () -> through + " " + through.reversed());
    }

    /** Changes through a view and through its reversed view, each read back through the other. */
    static void twoDirections(String label, List<Object> view) {
        List<Object> other = view.reversed();
        other.add("x");
        show(label + " after its reversed view added", () -> view + " " + view.size());
        view.add("y");
        show(label + " reversed after it added", () -> other + " " + other.size());
        other.removeFirst();
        view.set(0, "s");
        show(label + " after a removal and a set", () -> view + " " + other);
        other.sort((a, b) -> a.toString().compareTo(b.toString()));
        show(label + " after its reversed view sorted", () -> view + " " + other);
        view.replaceAll(e -> e + "!");
        other.removeIf(e -> e.equals("x!"));
        other.addAll(1, List.of("p", "q"));
        show(label + " after bulk changes from both", () -> view + " " + other + " " + view.equals(other.reversed()));
        other.clear();
        show(label + " after its reversed view cleared", () -> view + " " + view.isEmpty() + " " + other.isEmpty());
        fresh(6);
    }

    static void bounds() {
        System.out.println("== bounds");
        fresh(6);
        for (int[] range : new int[][] {{-1, 2}, {0, 7}, {3, 2}, {6, 6}, {0, 0}, {7, 7}, {0, 6}}) {
            show("subList" + Arrays.toString(range), () -> list.subList(range[0], range[1]));
        }
        List<Object> sub = list.subList(1, 4);
        List<Object> reversed = list.reversed();
        List<Object> reversedSub = sub.reversed();
        show("an empty addAll checks its index", () -> list.addAll(7, List.of()));
        for (int[] range : new int[][] {{-1, 2}, {0, 4}, {2, 1}, {3, 3}, {0, 3}}) {
            show("sublist.subList" + Arrays.toString(range), () -> sub.subList(range[0], range[1]));
            show("reversed sublist.subList" + Arrays.toString(range), () -> reversedSub.subList(range[0], range[1]));
        }
        for (int[] range : new int[][] {{-1, 2}, {0, 7}, {2, 1}, {6, 6}}) {
            show("reversed.subList" + Arrays.toString(range), () -> reversed.subList(range[0], range[1]));
        }
        for (int index : new int[] {-1, 3, 4, 6, 7}) {
            for (String name : new String[] {"list", "reversed", "sublist", "reversed sublist"}) {
                for (String call : new String[] {"get", "set", "remove", "add", "addAll", "listIterator"}) {
                    fresh(6);
                    List<Object> across = name.startsWith("reversed") ? list.reversed() : list;
                    List<Object> view = name.endsWith("sublist") ? across.subList(1, 4) : across;
                    show(name + "." + call + "(" + index + ")", () -> {
                        switch (call) {
                            case "get": return view.get(index);
                            case "set": return view.set(index, "x");
                            case "remove": return view.remove(index);
                            case "add": view.add(index, "x"); return view;
                            case "addAll": return view.addAll(index, List.of("x", "y")) + " " + view;
                            default: return view.listIterator(index).nextIndex();
                        }
                    });
                }
            }
        }
    }

    static void ends() {
        System.out.println("== ends");
        fresh(0);
        List<List<Object>> empties = new ArrayList<>();
        empties.add(list);
        empties.add(list.reversed());
        CopyOnWriteArrayList<Object> three = new CopyOnWriteArrayList<>(List.of(1, 2, 3));
        empties.add(three.subList(1, 1));
        empties.add(three.subList(1, 1).reversed());
        for (List<Object> empty : empties) {
            show("empty getFirst", empty::getFirst);
            show("empty getLast", empty::getLast);
            show("empty removeFirst", empty::removeFirst);
            show("empty removeLast", empty::removeLast);
            show("empty reads", () -> empty.size() + " " + empty.isEmpty() + " " + empty + " " + empty.iterator().hasNext()
                    + " " + empty.contains(null) + " " + empty.hashCode() + " " + empty.equals(List.of()));
            show("empty changes", () -> empty.removeIf(e -> true) + " " + empty.removeAll(List.of(1)) + " "
                    + empty.retainAll(List.of()) + " " + empty.remove("x") + " " + empty.addAll(List.of()));
        }
        show("three is untouched", () -> three);
        fresh(2);
        list.addFirst("first");
        list.addLast("last");
        show("addFirst addLast", () -> list.getFirst() + " " + list.getLast());
        show("removeFirst removeLast", () -> list.removeFirst() + " " + list.removeLast());
        show("nulls", () -> {
            list.add(null);
            list.addFirst(null);
            return list.getFirst() + " " + list.getLast() + " " + list.indexOf(null) + " " + list.lastIndexOf(null)
                    + " " + list.contains(null) + " " + list.remove(null) + " " + list.hashCode() + " "
                    + list.reversed().indexOf(null) + " " + list.subList(1, 3).contains(null);
        });
    }

    static void iterators() {
        System.out.println("== iterators");
        fresh(3);
        ListIterator<Object> it = list.listIterator(1);
        Iterator<Object> plain = list.iterator();
        ListIterator<Object> ofSub = list.subList(1, 3).listIterator(1);
        ListIterator<Object> ofReversed = list.reversed().listIterator(1);
        list.add("late");
        list.set(0, "changed");
        show("positions", () -> it.hasPrevious() + " " + it.previousIndex() + " " + it.nextIndex());
        show("next", () -> "" + it.next() + it.next() + " " + it.hasNext() + " " + it.nextIndex());
        show("next at the end", it::next);
        show("remove", () -> { it.remove(); return "removed"; });
        show("set", () -> { it.set("x"); return "set"; });
        show("add", () -> { it.add("x"); return "added"; });
        show("previous", () -> "" + it.previous() + it.previous() + it.previous() + " " + it.hasPrevious() + " " + it.previousIndex());
        show("previous at the start", it::previous);
        show("forEachRemaining", () -> {
            StringBuilder seen = new StringBuilder();
            it.forEachRemaining(seen::append);
            return seen + " " + it.nextIndex() + " " + it.hasNext();
        });
        show("forEachRemaining null", () -> { it.forEachRemaining(null); return "returned"; });
        show("iterator remove", () -> { plain.next(); plain.remove(); return "removed"; });
        show("iterator rest", () -> "" + plain.next() + plain.next() + plain.hasNext());
        show("sublist iterator", () -> ofSub.previousIndex() + " " + ofSub.nextIndex() + " " + ofSub.next() + " "
                + ofSub.hasNext() + " " + ofSub.previous() + ofSub.previous() + " " + ofSub.hasPrevious());
        show("sublist iterator previous at the start", ofSub::previous);
        show("sublist iterator set", () -> { ofSub.set("x"); return "set"; });
        show("reversed iterator", () -> ofReversed.previousIndex() + " " + ofReversed.nextIndex() + " " + ofReversed.next()
                + ofReversed.next() + " " + ofReversed.hasNext() + " " + ofReversed.previous());
        show("reversed iterator next at the end", () -> { ofReversed.next(); return ofReversed.next(); });
        show("reversed iterator add", () -> { ofReversed.add("x"); return "added"; });
        show("for loop that changes the list", () -> {
            StringBuilder seen = new StringBuilder();
            for (Object e : list) {
                seen.append(e);
                list.remove(e);
                list.add(e + "+");
            }
            return seen;
        });
        show("forEach that changes the list", () -> {
            StringBuilder seen = new StringBuilder();
            list.forEach(e -> { seen.append(e); list.clear(); });
            return seen;
        });
        show("forEach null", () -> { list.forEach(null); return "returned"; });
    }

    static void spliterators() {
        System.out.println("== spliterators");
        fresh(5);
        Spliterator<Object> s = list.spliterator();
        var stream = list.stream();
        var subStream = list.subList(1, 3).stream();
        var reversedStream = list.reversed().stream();
        list.add("late");
        show("sizes", () -> s.characteristics() + " " + s.estimateSize() + " " + s.getExactSizeIfKnown());
        show("getComparator", s::getComparator);
        Spliterator<Object> half = s.trySplit();
        show("split", () -> {
            StringBuilder seen = new StringBuilder();
            seen.append(half.estimateSize()).append(' ').append(s.estimateSize()).append(' ').append(half.characteristics()).append(' ');
            half.forEachRemaining(seen::append);
            seen.append('|').append(s.tryAdvance(seen::append)).append('|');
            s.forEachRemaining(seen::append);
            return seen.append('|').append(s.tryAdvance(seen::append));
        });
        show("tryAdvance null", () -> s.tryAdvance(null));
        show("forEachRemaining null", () -> { s.forEachRemaining(null); return "returned"; });
        show("spliterators made before the change", () -> {
            Spliterator<Object> ofList = list.spliterator();
            Spliterator<Object> ofSub = list.subList(1, 3).spliterator();
            Spliterator<Object> ofReversed = list.reversed().spliterator();
            list.add("later");
            StringBuilder seen = new StringBuilder();
            ofList.forEachRemaining(seen::append);
            seen.append(' ');
            ofSub.forEachRemaining(seen::append);
            seen.append(' ').append(ofReversed.estimateSize()).append(' ');
            ofReversed.forEachRemaining(seen::append);
            return seen;
        });
        show("a reversed spliterator keeps what it found when first used", () -> {
            fresh(4);
            Spliterator<Object> ofReversed = list.reversed().spliterator();
            list.add("e4");
            StringBuilder seen = new StringBuilder();
            ofReversed.tryAdvance(seen::append);
            list.remove(0);
            list.remove(0);
            ofReversed.forEachRemaining(seen::append);
            Spliterator<Object> split = list.reversed().spliterator();
            Spliterator<Object> front = split.trySplit();
            list.clear();
            seen.append(' ').append(front.characteristics()).append(' ');
            front.forEachRemaining(seen::append);
            seen.append('|');
            split.forEachRemaining(seen::append);
            return seen;
        });
        show("a reversed stream keeps what it found when it ran", () -> {
            fresh(4);
            var late = list.reversed().stream();
            list.add("e4");
            return late.peek(e -> list.remove(e)).toList() + " " + list.reversed().parallelStream().toList();
        });
        show("a failed sublist's reversed spliterator", () -> {
            fresh(4);
            Spliterator<Object> failed = list.subList(1, 3).reversed().spliterator();
            list.add("e4");
            return failed.tryAdvance(e -> { });
        });
        fresh(6);
        show("split of one", () -> new CopyOnWriteArrayList<>(List.of(1)).spliterator().trySplit());
        show("streams made before the change", () -> stream.toList() + " " + subStream.toList() + " " + reversedStream.toList());
        show("stream characteristics", () -> list.stream().spliterator().characteristics() + " "
                + list.subList(0, 2).stream().spliterator().characteristics() + " "
                + list.reversed().stream().spliterator().characteristics());
        show("a sized stream counts without running", () -> list.stream().peek(e -> System.out.println("peeked " + e)).count());
        show("stream", () -> list.stream().filter(e -> !e.equals("e1")).map(e -> e + "?").toList());
    }

    static final class Kept<E> extends CopyOnWriteArrayList<E> {
        private static final long serialVersionUID = 1L;
    }

    static void construction() {
        System.out.println("== construction");
        fresh(2);
        show("null collection", () -> new CopyOnWriteArrayList<Object>((Collection<Object>) null));
        show("null array", () -> new CopyOnWriteArrayList<Object>((Object[]) null));
        show("an array of strings takes any object afterwards", () -> {
            String[] source = {"a", "b"};
            CopyOnWriteArrayList<Object> copy = new CopyOnWriteArrayList<Object>(source);
            source[0] = "changed";
            copy.add(1);
            copy.set(1, 2);
            return copy + " " + copy.toArray().getClass().getSimpleName();
        });
        show("a list of strings takes any object afterwards", () -> {
            CopyOnWriteArrayList<Object> copy = new CopyOnWriteArrayList<Object>(Arrays.asList(new String[] {"a"}));
            copy.add(1);
            return copy + " " + copy.toArray().getClass().getSimpleName();
        });
        show("from another", () -> {
            CopyOnWriteArrayList<Object> copy = new CopyOnWriteArrayList<>(list);
            copy.add("x");
            return copy;
        });
        show("with nulls", () -> new CopyOnWriteArrayList<>(Arrays.asList(null, 1, null)));
        show("clone", () -> {
            Kept<Object> original = new Kept<>();
            original.add(1);
            @SuppressWarnings("unchecked")
            List<Object> copy = (List<Object>) original.clone();
            copy.add(2);
            original.add(3);
            List<Object> sub = copy.subList(0, 1);
            original.add(4);
            return original + " " + copy + " " + (copy.getClass() == Kept.class) + " " + sub.size();
        });
        show("interfaces", () -> (list instanceof java.io.Serializable) + " " + (list instanceof Cloneable) + " "
                + (list instanceof RandomAccess));
    }

    static void arrays() {
        System.out.println("== arrays");
        fresh(3);
        show("toArray is a copy", () -> {
            Object[] copy = list.toArray();
            copy[0] = "changed";
            return list.get(0) + " " + copy.getClass().getSimpleName();
        });
        show("too small", () -> {
            String[] small = new String[1];
            Object[] filled = list.toArray(small);
            return Arrays.toString(filled) + " " + (filled == small) + " " + filled.getClass().getSimpleName();
        });
        show("exact", () -> {
            String[] exact = new String[3];
            return list.toArray(exact) == exact;
        });
        show("larger", () -> {
            String[] large = {"1", "2", "3", "4", "5", "6"};
            Object[] filled = list.toArray(large);
            return Arrays.toString(filled) + " " + (filled == large);
        });
        show("sublist larger", () -> {
            String[] large = {"1", "2", "3", "4", "5", "6"};
            Object[] filled = list.subList(1, 3).toArray(large);
            return Arrays.toString(filled) + " " + (filled == large);
        });
        show("wrong type", () -> list.toArray(new Integer[0]));
        show("wrong type, large enough", () -> list.toArray(new Integer[5]));
        show("null", () -> list.toArray((Object[]) null));
        show("reversed too small", () -> list.reversed().toArray(new String[0]));
    }

    static void searches() {
        System.out.println("== searches");
        list = new CopyOnWriteArrayList<>(List.of("a", "b", "a", "c", "b"));
        show("indexOf", () -> list.indexOf("a") + " " + list.indexOf("b") + " " + list.indexOf("z") + " " + list.indexOf(null));
        show("lastIndexOf", () -> list.lastIndexOf("a") + " " + list.lastIndexOf("b") + " " + list.lastIndexOf("z"));
        for (int from : new int[] {-1, 0, 1, 2, 3, 4, 5, 99}) {
            show("indexOf(a, " + from + ")", () -> list.indexOf("a", from));
            show("lastIndexOf(b, " + from + ")", () -> list.lastIndexOf("b", from));
        }
        show("lastIndexOf(b, MIN_VALUE)", () -> list.lastIndexOf("b", Integer.MIN_VALUE));
        show("views", () -> list.subList(1, 5).indexOf("b") + " " + list.subList(1, 5).lastIndexOf("b") + " "
                + list.reversed().indexOf("a") + " " + list.reversed().lastIndexOf("a") + " "
                + list.subList(1, 5).reversed().indexOf("c") + " " + list.reversed().subList(0, 2).lastIndexOf("a"));
        show("remove takes the first", () -> list.remove("b") + " " + list);
        show("a reversed view's remove takes its first", () -> list.reversed().remove("a") + " " + list);
        show("containsAll", () -> list.containsAll(List.of("a", "c")) + " " + list.containsAll(List.of("a", "z")) + " "
                + list.containsAll(List.of()) + " " + list.containsAll(list));
        show("containsAll null", () -> list.containsAll(null));
        fresh(0);
        show("empty indexOf(e, -1)", () -> list.indexOf("e", -1));
        show("empty indexOf(e, 0)", () -> list.indexOf("e", 0));
        show("empty lastIndexOf(e, 0)", () -> list.lastIndexOf("e", 0));
        show("empty lastIndexOf(e, -1)", () -> list.lastIndexOf("e", -1));
        show("empty containsAll", () -> list.containsAll(List.of()) + " " + list.containsAll(List.of(1)));
        show("empty containsAll null", () -> list.containsAll(null));
    }

    static void equality() {
        System.out.println("== equality");
        fresh(3);
        List<Object> same = new ArrayList<>(list);
        show("equals", () -> list.equals(same) + " " + same.equals(list) + " " + list.equals(list) + " " + list.equals(null)
                + " " + list.equals("e0") + " " + list.equals(new HashSet<>(list)) + " " + list.equals(list.clone()));
        show("shorter and longer", () -> list.equals(same.subList(0, 2)) + " " + list.equals(List.of("e0", "e1", "e2", "e3"))
                + " " + list.equals(List.of("e0", "e1", "x")));
        show("hashCode", () -> list.hashCode() == same.hashCode());
        show("views", () -> list.subList(0, 3).equals(list) + " " + list.equals(list.subList(0, 3)) + " "
                + list.reversed().equals(same.reversed()) + " " + list.reversed().equals(list) + " "
                + (list.reversed().hashCode() == same.reversed().hashCode()) + " "
                + (list.subList(1, 3).hashCode() == same.subList(1, 3).hashCode()));
        show("toString", () -> list + " " + list.subList(1, 2) + " " + list.reversed() + " " + new CopyOnWriteArrayList<>());
    }

    static void absent() {
        System.out.println("== absent");
        fresh(3);
        show("addIfAbsent", () -> list.addIfAbsent("e1") + " " + list.addIfAbsent("new") + " " + list.addIfAbsent(null)
                + " " + list.addIfAbsent(null));
        show("addAllAbsent", () -> list.addAllAbsent(Arrays.asList("e0", "p", "q", "p", null, "q", "r")));
        show("addAllAbsent none", () -> list.addAllAbsent(List.of("p", "e2")) + " " + list.addAllAbsent(List.of()));
        show("addAllAbsent itself", () -> list.addAllAbsent(list));
        show("addAllAbsent null", () -> list.addAllAbsent(null));
        show("addAll itself", () -> list.addAll(list) + " " + list.size());
        show("addAll null", () -> list.addAll(null));
        show("addAll(0, null)", () -> list.addAll(0, null));
        show("removeAll itself", () -> list.removeAll(list));
        fresh(3);
        show("retainAll itself", () -> list.retainAll(list));
        show("removeAll null", () -> list.removeAll(null));
        show("retainAll null", () -> list.retainAll(null));
        show("removeIf null", () -> list.removeIf(null));
        show("replaceAll null", () -> { list.replaceAll(null); return "returned"; });
        show("sort null", () -> { list.add("a"); list.sort(null); return "sorted"; });
        show("sort unlike elements", () -> { list.add(1); list.sort(null); return "sorted"; });
        show("sort is stable", () -> {
            list = new CopyOnWriteArrayList<>(List.of("b1", "a2", "b3", "a4"));
            list.sort((a, b) -> a.toString().charAt(0) - b.toString().charAt(0));
            String forwards = list.toString();
            list = new CopyOnWriteArrayList<>(List.of("b1", "a2", "b3", "a4"));
            list.reversed().sort((a, b) -> a.toString().charAt(0) - b.toString().charAt(0));
            String backwards = list.reversed().toString();
            list.subList(1, 3).sort(null);
            return forwards + " " + backwards;
        });
        fresh(0);
        show("empty and null arguments", () -> {
            String outcome = "";
            for (Runnable call : List.<Runnable>of(() -> list.removeAll(null), () -> list.retainAll(null),
                    () -> list.removeIf(null), () -> list.replaceAll(null), () -> list.forEach(null),
                    () -> list.subList(0, 0).removeAll(null), () -> list.reversed().retainAll(null))) {
                try {
                    call.run();
                    outcome += "returned ";
                } catch (NullPointerException e) {
                    outcome += "NullPointerException ";
                }
            }
            return outcome;
        });
    }
}

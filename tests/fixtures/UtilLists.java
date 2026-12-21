import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.Stack;
import java.util.Vector;

// Lists, deques, their views, the immutable and wrapper collections, and their failure cases.
public class UtilLists {
    static void t(String label, Runnable r) {
        try {
            r.run();
            System.out.println(label + ": ok");
        } catch (NullPointerException e) {
            System.out.println(label + ": " + e.getClass().getName());
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e);
        }
    }

    static List<Integer> numbers(List<Integer> list, int n) {
        for (int i = 0; i < n; i++) {
            list.add(i * 3 % 7);
        }
        return list;
    }

    static void arrayList() {
        List<Integer> list = numbers(new ArrayList<>(), 12);
        System.out.println(list + " " + list.size() + " " + list.hashCode());
        list.add(2, 99);
        list.remove(Integer.valueOf(6));
        list.remove(0);
        list.set(1, -1);
        System.out.println(list + " " + list.indexOf(3) + " " + list.lastIndexOf(3) + " " + list.contains(99));
        list.removeIf(x -> x % 2 == 0);
        list.replaceAll(x -> x * 10);
        System.out.println(list);
        list.addAll(1, List.of(7, 8));
        list.sort(null);
        System.out.println(list + " " + list.getFirst() + " " + list.getLast());
        list.addFirst(-5);
        list.addLast(500);
        System.out.println(list.reversed() + " " + list.removeFirst() + " " + list.removeLast());
        List<Integer> sub = list.subList(1, 4);
        sub.set(0, 1000);
        sub.add(2000);
        sub.remove(Integer.valueOf(7));
        System.out.println(sub + " " + list + " " + sub.size());
        sub.clear();
        System.out.println(list + " " + list.equals(new LinkedList<>(list)) + " " + list.equals(List.copyOf(list)));
        Object[] objs = list.toArray();
        Integer[] small = list.toArray(new Integer[0]);
        Integer[] big = list.toArray(new Integer[list.size() + 2]);
        Arrays.fill(big, list.size(), big.length, 42);
        big = list.toArray(big);
        System.out.println(objs.length + " " + small.length + " " + Arrays.toString(big) + " " + list.toArray(Integer[]::new).length);
        List<Object> self = new ArrayList<>();
        self.add(self);
        self.add("x");
        System.out.println(self);
        ArrayList<String> sized = new ArrayList<>(0);
        sized.ensureCapacity(10);
        sized.add("a");
        sized.trimToSize();
        @SuppressWarnings("unchecked")
        ArrayList<String> copy = (ArrayList<String>) sized.clone();
        copy.add("b");
        System.out.println(sized + " " + copy);
        ListIterator<Integer> li = numbers(new ArrayList<>(), 5).listIterator();
        StringBuilder sb = new StringBuilder();
        while (li.hasNext()) {
            int i = li.nextIndex();
            int v = li.next();
            if (v == 3) {
                li.set(33);
            } else if (v == 6) {
                li.add(66);
            } else if (i == 0) {
                li.remove();
            }
        }
        while (li.hasPrevious()) {
            sb.append(li.previous()).append(',');
        }
        System.out.println(sb);
    }

    static void linkedAndDeques() {
        LinkedList<String> ll = new LinkedList<>(List.of("b", "c"));
        ll.addFirst("a");
        ll.offerLast("d");
        ll.push("z");
        ll.add(2, "m");
        System.out.println(ll + " " + ll.peekFirst() + " " + ll.peekLast() + " " + ll.get(3) + " " + ll.indexOf("c"));
        System.out.println(ll.pop() + " " + ll.pollLast() + " " + ll.removeFirstOccurrence("m") + " " + ll);
        Iterator<String> desc = ll.descendingIterator();
        StringBuilder sb = new StringBuilder();
        while (desc.hasNext()) {
            sb.append(desc.next());
        }
        System.out.println(sb + " " + ll.reversed() + " " + ll.subList(1, 3));

        Deque<Integer> dq = new ArrayDeque<>(2);
        for (int i = 0; i < 20; i++) {
            if (i % 3 == 0) {
                dq.addFirst(i);
            } else {
                dq.addLast(i);
            }
        }
        System.out.println(dq + " " + dq.size() + " " + dq.peekFirst() + " " + dq.peekLast());
        for (int i = 0; i < 7; i++) {
            dq.pollFirst();
            dq.offerLast(100 + i);
        }
        dq.removeLastOccurrence(100);
        System.out.println(dq + " " + dq.contains(105) + " " + dq.reversed());
        ArrayDeque<Integer> clone = ((ArrayDeque<Integer>) dq).clone();
        clone.clear();
        System.out.println(clone.isEmpty() + " " + dq.isEmpty() + " " + clone.poll() + " " + clone.peek());

        Stack<String> stack = new Stack<>();
        stack.push("x");
        stack.push("y");
        stack.push("z");
        System.out.println(stack + " " + stack.peek() + " " + stack.pop() + " " + stack.search("x") + " " + stack.empty());
        Vector<Integer> vec = new Vector<>(List.of(4, 5, 6));
        vec.insertElementAt(3, 0);
        vec.addElement(7);
        vec.removeElementAt(2);
        System.out.println(vec + " " + vec.elementAt(1) + " " + vec.firstElement() + " " + vec.lastElement() + " " + vec.capacity());
    }

    static void immutables() {
        List<Integer> of = List.of(3, 1, 2);
        Set<String> set = Set.of("x", "y");
        Map<String, Integer> map = Map.of("a", 1, "b", 2);
        System.out.println(of + " " + set.size() + " " + set.contains("x") + " " + map.get("b") + " " + map.size());
        System.out.println(of.equals(Arrays.asList(3, 1, 2)) + " " + of.hashCode() + " " + set.hashCode() + " " + map.hashCode());
        t("List.of add", () -> of.add(4));
        t("List.of set", () -> of.set(0, 4));
        t("List.of null", () -> List.of(1, null));
        t("List.of contains null", () -> of.contains(null));
        t("Set.of duplicate", () -> Set.of("a", "a"));
        t("Map.of duplicate", () -> Map.of("a", 1, "a", 2));
        t("Map.of put", () -> map.put("c", 3));
        t("List.copyOf null", () -> List.copyOf(Arrays.asList(1, null)));
        t("Map.entry null", () -> Map.entry(null, 1));
        t("List.of get", () -> of.get(5));

        List<String> backing = new ArrayList<>(List.of("p", "q"));
        List<String> unmod = Collections.unmodifiableList(backing);
        backing.add("r");
        System.out.println(unmod + " " + unmod.size());
        t("unmodifiable add", () -> unmod.add("s"));
        t("unmodifiable iterator remove", () -> {
            Iterator<String> it = unmod.iterator();
            it.next();
            it.remove();
        });
        t("unmodifiable map entry", () -> Collections.unmodifiableMap(map).entrySet().iterator().next().setValue(9));
        System.out.println(Collections.emptyList() + " " + Collections.emptySet() + " " + Collections.emptyMap()
            + " " + Collections.singletonList(1) + " " + Collections.singleton("s") + " " + Collections.singletonMap("k", "v")
            + " " + Collections.nCopies(3, "ab"));
        t("empty list get", () -> Collections.emptyList().get(0));
        t("singleton add", () -> Collections.singleton(1).add(2));
        t("empty iterator next", () -> Collections.emptyIterator().next());

        String[] arr = {"c", "a", "b"};
        List<String> asList = Arrays.asList(arr);
        asList.set(0, "C");
        arr[1] = "A";
        Collections.sort(asList);
        System.out.println(asList + " " + Arrays.toString(arr));
        t("asList add", () -> asList.add("d"));
        t("asList remove", () -> asList.remove(0));
    }

    static void algorithms() {
        List<Integer> list = numbers(new ArrayList<>(), 10);
        Collections.reverse(list);
        System.out.println(list);
        Collections.swap(list, 0, 9);
        Collections.rotate(list, 3);
        System.out.println(list + " " + Collections.frequency(list, 3) + " " + Collections.max(list) + " " + Collections.min(list));
        Collections.sort(list, Collections.reverseOrder());
        System.out.println(list + " " + Collections.binarySearch(list, 4, Collections.reverseOrder()));
        Collections.sort(list);
        System.out.println(list + " " + Collections.binarySearch(list, 4) + " " + Collections.binarySearch(list, 10));
        Collections.fill(list, 0);
        Collections.addAll(list, 5, 6);
        System.out.println(list + " " + Collections.disjoint(list, List.of(7, 8)) + " " + Collections.indexOfSubList(list, List.of(0, 5)));
        List<String> words = new LinkedList<>(List.of("pear", "fig", "banana", "kiwi"));
        words.sort(java.util.Comparator.comparing(String::length).thenComparing(java.util.Comparator.reverseOrder()));
        System.out.println(words + " " + Collections.max(words, java.util.Comparator.comparingInt(String::length)));
        List<Integer> dest = new ArrayList<>(Collections.nCopies(5, -1));
        Collections.copy(dest, List.of(1, 2, 3));
        System.out.println(dest);
        Collection<Integer> checked = Collections.checkedCollection(new ArrayList<>(), Integer.class);
        checked.add(1);
        System.out.println(checked);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void failures() {
        List<Integer> list = numbers(new ArrayList<>(), 3);
        t("get", () -> list.get(5));
        t("get negative", () -> list.get(-1));
        t("set", () -> list.set(3, 0));
        t("add at", () -> list.add(4, 0));
        t("remove at", () -> list.remove(7));
        t("addAll at", () -> list.addAll(9, List.of(1)));
        t("capacity", () -> new ArrayList<Integer>(-1));
        t("subList from", () -> list.subList(-1, 2));
        t("subList to", () -> list.subList(0, 5));
        t("subList order", () -> list.subList(2, 1));
        t("cme foreach", () -> {
            for (Integer x : list) {
                if (x == 0) {
                    list.add(9);
                }
            }
        });
        t("cme forEach", () -> list.forEach(x -> list.add(1)));
        t("cme removeIf", () -> list.removeIf(x -> list.add(1)));
        t("cme subList", () -> {
            List<Integer> sub = list.subList(0, 1);
            list.add(5);
            sub.size();
        });
        t("iterator remove first", () -> list.iterator().remove());
        t("listIterator previous", () -> list.listIterator().previous());
        t("listIterator index", () -> list.listIterator(99));
        t("empty getFirst", () -> new ArrayList<Integer>().getFirst());
        t("empty removeLast", () -> new ArrayList<Integer>().removeLast());
        LinkedList<Integer> ll = new LinkedList<>(List.of(1, 2));
        t("linked get", () -> ll.get(4));
        t("linked set", () -> ll.set(-1, 0));
        t("linked add at", () -> ll.add(3, 0));
        t("linked listIterator", () -> ll.listIterator(5));
        t("linked removeFirst", () -> new LinkedList<Integer>().removeFirst());
        t("linked element", () -> new LinkedList<Integer>().element());
        t("deque removeFirst", () -> new ArrayDeque<Integer>().removeFirst());
        t("deque getLast", () -> new ArrayDeque<Integer>().getLast());
        t("deque null", () -> new ArrayDeque<Integer>().addFirst(null));
        t("deque iterator", () -> new ArrayDeque<Integer>().iterator().next());
        t("deque cme", () -> {
            ArrayDeque<Integer> d = new ArrayDeque<>(List.of(1, 2, 3));
            for (Integer x : d) {
                d.addLast(x);
            }
        });
        t("stack pop", () -> new Stack<Integer>().pop());
        t("stack peek", () -> new Stack<Integer>().peek());
        t("vector elementAt", () -> new Vector<>(List.of(1, 2, 3)).elementAt(5));
        t("vector get", () -> new Vector<>(List.of(1, 2, 3)).get(-2));
        t("vector firstElement", () -> new Vector<Integer>().firstElement());
        t("vector capacity", () -> new Vector<Integer>(-4));
        t("checked add", () -> ((Collection) Collections.checkedList(new ArrayList<Integer>(), Integer.class)).add("s"));
        t("copy too small", () -> Collections.copy(new ArrayList<>(List.of(1)), List.of(1, 2)));
        t("nCopies negative", () -> Collections.nCopies(-1, "x"));
        t("max empty", () -> Collections.max(new ArrayList<Integer>()));
    }

    public static void main(String[] args) {
        arrayList();
        linkedAndDeques();
        immutables();
        algorithms();
        failures();
    }
}

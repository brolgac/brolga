import java.util.*;
import java.util.stream.*;

/**
 * Identity of List, Set and Map's copyOf and of: copyOf returns a value-based collection as it is,
 * copies anything else, and gives the shared empty value for an empty input.
 */
public class CopyOfIdentity {
    static void p(String label, boolean v) { System.out.println(label + " " + v); }

    public static void main(String[] a) {
        List<String> h = List.of("a", "b", "c");
        System.out.println(List.copyOf(h) == h);
        Set<String> hs = Set.of("a", "b", "c");
        System.out.println(Set.copyOf(hs) == hs);
        Map<String, Integer> hm = Map.of("a", 1, "b", 2);
        System.out.println(Map.copyOf(hm) == hm);
        System.out.println(List.of() == List.of());
        System.out.println((Object) List.copyOf(new ArrayList<String>()) == (Object) List.of());

        List<String> l0 = List.of(), l1 = List.of("a"), l2 = List.of("a", "b"), l3 = List.of("a", "b", "c");
        List<String> l11 = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k");
        p("list copy of0", List.copyOf(l0) == l0);
        p("list copy of1", List.copyOf(l1) == l1);
        p("list copy of2", List.copyOf(l2) == l2);
        p("list copy of3", List.copyOf(l3) == l3);
        p("list copy of11", List.copyOf(l11) == l11);
        p("list copy copy", List.copyOf(List.copyOf(new ArrayList<>(l3))) == List.copyOf(new ArrayList<>(l3)));
        List<String> c = List.copyOf(new ArrayList<>(l3));
        p("list copy of copy", List.copyOf(c) == c);
        p("list copy empty ArrayList is of()", List.copyOf(new ArrayList<String>()) == l0);
        p("list copy emptyList is of()", List.copyOf(Collections.<String>emptyList()) == l0);
        p("list copy emptyList same", List.copyOf(Collections.<String>emptyList()) == Collections.<String>emptyList());
        List<String> sl = Collections.singletonList("a");
        p("list copy singletonList same", List.copyOf(sl) == sl);
        List<String> ul = Collections.unmodifiableList(new ArrayList<>(l3));
        p("list copy unmodifiableList same", List.copyOf(ul) == ul);
        List<String> sub = l3.subList(0, 2);
        p("list copy subList same", List.copyOf(sub) == sub);
        List<String> tl = Stream.of("a", "b").toList();
        p("list copy toList same", List.copyOf(tl) == tl);
        p("list of() is emptyList", (Object) l0 == (Object) Collections.emptyList());
        p("list of() is of()", List.of() == List.of());
        p("list of(a) is singletonList class", l1.getClass() == sl.getClass());

        Set<String> s0 = Set.of(), s1 = Set.of("a"), s2 = Set.of("a", "b"), s3 = Set.of("a", "b", "c");
        p("set copy of0", Set.copyOf(s0) == s0);
        p("set copy of1", Set.copyOf(s1) == s1);
        p("set copy of2", Set.copyOf(s2) == s2);
        p("set copy of3", Set.copyOf(s3) == s3);
        Set<String> sc = Set.copyOf(new HashSet<>(s3));
        p("set copy of copy", Set.copyOf(sc) == sc);
        p("set copy empty HashSet is of()", Set.copyOf(new HashSet<String>()) == s0);
        p("set copy emptySet is of()", Set.copyOf(Collections.<String>emptySet()) == s0);
        Set<String> ss = Collections.singleton("a");
        p("set copy singleton same", Set.copyOf(ss) == ss);
        Set<String> us = Collections.unmodifiableSet(new HashSet<>(s3));
        p("set copy unmodifiableSet same", Set.copyOf(us) == us);
        p("set copy list dup size", Set.copyOf(List.of("a", "a", "b")).size() == 2);
        p("set copy of list of0 is of()", (Object) Set.copyOf(List.of()) == (Object) s0);
        p("set of() is emptySet", (Object) s0 == (Object) Collections.emptySet());
        p("set of() is of()", Set.of() == Set.of());

        Map<String, Integer> m0 = Map.of(), m1 = Map.of("a", 1), m2 = Map.of("a", 1, "b", 2), m3 = Map.of("a", 1, "b", 2, "c", 3);
        Map<String, Integer> me = Map.ofEntries(Map.entry("a", 1), Map.entry("b", 2));
        p("map copy of0", Map.copyOf(m0) == m0);
        p("map copy of1", Map.copyOf(m1) == m1);
        p("map copy of2", Map.copyOf(m2) == m2);
        p("map copy of3", Map.copyOf(m3) == m3);
        p("map copy ofEntries", Map.copyOf(me) == me);
        Map<String, Integer> mc = Map.copyOf(new HashMap<>(m3));
        p("map copy of copy", Map.copyOf(mc) == mc);
        p("map copy empty HashMap is of()", Map.copyOf(new HashMap<String, Integer>()) == m0);
        p("map copy emptyMap is of()", Map.copyOf(Collections.<String, Integer>emptyMap()) == m0);
        Map<String, Integer> sm = Collections.singletonMap("a", 1);
        p("map copy singletonMap same", Map.copyOf(sm) == sm);
        Map<String, Integer> um = Collections.unmodifiableMap(new HashMap<>(m3));
        p("map copy unmodifiableMap same", Map.copyOf(um) == um);
        Map<String, Integer> ucm = Stream.of("a", "b").collect(Collectors.toUnmodifiableMap(x -> x, String::length));
        p("map copy toUnmodifiableMap same", Map.copyOf(ucm) == ucm);
        p("map of() is emptyMap", (Object) m0 == (Object) Collections.emptyMap());
        p("map of() is of()", Map.of() == Map.of());

        Map<String, Integer> ue = new ArrayList<String>().stream().collect(Collectors.toUnmodifiableMap(x -> x, String::length));
        p("toUnmodifiableMap empty is of()", (Object) ue == (Object) m0);
        p("ofEntries() is of()", (Object) Map.ofEntries() == (Object) m0);
        try { ucm.put("c", 1); p("toUnmodifiableMap put throws", false); }
        catch (UnsupportedOperationException e) { p("toUnmodifiableMap put throws", true); }

        try { List.copyOf(Arrays.asList("a", null)); p("list copy null throws", false); }
        catch (NullPointerException e) { p("list copy null throws", true); }
        try { Set.copyOf(Arrays.asList("a", null)); p("set copy null throws", false); }
        catch (NullPointerException e) { p("set copy null throws", true); }
        Map<String, Integer> hn = new HashMap<>(); hn.put("a", null);
        try { Map.copyOf(hn); p("map copy null throws", false); }
        catch (NullPointerException e) { p("map copy null throws", true); }
    }
}

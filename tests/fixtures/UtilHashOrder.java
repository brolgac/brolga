import java.util.ArrayList;
import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.Set;

// Iteration order, views and failure cases of the hash-based collections.
public class UtilHashOrder {
    // Equal hash codes for different values, so keys share a bucket.
    record Collider(int id) {
        @Override
        public int hashCode() {
            return 7;
        }
    }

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

    static void hashMapOrder() {
        Map<Integer, String> m = new HashMap<>();
        for (int i = 0; i < 40; i += 3) {
            m.put(i * 17, "v" + i);
        }
        System.out.println(m);
        for (int i = 0; i < 40; i += 6) {
            m.remove(i * 17);
        }
        System.out.println(m);
        for (int i = 100; i < 140; i++) {
            m.put(i * 31, "w");
        }
        System.out.println(m.keySet());
        System.out.println(m.size() + " " + m.hashCode());

        Map<String, Integer> words = new HashMap<>();
        String[] keys = {"Aa", "BB", "AaAa", "BBBB", "AaBB", "BBAa", "zeta", "alpha", "beta", "gamma", "delta"};
        for (int i = 0; i < keys.length; i++) {
            words.put(keys[i], i);
        }
        System.out.println(words);
        words.remove("BB");
        words.put("BB", 99);
        System.out.println(words);

        Map<Integer, Integer> small = new HashMap<>(2);
        for (int i = 0; i < 20; i++) {
            small.put(i * 16, i);
        }
        System.out.println(small);

        Map<Integer, Integer> head = new HashMap<>();
        head.put(1, 1);
        head.put(17, 17);
        head.computeIfAbsent(33, k -> k);
        head.merge(49, 49, Integer::sum);
        head.compute(65, (k, v) -> k);
        head.put(81, 81);
        System.out.println(head);
        head.merge(49, 1, Integer::sum);
        head.compute(65, (k, v) -> null);
        head.computeIfPresent(17, (k, v) -> v + 1000);
        head.computeIfPresent(18, (k, v) -> 0);
        System.out.println(head + " " + head.getOrDefault(2, -1) + " " + head.putIfAbsent(1, 5));

        Map<Integer, Integer> grown = new HashMap<>();
        for (int i = 0; i < 13; i++) {
            grown.computeIfAbsent(i * 8, k -> k / 8);
        }
        System.out.println(grown);

        Map<Collider, Integer> chain = new HashMap<>();
        for (int i = 0; i < 6; i++) {
            chain.put(new Collider(i), i);
        }
        chain.remove(new Collider(2));
        chain.put(new Collider(2), 22);
        System.out.println(chain);

        Map<String, String> nulls = new HashMap<>();
        nulls.put(null, "n");
        nulls.put("k", null);
        nulls.put("j", "x");
        System.out.println(nulls + " " + nulls.get(null) + " " + nulls.containsKey("k") + " " + nulls.containsValue(null));
        nulls.remove(null);
        System.out.println(nulls);
    }

    static void copiesAndClones() {
        Map<Integer, String> source = new LinkedHashMap<>();
        for (int i = 30; i > 0; i -= 2) {
            source.put(i * 13, "s" + i);
        }
        Map<Integer, String> copy = new HashMap<>(source);
        System.out.println(copy);
        HashMap<Integer, String> hm = new HashMap<>(copy);
        @SuppressWarnings("unchecked")
        HashMap<Integer, String> clone = (HashMap<Integer, String>) hm.clone();
        clone.put(-1, "neg");
        System.out.println(clone.size() + " " + hm.size() + " " + clone.equals(hm));
        Map<Integer, String> all = new HashMap<>();
        all.put(5, "five");
        all.putAll(source);
        System.out.println(all);

        Set<Integer> set = new HashSet<>(List.of(64, 32, 16, 8, 4, 2, 1, 0, 100, 200, 300, 400, 500));
        System.out.println(set);
        Set<String> sized = HashSet.newHashSet(3);
        sized.add("pear");
        sized.add("apple");
        sized.add("fig");
        sized.add("kiwi");
        System.out.println(sized);
        Set<Integer> linked = new LinkedHashSet<>(List.of(9, 3, 7, 1));
        linked.add(3);
        linked.add(0);
        System.out.println(linked + " " + linked.equals(Set.of(0, 1, 3, 7, 9)) + " " + linked.hashCode());
        @SuppressWarnings("unchecked")
        HashSet<Integer> setClone = (HashSet<Integer>) ((HashSet<Integer>) set).clone();
        setClone.remove(64);
        System.out.println(setClone.size() + " " + set.size());
    }

    static void views() {
        Map<String, Integer> m = new HashMap<>();
        for (String s : new String[] {"one", "two", "three", "four", "five", "six"}) {
            m.put(s, s.length());
        }
        Set<String> keys = m.keySet();
        Collection<Integer> values = m.values();
        Set<Map.Entry<String, Integer>> entries = m.entrySet();
        System.out.println(keys + " " + values + " " + entries);
        keys.remove("two");
        values.remove(5);
        System.out.println(m);
        for (Map.Entry<String, Integer> e : entries) {
            e.setValue(e.getValue() * 10);
        }
        System.out.println(m);
        Iterator<String> it = keys.iterator();
        while (it.hasNext()) {
            if (it.next().startsWith("f")) {
                it.remove();
            }
        }
        System.out.println(m + " " + keys.contains("one") + " " + entries.contains(Map.entry("one", 30)));
        values.removeIf(v -> v > 40);
        System.out.println(m + " " + (m.keySet() == keys));
        Map.Entry<String, Integer> first = entries.iterator().next();
        System.out.println(first + " " + first.getKey() + " " + first.hashCode() + " " + first.equals(Map.entry("one", 30)));
        m.replaceAll((k, v) -> v + k.length());
        StringBuilder sb = new StringBuilder();
        m.forEach((k, v) -> sb.append(k).append('=').append(v).append(';'));
        System.out.println(sb);
        keys.clear();
        System.out.println(m + " " + m.isEmpty());
    }

    static void linkedOrder() {
        LinkedHashMap<String, Integer> lhm = new LinkedHashMap<>();
        for (String s : new String[] {"d", "a", "c", "b"}) {
            lhm.put(s, s.charAt(0) - 'a');
        }
        lhm.put("a", 100);
        lhm.remove("c");
        lhm.put("c", 2);
        System.out.println(lhm + " " + lhm.firstEntry() + " " + lhm.lastEntry());
        lhm.putFirst("z", 25);
        lhm.putLast("d", 3);
        System.out.println(lhm + " " + lhm.reversed());
        SequencedMap<String, Integer> rev = lhm.reversed();
        rev.putFirst("y", 24);
        System.out.println(lhm + " " + rev.sequencedKeySet() + " " + lhm.sequencedValues().reversed());
        System.out.println(lhm.pollFirstEntry() + " " + lhm.pollLastEntry() + " " + lhm);
        System.out.println(lhm.sequencedKeySet().getFirst() + " " + lhm.sequencedEntrySet().getLast());

        LinkedHashMap<Integer, Integer> access = new LinkedHashMap<>(16, 0.75f, true);
        for (int i = 0; i < 6; i++) {
            access.put(i, i * i);
        }
        access.get(2);
        access.get(0);
        access.getOrDefault(4, -1);
        access.put(1, 11);
        System.out.println(access);

        LinkedHashMap<Integer, String> lru = new LinkedHashMap<>(4, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Integer, String> eldest) {
                return size() > 3;
            }
        };
        for (int i = 0; i < 6; i++) {
            lru.put(i, "e" + i);
            if (i == 3) {
                lru.get(1);
            }
        }
        System.out.println(lru);

        LinkedHashSet<String> lhs = new LinkedHashSet<>();
        lhs.add("m");
        lhs.add("k");
        lhs.addFirst("q");
        lhs.addLast("m");
        System.out.println(lhs + " " + lhs.reversed() + " " + lhs.getFirst() + " " + lhs.removeLast() + " " + lhs);
    }

    static void failures() {
        Map<Integer, Integer> m = new HashMap<>();
        for (int i = 0; i < 5; i++) {
            m.put(i, i);
        }
        t("cme keySet", () -> {
            for (Integer k : m.keySet()) {
                if (k == 1) {
                    m.put(10, 10);
                }
            }
        });
        t("cme forEach", () -> m.forEach((k, v) -> m.remove(3)));
        t("cme computeIfAbsent", () -> m.computeIfAbsent(50, k -> m.put(51, 51)));
        t("iterator remove twice", () -> {
            Iterator<Integer> it = m.values().iterator();
            it.next();
            it.remove();
            it.remove();
        });
        t("iterator exhausted", () -> {
            Iterator<Integer> it = new HashMap<Integer, Integer>().keySet().iterator();
            it.next();
        });
        t("negative capacity", () -> new HashMap<String, String>(-1));
        t("bad load factor", () -> new HashMap<String, String>(4, 0f));
        t("negative set size", () -> HashSet.newHashSet(-2));
        t("negative map size", () -> HashMap.newHashMap(-3));
        t("keySet add", () -> m.keySet().add(4));
        t("values add", () -> m.values().add(4));
        t("entry setValue after remove", () -> {
            Map.Entry<Integer, Integer> e = m.entrySet().iterator().next();
            m.remove(e.getKey());
            e.setValue(77);
            System.out.println("detached " + e);
        });
        t("empty linked first", () -> new LinkedHashMap<String, String>().sequencedKeySet().getFirst());
        t("linked keySet addFirst", () -> new LinkedHashMap<String, String>().sequencedKeySet().addFirst("x"));
        t("null action", () -> m.forEach(null));
        List<String> log = new ArrayList<>();
        t("compute removes", () -> {
            m.compute(0, (k, v) -> null);
            log.add(m.toString());
        });
        System.out.println(log);
    }

    public static void main(String[] args) {
        hashMapOrder();
        copiesAndClones();
        views();
        linkedOrder();
        failures();
    }
}

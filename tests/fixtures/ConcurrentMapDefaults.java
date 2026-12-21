import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentMap;

/**
 * ConcurrentMap's default methods on a program's own implementation, which logs every call the
 * defaults make. One entry's getKey throws IllegalStateException, which forEach treats as removed.
 */
public class ConcurrentMapDefaults {
    static final StringBuilder log = new StringBuilder();

    static final class LoggingMap extends AbstractMap<String, Integer> implements ConcurrentMap<String, Integer> {
        final Map<String, Integer> inner = new LinkedHashMap<>();
        boolean poisonFirstEntry;

        @Override
        public Integer get(Object key) {
            log.append("get(").append(key).append(") ");
            return inner.get(key);
        }

        @Override
        public Integer put(String key, Integer value) {
            log.append("put(").append(key).append(") ");
            return inner.put(key, value);
        }

        @Override
        public Integer putIfAbsent(String key, Integer value) {
            log.append("putIfAbsent(").append(key).append(") ");
            return inner.putIfAbsent(key, value);
        }

        @Override
        public boolean remove(Object key, Object value) {
            log.append("remove(").append(key).append(',').append(value).append(") ");
            return inner.remove(key, value);
        }

        @Override
        public boolean replace(String key, Integer oldValue, Integer newValue) {
            log.append("replace(").append(key).append(',').append(oldValue).append(',').append(newValue).append(") ");
            return inner.replace(key, oldValue, newValue);
        }

        @Override
        public Integer replace(String key, Integer value) {
            log.append("replace(").append(key).append(") ");
            return inner.replace(key, value);
        }

        @Override
        public Set<Map.Entry<String, Integer>> entrySet() {
            return new AbstractSet<>() {
                @Override
                public Iterator<Map.Entry<String, Integer>> iterator() {
                    Iterator<Map.Entry<String, Integer>> it = inner.entrySet().iterator();
                    return new Iterator<>() {
                        boolean first = true;

                        @Override
                        public boolean hasNext() {
                            return it.hasNext();
                        }

                        @Override
                        public Map.Entry<String, Integer> next() {
                            Map.Entry<String, Integer> e = it.next();
                            boolean poisoned = poisonFirstEntry && first;
                            first = false;
                            if (!poisoned) {
                                return e;
                            }
                            return new Map.Entry<>() {
                                public String getKey() {
                                    throw new IllegalStateException("gone");
                                }

                                public Integer getValue() {
                                    return e.getValue();
                                }

                                public Integer setValue(Integer v) {
                                    throw new UnsupportedOperationException();
                                }
                            };
                        }
                    };
                }

                @Override
                public int size() {
                    return inner.size();
                }
            };
        }
    }

    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        log.setLength(0);
        String result;
        try {
            result = String.valueOf(step.run());
        } catch (Exception e) {
            result = e.getClass().getName();
        }
        System.out.println(label + ": " + result + " | " + log.toString().trim());
    }

    public static void main(String[] args) {
        LoggingMap m = new LoggingMap();
        m.inner.put("a", 1);
        m.inner.put("b", 2);
        show("getOrDefault present", () -> m.getOrDefault("a", 9));
        show("getOrDefault absent", () -> m.getOrDefault("z", 9));
        show("computeIfAbsent absent", () -> m.computeIfAbsent("c", k -> 3) + " " + m.inner);
        show("computeIfAbsent present", () -> m.computeIfAbsent("c", k -> 4));
        show("computeIfAbsent null", () -> m.computeIfAbsent("d", k -> null) + " " + m.inner);
        show("computeIfPresent", () -> m.computeIfPresent("a", (k, v) -> v + 10) + " " + m.inner);
        show("computeIfPresent to null", () -> m.computeIfPresent("a", (k, v) -> null) + " " + m.inner);
        show("computeIfPresent absent", () -> m.computeIfPresent("a", (k, v) -> 1));
        show("compute absent", () -> m.compute("e", (k, v) -> v == null ? 5 : v + 1) + " " + m.inner);
        show("compute present", () -> m.compute("e", (k, v) -> v == null ? 5 : v + 1) + " " + m.inner);
        show("compute to null", () -> m.compute("e", (k, v) -> null) + " " + m.inner);
        show("compute absent to null", () -> m.compute("e", (k, v) -> null) + " " + m.inner);
        show("merge absent", () -> m.merge("f", 6, Integer::sum) + " " + m.inner);
        show("merge present", () -> m.merge("f", 6, Integer::sum) + " " + m.inner);
        show("merge to null", () -> m.merge("f", 6, (x, y) -> null) + " " + m.inner);
        m.inner.put("h", 7);
        show("merge null value absent", () -> m.merge("g", null, Integer::sum) + " " + m.inner);
        show("merge null value present", () -> m.merge("h", null, Integer::sum) + " " + m.inner);
        show("merge null function", () -> m.merge("h", 1, null) + " " + m.inner);
        m.inner.remove("h");
        show("replaceAll", () -> { m.replaceAll((k, v) -> v * 100); return m.inner; });
        show("forEach", () -> { StringBuilder sb = new StringBuilder(); m.forEach((k, v) -> sb.append(k).append(v)); return sb; });
        m.poisonFirstEntry = true;
        show("forEach skips an entry whose getKey throws", () -> { StringBuilder sb = new StringBuilder(); m.forEach((k, v) -> sb.append(k).append(v)); return sb; });
        show("forEach null action", () -> { m.forEach(null); return null; });
    }
}

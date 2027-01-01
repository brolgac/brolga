import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/**
 * What each method of Properties does with keys and values that are no Strings, in the table, in
 * its defaults and in theirs, and which of a subclass's methods it asks.
 */
public class PropertiesNonStrings {
    static final List<String> asked = new ArrayList<>();

    interface Call {
        Object run() throws Exception;
    }

    static void show(String what, Call call) {
        asked.clear();
        Object result;
        try {
            result = call.run();
        } catch (Exception e) {
            result = e.getClass().getSimpleName();
        }
        System.out.println("  " + what + ": " + result + (asked.isEmpty() ? "" : " asked " + asked));
    }

    // Lines are sorted: the order of the keys is not the JVM's.
    static List<String> entryLines(String text) {
        return text.lines().filter(line -> line.contains("=") && !line.startsWith("#") && !line.startsWith("<?"))
                .sorted().toList();
    }

    static List<String> names(Properties p) {
        var names = new ArrayList<String>();
        for (Object name : Collections.list(p.propertyNames())) {
            names.add(String.valueOf(name));
        }
        Collections.sort(names);
        return names;
    }

    // A list that fails says only whether its heading came out: how many lines did depends on order.
    static Object listed(Properties p, boolean toWriter) {
        var bytes = new ByteArrayOutputStream();
        var stream = new PrintStream(bytes);
        var writer = new PrintWriter(bytes);
        try {
            if (toWriter) {
                p.list(writer);
            } else {
                p.list(stream);
            }
        } catch (ClassCastException e) {
            stream.flush();
            writer.flush();
            return "ClassCastException, heading " + bytes.toString().startsWith("-- listing properties --");
        }
        stream.flush();
        writer.flush();
        return entryLines(bytes.toString());
    }

    static Object stored(Properties p, int way) throws Exception {
        var bytes = new ByteArrayOutputStream();
        var chars = new StringWriter();
        try {
            switch (way) {
                case 0 -> p.store(chars, null);
                case 1 -> p.store(bytes, null);
                case 2 -> p.save(bytes, null);
                case 3 -> p.storeToXML(bytes, null);
                case 4 -> p.storeToXML(bytes, null, "UTF-8");
                default -> p.storeToXML(bytes, null, StandardCharsets.UTF_8);
            }
        } catch (ClassCastException e) {
            return "ClassCastException, wrote " + (chars.getBuffer().length() + bytes.size());
        }
        return entryLines(chars.toString() + bytes);
    }

    static void every(Properties p) {
        show("propertyNames", () -> names(p));
        show("propertyNames, not walked", () -> {
            p.propertyNames();
            return "returns";
        });
        show("stringPropertyNames", () -> new TreeSet<>(p.stringPropertyNames()));
        for (String key : new String[] {"a", "b", "c", "k", "none"}) {
            show("getProperty " + key, () -> p.getProperty(key) + " " + p.getProperty(key, "fallback"));
        }
        show("list(PrintStream)", () -> listed(p, false));
        show("list(PrintWriter)", () -> listed(p, true));
        String[] ways = {"store(Writer)", "store(OutputStream)", "save", "storeToXML", "storeToXML(name)",
            "storeToXML(Charset)"};
        for (int i = 0; i < ways.length; i++) {
            int way = i;
            show(ways[way], () -> stored(p, way));
        }
    }

    /** Notes each call of a method a subclass can override; get answers what it is told to. */
    static class Spy extends Properties {
        final String name;
        boolean answers;
        Object answer;

        Spy(String name, Properties defaults) {
            super(defaults);
            this.name = name;
        }

        Properties parent() {
            return defaults;
        }

        @Override
        public Object get(Object key) {
            asked.add(name + ".get " + key);
            return answers ? answer : super.get(key);
        }

        @Override
        public Object getOrDefault(Object key, Object fallback) {
            asked.add(name + ".getOrDefault " + key);
            return super.getOrDefault(key, fallback);
        }

        @Override
        public synchronized boolean containsKey(Object key) {
            asked.add(name + ".containsKey " + key);
            return super.containsKey(key);
        }

        @Override
        public String getProperty(String key) {
            asked.add(name + ".getProperty " + key);
            return super.getProperty(key);
        }

        @Override
        public synchronized Set<Map.Entry<Object, Object>> entrySet() {
            asked.add(name + ".entrySet");
            return super.entrySet();
        }

        @Override
        public Set<Object> keySet() {
            asked.add(name + ".keySet");
            return super.keySet();
        }

        @Override
        public synchronized Enumeration<Object> keys() {
            asked.add(name + ".keys");
            return super.keys();
        }

        @Override
        public synchronized int size() {
            asked.add(name + ".size");
            return super.size();
        }
    }

    // Three tables, each the next one's defaults, with one odd mapping in the one at "level".
    static Properties chain(boolean spies, int level, Object key, Object value) {
        Properties last = spies ? new Spy("dd", null) : new Properties();
        Properties middle = spies ? new Spy("d", last) : new Properties(last);
        Properties top = spies ? new Spy("p", middle) : new Properties(middle);
        top.put("a", "1");
        middle.put("b", "2");
        last.put("c", "3");
        if (key != null) {
            (level == 0 ? top : level == 1 ? middle : last).put(key, value);
        }
        return top;
    }

    static final class Key {
        @Override
        public int hashCode() {
            asked.add("hashCode");
            return 1;
        }

        @Override
        public boolean equals(Object other) {
            asked.add("equals");
            return this == other;
        }

        @Override
        public String toString() {
            asked.add("toString");
            return "key";
        }
    }

    public static void main(String[] args) {
        Object[][] odd = {{7, "v"}, {"k", 7}, {7, 8}};
        String[] levels = {"the table", "the defaults", "the defaults of the defaults"};
        System.out.println("strings only");
        every(chain(false, 0, null, null));
        for (Object[] mapping : odd) {
            for (int level = 0; level < 3; level++) {
                System.out.println(mapping[0] + "=" + mapping[1] + " in " + levels[level] + ", key "
                        + mapping[0].getClass().getSimpleName() + ", value " + mapping[1].getClass().getSimpleName());
                every(chain(false, level, mapping[0], mapping[1]));
            }
        }

        System.out.println("a value that is no String over a String");
        Properties over = chain(false, 0, "b", 5);
        every(over);
        System.out.println("a String over a value that is none");
        Properties under = chain(false, 1, "a", 5);
        every(under);

        System.out.println("a subclass");
        every(chain(true, 0, null, null));
        System.out.println("a subclass whose get answers null or a number");
        for (Object answer : new Object[] {null, 5}) {
            Properties p = chain(true, 0, null, null);
            for (Properties t = p; t != null; t = t == p ? ((Spy) p).parent() : null) {
                ((Spy) t).answers = true;
                ((Spy) t).answer = answer;
            }
            every(p);
        }
        System.out.println("a subclass with a key that is no String");
        Properties p = chain(true, 2, 7, "v");
        every(p);

        System.out.println("a key with methods of its own");
        for (int level = 0; level < 2; level++) {
            Properties holder = chain(false, level, new Key(), "v");
            show("propertyNames", () -> names(holder));
            show("stringPropertyNames", () -> new TreeSet<>(holder.stringPropertyNames()));
            show("getProperty", () -> holder.getProperty("a"));
        }
    }
}
